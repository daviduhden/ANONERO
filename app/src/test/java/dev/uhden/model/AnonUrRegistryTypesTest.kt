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

import com.sparrowwallet.hummingbird.ResultType
import com.sparrowwallet.hummingbird.UR
import com.sparrowwallet.hummingbird.URDecoder
import com.sparrowwallet.hummingbird.UREncoder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnonUrRegistryTypesTest {
    @Test
    fun `registry strings and tags stay stable for cross-app exchange`() {
        assertEquals(
            listOf("xmr-output", "xmr-keyimage", "xmr-txunsigned", "xmr-txsigned"),
            AnonUrRegistryTypes.entries.map { it.type },
        )
        assertEquals(listOf(610, 611, 612, 613), AnonUrRegistryTypes.entries.map { it.tag })
        AnonUrRegistryTypes.entries.forEach { type ->
            assertEquals(type, AnonUrRegistryTypes.fromString(type.type))
        }
        assertNull(AnonUrRegistryTypes.fromString("xmr-unknown"))
        assertNull(AnonUrRegistryTypes.fromString("XMR-OUTPUT"))
    }

    @Test
    fun `synthetic ANON and NERO payloads survive multi-fragment UR encoding`() {
        // Deterministic binary fixtures with bytes that are not UTF-8 text, mimicking
        // wallet2 exports without using real wallet data or funds.
        for ((index, type) in AnonUrRegistryTypes.entries.withIndex()) {
            val payload = ByteArray(257) { offset -> ((offset * (index + 3) + 0x80 + index) and 0xff).toByte() }
            val ur = UR.fromBytes(type.type, payload)
            assertEquals(type, AnonUrRegistryTypes.fromUrTag(ur))
            assertArrayEquals(payload, ur.toBytes())

            val encoder = UREncoder(ur, 40, 10, 0)
            val decoder = URDecoder()
            var result: URDecoder.Result? = null
            var fragments = 0
            while (result == null && fragments < 2_000) {
                decoder.receivePart(encoder.nextPart().toString())
                result = decoder.result
                fragments++
            }
            assertNotNull("UR decoder did not complete ${type.type}", result)
            requireNotNull(result)
            assertEquals(ResultType.SUCCESS, result.type)
            val decoded = checkNotNull(result.ur)
            assertEquals(type.type, decoded.type)
            assertEquals(type, AnonUrRegistryTypes.fromUrTag(decoded))
            assertArrayEquals(payload, decoded.toBytes())
            assertTrue("Expected a multi-fragment payload fixture", fragments > 1)
        }
    }

    @Test
    fun `unknown UR types are rejected before any import handler`() {
        val ur = UR.fromBytes("xmr-unknown", byteArrayOf(1, 2, 3))
        assertNull(AnonUrRegistryTypes.fromUrTag(ur))
    }
}
