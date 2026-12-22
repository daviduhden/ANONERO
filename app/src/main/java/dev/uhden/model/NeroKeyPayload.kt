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

import dev.uhden.AnonConfig
import dev.uhden.util.MAX_RESTORE_HEIGHT
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * View-only key material exchanged from ANON to NERO.
 *
 * The exported public address and private view key let the recipient scan for incoming
 * transfers. The payload carries no spend key or key images. Keep it out of logs and
 * plaintext files. The JSON field names and [version] are part of the export format.
 */
@Serializable
class NeroKeyPayload(
    val primaryAddress: String,
    val privateViewKey: String,
    val restoreHeight: Long,
    val version: Int,
) {
    companion object {
        fun fromWallet(wallet: Wallet): NeroKeyPayload {
            val primaryAddress = wallet.getAddress(0)
            val privateViewKey = wallet.getSecretViewKey()
            val restoreHeight = wallet.getRestoreHeight()
            val version = AnonConfig.NERO_KEY_PAYLOAD_VERSION
            return NeroKeyPayload(
                primaryAddress,
                privateViewKey,
                restoreHeight,
                version,
            )
        }
    }
}

/** Single codec/validation contract for ANON-to-NERO view-key QR payloads. */
object NeroKeyPayloadCodec {
    private const val BASE58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private const val VIEW_KEY_LENGTH = 64
    private const val MIN_ADDRESS_LENGTH = 40
    private const val MAX_ADDRESS_LENGTH = 128

    fun encode(payload: NeroKeyPayload): String {
        require(validate(payload)) { "Invalid view-only payload" }
        return Json.encodeToString(payload)
    }

    fun decode(
        raw: String,
        expectedVersion: Int = AnonConfig.NERO_KEY_PAYLOAD_VERSION,
        maxRestoreHeight: Long = MAX_RESTORE_HEIGHT,
    ): NeroKeyPayload? =
        try {
            Json
                .decodeFromString<NeroKeyPayload>(raw)
                .takeIf { validate(it, expectedVersion, maxRestoreHeight) }
        } catch (_: IllegalArgumentException) {
            null
        }

    fun validate(
        payload: NeroKeyPayload,
        expectedVersion: Int = AnonConfig.NERO_KEY_PAYLOAD_VERSION,
        maxRestoreHeight: Long = MAX_RESTORE_HEIGHT,
    ): Boolean =
        payload.version == expectedVersion &&
            payload.restoreHeight in 0..maxRestoreHeight &&
            isValidAddressSyntax(payload.primaryAddress) &&
            isValidPrivateViewKey(payload.privateViewKey)

    internal fun isValidAddressSyntax(value: String): Boolean =
        value.length in MIN_ADDRESS_LENGTH..MAX_ADDRESS_LENGTH &&
            value.all { it in BASE58 }

    internal fun isValidPrivateViewKey(value: String): Boolean =
        value.length == VIEW_KEY_LENGTH &&
            value.any { it != '0' } &&
            value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
}
