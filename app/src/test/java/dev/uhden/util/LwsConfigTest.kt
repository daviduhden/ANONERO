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

package dev.uhden.util

import dev.uhden.model.node.Node
import dev.uhden.network.NodeNetwork
import dev.uhden.network.ProxyEndpoint
import dev.uhden.network.TransportConfig
import dev.uhden.network.TransportEndpoint
import dev.uhden.network.TransportMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LwsConfigTest {
    private fun external(mode: TransportMode): TransportConfig = TransportConfig(mode = mode, proxyHost = "127.0.0.1", proxyPort = 9050)

    @Test
    fun `native endpoint keeps the approved TLS address and excludes RPC credentials`() {
        val lws = LwsConfig(true, "2001:db8::1", 8443, true)
        val node = Node.fromSettings(lws.host, lws.port, "", "", lws = true, useTls = lws.useTls)
        assertEquals(lws.address, node.rpcUrl)
        assertFalse(node.trusted)
        assertEquals("lws", node.name)
        assertThrows(IllegalArgumentException::class.java) {
            Node.fromSettings(lws.host, lws.port, "rpc", "", lws = true, useTls = true)
        }
    }

    @Test
    fun `login requires the approved daemon and the same acquired SOCKS endpoint on both clients`() {
        val lws = LwsConfig(true, "server.onion", 8443)
        val orbot = external(TransportMode.ORBOT)
        val proxy = ProxyEndpoint("127.0.0.1", 9050)
        val acquired = TransportEndpoint.Socks5(proxy)
        val expected = proxy.formatted
        val stale = proxy.copy(port = 9051).formatted
        assertTrue(lws.matchesSession(orbot, acquired, lws.address, expected, expected))
        assertFalse(lws.matchesSession(orbot, acquired, lws.address, stale, expected))
        assertFalse(lws.matchesSession(orbot, acquired, lws.address, expected, stale))
        assertFalse(lws.matchesSession(orbot, acquired, lws.address, stale, stale))
        assertFalse(lws.matchesSession(orbot.copy(proxyPort = 9051), acquired, lws.address, expected, expected))
        assertFalse(lws.matchesSession(orbot, acquired, lws.copy(port = 8444).address, expected, expected))
        assertFalse(lws.matchesSession(orbot, acquired, lws.copy(useTls = true).address, expected, expected))
        assertFalse(lws.matchesSession(orbot, TransportEndpoint.Direct, lws.address, "", ""))
        assertFalse(lws.copy(enabled = false).matchesSession(orbot, acquired, lws.address, expected, expected))
    }

    @Test
    fun `only VPN mode can use a direct session and embedded Tor needs a loopback listener`() {
        val vpn = TransportConfig(mode = TransportMode.SYSTEM_VPN)
        val lws = LwsConfig(true, "server.example", 8443, true)
        val endpoint = TransportEndpoint.Socks5(ProxyEndpoint("127.0.0.1", 9050))
        val address = endpoint.endpoint.formatted
        assertTrue(lws.matchesSession(vpn, TransportEndpoint.Direct, lws.address, "", ""))
        assertFalse(lws.matchesSession(vpn, TransportEndpoint.Direct, lws.address, address, address))
        assertFalse(lws.matchesSession(vpn, endpoint, lws.address, address, address))
        val onion = LwsConfig(true, "server.onion", 8443)
        val remote = TransportEndpoint.Socks5(ProxyEndpoint("192.0.2.1", 9050))
        val remoteAddress = remote.endpoint.formatted
        assertTrue(onion.matchesSession(TransportConfig(), endpoint, onion.address, address, address))
        assertFalse(onion.matchesSession(TransportConfig(), remote, onion.address, remoteAddress, remoteAddress))
    }

    @Test
    fun `proxy loopback does not authorize cleartext view key disclosure`() {
        val proxy =
            TransportConfig(
                mode = TransportMode.CUSTOM_PROXY,
                proxyHost = "192.0.2.1",
                proxyPort = 1080,
                customNodeNetwork = NodeNetwork.CLEARNET,
            )
        for (host in listOf("localhost", "127.0.0.1", "127.2.3.4")) {
            val server = LwsConfig(true, host, 8443)
            assertEquals(LwsValidationError.CLEARNET_REQUIRES_TLS, LwsConfig.validateTransport(server, proxy))
            assertNull(LwsConfig.validateTransport(server.copy(useTls = true), proxy))
        }
    }

    @Test
    fun `invalid labels cannot be authorized by a matching network suffix`() {
        for (host in listOf("server..onion", "server.-abc.i2p", "abc-.onion", "x".repeat(64) + ".onion")) {
            assertEquals(LwsValidationError.HOST_INVALID, LwsConfig.validateHost(host))
        }
    }

    @Test
    fun `legacy main LWS keys and decoy keys are disjoint`() {
        val main = LwsConfig.preferenceKeys(WalletProfile.MAIN)
        val decoy = LwsConfig.preferenceKeys(WalletProfile.DECOY)
        assertEquals(listOf("lwsEnabled", "lwsHost", "lwsPort", "lwsTls"), main)
        assertEquals(4, decoy.distinct().size)
        assertTrue(main.intersect(decoy.toSet()).isEmpty())
    }

    @Test
    fun `valid onion and dns hosts pass`() {
        assertNull(LwsConfig.validate("lws.example.onion", 8443))
        assertNull(LwsConfig.validate("lws.example.com", 1, useTls = true))
        assertNull(LwsConfig.validate("127.0.0.1", 65535))
    }

    @Test
    fun `scheme credentials path and embedded port are rejected`() {
        assertNotNull(LwsConfig.validate("http://lws.example", 8443))
        assertNotNull(LwsConfig.validate("user:pass@lws.example", 8443))
        assertNotNull(LwsConfig.validate("lws.example/path", 8443))
        assertNotNull(LwsConfig.validate("lws.example:8443", 8443))
        assertNotNull(LwsConfig.validate("lws example", 8443))
        assertNotNull(LwsConfig.validate("", 8443))
    }

    @Test
    fun `ports outside the tcp range are rejected`() {
        assertNotNull(LwsConfig.validate("lws.example", 0))
        assertNotNull(LwsConfig.validate("lws.example", -1))
        assertNotNull(LwsConfig.validate("lws.example", 65536))
    }

    @Test
    fun `address includes the configured scheme`() {
        assertEquals("http://lws.example:8443", LwsConfig(true, "lws.example", 8443).address)
        assertEquals("https://lws.example:8443", LwsConfig(true, "lws.example", 8443, useTls = true).address)
    }

    @Test
    fun `clearnet LWS requires TLS unless local`() {
        assertNotNull(LwsConfig.validate("lws.example.com", 8443))
        assertNull(LwsConfig.validate("lws.example.com", 8443, useTls = true))
        assertNull(LwsConfig.validate("127.0.0.1", 8443))
    }

    @Test
    fun `LWS transport must match the destination network`() {
        val lws = LwsConfig(true, "lws.example.onion", 8443)
        assertEquals(NodeNetwork.ONION, lws.network)
        assertNull(LwsConfig.validateTransport(lws, external(TransportMode.ORBOT)))
        assertNotNull(LwsConfig.validateTransport(lws, TransportConfig(mode = TransportMode.SYSTEM_VPN)))

        val clearnet = LwsConfig(true, "lws.example.com", 8443, useTls = true)
        assertNull(LwsConfig.validateTransport(clearnet, TransportConfig(mode = TransportMode.SYSTEM_VPN)))
        assertNotNull(LwsConfig.validateTransport(clearnet, TransportConfig(mode = TransportMode.EMBEDDED_TOR)))
    }

    @Test
    fun `every transport only accepts its own LWS network`() {
        val onion = LwsConfig(true, "lws.example.onion", 8443)
        val i2p = LwsConfig(true, "lws.example.i2p", 8443)
        val clearnet = LwsConfig(true, "lws.example.com", 8443, useTls = true)

        listOf(
            TransportMode.EMBEDDED_TOR,
            TransportMode.ORBOT,
            TransportMode.INVIZIBLE_TOR,
        ).forEach { mode ->
            val transport = external(mode)
            assertNull(LwsConfig.validateTransport(onion, transport))
            assertNotNull(LwsConfig.validateTransport(i2p, transport))
            assertNotNull(LwsConfig.validateTransport(clearnet, transport))
        }

        listOf(
            TransportMode.I2PD,
            TransportMode.INVIZIBLE_I2P,
            TransportMode.I2P_JAVA,
        ).forEach { mode ->
            val transport = external(mode)
            assertNull(LwsConfig.validateTransport(i2p, transport))
            assertNotNull(LwsConfig.validateTransport(onion, transport))
            assertNotNull(LwsConfig.validateTransport(clearnet, transport))
        }

        val vpn = TransportConfig(mode = TransportMode.SYSTEM_VPN)
        assertNull(LwsConfig.validateTransport(clearnet, vpn))
        assertNotNull(LwsConfig.validateTransport(onion, vpn))
        assertNotNull(LwsConfig.validateTransport(i2p, vpn))
        assertNotNull(
            LwsConfig.validateTransport(
                LwsConfig(true, "lws.example.com", 8443, useTls = false),
                vpn,
            ),
        )

        val customOnion =
            TransportConfig(
                mode = TransportMode.CUSTOM_PROXY,
                proxyHost = "127.0.0.1",
                proxyPort = 1080,
                customNodeNetwork = NodeNetwork.ONION,
            )
        assertNull(LwsConfig.validateTransport(onion, customOnion))
        assertNotNull(LwsConfig.validateTransport(clearnet, customOnion))
        assertNotNull(LwsConfig.validateTransport(i2p, customOnion))

        val remoteCustomOnion = customOnion.copy(proxyHost = "192.0.2.10")
        assertEquals(
            LwsValidationError.REMOTE_PROXY_REQUIRES_TLS,
            LwsConfig.validateTransport(onion, remoteCustomOnion),
        )
        assertNull(LwsConfig.validateTransport(onion.copy(useTls = true), remoteCustomOnion))
        assertNotNull(LwsConfig.validateTransport(onion, TransportConfig(mode = TransportMode.ORBOT)))

        val customClearnet =
            TransportConfig(
                mode = TransportMode.CUSTOM_PROXY,
                proxyHost = "127.0.0.1",
                proxyPort = 1080,
                customNodeNetwork = NodeNetwork.CLEARNET,
            )
        assertNull(LwsConfig.validateTransport(clearnet, customClearnet))
        assertNotNull(LwsConfig.validateTransport(onion, customClearnet))
        assertNotNull(LwsConfig.validateTransport(i2p, customClearnet))
    }

    @Test
    fun `onion and i2p endpoints do not require TLS but clearnet does`() {
        assertNull(LwsConfig.validate("lws.example.onion", 8443, useTls = false))
        assertNull(LwsConfig.validate("lws.example.i2p", 8443, useTls = false))
        assertNotNull(LwsConfig.validate("lws.example.com", 8443, useTls = false))
        assertNull(LwsConfig.validate("lws.example.com", 8443, useTls = true))
    }

    @Test
    fun `consent is required only for a new enabled server`() {
        val disabled = LwsConfig(false, "lws.example.onion", 8443)
        val enabled = disabled.copy(enabled = true)
        assertTrue(LwsConfig.requiresConsent(disabled, enabled))
        assertTrue(LwsConfig.requiresConsent(enabled, enabled.copy(host = "other.onion")))
        assertTrue(LwsConfig.requiresConsent(enabled, enabled.copy(port = 9443)))
        assertTrue(LwsConfig.requiresConsent(enabled, enabled.copy(useTls = true)))
        assertFalse(LwsConfig.requiresConsent(enabled, enabled))
        assertFalse(LwsConfig.requiresConsent(enabled, enabled.copy(enabled = false)))
    }

    @Test
    fun `loopback TLS exemption cannot be claimed by a remote DNS name`() {
        val vpn = TransportConfig(mode = TransportMode.SYSTEM_VPN)
        listOf("127.attacker.example", "127.0.0.1.attacker.example")
            .forEach { host ->
                assertFalse(host, LwsConfig.isLocalHost(host))
                assertEquals(LwsValidationError.CLEARNET_REQUIRES_TLS, LwsConfig.validate(host, 8443))
                assertEquals(
                    LwsValidationError.CLEARNET_REQUIRES_TLS,
                    LwsConfig.validateTransport(LwsConfig(true, host, 8443), vpn),
                )
                assertNull(LwsConfig.validate(host, 8443, useTls = true))
            }
        listOf("localhost", "127.0.0.1", "127.255.255.254").forEach { host ->
            assertTrue(host, LwsConfig.isLocalHost(host))
            assertNull(LwsConfig.validate(host, 8443))
        }
    }

    @Test
    fun `all-numeric hosts must be strict IPv4 literals`() {
        listOf(
            "127.999.0.1",
            "127.0.0.01",
            "999.999.999.999",
            "127.1",
            "123",
            "1.2.3",
            "1.2.3.4.5",
            "0x7f.0.0.1",
            "0177.0.0.1",
            "example.123",
        ).forEach { host ->
            assertEquals(host, LwsValidationError.HOST_INVALID, LwsConfig.validateHost(host))
            assertEquals(host, LwsValidationError.HOST_INVALID, LwsConfig.validate(host, 8443))
            assertEquals(host, LwsValidationError.HOST_INVALID, LwsConfig.validate(host, 8443, useTls = true))
        }
        listOf("127.0.0.1", "127.255.255.254", "1.2.3.4", "0.0.0.0").forEach { host ->
            assertNull(host, LwsConfig.validateHost(host))
        }
    }

    @Test
    fun `strict IPv6 literals are accepted and bracketed in URIs`() {
        listOf("::1", "[::1]", "2001:db8::1", "[2001:db8::1]").forEach { host ->
            val config = LwsConfig(true, LwsConfig.normalizeHost(host), 8443)
            assertNull(host, LwsConfig.validateHost(host))
            val normalized = LwsConfig.normalizeHost(host)
            assertTrue(normalized.contains(':'))
            assertFalse(normalized.startsWith("["))
        }
        assertEquals("http://[::1]:8443", LwsConfig(true, "::1", 8443).address)
        assertEquals("https://[2001:db8::1]:8443", LwsConfig(true, "2001:db8::1", 8443, useTls = true).address)
        assertNull(LwsConfig.validateTransport(LwsConfig(true, "::1", 8443), TransportConfig(mode = TransportMode.SYSTEM_VPN)))
        assertEquals(
            LwsValidationError.CLEARNET_REQUIRES_TLS,
            LwsConfig.validateTransport(
                LwsConfig(true, "::1", 8443),
                TransportConfig(
                    mode = TransportMode.CUSTOM_PROXY,
                    proxyHost = "192.0.2.1",
                    proxyPort = 1080,
                    customNodeNetwork = NodeNetwork.CLEARNET,
                ),
            ),
        )
        assertNotNull(LwsConfig.validateTransport(LwsConfig(true, "::1", 8443), TransportConfig(mode = TransportMode.EMBEDDED_TOR)))
    }

    @Test
    fun `malformed IPv6 and bracketed non-IPv6 hosts are rejected`() {
        listOf(
            "[::1",
            "::1]",
            "[127.0.0.1]",
            "[lws.example]",
            "[::1]:8443",
            "fe80::1%wlan0",
            "::ffff:999.0.0.1",
            "1:2:3",
            ":::1",
        ).forEach { host ->
            assertNotNull(host, LwsConfig.validateHost(host))
            assertNotNull(host, LwsConfig.validate(host, 8443, useTls = true))
        }
    }

    @Test
    fun `normalization and consent treat equivalent loopback forms as the same host`() {
        assertEquals("127.0.0.1", LwsConfig.normalizeHost(" LOCALHOST "))
        assertEquals("::1", LwsConfig.normalizeHost("[::1]"))
        assertEquals("2001:db8::1", LwsConfig.normalizeHost("[2001:db8::1]"))
        assertEquals("::1", LwsConfig.normalizeHost("[ ::1 ]"))
        assertNotNull(LwsConfig.validateHost("[ ::1 ]"))
        val v4 = LwsConfig(true, "127.0.0.1", 8443)
        assertFalse(LwsConfig.requiresConsent(v4, v4.copy(host = "localhost")))
        val v6 = LwsConfig(true, "::1", 8443)
        assertFalse(LwsConfig.requiresConsent(v6, v6.copy(host = "[::1]")))
    }

    @Test
    fun `consent approval binds the saved baseline and approved server`() {
        val a = LwsConfig(true, "a.onion", 8443)
        val b = LwsConfig(true, "b.onion", 8443)
        assertTrue(LwsConfig.requiresConsent(a, b))
        assertTrue(LwsConfig.requiresConsent(b, a))
        val transport = TransportConfig(mode = TransportMode.EMBEDDED_TOR)
        val approval = LwsConsentApproval(a, b, transport)
        assertEquals(a, approval.baseline)
        assertEquals(b, approval.approved)
        assertEquals(transport, approval.transport)
        assertFalse(approval.baseline != a || approval.approved != b)
        assertTrue(approval.baseline != b || approval.approved != b)
        assertTrue(approval.transport.sameRoute(transport))
        assertFalse(approval.transport.sameRoute(transport.copy(mode = TransportMode.SYSTEM_VPN)))
        // Disabling keeps the old endpoint available for re-enable consent checks.
        val disabled = a.copy(enabled = false)
        assertFalse(LwsConfig.requiresConsent(disabled, disabled))
        assertTrue(LwsConfig.requiresConsent(disabled, a))
    }

    @Test
    fun `outer whitespace and invalid transport configurations fail closed`() {
        assertNotNull(LwsConfig.validateHost(" lws.example.onion "))
        assertNotNull(LwsConfig.validateHost("lws.example.onion "))
        assertEquals(
            LwsValidationError.TRANSPORT_INVALID,
            LwsConfig.validateTransport(
                LwsConfig(true, "lws.example.com", 8443, useTls = true),
                TransportConfig(mode = TransportMode.ORBOT),
            ),
        )
        assertEquals(
            LwsValidationError.TRANSPORT_INVALID,
            LwsConfig.validateTransport(
                LwsConfig(true, "127.0.0.1", 8443, useTls = true),
                TransportConfig(mode = TransportMode.CUSTOM_PROXY),
            ),
        )
    }
}
