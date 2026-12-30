/*
 * Copyright (c) 2026, David Uhden Collado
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

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.Wallet
import dev.uhden.network.TransportConfig
import dev.uhden.network.TransportController
import dev.uhden.network.TransportState
import dev.uhden.network.TransportStatus
import dev.uhden.services.WalletAccount
import dev.uhden.services.WalletState
import dev.uhden.ui.components.WalletProgressIndicator
import dev.uhden.ui.home.graph.routes.AccountsRoute
import dev.uhden.ui.home.graph.routes.CoinsScreenRoute
import dev.uhden.ui.home.graph.routes.NetworkSettingsRoute
import dev.uhden.ui.home.graph.routes.ReceiveRoute
import dev.uhden.ui.home.graph.routes.SendRoute
import dev.uhden.ui.home.settings.labelRes
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
import dev.uhden.util.Formats
import org.koin.compose.koinInject

@Composable
internal fun HistoryAmount(
    amount: Long?,
    hidden: Boolean,
    style: TextStyle = MaterialTheme.typography.titleMedium,
) {
    val hiddenLabel = stringResource(R.string.history_hidden)
    val value =
        when {
            hidden -> Formats.HIDDEN_AMOUNT
            amount == null || amount < 0L -> stringResource(R.string.network_status_unavailable)
            else -> stringResource(R.string.review_amount_xmr, Formats.getExactDisplayAmount(amount))
        }
    Text(
        text = value,
        modifier = if (hidden) Modifier.clearAndSetSemantics { contentDescription = hiddenLabel } else Modifier,
        style = style,
        fontFamily = robotoMonoFamily,
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun WalletOverview(
    walletState: WalletState,
    owner: WalletAccount?,
    hidden: Boolean,
    offline: Boolean,
    coinControl: Boolean,
    navigateTo: (Any) -> Unit,
) {
    val accounts by walletState.accounts.collectAsStateWithLifecycle()
    val total by walletState.balanceInfo.collectAsStateWithLifecycle(null)
    val available by walletState.unLockedBalance.collectAsStateWithLifecycle(null)
    val status by walletState.walletStatus.collectAsStateWithLifecycle(walletState.walletStatusValue)
    val current = owner != null && walletState.isCurrentAccount(owner)
    val walletError = status?.status?.let { it != Wallet.StatusEnum.Status_Ok } == true
    val knownTotal = total?.takeIf { current && !walletError && it >= 0L }
    val knownAvailable = available?.takeIf { current && !walletError && it >= 0L && it <= (knownTotal ?: Long.MAX_VALUE) }
    val locked = lockedAmount(knownTotal, knownAvailable)
    val toggle = stringResource(if (hidden) R.string.history_show_amounts else R.string.history_hide_amounts)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(WalletLayout.gutter),
            verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
        ) {
            val label = if (!hidden && current) accounts.firstOrNull { it.index == owner?.index }?.label else null
            TextButton(
                onClick = { navigateTo(AccountsRoute) },
                modifier = Modifier.heightIn(min = WalletLayout.touch),
            ) {
                Text(
                    text =
                        if (current && owner != null) {
                            label?.takeIf { it.isNotBlank() } ?: stringResource(R.string.account_default_label, owner.index)
                        } else {
                            stringResource(R.string.accounts)
                        },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = WalletLayout.touch)
                        .combinedClickable(
                            enabled = current && !offline,
                            role = Role.Button,
                            onClickLabel = toggle,
                            onClick = { walletState.toggleHideAmounts() },
                            onLongClickLabel = if (coinControl) stringResource(R.string.coin_control) else null,
                            onLongClick = if (coinControl) ({ navigateTo(CoinsScreenRoute) }) else null,
                        ),
                verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(if (AnonConfig.viewOnly) R.string.history_view_only else R.string.history_available),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    if (!offline && current) {
                        // The whole balance is one labeled toggle.
                        Icon(if (hidden) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, contentDescription = null)
                    }
                }
                HistoryAmount(
                    amount = if (AnonConfig.viewOnly) knownTotal else knownAvailable,
                    hidden = hidden,
                    style = MaterialTheme.typography.headlineMedium,
                )
                if (AnonConfig.viewOnly) {
                    Text(stringResource(R.string.history_view_only_hint), style = MaterialTheme.typography.bodyMedium)
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(WalletLayout.section),
                        verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
                    ) {
                        Column {
                            Text(stringResource(R.string.total), style = MaterialTheme.typography.bodyMedium)
                            HistoryAmount(knownTotal, hidden, MaterialTheme.typography.bodyLarge)
                        }
                        if (locked != null) {
                            Column {
                                Text(stringResource(R.string.history_locked), style = MaterialTheme.typography.bodyMedium)
                                HistoryAmount(locked, hidden, MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }
            if (walletError) {
                Text(
                    stringResource(R.string.wallet_operation_failed),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(WalletLayout.gap),
                verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
            ) {
                Button(
                    onClick = { navigateTo(SendRoute()) },
                    enabled = current,
                    modifier = Modifier.weight(1f).heightIn(min = WalletLayout.touch),
                ) {
                    Text(stringResource(R.string.send))
                }
                FilledTonalButton(
                    onClick = { navigateTo(ReceiveRoute) },
                    enabled = current,
                    modifier = Modifier.weight(1f).heightIn(min = WalletLayout.touch),
                ) {
                    Text(stringResource(R.string.receive))
                }
            }
        }
    }
}

internal fun summaryTransportStatus(
    config: TransportConfig,
    transport: TransportState,
): TransportStatus =
    if (config.validationError() == null && transport.mode == config.mode) {
        transport.status
    } else {
        TransportStatus.UNAVAILABLE
    }

/** Show the selected provider independently of the connection reported by wallet2. */
@Composable
internal fun WalletRouteSummary(
    offline: Boolean,
    lightWallet: Boolean?,
    connection: Wallet.ConnectionStatus?,
    navigateTo: (Any) -> Unit,
) {
    val controller = koinInject<TransportController>()
    val config by controller.config.collectAsState()
    val transport by controller.state.collectAsState()
    val status = summaryTransportStatus(config, transport)
    val configError = config.validationError() != null
    val connectionLabel =
        when {
            offline -> R.string.offline
            connection == Wallet.ConnectionStatus.ConnectionStatus_WrongVersion -> R.string.node_status_wrong_version
            status != TransportStatus.READY -> R.string.disconnected
            connection == Wallet.ConnectionStatus.ConnectionStatus_Connected -> R.string.network_rpc_connected
            connection == null -> R.string.history_checking
            else -> R.string.disconnected
        }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = WalletLayout.touch)
                .clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.settings_network_nodes),
                ) { navigateTo(NetworkSettingsRoute) }
                .padding(vertical = WalletLayout.gap),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(WalletLayout.gutter),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Both the provider and connection status are given in text.
            Icon(AnonIcons.Server, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(
                        R.string.network_mode_status,
                        stringResource(config.mode.labelRes),
                        stringResource(status.labelRes()),
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
                val label = stringResource(connectionLabel)
                Text(
                    when (lightWallet) {
                        true -> stringResource(R.string.network_lws_status, label)
                        false -> stringResource(R.string.network_rpc_status, label)
                        null -> label
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (configError) {
                    Text(
                        stringResource(R.string.network_error_config),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        WalletProgressIndicator()
    }
}
