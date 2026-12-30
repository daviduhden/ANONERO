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

package dev.uhden.ui.components.qr

import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.ByteMatrix
import com.google.zxing.qrcode.encoder.Encoder
import kotlinx.coroutines.CancellationException

/** Encodes a string into a QR code ByteMatrix. */
interface QrEncoder {
    fun encode(qrData: String): ByteMatrix?
}

/** ZXing encoder with medium error correction and UTF-8 input. */
class ZxingQrEncoder : QrEncoder {
    override fun encode(qrData: String): ByteMatrix? {
        // Bound oversized input before ZXing allocates the character bit stream.
        if (qrData.isEmpty() || qrData.length > 8192) return null
        return try {
            Encoder
                .encode(
                    qrData,
                    ErrorCorrectionLevel.M,
                    mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"),
                ).matrix
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: WriterException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }
}

/** Integer-aligned modules leave at least four white modules on each side. */
internal data class QrGeometry(
    val left: Int,
    val top: Int,
    val cell: Int,
)

internal fun qrGeometry(
    width: Int,
    height: Int,
    modules: Int,
): QrGeometry? {
    if (modules !in 1..177 || width <= 0 || height <= 0) return null
    val cell = minOf(width, height) / (modules + 8)
    if (cell == 0) return null
    val side = modules * cell
    return QrGeometry((width - side) / 2, (height - side) / 2, cell)
}
