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

package dev.uhden.model

import dev.uhden.model.node.Node
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagerRpcPolicyTest {
    private fun node(
        host: String,
        tls: Boolean = false,
    ): Node =
        Node().apply {
            this.host = host
            rpcPort = 18081
            useTls = tls
        }

    @Test
    fun `manager rpc authorization is restricted to plain clearnet rpc`() {
        assertTrue(allowsManagerRpc(node("node.example.com")))
        assertTrue(allowsManagerRpc(node("127.0.0.1")))
        assertFalse(allowsManagerRpc(node("node.example.com", tls = true)))
        assertFalse(allowsManagerRpc(node("node.example.onion")))
        assertFalse(allowsManagerRpc(node("node.example.i2p")))
        assertFalse(allowsManagerRpc(node(" ")))
        assertFalse(allowsManagerRpc(node("127.0.0.1"), lightWallet = true))
        assertFalse(allowsManagerRpc(node("node.example.com"), lightWallet = true))
    }
}
