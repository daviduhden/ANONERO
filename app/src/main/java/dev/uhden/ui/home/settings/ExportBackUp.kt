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

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.services.WalletState
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.components.walletContentWidth
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
import dev.uhden.util.Formats
import dev.uhden.util.WalletProfile
import dev.uhden.util.backup.BackupHelper
import dev.uhden.util.backup.BackupPassword
import dev.uhden.util.backup.BackupSizeException
import dev.uhden.util.backup.copyBackupBytes
import dev.uhden.util.backup.requireBackupSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import org.koin.java.KoinJavaComponent.inject
import timber.log.Timber
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

private const val TAG = "ExportBackUp"

/** One document picker launch authorizes only the same in-memory archive, once. */
internal class BackupPicker<T : Any> {
    private var selected by mutableStateOf<T?>(null)
    val waiting get() = selected != null

    fun claim(item: T): Boolean {
        if (waiting) return false
        selected = item
        return true
    }

    fun consume(current: T?): T? {
        val requested = selected
        selected = null
        return requested?.takeIf { it === current }
    }
}

internal class PreparedBackup(
    val file: File,
    val size: Long,
)

private fun discardScratch(file: File) {
    // The helper creates a private parent directory per attempt. Never delete its siblings.
    try {
        Files.deleteIfExists(file.toPath())
        file.parentFile?.delete()
    } catch (_: Exception) {
        Timber.tag(TAG).w("Backup scratch cleanup failed")
    }
}

/**
 * The navigation entry owns generation, the picker grant and any active write, including
 * during rotation. A lock or account transition revokes them without waiting for a provider.
 * Passwords and URIs are never written to Android saved state.
 */
class ExportBackUpViewModel : ViewModel() {
    private val walletState: WalletState by inject(WalletState::class.java)
    private val owner = walletState.accountOwner.value
    private val submitting = mutableStateOf(false)
    private val picker = BackupPicker<PreparedBackup>()
    private var operation: Job? = null
    private var cleanup: Job? = null

    internal val creating get() = submitting.value
    internal val waiting get() = picker.waiting
    internal var prepared by mutableStateOf<PreparedBackup?>(null)
        private set
    internal var saving by mutableStateOf(false)
        private set
    internal var saved by mutableStateOf(false)
        private set
    internal var failure by mutableStateOf<Int?>(null)
        private set

    internal fun current(): Boolean =
        !AnonConfig.viewOnly && owner != null && owner.profile == WalletProfile.MAIN &&
            walletState.isCurrentAccount(owner)

    internal fun discardBackup() {
        picker.consume(null)
        operation?.cancel()
        operation = null
        cleanup?.cancel()
        cleanup = null
        prepared = null
        submitting.value = false
        saving = false
        saved = false
        failure = null
    }

    internal fun createBackUp(
        passPhrase: String,
        archivePassword: String,
    ) {
        if (submitting.value == true || prepared != null || saved || !current()) return
        if (!BackupPassword.accepts(passPhrase, archivePassword)) return
        submitting.value = true
        failure = null
        operation =
            viewModelScope.launch {
                var generated: File? = null
                try {
                    val result =
                        withContext(Dispatchers.IO) {
                            check(current())
                            val path =
                                BackupHelper.createBackUp(
                                    passPhrase,
                                    archivePassword,
                                    checkNotNull(AnonConfig.context),
                                    checkNotNull(owner).wallet,
                                )
                            val file = File(path)
                            generated = file
                            PreparedBackup(file, requireBackupSize(file, BackupHelper.MAX_ENCRYPTED_BACKUP_BYTES))
                        }
                    if (!current()) return@launch
                    retain(result)
                    generated = null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: BackupSizeException) {
                    if (isActive && current()) failure = R.string.backup_size_limit
                } catch (_: Exception) {
                    if (isActive && current()) failure = R.string.backup_failed_generic
                } finally {
                    if (isActive) submitting.value = false
                    generated?.let { file -> withContext(NonCancellable + Dispatchers.IO) { discardScratch(file) } }
                }
            }
    }

    // The cleanup job captures only the prepared archive, never the creation credentials.
    private fun retain(backup: PreparedBackup) {
        cleanup =
            viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable + Dispatchers.IO) { discardScratch(backup.file) }
                }
            }
        prepared = backup
    }

    internal fun beginPicker(backup: PreparedBackup): Boolean {
        if (prepared !== backup || !current() || saving || saved || !picker.claim(backup)) return false
        failure = null
        return true
    }

    internal fun pickerFailed() {
        if (picker.consume(prepared) != null && current()) failure = R.string.could_not_save_file
    }

    internal fun saveTo(
        uri: Uri?,
        resolver: ContentResolver,
    ) {
        val backup = picker.consume(prepared) ?: return
        if (uri == null) return
        if (!current() || saving || saved || uri.scheme != ContentResolver.SCHEME_CONTENT) {
            failure = R.string.could_not_save_file
            return
        }
        saving = true
        failure = null
        operation =
            viewModelScope.launch {
                var providerOpened = false
                try {
                    withContext(Dispatchers.IO) {
                        fun checkCurrent() {
                            ensureActive()
                            check(current() && prepared === backup)
                        }
                        checkCurrent()
                        check(requireBackupSize(backup.file, BackupHelper.MAX_ENCRYPTED_BACKUP_BYTES) == backup.size)
                        // Open the exact private source before the external provider may truncate a destination.
                        Files.newInputStream(backup.file.toPath(), LinkOption.NOFOLLOW_LINKS).use { input ->
                            checkCurrent()
                            providerOpened = true
                            checkNotNull(resolver.openOutputStream(uri)).use { output ->
                                copyBackupBytes(input, output, backup.size, backup.size, ::checkCurrent)
                            }
                        }
                        checkCurrent()
                    }
                    if (current() && prepared === backup) {
                        saved = true
                        prepared = null
                        cleanup?.cancel()
                        cleanup = null
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (isActive && current() && prepared === backup) {
                        failure = if (providerOpened) R.string.backup_partial_save else R.string.could_not_save_file
                    }
                } finally {
                    if (isActive) saving = false
                }
            }
    }

    init {
        viewModelScope.launch {
            combine(walletState.accountOwner, walletState.backgroundSyncFlow) { account, locked ->
                account != owner || locked
            }.collect { revoked ->
                if (revoked) discardBackup()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportBackUp(onBackPress: () -> Unit = {}) {
    val vm = viewModel<ExportBackUpViewModel>()
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val owner by walletState.accountOwner.collectAsState()
    val eligible = owner != null && !locked && vm.current()
    val context = LocalContext.current
    val passPhraseState = remember { TextFieldState() }
    val passwordState = remember { TextFieldState() }
    val confirmPassPhraseState = remember { TextFieldState() }
    val focusRequester = remember { FocusRequester() }
    val prepared = vm.prepared
    val failure = vm.failure
    val busy = vm.creating || vm.saving || vm.waiting
    val passPhraseDialog = eligible && !vm.creating && prepared == null && !vm.saved
    val saveBackup =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/octet-stream"),
        ) { uri -> vm.saveTo(uri, context.applicationContext.contentResolver) }

    fun clearCredentials() {
        for (field in listOf(passPhraseState, passwordState, confirmPassPhraseState)) {
            field.clearText()
            field.undoState.clearHistory()
        }
    }

    fun closeScreen() {
        // Keep a backup write or open picker alive so its result is reported instead of discarded.
        if (vm.creating || vm.saving || vm.waiting) return
        clearCredentials()
        vm.discardBackup()
        onBackPress()
    }

    DisposableEffect(Unit) {
        onDispose { clearCredentials() }
    }
    LaunchedEffect(eligible) {
        if (!eligible) {
            clearCredentials()
            vm.discardBackup()
        }
    }
    BackHandler { closeScreen() }
    if (locked) return

    if (passPhraseDialog) {
        val mismatch =
            confirmPassPhraseState.text.isNotEmpty() &&
                !passwordState.text.contentEquals(confirmPassPhraseState.text)
        val ready =
            BackupPassword.accepts(passPhraseState.text, passwordState.text) &&
                passwordState.text.contentEquals(confirmPassPhraseState.text)

        fun submit() {
            if (!ready || !vm.current()) return
            val candidate = passPhraseState.text.toString()
            val password = passwordState.text.toString()
            if (!BackupPassword.accepts(candidate, password) || !password.contentEquals(confirmPassPhraseState.text)) return
            vm.createBackUp(candidate, password)
            clearCredentials()
        }

        CenteredAlertDialog(
            properties =
                DialogProperties(
                    securePolicy = SecureFlagPolicy.SecureOn,
                    dismissOnBackPress = !busy,
                    dismissOnClickOutside = false,
                ),
            title = { Text(stringResource(R.string.encrypted_backup)) },
            text = {
                Column(
                    modifier = Modifier.imePadding().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
                ) {
                    if (failure != null) BackupError(failure)
                    Text(stringResource(R.string.backup_password_policy))
                    OutlinedSecureTextField(
                        state = passPhraseState,
                        label = { Text(stringResource(R.string.original_seed_passphrase)) },
                        textObfuscationMode = TextObfuscationMode.Hidden,
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                        keyboardOptions =
                            KeyboardOptions(
                                imeAction = ImeAction.Next,
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false,
                            ),
                    )
                    OutlinedSecureTextField(
                        state = passwordState,
                        label = { Text(stringResource(R.string.archive_password)) },
                        textObfuscationMode = TextObfuscationMode.Hidden,
                        keyboardOptions =
                            KeyboardOptions(
                                imeAction = ImeAction.Next,
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false,
                            ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedSecureTextField(
                        state = confirmPassPhraseState,
                        label = { Text(stringResource(R.string.confirm_archive_password)) },
                        textObfuscationMode = TextObfuscationMode.Hidden,
                        isError = mismatch,
                        supportingText = { if (mismatch) BackupError(R.string.passphrases_do_not_match) },
                        keyboardOptions =
                            KeyboardOptions(
                                imeAction = ImeAction.Done,
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false,
                            ),
                        onKeyboardAction = { submit() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    LaunchedEffect(Unit) { focusRequester.requestFocus() }
                }
            },
            onDismissRequest = ::closeScreen,
            confirmButton = {
                Button(enabled = ready && !busy, onClick = ::submit) { Text(stringResource(R.string.create)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = ::closeScreen) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = ::closeScreen, enabled = !busy) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                title = { Text(stringResource(R.string.encrypted_backup)) },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .walletContentWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(WalletLayout.gutter),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(WalletLayout.gutter),
        ) {
            when {
                AnonConfig.viewOnly -> {
                    BackupError(R.string.backup_unavailable_view_only)
                }

                !eligible -> {
                    BackupError(R.string.wallet_operation_failed)
                }

                vm.creating || vm.saving -> {
                    CircularProgressIndicator()
                    Text(
                        stringResource(if (vm.creating) R.string.generating_backup else R.string.backup_saving),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    if (vm.saving) Text(stringResource(R.string.backup_provider_warning))
                }

                vm.saved -> {
                    Text(
                        stringResource(R.string.file_saved),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    Text(stringResource(R.string.backup_verify))
                    AnonOutlineButton(onClick = ::closeScreen) { Text(stringResource(R.string.close)) }
                }

                prepared != null -> {
                    Text(
                        stringResource(R.string.backup_generated_successfully),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                    Text(prepared.file.name, fontFamily = robotoMonoFamily)
                    Text(Formats.formatFileSize(prepared.size), fontFamily = robotoMonoFamily)
                    Text(stringResource(R.string.save_backup_instruction))
                    Text(
                        stringResource(R.string.backup_provider_warning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (failure != null) BackupError(failure)
                    AnonOutlineButton(
                        enabled = !vm.waiting,
                        onClick = {
                            if (vm.beginPicker(prepared)) {
                                try {
                                    saveBackup.launch(prepared.file.name)
                                } catch (_: RuntimeException) {
                                    vm.pickerFailed()
                                }
                            }
                        },
                    ) { Text(stringResource(R.string.export_to_file)) }
                }
            }
        }
    }
}

@Composable
private fun BackupError(message: Int) {
    Text(
        stringResource(message),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}
