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

package dev.uhden.store

import androidx.datastore.core.CorruptionException
import dev.uhden.model.node.Node
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class NodeDataStoreTest {
    @Test
    fun `node diagnostics omit endpoint and authentication metadata`() {
        val node =
            Node().apply {
                host = "rpc.example"
                rpcPort = 18081
                username = "test-user"
                password = "test-password"
            }

        assertEquals("Node", node.toString())
    }

    @Test
    fun `empty and blank stores read as an empty list`() =
        runBlocking {
            assertEquals(
                emptyList<Node>(),
                NodeListSerializer.readFrom(ByteArrayInputStream(ByteArray(0))),
            )
            assertEquals(
                emptyList<Node>(),
                NodeListSerializer.readFrom(ByteArrayInputStream("  \n".toByteArray())),
            )
            assertEquals(
                emptyList<Node>(),
                NodeListSerializer.readFrom(ByteArrayInputStream("[]".toByteArray())),
            )
        }

    @Test
    fun `corrupt store fails closed instead of dropping saved nodes`() {
        assertThrows(CorruptionException::class.java) {
            runBlocking {
                NodeListSerializer.readFrom(ByteArrayInputStream("{\"nodes\":".toByteArray()))
            }
        }
    }

    @Test
    fun `node serializer roundtrips fields and ignores unknown additions`() =
        runBlocking {
            val node =
                Node().apply {
                    host = "route.onion"
                    rpcPort = 18089
                    username = "synthetic-user"
                    password = "synthetic-passphrase"
                    trusted = true
                    useTls = true
                }
            val output = ByteArrayOutputStream()
            NodeListSerializer.writeTo(listOf(node), output)
            val encoded = output.toString()
            val decoded = NodeListSerializer.readFrom(ByteArrayInputStream(output.toByteArray()))
            assertEquals(listOf(node), decoded)
            val withUnknown = encoded.replaceFirst("{", "{\"futureField\":\"ignored\",")
            assertEquals(
                listOf(node),
                NodeListSerializer.readFrom(ByteArrayInputStream(withUnknown.toByteArray())),
            )
        }

    @Test
    fun `node serializer rejects wrong primitive types and unknown networks`() =
        runBlocking {
            for (json in listOf(
                """[{"host":"route.onion","rpcPort":"18081"}]""",
                """[{"host":"route.onion","networkType":"UNKNOWN"}]""",
                """[{"host":"route.onion","trusted":"false"}]""",
                """{"host":"route.onion"}""",
            )) {
                val failure =
                    runCatching {
                        NodeListSerializer.readFrom(ByteArrayInputStream(json.toByteArray()))
                    }.exceptionOrNull()
                assertTrue(json, failure is CorruptionException)
            }
        }
}
