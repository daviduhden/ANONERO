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

package io.anonero.ui.home

import AnonNeroTheme
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import io.anonero.R
import io.anonero.model.TransactionInfo
import io.anonero.model.Wallet
import io.anonero.model.WalletManager
import io.anonero.services.WalletState
import io.anonero.ui.components.CenteredAlertDialog
import io.anonero.util.Formats
import io.anonero.util.SecureClipboard
import io.anonero.util.WalletProfile
import io.anonero.util.WalletSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
    val walletState = koinInject<WalletState>()
    val transactions by walletState.transactions.collectAsState(listOf())
    val scope = rememberCoroutineScope()
    var notesDialog by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf(TextFieldValue(text = "")) }
    val focusRequester = remember { FocusRequester() }
    var destinations by remember { mutableStateOf("") }
    var transactionKey by remember { mutableStateOf("") }
    val view = LocalView.current

    var transactionOwner by remember { mutableStateOf<Pair<Wallet, WalletProfile>?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val noteFailure = stringResource(R.string.wallet_operation_failed)

    fun saveNote() {
        val transaction = transactionInfo ?: return
        val (wallet, profile) = transactionOwner ?: return
        val note = notes.text
        notesDialog = false
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        scope.launch {
            val saved =
                withContext(Dispatchers.IO) {
                    walletState.setTransactionNote(wallet, profile, transaction, note)
                }
            if (!saved) snackbar.showSnackbar(noteFailure)
        }
    }

    // Routes carry a history ID. Re-resolve it when WalletState updates and read
    // the details absent from that snapshot through wallet2 on the IO dispatcher.
    LaunchedEffect(transactionId, transactions) {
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
                withContext(Dispatchers.IO) {
                    if (!isCurrent()) return@withContext null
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
            return@LaunchedEffect
        }
        transactionOwner = checkNotNull(wallet) to profile
        transactionInfo = found
        destinations = details.first
        transactionKey = details.second
        val note = found?.notes.orEmpty()
        notes = TextFieldValue(note, selection = TextRange(note.length))
    }

    LaunchedEffect(notesDialog) {
        if (notesDialog) {
            focusRequester.requestFocus()
        }
    }

    if (notesDialog) {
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
            containerColor = MaterialTheme.colorScheme.secondary,
            properties =
                DialogProperties(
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
                    value = notes,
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
                            notes = it
                        }
                    },
                )
            },
            onDismissRequest = {
                notesDialog = false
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
                        notesDialog = false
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
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, topBar = {
        TopAppBar(navigationIcon = {
            IconButton(
                onClick = onBackPress,
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
            }
        }, title = {
            Text("")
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
                            modifier =
                                Modifier
                                    .clickable {
                                    }.sharedElement(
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
                                notesDialog = true
                                view.performHapticFeedback(
                                    HapticFeedbackConstants.CONTEXT_CLICK,
                                )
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
                        subtitle = Formats.getExactDisplayAmount(currentTransaction.fee),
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
                        subtitle =
                            Formats.formatTransactionTime(
                                currentTransaction.timestamp,
                                "HH:mm dd/MM/yyy",
                            ),
                    )
                }
                item { Spacer(Modifier.height(44.dp)) }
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
    ListItem(
        modifier =
            modifier
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .then(
                    if (copyable && subtitle.isNotEmpty() && subtitle != "____") {
                        Modifier.clickable {
                            if (SecureClipboard.copy(context, subtitle)) {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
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
