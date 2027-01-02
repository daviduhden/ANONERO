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

/** Once any part of the window is obscured, require a fresh, unobscured gesture. */
internal class WindowTouchGuard {
    enum class Action { DELIVER, CONSUME, CANCEL }

    private var active = false

    fun onEvent(
        action: Int,
        flags: Int,
    ): Action {
        val obscured = flags and (MotionEvent.FLAG_WINDOW_IS_OBSCURED or MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0
        if (obscured) {
            val cancel = active
            active = false
            return if (cancel) Action.CANCEL else Action.CONSUME
        }
        if (action == MotionEvent.ACTION_DOWN) active = true
        if (!active) return Action.CONSUME
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) active = false
        return Action.DELIVER
    }
}
