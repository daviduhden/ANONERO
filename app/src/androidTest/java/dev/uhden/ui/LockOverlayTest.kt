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

package dev.uhden.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.uhden.ui.onboard.LEGACY_PIN_MIN
import dev.uhden.ui.onboard.PinEntry
import dev.uhden.ui.onboard.PinPad
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LockOverlayTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun movedTouchReachesPinKeypadAndGapsDoNotReachCoveredContent() {
        val entry = PinEntry(LEGACY_PIN_MIN)
        var coveredClicks = 0
        compose.setContent {
            MaterialTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.fillMaxSize().clickable { coveredClicks++ })
                    LockOverlay(modifier = Modifier.fillMaxSize()) {
                        PinPad(
                            entry = entry,
                            title = "Unlock",
                            error = null,
                            onConfirm = {},
                            onEdit = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }

        // A touch in a gap between controls must not pass through the guard to the content
        // underneath, even when the finger moves before lifting.
        compose.onRoot().performTouchInput {
            down(Offset(4f, 4f))
            advanceEventTime(16)
            moveBy(Offset(1f, 1f))
            up()
        }
        compose.runOnIdle { assertEquals(0, coveredClicks) }

        // A real tap includes small movement. Consuming that move on an ancestor of the
        // keypad would cancel the descendant click, leaving the visible lock screen frozen.
        compose.onNodeWithText("1").performTouchInput {
            down(center)
            advanceEventTime(16)
            moveBy(Offset(1f, 1f))
            up()
        }
        compose.runOnIdle { assertEquals(1, entry.size) }
    }

    @Test
    fun pointerGuardBlocksGapsWithoutUnlockPointerTarget() {
        var coveredClicks = 0
        compose.setContent {
            MaterialTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.fillMaxSize().clickable { coveredClicks++ })
                    LockOverlay(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        compose.onRoot().performTouchInput {
            down(Offset(4f, 4f))
            advanceEventTime(16)
            moveBy(Offset(1f, 1f))
            up()
        }
        compose.runOnIdle { assertEquals(0, coveredClicks) }
    }
}
