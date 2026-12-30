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

import dev.uhden.model.NetworkType
import dev.uhden.model.node.Node
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NodeSelectionPolicyTest {
    private val mainChain = NetworkType.NetworkType_Mainnet

    private fun node(
        host: String,
        port: Int = 18081,
        useTls: Boolean = NodeNetwork.fromHost(host) == NodeNetwork.CLEARNET && !ProxyEndpoint.isLoopback(host),
    ): Node =
        Node().apply {
            this.host = host
            this.rpcPort = port
            this.useTls = useTls
            networkType = NetworkType.NetworkType_Mainnet
        }

    @Test
    fun `filters nodes by transport network`() {
        val nodes =
            listOf(
                node("abc.onion"),
                node("route.i2p"),
                node("node.example.com"),
            )
        val onion =
            NodeSelectionPolicy.compatibleNodes(
                nodes,
                TransportConfig(mode = TransportMode.EMBEDDED_TOR),
                NetworkType.NetworkType_Mainnet,
            )
        assertEquals(listOf("abc.onion"), onion.map { it.host })

        val i2p =
            NodeSelectionPolicy
                .compatibleNodes(nodes, TransportConfig(TransportMode.I2PD, "127.0.0.1", 1080), NetworkType.NetworkType_Mainnet)
        assertEquals(listOf("route.i2p"), i2p.map { it.host })

        val javaI2p =
            NodeSelectionPolicy.compatibleNodes(
                nodes,
                TransportConfig(TransportMode.I2P_JAVA, "127.0.0.1", 1080),
                NetworkType.NetworkType_Mainnet,
            )
        assertEquals(listOf("route.i2p"), javaI2p.map { it.host })

        val clearnet =
            NodeSelectionPolicy.compatibleNodes(
                nodes,
                TransportConfig(mode = TransportMode.SYSTEM_VPN),
                NetworkType.NetworkType_Mainnet,
            )
        assertEquals(listOf("node.example.com"), clearnet.map { it.host })
    }

    @Test
    fun `invalid routes reject even a matching TLS destination`() {
        val invalid = TransportConfig(mode = TransportMode.CUSTOM_PROXY)
        val candidate = node("node.example")
        assertFalse(NodeSelectionPolicy.accepts(invalid, candidate, mainChain))
        assertNull(NodeSelectionPolicy.select(listOf(candidate), invalid, mainChain, candidate))
    }

    @Test
    fun `manual validation rejects a node from another network`() {
        val config = TransportConfig(mode = TransportMode.EMBEDDED_TOR)
        assertTrue(NodeSelectionPolicy.accepts(config, node("abc.onion"), mainChain))
        assertFalse(NodeSelectionPolicy.accepts(config, node("node.example.com"), mainChain))
        assertFalse(NodeSelectionPolicy.accepts(config, node("route.i2p"), mainChain))
        assertFalse(NodeSelectionPolicy.accepts(config, null, mainChain))
        assertFalse(
            NodeSelectionPolicy.accepts(
                TransportConfig(mode = TransportMode.SYSTEM_VPN),
                node(""),
                mainChain,
            ),
        )
    }

    @Test
    fun `selects a compatible node and never crosses networks`() {
        val config = TransportConfig(mode = TransportMode.EMBEDDED_TOR, autoSelectNode = true)
        val selected =
            NodeSelectionPolicy.select(
                listOf(node("node.example.com"), node("abc.onion")),
                config,
                NetworkType.NetworkType_Mainnet,
            )
        assertEquals("abc.onion", selected?.host)

        assertNull(
            NodeSelectionPolicy.select(
                listOf(node("node.example.com")),
                config,
                NetworkType.NetworkType_Mainnet,
            ),
        )
    }

    @Test
    fun `trust ranks first only when the preference is enabled`() {
        val untrusted =
            Json
                .decodeFromString(Node.serializer(), """{"host":"a.onion","rpcPort":18081,"trusted":false}""")
                .apply { networkType = NetworkType.NetworkType_Mainnet }
        val trusted =
            node("z.onion").apply {
                this.trusted = true
            }
        val nodes = listOf(trusted, untrusted)
        val chain = NetworkType.NetworkType_Mainnet

        assertEquals(untrusted, NodeSelectionPolicy.select(nodes, TransportConfig(preferTrustedNode = false), chain))
        assertEquals(trusted, NodeSelectionPolicy.select(nodes, TransportConfig(preferTrustedNode = true), chain))
    }

    @Test
    fun `same host and port cannot replace the active authentication settings`() {
        val current = node("route.onion").apply { username = "fixture-user" }
        val unrelated = node("route.onion")
        assertEquals(
            current,
            NodeSelectionPolicy.select(listOf(unrelated, current), TransportConfig(), NetworkType.NetworkType_Mainnet, current),
        )
    }

    @Test
    fun `manual and automatic validation reject a mismatched wallet chain`() {
        val config = TransportConfig()
        val wrongChain = node("route.onion").apply { networkType = NetworkType.NetworkType_Stagenet }
        assertFalse(NodeSelectionPolicy.accepts(config, wrongChain, NetworkType.NetworkType_Mainnet))
        assertNull(NodeSelectionPolicy.select(listOf(wrongChain), config, NetworkType.NetworkType_Mainnet))
    }

    @Test
    fun `URL syntax cannot disguise a node destination network`() {
        val tor = TransportConfig()
        listOf(
            "clearnet.example/path.onion",
            "clearnet.example?route.onion",
            "clearnet.example#route.onion",
            "user@route.onion",
            "http://route.onion",
            " route.onion",
            "route.onion ",
            "bad..route.onion",
            "-route.onion",
        ).forEach { host ->
            val malformed = node(host)
            assertFalse(host, NodeSelectionPolicy.accepts(tor, malformed, mainChain))
            assertTrue(
                host,
                NodeSelectionPolicy.compatibleNodes(listOf(malformed), tor, NetworkType.NetworkType_Mainnet).isEmpty(),
            )
        }
        assertFalse(NodeSelectionPolicy.accepts(tor, node("route.onion."), mainChain))
        assertNull(NodeAddressParser.parse("route.onion."))
        assertTrue(NodeSelectionPolicy.accepts(TransportConfig(mode = TransportMode.SYSTEM_VPN), node("2001:db8::1"), mainChain))
    }

    @Test
    fun `node address parsing uses strict explicit ports and optional schemes`() {
        assertEquals(
            ParsedNodeAddress("node.example", 18081, useTls = true),
            NodeAddressParser.parse("node.example:18081"),
        )
        assertEquals(
            ParsedNodeAddress("node.example", 18081, useTls = false),
            NodeAddressParser.parse("http://node.example:18081"),
        )
        assertEquals(
            ParsedNodeAddress("node.example", 443, useTls = true),
            NodeAddressParser.parse("HTTPS://NODE.EXAMPLE:443"),
        )
        assertEquals(
            ParsedNodeAddress("::1", 18081, useTls = false),
            NodeAddressParser.parse("http://[::1]:18081"),
        )
        assertEquals(
            ParsedNodeAddress("route.onion", Node.defaultRpcPort, useTls = false),
            NodeAddressParser.parse("route.onion"),
        )
        assertEquals(
            ParsedNodeAddress("route.onion", Node.defaultRpcPort, useTls = true),
            NodeAddressParser.parse("https://route.onion"),
        )
    }

    @Test
    fun `numeric host lookalikes are rejected by selection and backup policy`() {
        val tor = TransportConfig()
        listOf("0x7f.0.0.1", "0177.0.0.1", "example.123").forEach { host ->
            val malformed = node(host, useTls = false)
            assertFalse(host, NodeSelectionPolicy.validHost(host))
            assertFalse(host, NodeSelectionPolicy.accepts(tor, malformed, mainChain))
            assertNull(
                host,
                dev.uhden.util.backup.BackupNodePolicy
                    .normalizeHost(host),
            )
        }
        val vpn = TransportConfig(mode = TransportMode.SYSTEM_VPN)
        assertTrue(NodeSelectionPolicy.accepts(vpn, node("127.0.0.1.nip.io", useTls = true), mainChain))
    }

    @Test
    fun `new nodes are not implicitly trusted`() {
        assertFalse(Node().trusted)
        assertFalse(node("abc.onion").trusted)
    }

    @Test
    fun `clearnet RPC requires TLS except direct loopback in system VPN mode`() {
        val vpn = TransportConfig(mode = TransportMode.SYSTEM_VPN)
        val customClearnet =
            TransportConfig(
                mode = TransportMode.CUSTOM_PROXY,
                proxyHost = "192.0.2.10",
                proxyPort = 1080,
                customNodeNetwork = NodeNetwork.CLEARNET,
            )
        assertTrue(NodeSelectionPolicy.accepts(vpn, node("node.example.com", useTls = true), mainChain))
        assertFalse(NodeSelectionPolicy.accepts(vpn, node("node.example.com", useTls = false), mainChain))
        assertTrue(NodeSelectionPolicy.accepts(vpn, node("127.0.0.1", useTls = false), mainChain))
        assertFalse(NodeSelectionPolicy.accepts(customClearnet, node("node.example.com", useTls = false), mainChain))
        assertFalse(NodeSelectionPolicy.accepts(customClearnet, node("127.0.0.1", useTls = false), mainChain))
        assertTrue(NodeSelectionPolicy.accepts(customClearnet, node("node.example.com", useTls = true), mainChain))
        assertTrue(NodeSelectionPolicy.accepts(TransportConfig(), node("route.onion", useTls = false), mainChain))
    }

    @Test
    fun `current compatible node wins over sorting order and incompatible current is replaced`() {
        val first = node("a.onion")
        val current = node("z.onion").apply { username = "synthetic-auth" }
        val config = TransportConfig()
        assertEquals(
            current,
            NodeSelectionPolicy.select(listOf(first, current), config, mainChain, current),
        )
        val incompatible = node("clearnet.example", useTls = true)
        assertEquals(
            first,
            NodeSelectionPolicy.select(listOf(incompatible, first), config, mainChain, incompatible),
        )
    }

    @Test
    fun `host normalization and parser edge cases stay deterministic`() {
        assertEquals(NodeNetwork.ONION, NodeNetwork.fromHost("[Route.Onion]"))
        assertEquals(NodeNetwork.I2P, NodeNetwork.fromHost("ROUTE.I2P."))
        assertEquals(NodeNetwork.CLEARNET, NodeNetwork.fromHost(null))
        assertEquals(NodeNetwork.CLEARNET, NodeNetwork.fromHost(""))
        assertEquals(
            ParsedNodeAddress("2001:db8::1", Node.defaultRpcPort, useTls = true),
            NodeAddressParser.parse("HTTPS://[2001:DB8::1]"),
        )
        assertEquals(
            ParsedNodeAddress("127.0.0.1", 18081, useTls = false),
            NodeAddressParser.parse("HTTP://LOCALHOST:18081"),
        )
        assertEquals(
            ParsedNodeAddress("route.i2p", Node.defaultRpcPort, useTls = false),
            NodeAddressParser.parse("route.i2p"),
        )
        assertEquals(
            ParsedNodeAddress("route.onion", 18082, useTls = false),
            NodeAddressParser.parse("route.onion:18082"),
        )
        assertEquals(
            ParsedNodeAddress("node.example", 18081, useTls = true),
            NodeAddressParser.parse("node.example:18081"),
        )
        assertEquals(
            ParsedNodeAddress("::1", Node.defaultRpcPort, useTls = false),
            NodeAddressParser.parse("[::1]"),
        )
        for (input in listOf(
            "https://[::1",
            "https://[::1]:0",
            "route.onion:",
            "node.example:65536",
            "node.example:18081:90",
            "fe80::1%wlan0",
            "https://",
        )) {
            assertNull(input, NodeAddressParser.parse(input))
        }
        val customLoopback =
            TransportConfig(
                mode = TransportMode.CUSTOM_PROXY,
                proxyHost = "127.0.0.1",
                proxyPort = 1080,
                customNodeNetwork = NodeNetwork.CLEARNET,
            )
        assertFalse(
            NodeSelectionPolicy.accepts(
                customLoopback,
                node("node.example.com", useTls = false),
                mainChain,
            ),
        )
        assertTrue(
            NodeSelectionPolicy.accepts(
                customLoopback,
                node("node.example.com", useTls = true),
                mainChain,
            ),
        )
    }

    @Test
    fun `node address parsing rejects malformed ports paths credentials and numeric lookalikes`() {
        listOf(
            "",
            "host:abc",
            "host:",
            "host:0",
            "host:65536",
            "host:18081:90",
            "http://host/path",
            "http://host?query",
            "http://host#fragment",
            "http://user@host",
            "ftp://host",
            "[::1",
            "[localhost]:18081",
            "::1",
            "999.999.999.999",
            "127.0.0.01",
            "127.1",
            "host: 18081",
        ).forEach { input ->
            assertNull(input, NodeAddressParser.parse(input))
        }
    }
}
