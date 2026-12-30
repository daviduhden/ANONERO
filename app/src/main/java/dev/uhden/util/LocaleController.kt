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

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import dev.uhden.AnonConfig
import dev.uhden.R
import kotlinx.coroutines.CancellationException
import java.util.Locale

/*
 * Per-application language selection.
 *
 * API 33+ uses the platform `LocaleManager`, which persists the choice and lets Android
 * recreate the app configuration. API 29–32 use a configuration-context wrapper plus an
 * in-process resource update, because the per-app locale API does not exist there.
 *
 * `SYSTEM` is the default and falls back to the device locale. A language change only
 * recreates the activity; it must not close the wallet, stop Tor or kill the process.
 */
enum class AppLanguage(
    val tag: String,
    @StringRes val labelRes: Int,
) {
    SYSTEM("", R.string.language_system),
    ENGLISH("en", R.string.language_english),
    SPANISH("es-ES", R.string.language_spanish),
    RUSSIAN("ru-RU", R.string.language_russian),
    CHINESE_SIMPLIFIED("zh-Hans", R.string.language_chinese),
}

object LocaleController {
    const val PREFS_LANGUAGE = "appLanguage"

    fun load(prefs: SharedPreferences): AppLanguage {
        val tag = prefs.safeString(PREFS_LANGUAGE, "").orEmpty()
        return AppLanguage.entries.firstOrNull { it.tag == tag } ?: AppLanguage.SYSTEM
    }

    /*
     * Applies the saved language during Application.onCreate. On API 33+ this also
     * reconciles a preference migrated from an older build with LocaleManager.
     */
    fun applySaved(context: Context) {
        val prefs = context.getSharedPreferences(AnonConfig.PREFS, Context.MODE_PRIVATE)
        apply(context, load(prefs))
    }

    /** Run on IO before requesting a configuration change on the main thread. */
    @Synchronized
    internal fun saveLanguage(
        prefs: SharedPreferences,
        language: AppLanguage,
    ): Boolean {
        val previous = prefs.safeString(PREFS_LANGUAGE, null)
        if (saveTag(prefs, language.tag)) return true
        // A failed commit can still replace the locale used by the next Activity.
        saveTag(prefs, previous)
        return false
    }

    private fun saveTag(
        prefs: SharedPreferences,
        tag: String?,
    ): Boolean =
        try {
            prefs.commitEdit {
                if (tag == null) remove(PREFS_LANGUAGE) else putString(PREFS_LANGUAGE, tag)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            false
        }

    internal fun applyLanguage(
        activity: Activity,
        language: AppLanguage,
    ) {
        apply(activity, language)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            activity.recreate()
        }
    }

    private fun apply(
        context: Context,
        language: AppLanguage,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val manager = context.getSystemService(LocaleManager::class.java) ?: return
            val wanted =
                if (language.tag.isEmpty()) {
                    LocaleList.getEmptyLocaleList()
                } else {
                    LocaleList.forLanguageTags(language.tag)
                }
            if (manager.applicationLocales != wanted) {
                manager.applicationLocales = wanted
            }
            return
        }

        val locale = localeFor(context, language)
        Locale.setDefault(locale)
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(locale)
        configuration.setLocales(LocaleList(locale))
        @Suppress("DEPRECATION")
        context.resources.updateConfiguration(configuration, context.resources.displayMetrics)
        // The foreground service resolves notification strings from the application
        // context, which may not share the activity's Resources instance on API 29–32.
        val app = context.applicationContext
        if (app != null && app !== context) {
            val appConfiguration = Configuration(app.resources.configuration)
            appConfiguration.setLocale(locale)
            appConfiguration.setLocales(LocaleList(locale))
            @Suppress("DEPRECATION")
            app.resources.updateConfiguration(
                appConfiguration,
                app.resources.displayMetrics,
            )
        }
    }

    /*
     * Wraps an Activity base context on API 29–32. On newer releases the platform has
     * already applied the per-app locale before this runs.
     */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val prefs = base.getSharedPreferences(AnonConfig.PREFS, Context.MODE_PRIVATE)
        val language = load(prefs)
        if (language == AppLanguage.SYSTEM) return base
        val configuration = Configuration(base.resources.configuration)
        configuration.setLocale(localeFor(base, language))
        configuration.setLocales(LocaleList(localeFor(base, language)))
        return base.createConfigurationContext(configuration)
    }

    private fun localeFor(
        context: Context,
        language: AppLanguage,
    ): Locale =
        if (language == AppLanguage.SYSTEM) {
            // Resources.getSystem() is not affected by our in-process override.
            Resources
                .getSystem()
                .configuration.locales
                .get(0)
        } else {
            Locale.forLanguageTag(language.tag)
        }
}
