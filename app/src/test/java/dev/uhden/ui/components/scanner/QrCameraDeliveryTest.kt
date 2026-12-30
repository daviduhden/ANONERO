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

package dev.uhden.ui.components.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class QrCameraDeliveryTest {
    @Test
    fun `delivers a scan result before dismissing the open scanner`() {
        var open = true
        var received: String? = null
        deliverScanResult(
            deliver = { if (open) received = "payload" },
            dismiss = { open = false },
        )
        assertEquals("payload", received)
        assertFalse(open)
    }

    @Test
    fun `dismisses the scanner when result delivery fails`() {
        var open = true
        assertThrows(IllegalStateException::class.java) {
            deliverScanResult(
                deliver = { error("delivery failed") },
                dismiss = { open = false },
            )
        }
        assertFalse(open)
    }
}
