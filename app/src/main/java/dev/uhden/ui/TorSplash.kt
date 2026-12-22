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

package dev.uhden.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Compatibility wrapper around the main content.
 *
 * Embedded Tor must not start before PIN/profile authentication: doing so creates
 * observable network activity for an unauthenticated or failed session. The
 * authenticated wallet startup path acquires the transport and waits for the SOCKS
 * endpoint; this wrapper therefore never blocks pre-unlock UI on Tor readiness.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun TorSplash(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    content()
}
