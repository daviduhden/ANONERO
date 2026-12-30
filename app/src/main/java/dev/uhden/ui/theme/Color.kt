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

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

val Orange = Color(0xFFFF6601)
val DarkOrange = Color(0xFFB34700)
val Black = Color(0xFF000000)
val DarkGray = Color(0xFF09090b)
val Gray = Color(0xFF333333)
val White = Color(0xFFFFFFFF)

val SuccessColor: Color
    @Composable get() = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFF81DDA1) else Color(0xFF146C38)

// Danger colors (Red)
val DangerColor = Color(0xFFC62828) // Light-theme error; dark theme uses errorDark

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
