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

/**
 * The controller serializes these operations. Bind before enabling native traffic
 * because wallet2 creates its own sockets and resolves names outside the JVM.
 * A lost network must stay pinned until a deliberate, offline route change.
 */
internal class VpnProcessBinding<N : Any>(
    private val activeVpn: () -> N?,
    private val boundNetwork: () -> N?,
    private val bind: (N?) -> Boolean,
) {
    private var owned: N? = null

    fun pin(network: N): Boolean =
        checked {
            if (activeVpn() != network) return@checked false
            val previous = boundNetwork()
            if (previous != null && previous != owned) return@checked false
            if (previous != network) {
                if (!bind(network)) return@checked false
                owned = network
            }
            matches(network)
        }

    fun isCurrent(network: N?): Boolean = checked { network != null && matches(network) }

    private fun matches(network: N): Boolean = network == owned && network == boundNetwork() && network == activeVpn()

    fun clearForProxy(): Boolean =
        checked {
            val selected = owned ?: return@checked true
            val current = boundNetwork()
            if (current != null && (current != selected || !bind(null) || boundNetwork() != null)) {
                return@checked false
            }
            owned = null
            true
        }

    private inline fun checked(operation: () -> Boolean): Boolean =
        try {
            operation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            false
        }
}
