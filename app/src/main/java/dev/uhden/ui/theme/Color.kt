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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Core ANONERO brand tokens. Orange marks attention and primary action. */
val BrandOrange = Color(0xFFFF6601)
val BrandDarkOrange = Color(0xFFB34700)
val BrandBlack = Color(0xFF000000)
val BrandInk = Color(0xFF101012)
val BrandGraphite = Color(0xFF262628)
val BrandMuted = Color(0xFFA1A1AA)
val BrandPaper = Color(0xFFF7F7F7)
val BrandWhite = Color(0xFFFFFFFF)

val Orange = BrandOrange
val DarkOrange = BrandDarkOrange
val Black = BrandBlack
val DarkGray = Color(0xFF09090b)
val Gray = Color(0xFF333333)
val White = BrandWhite

/** Extended semantic roles not represented by Material 3's core ColorScheme. */
@Immutable
data class WalletColors(
    val success: Color,
    val onSuccess: Color,
    val warning: Color,
    val onWarning: Color,
    val information: Color,
    val onInformation: Color,
)

internal val LightWalletColors =
    WalletColors(
        success = Color(0xFF146C38),
        onSuccess = White,
        warning = Color(0xFF8A5A00),
        onWarning = White,
        information = Color(0xFF1D5F8A),
        onInformation = White,
    )

internal val DarkWalletColors =
    WalletColors(
        success = Color(0xFF81DDA1),
        onSuccess = Color(0xFF00391B),
        warning = Color(0xFFFFD08A),
        onWarning = Color(0xFF4A2A00),
        information = Color(0xFF9ED3FF),
        onInformation = Color(0xFF00344F),
    )

val LocalWalletColors = staticCompositionLocalOf { LightWalletColors }

/** Compatibility accessor; new code should prefer LocalWalletColors. */
val SuccessColor: Color
    @Composable get() = LocalWalletColors.current.success

// Error colors for light, dark and high-contrast surfaces.
val DangerColor = Color(0xFFC62828)
val ErrorDark = Color(0xFFFF8A80)
val OnErrorDark = Color(0xFF690005)
val ErrorContainerLight = Color(0xFFFFDAD6)
val OnErrorContainerLight = Color(0xFF410002)
val ErrorContainerDark = Color(0xFF93000A)
val OnErrorContainerDark = Color(0xFFFFDAD6)
val PrimaryContainerLight = Color(0xFFFFDCC7)
val OnPrimaryContainerLight = Color(0xFF351000)
val SurfaceVariantLight = Color(0xFFEEEEEE)
val OnSurfaceVariantLight = Color(0xFF4B4B4B)
val SurfaceVariantDark = Color(0xFF1C1C1E)
val OnSurfaceVariantDark = Color(0xFFC7C7CC)
