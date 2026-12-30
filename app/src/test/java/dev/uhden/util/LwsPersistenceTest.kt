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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LwsPersistenceTest {
    @Test
    fun `damaged records cannot silently select RPC and require an explicit repair`() {
        for (profile in WalletProfile.entries) {
            val store = FakeSharedPreferences()
            val keys = LwsConfig.preferenceKeys(profile)
            val config = LwsConfig(true, "local.example.onion", 9443, true)
            val disabled = config.copy(enabled = false)
            assertEquals(false, LwsConfig.loadForSession(store.prefs, profile)?.enabled)
            for ((field, value) in listOf(0 to "true", 1 to " invalid ", 2 to -1, 3 to 1)) {
                LwsConfig.save(store.prefs, config, profile)
                store.putRaw(keys[field], value)
                assertFalse(LwsConfig.load(store.prefs, profile).enabled)
                assertNull(LwsConfig.loadForSession(store.prefs, profile))
                LwsConfig.save(store.prefs, disabled, profile)
                assertEquals(disabled, LwsConfig.loadForSession(store.prefs, profile))
            }
        }
    }

    @Test
    fun `missing endpoint fields never inherit consent from defaults or another profile`() {
        val config = LwsConfig(true, "server.onion", 9443, true)
        val complete =
            WalletProfile.entries
                .flatMap { profile ->
                    LwsConfig.preferenceKeys(profile).zip(listOf<Any>(config.enabled, config.host, config.port, config.useTls))
                }.toMap()
        for (profile in WalletProfile.entries) {
            val other = if (profile.isDecoy) WalletProfile.MAIN else WalletProfile.DECOY
            for (missing in LwsConfig.preferenceKeys(profile)) {
                val store = FakeSharedPreferences(complete - missing)
                val loaded = LwsConfig.load(store.prefs, profile)
                assertFalse(loaded.enabled)
                assertNull(LwsConfig.loadForSession(store.prefs, profile))
                assertEquals(config, LwsConfig.loadForSession(store.prefs, other))
                assertTrue(LwsConfig.requiresConsent(loaded, config))
                assertEquals(config, LwsConfig.load(store.prefs, other))
            }
        }
    }

    @Test
    fun `legacy main record loads while decoy starts disabled`() {
        val store =
            FakeSharedPreferences(
                mapOf(
                    PREFS_LWS_ENABLED to true,
                    PREFS_LWS_HOST to "main.example.onion",
                    PREFS_LWS_PORT to 8443,
                    PREFS_LWS_TLS to false,
                ),
            )
        val main = LwsConfig.load(store.prefs, WalletProfile.MAIN)
        assertEquals(LwsConfig(true, "main.example.onion", 8443), main)

        val decoy = LwsConfig.load(store.prefs, WalletProfile.DECOY)
        assertFalse(decoy.enabled)
        assertEquals("", decoy.host)
        assertEquals(LwsConfig.DEFAULT_PORT, decoy.port)
        assertFalse(decoy.useTls)
    }

    @Test
    fun `corrupt and out-of-range enabled records load disabled`() {
        val corrupt =
            FakeSharedPreferences(
                mapOf(
                    PREFS_LWS_ENABLED to "true",
                    PREFS_LWS_HOST to "main.example.onion",
                    PREFS_LWS_PORT to "8443",
                    PREFS_LWS_TLS to "false",
                ),
            )
        assertEquals(
            LwsConfig(false, "", LwsConfig.DEFAULT_PORT, false),
            LwsConfig.load(corrupt.prefs, WalletProfile.MAIN),
        )

        val invalid =
            FakeSharedPreferences(
                mapOf(
                    PREFS_LWS_ENABLED to true,
                    PREFS_LWS_HOST to "bad host",
                    PREFS_LWS_PORT to 8443,
                    PREFS_LWS_TLS to false,
                ),
            )
        val loaded = LwsConfig.load(invalid.prefs, WalletProfile.MAIN)
        assertFalse(loaded.enabled)
        assertEquals("bad host", loaded.host)
        assertEquals(LwsValidationError.HOST_HAS_SCHEME_OR_PORT, LwsConfig.validateHost(loaded.host))
    }

    @Test
    fun `save normalizes host and rejects invalid enabled configurations`() {
        val store = FakeSharedPreferences()
        LwsConfig.save(store.prefs, LwsConfig(true, "[2001:db8::1]", 9443, useTls = true), WalletProfile.MAIN)
        assertEquals(
            LwsConfig(true, "2001:db8::1", 9443, useTls = true),
            LwsConfig.load(store.prefs, WalletProfile.MAIN),
        )

        assertThrows(IllegalArgumentException::class.java) {
            LwsConfig.save(store.prefs, LwsConfig(true, "invalid host", 8443), WalletProfile.MAIN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LwsConfig.save(store.prefs, LwsConfig(true, "lws.example.com", 8443), WalletProfile.DECOY)
        }
        val disabled = LwsConfig(false, " LOCALHOST ", 8443, useTls = false)
        LwsConfig.save(store.prefs, disabled, WalletProfile.DECOY)
        assertEquals(
            LwsConfig(false, "127.0.0.1", 8443, useTls = false),
            LwsConfig.load(store.prefs, WalletProfile.DECOY),
        )
    }

    @Test
    fun `failed commit disables LWS and surfaces the write error`() {
        val store = FakeSharedPreferences()
        val initial = LwsConfig(true, "main.example.onion", 8443)
        LwsConfig.save(store.prefs, initial, WalletProfile.MAIN)
        store.failNextCommit()

        assertThrows(IllegalStateException::class.java) {
            LwsConfig.save(store.prefs, LwsConfig(false, "main.example.onion", 8443), WalletProfile.MAIN)
        }
        val disabled = LwsConfig.load(store.prefs, WalletProfile.MAIN)
        assertFalse(disabled.enabled)
        assertEquals("main.example.onion", disabled.host)
        assertNull(LwsConfig.loadForSession(store.prefs, WalletProfile.MAIN))

        LwsConfig.save(store.prefs, initial, WalletProfile.MAIN)
        assertEquals(initial, LwsConfig.load(store.prefs, WalletProfile.MAIN))

        store.failCommits(2)
        val markerOnly =
            assertThrows(IllegalStateException::class.java) {
                LwsConfig.save(store.prefs, LwsConfig(false, "main.example.onion", 8443), WalletProfile.MAIN)
            }
        assertTrue(markerOnly.message?.contains("persist LWS") == true)
        assertNull(LwsConfig.loadForSession(store.prefs, WalletProfile.MAIN))
        assertTrue(store.prefs.contains(LwsConfig.repairPreferenceKey(WalletProfile.MAIN)))

        LwsConfig.save(store.prefs, initial, WalletProfile.MAIN)
        store.failCommits(3)
        val failure =
            assertThrows(IllegalStateException::class.java) {
                LwsConfig.save(store.prefs, LwsConfig(false, "main.example.onion", 8443), WalletProfile.MAIN)
            }
        assertTrue(failure.message?.contains("disable LWS") == true)
        assertNull(LwsConfig.loadForSession(store.prefs, WalletProfile.MAIN))
        val restarted = FakeSharedPreferences(store.prefs.all)
        assertNull(LwsConfig.loadForSession(restarted.prefs, WalletProfile.MAIN))
        assertFalse(LwsConfig.load(restarted.prefs, WalletProfile.MAIN).enabled)
    }

    @Test
    fun `decoy corrupt and invalid enabled records fail closed independently`() {
        val corrupt =
            FakeSharedPreferences(
                mapOf(
                    PREFS_DECOY_LWS_ENABLED to "true",
                    PREFS_DECOY_LWS_HOST to "decoy.example.onion",
                    PREFS_DECOY_LWS_PORT to "9443",
                    PREFS_DECOY_LWS_TLS to 0,
                ),
            )
        assertEquals(
            LwsConfig(false, "", LwsConfig.DEFAULT_PORT, false),
            LwsConfig.load(corrupt.prefs, WalletProfile.DECOY),
        )
        val invalid =
            FakeSharedPreferences(
                mapOf(
                    PREFS_DECOY_LWS_ENABLED to true,
                    PREFS_DECOY_LWS_HOST to "lws.example.com",
                    PREFS_DECOY_LWS_PORT to 8443,
                    PREFS_DECOY_LWS_TLS to false,
                ),
            )
        val loaded = LwsConfig.load(invalid.prefs, WalletProfile.DECOY)
        assertFalse(loaded.enabled)
        assertEquals("lws.example.com", loaded.host)
        assertEquals(LwsValidationError.CLEARNET_REQUIRES_TLS, LwsConfig.validate(loaded.host, loaded.port, loaded.useTls))
    }

    @Test
    fun `disabling preserves endpoint and re-enabling requires consent`() {
        val store = FakeSharedPreferences()
        val enabled = LwsConfig(true, "main.example.onion", 9443, useTls = true)
        LwsConfig.save(store.prefs, enabled, WalletProfile.MAIN)
        LwsConfig.save(store.prefs, enabled.copy(enabled = false), WalletProfile.MAIN)
        val disabled = LwsConfig.load(store.prefs, WalletProfile.MAIN)
        assertTrue(!disabled.enabled && disabled.host == enabled.host && disabled.port == enabled.port)
        assertTrue(LwsConfig.requiresConsent(disabled, enabled))
    }
}
