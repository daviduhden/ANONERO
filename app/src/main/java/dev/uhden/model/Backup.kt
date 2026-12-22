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

import dev.uhden.model.node.Node
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonPrimitive

object VersionAsIntSerializer : KSerializer<Int> {
    private val versionPattern = Regex("([0-9]+)(?:[.]0+)?")

    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("Version", PrimitiveKind.INT)

    override fun deserialize(decoder: Decoder): Int {
        val jsonPrimitive =
            decoder as? kotlinx.serialization.json.JsonDecoder
                ?: throw SerializationException("Backup version requires JSON")

        val element = jsonPrimitive.decodeJsonElement()
        // Older writers may encode the version as "3.0". An unrecognised encoding must
        // fail the restore instead of silently becoming version 0 and selecting the
        // legacy PIN key for a passphrase-keyed backup.
        val text =
            (element as? JsonPrimitive)?.content
                ?: throw SerializationException("Expected a backup version")
        return versionPattern
            .matchEntire(text)
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull()
            ?: throw SerializationException("Unsupported backup version encoding")
    }

    override fun serialize(
        encoder: Encoder,
        value: Int,
    ) {
        encoder.encodeInt(value) // always write as int
    }
}

/**
 * JSON metadata inside the decrypted backup archive. Version 2 uses PIN-keyed wallet
 * files and version 3 uses passphrase-keyed files. The file header independently
 * selects the decryption scheme before this metadata is read. Version 4 separates
 * the archive password from the wallet credential. Its mandatory, non-default
 * copy type also ensures older strict JSON readers reject the new contract.
 */
@Serializable
data class BackupPayload(
    val backup: Backup,
    @Serializable(with = VersionAsIntSerializer::class)
    val version: Int,
    val pinKeyedCopy: Boolean? = null,
    val legacySeedVerifier: String? = null,
) {
    val needsOriginalPin: Boolean get() = pinKeyedCopy ?: (version < 3)

    fun validateCredentials(authenticated: Boolean) {
        when (version) {
            1 -> {
                require(!authenticated && pinKeyedCopy == null && legacySeedVerifier == null)
            }

            in 2..3 -> {
                require(authenticated && pinKeyedCopy == null && legacySeedVerifier == null)
            }

            4 -> {
                require(authenticated && pinKeyedCopy != null)
                require(if (pinKeyedCopy) !legacySeedVerifier.isNullOrEmpty() else legacySeedVerifier == null)
            }

            else -> {
                throw SerializationException("Unsupported backup version")
            }
        }
    }
}

@Serializable
data class NodeBackup(
    val host: String,
    val isOnion: Boolean,
    val networkType: String,
    val password: String,
    val rpcPort: Int,
    val username: String,
)

@Serializable
data class Backup(
    val meta: BackupMeta,
    val node: NodeBackup,
    val nodes: List<Node> = emptyList(),
    val wallet: WalletBackup,
)

@Serializable
data class BackupMeta(
    val network: String,
    val timestamp: Long,
)

/**
 * Wallet data and secret material inside an encrypted backup.
 *
 * [seed] is the recovery mnemonic and is plaintext inside the encrypted envelope. Never log
 * this object or write it outside the encrypted archive. The `neroPayload` is present only
 * when the backup came from a view-only wallet.
 */
@Serializable
data class WalletBackup(
    val address: String,
    val balanceAll: Long,
    val isSynchronized: Boolean,
    val isWatchOnly: Boolean,
    val numAccounts: Int,
    val numSubaddresses: Int,
    val restoreHeight: Long?,
    val primaryAddress: String = "",
    val seed: String?,
    val neroPayload: NeroKeyPayload? = null,
)
