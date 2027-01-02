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

package dev.uhden.ui.onboard.restore

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.uhden.R
import dev.uhden.model.BackupPayload
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.onboard.graph.OnboardLogsScreen
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.util.Formats
import dev.uhden.util.RestoreTargetNotEmptyException
import dev.uhden.util.backup.BackupHelper
import dev.uhden.util.backup.NetworkMismatchException
import dev.uhden.util.rememberShakeController
import dev.uhden.util.shake
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

private const val TAG = "RestorePreview"

/** Legacy backups reuse the archive passphrase as the seed credential; keep it on Back. */
internal fun pinBackClearsCredential(payloadVersion: Int): Boolean = payloadVersion == 4

/** Main-thread authorization for one attempt with the exact staged v1 preview. */
internal class LegacyRestoreConsent(
    payload: BackupPayload,
) {
    private var pending: BackupPayload? = payload
    private var confirmed: BackupPayload? = null

    init {
        require(payload.version == 1)
    }

    fun confirm(current: BackupPayload?): Boolean {
        val requested = pending ?: return false
        pending = null
        if (current !== requested) return false
        confirmed = requested
        return true
    }

    fun consume(current: BackupPayload): Boolean {
        val allowed = confirmed === current
        cancel()
        return allowed
    }

    fun cancel() {
        pending = null
        confirmed = null
    }
}

@Composable
internal fun LegacyRestoreConfirmation(
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    CenteredAlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.restore_v1_title)) },
        text = { Text(stringResource(R.string.restore_v1_warning)) },
        dismissButton = {
            OutlinedButton(onClick = onCancel, shape = MaterialTheme.shapes.small) {
                Text(stringResource(R.string.cancel))
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, shape = MaterialTheme.shapes.small) {
                Text(stringResource(R.string.restore_v1_trust))
            }
        },
        properties =
            DialogProperties(
                securePolicy = SecureFlagPolicy.SecureOn,
                dismissOnClickOutside = false,
            ),
    )
}

@Composable
fun RestorePreview(
    modifier: Modifier = Modifier,
    backUpPath: String?,
    locked: Boolean = false,
    onBackPressed: () -> Unit = {},
    oNextPressed: () -> Unit = {},
    navigateTo: (route: Any) -> Unit = {},
) {
    // A replacement document must dispose the old owner, credentials and pending approval.
    key(backUpPath) {
        RestorePreviewContent(modifier, backUpPath, locked, onBackPressed, oNextPressed, navigateTo)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RestorePreviewContent(
    modifier: Modifier,
    backUpPath: String?,
    locked: Boolean,
    onBackPressed: () -> Unit,
    oNextPressed: () -> Unit,
    navigateTo: (route: Any) -> Unit,
) {
    val available = backUpPath != null
    val passPhraseState = remember { TextFieldState() }
    val seedState = remember { TextFieldState() }
    var loadingMessage by remember { mutableStateOf<Int?>(if (available) R.string.loading else null) }
    var errorMessage by remember { mutableStateOf<Int?>(if (available) null else R.string.restore_failed) }
    var backupPayload by remember { mutableStateOf<BackupPayload?>(null, referentialEqualityPolicy()) }
    var legacyConsent by remember { mutableStateOf<LegacyRestoreConsent?>(null) }
    var passphraseDialog by remember { mutableStateOf(available) }
    var loading by remember { mutableStateOf(available) }
    var showPinSetup by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val previewOwner = remember { Job() }
    val cleanupScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    val errorShake = rememberShakeController()
    val view = LocalView.current
    val currentLocked by rememberUpdatedState(locked)

    fun clearConsent() {
        legacyConsent?.cancel()
        legacyConsent = null
    }

    fun clearRestoreCredentials() {
        clearConsent()
        passPhraseState.clearText()
        passPhraseState.undoState.clearHistory()
        seedState.clearText()
        seedState.undoState.clearHistory()
    }

    DisposableEffect(previewOwner) {
        onDispose {
            clearRestoreCredentials()
            previewOwner.cancel()
            // Wait for any active operation. Cleanup needs to outlive the screen
            // composition, but the helper scope is explicitly completed and cancelled
            // once the discard attempt finishes.
            cleanupScope
                .launch {
                    try {
                        BackupHelper.discardRestorePreview(previewOwner)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        Timber.tag(TAG).w("Restore cache cleanup deferred")
                    }
                }.invokeOnCompletion {
                    cleanupScope.cancel()
                }
        }
    }

    LaunchedEffect(backUpPath) {
        if (backUpPath == null) {
            clearRestoreCredentials()
            passphraseDialog = false
            showPinSetup = false
            loading = false
            backupPayload = null
            errorMessage = R.string.restore_failed
        }
    }
    LaunchedEffect(locked) {
        if (locked) {
            clearRestoreCredentials()
            passphraseDialog = false
            showPinSetup = false
            backupPayload = null
        }
    }

    BackHandler(enabled = busy || loading) { }
    BackHandler(enabled = !busy && !loading && !showPinSetup && legacyConsent == null) { onBackPressed() }

    fun restoreFromBackup() {
        if (busy) return
        if (!passphraseDialog || currentLocked || !previewOwner.isActive) return
        val path = backUpPath
        if (path == null) {
            errorMessage = R.string.restore_failed
            passphraseDialog = false
            loading = false
            return
        }
        if (backupPayload?.version == 4) {
            passphraseDialog = false
            showPinSetup = true
            return
        }
        val archivePassphrase = passPhraseState.text.toString()
        busy = true
        errorMessage = null
        passphraseDialog = false
        loading = true
        loadingMessage = R.string.extracting_backup
        scope.launch {
            try {
                val payload =
                    withContext(Dispatchers.IO) {
                        BackupHelper.extractBackUp(previewOwner, path, archivePassphrase)
                    }
                if (currentLocked || !previewOwner.isActive) return@launch
                if (payload.version == 4) {
                    passPhraseState.clearText()
                    passPhraseState.undoState.clearHistory()
                }
                backupPayload = payload
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: NetworkMismatchException) {
                errorMessage = R.string.invalid_network
                errorShake.shake(view)
            } catch (_: Exception) {
                errorMessage = R.string.unable_extract_backup
                errorShake.shake(view)
                Timber.tag(TAG).e("Backup extraction failed")
            } finally {
                loading = false
                busy = false
            }
        }
    }

    LaunchedEffect(passphraseDialog, locked) {
        if (passphraseDialog && !locked) {
            delay(100)
            focusRequester.requestFocus()
        }
    }

    if (locked) {
        return Box {
        }
    }

    if (passphraseDialog) {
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
                    text =
                        stringResource(
                            if (backupPayload?.version == 4) R.string.original_seed_passphrase else R.string.restore_archive_password,
                        ),
                    style =
                        MaterialTheme.typography.titleSmall.copy(
                            fontSize = 18.sp,
                        ),
                )
            },
            text = {
                OutlinedSecureTextField(
                    state = if (backupPayload?.version == 4) seedState else passPhraseState,
                    label = {
                        Text(
                            stringResource(
                                if (backupPayload?.version == 4) {
                                    R.string.original_seed_passphrase
                                } else {
                                    R.string.restore_archive_password
                                },
                            ),
                        )
                    },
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
                            imeAction = ImeAction.Done,
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                        ),
                    onKeyboardAction = { restoreFromBackup() },
                )
            },
            onDismissRequest = {
                if (!busy) passphraseDialog = false
            },
            confirmButton = {
                Button(
                    shape = MaterialTheme.shapes.small,
                    onClick = {
                        restoreFromBackup()
                    },
                ) { Text(stringResource(R.string.restore)) }
            },
            dismissButton = {
                Button(
                    onClick = {
                        passphraseDialog = false
                        onBackPressed.invoke()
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

    if (passphraseDialog) {
        return Box {
        }
    }

    val request = legacyConsent
    if (request != null && !showPinSetup) {
        LegacyRestoreConfirmation(
            onCancel = {
                if (legacyConsent === request && !showPinSetup) clearConsent()
            },
            onConfirm = {
                if (legacyConsent === request && previewOwner.isActive && !currentLocked &&
                    !busy && !loading && request.confirm(backupPayload)
                ) {
                    showPinSetup = true
                }
            },
        )
        return
    }

    if (showPinSetup) {
        val payload = checkNotNull(backupPayload)
        dev.uhden.ui.onboard.PinSetup(
            onBackPress = {
                if (!busy && legacyConsent === request && backupPayload === payload) {
                    clearConsent()
                    if (pinBackClearsCredential(payload.version)) {
                        seedState.clearText()
                        seedState.undoState.clearHistory()
                    }
                    showPinSetup = false
                }
            },
            legacyBackupPin = payload.needsOriginalPin,
            changePin = false,
            enterLabel =
                if (payload.needsOriginalPin) {
                    stringResource(R.string.entering_backup_pin)
                } else {
                    null
                },
            onNext = { pin ->
                if (!busy && showPinSetup && previewOwner.isActive && !currentLocked &&
                    backupPayload === payload && legacyConsent === request &&
                    (payload.version != 1 || request?.consume(payload) == true)
                ) {
                    busy = true
                    showPinSetup = false
                    errorMessage = null
                    loading = true
                    loadingMessage = R.string.restoring_wallet
                    val credential = if (payload.version == 4) seedState else passPhraseState
                    val seedPassphrase = credential.text.toString()
                    clearRestoreCredentials()
                    scope.launch {
                        try {
                            val success =
                                withContext(Dispatchers.IO) {
                                    BackupHelper.restoreBackUp(payload, seedPassphrase, pin)
                                }
                            if (success) {
                                try {
                                    withContext(Dispatchers.IO) {
                                        BackupHelper.discardRestorePreview(previewOwner)
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    Timber.tag(TAG).w("Restore cache cleanup deferred")
                                }
                                delay(1000)
                                if (!currentLocked) oNextPressed()
                            } else {
                                errorMessage = R.string.restore_failed
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            Timber.tag(TAG).e("Backup restore failed")
                            errorMessage =
                                if (e is RestoreTargetNotEmptyException) {
                                    R.string.wallet_target_not_empty
                                } else {
                                    R.string.restore_failed
                                }
                        } finally {
                            loading = false
                            busy = false
                        }
                    }
                }
            },
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(navigationIcon = {
                IconButton(
                    onClick = {
                        if (!busy && !loading) onBackPressed()
                    },
                    enabled = !busy && !loading,
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                }
            }, title = {
                Text(
                    stringResource(R.string.backup_preview),
                    textAlign = TextAlign.Center,
                    style =
                        MaterialTheme.typography.titleMedium.copy(
                            color =
                                MaterialTheme.colorScheme.onBackground.copy(
                                    alpha = 0.8f,
                                ),
                        ),
                )
            })
        },
    ) { paddingValues ->
        errorMessage?.let { restoreError ->
            return@Scaffold Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.size(12.dp))
                Text(
                    stringResource(restoreError),
                    textAlign = TextAlign.Center,
                    style =
                        MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 16.sp,
                        ),
                )
                AnonOutlineButton(
                    onClick = {
                        navigateTo(OnboardLogsScreen)
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .safeContentPadding()
                            .padding(
                                horizontal = 16.dp,
                            ),
                ) {
                    Text(stringResource(R.string.view_logs))
                }
            }
        }

        if (loading) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(140.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    loadingMessage?.let { stringResource(it) } ?: "",
                    textAlign = TextAlign.Center,
                    style =
                        MaterialTheme.typography.bodyMedium.copy(
                            color =
                                MaterialTheme.colorScheme.onBackground.copy(
                                    alpha = 0.8f,
                                ),
                        ),
                )
            }
        }

        val payload = backupPayload
        if (payload != null && !loading) {
            val wallet = payload.backup.wallet
            val node = payload.backup.node
            val meta = payload.backup.meta

            LazyColumn(
                modifier =
                    Modifier
                        .padding(paddingValues)
                        .padding(
                            horizontal = 16.dp,
                        ),
            ) {
                item {
                    ListItem(
                        modifier =
                            modifier
                                .border(
                                    .5.dp,
                                    color =
                                        MaterialTheme.colorScheme.primary.copy(
                                            alpha = .8f,
                                        ),
                                    shape = MaterialTheme.shapes.medium,
                                ).padding(8.dp),
                        content = {
                            Text(
                                stringResource(R.string.wallet_title),
                                textAlign = TextAlign.Center,
                                modifier =
                                    Modifier.padding(
                                        top = 8.dp,
                                    ),
                                style =
                                    MaterialTheme.typography.titleMedium.copy(
                                        color =
                                            MaterialTheme.colorScheme.onBackground.copy(
                                                alpha = 0.8f,
                                            ),
                                    ),
                            )
                        },
                        supportingContent = {
                            Column {
                                HorizontalDivider(
                                    modifier =
                                        Modifier.padding(
                                            vertical = 8.dp,
                                        ),
                                )
                                if (wallet.primaryAddress.isNotEmpty()) {
                                    HorizontalDivider(
                                        modifier =
                                            Modifier.padding(
                                                vertical = 8.dp,
                                            ),
                                    )
                                    ListWidget(
                                        title = stringResource(R.string.primary_address_title),
                                        subtitle =
                                            wallet.primaryAddress.let { address ->
                                                if (address.length > 24) {
                                                    "${address.take(10)}…${address.takeLast(10)}"
                                                } else {
                                                    address
                                                }
                                            },
                                        modifier =
                                            Modifier.padding(
                                                bottom = 8.dp,
                                            ),
                                    )
                                }
                                HorizontalDivider(
                                    modifier =
                                        Modifier.padding(
                                            vertical = 8.dp,
                                        ),
                                )
                                ListWidget(
                                    title = stringResource(R.string.restore_height_title),
                                    subtitle = "${wallet.restoreHeight}",
                                )
                            }
                        },
                    )
                }
                item {
                    Spacer(Modifier.height(16.dp))
                }
                item {
                    ListItem(
                        modifier =
                            modifier
                                .border(
                                    .5.dp,
                                    color =
                                        MaterialTheme.colorScheme.primary.copy(
                                            alpha = .8f,
                                        ),
                                    shape = MaterialTheme.shapes.medium,
                                ).padding(8.dp),
                        content = {
                            Text(
                                stringResource(R.string.node).lowercase(),
                                textAlign = TextAlign.Center,
                                modifier =
                                    Modifier.padding(
                                        top = 8.dp,
                                    ),
                                style =
                                    MaterialTheme.typography.titleMedium.copy(
                                        color =
                                            MaterialTheme.colorScheme.onBackground.copy(
                                                alpha = 0.8f,
                                            ),
                                    ),
                            )
                        },
                        supportingContent = {
                            if (node.host.isNotEmpty()) {
                                Column {
                                    HorizontalDivider(
                                        modifier =
                                            Modifier.padding(
                                                vertical = 8.dp,
                                            ),
                                    )
                                    ListWidget(
                                        title = stringResource(R.string.host),
                                        subtitle = "${node.host}:${node.rpcPort}",
                                        modifier =
                                            Modifier.padding(
                                                bottom = 8.dp,
                                            ),
                                    )
                                    HorizontalDivider(
                                        modifier =
                                            Modifier.padding(
                                                vertical = 8.dp,
                                            ),
                                    )
                                }
                            }
                        },
                    )
                }
                item {
                    if (errorMessage == null) {
                        AnonOutlineButton(
                            enabled = !busy && !loading,
                            onClick = {
                                if (!busy && !loading && !currentLocked && previewOwner.isActive &&
                                    backupPayload === payload && !showPinSetup && legacyConsent == null
                                ) {
                                    when (payload.version) {
                                        1 -> legacyConsent = LegacyRestoreConsent(payload)
                                        2, 3 -> showPinSetup = true
                                        4 -> passphraseDialog = true
                                        else -> errorMessage = R.string.restore_failed
                                    }
                                }
                            },
                        ) {
                            Text(stringResource(R.string.restore_wallet))
                        }
                    }
                }
                item {
                    Box(
                        Modifier.height(
                            16.dp,
                        ),
                    )
                }
                if (meta.timestamp != 0L) {
                    item {
                        Text(
                            stringResource(
                                R.string.backup_created_at,
                                Formats.formatBackupTime(meta.timestamp),
                            ),
                            textAlign = TextAlign.Center,
                            style =
                                MaterialTheme.typography.bodySmall.copy(
                                    color =
                                        MaterialTheme.colorScheme.onBackground.copy(
                                            alpha = 0.8f,
                                        ),
                                    fontWeight = FontWeight.W100,
                                    fontSize = 11.sp,
                                ),
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        top = 8.dp,
                                        bottom = 8.dp,
                                    ),
                        )
                    }
                }
                item {
                    Box(
                        Modifier.height(
                            16.dp,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
fun ListWidget(
    subtitle: String,
    title: String,
    modifier: Modifier = Modifier,
) {
    ListItem(content = {
        Text(
            title,
            style =
                MaterialTheme.typography.titleSmall.copy(
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                ),
        )
    }, supportingContent = {
        Text(
            subtitle,
            style =
                MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                ),
        )
    })
}
