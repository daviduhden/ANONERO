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

import android.view.MotionEvent
import dev.uhden.ui.WindowTouchGuard.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class WindowTouchGuardTest {
    private val obscured = listOf(MotionEvent.FLAG_WINDOW_IS_OBSCURED, MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED)

    @Test
    fun coveredPressCannotBeCompletedAfterTheOverlayDisappears() {
        for (flag in obscured) {
            val guard = WindowTouchGuard()
            assertEquals(Action.CONSUME, guard.onEvent(MotionEvent.ACTION_DOWN, flag))
            assertEquals(Action.CONSUME, guard.onEvent(MotionEvent.ACTION_MOVE, 0))
            assertEquals(Action.CONSUME, guard.onEvent(MotionEvent.ACTION_UP, 0))
            assertEquals(Action.DELIVER, guard.onEvent(MotionEvent.ACTION_DOWN, 0))
            assertEquals(Action.DELIVER, guard.onEvent(MotionEvent.ACTION_UP, 0))
        }
    }

    @Test
    fun obscuredMoveOrReleaseCancelsTheOriginalPressOnlyOnce() {
        for (flag in obscured) {
            for (action in listOf(MotionEvent.ACTION_MOVE, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_UP)) {
                val guard = WindowTouchGuard()
                assertEquals(Action.DELIVER, guard.onEvent(MotionEvent.ACTION_DOWN, 0))
                assertEquals(Action.CANCEL, guard.onEvent(action, flag))
                assertEquals(Action.CONSUME, guard.onEvent(MotionEvent.ACTION_MOVE, flag))
                assertEquals(Action.CONSUME, guard.onEvent(MotionEvent.ACTION_UP, 0))
            }
        }
    }

    @Test
    fun unoccludedMovementAndCancellationReachTheWallet() {
        val guard = WindowTouchGuard()
        assertEquals(Action.DELIVER, guard.onEvent(MotionEvent.ACTION_DOWN, 0))
        assertEquals(Action.DELIVER, guard.onEvent(MotionEvent.ACTION_MOVE, 0))
        assertEquals(Action.DELIVER, guard.onEvent(MotionEvent.ACTION_CANCEL, 0))
        assertEquals(Action.CONSUME, guard.onEvent(MotionEvent.ACTION_UP, 0))
    }
}
