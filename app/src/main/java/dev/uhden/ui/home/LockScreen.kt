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
import android.util.Log
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.twotone.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.WalletManager
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.WalletState
import dev.uhden.ui.MainActivity
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.viewmodels.AppViewModel
import dev.uhden.util.PinThrottle
import dev.uhden.util.ShakeConfig
import dev.uhden.util.WALLET_PREFERENCES
import dev.uhden.util.WalletPinSession
import dev.uhden.util.WalletSession
import dev.uhden.util.rememberShakeController
import dev.uhden.util.shake
import dev.uhden.util.shuffleExcept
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
import java.util.concurrent.atomic.AtomicBoolean

const val BACKSPACE_KEY = -2
const val CONFIRM_KEY = -3
val keys =
    listOf(
        1,
        2,
        3,
        4,
        5,
        6,
        7,
        8,
        9,
        BACKSPACE_KEY,
        0,
        CONFIRM_KEY,
    )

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
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LockScreen(
    modifier: Modifier = Modifier,
    mode: LockScreenMode = LockScreenMode.OPEN_WALLET,
    onCancel: (() -> Unit)? = null,
    onUnLocked: (String, LockScreenShortCut) -> Unit = { _, _ -> },
    onVerified: (WalletPinSession, String, LockScreenShortCut) -> Unit = { _, pin, shortcut -> onUnLocked(pin, shortcut) },
) {
    val view = LocalView.current
    val activity = LocalActivity.current
    val prefs = koinInject<SharedPreferences>(named(WALLET_PREFERENCES))
    val currentPin = remember { mutableStateListOf<Int>() }
    val checkingPin = remember { AtomicBoolean(false) }
    var pinError by remember { mutableStateOf(false) }
    var pinKeys by remember { mutableStateOf(keys) }
    val walletState = koinInject<WalletState>()
    val walletHandler = koinInject<AnonWalletHandler>()
    val errorColor: Color by animateColorAsState(
        if (pinError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
        label = "error_anim",
    )
    val errorShake = rememberShakeController()
    val scope = rememberCoroutineScope()
    val appViewModel: AppViewModel = koinViewModel()
    val pinDigitsState = pluralStringResource(R.plurals.pin_digits_entered, currentPin.size, currentPin.size)

    LaunchedEffect(true) {
        pinKeys = keys.shuffleExcept(keys.indexOf(BACKSPACE_KEY), keys.indexOf(CONFIRM_KEY))
    }

    // ms left on a PIN wait: read once (a wait outlives a restart; off the main thread, since a
    // reboot makes it write), then counted down on the boot clock -- nothing runs without a wait
    var lockedFor by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        lockedFor = withContext(Dispatchers.IO) { PinThrottle.waitLeft(prefs) }
    }
    LaunchedEffect(lockedFor > 0) {
        val until = SystemClock.elapsedRealtime() + lockedFor
        while (lockedFor > 0) {
            delay(1_000)
            lockedFor = (until - SystemClock.elapsedRealtime()).coerceAtLeast(0)
        }
    }

    fun showError() {
        currentPin.clear()
        errorShake.shake(
            ShakeConfig(
                6,
                translateX = 5f,
            ),
        )
        scope.launch {
            pinError = true
            repeat(6) {
                delay(50)
                view.performHapticFeedback(
                    HapticFeedbackConstants.CONTEXT_CLICK,
                )
            }
            delay(1200)
            pinError = false
        }
    }

    fun checkPin(shortCut: LockScreenShortCut) {
        if (lockedFor > 0) return
        val pin = currentPin.joinToString(separator = "")
        if (pin.length >= 4) {
            if (!checkingPin.compareAndSet(false, true)) return
            val profile = WalletSession.profile
            val owner = if (mode == LockScreenMode.OPEN_WALLET) null else WalletManager.instance?.wallet
            val freshUnlock = mode == LockScreenMode.LOCK_SCREEN && walletState.requiresFreshUnlock
            val pinScope = if (freshUnlock) walletHandler.scope else scope
            pinScope
                .launch(Dispatchers.IO) {
                    var wait = 0L
                    try {
                        // Verify the PIN only after persisting the counted attempt.
                        wait = PinThrottle.tryAttempt(prefs)
                        if (wait > 0) {
                            withContext(Dispatchers.Main) { showError() }
                            return@launch
                        }
                        if (mode == LockScreenMode.OPEN_WALLET) {
                            val opened =
                                appViewModel.openWallet(pin, prefs) {
                                    onUnLocked(pin, shortCut)
                                    (activity as? MainActivity)?.startNotificationService()
                                }
                            if (!opened) withContext(Dispatchers.Main) { showError() }
                        } else if (freshUnlock) {
                            val opened =
                                appViewModel.openWallet(pin, prefs) {
                                    if (shortCut != LockScreenShortCut.HOME) walletState.emitUnlockShortcut(shortCut)
                                    (activity as? MainActivity)?.startNotificationService()
                                }
                            if (!opened) withContext(Dispatchers.Main) { showError() }
                        } else {
                            val verified = owner?.let { WalletPinSession.verify(it, profile, prefs, pin) }
                            if (verified == null) {
                                withContext(Dispatchers.Main) { showError() }
                            } else {
                                PinThrottle.reset(prefs)
                                withContext(Dispatchers.Main) {
                                    val unlocked = !walletState.backgroundSync && !walletState.backgroundSyncRunning
                                    val allowed = mode == LockScreenMode.LOCK_SCREEN || unlocked
                                    if (verified.current() && allowed) {
                                        onVerified(verified, pin, shortCut)
                                    } else {
                                        showError()
                                    }
                                }
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        Timber.tag(TAG).e("PIN verification failed")
                        withContext(Dispatchers.Main) { showError() }
                    } finally {
                        val remaining =
                            if (wait > 0) {
                                wait
                            } else {
                                runCatching { PinThrottle.waitLeft(prefs) }.getOrDefault(0L)
                            }
                        withContext(NonCancellable + Dispatchers.Main) { lockedFor = remaining }
                    }
                }.invokeOnCompletion { checkingPin.set(false) }
        } else {
            showError()
        }
    }

    // The activity-level background-sync lock is a full-screen overlay; system Back
    // must not reach the wallet destination underneath. In dialog/settings uses, the
    // hosting Dialog keeps control of Back.
    BackHandler(enabled = mode == LockScreenMode.LOCK_SCREEN) {}

    Scaffold(modifier = modifier) { paddingValues ->
        Column(
            modifier =
                Modifier
                    .padding(paddingValues)
                    .fillMaxSize(),
            verticalArrangement = Arrangement.SpaceAround,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (onCancel != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.Start,
                ) {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel))
                    }
                }
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .weight(.2f),
                horizontalArrangement = Arrangement.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_anon),
                        contentDescription = stringResource(R.string.app_logo, stringResource(R.string.app_name)),
                        modifier =
                            Modifier
                                .size(200.dp),
                    )
                    Spacer(modifier = Modifier.height(32.dp))
                }
                Spacer(modifier = Modifier)
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(modifier = Modifier.padding(top = 24.dp))
                Text(
                    if (lockedFor > 0) {
                        val seconds = (lockedFor + 999) / 1000
                        stringResource(R.string.pin_try_again_in, seconds / 60, seconds % 60)
                    } else if (mode == LockScreenMode.VERYFY_PIN) {
                        stringResource(R.string.enter_current_pin)
                    } else {
                        stringResource(R.string.unlock_wallet)
                    },
                )
                Spacer(modifier = Modifier.padding(top = 12.dp))
                Row(
                    Modifier
                        .height(24.dp)
                        .semantics { stateDescription = pinDigitsState }
                        .shake(errorShake),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(currentPin.size) {
                        Box(
                            modifier =
                                Modifier
                                    .size(18.dp)
                                    .animateContentSize()
                                    .clip(RoundedCornerShape(50))
                                    .background(errorColor)
                                    .padding(horizontal = 24.dp),
                        ) { }
                    }
                }
                if (pinError && lockedFor == 0L) {
                    Spacer(Modifier.padding(top = 8.dp))
                    Text(
                        stringResource(R.string.incorrect_pin),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
            }
            Column(
                modifier =
                    Modifier
                        .weight(.8f)
                        .wrapContentHeight()
                        .alpha(if (lockedFor > 0) 0.4f else 1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LazyVerticalGrid(
                    modifier =
                        Modifier
                            .padding(horizontal = 24.dp, vertical = 0.dp),
                    columns = GridCells.Fixed(3),
                    verticalArrangement = Arrangement.Top,
                    horizontalArrangement = Arrangement.Center,
                    contentPadding =
                        PaddingValues(
                            vertical = 8.dp,
                        ),
                ) {
                    items(pinKeys.size) { index ->
                        val key = pinKeys[index]
                        if (currentPin.size == 0 && key == BACKSPACE_KEY) {
                            return@items
                        }
                        if (currentPin.size < 4 && key == CONFIRM_KEY) {
                            return@items
                        }
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(shape = CircleShape)
                                    .semantics { role = Role.Button }
                                    .combinedClickable(
                                        onClick = {
                                            if (lockedFor > 0) return@combinedClickable
                                            if (key == BACKSPACE_KEY && currentPin.isNotEmpty()) {
                                                currentPin.removeAt(currentPin.size - 1)
                                            } else if (key == CONFIRM_KEY) {
                                                checkPin(LockScreenShortCut.HOME)
                                            } else {
                                                if (currentPin.size < 12) {
                                                    currentPin.add(key)
                                                }
                                            }
                                            view.performHapticFeedback(
                                                HapticFeedbackConstants.KEYBOARD_TAP,
                                            )
                                        },
                                        onLongClick = {
                                            if (key == BACKSPACE_KEY) {
                                                currentPin.clear()
                                                view.performHapticFeedback(
                                                    HapticFeedbackConstants.LONG_PRESS,
                                                )
                                            }
                                        },
                                    ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            if (key == -2 || key == -3) {
                                return@items Icon(
                                    imageVector =
                                        if (key == -2) AnonIcons.Backspace else Icons.TwoTone.Check,
                                    tint = MaterialTheme.colorScheme.onBackground,
                                    contentDescription =
                                        stringResource(
                                            if (key == BACKSPACE_KEY) R.string.a11y_backspace else R.string.confirm,
                                        ),
                                    modifier =
                                        Modifier
                                            .size(28.dp),
                                )
                            }
                            Text(
                                text = "$key",
                                style = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.ExtraBold,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                if (mode != LockScreenMode.VERYFY_PIN && currentPin.size >= 4 && lockedFor == 0L) {
                    Row(
                        modifier = Modifier.wrapContentHeight(),
                    ) {
                        IconButton(
                            modifier = Modifier.size(56.dp),
                            onClick = {
                                checkPin(LockScreenShortCut.RECEIVE)
                            },
                        ) {
                            Icon(
                                AnonIcons.ArrowDownLeft,
                                contentDescription = stringResource(R.string.receive),
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        Spacer(Modifier.width(24.dp))
                        IconButton(
                            modifier = Modifier.size(56.dp),
                            onClick = {
                                checkPin(LockScreenShortCut.SEND)
                            },
                        ) {
                            Icon(
                                AnonIcons.ArrowUpRight,
                                tint = MaterialTheme.colorScheme.primary,
                                contentDescription = stringResource(R.string.send),
                                modifier = Modifier.size(32.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, device = "id:pixel_8")
@Composable
private fun SetupNodeComposablePreview() {
    AnonNeroTheme {
        LockScreen()
    }
}
