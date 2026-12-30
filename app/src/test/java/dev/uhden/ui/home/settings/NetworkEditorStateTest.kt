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

package dev.uhden.ui.home.settings

import dev.uhden.network.NodeNetwork
import dev.uhden.network.TransportConfig
import dev.uhden.network.TransportConfigError
import dev.uhden.network.TransportMode
import dev.uhden.util.LwsConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkEditorStateTest {
    @Test
    fun `a custom proxy needs an explicit destination choice before applying`() {
        val saved = TransportConfig()
        val draft =
            TransportDraft
                .from(saved)
                .copy(mode = TransportMode.CUSTOM_PROXY)
                .withHost("127.0.0.1")
                .withPort("9050")
        assertNull(draft.destination)
        assertEquals(TransportConfigError.CUSTOM_NETWORK_REQUIRED, draft.validation(saved))
        assertNull(draft.candidate(saved))
        val selected = draft.copy(network = NodeNetwork.ONION).candidate(saved)
        assertEquals(NodeNetwork.ONION, selected?.nodeNetwork)
        assertEquals(TransportMode.EMBEDDED_TOR, saved.mode)
    }

    @Test
    fun `a malformed restored route cannot preselect clearnet`() {
        val blocked = TransportConfig(mode = TransportMode.CUSTOM_PROXY)
        val edited = TransportDraft.from(blocked).withHost("127.0.0.1").withPort("9050")
        assertNull(edited.candidate(blocked))
        val approved = edited.copy(network = NodeNetwork.CLEARNET).candidate(blocked)
        assertEquals(NodeNetwork.CLEARNET, approved?.nodeNetwork)
    }

    @Test
    fun `existing custom settings keep the exact saved network and node preferences`() {
        val saved =
            TransportConfig(
                mode = TransportMode.CUSTOM_PROXY,
                proxyHost = "::1",
                proxyPort = 1234,
                customNodeNetwork = NodeNetwork.I2P,
                autoSelectNode = true,
                preferTrustedNode = true,
            )
        val draft = TransportDraft.from(saved)
        assertEquals(saved, draft.candidate(saved))
        val changed = draft.withPort("8443").candidate(saved)
        assertTrue(changed?.preferTrustedNode == true)
        assertTrue(changed?.autoSelectNode == true)
        assertEquals(NodeNetwork.I2P, changed?.nodeNetwork)
    }

    @Test
    fun `provider fields remain isolated and invalid proxy inputs stay blocked`() {
        val saved = TransportConfig()
        val tor =
            TransportDraft
                .from(saved)
                .copy(mode = TransportMode.ORBOT)
                .withHost("127.0.0.1")
                .withPort("9050")
        assertEquals(NodeNetwork.ONION, tor.candidate(saved)?.nodeNetwork)
        val i2p = tor.copy(mode = TransportMode.I2P_JAVA)
        assertNull(i2p.candidate(saved))
        assertEquals("", i2p.host)
        assertEquals("", i2p.port)
        assertEquals("9050", i2p.withPort("1234").copy(mode = TransportMode.ORBOT).port)
        assertEquals(TransportConfigError.EXTERNAL_PROXY_NOT_LOOPBACK, tor.withHost("192.0.2.1").validation(saved))
        assertNull(tor.withHost("host.invalid").candidate(saved))
        for (port in listOf("0", "65536", "12 34", "+80", "9O50", "123456")) {
            assertNull(tor.withPort(port).candidate(saved))
        }
        val vpn = tor.copy(mode = TransportMode.SYSTEM_VPN)
        assertFalse(vpn.external)
        assertEquals("", vpn.candidate(saved)?.proxyHost)
        assertEquals(0, vpn.candidate(saved)?.proxyPort)
    }

    @Test
    fun `broken settings and pending backend changes never present a ready RPC choice`() {
        val disabled = LwsConfig(enabled = false, host = "", port = LwsConfig.DEFAULT_PORT)
        val enabled = LwsConfig(enabled = true, host = "test.invalid", port = 8443, useTls = true)
        assertEquals(BackendState.REPAIR_REQUIRED, backendState(null, lightWallet = false))
        assertEquals(BackendState.REPAIR_REQUIRED, backendState(null, lightWallet = true))
        assertEquals(BackendState.PENDING_ENABLE, backendState(enabled, lightWallet = false))
        assertEquals(BackendState.PENDING_DISABLE, backendState(disabled, lightWallet = true))
        assertEquals(BackendState.LWS, backendState(enabled, lightWallet = true))
        assertEquals(BackendState.RPC, backendState(disabled, lightWallet = false))
    }
}
