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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FabPosition
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.uhden.R
import dev.uhden.model.CoinsInfo
import dev.uhden.model.Wallet
import dev.uhden.services.WalletState
import dev.uhden.ui.components.WalletProgressIndicator
import dev.uhden.ui.home.graph.routes.SendScreenRoute
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.util.Formats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.inject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoinsScreen(
    modifier: Modifier = Modifier,
    navigateToSpend: (route: SendScreenRoute) -> Unit = {},
    onBackPress: () -> Unit = {},
    selected: Set<String> = setOf(),
) {
    val walletState: WalletState by inject(WalletState::class.java)
    val scope = rememberCoroutineScope()
    val owner by walletState.accountOwner.collectAsState(null)
    val coins by walletState.coins.collectAsState(arrayListOf())
    var selectedCoins by remember {
        mutableStateOf<Set<String>>(selected)
    }
    val connectionStatus by walletState.walletConnectionStatus.collectAsState(
        Wallet.ConnectionStatus.ConnectionStatus_Disconnected,
    )
    val loading by walletState.isLoading.collectAsState(false)
    val hideAmounts by walletState.hideAmountsFlow.collectAsState(false)
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val lightWallet by walletState.lightWallet.collectAsState(false)
    val snackbar = remember { SnackbarHostState() }
    val failureMessage = stringResource(R.string.wallet_operation_failed)
    var mutating by remember { mutableStateOf(false) }
    // A refreshed wallet snapshot can invalidate previously selected outputs.
    // Keep keys for unfrozen, unspent outputs. Send resolves them again before construction.
    LaunchedEffect(coins, lightWallet) {
        selectedCoins =
            if (lightWallet) {
                emptySet()
            } else {
                selectedCoins.intersect(coins.filter { it.isSpendableSelection() }.map { it.pub_key }.toSet())
            }
    }
    LaunchedEffect(locked) {
        if (locked) {
            selectedCoins = emptySet()
            mutating = false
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
        if (locked || mutating || lightWallet || !coin.isSpendableSelection()) return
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
        floatingActionButtonPosition = FabPosition.Center,
        floatingActionButton = {
            AnimatedVisibility(
                modifier =
                    Modifier
                        .padding(
                            horizontal = 8.dp,
                            vertical = 8.dp,
                        ),
                visible = selectedCoins.isNotEmpty(),
                enter =
                    slideInVertically(
                        initialOffsetY = { it }, // Slide in from the bottom
                        animationSpec = tween(durationMillis = 220),
                    ),
                exit =
                    slideOutVertically(
                        targetOffsetY = { it }, // Slide out to the bottom
                        animationSpec = tween(durationMillis = 220),
                    ),
            ) {
                OutlinedButton(
                    enabled = !locked && !mutating && selectedCoins.isNotEmpty(),
                    colors =
                        ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            contentColor = MaterialTheme.colorScheme.onBackground,
                        ),
                    onClick = {
                        navigateToSpend(
                            SendScreenRoute(
                                coins = selectedCoins.toList(),
                                address = "",
                            ),
                        )
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = 12.dp,
                            ),
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(12.dp),
                ) {
                    Text(if (selectedCoins.isNotEmpty()) stringResource(R.string.confirm) else stringResource(R.string.spend))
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
            modifier =
                Modifier.padding(it).padding(
                    bottom = 44.dp,
                ),
        ) {
            item {
                WalletProgressIndicator()
                Text(
                    stringResource(R.string.frozen_outputs_note),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                if (lightWallet) {
                    Text(
                        stringResource(R.string.coin_control_lws_unavailable),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            items(coins.size) { index ->
                val coin = coins[index]
                ListItem(
                    modifier =
                        Modifier
                            .padding(
                                horizontal = 4.dp,
                                vertical = 6.dp,
                            ).clickable {
                                selectCoin(coin)
                            },
                    content = {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                stringResource(R.string.output_number, index + 1),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    if (hideAmounts || offline) {
                                        Formats.maskAmount(coin.amount)
                                    } else {
                                        Formats.getDisplayAmount(coin.amount)
                                    },
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (coin.frozen) {
                                    Text(
                                        stringResource(R.string.frozen),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                if (!coin.unlocked || !coin.keyImageKnown) {
                                    Text(
                                        stringResource(R.string.locked_output),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    },
                    supportingContent = {
                        SelectionContainer {
                            Text(
                                coin.pub_key,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                textAlign = TextAlign.Justify,
                            )
                        }
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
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
                            Checkbox(
                                checked = selectedCoins.contains(coin.pub_key),
                                enabled = !locked && !mutating && !lightWallet && coin.isSpendableSelection(),
                                onCheckedChange = { selectCoin(coin) },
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
                                    ),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

private fun CoinsInfo.isSpendableSelection(): Boolean = !frozen && !spent && unlocked && keyImageKnown && amount > 0L

@Preview(device = "id:pixel")
@Composable
private fun ReceiveScreenPreview() {
    AnonNeroTheme {
        CoinsScreen()
    }
}
