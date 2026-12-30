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

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.TransactionInfo
import dev.uhden.services.WalletAccount
import dev.uhden.services.WalletState
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.components.walletContentWidth
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
import dev.uhden.util.Formats
import dev.uhden.util.SecureClipboard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.time.ZoneId

private const val NOTE_LIMIT = 24

private class ReceiptSnapshot(
    val transaction: TransactionInfo?,
)

internal fun receiptCopyAllowed(
    ownerCurrent: Boolean,
    ownerMatches: Boolean,
    locked: Boolean,
    backgroundSyncRunning: Boolean,
    showMetadata: Boolean,
    hidden: Boolean,
    hideAmounts: Boolean,
    offline: Boolean,
    valueBlank: Boolean,
): Boolean {
    if (!ownerCurrent || !ownerMatches || locked || backgroundSyncRunning || !showMetadata || valueBlank) {
        return false
    }
    return hidden || (!hideAmounts && !offline)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun TransactionDetailScreen(
    modifier: Modifier = Modifier,
    transactionId: String,
    onBackPress: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope,
    animatedContentScope: AnimatedContentScope,
) {
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val owner by walletState.accountOwner.collectAsState()
    if (locked) return
    BackHandler(onBack = onBackPress)

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBackPress) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                title = {
                    Text(stringResource(R.string.transaction_details), maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            val current = owner
            key(current, transactionId) {
                val receipt =
                    remember(walletState, current, transactionId) {
                        walletState.transactions.map { rows ->
                            withContext(Dispatchers.Default) {
                                ReceiptSnapshot(rows.firstOrNull { it.accountIndex == current?.index && it.hash == transactionId })
                            }
                        }
                    }
                val snapshot by receipt.collectAsStateWithLifecycle(initialValue = null)
                val tx = snapshot?.transaction
                when {
                    snapshot == null -> {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }

                    tx == null || current == null || !walletState.isCurrentAccount(current) -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center).padding(WalletLayout.section),
                            verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
                        ) {
                            Text(stringResource(R.string.history_receipt_missing), style = MaterialTheme.typography.bodyLarge)
                            TextButton(onClick = onBackPress) { Text(stringResource(R.string.back)) }
                        }
                    }

                    else -> {
                        Receipt(
                            walletState = walletState,
                            owner = current,
                            tx = tx,
                            transactionId = transactionId,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedContentScope = animatedContentScope,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Receipt(
    walletState: WalletState,
    owner: WalletAccount,
    tx: TransactionInfo,
    transactionId: String,
    sharedTransitionScope: SharedTransitionScope,
    animatedContentScope: AnimatedContentScope,
) {
    val hideAmounts by walletState.hideAmountsFlow.collectAsState()
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val hidden = hideAmounts || offline
    var showMetadata by remember(hidden) { mutableStateOf(!hidden) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val incoming = tx.direction == TransactionInfo.Direction.Direction_In

    fun copy(value: String) {
        if (!receiptCopyAllowed(
                ownerCurrent = walletState.isCurrentAccount(owner),
                ownerMatches = walletState.accountOwner.value == owner,
                locked = walletState.backgroundSync,
                backgroundSyncRunning = walletState.backgroundSyncRunning,
                showMetadata = showMetadata,
                hidden = hidden,
                hideAmounts = walletState.hideAmountsFlow.value,
                offline = walletState.offline,
                valueBlank = value.isBlank(),
            )
        ) {
            return
        }
        scope.launch {
            val copied =
                withContext(Dispatchers.IO) {
                    synchronized(SecureClipboard) {
                        if (!receiptCopyAllowed(
                                ownerCurrent = walletState.isCurrentAccount(owner),
                                ownerMatches = walletState.accountOwner.value == owner,
                                locked = walletState.backgroundSync,
                                backgroundSyncRunning = walletState.backgroundSyncRunning,
                                showMetadata = showMetadata,
                                hidden = hidden,
                                hideAmounts = walletState.hideAmountsFlow.value,
                                offline = walletState.offline,
                                valueBlank = value.isBlank(),
                            )
                        ) {
                            false
                        } else {
                            SecureClipboard.copy(context, value)
                        }
                    }
                }
            if (walletState.isCurrentAccount(owner)) {
                val feedback =
                    if (copied) R.string.copied_to_clipboard else R.string.clipboard_copy_failed
                Toast.makeText(context, feedback, Toast.LENGTH_SHORT).show()
            }
        }
    }

    LazyColumn(
        modifier = Modifier.walletContentWidth().fillMaxSize(),
        contentPadding = PaddingValues(WalletLayout.gutter),
        verticalArrangement = Arrangement.spacedBy(WalletLayout.gutter),
    ) {
        item {
            with(sharedTransitionScope) {
                TransactionItem(
                    tx = tx,
                    hideAmounts = hidden,
                    showTime = false,
                    modifier =
                        Modifier.sharedElement(
                            rememberSharedContentState(key = transactionId),
                            animatedVisibilityScope = animatedContentScope,
                        ),
                )
            }
        }
        item {
            ReceiptField(
                title = stringResource(R.string.time),
                value =
                    if (historyDateTime(tx.timestamp, ZoneId.systemDefault()) != null) {
                        Formats.formatTransactionDateTime(tx.timestamp)
                    } else {
                        null
                    },
            )
        }
        if (tx.blockheight > 0L &&
            (tx.receiptStatus == ReceiptStatus.CONFIRMING || tx.receiptStatus == ReceiptStatus.CONFIRMED)
        ) {
            item {
                ReceiptField(
                    title = stringResource(R.string.confirmation_block),
                    value = tx.blockheight.toString(),
                    identifier = true,
                )
            }
        }
        if (!incoming) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
                    Text(stringResource(R.string.transaction_fee), style = MaterialTheme.typography.titleMedium)
                    HistoryAmount(tx.fee, hidden)
                }
            }
        }
        if (hidden) {
            item {
                OutlinedButton(
                    onClick = { showMetadata = !showMetadata },
                    modifier = Modifier.heightIn(min = WalletLayout.touch),
                ) {
                    Text(stringResource(if (showMetadata) R.string.review_hide else R.string.history_show_metadata))
                }
            }
        }
        if (showMetadata) {
            item {
                ReceiptField(
                    title = stringResource(R.string.transaction_id),
                    value = transactionId,
                    identifier = true,
                    onCopy = ::copy,
                )
            }
            val transfers = tx.transfers.orEmpty()
            if (incoming) {
                item {
                    IncomingAddress(walletState, owner, tx, ::copy)
                }
            } else if (transfers.isEmpty()) {
                item { ReceiptField(title = stringResource(R.string.destination), value = null) }
            } else {
                itemsIndexed(transfers) { index, transfer ->
                    Column(verticalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
                        ReceiptField(
                            title = stringResource(R.string.history_recipient, index + 1),
                            value = transfer.address,
                            identifier = true,
                            onCopy = ::copy,
                        )
                        HistoryAmount(transfer.amount, hidden)
                    }
                }
            }
            item { ReceiptNote(walletState, owner, tx) }
            if (tx.canRevealKey(AnonConfig.viewOnly, hidden)) {
                item { ReceiptKey(walletState, owner, tx, ::copy) }
            }
        }
    }
}

/** Resolve data missing from the snapshot only while it belongs to this wallet and account. */
private suspend fun WalletState.readReceiptValue(
    owner: WalletAccount,
    tx: TransactionInfo,
    readKey: Boolean,
): String? =
    withContext(Dispatchers.IO) {
        suspend fun current(): Boolean =
            isCurrentAccount(owner) && tx.accountIndex == owner.index &&
                (!readKey || tx.canRevealKey(AnonConfig.viewOnly, hideAmountsFlow.value || offline)) &&
                transactions.first().any { it === tx }

        try {
            walletNetworkMutex.withLock {
                if (!current()) return@withLock null
                val value =
                    if (readKey) {
                        owner.wallet.getTxKey(tx.hash)
                    } else {
                        owner.wallet.getSubaddress(tx.accountIndex, tx.addressIndex)
                    }
                if (!current()) null else value?.takeIf { it.isNotBlank() }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

@Composable
private fun IncomingAddress(
    walletState: WalletState,
    owner: WalletAccount,
    tx: TransactionInfo,
    onCopy: (String) -> Unit,
) {
    var address by remember(tx) { mutableStateOf<String?>(null) }
    var loading by remember(tx) { mutableStateOf(true) }
    LaunchedEffect(tx, loading) {
        if (loading) {
            address = walletState.readReceiptValue(owner, tx, readKey = false)
            loading = false
        }
    }
    Column {
        ReceiptField(
            title = stringResource(R.string.history_receiving_address),
            value = address,
            loading = loading,
            identifier = true,
            onCopy = onCopy,
        )
        if (!loading && address == null) {
            TextButton(onClick = { loading = true }) { Text(stringResource(R.string.retry)) }
        }
    }
}

@Composable
private fun ReceiptKey(
    walletState: WalletState,
    owner: WalletAccount,
    tx: TransactionInfo,
    onCopy: (String) -> Unit,
) {
    // The secret is requested explicitly. Replacing the receipt invalidates the request and its result.
    var requested by remember(tx) { mutableStateOf(false) }
    var value by remember(tx) { mutableStateOf<String?>(null) }
    var loading by remember(tx) { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        requested = false
        value = null
        loading = false
    }
    LaunchedEffect(tx, requested, loading) {
        if (requested && loading) {
            val result = walletState.readReceiptValue(owner, tx, readKey = true)
            if (requested && walletState.isCurrentAccount(owner)) value = result
            loading = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
        Text(stringResource(R.string.history_key_warning), style = MaterialTheme.typography.bodyMedium)
        if (requested) {
            ReceiptField(
                title = stringResource(R.string.transaction_key),
                value = value,
                identifier = true,
                secret = true,
                loading = loading,
                onCopy = { if (requested && value == it) onCopy(it) },
            )
        }
        val failed = requested && !loading && value == null
        OutlinedButton(
            onClick = {
                value = null
                requested = failed || !requested
                loading = requested
            },
            modifier = Modifier.heightIn(min = WalletLayout.touch),
        ) {
            val label =
                when {
                    failed -> R.string.retry
                    requested -> R.string.history_hide_key
                    else -> R.string.history_reveal_key
                }
            Text(stringResource(label))
        }
    }
}

@Composable
private fun ReceiptNote(
    walletState: WalletState,
    owner: WalletAccount,
    tx: TransactionInfo,
) {
    var draft by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    ReceiptField(
        title = stringResource(R.string.description),
        value = tx.notes?.takeIf { it.isNotBlank() } ?: stringResource(R.string.history_no_note),
        onEdit = {
            failed = false
            draft = tx.notes.orEmpty()
        },
    )

    val text = draft ?: return
    CenteredAlertDialog(
        properties =
            DialogProperties(
                securePolicy = SecureFlagPolicy.SecureOn,
                dismissOnBackPress = !saving,
                dismissOnClickOutside = !saving,
            ),
        onDismissRequest = { if (!saving) draft = null },
        title = { Text(stringResource(R.string.set_transaction_description)) },
        text = {
            OutlinedTextField(
                value = text,
                enabled = !saving,
                label = { Text(stringResource(R.string.description)) },
                supportingText = { Text(stringResource(R.string.history_note_limit, NOTE_LIMIT)) },
                minLines = 2,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                onValueChange = { updated ->
                    if (updated.length <= NOTE_LIMIT || updated.length < text.length) {
                        failed = false
                        draft = updated
                    }
                },
            )
            if (failed) Text(stringResource(R.string.wallet_operation_failed), color = MaterialTheme.colorScheme.error)
        },
        confirmButton = {
            Button(
                enabled = !saving && text.length <= NOTE_LIMIT,
                onClick = {
                    if (saving || !walletState.isCurrentAccount(owner)) return@Button
                    saving = true
                    scope.launch {
                        val saved =
                            try {
                                withContext(Dispatchers.IO) {
                                    walletState.isCurrentAccount(owner) &&
                                        walletState.setTransactionNote(owner.wallet, owner.profile, tx, text)
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                false
                            } finally {
                                saving = false
                            }
                        if (saved) draft = null else failed = true
                    }
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = { draft = null }) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun ReceiptField(
    title: String,
    value: String?,
    identifier: Boolean = false,
    secret: Boolean = false,
    loading: Boolean = false,
    onCopy: ((String) -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
) {
    val shown = value?.takeIf { it.isNotBlank() }
    Column(verticalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (shown != null && onCopy != null && !loading) {
                IconButton(onClick = { onCopy(shown) }) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.history_copy_field, title))
                }
            }
            if (onEdit != null) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.set_transaction_description))
                }
            }
        }
        val revealed = stringResource(R.string.history_key_visible)
        Text(
            text =
                when {
                    loading -> stringResource(R.string.history_loading)
                    shown == null -> stringResource(R.string.network_status_unavailable)
                    else -> shown
                },
            modifier =
                if (secret && shown != null) {
                    Modifier.clearAndSetSemantics { contentDescription = revealed }
                } else {
                    Modifier
                },
            style = MaterialTheme.typography.bodyLarge,
            fontFamily = if (identifier) robotoMonoFamily else null,
        )
    }
}
