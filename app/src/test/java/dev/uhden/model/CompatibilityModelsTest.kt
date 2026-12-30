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

package dev.uhden.model

import dev.uhden.ui.util.incomingBySubaddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CompatibilityModelsTest {
    @Test
    fun `network type mapping preserves wire and backup names`() {
        for (type in NetworkType.entries) {
            assertEquals(type, NetworkType.fromInteger(type.value))
            assertEquals(type.toStringForBackUp(), "NetworkType_${type.name.removePrefix("NetworkType_")}")
        }
        assertEquals("mainnet", NetworkType.NetworkType_Mainnet.toString())
        assertEquals("testnet", NetworkType.NetworkType_Testnet.toString())
        assertEquals("stagenet", NetworkType.NetworkType_Stagenet.toString())
        for (invalid in listOf(-1, 3, Int.MIN_VALUE, Int.MAX_VALUE)) {
            assertNull(NetworkType.fromInteger(invalid))
        }
    }

    @Test
    fun `transaction confirmation label direction and ordering compatibility`() {
        val base = transaction(confirmations = 9L, subaddressLabel = "", hash = "synthetic-hash")
        assertFalse(base.isConfirmed)
        assertEquals("#4", base.displayLabel)
        assertTrue(base.copyWith(confirmations = 10L).isConfirmed)
        assertEquals("real label", base.copyWith(subaddressLabel = "real label").displayLabel)
        assertEquals("#4", base.copyWith(subaddressLabel = "2024-01-02-03:04:05").displayLabel)
        assertNull(base.copyWith(subaddressLabel = null).displayLabel)
        assertEquals(TransactionInfo.Direction.Direction_In, TransactionInfo.Direction.fromInteger(0))
        assertEquals(TransactionInfo.Direction.Direction_Out, TransactionInfo.Direction.fromInteger(1))
        assertEquals(TransactionInfo.Direction.Direction_Out, TransactionInfo.Direction.fromInteger(99))

        val newer = base.copyWith(timestamp = 20L)
        val older = base.copyWith(timestamp = 10L)
        assertTrue(newer.compareTo(older) < 0)
        assertTrue(older.compareTo(newer) > 0)
        assertEquals(0, newer.compareTo(base.copyWith(timestamp = 20L)))
        assertEquals("synthetic-hash", base.getListKey())
        assertNotEquals(
            base.copyWith(hash = "").getListKey(),
            base.copyWith(hash = "", accountIndex = 1).getListKey(),
        )
    }

    @Test
    fun `pending payment review enforces exact account address and amount rows`() {
        val payment = PendingPayment(1, listOf("first", "second"), listOf(1L, 2L), paymentId = "payment")
        assertEquals("payment", payment.paymentId)
        assertEquals(
            listOf(SigningSummary.Destination("first", 1L), SigningSummary.Destination("second", 2L)),
            payment.review(1, 3L),
        )
        val sweep = PendingPayment(0, listOf("first"), null)
        assertEquals(listOf(SigningSummary.Destination("first", 3L)), sweep.review(0, 3L))
        val invalidCases =
            listOf(
                payment.review(0, 3L),
                payment.review(1, 0L),
                payment.review(1, -1L),
                payment.review(1, 2L),
                PendingPayment(0, emptyList(), listOf(1L)).review(0, 1L),
                PendingPayment(0, listOf("first", "second"), listOf(1L)).review(0, 1L),
                PendingPayment(0, listOf(" "), listOf(1L)).review(0, 1L),
                PendingPayment(0, listOf("first"), listOf(0L)).review(0, 1L),
                PendingPayment(0, listOf("first", "second"), listOf(1L, 2L)).review(0, 4L),
                pendingPaymentAmount(
                    PendingPayment(0, listOf("first", "second"), listOf(Long.MAX_VALUE, 2L)),
                ),
            )
        invalidCases.forEach { assertNull(it) }
    }

    @Test
    fun `coin ordering sorts by amount descending then hash ascending`() {
        val first = coin(amount = 10L, hash = "a")
        val second = coin(amount = 10L, hash = "b")
        val larger = coin(amount = 20L, hash = "z")
        assertTrue(first.compareTo(second) < 0)
        assertTrue(second.compareTo(first) > 0)
        assertTrue(larger.compareTo(first) < 0)
        assertTrue(first.compareTo(larger) > 0)
        assertEquals(0, first.compareTo(coin(amount = 10L, hash = "a")))
    }

    @Test
    fun `subaddress totals preserve atomic amounts and isolate accounts`() {
        val first = transaction(2, null, null)
        val other = transaction(1, null, null).apply { addressIndex = 7 }
        val outgoing = transaction(1, null, null).apply { direction = TransactionInfo.Direction.Direction_Out }
        val rows = listOf(first, first, other, outgoing, first.copyWith(accountIndex = 1))
        assertEquals(mapOf(4 to 2L, 7 to 1L), incomingBySubaddress(0, rows))
        assertEquals(mapOf(4 to 1L), incomingBySubaddress(1, rows))
        first.amount = Long.MAX_VALUE
        assertThrows(ArithmeticException::class.java) { incomingBySubaddress(0, rows) }
    }

    private fun pendingPaymentAmount(payment: PendingPayment): List<SigningSummary.Destination>? = payment.review(0, Long.MAX_VALUE)

    private fun coin(
        amount: Long,
        hash: String,
    ) = CoinsInfo(
        unlockTime = 0,
        spent = false,
        key = "key",
        amount = amount,
        hash = hash,
        pub_key = "",
        frozen = false,
        creationTime = 0,
    )

    private fun transaction(
        confirmations: Long,
        subaddressLabel: String?,
        hash: String?,
        timestamp: Long = 1L,
        accountIndex: Int = 0,
    ): TransactionInfo =
        TransactionInfo(
            direction = TransactionInfo.Direction.Direction_In.value,
            isPending = false,
            isFailed = false,
            amount = 1L,
            fee = 2L,
            blockheight = 3L,
            hash = hash,
            timestamp = timestamp,
            paymentId = null,
            accountIndex = accountIndex,
            addressIndex = 4,
            confirmations = confirmations,
            subaddressLabel = subaddressLabel,
            transfers = null,
        )

    private fun TransactionInfo.copyWith(
        confirmations: Long = this.confirmations,
        subaddressLabel: String? = this.subaddressLabel,
        hash: String? = this.hash,
        timestamp: Long = this.timestamp,
        accountIndex: Int = this.accountIndex,
    ): TransactionInfo =
        TransactionInfo(
            direction = direction.value,
            isPending = isPending,
            isFailed = isFailed,
            amount = amount,
            fee = fee,
            blockheight = blockheight,
            hash = hash,
            timestamp = timestamp,
            paymentId = paymentId,
            accountIndex = accountIndex,
            addressIndex = addressIndex,
            confirmations = confirmations,
            subaddressLabel = subaddressLabel,
            transfers = transfers,
        )
}
