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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.TransactionInfo
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.util.Formats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val RECENT_LIMIT = 5
private const val SEARCH_LIMIT = 128

/** WalletState owns the account-filtered history in descending timestamp order. */
@Composable
internal fun visibleHistory(
    source: List<TransactionInfo>?,
    account: Int?,
    historyOnly: Boolean,
    filter: HistoryFilter,
    search: String,
): List<TransactionInfo>? {
    if (source == null || account == null) return null
    if (!historyOnly) return source.take(RECENT_LIMIT)
    val query = search.trim()
    if (filter == HistoryFilter.ALL && query.isEmpty()) return source

    var result by remember(source, account, filter, query) { mutableStateOf<List<TransactionInfo>?>(null) }
    LaunchedEffect(source, account, filter, query) {
        result =
            withContext(Dispatchers.Default) {
                source.filter { tx ->
                    ensureActive()
                    tx.matchesHistory(account, filter, query)
                }
            }
    }
    return result
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HistoryControls(
    account: Int?,
    search: String,
    filter: HistoryFilter,
    onSearch: (String) -> Unit,
    onFilter: (HistoryFilter) -> Unit,
    accountLabel: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
        if (account != null) {
            val heading =
                if (!accountLabel.isNullOrBlank()) {
                    accountLabel
                } else {
                    stringResource(R.string.account_default_label, account)
                }
            Text(
                heading,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
        }
        OutlinedTextField(
            value = search,
            onValueChange = { if (it.length <= SEARCH_LIMIT) onSearch(it) },
            label = { Text(stringResource(R.string.history_search)) },
            supportingText = { Text(stringResource(R.string.history_search_hint)) },
            modifier = Modifier.fillMaxWidth(),
            enabled = account != null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
            trailingIcon = {
                if (search.isNotEmpty()) {
                    IconButton(onClick = { onSearch("") }) {
                        Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.history_clear_search))
                    }
                }
            },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
            HistoryFilter.entries.forEach { option ->
                FilterChip(
                    selected = option == filter,
                    onClick = { onFilter(option) },
                    label = { Text(stringResource(option.title)) },
                    modifier = Modifier.heightIn(min = WalletLayout.touch),
                )
            }
        }
    }
}

@Composable
internal fun HistoryDayHeader(
    rows: List<TransactionInfo>,
    index: Int,
    zone: ZoneId,
) {
    val date = historyDateTime(rows[index].timestamp, zone)?.toLocalDate()
    if (index > 0 && date == historyDateTime(rows[index - 1].timestamp, zone)?.toLocalDate()) return
    val locale = LocalResources.current.configuration.locales[0]
    val formatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    Text(
        date?.format(formatter) ?: stringResource(R.string.history_date_unavailable),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = WalletLayout.gutter).semantics { heading() },
    )
}

@Composable
private fun receiptStatusLabel(tx: TransactionInfo): String {
    val state =
        when (tx.receiptStatus) {
            ReceiptStatus.FAILED -> return stringResource(R.string.history_failed)
            ReceiptStatus.PENDING -> return stringResource(R.string.history_pending)
            ReceiptStatus.UNKNOWN -> return stringResource(R.string.network_status_unavailable)
            ReceiptStatus.CONFIRMING -> R.string.history_confirming
            ReceiptStatus.CONFIRMED -> R.string.history_confirmed
        }
    val locale = LocalResources.current.configuration.locales[0]
    val numbers = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val count =
        pluralStringResource(
            R.plurals.history_confirmations,
            tx.confirmations.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            numbers.format(tx.confirmations),
        )
    return stringResource(R.string.network_mode_status, stringResource(state), count)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransactionItem(
    tx: TransactionInfo,
    modifier: Modifier = Modifier,
    hideAmounts: Boolean = true,
    timeOnly: Boolean = false,
    showTime: Boolean = true,
) {
    val incoming = tx.direction == TransactionInfo.Direction.Direction_In
    val locale = LocalResources.current.configuration.locales[0]
    val time = remember(locale) { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale) }
    val date = historyDateTime(tx.timestamp, ZoneId.systemDefault())
    Column(modifier = modifier.fillMaxWidth().heightIn(min = WalletLayout.touch)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = WalletLayout.gap),
            horizontalArrangement = Arrangement.spacedBy(WalletLayout.gap),
            verticalAlignment = Alignment.Top,
        ) {
            // Text identifies direction even when icons or colors are unavailable.
            Icon(
                if (incoming) AnonIcons.ArrowDownLeft else AnonIcons.ArrowUpRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(WalletLayout.gutter),
                ) {
                    Text(
                        stringResource(if (incoming) R.string.a11y_incoming else R.string.a11y_outgoing),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    HistoryAmount(tx.amount, hideAmounts)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(WalletLayout.gutter)) {
                    Text(
                        receiptStatusLabel(tx),
                        color = if (tx.isFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (showTime) {
                        Text(
                            when {
                                date == null -> stringResource(R.string.history_date_unavailable)
                                timeOnly -> date.format(time)
                                else -> Formats.formatTransactionDateTime(tx.timestamp)
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
        HorizontalDivider()
    }
}
