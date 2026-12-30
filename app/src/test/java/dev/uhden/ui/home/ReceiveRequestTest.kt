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

import dev.uhden.model.Subaddress
import dev.uhden.ui.home.graph.routes.SendScreenRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ReceiveRequestTest {
    @Test
    fun amountlessRequestsUseOnlyTheAddress() {
        assertEquals("Synthetic", receivePayload("Synthetic", ""))
        assertNull(receivePayload("", "1"))
        assertNull(receivePayload("Synthetic?field=a", "1"))
        assertNull(receivePayload("Synthetic/extra", ""))
    }

    @Test
    fun exactRequestsRoundTripThroughThePaymentScanner() {
        for ((text, atomic) in listOf(
            "0.000000000001" to 1L,
            "1.230000000000" to 1_230_000_000_000L,
            "9223372.036854775807" to Long.MAX_VALUE,
        )) {
            val payload = checkNotNull(receivePayload("Synthetic", text))
            val parsed = SendScreenRoute.parse(payload, validateAddress = { it == "Synthetic" })
            assertEquals(SendScreenRoute(address = "Synthetic", amount = atomic), parsed)
        }
        assertEquals("monero:Synthetic?tx_amount=1.23", receivePayload("Synthetic", "1.2300"))
    }

    @Test
    fun invalidAmountCannotSilentlyRevertToAnAmountlessRequest() {
        for (invalid in listOf("0", "-1", "1e2", "1,5", "123&x=3", "0.0000000000001", "9223372.036854775808")) {
            assertNull(receivePayload("Synthetic", invalid))
        }
    }

    @Test
    fun interruptedIssueRearmsInsteadOfDiscardingAnAddress() {
        val issued = Subaddress(1, 4, "Synthetic", "")
        assertEquals(
            ReceiveIssueDisposition.REARM,
            receiveIssueDisposition(ownerCurrent = false, issued = issued, accountIndex = 1),
        )
        assertEquals(
            ReceiveIssueDisposition.FAILED,
            receiveIssueDisposition(ownerCurrent = true, issued = null, accountIndex = 1),
        )
        assertEquals(
            ReceiveIssueDisposition.FAILED,
            receiveIssueDisposition(
                ownerCurrent = true,
                issued = Subaddress(1, 0, "Synthetic", ""),
                accountIndex = 1,
            ),
        )
        assertEquals(
            ReceiveIssueDisposition.FAILED,
            receiveIssueDisposition(ownerCurrent = true, issued = issued, accountIndex = 2),
        )
        assertEquals(
            ReceiveIssueDisposition.ISSUED,
            receiveIssueDisposition(ownerCurrent = true, issued = issued, accountIndex = 1),
        )
    }

    @Test
    fun onlyAnUnambiguousCurrentAddressCanBeDisplayedAndCopied() {
        val first = Subaddress(1, 3, "Synthetic", "test")
        val rows = listOf(first, Subaddress(1, 4, "Later", ""), Subaddress(2, 3, "Other", ""))
        assertSame(first, rows.receiveAddress(1, 3))
        assertSame(first, rows.receiveAddress(1, 3, "Synthetic"))
        assertNull(rows.receiveAddress(1, 3, "Other"))
        assertNull(rows.receiveAddress(2, 3, "Synthetic"))
        assertNull(rows.receiveAddress(1, 2))
        assertNull((rows + first).receiveAddress(1, 3))
        assertNull(listOf(Subaddress(1, 3, "", "")).receiveAddress(1, 3))
    }
}
