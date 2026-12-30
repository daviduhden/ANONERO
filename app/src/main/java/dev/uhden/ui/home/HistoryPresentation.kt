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

import androidx.annotation.StringRes
import dev.uhden.R
import dev.uhden.model.TransactionInfo
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

internal enum class HistoryFilter(
    @StringRes val title: Int,
) {
    ALL(R.string.history_all),
    INCOMING(R.string.history_incoming),
    OUTGOING(R.string.history_outgoing),
    PENDING(R.string.history_pending),
    FAILED(R.string.history_failed),
}

internal enum class ReceiptStatus {
    FAILED,
    PENDING,
    CONFIRMING,
    CONFIRMED,
    UNKNOWN,
}

/** wallet2 can report a failed or pending transaction independently of its height. */
internal val TransactionInfo.receiptStatus: ReceiptStatus
    get() =
        when {
            isFailed -> ReceiptStatus.FAILED
            isPending || confirmations == 0L -> ReceiptStatus.PENDING
            confirmations < 0L -> ReceiptStatus.UNKNOWN
            isConfirmed -> ReceiptStatus.CONFIRMED
            else -> ReceiptStatus.CONFIRMING
        }

internal fun TransactionInfo.matchesHistory(
    account: Int,
    filter: HistoryFilter,
    query: String,
): Boolean {
    if (accountIndex != account) return false
    val inFilter =
        when (filter) {
            HistoryFilter.ALL -> true
            HistoryFilter.INCOMING -> direction == TransactionInfo.Direction.Direction_In
            HistoryFilter.OUTGOING -> direction == TransactionInfo.Direction.Direction_Out
            HistoryFilter.PENDING -> receiptStatus == ReceiptStatus.PENDING
            HistoryFilter.FAILED -> receiptStatus == ReceiptStatus.FAILED
        }
    if (!inFilter) return false
    // Addresses are case-sensitive. Amounts and secret transaction keys are never indexed.
    return query.isEmpty() ||
        hash?.contains(query, ignoreCase = true) == true ||
        notes?.contains(query, ignoreCase = true) == true ||
        subaddressLabel?.contains(query, ignoreCase = true) == true ||
        transfers?.any { it.address?.contains(query) == true } == true
}

internal fun TransactionInfo.canRevealKey(
    viewOnly: Boolean,
    amountsHidden: Boolean,
): Boolean =
    !viewOnly && !amountsHidden && !isFailed &&
        direction == TransactionInfo.Direction.Direction_Out && !hash.isNullOrBlank()

/** Separate wallet reads can transiently disagree. Never infer a negative or missing lock. */
internal fun lockedAmount(
    total: Long?,
    available: Long?,
): Long? =
    if (total != null && available != null && available in 0L..total) total - available else null

internal fun historyDateTime(
    timestamp: Long,
    zone: ZoneId,
): LocalDateTime? {
    if (timestamp <= 0L) return null
    return try {
        LocalDateTime.ofInstant(Instant.ofEpochSecond(timestamp), zone)
    } catch (_: DateTimeException) {
        null
    }
}
