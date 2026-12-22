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

package dev.uhden.ui.home.spend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ImportedReviewTest {
    private val address = "44AFFq5kSiGBoZQm3vW6cD7eF8gH9iJ2kL3mN4pQ5rS6tU7vW8xY9zA"

    @Test
    fun `parsed confirmation drives imported review rows`() {
        val message =
            "Loaded 1 transactions, for 0.500100000000, fee 0.000100000000, " +
                "sending 0.500000000000 to $address, no change, with min ring size 16."
        val model = importedReviewModel(message)
        assertNotNull(model)
        requireNotNull(model)
        assertEquals(500_000_000_000L, model.amount)
        assertEquals(100_000_000L, model.fee)
        assertEquals(500_100_000_000L, model.total)
        assertEquals(
            address,
            model.summary
                ?.destinations
                ?.single()
                ?.address,
        )
        assertNull(model.confirmationMessage)
    }

    @Test
    fun `malformed confirmation falls back to raw sentence and blank or overflow is rejected`() {
        val raw = "Loaded 1 transactions, unrecognised format"
        val rawModel = importedReviewModel(raw)
        assertEquals(raw, rawModel?.confirmationMessage)
        assertNull(rawModel?.summary)
        assertNull(importedReviewModel(""))
        assertNull(importedReviewModel("   "))
        val splitSet =
            "Loaded 2 transactions, for 0.500100000000, fee 0.000100000000, " +
                "sending 0.500000000000 to $address, no change, with min ring size 16."
        assertEquals(2L, importedReviewModel(splitSet)?.summary?.txCount)
    }

    @Test
    fun `imported review carries payment id metadata from wallet2`() {
        val paymentId = "cd".repeat(32)
        val message =
            "Loaded 1 transactions, for 0.500100000000, fee 0.000100000000, " +
                "sending 0.500000000000 to $address, no change, with min ring size 16."
        val model = importedReviewModel(message, paymentId)
        assertEquals(paymentId, model?.paymentId)
        assertNull(importedReviewModel(message, " ")?.paymentId)
    }
}
