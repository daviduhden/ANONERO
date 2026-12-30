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
import java.util.Locale

/**
 * Pure selection rules shared by the handler and the Network & Nodes screen.
 *
 * The transport fixes the destination network; a node whose host belongs to another
 * network is never a candidate. Latency/height are deliberately not fabricated: the
 * wallet connection reports real failures and the UI shows them. There is no separate
 * HTTP probe that could bypass the selected proxy.
 */
object NodeSelectionPolicy {
    fun compatibleNodes(
        nodes: List<Node>,
        config: TransportConfig,
        walletNetwork: NetworkType,
    ): List<Node> =
        nodes
            .filter { accepts(config, it, walletNetwork) }
            .sortedWith(
                compareBy<Node> { config.preferTrustedNode && !it.trusted }
                    .thenBy { it.name.orEmpty().lowercase(Locale.ROOT) }
                    .thenBy { it.host.orEmpty().lowercase(Locale.ROOT) }
                    .thenBy { it.rpcPort },
            )

    fun select(
        nodes: List<Node>,
        config: TransportConfig,
        walletNetwork: NetworkType,
        current: Node? = null,
    ): Node? {
        val candidates = compatibleNodes(nodes, config, walletNetwork)
        return candidates.firstOrNull { it == current } ?: candidates.firstOrNull()
    }

    fun accepts(
        config: TransportConfig,
        node: Node?,
        walletNetwork: NetworkType,
    ): Boolean =
        config.validationError() == null &&
            node != null &&
            validHost(node.host) &&
            node.network == config.nodeNetwork &&
            node.networkType == walletNetwork &&
            node.rpcPort in 1..65535 &&
            !tlsRequired(config, node)

    /** TLS is required for clearnet non-loopback VPN RPC and any remote custom-proxy hop. */
    fun tlsRequired(
        config: TransportConfig,
        node: Node,
    ): Boolean = !node.useTls && (clearnetTlsRequired(config, node) || remoteProxyTlsRequired(config))

    fun remoteProxyTlsRequired(config: TransportConfig): Boolean =
        config.mode == TransportMode.CUSTOM_PROXY && !ProxyEndpoint.isLoopback(config.proxyHost)

    /** Clearnet RPC must use TLS unless it is direct loopback in system-VPN mode. */
    fun clearnetTlsRequired(
        config: TransportConfig,
        node: Node,
    ): Boolean =
        config.nodeNetwork == NodeNetwork.CLEARNET &&
            node.network == NodeNetwork.CLEARNET &&
            !node.useTls &&
            !(config.mode == TransportMode.SYSTEM_VPN && ProxyEndpoint.isLoopback(node.host.orEmpty()))

    /** A host is an authority component, never a URL, path or credential container. */
    internal fun validHost(host: String?): Boolean {
        if (host.isNullOrEmpty() || host != host.trim() || host.length > 253) return false
        if (host.endsWith(".")) return false
        if (ProxyEndpoint.isNumericOrLoopback(host)) return true
        if (host.all { it in '0'..'9' || it == '.' }) return false
        val labels = host.split('.')
        // Reject hex/octal/decimal IPv4 lookalikes such as 0x7f.0.0.1 whose final label
        // is numeric but that are not strict dotted-quad literals.
        if (labels.lastOrNull()?.all { it in '0'..'9' } == true) return false
        return labels.all { label ->
            label.isNotEmpty() && label.length <= 63 &&
                label.first().isAsciiAlphanumeric() && label.last().isAsciiAlphanumeric() &&
                label.all { it.isAsciiAlphanumeric() || it == '-' }
        }
    }

    private fun Char.isAsciiAlphanumeric(): Boolean = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'
}

/** Parsed node authority with an explicit optional scheme and strict port handling. */
data class ParsedNodeAddress(
    val host: String,
    val port: Int,
    val useTls: Boolean,
)

/**
 * Parses the single node address field used by onboarding and settings.
 * A malformed explicit port is rejected instead of silently falling back to the default.
 */
object NodeAddressParser {
    fun parse(input: String): ParsedNodeAddress? {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
        val schemeEnd = trimmed.indexOf("://")
        var useTls = false
        val schemeSpecified = schemeEnd >= 0
        val authority: String
        if (schemeSpecified) {
            when (trimmed.substring(0, schemeEnd).lowercase(Locale.ROOT)) {
                "http" -> useTls = false
                "https" -> useTls = true
                else -> return null
            }
            authority = trimmed.substring(schemeEnd + 3)
        } else {
            if (trimmed.contains("://")) return null
            authority = trimmed
        }
        if (authority.isEmpty() || authority.any { it in "/?#@" }) return null

        val host: String
        val portText: String?
        if (authority.startsWith("[")) {
            val closing = authority.indexOf(']')
            if (closing <= 1) return null
            host = authority.substring(1, closing)
            if (!host.contains(':') || !ProxyEndpoint.isNumericOrLoopback(host)) return null
            val remainder = authority.substring(closing + 1)
            portText =
                when {
                    remainder.isEmpty() -> null
                    remainder.startsWith(":") && remainder.length > 1 -> remainder.substring(1)
                    else -> return null
                }
        } else {
            if (authority.count { it == ':' } > 1) return null
            if (authority.contains(':')) {
                host = authority.substringBefore(':')
                portText = authority.substringAfter(':')
                if (portText.isEmpty()) return null
            } else {
                host = authority
                portText = null
            }
            if (!NodeSelectionPolicy.validHost(host)) return null
        }
        if (!schemeSpecified) {
            val network = NodeNetwork.fromHost(host)
            useTls = network == NodeNetwork.CLEARNET && !ProxyEndpoint.isLoopback(host)
        }
        val port = if (portText == null) Node.defaultRpcPort else parseNetworkPort(portText) ?: return null
        val normalizedHost = host.lowercase(Locale.ROOT).let { if (it == "localhost") "127.0.0.1" else it }
        return ParsedNodeAddress(normalizedHost, port, useTls)
    }
}
