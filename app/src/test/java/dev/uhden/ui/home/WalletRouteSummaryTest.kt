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

package dev.uhden.ui.home

import dev.uhden.network.TransportConfig
import dev.uhden.network.TransportMode
import dev.uhden.network.TransportState
import dev.uhden.network.TransportStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class WalletRouteSummaryTest {
    @Test
    fun `invalid saved configuration never shows ready`() {
        val invalid = TransportConfig(mode = TransportMode.ORBOT, proxyHost = "", proxyPort = 0)
        val transport = TransportState(mode = TransportMode.ORBOT, status = TransportStatus.READY)
        assertEquals(TransportStatus.UNAVAILABLE, summaryTransportStatus(invalid, transport))
    }

    @Test
    fun `mismatched applied mode never shows ready`() {
        val saved = TransportConfig()
        val transport = TransportState(mode = TransportMode.ORBOT, status = TransportStatus.READY)
        assertEquals(TransportStatus.UNAVAILABLE, summaryTransportStatus(saved, transport))
    }

    @Test
    fun `valid matching saved configuration reports the transport state`() {
        val saved = TransportConfig()
        val ready = TransportState(mode = TransportMode.EMBEDDED_TOR, status = TransportStatus.READY)
        assertEquals(TransportStatus.READY, summaryTransportStatus(saved, ready))
        val error = TransportState(mode = TransportMode.EMBEDDED_TOR, status = TransportStatus.ERROR)
        assertEquals(TransportStatus.ERROR, summaryTransportStatus(saved, error))
    }
}
