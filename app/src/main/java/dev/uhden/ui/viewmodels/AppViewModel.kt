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

package dev.uhden.ui.viewmodels

import android.content.SharedPreferences
import androidx.lifecycle.ViewModel
import dev.uhden.AnonConfig
import dev.uhden.model.WalletManager
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.InvalidPin
import dev.uhden.services.NOTIFICATION_ID
import dev.uhden.services.WalletStartupOutcome
import dev.uhden.services.WalletState
import dev.uhden.store.LogRepository
import dev.uhden.util.PinThrottle
import dev.uhden.util.SecureClipboard
import dev.uhden.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.inject
import timber.log.Timber

private const val TAG = "AppViewModel"

/**
 * Activity-scoped coordinator for opening the wallet and starting its service.
 *
 * It does not implement wallet behavior: [openWallet] delegates profile/PIN resolution and
 * Keystore handling to [AnonWalletHandler], resets session-scoped state (logs and
 * notifications), waits for the route and wallet startup outcome, and only then publishes
 * readiness and invokes [onReady]. Failure keeps the session locked, offline and faulted.
 */
class AppViewModel(
    private val walletState: WalletState,
    private val logRepository: LogRepository,
) : ViewModel() {
    private val walletHandler: AnonWalletHandler by inject(AnonWalletHandler::class.java)

    private val openMutex = Mutex()

    suspend fun openWallet(
        pin: String,
        prefs: SharedPreferences,
        onReady: () -> Unit,
    ): Boolean =
        openMutex.withLock {
            val lockGeneration = walletState.lockRequestGeneration
            val wallet =
                try {
                    withContext(Dispatchers.IO) { walletHandler.openWallet(pin) }
                } catch (_: InvalidPin) {
                    return@withLock false
                }
            var handedOff = false
            try {
                val profile = WalletSession.profile
                walletState.setProfile(profile)
                try {
                    // Logs are shared app state. Clear them for every successful unlock so a
                    // decoy session cannot read the legitimate wallet's history and a later
                    // legitimate session cannot read the decoy's. This deliberately discards
                    // previous-session diagnostics.
                    try {
                        logRepository.clear()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // A failed reset keeps diagnostics inaccessible without stranding funds.
                        Timber.tag(TAG).w("Diagnostic cleanup failed")
                    }
                } finally {
                    // Do not leave a previous profile's notification (or an old activity
                    // count) sitting in the system shade.
                    AnonConfig.context?.let { context ->
                        (
                            context.getSystemService(android.content.Context.NOTIFICATION_SERVICE)
                                as? android.app.NotificationManager
                        )?.cancel(NOTIFICATION_ID + 1)
                        // A copied address or signature must not cross into the other profile.
                        SecureClipboard.clear(context)
                    }
                }
                PinThrottle.reset(prefs)
                if (walletState.lockRequestGeneration != lockGeneration) {
                    // A lock arrived while the PIN open was resolving. Keep the latch and
                    // close the captured wallet in the cleanup path below.
                    return@withLock false
                }
                val outcome =
                    withContext(Dispatchers.IO) {
                        walletHandler.startServiceWithOutcome()
                    }
                if (outcome == WalletStartupOutcome.FAILED) {
                    return@withLock false
                }
                val ready =
                    withContext(Dispatchers.Main) {
                        check(WalletManager.instance?.wallet === wallet && WalletSession.profile == profile)
                        if (!walletState.completeFreshUnlock(
                                profile = profile,
                                expectedLockEpoch = lockGeneration,
                                expectOffline = outcome == WalletStartupOutcome.READY_OFFLINE,
                            )
                        ) {
                            false
                        } else {
                            handedOff = true
                            onReady()
                            true
                        }
                    }
                ready
            } finally {
                // Cancellation can also arrive on the return trip from Main.
                // Never close the wallet after the ready state has been published.
                if (!handedOff) {
                    withContext(NonCancellable + Dispatchers.IO) {
                        try {
                            walletHandler.abandonFailedWallet(wallet)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            Timber.tag(TAG).e("Interrupted unlock cleanup failed")
                        }
                    }
                }
            }
        }
}
