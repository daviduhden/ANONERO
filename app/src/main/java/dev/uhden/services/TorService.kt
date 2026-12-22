/*
 * Copyright (c) 2026, David Uhden Collado
 * Copyright (c) 2022-2026, r4v3r23
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package dev.uhden.services

import android.content.SharedPreferences
import dev.uhden.AnonConfig
import dev.uhden.network.isValidLoopbackSocksEndpoint
import io.matthewnelson.kmp.tor.runtime.Action.Companion.startDaemonAsync
import io.matthewnelson.kmp.tor.runtime.Action.Companion.stopDaemonAsync
import io.matthewnelson.kmp.tor.runtime.RuntimeEvent
import io.matthewnelson.kmp.tor.runtime.TorRuntime
import io.matthewnelson.kmp.tor.runtime.core.OnEvent
import io.matthewnelson.kmp.tor.runtime.core.TorEvent
import io.matthewnelson.kmp.tor.runtime.core.config.TorOption
import io.matthewnelson.kmp.tor.runtime.core.net.IPSocketAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

private const val TAG = "TorService"
private const val STOP_CONFIRM_TIMEOUT_MS = 8_000L

/**
 * Owns the embedded Tor daemon and publishes its SOCKS endpoint to the wallet layer.
 *
 * The service is stateful: [start] sets the listener state's `wanted` flag and
 * [stop]/[dispose] clear it. If the daemon dies while wanted, the state observer clears
 * the cached endpoint and retries after ten seconds. The wallet must not connect until a
 * loopback SOCKS endpoint has been observed through [socksFlow];
 * `TransportController.authorize`/`EmbeddedTorProvider.acquire` enforces that wait and
 * fails closed rather than using a direct connection.
 *
 * Tor actions run in [scope] with a SupervisorJob and are logged rather than crashing
 * the app when Android or an update stops the daemon mid-action.
 */
class TorService(
    prefs: SharedPreferences,
) {
    // A Tor action throws when the daemon dies or is stopped mid-action (the app being
    // killed for an update, Android reclaiming the process). Log it instead of crashing:
    // the UI already shows Tor as not connected.
    private val scope =
        CoroutineScope(
            SupervisorJob() +
                CoroutineExceptionHandler { _, e ->
                    Timber.tag(TAG).w("Tor action failed (%s)", e.javaClass.simpleName)
                },
        )

    private sealed interface TorCommand {
        data class Start(
            val token: Long,
        ) : TorCommand

        data class Stop(
            val completion: CompletableDeferred<Boolean>? = null,
        ) : TorCommand

        data object Dispose : TorCommand
    }

    private val listeners = TorListenerState<IPSocketAddress>()
    private val actions = Channel<TorCommand>(Channel.UNLIMITED)

    @Volatile
    private var activeRunToken: Long? = null

    private val stateLock = Any()
    private var daemonMayBeRunning = false
    private var stopping: CompletableDeferred<Boolean>? = null
    private val stopWaiters = mutableListOf<CompletableDeferred<Boolean>>()

    internal fun socksSnapshot(): Pair<IPSocketAddress?, Long> = listeners.snapshot()

    private val _torLogs = MutableStateFlow<List<String>>(emptyList())

    val socks get() = listeners.flow.value
    val socksFlow: StateFlow<IPSocketAddress?> get() = listeners.flow
    val torLogs: StateFlow<List<String>> get() = _torLogs.asStateFlow()

    private fun appendTorLog(message: String) {
        _torLogs.update { (it + message).takeLast(100) }
    }

    private fun clearTorLogs() {
        _torLogs.update { emptyList() }
    }

    private val runtime: TorRuntime =
        TorRuntime.Builder(environment = AnonConfig.getTorConfig(scope)) {

            TorEvent.entries().forEach { event ->
                if (event == TorEvent.ERR) {
                    observerStatic(event, OnEvent.Executor.Immediate) { _ ->
                        appendTorLog("Tor error event")
                    }
                }
            }
            RuntimeEvent.entries().forEach { event ->
                observerStatic(event, OnEvent.Executor.Immediate) { _ ->
                    appendTorLog("Tor runtime event")
                }
            }
            observerStatic(RuntimeEvent.STATE) { state ->
                if (state.daemon.isOff) {
                    val stopped =
                        synchronized(stateLock) {
                            daemonMayBeRunning = false
                            val pending = stopping
                            stopping = null
                            pending
                        }
                    stopped?.complete(true)
                    // The daemon went down without stop() -- killed, or a start that failed:
                    // rotate the run token, drop the dead port and retry after ten seconds
                    // while the run is still wanted.
                    val token = activeRunToken
                    if (token != null) {
                        val nextToken = listeners.restartRunIfActive(token)
                        if (nextToken != null) {
                            activeRunToken = null
                            scope.launch {
                                delay(10_000)
                                if (listeners.isActive(nextToken)) {
                                    actions.trySend(TorCommand.Start(nextToken))
                                }
                            }
                        }
                    }
                }
            }
            observerStatic(RuntimeEvent.LISTENERS) { listenersEvent ->
                val token = activeRunToken
                if (token != null) {
                    val socketAddr = listenersEvent.socks.firstOrNull()
                    val accepted =
                        socketAddr?.takeIf {
                            isValidLoopbackSocksEndpoint(it.address.value, it.port.value)
                        }
                    if (socketAddr != null && accepted == null) {
                        Timber.tag(TAG).w("Embedded Tor listener rejected")
                    }
                    listeners.update(accepted, token)
                }
            }
            config { _ ->
                TorOption.SocksPort.configure { auto() }
            }
            required(TorEvent.ERR)
            required(TorEvent.WARN)
            required(TorEvent.INFO)
        }

    init {
        // A single ordered consumer replaces independent action coroutines: stop/start
        // calls cannot be reordered on the Default dispatcher.
        scope.launch {
            for (command in actions) {
                try {
                    when (command) {
                        is TorCommand.Start -> {
                            if (listeners.isActive(command.token)) {
                                activeRunToken = command.token
                                synchronized(stateLock) { daemonMayBeRunning = true }
                                try {
                                    runtime.startDaemonAsync()
                                } catch (cancelled: CancellationException) {
                                    failStart(command.token)
                                    throw cancelled
                                } catch (e: Exception) {
                                    failStart(command.token)
                                    throw e
                                }
                            }
                        }

                        is TorCommand.Stop -> {
                            activeRunToken = null
                            val running = synchronized(stateLock) { daemonMayBeRunning }
                            if (!running) {
                                completeStopWaiters(true)
                            } else {
                                val stopped =
                                    synchronized(stateLock) {
                                        stopping
                                            ?: CompletableDeferred<Boolean>().also { stopping = it }
                                    }
                                val requested =
                                    try {
                                        runtime.stopDaemonAsync()
                                        true
                                    } catch (cancelled: CancellationException) {
                                        finishStopping(stopped, false)
                                        completeStopWaiters(false)
                                        throw cancelled
                                    } catch (_: Exception) {
                                        finishStopping(stopped, false)
                                        completeStopWaiters(false)
                                        Timber.tag(TAG).w("Tor stop action failed")
                                        false
                                    }
                                if (requested) {
                                    val confirmed = withTimeoutOrNull(STOP_CONFIRM_TIMEOUT_MS) { stopped.await() } == true
                                    if (confirmed) {
                                        completeStopWaiters(true)
                                    } else {
                                        finishStopping(stopped, false)
                                        completeStopWaiters(false)
                                        Timber.tag(TAG).w("Tor stop confirmation timed out")
                                    }
                                }
                            }
                        }

                        TorCommand.Dispose -> {
                            activeRunToken = null
                            val running = synchronized(stateLock) { daemonMayBeRunning }
                            if (running) {
                                val stopped =
                                    synchronized(stateLock) {
                                        stopping
                                            ?: CompletableDeferred<Boolean>().also { stopping = it }
                                    }
                                try {
                                    runtime.stopDaemonAsync()
                                    val confirmed =
                                        withTimeoutOrNull(STOP_CONFIRM_TIMEOUT_MS) { stopped.await() } == true
                                    if (!confirmed) finishStopping(stopped, false)
                                } catch (cancelled: CancellationException) {
                                    finishStopping(stopped, false)
                                    completeStopWaiters(false)
                                    throw cancelled
                                } catch (_: Exception) {
                                    finishStopping(stopped, false)
                                    completeStopWaiters(false)
                                    Timber.tag(TAG).w("Tor dispose failed")
                                }
                            }
                            clearTorLogs()
                        }
                    }
                } catch (cancelled: CancellationException) {
                    if (!currentCoroutineContext().isActive) throw cancelled
                    Timber.tag(TAG).w("Tor action failed (%s)", cancelled.javaClass.simpleName)
                } catch (e: Exception) {
                    Timber.tag(TAG).w("Tor action failed (%s)", e.javaClass.simpleName)
                }
            }
        }
    }

    private fun failStart(token: Long) {
        // startDaemonAsync may have partially started the daemon before failing. Keep
        // the running flag set and enqueue a confirmed stop instead of assuming off.
        synchronized(stateLock) {
            daemonMayBeRunning = true
            if (activeRunToken == token) activeRunToken = null
        }
        // A STATE(off) event may have already rotated the token into a retry; clear
        // wanted unconditionally so the failed run cannot start again after ten seconds.
        listeners.reset(wantDaemon = false)
        actions.trySend(TorCommand.Stop())
    }

    private fun finishStopping(
        stopped: CompletableDeferred<Boolean>,
        confirmed: Boolean,
    ) {
        val cleared =
            synchronized(stateLock) {
                val current = stopping === stopped
                if (current) stopping = null
                current
            }
        if (cleared) stopped.complete(confirmed)
    }

    private fun completeStopWaiters(confirmed: Boolean) {
        val waiters =
            synchronized(stateLock) {
                stopWaiters.toList().also { stopWaiters.clear() }
            }
        waiters.forEach { it.complete(confirmed) }
    }

    @Synchronized
    fun start() {
        val token = listeners.startRun() ?: return
        clearTorLogs()
        actions.trySend(TorCommand.Start(token))
    }

    @Synchronized
    fun stop() {
        listeners.reset(wantDaemon = false)
        activeRunToken = null
        clearTorLogs()
        actions.trySend(TorCommand.Stop())
    }

    /** Drop in-memory Tor event logs when changing profile or wiping. */
    @Synchronized
    internal fun clearEventLogs() {
        clearTorLogs()
    }

    /**
     * Stop the daemon and wait for the runtime state to confirm that it is off. Returns
     * false on timeout or an unconfirmed stop so callers can fail closed.
     */
    suspend fun stopAndWait(timeoutMs: Long = 10_000L): Boolean {
        val completion = CompletableDeferred<Boolean>()
        val sent =
            synchronized(stateLock) {
                listeners.reset(wantDaemon = false)
                activeRunToken = null
                clearTorLogs()
                stopWaiters.add(completion)
                actions.trySend(TorCommand.Stop(completion)).isSuccess
            }
        if (!sent) {
            synchronized(stateLock) { stopWaiters.remove(completion) }
            completion.complete(false)
        }
        return try {
            withTimeoutOrNull(timeoutMs) { completion.await() } == true
        } finally {
            synchronized(stateLock) { stopWaiters.remove(completion) }
        }
    }

    @Synchronized
    fun dispose() {
        listeners.reset(wantDaemon = false)
        activeRunToken = null
        clearTorLogs()
        actions.trySend(TorCommand.Dispose)
        // Keep the scope reusable: Koin owns this process singleton and Android may keep
        // the process alive after the foreground service task is removed. Cancelling the
        // scope here would make every later start() a silent no-op until process death.
    }
}
