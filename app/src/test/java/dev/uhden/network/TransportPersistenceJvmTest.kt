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

package dev.uhden.network

import dev.uhden.model.node.NodeFields
import dev.uhden.testutil.FakeSharedPreferences
import dev.uhden.util.WALLET_PROXY
import dev.uhden.util.WALLET_PROXY_PORT
import dev.uhden.util.WALLET_USE_TOR
import dev.uhden.util.WalletProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportPersistenceJvmTest {
    @Test
    fun `legacy custom proxy migrates from shared legacy keys`() {
        val store =
            FakeSharedPreferences(
                mapOf(
                    WALLET_USE_TOR to false,
                    WALLET_PROXY to "127.0.0.1",
                    WALLET_PROXY_PORT to 9050,
                    NodeFields.RPC_HOST.value to "route.onion",
                ),
            )
        val migrated = TransportConfig.load(store.prefs, WalletProfile.MAIN)
        assertEquals(TransportMode.CUSTOM_PROXY, migrated.mode)
        assertEquals("127.0.0.1", migrated.proxyHost)
        assertEquals(9050, migrated.proxyPort)
        assertEquals(NodeNetwork.ONION, migrated.nodeNetwork)
        assertNull(migrated.validationError())
    }

    @Test
    fun `incomplete legacy tor-disabled configuration fails closed to embedded Tor`() {
        val store = FakeSharedPreferences(mapOf(WALLET_USE_TOR to false))
        val migrated = TransportConfig.load(store.prefs, WalletProfile.MAIN)
        assertEquals(TransportMode.EMBEDDED_TOR, migrated.mode)
        assertNull(migrated.proxyEndpoint)
        val legacyTor = FakeSharedPreferences(mapOf(WALLET_USE_TOR to true, WALLET_PROXY to "127.0.0.1", WALLET_PROXY_PORT to 9050))
        assertEquals(TransportMode.EMBEDDED_TOR, TransportConfig.load(legacyTor.prefs, WalletProfile.MAIN).mode)
    }

    @Test
    fun `decoy never inherits main legacy values`() {
        val store =
            FakeSharedPreferences(
                mapOf(
                    WALLET_USE_TOR to false,
                    WALLET_PROXY to "127.0.0.1",
                    WALLET_PROXY_PORT to 9050,
                    PREFS_DECOY_NODE_AUTO_SELECT to true,
                    PREFS_DECOY_NODE_PREFER_TRUSTED to true,
                ),
            )
        val decoy = TransportConfig.load(store.prefs, WalletProfile.DECOY)
        assertEquals(TransportMode.EMBEDDED_TOR, decoy.mode)
        assertEquals("", decoy.proxyHost)
        assertEquals(0, decoy.proxyPort)
        assertTrue(decoy.autoSelectNode)
        assertTrue(decoy.preferTrustedNode)
        assertNull(decoy.proxyEndpoint)
    }

    @Test
    fun `decoy route fragments without a mode cannot start the default provider`() {
        for (key in listOf(PREFS_DECOY_TRANSPORT_HOST, PREFS_DECOY_TRANSPORT_PORT, PREFS_DECOY_TRANSPORT_NETWORK)) {
            val store = FakeSharedPreferences(mapOf(key to "stale", PREFS_DECOY_NODE_AUTO_SELECT to true))
            assertBlocked(TransportConfig.load(store.prefs, WalletProfile.DECOY))
            assertEquals(TransportConfig(), TransportConfig.load(store.prefs, WalletProfile.MAIN))
        }
    }

    @Test
    fun `wrong types and unknown enum values return blocked custom route`() {
        val wrongType = FakeSharedPreferences(mapOf(PREFS_TRANSPORT_MODE to 7))
        assertBlocked(TransportConfig.load(wrongType.prefs, WalletProfile.MAIN))
        val wrongPort = FakeSharedPreferences(mapOf(PREFS_TRANSPORT_PORT to "9050"))
        assertBlocked(TransportConfig.load(wrongPort.prefs, WalletProfile.MAIN))
        val wrongNetwork =
            FakeSharedPreferences(
                mapOf(
                    PREFS_TRANSPORT_MODE to TransportMode.CUSTOM_PROXY.name,
                    PREFS_TRANSPORT_HOST to "127.0.0.1",
                    PREFS_TRANSPORT_PORT to 9050,
                    PREFS_TRANSPORT_NETWORK to "UNKNOWN",
                ),
            )
        assertBlocked(TransportConfig.load(wrongNetwork.prefs, WalletProfile.MAIN))
        val partialModern =
            FakeSharedPreferences(
                mapOf(
                    PREFS_TRANSPORT_MODE to TransportMode.CUSTOM_PROXY.name,
                    PREFS_TRANSPORT_HOST to "127.0.0.1",
                    PREFS_TRANSPORT_PORT to 9050,
                ),
            )
        assertBlocked(TransportConfig.load(partialModern.prefs, WalletProfile.MAIN))
        val modernNeedsMode = FakeSharedPreferences(mapOf(PREFS_TRANSPORT_HOST to "127.0.0.1"))
        assertBlocked(TransportConfig.load(modernNeedsMode.prefs, WalletProfile.MAIN))
    }

    @Test
    fun `save keeps main legacy compatibility keys coherent`() {
        val store = FakeSharedPreferences()
        val proxy =
            TransportConfig(
                mode = TransportMode.CUSTOM_PROXY,
                proxyHost = "127.0.0.1",
                proxyPort = 1080,
                customNodeNetwork = NodeNetwork.I2P,
            )
        assertTrue(proxy.save(store.prefs, WalletProfile.MAIN))
        assertEquals(false, store.rawValue(WALLET_USE_TOR))
        assertEquals("127.0.0.1", store.rawValue(WALLET_PROXY))
        assertEquals(1080, store.rawValue(WALLET_PROXY_PORT))

        val vpn = TransportConfig(mode = TransportMode.SYSTEM_VPN)
        assertTrue(vpn.save(store.prefs, WalletProfile.MAIN))
        assertEquals(false, store.rawValue(WALLET_USE_TOR))
        assertNull(store.rawValue(WALLET_PROXY))
        assertNull(store.rawValue(WALLET_PROXY_PORT))

        val decoy = TransportConfig(mode = TransportMode.ORBOT, proxyHost = "127.0.0.1", proxyPort = 9050)
        assertTrue(decoy.save(store.prefs, WalletProfile.DECOY))
        assertEquals("127.0.0.1", TransportConfig.load(store.prefs, WalletProfile.DECOY).proxyHost)
        assertEquals(false, store.rawValue(WALLET_USE_TOR))
        assertNull(store.rawValue(WALLET_PROXY))
        assertEquals(TransportMode.SYSTEM_VPN, TransportConfig.load(store.prefs, WalletProfile.MAIN).mode)
    }

    @Test
    fun `failed commit reports false and preserves observable memory result`() {
        val store = FakeSharedPreferences()
        val initial = TransportConfig(mode = TransportMode.SYSTEM_VPN)
        assertTrue(initial.save(store.prefs, WalletProfile.MAIN))
        store.failNextCommit()
        val update = TransportConfig(mode = TransportMode.ORBOT, proxyHost = "127.0.0.1", proxyPort = 9050)
        assertFalse(update.save(store.prefs, WalletProfile.MAIN))
        assertEquals(update, TransportConfig.load(store.prefs, WalletProfile.MAIN))
        // The owner can restore the previous route explicitly.
        assertTrue(initial.save(store.prefs, WalletProfile.MAIN))
        assertEquals(initial, TransportConfig.load(store.prefs, WalletProfile.MAIN))
    }

    @Test
    fun `profile preference keys stay disjoint for every stored field`() {
        val main = TransportConfig.preferenceKeys(WalletProfile.MAIN)
        val decoy = TransportConfig.preferenceKeys(WalletProfile.DECOY)
        assertEquals(main.size, main.distinct().size)
        assertEquals(decoy.size, decoy.distinct().size)
        assertTrue(main.intersect(decoy.toSet()).isEmpty())
        assertTrue(main.contains(WALLET_USE_TOR))
        assertFalse(decoy.contains(WALLET_USE_TOR))
    }

    private fun assertBlocked(config: TransportConfig) {
        assertEquals(TransportMode.CUSTOM_PROXY, config.mode)
        assertEquals(TransportConfigError.EXTERNAL_PROXY_REQUIRED, config.validationError())
        assertNull(config.proxyEndpoint)
        assertNotNull(config.validationError())
    }
}
