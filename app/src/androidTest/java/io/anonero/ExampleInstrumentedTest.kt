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

package io.anonero

import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.anonero.util.StealthMode
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {
    @Test
    fun productIdentityIsIndependentOfLocale() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val expected = if (BuildConfig.VIEW_ONLY) "NERO" else "ANON"
        assertEquals("dev.uhden.${expected.lowercase()}.debug", app.packageName)
        assertEquals(expected, app.applicationInfo.loadLabel(app.packageManager).toString())
        for (tag in listOf("en-US", "es-ES", "ru-RU", "zh-Hans")) {
            val config = Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
            val localized = app.createConfigurationContext(config)
            assertEquals(expected, localized.getString(app.applicationInfo.labelRes))
            assertEquals(expected, localized.getString(R.string.app_name))
            assertEquals(expected, StealthMode.notificationTitle(localized, false))
            assertEquals(localized.getString(R.string.private_service_title), StealthMode.notificationTitle(localized, true))
        }
    }
}
