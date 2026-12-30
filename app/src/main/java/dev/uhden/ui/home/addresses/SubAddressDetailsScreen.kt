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

package dev.uhden.ui.home.addresses

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.Subaddress
import dev.uhden.model.TransactionInfo
import dev.uhden.services.WalletState
import dev.uhden.ui.components.SubAddressLabelDialog
import dev.uhden.ui.components.qr.QrCodeView
import dev.uhden.ui.home.CopyReceiveAddress
import dev.uhden.ui.home.TransactionItem
import dev.uhden.ui.home.receiveAddress
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
import dev.uhden.ui.util.localizedDisplayLabel
import dev.uhden.util.Formats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun SubAddressDetailScreen(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
    onTransactionClick: (TransactionInfo) -> Unit = {},
    subAddress: Subaddress,
    sharedTransitionScope: SharedTransitionScope,
    animatedContentScope: AnimatedContentScope,
) {
    val walletState = koinInject<WalletState>()
    val account by walletState.accountOwner.collectAsState()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val hideAmounts by walletState.hideAmountsFlow.collectAsState()
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val owner = account?.takeIf { !locked && it.index == subAddress.accountIndex }
    val context = LocalContext.current
    BackHandler { onBackPress() }

    key(owner, subAddress) {
        val scope = rememberCoroutineScope()
        val rows by walletState.subAddresses.collectAsState(null)
        val address =
            remember(rows, owner, subAddress) {
                if (owner == null) null else rows?.receiveAddress(owner.index, subAddress.addressIndex, subAddress.address)
            }
        var showQR by remember { mutableStateOf(false) }
        var labelDialog by remember { mutableStateOf(false) }
        var saving by remember { mutableStateOf(false) }
        val history =
            remember(owner, subAddress) {
                walletState.transactions
                    .map { transactions ->
                        transactions.filter {
                            it.accountIndex == owner?.index && it.addressIndex == subAddress.addressIndex &&
                                it.direction == TransactionInfo.Direction.Direction_In
                        }
                    }.flowOn(Dispatchers.Default)
            }
        val transactionState by history.collectAsState(null)
        val transactions = transactionState

        if (owner != null && address != null && labelDialog) {
            SubAddressLabelDialog(
                label = address.localizedDisplayLabel(),
                onSave = save@{ label ->
                    labelDialog = false
                    if (saving || !walletState.isCurrentAccount(owner)) return@save
                    saving = true
                    scope.launch {
                        try {
                            val saved =
                                try {
                                    withContext(Dispatchers.IO) {
                                        walletState.isCurrentAccount(owner) && walletState.updateAddressLabel(owner, label, address)
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    false
                                }
                            if (!saved && walletState.isCurrentAccount(owner)) {
                                Toast.makeText(context, R.string.wallet_operation_failed, Toast.LENGTH_SHORT).show()
                            }
                        } finally {
                            saving = false
                        }
                    }
                },
                onCancel = { labelDialog = false },
            )
        }

        if (owner != null && address != null && showQR) {
            ModalBottomSheet(
                sheetState =
                    rememberBottomSheetState(
                        initialValue = SheetValue.Hidden,
                        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
                    ),
                properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
                onDismissRequest = { showQR = false },
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(WalletLayout.gutter),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
                ) {
                    Text(address.localizedDisplayLabel(), style = MaterialTheme.typography.titleMedium)
                    QrCodeView(
                        data = address.address,
                        contentDescription = stringResource(R.string.a11y_qr_code),
                        modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f),
                    )
                    Text(
                        address.address,
                        fontFamily = robotoMonoFamily,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { showQR = false }, modifier = Modifier.heightIn(min = WalletLayout.touch)) {
                        Text(stringResource(R.string.close))
                    }
                }
            }
        }

        Scaffold(
            modifier = modifier,
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onBackPress) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                        }
                    },
                    title = { Text(stringResource(R.string.subaddress_details)) },
                    actions = {
                        IconButton(
                            enabled = address != null,
                            onClick = { if (owner != null && walletState.isCurrentAccount(owner)) showQR = true },
                        ) {
                            Icon(AnonIcons.QrCode, contentDescription = stringResource(R.string.a11y_address_qr))
                        }
                    },
                )
            },
        ) { padding ->
            if (locked) return@Scaffold
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(WalletLayout.gutter),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
            ) {
                if (owner == null || address == null) {
                    item {
                        Text(stringResource(if (rows == null) R.string.loading else R.string.wallet_operation_failed))
                    }
                    return@LazyColumn
                }
                item {
                    Column(modifier = Modifier.widthIn(max = WalletLayout.maxWidth).fillMaxWidth()) {
                        with(sharedTransitionScope) {
                            SubaddressSummary(
                                address = address,
                                expanded = true,
                                amount =
                                    if (hideAmounts ||
                                        offline
                                    ) {
                                        Formats.HIDDEN_AMOUNT
                                    } else {
                                        Formats.getExactDisplayAmount(address.totalAmount)
                                    },
                                modifier =
                                    Modifier.sharedElement(
                                        rememberSharedContentState(key = address.accountIndex to address.addressIndex),
                                        animatedVisibilityScope = animatedContentScope,
                                    ),
                            )
                        }
                        TextButton(
                            enabled = !saving,
                            modifier = Modifier.heightIn(min = WalletLayout.touch),
                            onClick = { labelDialog = true },
                        ) {
                            Text(stringResource(R.string.set_subaddress_label))
                        }
                        CopyReceiveAddress(owner, address, address.address)
                        Text(
                            stringResource(R.string.transactions),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = WalletLayout.section).semantics { heading() },
                        )
                    }
                }
                when {
                    transactions == null -> {
                        item { CircularProgressIndicator() }
                    }

                    transactions.isEmpty() -> {
                        item {
                            Text(
                                stringResource(R.string.no_transactions),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(WalletLayout.gutter),
                            )
                        }
                    }

                    else -> {
                        items(transactions.size) { index ->
                            val transaction = transactions[index]
                            with(sharedTransitionScope) {
                                TransactionItem(
                                    transaction,
                                    hideAmounts = hideAmounts || offline,
                                    modifier =
                                        Modifier
                                            .widthIn(max = WalletLayout.maxWidth)
                                            .clickable(
                                                enabled = !transaction.hash.isNullOrBlank(),
                                                role = Role.Button,
                                                onClickLabel = stringResource(R.string.transaction_details),
                                            ) {
                                                if (walletState.isCurrentAccount(owner)) onTransactionClick(transaction)
                                            }.sharedElement(
                                                rememberSharedContentState(key = "${transaction.hash}"),
                                                animatedVisibilityScope = animatedContentScope,
                                            ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
