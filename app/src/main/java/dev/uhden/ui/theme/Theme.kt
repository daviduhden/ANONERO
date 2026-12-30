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

package dev.uhden.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import dev.uhden.R

private val LightColorScheme =
    lightColorScheme(
        primary = DarkOrange,
        onPrimary = White,
        primaryContainer = PrimaryContainerLight,
        onPrimaryContainer = OnPrimaryContainerLight,
        secondary = Gray,
        onSecondary = White,
        secondaryContainer = Color(0xFFE7E7E7),
        onSecondaryContainer = Black,
        tertiary = Color(0xFF7A4B00),
        onTertiary = White,
        tertiaryContainer = Color(0xFFFFE3B5),
        onTertiaryContainer = Color(0xFF2B1B00),
        background = White,
        onBackground = Black,
        surface = White,
        onSurface = Black,
        surfaceVariant = SurfaceVariantLight,
        onSurfaceVariant = OnSurfaceVariantLight,
        surfaceContainerLowest = White,
        surfaceContainerLow = Color(0xFFF7F7F7),
        surfaceContainer = Color(0xFFF2F2F2),
        surfaceContainerHigh = Color(0xFFEBEBEB),
        surfaceContainerHighest = Color(0xFFE4E4E4),
        outline = Color(0xFF767676),
        outlineVariant = Color(0xFFC6C6C6),
        error = DangerColor,
        onError = White,
        errorContainer = ErrorContainerLight,
        onErrorContainer = OnErrorContainerLight,
        inverseSurface = Color(0xFF303030),
        inverseOnSurface = Color(0xFFF1F1F1),
        inversePrimary = Color(0xFFFFB68F),
        surfaceBright = White,
        surfaceDim = Color(0xFFDEDEDE),
        surfaceTint = DarkOrange,
        scrim = Black,
    )

private val OledColorScheme =
    darkColorScheme(
        primary = Orange,
        onPrimary = Black,
        primaryContainer = DarkOrange,
        onPrimaryContainer = White,
        secondary = Color(0xFFD4D4D8),
        onSecondary = Black,
        secondaryContainer = Color(0xFF2E2E30),
        onSecondaryContainer = White,
        tertiary = Color(0xFFFFB96B),
        onTertiary = Black,
        tertiaryContainer = Color(0xFF5C3A00),
        onTertiaryContainer = Color(0xFFFFE3B5),
        background = Black,
        onBackground = White,
        surface = Black,
        onSurface = White,
        surfaceVariant = SurfaceVariantDark,
        onSurfaceVariant = OnSurfaceVariantDark,
        surfaceContainerLowest = Color(0xFF050505),
        surfaceContainerLow = Color(0xFF0E0E10),
        surfaceContainer = Color(0xFF141416),
        surfaceContainerHigh = Color(0xFF1C1C1E),
        surfaceContainerHighest = Color(0xFF262628),
        outline = Color(0xFF8A8A8E),
        outlineVariant = Color(0xFF3A3A3D),
        error = ErrorDark,
        onError = OnErrorDark,
        errorContainer = ErrorContainerDark,
        onErrorContainer = OnErrorContainerDark,
        inverseSurface = Color(0xFFE4E4E7),
        inverseOnSurface = Color(0xFF1A1A1D),
        inversePrimary = Color(0xFF7A2E00),
        surfaceBright = Color(0xFF1C1C1E),
        surfaceDim = Black,
        surfaceTint = Orange,
        scrim = Black,
    )

private val DarkColorScheme =
    OledColorScheme.copy(
        background = BrandInk,
        surface = BrandInk,
        surfaceContainerLowest = DarkGray,
        surfaceContainerLow = Color(0xFF17171A),
        surfaceContainer = Color(0xFF1E1E21),
        surfaceContainerHigh = Color(0xFF252529),
        surfaceContainerHighest = Color(0xFF303035),
        surfaceBright = BrandGraphite,
    )

private val HighContrastLightColorScheme =
    LightColorScheme.copy(
        primary = Color(0xFF8A3500),
        onPrimary = White,
        secondary = Black,
        onSecondary = White,
        tertiary = Color(0xFF5C3800),
        onTertiary = White,
        onBackground = Black,
        onSurface = Black,
        onSurfaceVariant = Color(0xFF2B2B2B),
        outline = Black,
        outlineVariant = Color(0xFF5A5A5A),
        error = Color(0xFF9B1C1C),
        onError = White,
    )

private val HighContrastDarkColorScheme =
    DarkColorScheme.copy(
        primary = Color(0xFFFFA05C),
        onPrimary = Black,
        secondary = White,
        onSecondary = Black,
        tertiary = Color(0xFFFFD08A),
        onTertiary = Black,
        onBackground = White,
        onSurface = White,
        onSurfaceVariant = White,
        outline = White,
        outlineVariant = Color(0xFF8A8A8E),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF3B0000),
    )

val robotoMonoFamily =
    FontFamily(
        Font(R.font.robotomono_light, FontWeight.Light),
        Font(R.font.robotomono_regular, FontWeight.Normal),
        Font(R.font.robotomono_medium, FontWeight.Medium),
        Font(R.font.robotomono_bold, FontWeight.Bold),
        Font(R.font.robotomono_semi_bold, FontWeight.SemiBold),
    )

/**
 * Applies the ANONERO identity system.
 *
 * The project palette is always the default. [dynamicColor] is an explicit
 * API 31+ opt-in and never overrides OLED's pure-black surfaces. [highContrast]
 * strengthens Material text and outline roles in light and dark modes; OLED
 * keeps its pure-black scheme. The UI does not expose these parameters today
 * so ANON and NERO retain their recognizable identity.
 */
@Composable
fun AnonNeroTheme(
    mode: ThemeMode = ThemeMode.DARK,
    dynamicColor: Boolean = false,
    highContrast: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val useLight =
        when (mode) {
            ThemeMode.LIGHT -> true
            ThemeMode.SYSTEM -> !isSystemInDarkTheme()
            ThemeMode.DARK, ThemeMode.OLED -> false
        }
    val colors =
        when {
            mode == ThemeMode.OLED -> {
                OledColorScheme
            }

            highContrast && useLight -> {
                HighContrastLightColorScheme
            }

            highContrast -> {
                HighContrastDarkColorScheme
            }

            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (useLight) dynamicLightColorScheme(context) else dynamicDarkColorScheme(context)
            }

            useLight -> {
                LightColorScheme
            }

            else -> {
                DarkColorScheme
            }
        }
    val walletColors = if (useLight) LightWalletColors else DarkWalletColors
    CompositionLocalProvider(LocalWalletColors provides walletColors) {
        MaterialTheme(
            colorScheme = colors,
            shapes = WalletShapes,
            typography = Typography,
            content = content,
        )
    }
}

@Composable
fun AnonOutlineButton(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
    child: @Composable () -> Unit,
) {
    OutlinedButton(
        enabled = enabled,
        onClick = onClick,
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = WalletLayout.touch),
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(WalletLayout.gutter),
    ) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(textAlign = TextAlign.Center), content = child)
    }
}
