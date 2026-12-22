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

package dev.uhden.model

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelBoundsTest {
    @Test
    fun `balance total rejects signed overflow`() {
        assertThrows(ArithmeticException::class.java) {
            BalanceInfo(Long.MAX_VALUE, 1L).total
        }
    }

    @Test
    fun `subaddress comparison orders extreme indices without subtraction overflow`() {
        val low = Subaddress(Int.MIN_VALUE, 0, "low", "")
        val high = Subaddress(Int.MAX_VALUE, Int.MAX_VALUE, "high", "")
        assertTrue(low.compareTo(high) > 0)
        assertTrue(high.compareTo(low) < 0)
    }

    @Test
    fun `transaction list keys distinguish blank hashes and related fields`() {
        val base =
            TransactionInfo(
                direction = TransactionInfo.Direction.Direction_In.value,
                isPending = false,
                isFailed = false,
                amount = 1L,
                fee = 2L,
                blockheight = 3L,
                hash = "",
                timestamp = 4L,
                paymentId = null,
                accountIndex = 0,
                addressIndex = 0,
                confirmations = 5L,
                subaddressLabel = null,
                transfers = null,
            )
        val other =
            TransactionInfo(
                direction = TransactionInfo.Direction.Direction_In.value,
                isPending = false,
                isFailed = false,
                amount = 1L,
                fee = 2L,
                blockheight = 3L,
                hash = null,
                timestamp = 4L,
                paymentId = null,
                accountIndex = 0,
                addressIndex = 1,
                confirmations = 5L,
                subaddressLabel = null,
                transfers = null,
            )
        assertNotEquals(base.getListKey(), other.getListKey())
    }
}
