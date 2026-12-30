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

package dev.uhden.util

import android.content.SharedPreferences
import dev.uhden.testutil.FakeSharedPreferences
import dev.uhden.ui.theme.ThemeMode
import dev.uhden.ui.theme.ThemeStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocaleAndStealthPersistenceTest {
    @Test
    fun `language preference falls back to system for absent unknown or corrupt values`() {
        val empty = FakeSharedPreferences()
        assertEquals(AppLanguage.SYSTEM, LocaleController.load(empty.prefs))
        for (language in AppLanguage.entries) {
            val store = FakeSharedPreferences(mapOf(LocaleController.PREFS_LANGUAGE to language.tag))
            assertEquals(language, LocaleController.load(store.prefs))
        }
        val unknown =
            FakeSharedPreferences(mapOf(LocaleController.PREFS_LANGUAGE to "xx-YY"))
        val corrupt =
            FakeSharedPreferences(mapOf(LocaleController.PREFS_LANGUAGE to 7))
        assertEquals(AppLanguage.SYSTEM, LocaleController.load(unknown.prefs))
        assertEquals(AppLanguage.SYSTEM, LocaleController.load(corrupt.prefs))
        assertEquals(listOf("", "en", "es-ES", "ru-RU", "zh-Hans"), AppLanguage.entries.map { it.tag })
    }

    @Test
    fun `language change restores a missing or previously selected locale on failure`() {
        val store = FakeSharedPreferences()
        store.failNextCommit()
        assertFalse(LocaleController.saveLanguage(store.prefs, AppLanguage.RUSSIAN))
        assertFalse(store.prefs.contains(LocaleController.PREFS_LANGUAGE))
        assertTrue(LocaleController.saveLanguage(store.prefs, AppLanguage.SPANISH))
        store.failNextCommit()
        assertFalse(LocaleController.saveLanguage(store.prefs, AppLanguage.SYSTEM))
        assertEquals(AppLanguage.SPANISH, LocaleController.load(store.prefs))
    }

    @Test
    fun `stealth defaults fail closed and successful writes update state`() {
        val store = FakeSharedPreferences()
        assertFalse(StealthMode.isEnabled(store.prefs))
        assertTrue(StealthMode.autoLock(store.prefs))
        assertTrue(StealthMode.setEnabled(store.prefs, true))
        assertTrue(StealthMode.enabled.value)
        assertTrue(StealthMode.isEnabled(store.prefs))
        assertTrue(StealthMode.setAutoLock(store.prefs, false))
        assertFalse(StealthMode.autoLock(store.prefs))

        assertTrue(StealthMode.setEnabled(store.prefs, false))
        StealthMode.load(store.prefs)
        assertFalse(StealthMode.enabled.value)
        assertTrue(StealthMode.setEnabled(store.prefs, true))
    }

    @Test
    fun `corrupt stealth values stay enabled when reading`() {
        val corrupt =
            FakeSharedPreferences(
                mapOf(
                    PREFS_STEALTH_MODE to "false",
                    PREFS_STEALTH_AUTO_LOCK to 0,
                ),
            )
        assertTrue(StealthMode.isEnabled(corrupt.prefs))
        assertTrue(StealthMode.autoLock(corrupt.prefs))
    }

    @Test
    fun `failed disable preserves redaction and auto lock through reload`() {
        val store = FakeSharedPreferences()
        assertTrue(StealthMode.setEnabled(store.prefs, true))
        assertTrue(StealthMode.setAutoLock(store.prefs, true))
        store.failNextCommit()
        assertFalse(StealthMode.setEnabled(store.prefs, false))
        store.failNextCommit()
        assertFalse(StealthMode.setAutoLock(store.prefs, false))
        assertEquals(true, store.rawValue(PREFS_STEALTH_MODE))
        assertEquals(true, store.rawValue(PREFS_STEALTH_AUTO_LOCK))
        StealthMode.load(store.prefs)
        assertTrue(StealthMode.enabled.value)
        assertTrue(StealthMode.autoLockEnabled.value)
    }

    @Test
    fun `observers never see an unconfirmed privacy downgrade during commit`() {
        val store = FakeSharedPreferences()
        assertTrue(StealthMode.setEnabled(store.prefs, true))
        assertTrue(StealthMode.setAutoLock(store.prefs, true))
        val reads = mutableListOf<Boolean>()
        val listener =
            SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
                when (key) {
                    PREFS_STEALTH_MODE -> reads.add(StealthMode.isEnabled(prefs))
                    PREFS_STEALTH_AUTO_LOCK -> reads.add(StealthMode.autoLock(prefs))
                }
            }
        store.prefs.registerOnSharedPreferenceChangeListener(listener)
        assertTrue(StealthMode.setEnabled(store.prefs, false))
        assertTrue(StealthMode.setAutoLock(store.prefs, false))
        store.prefs.unregisterOnSharedPreferenceChangeListener(listener)
        assertEquals(listOf(true, true), reads)
        assertFalse(StealthMode.isEnabled(store.prefs))
        assertFalse(StealthMode.autoLock(store.prefs))
    }

    @Test
    fun `failed privacy repair stays guarded until a successful retry`() {
        val store = FakeSharedPreferences()
        store.failCommits(2)
        assertFalse(StealthMode.setEnabled(store.prefs, true))
        store.failCommits(2)
        assertFalse(StealthMode.setAutoLock(store.prefs, false))
        // Simulate storage still returning the previous, less private value.
        store.putRaw(PREFS_STEALTH_MODE, false)
        store.putRaw(PREFS_STEALTH_AUTO_LOCK, false)
        StealthMode.load(store.prefs)
        assertTrue(StealthMode.enabled.value)
        assertTrue(StealthMode.autoLockEnabled.value)
        assertTrue(StealthMode.setEnabled(store.prefs, false))
        assertTrue(StealthMode.setAutoLock(store.prefs, false))
        assertFalse(StealthMode.enabled.value)
        assertFalse(StealthMode.autoLockEnabled.value)
    }

    @Test
    fun `theme preference defaults to dark and rolls back failed commits`() {
        assertEquals(ThemeMode.DARK, ThemeMode.fromStored(null))
        assertEquals(ThemeMode.DARK, ThemeMode.fromStored(""))
        assertEquals(ThemeMode.DARK, ThemeMode.fromStored("dark"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromStored("LIGHT"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored("SYSTEM"))
        assertEquals(ThemeMode.OLED, ThemeMode.fromStored("OLED"))

        val store = FakeSharedPreferences(mapOf(PREFS_THEME_MODE to "LIGHT"))
        ThemeStore.load(store.prefs)
        assertEquals(ThemeMode.LIGHT, ThemeStore.mode.value)
        assertTrue(ThemeStore.set(store.prefs, ThemeMode.OLED))
        ThemeStore.load(store.prefs)
        assertEquals(ThemeMode.OLED, ThemeStore.mode.value)
        assertEquals("OLED", store.rawValue(PREFS_THEME_MODE))

        store.failNextCommit()
        val previous = ThemeStore.mode.value
        assertFalse(ThemeStore.set(store.prefs, ThemeMode.DARK))
        assertEquals(previous, ThemeStore.mode.value)
        ThemeStore.load(store.prefs)
        assertEquals(ThemeMode.OLED, ThemeStore.mode.value)
        ThemeStore.set(FakeSharedPreferences().prefs, ThemeMode.SYSTEM)
        assertEquals(ThemeMode.SYSTEM, ThemeStore.mode.value)
        ThemeStore.load(FakeSharedPreferences().prefs)
        assertEquals(ThemeMode.DARK, ThemeStore.mode.value)
    }
}
