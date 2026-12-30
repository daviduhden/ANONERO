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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.uhden.R
import dev.uhden.model.CoinsInfo
import dev.uhden.model.Wallet
import dev.uhden.services.WalletState
import dev.uhden.ui.components.WalletProgressIndicator
import dev.uhden.ui.components.walletContentWidth
import dev.uhden.ui.home.graph.routes.SendScreenRoute
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoinsScreen(
    modifier: Modifier = Modifier,
    navigateToSpend: (route: SendScreenRoute) -> Unit = {},
    onBackPress: () -> Unit = {},
    selected: Set<String> = setOf(),
) {
    val walletState = koinInject<WalletState>()
    val scope = rememberCoroutineScope()
    val owner by walletState.accountOwner.collectAsState()
    val coins by walletState.coins.collectAsState()
    val initialOwner = remember { owner }
    var selectedCoins by remember(owner) {
        mutableStateOf(if (owner != null && owner == initialOwner) selected else emptySet())
    }
    val connectionStatus by walletState.walletConnectionStatus.collectAsState(
        Wallet.ConnectionStatus.ConnectionStatus_Disconnected,
    )
    val loading by walletState.isLoading.collectAsState(false)
    val hideAmounts by walletState.hideAmountsFlow.collectAsState()
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val lightWallet by walletState.lightWallet.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val failureMessage = stringResource(R.string.wallet_operation_failed)
    var mutating by remember { mutableStateOf(false) }
    val invalidSelectionMessage = stringResource(R.string.output_selection_changed)
    val canChoose = !locked && !mutating && !lightWallet && owner != null
    // Losing even one selected output invalidates the entire request, including a sweep.
    LaunchedEffect(coins, lightWallet, locked, owner, selectedCoins) {
        val current = owner
        if (locked || current == null) {
            selectedCoins = emptySet()
        } else if (selectedCoins.isNotEmpty() &&
            (lightWallet || resolveSelectedOutputs(selectedCoins, coins, current.index) == null)
        ) {
            selectedCoins = emptySet()
            scope.launch { snackbar.showSnackbar(invalidSelectionMessage) }
        }
    }
    val nodeConnected = connectionStatus == Wallet.ConnectionStatus.ConnectionStatus_Connected

    var message: String? = null
    if (loading) {
        message = stringResource(R.string.wallet_loading)
    } else if (!nodeConnected) {
        message = stringResource(R.string.node_disconnected)
    } else if (coins.isEmpty()) {
        message = stringResource(R.string.no_coins_available)
    }

    fun selectCoin(coin: CoinsInfo) {
        if (!canChoose || !coin.isSpendableSelection()) return
        selectedCoins =
            if (selectedCoins.contains(coin.pub_key)) {
                selectedCoins - coin.pub_key
            } else {
                selectedCoins + coin.pub_key
            }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Box(modifier = Modifier.navigationBarsPadding().walletContentWidth()) {
                if (selectedCoins.isNotEmpty()) {
                    Button(
                        enabled = canChoose,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = WalletLayout.gutter, vertical = WalletLayout.gap)
                                .heightIn(min = WalletLayout.touch),
                        onClick = {
                            val current = owner ?: return@Button
                            val requested = selectedCoins
                            if (!canChoose || !walletState.isCurrentAccount(current) || walletState.lightWallet.value ||
                                resolveSelectedOutputs(requested, walletState.coins.value, current.index) == null
                            ) {
                                selectedCoins = emptySet()
                                scope.launch { snackbar.showSnackbar(invalidSelectionMessage) }
                                return@Button
                            }
                            navigateToSpend(SendScreenRoute(coins = requested.toList(), address = ""))
                        },
                    ) {
                        Text(stringResource(R.string.output_selection_confirm, selectedCoins.size))
                    }
                }
            }
        },
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.coins))
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBackPress,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
            )
        },
    ) {
        LazyColumn(
            modifier = Modifier.padding(it).walletContentWidth(),
            contentPadding = PaddingValues(bottom = WalletLayout.gutter),
        ) {
            item {
                WalletProgressIndicator()
                Text(
                    stringResource(R.string.frozen_outputs_note),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = WalletLayout.gutter, vertical = WalletLayout.gap),
                )
                if (lightWallet) {
                    Text(
                        stringResource(R.string.coin_control_lws_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = WalletLayout.gutter, vertical = WalletLayout.gap),
                    )
                }
            }
            if (message != null && coins.isNotEmpty()) {
                item {
                    Text(
                        message,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = WalletLayout.gutter, vertical = WalletLayout.gap)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(coins.size) { index ->
                val coin = coins[index]
                val checked = coin.pub_key in selectedCoins
                val selectable = canChoose && coin.isSpendableSelection()
                ListItem(
                    modifier =
                        Modifier.toggleable(
                            value = checked,
                            enabled = selectable,
                            role = Role.Checkbox,
                            onValueChange = { selectCoin(coin) },
                        ),
                    leadingContent = {
                        // The row is the sole toggle target for keyboard and TalkBack users.
                        Checkbox(checked = checked, enabled = selectable, onCheckedChange = null)
                    },
                    content = {
                        Column {
                            Text(
                                stringResource(R.string.output_number, index + 1),
                                style = MaterialTheme.typography.labelLarge,
                            )
                            HistoryAmount(coin.amount, hidden = hideAmounts || offline || locked || owner == null)
                            if (coin.frozen) {
                                Text(
                                    stringResource(R.string.frozen),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            if (!coin.unlocked || !coin.keyImageKnown) {
                                Text(
                                    stringResource(R.string.locked_output),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    },
                    supportingContent = {
                        Text(
                            coin.pub_key,
                            fontFamily = robotoMonoFamily,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    trailingContent = {
                        IconButton(
                            enabled = !locked && !mutating && owner != null && !lightWallet,
                            colors =
                                IconButtonDefaults.iconButtonColors(
                                    contentColor =
                                        if (coin.frozen) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                ),
                            onClick = {
                                if (mutating || locked) return@IconButton
                                val captured = owner ?: return@IconButton
                                mutating = true
                                scope.launch {
                                    try {
                                        val applied =
                                            withContext(Dispatchers.IO) {
                                                walletState.setOutputFrozen(captured, coin)
                                            }
                                        if (!applied) snackbar.showSnackbar(failureMessage)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        snackbar.showSnackbar(failureMessage)
                                    } finally {
                                        mutating = false
                                    }
                                }
                            },
                        ) {
                            Icon(
                                if (coin.frozen) Icons.Default.Lock else Icons.Default.LockOpen,
                                contentDescription =
                                    if (coin.frozen) {
                                        stringResource(
                                            R.string.thaw_output,
                                        )
                                    } else {
                                        stringResource(R.string.freeze_output)
                                    },
                            )
                        }
                    },
                )
            }
            if (message != null && coins.isEmpty()) {
                item {
                    Box(
                        modifier =
                            Modifier
                                .height(280.dp)
                                .fillMaxWidth(),
                    ) {
                        Text(
                            message,
                            modifier =
                                Modifier
                                    .padding(
                                        horizontal = 16.dp,
                                        vertical = 8.dp,
                                    ).align(
                                        Alignment.Center,
                                    ).semantics { liveRegion = LiveRegionMode.Polite },
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private fun CoinsInfo.isSpendableSelection(): Boolean =
    !frozen && !spent && unlocked && keyImageKnown && key.isNotBlank() && pub_key.isNotBlank() && amount > 0L

@Preview(device = "id:pixel")
@Composable
private fun CoinsScreenPreview() {
    AnonNeroTheme {
        CoinsScreen()
    }
}
