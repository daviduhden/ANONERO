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
import android.content.Intent
import android.content.SharedPreferences
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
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
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.util.SecureClipboard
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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

    // Retain the operation until the current screen observes its terminal result.
    // A replacement composition must neither resubmit nor lose a completed wipe.
    private var activeWipe: Deferred<WipeResult>? by mutableStateOf(null)
    internal val pending: Deferred<WipeResult>? get() = activeWipe
    internal var result: WipeResult? by mutableStateOf(null)
        private set

    internal fun finish(
        operation: Deferred<WipeResult>,
        outcome: WipeResult,
    ) {
        if (operation !== activeWipe) return
        result = outcome
        activeWipe = null
    }

    internal fun wipe(
        wallet: Wallet,
        profile: WalletProfile,
        passPhrase: String,
    ): Deferred<WipeResult> {
        activeWipe?.let { return it }
        result = null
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
                        requireNoReplacement()
                        _wipeProgress.postValue(1f)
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

@Composable
fun SecureWipe(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
    requestClearScreen: (bool: Boolean) -> Unit = {},
    goToHome: () -> Unit = {},
) {
    val model = koinViewModel<SecureWipeViewModel>()
    val walletState = koinInject<WalletState>()
    val dialogSuspendedByLock by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val operation = model.pending
    val result = model.result
    val progressMessage by model.wipeProgressMessage.observeAsState(null)
    val wipeProgress by model.wipeProgress.observeAsState(.1f)
    val view = LocalView.current
    val failed = result == SecureWipeViewModel.WipeResult.FAILED
    val completed = result == SecureWipeViewModel.WipeResult.COMPLETED

    fun leave() {
        // Cleanup may fail after the native wallet has already closed.
        if (WalletManager.instance?.wallet == null) goToHome() else onBackPress()
    }

    BackHandler {
        if (model.pending == null && !completed && !dialogSuspendedByLock) leave()
    }

    LaunchedEffect(operation) {
        if (operation == null) return@LaunchedEffect
        requestClearScreen(false)
        val outcome =
            try {
                operation.await()
            } catch (cancelled: CancellationException) {
                // A disposed screen leaves the retained operation for its successor.
                // If only the worker was canceled, surface an explicit failure.
                currentCoroutineContext().ensureActive()
                SecureWipeViewModel.WipeResult.FAILED
            }
        val checked =
            when (outcome) {
                SecureWipeViewModel.WipeResult.COMPLETED -> {
                    val idle = withContext(Dispatchers.IO) { WalletManager.instance?.isManagedWalletIdle() == true }
                    if (idle && WalletManager.instance?.wallet == null) outcome else SecureWipeViewModel.WipeResult.FAILED
                }

                SecureWipeViewModel.WipeResult.REJECTED -> {
                    if (AnonConfig.viewOnly) SecureWipeViewModel.WipeResult.FAILED else outcome
                }

                SecureWipeViewModel.WipeResult.FAILED -> {
                    outcome
                }
            }
        model.finish(operation, checked)
    }
    LaunchedEffect(completed) {
        if (completed) {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            goToHome()
        }
    }

    if (operation == null && !failed && !completed && !dialogSuspendedByLock) {
        val wallet = remember { WalletManager.instance?.wallet }
        val profile = remember { WalletSession.profile }
        if (wallet != null && WalletManager.instance?.wallet === wallet && WalletSession.profile == profile) {
            WipeConfirmationDialog(
                viewOnly = AnonConfig.viewOnly,
                rejected = result == SecureWipeViewModel.WipeResult.REJECTED,
                onCancel = { if (model.pending == null) onBackPress() },
                onWipe = { candidate ->
                    if (model.pending == null && !walletState.backgroundSync && !walletState.backgroundSyncRunning &&
                        WalletManager.instance?.wallet === wallet && WalletSession.profile == profile
                    ) {
                        model.wipe(wallet, profile, candidate)
                    } else if (model.pending == null && !walletState.backgroundSync) {
                        leave()
                    }
                },
            )
            return
        }
    }

    if (dialogSuspendedByLock) return
    val animatedProgress by animateFloatAsState(
        targetValue = wipeProgress,
        animationSpec = tween(durationMillis = 300, easing = LinearOutSlowInEasing),
        label = "wipe-progress",
    )
    Scaffold(modifier = modifier) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(WalletLayout.gutter),
            verticalArrangement = Arrangement.spacedBy(WalletLayout.gap, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val message =
                when {
                    completed -> R.string.wallet_wiped_successfully
                    operation != null -> progressMessage ?: R.string.wiping_wallet
                    else -> R.string.wipe_failed
                }
            Text(
                stringResource(message),
                style = MaterialTheme.typography.bodyLarge,
                color = if (operation != null || completed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = WalletLayout.maxWidth).semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (operation != null) {
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier.widthIn(max = WalletLayout.maxWidth).fillMaxWidth(),
                )
            } else if (!completed) {
                AnonOutlineButton(modifier = Modifier.widthIn(max = WalletLayout.maxWidth), onClick = ::leave) {
                    Text(stringResource(R.string.back))
                }
            }
        }
    }
}

/** A keyboard action can dismiss input, but only the explicit button can erase data. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WipeConfirmationDialog(
    viewOnly: Boolean,
    rejected: Boolean,
    onCancel: () -> Unit,
    onWipe: (String) -> Unit,
) {
    val passPhraseState = remember { TextFieldState() }
    var acknowledged by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    val view = LocalView.current
    val errorShake = rememberShakeController()
    DisposableEffect(Unit) {
        onDispose {
            passPhraseState.clearText()
            passPhraseState.undoState.clearHistory()
        }
    }
    LaunchedEffect(rejected) { if (rejected) errorShake.shake(view) }

    fun cancel() {
        if (submitted) return
        submitted = true
        onCancel()
    }

    CenteredAlertDialog(
        modifier = Modifier.shake(errorShake),
        properties =
            DialogProperties(
                securePolicy = SecureFlagPolicy.SecureOn,
                dismissOnClickOutside = false,
            ),
        onDismissRequest = ::cancel,
        title = { Text(stringResource(R.string.securely_wipe_title), style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
                if (rejected && passPhraseState.text.isEmpty()) {
                    Text(
                        stringResource(R.string.incorrect_passphrase),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
                Text(stringResource(R.string.securely_wipe_warning), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.wipe_limits),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(if (viewOnly) R.string.securely_wipe_view_only_hint else R.string.securely_wipe_passphrase_prompt),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!viewOnly) {
                    val focus = LocalFocusManager.current
                    OutlinedSecureTextField(
                        state = passPhraseState,
                        label = { Text(stringResource(R.string.passphrase)) },
                        enabled = !submitted,
                        isError = rejected && passPhraseState.text.isEmpty(),
                        textObfuscationMode = TextObfuscationMode.Hidden,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions =
                            KeyboardOptions(
                                imeAction = ImeAction.Done,
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false,
                            ),
                        onKeyboardAction = { focus.clearFocus() },
                    )
                }
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = WalletLayout.touch)
                            .toggleable(
                                value = acknowledged,
                                enabled = !submitted,
                                role = Role.Checkbox,
                                onValueChange = { acknowledged = it },
                            ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(WalletLayout.gap),
                ) {
                    Checkbox(checked = acknowledged, onCheckedChange = null)
                    Text(
                        stringResource(if (viewOnly) R.string.wipe_signer_verified else R.string.wipe_recovery_verified),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                modifier = Modifier.heightIn(min = WalletLayout.touch),
                enabled = acknowledged && !submitted,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                onClick = {
                    if (acknowledged && !submitted) {
                        submitted = true
                        onWipe(if (viewOnly) "" else passPhraseState.text.toString())
                    }
                },
            ) { Text(stringResource(R.string.wipe)) }
        },
        dismissButton = {
            TextButton(
                modifier = Modifier.heightIn(min = WalletLayout.touch),
                enabled = !submitted,
                onClick = ::cancel,
            ) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Preview(device = "id:pixel_5")
@Composable
private fun SecureWipePrev() {
    AnonNeroTheme {
        WipeConfirmationDialog(viewOnly = false, rejected = false, onCancel = {}, onWipe = {})
    }
}
