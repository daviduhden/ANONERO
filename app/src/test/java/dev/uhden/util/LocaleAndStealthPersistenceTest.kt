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
    fun `failed stealth commit leaves the published flag unchanged`() {
        val store = FakeSharedPreferences()
        assertTrue(StealthMode.setEnabled(store.prefs, true))
        assertTrue(StealthMode.enabled.value)
        store.failNextCommit()
        assertFalse(StealthMode.setEnabled(store.prefs, false))
        assertTrue(StealthMode.enabled.value)
        StealthMode.load(store.prefs)
        assertFalse(StealthMode.enabled.value)
    }

    @Test
    fun `theme preference defaults to dark and rolls back failed commits`() {
        assertEquals(ThemeMode.DARK, ThemeMode.fromStored(null))
        assertEquals(ThemeMode.DARK, ThemeMode.fromStored(""))
        assertEquals(ThemeMode.DARK, ThemeMode.fromStored("dark"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromStored("LIGHT"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored("SYSTEM"))

        val store = FakeSharedPreferences(mapOf(PREFS_THEME_MODE to "LIGHT"))
        ThemeStore.load(store.prefs)
        assertEquals(ThemeMode.LIGHT, ThemeStore.mode.value)
        ThemeStore.set(store.prefs, ThemeMode.SYSTEM)
        assertEquals(ThemeMode.SYSTEM, ThemeStore.mode.value)
        assertEquals("SYSTEM", store.rawValue(PREFS_THEME_MODE))

        store.failNextCommit()
        val previous = ThemeStore.mode.value
        ThemeStore.set(store.prefs, ThemeMode.DARK)
        assertEquals(previous, ThemeStore.mode.value)
        ThemeStore.load(store.prefs)
        assertEquals(ThemeMode.DARK, ThemeStore.mode.value)
        ThemeStore.set(FakeSharedPreferences().prefs, ThemeMode.SYSTEM)
        assertEquals(ThemeMode.SYSTEM, ThemeStore.mode.value)
        ThemeStore.load(FakeSharedPreferences().prefs)
        assertEquals(ThemeMode.DARK, ThemeStore.mode.value)
    }
}
