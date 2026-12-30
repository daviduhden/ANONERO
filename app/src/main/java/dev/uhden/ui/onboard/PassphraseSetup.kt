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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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

internal const val MIN_SEED_PASSPHRASE = 4

@Composable
fun SetupPassphrase(
    onBackPressed: () -> Unit = {},
    restoring: Boolean = false,
    oNextPressed: (passphrase: String) -> Unit = {},
) {
    val passPhraseState = remember { TextFieldState() }
    val passPhraseConfirmState = remember { TextFieldState() }
    var submitted by remember { mutableStateOf(false) }

    fun clearPassphrases() {
        for (field in listOf(passPhraseState, passPhraseConfirmState)) {
            field.clearText()
            field.undoState.clearHistory()
        }
    }

    fun valid(): Boolean =
        !submitted && passPhraseState.text.length >= MIN_SEED_PASSPHRASE &&
            passPhraseState.text.contentEquals(passPhraseConfirmState.text)

    DisposableEffect(Unit) { onDispose { clearPassphrases() } }
    val mismatch = passPhraseConfirmState.text.isNotEmpty() && !passPhraseConfirmState.text.contentEquals(passPhraseState.text)
    OnboardingForm(
        title = stringResource(if (restoring) R.string.original_seed_passphrase else R.string.passphrase_encryption),
        backEnabled = !submitted,
        onBack = {
            clearPassphrases()
            onBackPressed()
        },
    ) {
        Text(
            text = stringResource(if (restoring) R.string.onboard_passphrase_restore else R.string.onboard_passphrase_create),
            style = MaterialTheme.typography.bodyLarge,
        )
        OutlinedSecureTextField(
            state = passPhraseState,
            enabled = !submitted,
            label = { Text(stringResource(R.string.passphrase)) },
            textObfuscationMode = TextObfuscationMode.Hidden,
            keyboardOptions =
                KeyboardOptions(
                    imeAction = ImeAction.Next,
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                ),
            supportingText = { Text(stringResource(R.string.onboard_passphrase_minimum, MIN_SEED_PASSPHRASE)) },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedSecureTextField(
            state = passPhraseConfirmState,
            enabled = !submitted,
            label = { Text(stringResource(R.string.confirm_passphrase)) },
            textObfuscationMode = TextObfuscationMode.Hidden,
            keyboardOptions =
                KeyboardOptions(
                    imeAction = ImeAction.Done,
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                ),
            isError = mismatch,
            supportingText = { if (mismatch) OnboardingError(stringResource(R.string.passphrases_do_not_match)) },
            modifier = Modifier.fillMaxWidth(),
        )
        AnonOutlineButton(
            enabled = valid(),
            onClick = {
                if (!valid()) return@AnonOutlineButton
                val candidate = passPhraseState.text.toString()
                submitted = true
                clearPassphrases()
                oNextPressed(candidate)
            },
        ) { Text(stringResource(R.string.next)) }
    }
}

@Preview(showBackground = true, widthDp = 320, heightDp = 520, fontScale = 1.5f)
@Composable
private fun PassphrasePreview() {
    AnonNeroTheme { SetupPassphrase() }
}
