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

package dev.uhden.util.backup

import dev.uhden.model.NetworkType
import dev.uhden.model.NodeBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupRestoredNodeTest {
    private val mainnet = NetworkType.NetworkType_Mainnet

    @Test
    fun `restored candidates require a matching per-record network when present`() {
        val matching = restoredNodeCandidate("node.example.com", 18081, false, mainnet, mainnet)
        assertNotNull(matching)
        assertEquals(mainnet, matching!!.networkType)

        val missing = restoredNodeCandidate("node.example.com", 18081, false, mainnet, null)
        assertNotNull(missing)
        assertEquals(mainnet, missing!!.networkType)

        assertNull(
            restoredNodeCandidate(
                "node.example.com",
                18081,
                false,
                mainnet,
                NetworkType.NetworkType_Stagenet,
            ),
        )
    }

    @Test
    fun `restored candidates drop credentials trust and enforce clearnet TLS policy`() {
        val clearnet = restoredNodeCandidate(" node.example.com ", 18081, false, mainnet)!!
        assertEquals("node.example.com", clearnet.host)
        assertEquals(18081, clearnet.rpcPort)
        assertTrue(clearnet.useTls)
        assertFalse(clearnet.trusted)
        assertEquals("", clearnet.username)
        assertEquals("", clearnet.password)
        assertNull(clearnet.name)

        val loopback = restoredNodeCandidate("127.0.0.1", 18081, false, mainnet)!!
        assertFalse(loopback.useTls)

        val onion = restoredNodeCandidate("route.onion", 18081, false, mainnet)!!
        assertEquals("route.onion", onion.host)
        assertFalse(onion.useTls)
        assertTrue(restoredNodeCandidate("route.onion", 18081, true, mainnet)!!.useTls)

        assertNull(restoredNodeCandidate("http://node.example.com", 18081, false, mainnet))
        assertNull(restoredNodeCandidate("node.example.com", 0, false, mainnet))
    }

    @Test
    fun `legacy node backup validates network type and onion metadata`() {
        fun legacy(
            host: String,
            isOnion: Boolean,
            networkType: String,
        ): NodeBackup =
            NodeBackup(
                host = host,
                password = "fixture",
                username = "fixture",
                rpcPort = 18081,
                networkType = networkType,
                isOnion = isOnion,
            )

        val current = restoredLegacyNodeCandidate(legacy("node.example.com", false, "mainnet"), mainnet)
        assertNotNull(current)
        val historical =
            restoredLegacyNodeCandidate(legacy("node.example.com", false, "NetworkType_Mainnet"), mainnet)
        assertNotNull(historical)
        assertTrue(current!!.useTls)
        assertFalse(current.trusted)
        assertEquals("", current.username)
        assertEquals("", current.password)

        val onion = restoredLegacyNodeCandidate(legacy("route.onion", true, "mainnet"), mainnet)
        assertNotNull(onion)
        assertFalse(onion!!.useTls)

        assertNull(restoredLegacyNodeCandidate(legacy("node.example.com", false, "stagenet"), mainnet))
        assertNull(restoredLegacyNodeCandidate(legacy("node.example.com", false, ""), mainnet))
        assertNull(restoredLegacyNodeCandidate(legacy("node.example.com", true, "mainnet"), mainnet))
        assertNull(restoredLegacyNodeCandidate(legacy("route.onion", false, "mainnet"), mainnet))
    }
}
