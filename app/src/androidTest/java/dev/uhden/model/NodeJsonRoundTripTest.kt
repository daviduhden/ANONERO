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

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.uhden.model.node.Node
import dev.uhden.model.node.NodeFields
import dev.uhden.network.NodeNetwork
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NodeJsonRoundTripTest {
    @Test
    fun toJsonPasswordFieldRoundTripsThroughFromJson() {
        val node =
            Node().apply {
                host = "node.example"
                rpcPort = 18081
                username = "synthetic-user"
                password = "synthetic-passphrase"
                useTls = true
            }
        val json = node.toJson()
        assertEquals("synthetic-passphrase", json.getString(NodeFields.RPC_PASSWORD.value))
        val restored = Node.fromJson(json)
        assertEquals(node, restored)
        assertEquals("synthetic-passphrase", restored?.password)
    }

    @Test
    fun legacyPasswordKeyIsStillReadWhenPassphraseIsAbsent() {
        val json =
            JSONObject()
                .apply {
                    put(NodeFields.RPC_HOST.value, "node.example")
                    put(NodeFields.RPC_PORT.value, 18081)
                    put(NodeFields.RPC_NETWORK.value, "mainnet")
                    put("password", "legacy-secret")
                }
        val restored = Node.fromJson(json)
        assertEquals("legacy-secret", restored?.password)
    }

    @Test
    fun missingPortDefaultsAndInvalidNodeRecordsAreRejected() {
        val missingPort =
            JSONObject()
                .apply {
                    put(NodeFields.RPC_HOST.value, "node.example")
                    put(NodeFields.RPC_NETWORK.value, "mainnet")
                }
        val restored = Node.fromJson(missingPort)
        assertNotNull(restored)
        assertEquals(Node.defaultRpcPort, restored?.rpcPort)
        assertFalse(restored?.trusted == true)
        assertFalse(restored?.useTls == true)

        val invalidRecords =
            listOf(
                JSONObject().apply {
                    put(NodeFields.RPC_HOST.value, "node.example")
                    put(NodeFields.RPC_NETWORK.value, "unknown")
                },
                JSONObject().apply {
                    put(NodeFields.RPC_HOST.value, "node.example")
                    put(NodeFields.RPC_NETWORK.value, "stagenet")
                },
                JSONObject().apply {
                    put(NodeFields.RPC_HOST.value, "node.example")
                    put(NodeFields.RPC_PORT.value, "18081")
                    put(NodeFields.RPC_NETWORK.value, "mainnet")
                },
                JSONObject().apply {
                    put(NodeFields.RPC_HOST.value, "node.example")
                    put(NodeFields.NODE_TRUSTED.value, "not-a-boolean")
                    put(NodeFields.RPC_NETWORK.value, "mainnet")
                },
                null,
            )
        invalidRecords.forEach { assertNull(Node.fromJson(it)) }
    }

    @Test
    fun ipv6UrlsTlsFlagsCopyEqualityAndMismatchedNetworksAreHandled() {
        val node =
            Node().apply {
                host = "2001:db8::1"
                rpcPort = 18089
                username = "synthetic-user"
                password = "synthetic-passphrase"
                trusted = true
                useTls = true
            }
        assertEquals("https://[2001:db8::1]:18089", node.rpcUrl)
        assertEquals(node.rpcUrl, node.toNodeString())
        assertEquals(NodeNetwork.CLEARNET, node.network)
        val copy = Node(node)
        assertEquals(node, copy)
        val json = node.toJson()
        assertTrue(json.getBoolean(NodeFields.NODE_TLS.value))
        assertTrue(json.getBoolean(NodeFields.NODE_TRUSTED.value))
        assertEquals(node.rpcUrl, Node.fromJson(json)?.rpcUrl)

        val plain =
            Node().apply {
                host = "route.onion"
                rpcPort = 18081
            }
        assertFalse(plain.toJson().has(NodeFields.NODE_TLS.value))
        assertNotEquals(node, Node(node).apply { useTls = false })
        assertNotEquals(node, Node(node).apply { password = "other" })

        val mismatched = Node().apply { networkType = NetworkType.NetworkType_Stagenet }
        assertThrows(IllegalStateException::class.java) { Node(mismatched) }
    }
}
