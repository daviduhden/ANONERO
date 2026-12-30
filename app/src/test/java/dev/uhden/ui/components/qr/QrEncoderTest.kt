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

package dev.uhden.ui.components.qr

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.Decoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrEncoderTest {
    private val encoder = ZxingQrEncoder()

    @Test
    fun roundTripSyntheticPayloads() {
        for (text in listOf("QR-123", "España 中文 Москва", "ur:example/".repeat(32))) {
            val matrix = checkNotNull(encoder.encode(text))
            val bits = Array(matrix.height) { y -> BooleanArray(matrix.width) { x -> matrix.get(x, y).toInt() == 1 } }
            val decoded = Decoder().decode(bits)
            assertEquals(text, decoded.text)
            assertEquals("M", decoded.getECLevel())
        }
    }

    @Test
    fun oversizedPayloadDoesNotReusePreviousMatrix() {
        checkNotNull(encoder.encode("small"))
        assertNull(encoder.encode("a".repeat(4096)))
    }

    @Test
    fun rejectsEmptyAndOversizedInputs() {
        assertNull(encoder.encode(""))
        assertNull(encoder.encode("1".repeat(8193)))
    }

    @Test
    fun refusesClippedOrInvalidMatrices() {
        assertNull(qrGeometry(28, 29, 21))
        assertNull(qrGeometry(29, 28, 21))
        assertNull(qrGeometry(300, 300, 0))
        assertNull(qrGeometry(300, 300, 178))
        assertEquals(QrGeometry(4, 4, 1), qrGeometry(29, 29, 21))
    }

    @Test
    fun blackModulesWithFourCellQuietZoneDecodeInWideAndTallBounds() {
        val text = "monero:SyntheticRecipient?tx_amount=0.000000000001"
        val matrix = checkNotNull(encoder.encode(text))
        for ((width, height) in listOf(291 to 291, 287 to 409, 417 to 271)) {
            val (left, top, cell) = checkNotNull(qrGeometry(width, height, matrix.width))
            assertTrue(left >= 4 * cell && top >= 4 * cell)
            assertTrue(width - left - cell * matrix.width >= 4 * cell)
            assertTrue(height - top - cell * matrix.height >= 4 * cell)
            val pixels = IntArray(width * height) { 0xFFFFFF }
            for (y in 0 until matrix.height * cell) {
                for (x in 0 until matrix.width * cell) {
                    if (matrix.get(x / cell, y / cell).toInt() == 1) {
                        pixels[(top + y) * width + left + x] = 0
                    }
                }
            }
            val image = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(width, height, pixels)))
            assertEquals(text, QRCodeReader().decode(image).text)
        }
    }
}
