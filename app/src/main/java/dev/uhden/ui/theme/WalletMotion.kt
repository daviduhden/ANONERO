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

/**
 * Motion timings for shared navigation, status and QR transitions.
 *
 * Compose animations still honor the system duration scale, so reduced-motion
 * settings remain authoritative. Expressive component APIs are intentionally
 * not required before the resolved Material 3 version is verified in CI.
 */
object WalletMotion {
    const val QUICK_MS = 120
    const val STANDARD_MS = 200
    const val EMPHASIZED_MS = 340
    const val SCAN_PROGRESS_MS = 800
}
