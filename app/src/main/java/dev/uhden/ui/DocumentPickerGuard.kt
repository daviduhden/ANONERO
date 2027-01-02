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

import androidx.lifecycle.ViewModel

internal const val PICKER_GRACE_MS = 30_000L

/** Retain only the request and its monotonic start across a live activity recreation. */
internal class DocumentPickerGuard : ViewModel() {
    private var request: Int? = null
    private var startedAt: Long? = null

    val waiting: Boolean get() = startedAt != null

    fun begin(
        requestCode: Int,
        now: Long,
    ): Boolean {
        if (request != null) return false
        request = requestCode
        startedAt = now
        return true
    }

    fun remainingMillis(now: Long): Long? {
        val start = startedAt ?: return null
        val elapsed = now - start
        return if (elapsed in 0L until PICKER_GRACE_MS) PICKER_GRACE_MS - elapsed else 0L
    }

    /** Keep the request number until Android delivers its result, even after locking. */
    fun expire(): Boolean {
        if (!waiting) return false
        startedAt = null
        return true
    }

    /** Return true if this result belongs to an expired picker and must be discarded. */
    fun finish(requestCode: Int): Boolean {
        if (requestCode != request) return false
        val discard = !waiting
        request = null
        startedAt = null
        return discard
    }
}
