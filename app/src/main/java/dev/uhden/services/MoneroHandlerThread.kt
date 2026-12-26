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
        val target = lastDaemonHeight ?: wallet.getDaemonBlockChainHeight().also { lastDaemonHeight = it }
        if (height >= 0 && target > 0 && canUseTransport) {
            val left = (target - height).coerceAtLeast(0)
            val progress = (height.toDouble() / target).toFloat().coerceIn(0f, 1f)
            walletState.syncUpdate(SyncProgress(progress, left))
        }
    }

    override fun updated() {
        if (!isCurrentSession) return
        refresh(false)
    }

    private fun clearLwsProgress() {
        if (wallet.isLightWallet && isCurrentSession) {
            wallet.isSynchronized = false
            walletState.clearSyncState()
        }
    }

    private fun rejectLwsRefresh() {
        if (!isCurrentSession) return
        walletState.recordDaemonStatus(wallet, Wallet.ConnectionStatus.ConnectionStatus_Disconnected, -1L)
        clearLwsProgress()
        walletState.setLoading(false)
        walletState.update()
        scheduleReconnect()
    }

    override fun refreshed() {
        if (!isCurrentSession) return
        if (!canUseTransport) {
            clearLwsProgress()
            walletState.setLoading(false)
            return
        }
        val walletStatus =
            try {
                wallet.fullStatus
            } catch (_: Exception) {
                null
            }
        if (wallet.isLightWallet && (walletStatus == null || walletStatus.status != Wallet.StatusEnum.Status_Ok)) {
            rejectLwsRefresh()
            return
        }
        val status = walletStatus?.connectionStatus ?: Wallet.ConnectionStatus.ConnectionStatus_Disconnected
        if (!canUseTransport) return
        if (status != Wallet.ConnectionStatus.ConnectionStatus_Connected) {
            clearLwsProgress()
            walletState.recordDaemonStatus(wallet, status, -1L)
            if (status == Wallet.ConnectionStatus.ConnectionStatus_Disconnected) scheduleReconnect()
            walletState.setLoading(false)
            walletState.update()
            return
        }

        val daemonHeight = wallet.getDaemonBlockChainHeight()
        if (!canUseTransport) return
        val height = wallet.getBlockChainHeight()
        if (!canUseTransport) return
        if (wallet.isLightWallet && (daemonHeight <= 0L || height !in 0L..daemonHeight)) {
            rejectLwsRefresh()
            return
        }
        lastDaemonHeight = daemonHeight
        walletState.recordDaemonStatus(wallet, status, daemonHeight)
        // LWS scan height may trail the chain without requiring reconnect.
        if (!wallet.isLightWallet && daemonHeight - height >= 2) {
            scheduleReconnect()
            return
        }
        if (wallet.isLightWallet) {
            wallet.isSynchronized = walletState.updateLwsProgress(height, daemonHeight)
        } else if (!wallet.isSynchronized && height >= 0 && daemonHeight >= height) {
            val progress = if (daemonHeight == 0L) 1f else (height.toDouble() / daemonHeight).toFloat()
            walletState.syncUpdate(SyncProgress(progress, daemonHeight - height))
        }
        recordHealthyRefresh()
        if (!wallet.isLightWallet) wallet.setSynchronized()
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

    private fun failClosedReconnect() {
        if (!isCurrentSession) return
        wallet.pauseRefresh()
        wallet.setOffline(true)
        val trustCleared = runCatching { wallet.setTrustedDaemon(false) }.getOrDefault(false)
        if (!trustCleared) {
            walletState.recordBackgroundSyncFault()
            Timber.tag("MoneroHandler").e("Could not clear daemon trust; session requires reopening")
        }
        walletState.setOffline(true)
        walletState.setConnectionStatus(Wallet.ConnectionStatus.ConnectionStatus_Disconnected)
        walletState.setLoading(false)
        walletState.clearSyncState()
        scope.launch {
            withContext(NonCancellable) {
                try {
                    failClosedRoute()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Timber.tag("MoneroHandler").w("Route revocation failed")
                }
            }
        }
        Timber.tag("MoneroHandler").w("Wallet reconnect failed; refresh paused")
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
