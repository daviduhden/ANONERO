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

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import dev.uhden.R
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.ui.theme.WalletLayout

/** An in-memory draft. Avoid a generated toString containing recovery words. */
class RestorePayload(
    val seed: List<String>,
    val restoreHeight: Long?,
)

@Composable
fun RestoreWallet(
    onBackPressed: () -> Unit = {},
    oNextPressed: (RestorePayload) -> Unit = {},
    onboardViewModel: OnboardViewModel?,
) {
    val seedState = remember { TextFieldState() }
    var restoreHeight by remember {
        mutableStateOf(
            onboardViewModel
                ?.getRestorePayload()
                ?.restoreHeight
                ?.toString()
                .orEmpty(),
        )
    }
    var submitted by remember { mutableStateOf(false) }
    val count by remember { derivedStateOf { SeedRestoreInput.words(seedState.text.toString()).size } }

    fun clearWords() {
        seedState.clearText()
        seedState.undoState.clearHistory()
    }

    DisposableEffect(Unit) {
        onboardViewModel?.getRestorePayload()?.let { payload ->
            seedState.edit { replace(0, length, payload.seed.joinToString(" ")) }
            seedState.undoState.clearHistory()
        }
        onDispose { clearWords() }
    }
    val heightError =
        when {
            !SeedRestoreInput.isValidHeightInput(restoreHeight) -> R.string.invalid_restore_height
            count == 25 && restoreHeight.isBlank() -> R.string.restore_height_required
            else -> null
        }
    val validCount = count == 16 || count == 25
    OnboardingForm(
        title = stringResource(R.string.import_polyseed),
        backEnabled = !submitted,
        onBack = {
            clearWords()
            onBackPressed()
        },
    ) {
        Text(stringResource(R.string.onboard_recovery_words), style = MaterialTheme.typography.bodyLarge)
        OutlinedSecureTextField(
            state = seedState,
            enabled = !submitted,
            label = { Text(stringResource(R.string.enter_seed)) },
            textObfuscationMode = TextObfuscationMode.Hidden,
            isError = count > 25,
            supportingText = {
                if (count > 25) {
                    OnboardingError(stringResource(R.string.invalid_seed))
                } else {
                    Text(stringResource(R.string.onboard_word_count, count))
                }
            },
            keyboardOptions =
                KeyboardOptions(
                    imeAction = ImeAction.Next,
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                ),
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(
            enabled = !submitted && seedState.text.isNotEmpty(),
            onClick = ::clearWords,
            modifier = Modifier.heightIn(min = WalletLayout.touch),
        ) { Text(stringResource(R.string.clear)) }
        OutlinedTextField(
            value = restoreHeight,
            label = { Text(stringResource(R.string.restore_height)) },
            enabled = !submitted,
            singleLine = true,
            onValueChange = { restoreHeight = it },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, keyboardType = KeyboardType.Number),
            isError = heightError != null,
            supportingText = {
                if (heightError != null) {
                    OnboardingError(stringResource(heightError))
                } else {
                    Text(stringResource(R.string.onboard_restore_height_hint))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        AnonOutlineButton(
            enabled = !submitted && validCount && heightError == null,
            onClick = {
                if (submitted) return@AnonOutlineButton
                val words = SeedRestoreInput.words(seedState.text.toString())
                val height = restoreHeight.trim()
                if (!SeedRestoreInput.hasSupportedCount(words) || !SeedRestoreInput.isValidHeightInput(height) ||
                    (words.size == 25 && height.isEmpty())
                ) {
                    return@AnonOutlineButton
                }
                submitted = true
                clearWords()
                oNextPressed(RestorePayload(words, height.toLongOrNull()))
            },
        ) { Text(stringResource(R.string.next)) }
    }
}

@Preview(showBackground = true, widthDp = 320, heightDp = 520, fontScale = 1.5f)
@Composable
private fun RestoreWalletPreview() {
    AnonNeroTheme { RestoreWallet(onboardViewModel = null) }
}
