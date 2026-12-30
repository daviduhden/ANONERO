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
 */

package dev.uhden.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Use Android fallback fonts for prose across all four locales. Keep the
// bundled mono face for numeric displays and explicit identifiers.
val Typography =
    Typography(
        displayLarge = TextStyle(fontFamily = robotoMonoFamily, fontSize = 40.sp, lineHeight = 48.sp),
        displayMedium = TextStyle(fontFamily = robotoMonoFamily, fontSize = 36.sp, lineHeight = 44.sp),
        displaySmall = TextStyle(fontFamily = robotoMonoFamily, fontSize = 32.sp, lineHeight = 40.sp),
        headlineLarge = TextStyle(fontFamily = robotoMonoFamily, fontSize = 30.sp, lineHeight = 38.sp),
        headlineMedium = TextStyle(fontFamily = robotoMonoFamily, fontSize = 24.sp, lineHeight = 32.sp),
        headlineSmall = TextStyle(fontFamily = robotoMonoFamily, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
        titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
        titleMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp),
        titleSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp),
        labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
        labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp),
    )

/** Shared numeric and identifier text roles. */
object WalletType {
    @Composable
    fun amount(style: TextStyle = MaterialTheme.typography.bodyLarge): TextStyle =
        style.copy(fontFamily = robotoMonoFamily, fontFeatureSettings = "tnum")

    @Composable
    fun identifier(style: TextStyle = MaterialTheme.typography.bodySmall): TextStyle = style.copy(fontFamily = robotoMonoFamily)

    @Composable
    fun numeric(style: TextStyle = MaterialTheme.typography.bodyMedium): TextStyle =
        style.copy(fontFamily = robotoMonoFamily, fontFeatureSettings = "tnum")
}
