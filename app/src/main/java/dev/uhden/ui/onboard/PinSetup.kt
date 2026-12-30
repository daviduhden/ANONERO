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

package dev.uhden.ui.onboard

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import dev.uhden.R
import dev.uhden.ui.theme.AnonNeroTheme

@Composable
fun PinSetup(
    changePin: Boolean = false,
    legacyBackupPin: Boolean = false,
    enterLabel: String? = null,
    onBackPress: (() -> Unit)? = null,
    onNext: (pin: String) -> Unit = {},
) {
    val minimum = if (legacyBackupPin) LEGACY_PIN_MIN else NEW_PIN_MIN
    val original = remember(minimum) { PinEntry(minimum) }
    val entry = remember(minimum) { PinEntry(minimum) }
    var mismatch by remember(minimum) { mutableStateOf(false) }
    DisposableEffect(original, entry) {
        onDispose {
            original.clear()
            entry.clear()
        }
    }

    fun back() {
        original.clear()
        entry.clear()
        onBackPress?.invoke()
    }
    BackHandler(enabled = onBackPress != null) { back() }
    val title =
        when {
            original.ready -> stringResource(R.string.confirm_pin)
            enterLabel != null -> enterLabel
            changePin -> stringResource(R.string.enter_new_pin)
            else -> stringResource(R.string.enter_pin)
        }
    PinPad(
        entry = entry,
        title = title,
        hint = stringResource(R.string.pin_length_hint, minimum),
        error = if (mismatch) stringResource(R.string.pins_do_not_match) else null,
        onEdit = { mismatch = false },
        navigation =
            if (onBackPress == null) {
                null
            } else {
                {
                    IconButton(onClick = ::back) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                }
            },
        onConfirm = {
            when {
                !entry.ready -> {
                    Unit
                }

                !original.ready -> {
                    original.capture(entry)
                }

                entry.matches(original) -> {
                    original.clear()
                    entry.take()?.let(onNext)
                }

                else -> {
                    entry.clear()
                    mismatch = true
                }
            }
        },
    )
}

@Preview(showBackground = true, widthDp = 568, heightDp = 320, fontScale = 1.5f)
@Composable
private fun PinSetupPreview() {
    AnonNeroTheme { PinSetup() }
}
