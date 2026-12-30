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

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.IBinder
import androidx.core.app.NotificationCompat
import dev.uhden.FOREGROUND_CHANNEL
import dev.uhden.R
import dev.uhden.TX_CHANNEL
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.ui.MainActivity
import dev.uhden.util.StealthMode
import dev.uhden.util.WALLET_PREFERENCES
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.core.qualifier.named
import org.koin.java.KoinJavaComponent.inject
import timber.log.Timber

const val NOTIFICATION_ID = 2

fun startAnonService(context: Context) {
    val intent =
        Intent(context, AnonNeroService::class.java).apply {
            action = "start"
        }
    context.startForegroundService(intent)
}

/** Main-thread record of successful Android calls. A failed operation stays eligible for retry. */
internal class NotificationDelivery {
    private var foreground: Pair<Boolean, String>? = null
    private var incomingSafe = false

    fun publish(
        stealth: Boolean,
        content: String,
        force: Boolean = false,
        post: () -> Unit,
    ) {
        val next = stealth to content
        if (!force && next == foreground) return
        post()
        foreground = next
    }

    fun clearExposedIncoming(cancel: () -> Unit) {
        if (incomingSafe) return
        cancel()
        incomingSafe = true
    }

    fun incomingPosted(stealth: Boolean) {
        incomingSafe = stealth
    }
}

/**
 * Foreground service that keeps wallet synchronization alive while the UI is backgrounded.
 *
 * The service owns no wallet. It observes [WalletState] and publishes status/progress and
 * incoming-transaction notifications; `AnonApplication` and [AnonWalletHandler] own the
 * wallet lifecycle. The service is not sticky: a start request without a live wallet
 * cancels stale notifications and stops instead of running headless. All reads are
 * nullable and notification updates are guarded.
 *
 * Both notification builders mark their content private to the lock screen using
 * Android's SECRET visibility. [StealthMode] also substitutes neutral notification
 * text when enabled.
 */
class AnonNeroService : Service() {
    private val tag: String = AnonNeroService::class.java.simpleName
    private var job = SupervisorJob()
    private var updateJob: Job? = null
    private var scope = CoroutineScope(Dispatchers.Main + job)

    private val delivery = NotificationDelivery()

    private val walletState: WalletState by inject(WalletState::class.java)
    private val torService: TorService by inject(TorService::class.java)
    private val prefs: SharedPreferences by inject(named(WALLET_PREFERENCES))

    override fun onBind(intent: Intent): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == "start" && WalletManager.instance?.wallet != null) {
            start()
        } else {
            // A restarted service has no authenticated wallet session and must not run
            // headless or trigger network activity without a fresh unlock.
            cancelIncomingNotification()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun start() {
        if (!job.isActive) {
            // onTaskRemoved may cancel the previous scope while Android keeps this
            // service instance alive; never launch replacements into a cancelled job.
            job = SupervisorJob()
            scope = CoroutineScope(Dispatchers.Main + job)
        }
        // Every startForegroundService request expects a fresh startForeground call.
        val stealth = StealthMode.isEnabled(prefs)
        val loading = getString(R.string.loading_wallet)
        delivery.publish(stealth, loading, force = true) {
            startForeground(NOTIFICATION_ID, foregroundNotification(loading, stealth))
        }
        if (updateJob?.isActive == true) return
        updateJob =
            scope.launch {
                // Coalesce notification updates across collectors. Display the latest
                // cached refresh state without making a separate daemon request.
                val updates = Channel<Unit>(Channel.CONFLATED)
                launch {
                    walletState.walletConnectionStatus.collect {
                        updates.trySend(Unit)
                    }
                }
                launch {
                    walletState.walletStatus.collect {
                        updates.trySend(Unit)
                    }
                }
                launch {
                    while (isActive) {
                        updates.trySend(Unit)
                        // Coarse fallback only; state collectors drive real changes.
                        delay(60_000)
                    }
                }
                launch {
                    StealthMode.enabled.collect {
                        updateNotificationSafely { updateNotificationState() }
                    }
                }
                launch {
                    walletState.incomingTx.collect { session ->
                        if (walletState.isCurrentIncomingEvent(session)) {
                            updateNotificationSafely { postIncomingTxNotification() }
                        }
                    }
                }
                launch {
                    walletState.syncProgress.collect {
                        updates.trySend(Unit)
                    }
                }
                for (ignored in updates) {
                    updateNotificationSafely { updateNotificationState() }
                }
            }
    }

    private fun updateNotificationSafely(update: () -> Unit) {
        try {
            update()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A transient wallet/notification error must not stop the other collectors.
            Timber.tag(tag).w("Notification update failed")
        }
    }

    private fun updateNotificationState() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val stealth = StealthMode.isEnabled(prefs)
        if (stealth) {
            // Retry independently of foreground delivery, including during synchronization.
            updateNotificationSafely { delivery.clearExposedIncoming { manager.cancel(NOTIFICATION_ID + 1) } }
        }
        val content = if (stealth) getString(R.string.loading_wallet) else currentStatus() ?: return
        delivery.publish(stealth, content) {
            manager.notify(NOTIFICATION_ID, foregroundNotification(content, stealth))
        }
    }

    private fun currentStatus(): String? {
        val wallet = WalletManager.instance?.wallet ?: return null
        // Never expose exact heights, block counts or the local Tor port.
        if (walletState.isSyncing) return getString(R.string.syncing)
        return if (walletState.offline) {
            if (walletState.backgroundSync) {
                getString(R.string.wallet_locked_offline)
            } else {
                getString(R.string.offline)
            }
        } else if (walletState.backgroundSync) {
            getString(R.string.wallet_locked_synced)
        } else if (!wallet.isInitialized) {
            getString(R.string.loading_wallet)
        } else {
            // Do not probe or mutate connection state from the notification
            // service. Android network validation ignores the selected Tor/I2P/
            // VPN/custom route; use the status published by wallet2 callbacks.
            val liveStatus =
                walletState.connectionStatusValue
                    ?: Wallet.ConnectionStatus.ConnectionStatus_Disconnected
            when (liveStatus) {
                Wallet.ConnectionStatus.ConnectionStatus_Disconnected -> {
                    getString(R.string.daemon_disconnected)
                }

                Wallet.ConnectionStatus.ConnectionStatus_WrongVersion -> {
                    getString(R.string.wrong_version)
                }

                Wallet.ConnectionStatus.ConnectionStatus_Connected -> {
                    getString(R.string.synced_height)
                }
            }
        }
    }

    private fun foregroundNotification(
        content: String,
        stealth: Boolean,
    ): Notification {
        val mainActivityIntent =
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            }

        val pendingIntent =
            PendingIntent.getActivity(
                this,
                0,
                mainActivityIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        return NotificationCompat
            .Builder(this.applicationContext, FOREGROUND_CHANNEL)
            .setSmallIcon(if (stealth) R.drawable.ic_stat_private else R.drawable.ic_stat_notify)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setSilent(stealth)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setAutoCancel(false)
            .setContentIntent(pendingIntent)
            .setContentTitle(StealthMode.notificationTitle(this, stealth))
            .setContentText(StealthMode.notificationBody(this, stealth, content))
            .setGroup("BackgroundService")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
    }

    private fun postIncomingTxNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val stealth = StealthMode.isEnabled(prefs)
        val mainActivityIntent =
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            }

        val pendingIntent =
            PendingIntent.getActivity(
                this,
                1,
                mainActivityIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val notification =
            NotificationCompat
                .Builder(applicationContext, TX_CHANNEL)
                .setSmallIcon(if (stealth) R.drawable.ic_stat_private else R.drawable.ic_stat_notify)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setSilent(stealth)
                .setContentTitle(StealthMode.notificationTitle(this, stealth))
                .setContentText(
                    StealthMode.incomingBody(this, stealth),
                ).setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
        nm.notify(NOTIFICATION_ID + 1, notification)
        delivery.incomingPosted(stealth)
    }

    private fun cancelIncomingNotification() {
        updateNotificationSafely {
            (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
                ?.cancel(NOTIFICATION_ID + 1)
        }
    }

    override fun onDestroy() {
        updateJob?.cancel()
        cancelIncomingNotification()
        Timber.tag(tag).i("onDestroy: ")
        super.onDestroy()
        job.cancel()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Timber.tag(tag).i("onTaskRemoved: ")
        cancelIncomingNotification()
        torService.dispose()
        updateJob?.cancel()
        job.cancel()
        super.onTaskRemoved(rootIntent)
    }
}
