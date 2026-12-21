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

package io.anonero.ui.onboard.restore

import AnonOutlineButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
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
import io.anonero.R
import io.anonero.model.BackupPayload
import io.anonero.model.Wallet
import io.anonero.ui.components.CenteredAlertDialog
import io.anonero.ui.onboard.graph.OnboardLogsScreen
import io.anonero.util.RestoreTargetNotEmptyException
import io.anonero.util.backup.BackupHelper
import io.anonero.util.backup.NetworkMismatchException
import io.anonero.util.rememberShakeController
import io.anonero.util.shake
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private const val TAG = "RestorePreview"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RestorePreview(
    modifier: Modifier = Modifier,
    backUpPath: String,
    onBackPressed: () -> Unit = {},
    oNextPressed: () -> Unit = {},
    navigateTo: (route: Any) -> Unit = {},
) {
    val passPhraseState = remember { TextFieldState() }
    val seedState = remember { TextFieldState() }
    var loadingMessage by remember { mutableStateOf<Int?>(R.string.loading) }
    var errorMessage by remember { mutableStateOf<Int?>(null) }
    var backupPayload by remember { mutableStateOf<BackupPayload?>(null) }
    var passphraseDialog by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(true) }
    var showPinSetup by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val previewOwner = remember { Job() }
    val errorShake = rememberShakeController()
    val view = LocalView.current

    DisposableEffect(previewOwner) {
        onDispose {
            previewOwner.cancel()
            // Wait for any active operation. This cleanup must outlive the screen scope
            // and can remove only the files still owned by this preview.
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    BackupHelper.discardRestorePreview(previewOwner)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    Timber.tag(TAG).w("Restore cache cleanup deferred")
                }
            }
        }
    }

    fun restoreFromBackup() {
        if (backupPayload?.version == 4) {
            passphraseDialog = false
            showPinSetup = true
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                loading = true
                passphraseDialog = false
                loadingMessage = R.string.extracting_backup
                val payload = BackupHelper.extractBackUp(previewOwner, backUpPath, passPhraseState.text.toString())
                withContext(Dispatchers.Main) {
                    if (payload.version == 4) {
                        passPhraseState.clearText()
                        passPhraseState.undoState.clearHistory()
                    }
                    backupPayload = payload
                }
                loading = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetworkMismatchException) {
                errorMessage = R.string.invalid_network
                loading = false
                scope.launch {
                    errorShake.shake(view)
                }
            } catch (e: Exception) {
                errorMessage = R.string.unable_extract_backup
                loading = false
                scope.launch {
                    errorShake.shake(view)
                }
                Timber.tag(TAG).e("Backup extraction failed")
            }
        }
    }

    LaunchedEffect(passphraseDialog) {
        scope.launch {
            if (passphraseDialog) {
                delay(100)
                focusRequester.requestFocus()
            }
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
            containerColor = MaterialTheme.colorScheme.secondary,
            properties =
                DialogProperties(
                    securePolicy = SecureFlagPolicy.SecureOn,
                    dismissOnBackPress = false,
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
                passphraseDialog = false
            },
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
                            color = MaterialTheme.colorScheme.onSecondary,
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

    Scaffold(
        topBar = {
            TopAppBar(navigationIcon = {
                IconButton(
                    onClick = onBackPressed,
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
                modifier = Modifier.fillMaxSize(),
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
                modifier = Modifier.fillMaxSize(),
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

        if (backupPayload != null && !loading) {
            val wallet = backupPayload!!.backup.wallet
            val node = backupPayload!!.backup.node
            val meta = backupPayload!!.backup.meta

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
                                ListWidget(
                                    title = stringResource(R.string.seed),
                                    subtitle = "${wallet.seed}",
                                    modifier =
                                        Modifier.padding(
                                            bottom = 8.dp,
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
                                        subtitle = "${wallet.primaryAddress}",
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
                                    title = stringResource(R.string.balance),
                                    subtitle = "${Wallet.getDisplayAmount(wallet.balanceAll)}",
                                    modifier = Modifier.weight(1f),
                                )
                                HorizontalDivider(
                                    modifier =
                                        Modifier.padding(
                                            vertical = 8.dp,
                                        ),
                                )
                                ListWidget(
                                    title = stringResource(R.string.restore_height_title),
                                    subtitle = "${wallet.restoreHeight}",
                                    modifier = Modifier.weight(1f),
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
                                    if (node.password.isNotEmpty()) {
                                        ListWidget(
                                            title = stringResource(R.string.password),
                                            subtitle = "${node.password}",
                                        )
                                    }
                                    if (node.password.isNotEmpty()) {
                                        HorizontalDivider(
                                            modifier =
                                                Modifier.padding(
                                                    vertical = 8.dp,
                                                ),
                                        )
                                    }
                                    if (node.username.isNotEmpty()) {
                                        ListWidget(
                                            title = stringResource(R.string.username),
                                            subtitle = "${node.username}",
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
                item {
                    if (errorMessage == null) {
                        AnonOutlineButton(
                            enabled = !loading,
                            onClick = {
                                if (backupPayload?.version == 4) {
                                    passphraseDialog = true
                                } else {
                                    showPinSetup = true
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
                                LocalDateTime
                                    .ofInstant(
                                        Instant.ofEpochMilli(meta.timestamp),
                                        java.time.ZoneId.systemDefault(),
                                    ).format(formatter),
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

    if (showPinSetup) {
        val payload = checkNotNull(backupPayload)
        io.anonero.ui.onboard.PinSetup(
            legacyBackupPin = payload.needsOriginalPin,
            changePin = false,
            enterLabel =
                if (payload.needsOriginalPin) {
                    stringResource(R.string.entering_backup_pin)
                } else {
                    null
                },
            onNext = { pin ->
                showPinSetup = false
                val credential = if (payload.version == 4) seedState else passPhraseState
                val seedPassphrase = credential.text.toString()
                credential.clearText()
                credential.undoState.clearHistory()
                scope.launch(Dispatchers.IO) {
                    try {
                        loading = true
                        loadingMessage = R.string.restoring_wallet
                        val success = BackupHelper.restoreBackUp(payload, seedPassphrase, pin)
                        if (success) {
                            try {
                                BackupHelper.discardRestorePreview(previewOwner)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                Timber.tag(TAG).w("Restore cache cleanup deferred")
                            }
                            delay(1000)
                            withContext(Dispatchers.Main) { oNextPressed() }
                        } else {
                            withContext(Dispatchers.Main) { errorMessage = R.string.restore_failed }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.tag(TAG).e("Backup restore failed")
                        withContext(Dispatchers.Main) {
                            errorMessage =
                                if (e is RestoreTargetNotEmptyException) {
                                    R.string.wallet_target_not_empty
                                } else {
                                    R.string.restore_failed
                                }
                        }
                    } finally {
                        loading = false
                    }
                }
            },
        )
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
