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

import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.WalletManager
import dev.uhden.services.WalletState
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.util.Formats
import dev.uhden.util.ShakeConfig
import dev.uhden.util.WalletSession
import dev.uhden.util.backup.BackupHelper
import dev.uhden.util.backup.BackupPassword
import dev.uhden.util.rememberShakeController
import dev.uhden.util.shake
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import timber.log.Timber
import java.io.File

private const val TAG = "ExportBackUp"

/**
 * Exposes the encrypted archive or an export error after [BackupHelper] finishes.
 * The helper enforces profile and flavor eligibility and performs the wallet copy
 * on the IO dispatcher used here.
 */
class ExportBackUpViewModel : ViewModel() {
    private val backupFile = MutableLiveData<File?>(null)
    private val backupError = MutableLiveData<Boolean>(false)
    private var backupPath: String? = null

    val backupFileLive: LiveData<File?> = backupFile
    val backupErrorLive: LiveData<Boolean> = backupError

    private val submitting = MutableLiveData(false)
    val submittingLive: LiveData<Boolean> = submitting

    fun discardBackup() {
        val path = backupPath
        backupPath = null
        if (path != null) {
            val file = File(path)
            if (file.exists() && !file.delete()) {
                Timber.tag(TAG).e("Backup scratch cleanup failed")
            }
        }
        backupFile.value = null
    }

    override fun onCleared() {
        discardBackup()
        super.onCleared()
    }

    // Button and IME callbacks run on Main. Claim the request before dispatching
    // any slow work, even if a second callback arrives before recomposition.
    fun createBackUp(
        passPhrase: String,
        archivePassword: String,
    ) {
        if (submitting.value == true || backupFile.value != null) return
        submitting.value = true
        backupError.value = false
        val owner = WalletManager.instance?.wallet
        viewModelScope.launch {
            try {
                val path =
                    withContext(Dispatchers.IO) {
                        BackupHelper.createBackUp(passPhrase, archivePassword, AnonConfig.context!!, checkNotNull(owner))
                    }
                Timber.tag(TAG).i("Backup created")
                backupPath = path
                backupFile.value = File(path)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Timber.tag(TAG).e("Backup export failed")
                backupError.value = true
            } finally {
                submitting.value = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportBackUp(onBackPress: () -> Unit = {}) {
    if (AnonConfig.viewOnly) {
        Text(
            text = stringResource(R.string.backup_unavailable_view_only),
            modifier = Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.error,
        )
        return
    }
    val exportViewModel = viewModel<ExportBackUpViewModel>()
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val accountOwner by walletState.accountOwner.collectAsState(null)
    val profileState by walletState.profile.collectAsState(initial = WalletSession.profile)
    val wallet = remember { WalletManager.instance?.wallet }
    val profile = remember { WalletSession.profile }
    val initialAccount = remember { wallet?.getAccountIndex() }

    fun current() =
        wallet != null && WalletManager.instance?.wallet === wallet && WalletSession.profile == profile &&
            profileState == profile && accountOwner?.wallet === wallet && accountOwner?.index == initialAccount &&
            !walletState.backgroundSync && !walletState.backgroundSyncRunning

    fun closeScreen() {
        exportViewModel.discardBackup()
        onBackPress.invoke()
    }

    DisposableEffect(Unit) {
        onDispose { exportViewModel.discardBackup() }
    }
    val focusRequester = remember { FocusRequester() }
    val passPhraseState = remember { TextFieldState() }
    val passwordState = remember { TextFieldState() }
    val confirmPassPhraseState = remember { TextFieldState() }
    val errorShake = rememberShakeController()
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val backupFile by exportViewModel.backupFileLive.observeAsState()
    val backupError by exportViewModel.backupErrorLive.observeAsState()
    val submitting by exportViewModel.submittingLive.observeAsState(false)
    val passPhraseDialog = !locked && !submitting && backupFile == null
    val backupFailedMessage = stringResource(R.string.backup_failed_generic)
    LaunchedEffect(backupError) {
        if (backupError == true) {
            errorShake.shake(ShakeConfig(6, translateX = 5f))
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            android.widget.Toast
                .makeText(context, backupFailedMessage, android.widget.Toast.LENGTH_LONG)
                .show()
        }
    }

    val backgroundBlur: Float by animateFloatAsState(
        if (passPhraseDialog) 6f else 0f,
        label = "blur-radius",
    )

    val ready =
        passPhraseDialog && !AnonConfig.viewOnly &&
            BackupPassword.accepts(passPhraseState.text, passwordState.text) &&
            passwordState.text.contentEquals(confirmPassPhraseState.text)

    fun createBackUp() {
        if (!ready || !current()) return
        val candidate = passPhraseState.text.toString()
        val password = passwordState.text.toString()
        if (!BackupPassword.accepts(candidate, password) || !password.contentEquals(confirmPassPhraseState.text)) return
        exportViewModel.createBackUp(candidate, password)
        for (field in listOf(passPhraseState, passwordState, confirmPassPhraseState)) {
            field.clearText()
            field.undoState.clearHistory()
        }
    }

    LaunchedEffect(locked, accountOwner, profileState, backupFile) {
        val wrongOwner =
            accountOwner == null || accountOwner?.wallet !== wallet || accountOwner?.index != initialAccount
        if (locked || wrongOwner || profileState != profile) {
            for (field in listOf(passPhraseState, passwordState, confirmPassPhraseState)) {
                field.clearText()
                field.undoState.clearHistory()
            }
            exportViewModel.discardBackup()
        }
    }

    LaunchedEffect(passPhraseDialog) {
        if (passPhraseDialog) {
            delay(100)
            focusRequester.requestFocus()
        }
    }

    // write the backup to the place picked in the system save dialog
    val saveBackup =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/octet-stream"),
        ) { uri ->
            val file = backupFile
            if (uri != null && file != null) {
                scope.launch(Dispatchers.IO) {
                    val saved =
                        try {
                            walletState.backgroundSyncFlow.first { !it }
                            check(current())
                            check(file.isFile && file.length() > 0L)
                            file.inputStream().use { input ->
                                context.contentResolver.openOutputStream(uri)?.use { out ->
                                    input.copyTo(out)
                                } != null
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            Timber.tag(TAG).e("Backup export failed")
                            false
                        }
                    if (saved && file.exists() && !file.delete()) {
                        Timber.tag(TAG).e("Backup scratch cleanup failed")
                    }
                    withContext(Dispatchers.Main) {
                        Toast
                            .makeText(
                                context,
                                if (saved) {
                                    resources.getString(R.string.file_saved)
                                } else {
                                    resources.getString(R.string.could_not_save_file)
                                },
                                Toast.LENGTH_SHORT,
                            ).show()
                        if (saved) {
                            exportViewModel.discardBackup()
                            onBackPress.invoke()
                        }
                    }
                }
            }
        }

    fun exportToExternDir() {
        val file = backupFile ?: return
        if (current()) saveBackup.launch(file.name)
    }
    if (passPhraseDialog) {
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
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false,
                ),
            title = {
                Text(
                    text = stringResource(R.string.encrypted_backup),
                    style =
                        MaterialTheme.typography.titleSmall.copy(
                            fontSize = 18.sp,
                        ),
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.backup_password_policy))
                    OutlinedSecureTextField(
                        state = passPhraseState,
                        label = { Text(stringResource(R.string.original_seed_passphrase)) },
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
                                .focusRequester(focusRequester)
                                .padding(
                                    top = 8.dp,
                                ),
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
                    val mismatch =
                        confirmPassPhraseState.text.isNotEmpty() &&
                            !passwordState.text.contentEquals(confirmPassPhraseState.text)
                    OutlinedSecureTextField(
                        state = confirmPassPhraseState,
                        label = { Text(stringResource(R.string.confirm_archive_password)) },
                        textObfuscationMode = TextObfuscationMode.Hidden,
                        isError = mismatch,
                        supportingText = {
                            if (mismatch) Text(stringResource(R.string.passphrases_do_not_match))
                        },
                        keyboardOptions =
                            KeyboardOptions(
                                imeAction = ImeAction.Done,
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false,
                            ),
                        onKeyboardAction = { createBackUp() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            onDismissRequest = { closeScreen() },
            confirmButton = {
                Button(
                    shape = MaterialTheme.shapes.small,
                    border =
                        BorderStroke(
                            1.dp,
                            color = MaterialTheme.colorScheme.onBackground,
                        ),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onBackground,
                        ),
                    enabled = ready,
                    onClick = {
                        createBackUp()
                    },
                ) { Text(stringResource(R.string.create)) }
            },
            dismissButton = {
                Button(
                    onClick = {
                        closeScreen()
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
                        stringResource(R.string.cancel),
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
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = { closeScreen() },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                title = {
                    Text(stringResource(R.string.encrypted_backup))
                },
            )
        },
    ) {
        Box(
            modifier =
                Modifier
                    .padding(it)
                    .blur(backgroundBlur.dp)
                    .padding(
                        horizontal = 8.dp,
                    ),
        ) {
            if (!passPhraseDialog && backupFile == null) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(
                            all = 12.dp,
                        ),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(220.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.generating_backup))
                }
            } else {
                backupFile?.let { generatedFile ->
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(
                                    horizontal = 12.dp,
                                ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Spacer(Modifier.fillMaxWidth())
                        Column {
                            ListItem(
                                modifier =
                                    Modifier
                                        .border(
                                            1.dp,
                                            color =
                                                MaterialTheme.colorScheme.primary.copy(
                                                    alpha = 1f,
                                                ),
                                            shape = MaterialTheme.shapes.medium,
                                        ),
                                content = {
                                    Text(
                                        generatedFile.name,
                                        style =
                                            MaterialTheme.typography
                                                .titleSmall,
                                    )
                                },
                                trailingContent = {
                                    Text(Formats.formatFileSize(generatedFile.length()))
                                },
                                leadingContent = {
                                    Icon(
                                        AnonIcons.FileEarmarkLock,
                                        contentDescription = stringResource(R.string.encrypted_backup),
                                        modifier = Modifier.size(24.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                            )
                            Text(
                                stringResource(R.string.backup_generated_successfully),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelLarge,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            top = 24.dp,
                                            bottom = 4.dp,
                                        ),
                            )
                            Text(
                                stringResource(R.string.save_backup_instruction),
                                textAlign = TextAlign.Center,
                                style =
                                    MaterialTheme.typography.bodySmall.copy(
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                            )
                        }
                        AnonOutlineButton(
                            modifier =
                                Modifier
                                    .fillMaxWidth(0.9f),
                            onClick = {
                                exportToExternDir()
                            },
                        ) { Text(stringResource(R.string.export_to_file)) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(device = "id:pixel_5")
@Composable
private fun SeedSettingsPre() {
    AnonNeroTheme {
    }
}
