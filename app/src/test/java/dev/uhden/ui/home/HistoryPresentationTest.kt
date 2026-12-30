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

import dev.uhden.model.TransactionInfo
import dev.uhden.model.Transfer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class HistoryPresentationTest {
    private fun transaction() =
        TransactionInfo(
            direction = TransactionInfo.Direction.Direction_Out.value,
            isPending = false,
            isFailed = false,
            amount = 1000000000001L,
            fee = 1001L,
            blockheight = 120L,
            hash = "synthetic-id",
            timestamp = 42L,
            paymentId = null,
            accountIndex = 2,
            addressIndex = 1,
            confirmations = 10L,
            subaddressLabel = "Workshop",
            transfers = listOf(Transfer(1000000000001L, "TestDestination"), Transfer(0L, null)),
        ).apply { notes = "Winter order" }

    @Test
    fun `failed and pending reports override the confirmation counter`() {
        val tx = transaction()
        assertEquals(ReceiptStatus.CONFIRMED, tx.receiptStatus)
        tx.isPending = true
        assertEquals(ReceiptStatus.PENDING, tx.receiptStatus)
        tx.isFailed = true
        assertEquals(ReceiptStatus.FAILED, tx.receiptStatus)
        assertFalse(tx.matchesHistory(2, HistoryFilter.PENDING, ""))
        assertTrue(tx.matchesHistory(2, HistoryFilter.FAILED, ""))
        tx.isFailed = false
        tx.isPending = false
        tx.confirmations = 9L
        assertEquals(ReceiptStatus.CONFIRMING, tx.receiptStatus)
        tx.confirmations = 0L
        assertEquals(ReceiptStatus.PENDING, tx.receiptStatus)
        tx.confirmations = -1L
        assertEquals(ReceiptStatus.UNKNOWN, tx.receiptStatus)
    }

    @Test
    fun `history search scopes fields to the requested account and filter`() {
        val tx = transaction()
        for (text in listOf("SYNTHETIC", "order", "workshop", "TestDest")) {
            assertTrue(tx.matchesHistory(2, HistoryFilter.OUTGOING, text))
            assertFalse(tx.matchesHistory(2, HistoryFilter.INCOMING, text))
            assertFalse(tx.matchesHistory(1, HistoryFilter.ALL, text))
        }
        assertFalse(tx.matchesHistory(2, HistoryFilter.ALL, "testdest"))
        assertFalse(tx.matchesHistory(2, HistoryFilter.ALL, tx.amount.toString()))
        tx.direction = TransactionInfo.Direction.Direction_In
        tx.hash = null
        tx.transfers = null
        tx.notes = null
        tx.subaddressLabel = null
        assertTrue(tx.matchesHistory(2, HistoryFilter.INCOMING, ""))
        assertFalse(tx.matchesHistory(2, HistoryFilter.ALL, "null"))
    }

    @Test
    fun `only visible outgoing full wallet payments qualify for key lookup`() {
        val tx = transaction()
        assertTrue(tx.canRevealKey(viewOnly = false, amountsHidden = false))
        assertFalse(tx.canRevealKey(viewOnly = true, amountsHidden = false))
        assertFalse(tx.canRevealKey(viewOnly = false, amountsHidden = true))
        tx.isFailed = true
        assertFalse(tx.canRevealKey(viewOnly = false, amountsHidden = false))
        tx.isFailed = false
        tx.direction = TransactionInfo.Direction.Direction_In
        assertFalse(tx.canRevealKey(viewOnly = false, amountsHidden = false))
        tx.direction = TransactionInfo.Direction.Direction_Out
        tx.hash = " "
        assertFalse(tx.canRevealKey(viewOnly = false, amountsHidden = false))
    }

    @Test
    fun `locked balance requires known consistent atomic values`() {
        assertNull(lockedAmount(null, 0L))
        assertNull(lockedAmount(1L, null))
        assertNull(lockedAmount(1L, 2L))
        assertNull(lockedAmount(0L, -1L))
        assertNull(lockedAmount(-1L, 0L))
        assertEquals(0L, lockedAmount(0L, 0L))
        assertEquals(1L, lockedAmount(Long.MAX_VALUE, Long.MAX_VALUE - 1L))
    }

    @Test
    fun `history days use the local time zone and omit unknown dates`() {
        assertEquals(LocalDate.of(1970, 1, 1), historyDateTime(1L, ZoneOffset.UTC)?.toLocalDate())
        assertEquals(LocalDate.of(1969, 12, 31), historyDateTime(1L, ZoneOffset.ofHours(-1))?.toLocalDate())
        assertNull(historyDateTime(0L, ZoneOffset.UTC))
        assertNull(historyDateTime(Long.MAX_VALUE, ZoneOffset.UTC))
    }
}
