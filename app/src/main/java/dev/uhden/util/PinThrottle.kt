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

package dev.uhden.util

import android.content.SharedPreferences
import android.os.SystemClock
import timber.log.Timber
import java.util.IdentityHashMap

/**
 * A rate limit for the lock-screen PIN.
 *
 * The fifth counted attempt starts a 30-second wait before another check. Subsequent
 * attempts add 30 seconds up to five minutes. The caller records the attempt before
 * verifying the PIN and clears the count after successful authentication.
 *
 * Waits use elapsed time since boot, independent of wall-clock adjustments. If the
 * current elapsed time precedes the stored value, restart the wait from the current time.
 */
object PinThrottle {
    private const val ATTEMPTS = "pin_attempts"
    private const val LAST = "pin_last_attempt"
    private const val STEP_MS = 30_000L
    private const val CORRUPT_WAIT_MS = 300_000L

    // Four free attempts plus ten throttled steps equals the maximum five-minute wait.
    private const val CORRUPT_ATTEMPTS = 14

    // If the rebased timestamp could not be committed, keep the gate closed in this
    // process until the deadline even though Android may have updated memory first.
    private val failedRebaseDeadline = IdentityHashMap<SharedPreferences, Long>()

    private fun waitFor(attempts: Int) = (attempts - 4).coerceIn(0, 10) * STEP_MS

    private fun quarantineCorrupt(
        prefs: SharedPreferences,
        now: Long,
    ): Long {
        val repaired =
            try {
                prefs.commitEdit {
                    putInt(ATTEMPTS, CORRUPT_ATTEMPTS)
                    putLong(LAST, now)
                }
            } catch (_: RuntimeException) {
                false
            }
        if (!repaired) failedRebaseDeadline[prefs] = now + CORRUPT_WAIT_MS
        return CORRUPT_WAIT_MS
    }

    private fun readAttempts(prefs: SharedPreferences): Int? =
        try {
            prefs.getInt(ATTEMPTS, 0).takeIf { it >= 0 }
        } catch (_: ClassCastException) {
            null
        }

    private fun readLast(prefs: SharedPreferences): Long? =
        try {
            prefs.getLong(LAST, 0L).takeIf { it >= 0L }
        } catch (_: ClassCastException) {
            null
        }

    // Ms until the next attempt is allowed, 0 if it is allowed now.
    @Synchronized
    fun waitLeft(
        prefs: SharedPreferences,
        now: Long = SystemClock.elapsedRealtime(),
    ): Long {
        failedRebaseDeadline[prefs]?.let { deadline ->
            if (now < deadline) return deadline - now
            failedRebaseDeadline.remove(prefs)
        }
        val attempts = readAttempts(prefs) ?: return quarantineCorrupt(prefs, now)
        var last = readLast(prefs) ?: return quarantineCorrupt(prefs, now)
        // boot clock went backwards: the phone rebooted, so the wait starts over from now
        if (now < last) {
            last = now
            // Keep the gate closed for at least one step if rebasing cannot be saved.
            if (!prefs.commitEdit { putLong(LAST, now) }) {
                val wait = waitFor(attempts).coerceAtLeast(STEP_MS)
                failedRebaseDeadline[prefs] = now + wait
                return wait
            }
        }
        return (last + waitFor(attempts) - now).coerceAtLeast(0)
    }

    // Return zero only after the attempt reaches disk. A failed write aborts PIN verification.
    @Synchronized
    fun tryAttempt(
        prefs: SharedPreferences,
        now: Long = SystemClock.elapsedRealtime(),
    ): Long {
        val left = waitLeft(prefs, now)
        if (left > 0) return left
        val attempts = readAttempts(prefs) ?: return CORRUPT_WAIT_MS
        val last = readLast(prefs) ?: return CORRUPT_WAIT_MS
        if (now < last) return CORRUPT_WAIT_MS
        val nextAttempt = if (attempts >= Int.MAX_VALUE - 1) Int.MAX_VALUE else attempts + 1
        val recorded =
            prefs.commitEdit {
                putInt(ATTEMPTS, nextAttempt)
                putLong(LAST, now)
            }
        check(recorded) { "PIN attempt persistence failed" }
        return 0
    }

    // A failed cleanup must not abort an already authenticated wallet open.
    @Synchronized
    fun reset(prefs: SharedPreferences) {
        failedRebaseDeadline.remove(prefs)
        val cleared =
            prefs.commitEdit {
                remove(ATTEMPTS)
                remove(LAST)
            }
        if (!cleared) {
            Timber.w("PIN throttle reset failed")
        }
    }
}
