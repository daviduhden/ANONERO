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

package io.anonero.model

import io.anonero.util.backup.BackupPassword
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupVersionTest {
    private val backup =
        Backup(
            meta = BackupMeta("test", 0L),
            node = NodeBackup("", false, "", "", 0, ""),
            wallet = WalletBackup("", 0L, false, false, 1, 1, null, seed = null),
        )

    @Test
    fun `old payloads retain the original PIN and seed rules`() {
        for (version in 1..3) {
            val payload = BackupPayload(backup, version)
            val json = Json.encodeToString(payload)
            assertEquals(false, json.contains("pinKeyedCopy"))
            val decoded = Json.decodeFromString<BackupPayload>(json)
            decoded.validateCredentials(authenticated = version >= 2)
            assertEquals(version < 3, decoded.needsOriginalPin)
        }
    }

    @Test
    fun `v4 requires an authenticated and explicit copy credential`() {
        val keyed = BackupPayload(backup, 4, pinKeyedCopy = false)
        val pin = keyed.copy(pinKeyedCopy = true, legacySeedVerifier = "fixture")
        for (payload in listOf(keyed, pin)) {
            val decoded = Json.decodeFromString<BackupPayload>(Json.encodeToString(payload))
            decoded.validateCredentials(authenticated = true)
            assertEquals(payload == pin, decoded.needsOriginalPin)
            assertThrows(IllegalArgumentException::class.java) {
                decoded.validateCredentials(authenticated = false)
            }
        }
        for (invalid in listOf(BackupPayload(backup, 4), pin.copy(legacySeedVerifier = null), keyed.copy(version = 3))) {
            assertThrows(IllegalArgumentException::class.java) {
                invalid.validateCredentials(authenticated = true)
            }
        }
        assertThrows(SerializationException::class.java) {
            keyed.copy(version = 5).validateCredentials(authenticated = true)
        }
    }

    @Test
    fun `archive password must be independent and at least twelve characters`() {
        assertEquals(false, BackupPassword.accepts("", ""))
        assertEquals(false, BackupPassword.accepts("", "12345678901  "))
        assertEquals(false, BackupPassword.accepts("", "😀".repeat(6)))
        assertEquals(false, BackupPassword.accepts("abcdefghijkl", " abcdefghijkl "))
        assertEquals(false, BackupPassword.accepts("old", "abcdefghijkl\u0000"))
        assertEquals(true, BackupPassword.accepts("old", "abcdefghijkl"))
    }

    @Test
    fun `parses integer and string versions`() {
        assertEquals(3, Json.decodeFromString(VersionAsIntSerializer, "3"))
        assertEquals(3, Json.decodeFromString(VersionAsIntSerializer, "\"3\""))
        assertEquals(3, Json.decodeFromString(VersionAsIntSerializer, "\"3.0\""))
    }

    @Test
    fun `accepts only zero fractional digits in legacy decimal versions`() {
        assertEquals(2, Json.decodeFromString(VersionAsIntSerializer, "2.00"))
        assertEquals(4, Json.decodeFromString(VersionAsIntSerializer, "\"4.000\""))
        for (invalid in listOf("3.1", "3.", "3.bad", "4.0.0", "4.0x", "2147483648", "-1")) {
            assertThrows(SerializationException::class.java) {
                val decoded = Json.decodeFromString(VersionAsIntSerializer, Json.encodeToString(invalid))
                throw AssertionError("Invalid version decoded as $decoded")
            }
        }
        assertThrows(SerializationException::class.java) {
            val decoded = Json.decodeFromString(VersionAsIntSerializer, "4.01")
            throw AssertionError("Invalid version decoded as $decoded")
        }
    }

    @Test
    fun `rejects unknown version encodings`() {
        assertThrows(SerializationException::class.java) {
            val decoded = Json.decodeFromString(VersionAsIntSerializer, "\"three\"")
            throw AssertionError("Invalid version decoded as $decoded")
        }
        assertThrows(SerializationException::class.java) {
            val decoded = Json.decodeFromString(VersionAsIntSerializer, "{\"version\":3}")
            throw AssertionError("Invalid version decoded as $decoded")
        }
    }
}
