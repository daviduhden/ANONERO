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

package io.anonero.network

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import io.anonero.model.node.NodeFields
import io.anonero.util.WALLET_PROXY
import io.anonero.util.WALLET_PROXY_PORT
import io.anonero.util.WALLET_USE_TOR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportPersistenceTest {
    @Test
    fun legacyProxyMigrationRequiresAnEntirelyLegacyRecord() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "transport_legacy_test"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val expected =
            TransportConfig(
                mode = TransportMode.CUSTOM_PROXY,
                proxyHost = "127.0.0.1",
                proxyPort = 9050,
                customNodeNetwork = NodeNetwork.ONION,
            )
        try {
            assertTrue(prefs.edit().clear().commit())
            assertEquals(TransportConfig(), TransportConfig.load(prefs))
            assertTrue(
                prefs
                    .edit()
                    .putBoolean(WALLET_USE_TOR, false)
                    .putString(WALLET_PROXY, expected.proxyHost)
                    .putInt(WALLET_PROXY_PORT, expected.proxyPort)
                    .putString(NodeFields.RPC_HOST.value, "fixture.onion")
                    .commit(),
            )
            assertEquals(expected, TransportConfig.load(prefs))
            val modern = expected.copy(proxyHost = "127.0.0.2", proxyPort = 9051, customNodeNetwork = NodeNetwork.I2P)
            for (key in listOf(PREFS_TRANSPORT_MODE, PREFS_TRANSPORT_HOST, PREFS_TRANSPORT_PORT, PREFS_TRANSPORT_NETWORK)) {
                assertTrue(modern.save(prefs))
                assertEquals(modern, TransportConfig.load(prefs))
                assertTrue(prefs.edit().remove(key).commit())
                val incomplete = TransportConfig.load(prefs)
                assertNotNull(incomplete.validationError())
                assertNull(incomplete.proxyEndpoint)
                assertFalse(prefs.contains(key))
            }
            assertTrue(modern.save(prefs))
            assertTrue(prefs.edit().putString(PREFS_TRANSPORT_NETWORK, "UNKNOWN").commit())
            assertNotNull(TransportConfig.load(prefs).validationError())
            assertTrue(modern.save(prefs))
            assertTrue(prefs.edit().putString(PREFS_TRANSPORT_MODE, "UNKNOWN").commit())
            assertNotNull(TransportConfig.load(prefs).validationError())
            assertTrue(modern.save(prefs))
            assertTrue(prefs.edit().putString(PREFS_TRANSPORT_PORT, "9051").commit())
            assertNotNull(TransportConfig.load(prefs).validationError())
            assertTrue(modern.save(prefs))
            assertEquals(modern, TransportConfig.load(prefs))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun commitFailureIsReportedEvenWhenPreferencesChangedInMemory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "transport_persistence_test"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val initial = TransportConfig()
        val updated = TransportConfig(mode = TransportMode.SYSTEM_VPN)
        try {
            assertTrue(initial.save(prefs))
            val failing =
                object : SharedPreferences by prefs {
                    override fun edit(): SharedPreferences.Editor {
                        val editor = prefs.edit()
                        return object : SharedPreferences.Editor by editor {
                            override fun commit(): Boolean {
                                // Model Android's memory-before-disk semantics deterministically.
                                editor.commit()
                                return false
                            }
                        }
                    }
                }
            assertFalse(updated.save(failing))
            assertEquals(updated, TransportConfig.load(prefs))
            assertTrue(initial.save(prefs))
            assertEquals(initial, TransportConfig.load(prefs))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
