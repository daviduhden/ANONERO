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

package dev.uhden.ui.home.graph.routes

import dev.uhden.model.Subaddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ProcessRoutePayloadsTest {
    @Test
    fun `payment payload requires an opaque token and is removed after use`() {
        val request = SendScreenRoute("SyntheticAddress", amount = 5L)
        val token = ProcessRoutePayloads.rememberSend(request)
        assertFalse(token.contains("SyntheticAddress"))
        assertEquals(request, ProcessRoutePayloads.send(token))
        ProcessRoutePayloads.removeSend(token)
        assertNull(ProcessRoutePayloads.send(token))
    }

    @Test
    fun `wallet payloads fail closed when cleared for lock or account change`() {
        val request =
            ReviewRequest(
                toAddress = "SyntheticAddress",
                draftKind = ReviewDraftKind.SINGLE_PENDING,
                singleAmount = 1L,
                wallet = null,
                profile = null,
                account = 0,
                draftTransaction = Any(),
            )
        val reviewToken = ProcessRoutePayloads.rememberReview(request)
        val transactionToken = ProcessRoutePayloads.rememberTransactionDetail("synthetic-tx")
        val subaddressToken =
            ProcessRoutePayloads.rememberSubaddress(
                Subaddress(0, 1, "SyntheticAddress", "label"),
            )
        ProcessRoutePayloads.rememberRestoreUri("content://fixture/wallet.anon")
        ProcessRoutePayloads.clearWalletPayloads()
        assertNull(ProcessRoutePayloads.review(reviewToken))
        assertNull(ProcessRoutePayloads.transactionId(transactionToken))
        assertNull(ProcessRoutePayloads.subaddress(subaddressToken))
        assertNull(ProcessRoutePayloads.restoreUri())
    }

    @Test
    fun `leaving Send for another payment flow removes only that send payload`() {
        val first = ProcessRoutePayloads.rememberSend(SendScreenRoute("SyntheticFirst", amount = 1L))
        val second = ProcessRoutePayloads.rememberSend(SendScreenRoute("SyntheticSecond", amount = 2L))
        ProcessRoutePayloads.removeSend(first)
        assertNull(ProcessRoutePayloads.send(first))
        assertEquals("SyntheticSecond", ProcessRoutePayloads.send(second)?.address)
        ProcessRoutePayloads.removeSend(second)
    }

    @Test
    fun `restore uri is process local and cleared on discard`() {
        ProcessRoutePayloads.rememberRestoreUri("content://fixture/backup.anon")
        assertEquals("content://fixture/backup.anon", ProcessRoutePayloads.restoreUri())
        ProcessRoutePayloads.clearRestoreUri()
        assertNull(ProcessRoutePayloads.restoreUri())
    }
}
