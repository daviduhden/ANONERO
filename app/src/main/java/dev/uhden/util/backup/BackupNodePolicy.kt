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
import dev.uhden.network.NodeSelectionPolicy

/**
 * Validation for node records imported from a backup.
 *
 * A backup is untrusted input: it can contain a host with a scheme, credentials, a path,
 * whitespace, or a port outside the TCP range. Persisting such a value would later reach
 * wallet2 as a daemon address. Invalid records are dropped instead of becoming the active
 * node; a valid wallet restore does not need a node to succeed.
 */
internal object BackupNodePolicy {
    private val DNS_OR_IPV4 = Regex("^[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?$")

    /** Returns a normalized host without brackets, or null when the value is unsafe. */
    fun normalizeHost(host: String?): String? {
        val trimmed = host?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > 253) return null
        if (trimmed.contains("://") || trimmed.contains('/') || trimmed.contains('@')) return null
        if (trimmed.any { it.isWhitespace() }) return null

        val unbracketed =
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                trimmed.substring(1, trimmed.length - 1)
            } else {
                trimmed
            }
        if (unbracketed.isEmpty() || unbracketed.endsWith(".")) return null
        // Use the same strict authority rules as live node selection: no zones, loose
        // numeric lookalikes, credentials or malformed IPv6. No DNS lookup is performed.
        if (!NodeSelectionPolicy.validHost(unbracketed)) return null
        return if (':' in unbracketed) {
            if (unbracketed.count { it == ':' } < 2) return null
            unbracketed
        } else {
            unbracketed.takeIf { DNS_OR_IPV4.matches(it) }
        }
    }

    fun normalizePort(port: Int): Int? = port.takeIf { it in 1..65535 }

    /**
     * Parses legacy NodeBackup network metadata in either the persisted display spelling
     * (`mainnet`) or the historical backup spelling (`NetworkType_Mainnet`). Blank,
     * unknown or wrong values return null and are not imported as candidates.
     */
    fun parseNetworkType(raw: String?): NetworkType? =
        NetworkType.entries.firstOrNull { it.name == raw || it.toString() == raw }
}
