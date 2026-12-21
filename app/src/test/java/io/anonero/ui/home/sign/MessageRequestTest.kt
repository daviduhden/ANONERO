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

package io.anonero.ui.home.sign

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageRequestTest {
    private val message = "  🧭\nПример\u0000"
    private val address = "synthetic second account"
    private val request = MessageRequest(message, address)
    private val unexpectedSign: (String, String) -> String = { _, _ -> error("Unexpected signing") }
    private val unexpectedVerify: (String, String, String) -> Boolean = { _, _, _ -> error("Unexpected verification") }

    @Test
    fun exactMessageAndAccountAreUsedForSigningAndVerification() {
        val result =
            request.sign(
                viewOnly = false,
                current = { true },
                sign = { text, selected ->
                    assertEquals(message, text)
                    assertEquals(address, selected)
                    "synthetic signature"
                },
                verify = { text, selected, signature ->
                    text == message && selected == address && signature == "synthetic signature"
                },
            )
        assertEquals("synthetic signature", result)
        assertTrue(request.matches(message, address))
        assertFalse(request.matches(message.trim(), address))
        assertFalse(request.matches(message, "other account"))
    }

    @Test
    fun signingRefusesViewOnlyLockedOrInvalidInputBeforeNativeWork() {
        assertNull(request.sign(true, { true }, unexpectedSign, unexpectedVerify))
        assertNull(request.sign(false, { false }, unexpectedSign, unexpectedVerify))
        for (invalid in listOf(MessageRequest("", address), MessageRequest(message, " "), MessageRequest("\uD800", address))) {
            assertNull(invalid.sign(false, { true }, unexpectedSign, unexpectedVerify))
        }
        assertFalse(request.verify("\uDC00", unexpectedVerify))
    }

    @Test
    fun changedOwnerOrLockWithholdsResultAtEitherCallback() {
        var current = true
        assertNull(
            request.sign(false, { current }, { _, _ ->
                current = false
                "signature"
            }, unexpectedVerify),
        )
        current = true
        assertNull(
            request.sign(false, { current }, { _, _ -> "signature" }) { _, _, _ ->
                current = false
                true
            },
        )
    }

    @Test
    fun missingOrUnverifiedSignatureIsNeverPublished() {
        assertNull(request.sign(false, { true }, { _, _ -> "" }, unexpectedVerify))
        assertNull(request.sign(false, { true }, { _, _ -> "signature" }) { _, _, _ -> false })
    }

    @Test
    fun verificationUsesTheExactSubmittedInputs() {
        assertTrue(
            request.verify("synthetic proof") { text, selected, signature ->
                text == message && selected == address && signature == "synthetic proof"
            },
        )
        assertFalse(request.verify("rejected") { _, _, _ -> false })
    }

    @Test
    fun cancellationPropagatesWithoutTryingAnotherAddress() {
        assertThrows(CancellationException::class.java) {
            request.sign(false, { true }, { _, _ -> throw CancellationException() }, unexpectedVerify)
        }
    }
}
