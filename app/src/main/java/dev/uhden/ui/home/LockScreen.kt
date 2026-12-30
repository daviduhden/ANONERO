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

package dev.uhden.ui.home

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.WalletManager
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.WalletState
import dev.uhden.ui.MainActivity
import dev.uhden.ui.onboard.LEGACY_PIN_MIN
import dev.uhden.ui.onboard.PinEntry
import dev.uhden.ui.onboard.PinPad
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.viewmodels.AppViewModel
import dev.uhden.util.PinThrottle
import dev.uhden.util.WALLET_PREFERENCES
import dev.uhden.util.WalletPinSession
import dev.uhden.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.qualifier.named
import timber.log.Timber

@Serializable
enum class LockScreenMode {
    OPEN_WALLET,
    LOCK_SCREEN,
    VERYFY_PIN,
}

@androidx.annotation.Keep
@Serializable
enum class LockScreenShortCut {
    HOME,
    RECEIVE,
    SEND,
}

private const val TAG = "LockScreen"

/**
 * PIN entry surface for opening a wallet, unlocking background sync, or verifying a PIN
 * before a sensitive settings action.
 *
 * The keypad is shuffled and attempts are throttled by [PinThrottle]. In `OPEN_WALLET` the
 * ViewModel resolves the PIN to MAIN or DECOY and opens the wallet. In `LOCK_SCREEN`,
 * [onUnLocked] hands the PIN to the activity for the background sync exit. The overlay
 * follows [WalletState.backgroundSyncFlow], which reflects the outcome of that exit.
 */
@Composable
internal fun LockScreen(
    modifier: Modifier = Modifier,
    mode: LockScreenMode = LockScreenMode.OPEN_WALLET,
    onCancel: (() -> Unit)? = null,
    onUnLocked: (String, LockScreenShortCut) -> Unit = { _, _ -> },
    onVerified: (WalletPinSession, String, LockScreenShortCut) -> Unit = { _, pin, shortcut -> onUnLocked(pin, shortcut) },
) {
    val prefs = koinInject<SharedPreferences>(named(WALLET_PREFERENCES))
    val walletState = koinInject<WalletState>()
    val walletHandler = koinInject<AnonWalletHandler>()
    val appViewModel: AppViewModel = koinViewModel()
    val scope = rememberCoroutineScope()
    val entry = remember(mode) { PinEntry(LEGACY_PIN_MIN) }
    var checkingPin by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }

    // Reading the gate can persist a rebased boot timestamp. Do not enable the
    // keypad before that IO finishes, or treat a storage failure as a zero wait.
    var lockedFor by remember { mutableLongStateOf(-1L) }
    var retry by remember { mutableIntStateOf(0) }
    var throttleUnavailable by remember { mutableStateOf(false) }
    LaunchedEffect(retry) {
        throttleUnavailable = false
        try {
            lockedFor = withContext(Dispatchers.IO) { PinThrottle.waitLeft(prefs) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throttleUnavailable = true
        }
    }
    LaunchedEffect(lockedFor > 0) {
        val until = SystemClock.elapsedRealtime() + lockedFor
        while (lockedFor > 0) {
            delay(1_000)
            lockedFor = (until - SystemClock.elapsedRealtime()).coerceAtLeast(0)
        }
    }

    fun editable(): Boolean = lockedFor == 0L && !checkingPin && !throttleUnavailable

    fun checkPin(shortCut: LockScreenShortCut) {
        if (!editable()) return
        val pin = entry.take() ?: return
        checkingPin = true
        error = null
        val profile = WalletSession.profile
        val owner = if (mode == LockScreenMode.OPEN_WALLET) null else WalletManager.instance?.wallet
        val freshUnlock = mode == LockScreenMode.LOCK_SCREEN && walletState.requiresFreshUnlock
        val pinScope = if (freshUnlock) walletHandler.scope else scope
        pinScope.launch(Dispatchers.IO) {
            var wait = 0L
            try {
                // A counted, persisted attempt is required even if a stale click
                // reaches this gate while a second screen is being recreated.
                wait = PinThrottle.tryAttempt(prefs)
                if (wait > 0) return@launch
                if (mode == LockScreenMode.OPEN_WALLET || freshUnlock) {
                    val opened =
                        appViewModel.openWallet(pin, prefs) {
                            onUnLocked(pin, shortCut)
                            MainActivity.requestNotificationServiceStart()
                        }
                    if (!opened) withContext(Dispatchers.Main) { error = R.string.incorrect_pin }
                } else {
                    val verified = owner?.let { WalletPinSession.verify(it, profile, prefs, pin) }
                    if (verified == null) {
                        withContext(Dispatchers.Main) { error = R.string.incorrect_pin }
                    } else {
                        PinThrottle.reset(prefs)
                        withContext(Dispatchers.Main) {
                            val unlocked = !walletState.backgroundSync && !walletState.backgroundSyncRunning
                            val allowed = if (mode == LockScreenMode.LOCK_SCREEN) walletState.backgroundSync else unlocked
                            if (verified.current() && allowed) {
                                onVerified(verified, pin, shortCut)
                            } else {
                                error = R.string.incorrect_pin
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Timber.tag(TAG).e("PIN verification failed")
                withContext(Dispatchers.Main) { error = R.string.pin_verification_failed }
            } finally {
                val remaining =
                    try {
                        if (wait > 0) wait else PinThrottle.waitLeft(prefs)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        -1L
                    }
                withContext(NonCancellable + Dispatchers.Main) {
                    lockedFor = remaining
                    throttleUnavailable = remaining < 0
                    checkingPin = false
                }
            }
        }
    }

    BackHandler(enabled = mode == LockScreenMode.LOCK_SCREEN) {}
    val title =
        when {
            lockedFor > 0 -> {
                val seconds = (lockedFor + 999) / 1000
                stringResource(R.string.pin_try_again_in, seconds / 60, seconds % 60)
            }

            mode == LockScreenMode.VERYFY_PIN -> {
                stringResource(R.string.enter_current_pin)
            }

            else -> {
                stringResource(R.string.unlock_wallet)
            }
        }
    PinPad(
        modifier = modifier,
        entry = entry,
        title = title,
        error =
            when {
                throttleUnavailable -> stringResource(R.string.pin_verification_failed)
                lockedFor > 0 -> null
                else -> error?.let { stringResource(it) }
            },
        checking = checkingPin || (lockedFor < 0 && !throttleUnavailable),
        inputEnabled = ::editable,
        shuffled = true,
        onEdit = { error = null },
        onConfirm = { checkPin(LockScreenShortCut.HOME) },
        navigation =
            if (onCancel == null) {
                null
            } else {
                {
                    IconButton(enabled = !checkingPin, onClick = onCancel) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel))
                    }
                }
            },
        actions = {
            if (throttleUnavailable) {
                TextButton(
                    onClick = { retry++ },
                    modifier = Modifier.heightIn(min = WalletLayout.touch),
                ) { Text(stringResource(R.string.retry)) }
            } else if (mode != LockScreenMode.VERYFY_PIN && entry.ready && editable()) {
                Row(horizontalArrangement = Arrangement.spacedBy(WalletLayout.section)) {
                    IconButton(modifier = Modifier.size(56.dp), onClick = { checkPin(LockScreenShortCut.RECEIVE) }) {
                        Icon(AnonIcons.ArrowDownLeft, contentDescription = stringResource(R.string.receive))
                    }
                    IconButton(modifier = Modifier.size(56.dp), onClick = { checkPin(LockScreenShortCut.SEND) }) {
                        Icon(AnonIcons.ArrowUpRight, contentDescription = stringResource(R.string.send))
                    }
                }
            }
        },
    )
}
