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

package dev.uhden.ui.home.settings

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.ContextCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.network.TransportController
import dev.uhden.services.AnonNeroService
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.NOTIFICATION_ID
import dev.uhden.services.TorService
import dev.uhden.services.WalletState
import dev.uhden.store.LogRepository
import dev.uhden.store.NodesRepository
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.util.SecureClipboard
import dev.uhden.util.ShakeConfig
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletProfileStore
import dev.uhden.util.WalletSession
import dev.uhden.util.backup.BackupHelper
import dev.uhden.util.commitEdit
import dev.uhden.util.rememberShakeController
import dev.uhden.util.shake
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import timber.log.Timber
import java.io.File
import java.io.IOException

private const val TAG = "SecureWipe"

/**
 * Executes a profile-scoped secure wipe after the handler verifies the profile passphrase.
 *
 * It stops the foreground service, closes the active wallet, removes only that profile's
 * files/Keystore secret/hashes, clears shared non-credential state (nodes, logs, cache), and
 * resets the PIN throttle. A failed wallet close aborts before removing profile data.
 */
class SecureWipeViewModel(
    private val anonWalletHandler: AnonWalletHandler,
    private val sharedPreferences: SharedPreferences,
    private val nodesRepository: NodesRepository,
    private val logRepository: LogRepository,
    private val transportController: TransportController,
    private val torService: TorService,
) : ViewModel() {
    private val _wipeProgressMessage = MutableLiveData<Int?>()
    val wipeProgressMessage: LiveData<Int?> = _wipeProgressMessage

    private val _wipeProgress = MutableLiveData(0.1f)
    val wipeProgress: LiveData<Float> = _wipeProgress

    internal enum class WipeResult { REJECTED, FAILED, COMPLETED }

    private var activeWipe: Deferred<WipeResult>? = null

    internal fun wipe(
        wallet: Wallet,
        profile: WalletProfile,
        passPhrase: String,
    ): Deferred<WipeResult> {
        activeWipe?.takeIf { !it.isCompleted }?.let { return it }
        return viewModelScope
            .async(Dispatchers.IO) {
                try {
                    withContext(NonCancellable) {
                        val manager = WalletManager.instance ?: return@withContext WipeResult.FAILED
                        _wipeProgressMessage.postValue(R.string.wiping_wallet)
                        if (!anonWalletHandler.wipe(wallet, profile, passPhrase)) {
                            _wipeProgressMessage.postValue(null)
                            return@withContext WipeResult.REJECTED
                        }

                        fun requireNoReplacement() {
                            check(manager.isManagedWalletIdle() && WalletManager.instance?.wallet == null) {
                                "Wallet session changed during wipe"
                            }
                        }
                        _wipeProgressMessage.postValue(R.string.wallet_cleared)
                        requireNoReplacement()
                        val context =
                            AnonConfig.context
                                ?: throw IOException("Application context unavailable")
                        context.stopService(Intent(context, AnonNeroService::class.java))
                        val notifications =
                            ContextCompat.getSystemService(context, NotificationManager::class.java)
                        notifications?.cancel(NOTIFICATION_ID)
                        notifications?.cancel(NOTIFICATION_ID + 1)
                        AnonConfig.context?.applicationContext?.let { SecureClipboard.clear(it) }
                        _wipeProgress.postValue(.6f)
                        _wipeProgressMessage.postValue(R.string.clearing_preferences)
                        // AnonWalletHandler.wipe removed only this profile's keys. Clearing the whole
                        // preference file here would delete the other profile's PIN gate and strand
                        // its wallet files, so only shared, non-credential state is cleared.
                        // Profile-scoped LWS, transport and active-node preferences were
                        // removed with the active profile. Keep only shared throttle state here;
                        // never remove the surviving profile's network or credential keys.
                        val cleared =
                            sharedPreferences.commitEdit {
                                remove("pin_attempts")
                                remove("pin_last_attempt")
                            }
                        check(cleared) { "Could not clear shared preferences" }
                        requireNoReplacement()
                        transportController.resetForWipe()
                        requireNoReplacement()
                        if (!torService.stopAndWait()) {
                            throw IOException("Embedded Tor did not stop before wipe")
                        }
                        deleteTorDirectory(File(context.filesDir, "tor"))
                        deleteTorDirectory(File(context.cacheDir, "tor"))
                        _wipeProgress.postValue(.7f)
                        if (!WalletProfileStore.anyWalletExists(context, sharedPreferences)) {
                            _wipeProgressMessage.postValue(R.string.clearing_nodes)
                            nodesRepository.clearAll()
                        }
                        requireNoReplacement()
                        _wipeProgressMessage.postValue(R.string.clearing_logs)
                        logRepository.clear()
                        _wipeProgressMessage.postValue(R.string.logs_cleared)
                        requireNoReplacement()
                        BackupHelper.cleanCacheDir()
                        AnonConfig.disposeState()
                        _wipeProgress.postValue(1f)
                        _wipeProgressMessage.postValue(R.string.wallet_wiped_successfully)
                        WipeResult.COMPLETED
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Timber.tag(TAG).e("Secure wipe failed")
                    _wipeProgressMessage.postValue(R.string.wipe_failed)
                    WipeResult.FAILED
                }
            }.also { activeWipe = it }
    }

    private fun deleteTorDirectory(directory: File) {
        if (directory.exists() && !directory.deleteRecursively()) {
            throw IOException("Could not remove Tor directory")
        }
        if (directory.exists()) {
            throw IOException("Could not remove Tor directory")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecureWipe(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
    requestClearScreen: (bool: Boolean) -> Unit = {},
    goToHome: () -> Unit = {},
) {
    val secureWipeViewModel = koinViewModel<SecureWipeViewModel>()
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val focusRequester = remember { FocusRequester() }
    var passPhraseDialog by remember { mutableStateOf(true) }
    var dialogSuspendedByLock by remember { mutableStateOf(false) }
    val passPhraseState = remember { TextFieldState() }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var wipeStarted by remember { mutableStateOf(false) }
    val errorShake = rememberShakeController()
    val scope = rememberCoroutineScope()
    val progressMessage by secureWipeViewModel.wipeProgressMessage.observeAsState(null)
    val wipeProgress by secureWipeViewModel.wipeProgress.observeAsState(.1f)
    val view = LocalView.current
    val activity = LocalActivity.current

    BackHandler(enabled = wipeStarted) {}

    val animatedProgress by animateFloatAsState(
        targetValue = wipeProgress,
        animationSpec =
            tween(
                durationMillis = 300, // animation duration
                delayMillis = 50, // delay before animation start
                easing = LinearOutSlowInEasing,
            ),
        label = "animatedProgress",
    )

    val backgroundBlur: Float by animateFloatAsState(
        if (passPhraseDialog) 6f else 0f,
        label = "blur-radius",
    )

    LaunchedEffect(locked) {
        if (locked) {
            dialogSuspendedByLock = passPhraseDialog && !wipeStarted
            passPhraseDialog = false
            passPhraseState.clearText()
            passPhraseState.undoState.clearHistory()
        } else if (dialogSuspendedByLock && !wipeStarted && errorRes == null) {
            dialogSuspendedByLock = false
            passPhraseDialog = true
        }
    }

    LaunchedEffect(passPhraseDialog, wipeStarted) {
        if (passPhraseDialog && !wipeStarted && !locked && !AnonConfig.viewOnly) {
            delay(100)
            focusRequester.requestFocus()
        }
    }

    fun clearWallet() {
        if (wipeStarted) return
        if (activity == null) return
        val wallet = WalletManager.instance?.wallet ?: return
        val profile = WalletSession.profile
        val candidate = if (AnonConfig.viewOnly) "" else passPhraseState.text.toString()
        wipeStarted = true
        errorRes = null
        requestClearScreen(false)
        scope.launch {
            try {
                when (secureWipeViewModel.wipe(wallet, profile, candidate).await()) {
                    SecureWipeViewModel.WipeResult.REJECTED -> {
                        errorRes = R.string.incorrect_passphrase
                        passPhraseState.clearText()
                        passPhraseState.undoState.clearHistory()
                        errorShake.shake(ShakeConfig(6, translateX = 5f))
                        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    }

                    SecureWipeViewModel.WipeResult.FAILED -> {
                        passPhraseDialog = false
                        passPhraseState.clearText()
                        passPhraseState.undoState.clearHistory()
                        errorRes = R.string.wipe_failed
                    }

                    SecureWipeViewModel.WipeResult.COMPLETED -> {
                        passPhraseDialog = false
                        passPhraseState.clearText()
                        passPhraseState.undoState.clearHistory()
                        val idle = withContext(Dispatchers.IO) { WalletManager.instance?.isManagedWalletIdle() == true }
                        if (idle && WalletManager.instance?.wallet == null) {
                            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                            goToHome()
                        } else {
                            errorRes = R.string.wipe_failed
                        }
                    }
                }
            } finally {
                wipeStarted = false
                requestClearScreen(true)
            }
        }
    }

    if (passPhraseDialog && !wipeStarted && !locked) {
        CenteredAlertDialog(
            modifier =
                Modifier
                    .shake(errorShake)
                    .border(
                        1.dp,
                        color =
                            MaterialTheme.colorScheme.onBackground.copy(
                                alpha = .2f,
                            ),
                        shape = MaterialTheme.shapes.medium,
                    ),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            properties =
                DialogProperties(
                    securePolicy = SecureFlagPolicy.SecureOn,
                    dismissOnClickOutside = false,
                    dismissOnBackPress = false,
                ),
            title = {
                Column {
                    Text(
                        text = stringResource(id = R.string.securely_wipe_title),
                        style =
                            MaterialTheme.typography.titleSmall.copy(
                                fontSize = 18.sp,
                            ),
                    )
                    Spacer(Modifier.padding(12.dp))
                    Text(
                        text = stringResource(id = R.string.securely_wipe_warning),
                        style =
                            MaterialTheme.typography.bodyMedium.copy(),
                    )
                    Spacer(Modifier.padding(8.dp))
                    Text(
                        text =
                            stringResource(
                                id =
                                    if (AnonConfig.viewOnly) {
                                        R.string.securely_wipe_view_only_hint
                                    } else {
                                        R.string.securely_wipe_passphrase_prompt
                                    },
                            ),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Light,
                    )
                }
            },
            text = {
                if (!AnonConfig.viewOnly) {
                    OutlinedSecureTextField(
                        state = passPhraseState,
                        label = { Text(stringResource(R.string.passphrase)) },
                        shape = MaterialTheme.shapes.small,
                        colors =
                            OutlinedTextFieldDefaults.colors(
                                focusedTextColor = MaterialTheme.colorScheme.onBackground,
                                unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                            ),
                        textObfuscationMode = TextObfuscationMode.Hidden,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester),
                        keyboardOptions =
                            KeyboardOptions(
                                imeAction = ImeAction.Done,
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false,
                            ),
                        onKeyboardAction = { clearWallet() },
                    )
                }
            },
            onDismissRequest = {
                passPhraseDialog = false
            },
            confirmButton = {
                Button(
                    shape = MaterialTheme.shapes.small,
                    border =
                        BorderStroke(
                            1.dp,
                            color = MaterialTheme.colorScheme.onError,
                        ),
                    colors =
                        ButtonDefaults.buttonColors(
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                        ),
                    onClick = {
                        clearWallet()
                    },
                ) { Text(stringResource(id = R.string.wipe)) }
            },
            dismissButton = {
                Button(
                    onClick = {
                        dialogSuspendedByLock = false
                        passPhraseDialog = false
                        scope.launch {
                            delay(300)
                            onBackPress.invoke()
                        }
                    },
                    shape = MaterialTheme.shapes.small,
                    border =
                        BorderStroke(
                            1.dp,
                            color = MaterialTheme.colorScheme.outline,
                        ),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.background,
                        ),
                ) {
                    Text(
                        stringResource(id = R.string.cancel),
                        style =
                            MaterialTheme.typography.bodyMedium.copy(
                                color =
                                    MaterialTheme.colorScheme.onBackground.copy(
                                        alpha = 0.8f,
                                    ),
                            ),
                    )
                }
            },
        )
    }

    Scaffold(
        Modifier.blur(
            backgroundBlur.dp,
        ),
    ) {
        Column(
            Modifier
                .padding(it)
                .padding(0.dp)
                .fillMaxSize(),
            Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (progressMessage != null && errorRes == null) {
                Box(
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.size(320.dp),
                    )
                    Text(
                        progressMessage?.let { stringResource(it) } ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        modifier =
                            Modifier.align(
                                Alignment.Center,
                            ),
                    )
                }
            }
            errorRes?.let { wipeError ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        stringResource(wipeError),
                        style =
                            MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.error,
                            ),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                    AnonOutlineButton(onClick = onBackPress) {
                        Text(stringResource(R.string.back))
                    }
                }
            }
        }
    }
}

@Preview(device = "id:pixel_5")
@Composable
private fun SecureWipePrev() {
    AnonNeroTheme {
        SecureWipe()
    }
}
