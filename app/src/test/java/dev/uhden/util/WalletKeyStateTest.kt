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

package dev.uhden.util

import dev.uhden.testutil.FakeSharedPreferences
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class WalletKeyStateTest {
    @get:Rule val directory = TemporaryFolder()

    private val key = "walletSecret-anon"

    @Test
    fun `legacy password blocks accept wrapped Base64 and reject malformed or oversized data`() {
        for (size in listOf(256, 384, 512)) {
            val block = ByteArray(size) { it.toByte() }
            val encoded = Base64.getEncoder().encodeToString(block)
            assertArrayEquals(block, decodeLegacyPasswordBlock(encoded))
            assertArrayEquals(block, decodeLegacyPasswordBlock(encoded.chunked(76).joinToString("\r\n") + "\n"))
        }
        assertNull(decodeLegacyPasswordBlock(""))
        assertNull(decodeLegacyPasswordBlock("  \r\n"))
        assertNull(decodeLegacyPasswordBlock("invalid!"))
        assertNull(decodeLegacyPasswordBlock("A".repeat(1025)))
        assertNull(decodeLegacyPasswordBlock(Base64.getEncoder().encodeToString(ByteArray(513))))
    }

    @Test
    fun `wrapped secret reference states distinguish absent corrupt and present`() {
        assertEquals(WrappedSecretState.ABSENT, wrappedSecretState(FakeSharedPreferences().prefs, key))

        val corruptValues =
            listOf<Any>(
                "",
                "not base64!",
                Base64.getEncoder().encodeToString(ByteArray(27)),
                7,
                true,
            )
        corruptValues.forEachIndexed { index, value ->
            val prefs = FakeSharedPreferences(mapOf(key to value)).prefs
            assertEquals("corrupt-$index", WrappedSecretState.CORRUPT, wrappedSecretState(prefs, key))
        }

        val present = Base64.getEncoder().encodeToString(ByteArray(28))
        assertEquals(
            WrappedSecretState.PRESENT,
            wrappedSecretState(FakeSharedPreferences(mapOf(key to present)).prefs, key),
        )
    }

    @Test
    fun `only absent wrapped secret restores interrupted migration snapshots`() {
        val base = File(directory.root, "absent-wallet").path
        val (keys, cache) = WalletKey.migrationSnapshots(base)
        keys.first.writeText("legacy keys")
        cache.first.writeText("legacy cache")
        keys.second.writeText("partial keys")
        cache.second.writeText("partial cache")

        WalletKey.recoverLegacyFiles(base, WrappedSecretState.ABSENT)

        assertEquals("legacy keys", keys.second.readText())
        assertEquals("legacy cache", cache.second.readText())
        assertTrue(keys.first.exists() && cache.first.exists())
    }

    @Test
    fun `present and corrupt wrapped secret fail closed over recovery snapshots`() {
        for (state in listOf(WrappedSecretState.PRESENT, WrappedSecretState.CORRUPT)) {
            val base = File(directory.root, state.name.lowercase()).path
            val (keys, cache) = WalletKey.migrationSnapshots(base)
            keys.first.writeText("legacy keys")
            cache.first.writeText("legacy cache")
            keys.second.writeText("live keys")
            cache.second.writeText("live cache")

            WalletKey.recoverLegacyFiles(base, state)

            assertEquals(state.name, "live keys", keys.second.readText())
            assertEquals(state.name, "live cache", cache.second.readText())
            assertTrue(state.name, keys.first.exists() && cache.first.exists())
            assertFalse(keys.first.readText() == keys.second.readText())
        }
    }
}
