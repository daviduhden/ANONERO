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

package io.anonero.ui.components.qr

import com.google.zxing.qrcode.decoder.Decoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
