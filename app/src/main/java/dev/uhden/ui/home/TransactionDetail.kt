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

import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.uhden.R
import dev.uhden.model.TransactionInfo
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.services.WalletState
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.util.Formats
import dev.uhden.util.SecureClipboard
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.compose.KoinApplication
import org.koin.compose.koinInject
import org.koin.dsl.koinConfiguration

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun TransactionDetailScreen(
    modifier: Modifier = Modifier,
    transactionId: String,
    onBackPress: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope,
    animatedContentScope: AnimatedContentScope,
) {
    var transactionInfo: TransactionInfo? by remember { mutableStateOf(null) }
    var loadingDetails by remember { mutableStateOf(true) }
    var detailsFailed by remember { mutableStateOf(false) }
    val walletState = koinInject<WalletState>()
    val transactions by walletState.transactions.collectAsState(listOf())
    val scope = rememberCoroutineScope()
    var notesDialog by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf(TextFieldValue(text = "")) }
    var notesDraft by remember { mutableStateOf(TextFieldValue(text = "")) }
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val hideAmounts by walletState.hideAmountsFlow.collectAsState(false)
    val offline by walletState.offlineFlow.collectAsState(false)
    val amountsHidden = hideAmounts || offline
    val focusRequester = remember { FocusRequester() }
    var destinations by remember { mutableStateOf("") }
    var transactionKey by remember { mutableStateOf("") }
    val view = LocalView.current

    var transactionOwner by remember { mutableStateOf<Pair<Wallet, WalletProfile>?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val noteFailure = stringResource(R.string.wallet_operation_failed)

    fun closeNotesDialog() {
        notesDialog = false
        notesDraft = TextFieldValue("")
    }

    fun saveNote() {
        if (locked) {
            closeNotesDialog()
            return
        }
        val transaction = transactionInfo ?: return
        val (wallet, profile) = transactionOwner ?: return
        val note = notesDraft.text
        closeNotesDialog()
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        scope.launch {
            val saved =
                withContext(Dispatchers.IO) {
                    walletState.setTransactionNote(wallet, profile, transaction, note)
                }
            if (!saved) snackbar.showSnackbar(noteFailure)
        }
    }

    LaunchedEffect(locked) {
        if (locked) {
            closeNotesDialog()
        }
    }

    // Routes carry a history ID. Re-resolve it when WalletState updates and read
    // the details absent from that snapshot through wallet2 on the IO dispatcher.
    LaunchedEffect(transactionId, transactions) {
        loadingDetails = true
        detailsFailed = false
        val wallet = WalletManager.instance?.wallet
        val profile = WalletSession.profile
        val found = transactions.find { it.hash == transactionId }

        // A recomposition can still carry the old history when WalletManager replaces a wallet.
        suspend fun isCurrent(): Boolean =
            walletState.transactions.first().any { it === found } &&
                WalletManager.instance?.wallet === wallet &&
                WalletSession.profile == profile

        val details =
            if (wallet != null && found != null) {
                try {
                    withContext(Dispatchers.IO) {
                        walletState.walletNetworkMutex.withLock {
                            if (!isCurrent()) return@withLock null
                            val destination =
                                if (found.direction == TransactionInfo.Direction.Direction_In) {
                                    wallet.getSubaddress(found.accountIndex, found.addressIndex)
                                } else {
                                    found.transfers
                                        .orEmpty()
                                        .asReversed()
                                        .joinToString("\n") { it.address.toString() }
                                }
                            destination.trim() to (wallet.getTxKey(found.hash) ?: "____")
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
        if (details == null || !isCurrent()) {
            transactionOwner = null
            notesDialog = false
            transactionInfo = null
            destinations = ""
            transactionKey = ""
            notes = TextFieldValue("")
            notesDraft = TextFieldValue("")
            detailsFailed = true
            loadingDetails = false
            return@LaunchedEffect
        }
        transactionOwner = checkNotNull(wallet) to profile
        transactionInfo = found
        destinations = details.first
        transactionKey = details.second
        val note = found?.notes.orEmpty()
        notes = TextFieldValue(note, selection = TextRange(note.length))
        detailsFailed = false
        loadingDetails = false
    }

    LaunchedEffect(notesDialog) {
        if (notesDialog) {
            focusRequester.requestFocus()
        }
    }

    if (notesDialog && !locked) {
        CenteredAlertDialog(
            modifier =
                Modifier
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
                    dismissOnBackPress = true,
                ),
            title = {
                Text(
                    text = stringResource(R.string.set_transaction_description),
                    style =
                        MaterialTheme.typography.titleSmall.copy(
                            fontSize = 16.sp,
                        ),
                )
            },
            text = {
                OutlinedTextField(
                    value = notesDraft,
                    label = { Text(stringResource(R.string.description)) },
                    shape = MaterialTheme.shapes.small,
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onBackground,
                            unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                        ),
                    minLines = 3,
                    maxLines = 5,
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
                        ),
                    keyboardActions =
                        KeyboardActions(
                            onDone = {
                                saveNote()
                            },
                        ),
                    onValueChange = {
                        if (it.text.length <= 24) {
                            notesDraft = it
                        }
                    },
                )
            },
            onDismissRequest = {
                closeNotesDialog()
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
                        saveNote()
                    },
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                Button(
                    onClick = {
                        closeNotesDialog()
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
                        stringResource(R.string.dismiss),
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

    val currentTransaction = transactionInfo
    Scaffold(modifier = modifier, snackbarHost = { SnackbarHost(snackbar) }, topBar = {
        TopAppBar(navigationIcon = {
            IconButton(
                onClick = onBackPress,
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
            }
        }, title = {
            Text(stringResource(R.string.transaction_details))
        })
    }) { paddingValues ->
        if (currentTransaction != null) {
            LazyColumn(
                contentPadding = paddingValues,
            ) {
                item {
                    with(sharedTransitionScope) {
                        TransactionItem(
                            tx = currentTransaction,
                            hideAmounts = amountsHidden,
                            modifier =
                                Modifier
                                    .sharedElement(
                                        sharedTransitionScope.rememberSharedContentState(
                                            key = "${currentTransaction.hash}",
                                        ),
                                        animatedVisibilityScope = animatedContentScope,
                                    ),
                        )
                    }
                }
                item {
                    DetailItem(
                        title = stringResource(R.string.destination),
                        subtitle = destinations,
                        copyable = true,
                    )
                }
                item {
                    DetailItem(
                        title = stringResource(R.string.description),
                        subtitle = notes.text,
                        trailing = {
                            IconButton(onClick = {
                                if (!locked) {
                                    notesDraft =
                                        TextFieldValue(
                                            text = notes.text,
                                            selection = TextRange(notes.text.length),
                                        )
                                    notesDialog = true
                                    view.performHapticFeedback(
                                        HapticFeedbackConstants.CONTEXT_CLICK,
                                    )
                                }
                            }) {
                                Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.edit))
                            }
                        },
                    )
                }
                item {
                    DetailItem(
                        title = stringResource(R.string.transaction_id),
                        subtitle = currentTransaction.hash ?: "____",
                        copyable = true,
                    )
                }
                item {
                    DetailItem(
                        title = stringResource(R.string.transaction_fee),
                        subtitle =
                            if (amountsHidden) {
                                Formats.maskAmount(currentTransaction.fee)
                            } else {
                                Formats.getExactDisplayAmount(currentTransaction.fee)
                            },
                    )
                }
                item {
                    DetailItem(
                        title = stringResource(R.string.transaction_key),
                        subtitle = transactionKey,
                        copyable = true,
                    )
                }
                item {
                    DetailItem(
                        title = stringResource(R.string.confirmation_block),
                        subtitle = "${currentTransaction.blockheight}",
                    )
                }
                item {
                    DetailItem(
                        modifier = Modifier.padding(bottom = 24.dp),
                        title = stringResource(R.string.time),
                        subtitle = Formats.formatTransactionDateTime(currentTransaction.timestamp),
                    )
                }
                item { Spacer(Modifier.height(44.dp)) }
            }
        } else if (loadingDetails) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        } else {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(if (detailsFailed) R.string.wallet_operation_failed else R.string.wallet_not_open),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(16.dp))
                AnonOutlineButton(onClick = onBackPress) {
                    Text(stringResource(R.string.back))
                }
            }
        }
    }
}

@Composable
fun DetailItem(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String,
    copyable: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val copyLabel = stringResource(R.string.copy)
    ListItem(
        modifier =
            modifier
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .then(
                    if (copyable && subtitle.isNotEmpty() && subtitle != "____") {
                        Modifier.clickable(onClickLabel = copyLabel) {
                            if (SecureClipboard.copy(context, subtitle)) {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                Toast.makeText(context, R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, R.string.clipboard_copy_failed, Toast.LENGTH_SHORT).show()
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        trailingContent = trailing,
        content = {
            Text(
                title,
                style =
                    MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.W500,
                    ),
            )
        },
        supportingContent = {
            Text(
                subtitle,
                modifier = Modifier.padding(top = 8.dp),
                style =
                    MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.W400,
                    ),
            )
        },
    )
}

@Preview(device = "id:pixel_7_pro")
@Composable
private fun TransactionDetailsScreenPreview() =
    KoinApplication(configuration = koinConfiguration { }) {
        AnonNeroTheme {
        }
    }
