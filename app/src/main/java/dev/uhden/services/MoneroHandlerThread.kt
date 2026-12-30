/*
 * Copyright (c) 2026, David Uhden Collado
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

import dev.uhden.model.Wallet
import dev.uhden.model.WalletListener
import dev.uhden.model.WalletManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Bounded reconnect spacing. Flapping connections keep growing the delay until a run of
 * healthy refreshes confirms the session is stable again.
 */
internal class ReconnectBackoff(
    private val initialDelayMs: Long = 5_000L,
    private val maxDelayMs: Long = 60_000L,
    private val healthyRefreshesToReset: Int = 2,
) {
    init {
        require(initialDelayMs > 0L) { "initial delay must be positive" }
        require(maxDelayMs >= initialDelayMs) { "max delay must cover the initial delay" }
        require(healthyRefreshesToReset > 0) { "healthy refresh threshold must be positive" }
    }

    private var nextDelayMs = initialDelayMs
    private var healthyRefreshes = 0

    fun nextDelay(): Long {
        healthyRefreshes = 0
        val delay = nextDelayMs
        nextDelayMs =
            if (delay > maxDelayMs / 2L) {
                maxDelayMs
            } else {
                (delay * 2L).coerceAtMost(maxDelayMs)
            }
        return delay
    }

    fun recordHealthyRefresh() {
        healthyRefreshes++
        if (healthyRefreshes >= healthyRefreshesToReset) {
            reset()
        }
    }

    fun reset() {
        nextDelayMs = initialDelayMs
        healthyRefreshes = 0
    }
}

internal fun validRefreshHeights(
    height: Long,
    daemonHeight: Long,
    lightWallet: Boolean,
): Boolean = daemonHeight > 0L && height in 0L..daemonHeight && (lightWallet || height > 0L)

/**
 * Applies the same height rules to checked native readbacks. A negative result is the
 * fixed failure sentinel, distinct from a valid LWS scan height of zero.
 */
internal fun validCheckedRefreshHeights(
    height: Long,
    daemonHeight: Long,
    lightWallet: Boolean,
): Boolean = height >= 0L && daemonHeight >= 0L && validRefreshHeights(height, daemonHeight, lightWallet)

/**
 * Wallet2 listener and refresh coordinator for the managed wallet.
 *
 * JNI owns the listener reference and invokes it on the calling wallet2 thread.
 * [updated] reloads local history, while [refreshed] can schedule a reconnect only for the
 * current wallet with an applied transport. Reconnects are delayed and serialized through
 * the handler's network lock; an LWS reconnect repeats login with daemon trust disabled.
 */
class MoneroHandlerThread(
    private val wallet: Wallet,
    private val walletState: WalletState,
    private val scope: CoroutineScope,
    private val transportReady: () -> Boolean,
    private val reconnect: suspend () -> Unit,
    private val failClosedRoute: suspend () -> Unit,
) : WalletListener {
    // A listener belongs to one native wallet, never to whichever wallet replaced it.
    private val isCurrentSession: Boolean
        get() = WalletManager.instance?.wallet === wallet

    private val canUseTransport: Boolean
        get() = isCurrentSession && !walletState.offline && transportReady()

    private val reconnectLock = Any()
    private val reconnectBackoff = ReconnectBackoff()
    private var reconnectQueued = false
    private var reconnectRunning = false
    private var reconnectRetryRequested = false
    private var reconnectToken = 0L

    @Volatile
    private var lastDaemonHeight: Long? = null

    override fun moneySpent(
        txId: String?,
        amount: Long,
    ) {
    }

    override fun moneyReceived(
        txId: String?,
        amount: Long,
    ) {
        // Do not log the amount; logs are persisted and may be shared by the user.
        if (!isCurrentSession) return
        wallet.store()
    }

    override fun unconfirmedMoneyReceived(
        txId: String?,
        amount: Long,
    ) {}

    // The last observed daemon height is a progress target for the active backend.
    override fun newBlock(height: Long) {
        // The native LWS block event describes the chain tip, not the account scan.
        if (wallet.isLightWallet || !canUseTransport) return
        val target =
            lastDaemonHeight ?: wallet.getDaemonBlockChainHeightChecked().also {
                if (it >= 0L) lastDaemonHeight = it
            }
        if (target < 0L) return
        // The cached target can be stale. Only refreshed() can confirm completion.
        if (height in 0L until target && canUseTransport) {
            val left = target - height
            val progress = (height.toDouble() / target).toFloat().coerceIn(0f, 1f)
            walletState.syncUpdate(SyncProgress(progress, left))
        }
    }

    override fun updated() {
        if (!isCurrentSession) return
        refresh(false)
    }

    private fun clearProgress() {
        if (isCurrentSession) {
            lastDaemonHeight = null
            wallet.isSynchronized = false
            walletState.clearSyncState()
        }
    }

    private fun rejectRefresh() {
        if (!isCurrentSession) return
        walletState.recordDaemonStatus(wallet, Wallet.ConnectionStatus.ConnectionStatus_Disconnected, -1L)
        clearProgress()
        walletState.setLoading(false)
        walletState.update()
        scheduleReconnect()
    }

    override fun refreshed() {
        if (!isCurrentSession) return
        if (!canUseTransport) {
            clearProgress()
            walletState.setLoading(false)
            return
        }
        val walletStatus =
            try {
                wallet.fullStatus
            } catch (_: Exception) {
                null
            }
        if (walletStatus == null || walletStatus.status != Wallet.StatusEnum.Status_Ok) {
            rejectRefresh()
            return
        }
        val status = walletStatus.connectionStatus ?: Wallet.ConnectionStatus.ConnectionStatus_Disconnected
        if (!canUseTransport) return
        if (status != Wallet.ConnectionStatus.ConnectionStatus_Connected) {
            clearProgress()
            walletState.recordDaemonStatus(wallet, status, -1L)
            if (status == Wallet.ConnectionStatus.ConnectionStatus_Disconnected) scheduleReconnect()
            walletState.setLoading(false)
            walletState.update()
            return
        }

        val daemonHeight = wallet.getDaemonBlockChainHeightChecked()
        if (!canUseTransport) return
        val height = wallet.getBlockChainHeightChecked()
        if (!canUseTransport) return
        if (!validCheckedRefreshHeights(height, daemonHeight, wallet.isLightWallet)) {
            rejectRefresh()
            return
        }
        lastDaemonHeight = daemonHeight
        walletState.recordDaemonStatus(wallet, status, daemonHeight)
        if (wallet.isLightWallet) {
            wallet.isSynchronized = walletState.updateLwsProgress(height, daemonHeight)
        } else {
            wallet.isSynchronized = height == daemonHeight
            val progress = (height.toDouble() / daemonHeight).toFloat()
            walletState.syncUpdate(SyncProgress(progress, daemonHeight - height))
            if (daemonHeight - height >= 2) {
                scheduleReconnect()
                return
            }
        }
        recordHealthyRefresh()
        if (!wallet.store()) {
            Timber.tag("MoneroHandler").w("could not persist refreshed wallet state")
        }
        refresh(true)
        walletState.setLoading(false)
    }

    private fun scheduleReconnect() {
        if (!isCurrentSession || walletState.offline) return
        val scheduled =
            synchronized(reconnectLock) {
                if (reconnectRunning) {
                    reconnectRetryRequested = true
                    return
                }
                if (reconnectQueued) return
                reconnectQueued = true
                (++reconnectToken) to reconnectBackoff.nextDelay()
            }
        val token = scheduled.first
        val delayMs = scheduled.second
        scope.launch {
            var started = false
            var retry = false
            try {
                delay(delayMs)
                synchronized(reconnectLock) {
                    if (token == reconnectToken && reconnectQueued) {
                        reconnectQueued = false
                        reconnectRunning = true
                        started = true
                    }
                }
                if (!started) return@launch
                if (isCurrentSession && !walletState.offline) {
                    reconnect()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failClosedReconnect()
            } finally {
                synchronized(reconnectLock) {
                    if (started) reconnectRunning = false
                    if (!started && token == reconnectToken && reconnectQueued) {
                        reconnectQueued = false
                    }
                    retry = reconnectRetryRequested && !walletState.offline
                    reconnectRetryRequested = false
                }
            }
            if (retry) scheduleReconnect()
        }
    }

    private fun recordHealthyRefresh() {
        synchronized(reconnectLock) {
            reconnectBackoff.recordHealthyRefresh()
            reconnectRetryRequested = false
            if (!reconnectRunning) {
                reconnectQueued = false
                reconnectToken++
            }
        }
    }

    private suspend fun failClosedReconnect() {
        if (!isCurrentSession) return
        // Delegate native controls to the route owner so close cannot free the handle.
        withContext(NonCancellable) {
            failClosedRoute()
        }
        Timber.tag("MoneroHandler").w("Wallet reconnect failed")
    }

    private fun refresh(walletSynced: Boolean) {
        if (!isCurrentSession) return
        wallet.refreshHistory()
        if (walletSynced) {
            wallet.refreshCoins()
        }
        walletState.update()
    }
}
