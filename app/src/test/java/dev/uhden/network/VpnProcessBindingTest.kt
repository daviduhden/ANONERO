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

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnProcessBindingTest {
    private var active: String? = "first"
    private var bound: String? = null
    private val requests = mutableListOf<String?>()
    private var performBind: (String?) -> Boolean = {
        bound = it
        true
    }
    private val binding =
        VpnProcessBinding(
            activeVpn = { active },
            boundNetwork = { bound },
            bind = {
                requests.add(it)
                performBind(it)
            },
        )

    @Test
    fun `loss keeps the pin until reauthorization switches directly to another VPN`() {
        assertFalse(binding.isCurrent(null))
        assertFalse(binding.isCurrent("first"))
        assertTrue(binding.pin("first"))
        assertTrue(binding.isCurrent("first"))
        assertTrue(binding.pin("first"))
        active = null
        assertFalse(binding.isCurrent("first"))
        assertFalse(binding.pin("first"))
        assertEquals("first", bound)
        active = "second"
        assertFalse(binding.isCurrent("first"))
        assertFalse(binding.isCurrent("second"))
        assertTrue(binding.pin("second"))
        assertTrue(binding.isCurrent("second"))
        assertEquals(listOf("first", "second"), requests)
    }

    @Test
    fun `a failed bind or mismatched readback cannot authorize a route`() {
        performBind = { false }
        assertFalse(binding.pin("first"))
        performBind = { throw SecurityException() }
        assertFalse(binding.pin("first"))
        performBind = { true }
        assertFalse(binding.pin("first"))
        assertFalse(binding.isCurrent("first"))
    }

    @Test
    fun `replacement during binding fails closed without clearing the pin`() {
        performBind = {
            bound = it
            active = "second"
            true
        }
        assertFalse(binding.pin("first"))
        assertFalse(binding.isCurrent("first"))
        assertFalse(binding.isCurrent("second"))
        assertEquals(listOf("first"), requests)
    }

    @Test
    fun `a foreign binding is never taken over or cleared`() {
        bound = "first"
        assertFalse(binding.pin("first"))
        assertTrue(requests.isEmpty())
        bound = null
        assertTrue(binding.pin("first"))
        bound = "foreign"
        assertFalse(binding.isCurrent("first"))
        assertFalse(binding.clearForProxy())
        assertEquals(listOf("first"), requests)
    }

    @Test
    fun `proxy handoff requires a successful unbind and readback`() {
        assertTrue(binding.pin("first"))
        performBind = { false }
        assertFalse(binding.clearForProxy())
        performBind = { true }
        assertFalse(binding.clearForProxy())
        performBind = {
            bound = it
            true
        }
        assertTrue(binding.clearForProxy())
        assertNull(bound)
        assertTrue(binding.clearForProxy())
        assertEquals(listOf("first", null, null, null), requests)
        assertFalse(binding.isCurrent("first"))
    }

    @Test(expected = CancellationException::class)
    fun `cancellation propagates`() {
        performBind = { throw CancellationException() }
        binding.pin("first")
    }
}
