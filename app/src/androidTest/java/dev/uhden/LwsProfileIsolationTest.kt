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

package dev.uhden

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.uhden.util.LwsConfig
import dev.uhden.util.WalletProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LwsProfileIsolationTest {
    @Test
    fun legacyMainSettingsDoNotAuthorizeDecoyAndWritesStaySeparate() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "lws-profile-isolation-fixture"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            assertTrue(prefs.edit().clear().commit())
            // Fixture representing the installed, pre-isolation MAIN configuration.
            assertTrue(
                prefs
                    .edit()
                    .putBoolean("lwsEnabled", true)
                    .putString("lwsHost", "main.example.onion")
                    .putInt("lwsPort", 8443)
                    .putBoolean("lwsTls", false)
                    .commit(),
            )
            val main = LwsConfig(true, "main.example.onion", 8443)
            assertEquals(main, LwsConfig.load(prefs, WalletProfile.MAIN))
            val decoyDefault = LwsConfig.load(prefs, WalletProfile.DECOY)
            assertFalse(decoyDefault.enabled)
            assertEquals("", decoyDefault.host)
            val decoy = LwsConfig(true, "decoy.example.onion", 9443)
            LwsConfig.save(prefs, decoy, WalletProfile.DECOY)
            assertEquals(decoy, LwsConfig.load(prefs, WalletProfile.DECOY))
            assertEquals(main, LwsConfig.load(prefs, WalletProfile.MAIN))
            val replacement = main.copy(port = 9443)
            LwsConfig.save(prefs, replacement, WalletProfile.MAIN)
            assertTrue(LwsConfig.requiresConsent(LwsConfig.load(prefs, WalletProfile.MAIN), main))
            LwsConfig.save(prefs, main.copy(enabled = false), WalletProfile.MAIN)
            assertTrue(LwsConfig.requiresConsent(LwsConfig.load(prefs, WalletProfile.MAIN), main))
            assertEquals(decoy, LwsConfig.load(prefs, WalletProfile.DECOY))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun corruptPreferenceTypesDisableLwsInsteadOfCrashingOrAuthorizing() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "lws-corrupt-preference-fixture"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            assertTrue(prefs.edit().clear().commit())
            assertTrue(
                prefs
                    .edit()
                    .putString("lwsEnabled", "true")
                    .putString("lwsHost", "main.example.onion")
                    .putString("lwsPort", "8443")
                    .putString("lwsTls", "false")
                    .commit(),
            )
            val loaded = LwsConfig.load(prefs, WalletProfile.MAIN)
            assertFalse(loaded.enabled)
            assertEquals("", loaded.host)
            assertEquals(LwsConfig.DEFAULT_PORT, loaded.port)
            assertFalse(loaded.useTls)
            val replacement = LwsConfig(true, "main.example.onion", 8443)
            LwsConfig.save(prefs, replacement, WalletProfile.MAIN)
            assertEquals(replacement, LwsConfig.load(prefs, WalletProfile.MAIN))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun invalidEnabledRecordsLoadDisabledAndDisablingKeepsTheEndpoint() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "lws-invalid-record-fixture"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            assertTrue(prefs.edit().clear().commit())
            assertTrue(
                prefs
                    .edit()
                    .putBoolean("lwsEnabled", true)
                    .putString("lwsHost", "bad host")
                    .putInt("lwsPort", 8443)
                    .putBoolean("lwsTls", false)
                    .commit(),
            )
            val invalid = LwsConfig.load(prefs, WalletProfile.MAIN)
            assertFalse(invalid.enabled)
            assertNotNull(LwsConfig.validate(invalid.host, invalid.port, invalid.useTls))

            val enabled = LwsConfig(true, "[2001:db8::1]", 8443, useTls = true)
            LwsConfig.save(prefs, enabled, WalletProfile.MAIN)
            val normalized = LwsConfig.load(prefs, WalletProfile.MAIN)
            assertTrue(normalized.enabled)
            assertTrue(normalized.host == "2001:db8::1")
            assertTrue(normalized.address == "https://[2001:db8::1]:8443")

            LwsConfig.save(prefs, normalized.copy(enabled = false), WalletProfile.MAIN)
            val disabled = LwsConfig.load(prefs, WalletProfile.MAIN)
            assertFalse(disabled.enabled)
            assertTrue(disabled.host == "2001:db8::1")
            assertTrue(disabled.port == 8443)
            assertTrue(disabled.useTls)
            assertTrue(LwsConfig.requiresConsent(disabled, normalized))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
