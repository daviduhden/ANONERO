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

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NeroKeyPayloadTest {
    private val address = "4" + "A".repeat(94)
    private val viewKey = "ab".repeat(32)
    private val payload =
        NeroKeyPayload(
            primaryAddress = address,
            privateViewKey = viewKey,
            restoreHeight = 123_456L,
            version = 1,
        )

    @Test
    fun `encodes the exact ANON to NERO view-only contract`() {
        val encoded = NeroKeyPayloadCodec.encode(payload)
        assertTrue(encoded.contains("\"primaryAddress\":\"$address\""))
        assertTrue(encoded.contains("\"privateViewKey\":\"$viewKey\""))
        assertTrue(encoded.contains("\"restoreHeight\":123456"))
        assertTrue(encoded.contains("\"version\":1"))
        assertFalse(encoded.contains("spend", ignoreCase = true))
        val decoded = NeroKeyPayloadCodec.decode(encoded)
        assertNotNull(decoded)
        requireNotNull(decoded)
        assertTrue(decoded.primaryAddress == address)
        assertTrue(decoded.privateViewKey == viewKey)
        assertTrue(decoded.restoreHeight == 123_456L)
        assertTrue(decoded.version == 1)
    }

    @Test
    fun `rejects unsupported versions malformed keys and extra fields`() {
        val encoded = NeroKeyPayloadCodec.encode(payload)
        assertNull(NeroKeyPayloadCodec.decode(encoded, expectedVersion = 2))
        assertNull(
            NeroKeyPayloadCodec.decode(encoded.replace("\"version\":1", "\"version\":2")),
        )
        assertNull(NeroKeyPayloadCodec.decode(encoded.replace("\"version\":1", "\"version\":0")))
        assertNull(NeroKeyPayloadCodec.decode(encoded.replace(viewKey, "zz".repeat(32))))
        assertNull(NeroKeyPayloadCodec.decode(encoded.replace(viewKey, viewKey.dropLast(1))))
        assertNull(NeroKeyPayloadCodec.decode(encoded.replace(viewKey, "0".repeat(64))))
        assertNull(
            NeroKeyPayloadCodec.decode(encoded.replace(address, "0" + address.drop(1))),
        )
        assertNull(
            NeroKeyPayloadCodec.decode(encoded.replace("\"version\":1", "\"version\":1,\"spendKey\":\"x\"")),
        )
        assertNull(NeroKeyPayloadCodec.decode(encoded.replace("123456", "-1")))
        assertNull(NeroKeyPayloadCodec.decode("not json"))
    }

    @Test
    fun `rejects heights beyond the supported restore range`() {
        val high =
            NeroKeyPayload(
                primaryAddress = payload.primaryAddress,
                privateViewKey = payload.privateViewKey,
                restoreHeight = dev.uhden.util.MAX_RESTORE_HEIGHT + 1,
                version = payload.version,
            )
        assertFalse(NeroKeyPayloadCodec.validate(high))
        assertThrows(IllegalArgumentException::class.java) {
            NeroKeyPayloadCodec.encode(high)
        }
    }
}
