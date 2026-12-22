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

package dev.uhden

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.uhden.store.AnonLog
import dev.uhden.store.LogRepository
import dev.uhden.util.PREFS_STEALTH_MODE
import dev.uhden.util.StealthMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiagnosticIsolationTest {
    @Test
    fun staleSessionWriteAndStealthWriteAreRejected() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val prefs = context.getSharedPreferences(AnonConfig.PREFS, Context.MODE_PRIVATE)
            val originalStealth = prefs.getBoolean(PREFS_STEALTH_MODE, false)
            val repository = LogRepository(context)
            val event = AnonLog(123456L, "synthetic-wallet", "Node connection failed", 5)
            try {
                prefs.edit().putBoolean(PREFS_STEALTH_MODE, false).commit()
                repository.clear()
                // Simulate a write that obtained its session token before the clear.
                val staleGeneration = repository.generation
                repository.clear()
                repository.addItem(event, staleGeneration)
                assertEquals(emptyList<AnonLog>(), repository.logFlow.first())
                repository.addItem(event)
                assertEquals(1, repository.logFlow.first().size)
                val generation = repository.generation
                val first = repository.export(generation) { "first snapshot" }
                val second = repository.export(generation) { "second snapshot" }
                assertNotEquals(first, second)
                assertEquals("first snapshot", first.readText())
                repository.clear()
                assertFalse(repository.canShare(generation))
                assertFalse(first.exists())
                assertFalse(second.exists())
                prefs.edit().putBoolean(PREFS_STEALTH_MODE, true).commit()
                repository.addItem(event)
                assertFalse(repository.canShare(repository.generation))
                assertEquals(emptyList<AnonLog>(), repository.logFlow.first())
            } finally {
                repository.clear()
                prefs.edit().putBoolean(PREFS_STEALTH_MODE, originalStealth).commit()
            }
        }

    @Test
    fun corruptStealthPreferenceKeepsRedactionEnabled() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("stealth-corrupt-preference-fixture", Context.MODE_PRIVATE)
        try {
            assertTrue(prefs.edit().putString(PREFS_STEALTH_MODE, "false").commit())
            assertTrue(StealthMode.isEnabled(prefs))
            assertTrue(StealthMode.autoLock(prefs))
        } finally {
            context.deleteSharedPreferences("stealth-corrupt-preference-fixture")
        }
    }
}
