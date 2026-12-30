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

import dev.uhden.model.CoinsInfo
import dev.uhden.ui.home.graph.routes.SendScreenRoute
import dev.uhden.util.MultiPaymentPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentDraftTest {
    @Test
    fun `only an explicit empty sweep delegates the amount to wallet2`() {
        val exact = SendInput(address = "first", amount = "0.000000000001")
        val sweep = exact.toggleSweep()
        assertTrue(sweep.sweep)
        assertEquals("", sweep.amount)
        assertEquals(0L, sweep.atomicAmount())
        assertNull(sweep.toggleSweep().atomicAmount())
        for (invalid in listOf("0", "1", " ", "0.000000000001", "-1")) {
            assertNull(SendInput(amount = invalid, sweep = true).atomicAmount())
        }
        assertNull(SendInput(amount = "0").atomicAmount())
        assertNull(SendInput(amount = "0.0000000000001").atomicAmount())
        assertNull(SendInput(amount = "9223372.036854775808").atomicAmount())
    }

    @Test
    fun `new amounts and different recipients disarm a sweep`() {
        val sweep = SendInput(address = "first", paymentId = "synthetic").toggleSweep()
        val exact = sweep.editAmount("0.000000000001")
        assertFalse(exact.sweep)
        assertEquals(1L, exact.atomicAmount())
        assertEquals("synthetic", exact.paymentId)
        val edited = sweep.editAddress("second")
        assertFalse(edited.sweep)
        assertNull(edited.atomicAmount())
        assertNull(edited.paymentId)
        assertSame(sweep, sweep.editAddress(" first "))
    }

    @Test
    fun `scanned requests replace prior amounts and payment IDs without rounding`() {
        val exact = SendInput.from(SendScreenRoute("synthetic", Long.MAX_VALUE, "test-id"))
        assertEquals(Long.MAX_VALUE, exact.atomicAmount())
        assertEquals("test-id", exact.paymentId)
        assertFalse(exact.sweep)
        val empty = SendInput.from(SendScreenRoute("second"))
        assertEquals("", empty.amount)
        assertNull(empty.atomicAmount())
        assertNull(empty.paymentId)
        assertFalse(empty.sweep)
    }

    @Test
    fun `targeted batch scans replace all fields in just one row`() {
        val rows = listOf(RecipientInput("original", "5"), RecipientInput("second", "2"))
        val plain = SendScreenRoute("replacement")
        assertEquals(listOf(RecipientInput("replacement", ""), rows[1]), scannedRecipients(rows, 0, plain))
        assertEquals(
            listOf(rows[0], RecipientInput("replacement", "0.000000000001")),
            scannedRecipients(rows, 1, plain.copy(amount = 1L)),
        )
        assertNull(scannedRecipients(rows, 0, plain.copy(paymentId = "unsupported")))
        assertNull(scannedRecipients(rows, 0, plain.copy(amount = -1L)))
        assertNull(scannedRecipients(rows, -1, plain))
        assertNull(scannedRecipients(rows, rows.size, plain))
        assertEquals("original", rows[0].address)
    }

    @Test
    fun `general scans preserve partial rows and never replace the first full row`() {
        val rows = listOf(RecipientInput("first", "1"), RecipientInput(amount = "2"))
        val incoming = SendScreenRoute("replacement")
        val appended = rows + RecipientInput("replacement")
        assertEquals(appended, scannedRecipients(rows, null, incoming))
        assertEquals(appended, scannedRecipients(rows + RecipientInput(), null, incoming))
        assertNull(scannedRecipients(List(MultiPaymentPolicy.MAX_RECIPIENTS) { rows[0] }, null, incoming))
        assertNull(scannedRecipients(emptyList(), null, incoming))
    }

    @Test
    fun `native request must still match each ordered recipient and amount`() {
        val rows = listOf(RecipientInput("a", "1.000"), RecipientInput("b", "0.000000000001"))
        val request = listOf("a" to 1_000_000_000_000L, "b" to 1L)
        assertTrue(rows.matchesPayment(request))
        assertFalse(rows.matchesPayment(request.reversed()))
        assertFalse(rows.matchesPayment(request.dropLast(1)))
        assertFalse(rows.matchesPayment(listOf(request.first(), "b" to 2L)))
        assertFalse(rows.matchesPayment(listOf(request.first(), "a" to 1L)))
    }

    @Test
    fun `output resolution rejects incomplete duplicated and unavailable selections`() {
        val coin = CoinsInfo(0L, false, "example", 4L, "", "one", false, 0L, unlocked = true, keyImageKnown = true)
        val other = coin.copy(pub_key = "two", key = "another")
        val outputs = listOf(coin, other)
        val single = setOf("one")
        assertEquals(setOf(coin), resolveSelectedOutputs(single, outputs, 0))
        assertEquals(outputs.toSet(), resolveSelectedOutputs(setOf("two", "one"), outputs, 0))
        assertNull(resolveSelectedOutputs(emptySet(), outputs, 0))
        assertNull(resolveSelectedOutputs(single, outputs, 1))
        assertNull(resolveSelectedOutputs(single, listOf(coin, coin), 0))
        assertNull(resolveSelectedOutputs(single, listOf(coin, other.copy(key = coin.key)), 0))
        assertNull(resolveSelectedOutputs(setOf("one", "missing"), outputs, 0))
        assertNull(resolveSelectedOutputs(single, listOf(coin.copy(frozen = true)), 0))
        assertNull(resolveSelectedOutputs(single, listOf(coin.copy(keyImageKnown = false)), 0))
    }

    @Test
    fun `unresolved or overflowing selection never borrows the account balance`() {
        val first = CoinsInfo(0L, false, "synthetic", 4L, "", "first", false, 0L)
        val second = first.copy(pub_key = "second", amount = 5L)
        assertNull(selectedBalance(null, 100L))
        assertEquals(100L, selectedBalance(emptySet(), 100L))
        assertEquals(9L, selectedBalance(setOf(first, second), 100L))
        assertNull(selectedBalance(setOf(first, second.copy(amount = Long.MAX_VALUE)), 100L))
    }

    @Test
    fun `pay to many confirmation is required only with an active manual coin selection`() {
        val coin = CoinsInfo(0L, false, "synthetic", 4L, "", "one", false, 0L)
        assertFalse(payToManyRequiresSelectionConfirmation(null))
        assertFalse(payToManyRequiresSelectionConfirmation(emptySet()))
        assertTrue(payToManyRequiresSelectionConfirmation(setOf(coin)))
    }

    @Test
    fun `draft survives subscriber changes but not a lock or owner change`() =
        runBlocking {
            val owners = MutableStateFlow<Int?>(0)
            val locks = MutableStateFlow(false)
            val scope = CoroutineScope(coroutineContext + Job())
            try {
                withTimeout(5_000) {
                    val draft = paymentDraft(scope, owners, locks) { index -> SendInput("synthetic-$index") }
                    val original = draft.filterNotNull().first()
                    assertSame(original, draft.filterNotNull().first())
                    locks.value = true
                    draft.first { it == null }
                    locks.value = false
                    val unlocked = draft.filterNotNull().first()
                    assertNotSame(original, unlocked)
                    owners.value = 1
                    val switched = draft.filterNotNull().first { it.address == "synthetic-1" }
                    assertNotSame(unlocked, switched)
                    owners.value = null
                    draft.first { it == null }
                    assertNull(draft.value)
                }
            } finally {
                scope.cancel()
            }
        }
}
