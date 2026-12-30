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

import android.content.SharedPreferences
import dev.uhden.model.node.NodeFields
import dev.uhden.util.WALLET_PROXY
import dev.uhden.util.WALLET_PROXY_PORT
import dev.uhden.util.WALLET_USE_TOR
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletSession
import dev.uhden.util.commitEdit
import java.util.Locale

/**
 * Destination network of a Monero RPC endpoint, not the P2P network.
 *
 * The value is derived from the host and must never be inferred from the proxy type:
 * a generic SOCKS5 proxy does not imply Tor or I2P reachability.
 */
enum class NodeNetwork {
    CLEARNET,
    ONION,
    I2P,
    ;

    companion object {
        fun fromHost(host: String?): NodeNetwork {
            val normalized =
                host
                    .orEmpty()
                    .trim()
                    .trim('[', ']')
                    .lowercase(Locale.ROOT)
                    .trimEnd('.')
            return when {
                normalized.endsWith(".onion") -> ONION
                normalized.endsWith(".i2p") -> I2P
                else -> CLEARNET
            }
        }
    }
}

/** User-selected connectivity provider. Embedded Tor is the compatibility default. */
enum class TransportMode {
    EMBEDDED_TOR,
    ORBOT,
    INVIZIBLE_TOR,
    SYSTEM_VPN,
    I2PD,
    INVIZIBLE_I2P,
    I2P_JAVA,
    CUSTOM_PROXY,
    ;

    val usesEmbeddedTor: Boolean get() = this == EMBEDDED_TOR

    val isTor: Boolean get() = this == EMBEDDED_TOR || this == ORBOT || this == INVIZIBLE_TOR

    val isI2p: Boolean
        get() = this == I2PD || this == INVIZIBLE_I2P || this == I2P_JAVA

    val requiresProxy: Boolean get() = this != SYSTEM_VPN

    val fixedNodeNetwork: NodeNetwork?
        get() =
            when (this) {
                EMBEDDED_TOR, ORBOT, INVIZIBLE_TOR -> NodeNetwork.ONION
                SYSTEM_VPN -> NodeNetwork.CLEARNET
                I2PD, INVIZIBLE_I2P, I2P_JAVA -> NodeNetwork.I2P
                CUSTOM_PROXY -> null
            }
}

/** Reject malformed pasted text as a whole. Filtering it could select another service. */
internal fun parseNetworkPort(text: String): Int? =
    if (text.length in 1..5 && text.all { it in '0'..'9' }) text.toInt().takeIf { it in 1..65535 } else null

/** Proxy endpoint accepted by wallet2. Only unauthenticated SOCKS5 is supported. */
data class ProxyEndpoint(
    val host: String,
    val port: Int,
) {
    val formatted: String
        get() {
            val clean = normalizeHost(host)
            val wrapped = if (':' in clean && !clean.startsWith("[")) "[$clean]" else clean
            // wallet2 defaults an unqualified endpoint to SOCKS4a; I2P proxies and
            // remote .i2p resolution require SOCKS5.
            return "socks5://$wrapped:$port"
        }

    companion object {
        // Worst-case literal length: six 4-digit groups plus embedded IPv4 and brackets (47).
        private const val MAX_LITERAL_LENGTH = 47

        fun normalizeHost(host: String): String {
            val trimmed = host.trim()
            val clean = if (':' in trimmed) trimmed.removeSurrounding("[", "]") else trimmed
            return if (clean.equals("localhost", ignoreCase = true)) "127.0.0.1" else clean
        }

        fun isNumericOrLoopback(host: String): Boolean {
            if (host.length > MAX_LITERAL_LENGTH) return false
            val clean = normalizeHost(host)
            return isIpv4(clean) || ipv6Groups(clean) != null
        }

        private fun isIpv4(host: String): Boolean {
            val octets = host.split('.')
            return octets.size == 4 &&
                octets.all {
                    it.isNotEmpty() && it.length <= 3 && it.all { digit -> digit in '0'..'9' } &&
                        (it.length == 1 || it[0] != '0') && it.toInt() in 0..255
                }
        }

        // Parse without InetAddress: even malformed input must never invoke DNS.
        private fun ipv6Groups(host: String): List<Int>? {
            if (':' !in host || '%' in host) return null
            val expanded =
                if ('.' in host) {
                    val tail = host.substringAfterLast(':')
                    if (!isIpv4(tail)) return null
                    val bytes = tail.split('.').map { it.toInt() }
                    host.substringBeforeLast(':') + ":" +
                        ((bytes[0] shl 8) or bytes[1]).toString(16) + ":" +
                        ((bytes[2] shl 8) or bytes[3]).toString(16)
                } else {
                    host
                }
            val halves = expanded.split("::")
            if (halves.size > 2) return null

            fun parse(part: String): List<Int>? {
                if (part.isEmpty()) return emptyList()
                return part.split(':').map {
                    if (it.isEmpty() || it.length > 4 ||
                        !it.all { digit -> digit in '0'..'9' || digit in 'a'..'f' || digit in 'A'..'F' }
                    ) {
                        return null
                    }
                    it.toInt(16)
                }
            }
            val left = parse(halves[0]) ?: return null
            if (halves.size == 1) return left.takeIf { it.size == 8 }
            val right = parse(halves[1]) ?: return null
            val missing = 8 - left.size - right.size
            if (missing < 1) return null
            return left + List(missing) { 0 } + right
        }

        fun isLoopback(host: String): Boolean {
            if (host.length > MAX_LITERAL_LENGTH) return false
            val clean = normalizeHost(host)
            if (isIpv4(clean)) return clean.substringBefore('.') == "127"
            val groups = ipv6Groups(clean) ?: return false
            return groups.take(7).all { it == 0 } && groups.last() == 1
        }
    }
}

/** Embedded Tor must only publish a loopback SOCKS5 endpoint with a valid TCP port. */
internal fun isValidLoopbackSocksEndpoint(
    host: String,
    port: Int,
): Boolean = port in 1..65535 && ProxyEndpoint.isLoopback(host)

/** Endpoint produced by a transport provider. Direct means no proxy (system VPN). */
sealed interface TransportEndpoint {
    data class Socks5(
        val endpoint: ProxyEndpoint,
    ) : TransportEndpoint

    data object Direct : TransportEndpoint
}

enum class TransportFailure {
    INVALID_CONFIGURATION,
    EMBEDDED_TOR_TIMEOUT,
    EXTERNAL_PROXY_UNREACHABLE,
    VPN_INACTIVE,
    PROXY_REJECTED,
    TRANSPORT_CHANGED,
    I2P_APP_MISSING,
    INTERNAL_ERROR,
}

class TransportUnavailableException(
    val failure: TransportFailure,
) : Exception(failure.name)

enum class TransportConfigError {
    INVALID_PROXY_HOST,
    INVALID_PROXY_PORT,
    EXTERNAL_PROXY_REQUIRED,
    EXTERNAL_PROXY_NOT_LOOPBACK,
    CUSTOM_NETWORK_REQUIRED,
}

/**
 * Persisted transport policy.
 *
 * [customNodeNetwork] is only meaningful for [TransportMode.CUSTOM_PROXY]; the fixed
 * modes derive their network from [TransportMode.fixedNodeNetwork]. Automatic node
 * selection and validation both use [nodeNetwork], so the two cannot disagree.
 */
data class TransportConfig(
    val mode: TransportMode = TransportMode.EMBEDDED_TOR,
    val proxyHost: String = "",
    val proxyPort: Int = 0,
    val customNodeNetwork: NodeNetwork = NodeNetwork.CLEARNET,
    val autoSelectNode: Boolean = false,
    val preferTrustedNode: Boolean = false,
) {
    val nodeNetwork: NodeNetwork
        get() = mode.fixedNodeNetwork ?: customNodeNetwork

    val proxyEndpoint: ProxyEndpoint?
        get() =
            if (mode.requiresProxy && !mode.usesEmbeddedTor && validationError() == null) {
                ProxyEndpoint(ProxyEndpoint.normalizeHost(proxyHost), proxyPort)
            } else {
                null
            }

    /** Both wallet2 consumers must still use the endpoint from the current authorization. */
    internal fun matchesAppliedProxy(
        endpoint: TransportEndpoint,
        managerProxy: String,
        walletProxy: String,
    ): Boolean {
        if (managerProxy != walletProxy) return false
        return when (endpoint) {
            TransportEndpoint.Direct -> {
                mode == TransportMode.SYSTEM_VPN && managerProxy.isEmpty()
            }

            is TransportEndpoint.Socks5 -> {
                val proxy = endpoint.endpoint
                val valid =
                    if (mode.usesEmbeddedTor) {
                        isValidLoopbackSocksEndpoint(proxy.host, proxy.port)
                    } else {
                        proxy == proxyEndpoint
                    }
                valid && managerProxy == proxy.formatted
            }
        }
    }

    fun validationError(): TransportConfigError? {
        if (mode.usesEmbeddedTor || !mode.requiresProxy) return null
        if (proxyHost.isBlank()) return TransportConfigError.EXTERNAL_PROXY_REQUIRED
        if (!ProxyEndpoint.isNumericOrLoopback(proxyHost)) {
            return TransportConfigError.INVALID_PROXY_HOST
        }
        if (proxyPort !in 1..65535) return TransportConfigError.INVALID_PROXY_PORT
        if (mode != TransportMode.CUSTOM_PROXY && !ProxyEndpoint.isLoopback(proxyHost)) {
            // Orbot, InviZible and i2pd are local proxies. A remote endpoint would
            // require a direct connection to it and is not treated as a Tor/I2P path.
            return TransportConfigError.EXTERNAL_PROXY_NOT_LOOPBACK
        }
        return null
    }

    /**
     * True when the provider endpoint or destination network changed and the cached
     * provider must be discarded. Preference-only changes do not release it.
     */
    fun requiresProviderRelease(next: TransportConfig): Boolean = !sameRoute(next)

    /** Route identity only: node selection preferences do not invalidate an applied transport. */
    fun sameRoute(other: TransportConfig): Boolean =
        mode == other.mode &&
            proxyHost == other.proxyHost &&
            proxyPort == other.proxyPort &&
            customNodeNetwork == other.customNodeNetwork

    fun save(
        prefs: SharedPreferences,
        profile: WalletProfile = WalletSession.profile,
    ): Boolean {
        val keys = transportKeys(profile)
        return prefs.commitEdit {
            putString(keys.mode, mode.name)
            putString(keys.host, proxyHost)
            putInt(keys.port, proxyPort)
            putString(keys.network, customNodeNetwork.name)
            putBoolean(keys.autoSelect, autoSelectNode)
            putBoolean(keys.preferTrusted, preferTrustedNode)

            // Keep legacy MAIN keys coherent for older readers and downgrade compatibility.
            // A decoy configuration must never overwrite MAIN's legacy compatibility keys.
            if (!profile.isDecoy) {
                putBoolean(WALLET_USE_TOR, mode.usesEmbeddedTor)
                val endpoint = proxyEndpoint
                if (endpoint == null) {
                    remove(WALLET_PROXY)
                    remove(WALLET_PROXY_PORT)
                } else {
                    putString(WALLET_PROXY, endpoint.host)
                    putInt(WALLET_PROXY_PORT, endpoint.port)
                }
            }
        }
    }

    companion object {
        // An empty custom endpoint fails validation before provider acquisition.
        // Leave the stored values untouched until the user applies a valid route.
        private fun blockedRoute() = TransportConfig(mode = TransportMode.CUSTOM_PROXY)

        internal fun preferenceKeys(profile: WalletProfile): List<String> {
            val keys = transportKeys(profile)
            return buildList {
                add(keys.mode)
                add(keys.host)
                add(keys.port)
                add(keys.network)
                add(keys.autoSelect)
                add(keys.preferTrusted)
                if (!profile.isDecoy) {
                    add(WALLET_USE_TOR)
                    add(WALLET_PROXY)
                    add(WALLET_PROXY_PORT)
                }
            }
        }

        fun load(
            prefs: SharedPreferences,
            profile: WalletProfile = WalletSession.profile,
        ): TransportConfig =
            try {
                readConfig(prefs, profile)
            } catch (_: ClassCastException) {
                // A preference restored with a different type cannot authorize a route.
                blockedRoute()
            }

        private fun readConfig(
            prefs: SharedPreferences,
            profile: WalletProfile,
        ): TransportConfig {
            val keys = transportKeys(profile)
            val storedMode = prefs.getString(keys.mode, null)
            val legacy = !profile.isDecoy && storedMode == null
            if (storedMode == null && profile.isDecoy) {
                if (prefs.contains(keys.host) || prefs.contains(keys.port) || prefs.contains(keys.network)) {
                    return blockedRoute()
                }
                // The decoy starts with embedded Tor and never inherits MAIN's legacy
                // transport, proxy or node-selection preferences. Saved node-selection
                // flags alone do not make the route incomplete.
                return TransportConfig(
                    autoSelectNode = prefs.getBoolean(keys.autoSelect, false),
                    preferTrustedNode = prefs.getBoolean(keys.preferTrusted, false),
                )
            }
            if (storedMode == null &&
                (
                    prefs.contains(keys.host) ||
                        prefs.contains(keys.port) ||
                        prefs.contains(keys.network) ||
                        prefs.contains(keys.autoSelect) ||
                        prefs.contains(keys.preferTrusted)
                )
            ) {
                return blockedRoute()
            }
            val mode =
                if (legacy) {
                    migrateMode(prefs)
                } else {
                    TransportMode.entries.firstOrNull { it.name == storedMode } ?: return blockedRoute()
                }
            val legacyProxy = legacy && mode == TransportMode.CUSTOM_PROXY
            val network =
                if (legacy) {
                    NodeNetwork.fromHost(prefs.getString(NodeFields.RPC_HOST.value, ""))
                } else {
                    val storedNetwork = prefs.getString(keys.network, null)
                    NodeNetwork.entries.firstOrNull { it.name == storedNetwork } ?: return blockedRoute()
                }
            return TransportConfig(
                mode = mode,
                proxyHost = prefs.getString(if (legacyProxy) WALLET_PROXY else keys.host, "").orEmpty(),
                proxyPort = prefs.getInt(if (legacyProxy) WALLET_PROXY_PORT else keys.port, 0),
                customNodeNetwork = network,
                autoSelectNode = prefs.getBoolean(keys.autoSelect, false),
                preferTrustedNode = prefs.getBoolean(keys.preferTrusted, false),
            )
        }

        private fun migrateMode(prefs: SharedPreferences): TransportMode {
            val legacyUseTor = prefs.getBoolean(WALLET_USE_TOR, true)
            val legacyHost = prefs.getString(WALLET_PROXY, "").orEmpty()
            val legacyPort = prefs.getInt(WALLET_PROXY_PORT, -1)
            return if (!legacyUseTor && legacyHost.isNotBlank() && legacyPort in 1..65535) {
                TransportMode.CUSTOM_PROXY
            } else {
                // A legacy "Tor disabled, no proxy" configuration was unusable and
                // failed closed; embed Tor instead of guessing a direct path.
                TransportMode.EMBEDDED_TOR
            }
        }
    }
}

private data class TransportKeys(
    val mode: String,
    val host: String,
    val port: String,
    val network: String,
    val autoSelect: String,
    val preferTrusted: String,
)

private fun transportKeys(profile: WalletProfile): TransportKeys =
    if (profile.isDecoy) {
        TransportKeys(
            mode = PREFS_DECOY_TRANSPORT_MODE,
            host = PREFS_DECOY_TRANSPORT_HOST,
            port = PREFS_DECOY_TRANSPORT_PORT,
            network = PREFS_DECOY_TRANSPORT_NETWORK,
            autoSelect = PREFS_DECOY_NODE_AUTO_SELECT,
            preferTrusted = PREFS_DECOY_NODE_PREFER_TRUSTED,
        )
    } else {
        TransportKeys(
            mode = PREFS_TRANSPORT_MODE,
            host = PREFS_TRANSPORT_HOST,
            port = PREFS_TRANSPORT_PORT,
            network = PREFS_TRANSPORT_NETWORK,
            autoSelect = PREFS_NODE_AUTO_SELECT,
            preferTrusted = PREFS_NODE_PREFER_TRUSTED,
        )
    }

const val PREFS_TRANSPORT_MODE = "networkTransportMode"
const val PREFS_TRANSPORT_HOST = "networkTransportHost"
const val PREFS_TRANSPORT_PORT = "networkTransportPort"
const val PREFS_TRANSPORT_NETWORK = "networkTransportNodeNetwork"
const val PREFS_NODE_AUTO_SELECT = "networkNodeAutoSelect"
const val PREFS_NODE_PREFER_TRUSTED = "networkNodePreferTrusted"
const val PREFS_DECOY_TRANSPORT_MODE = "decoyNetworkTransportMode"
const val PREFS_DECOY_TRANSPORT_HOST = "decoyNetworkTransportHost"
const val PREFS_DECOY_TRANSPORT_PORT = "decoyNetworkTransportPort"
const val PREFS_DECOY_TRANSPORT_NETWORK = "decoyNetworkTransportNodeNetwork"
const val PREFS_DECOY_NODE_AUTO_SELECT = "decoyNetworkNodeAutoSelect"
const val PREFS_DECOY_NODE_PREFER_TRUSTED = "decoyNetworkNodePreferTrusted"

enum class TransportStatus {
    STOPPED,
    READY,
    UNAVAILABLE,
    ERROR,
}

data class TransportState(
    val mode: TransportMode,
    val status: TransportStatus,
    val endpoint: TransportEndpoint? = null,
    val failure: TransportFailure? = null,
    val vpnActive: Boolean = false,
)

/** VPN recovery only updates availability; resuming traffic requires authorization. */
internal fun TransportState.observeVpn(active: Boolean): TransportState =
    if (mode == TransportMode.SYSTEM_VPN && !active) {
        copy(
            status = TransportStatus.UNAVAILABLE,
            endpoint = null,
            failure = TransportFailure.VPN_INACTIVE,
            vpnActive = false,
        )
    } else {
        copy(vpnActive = active)
    }
