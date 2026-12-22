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

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.uhden.R
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton

@Composable
fun SetupPassphrase(
    onBackPressed: () -> Unit = {},
    oNextPressed: (passphrase: String) -> Unit = {},
) {
    val passPhraseState = remember { TextFieldState() }
    val passPhraseConfirmState = remember { TextFieldState() }

    fun clearPassphrases() {
        passPhraseState.clearText()
        passPhraseState.undoState.clearHistory()
        passPhraseConfirmState.clearText()
        passPhraseConfirmState.undoState.clearHistory()
    }

    DisposableEffect(Unit) {
        onDispose { clearPassphrases() }
    }

    val passPhraseMatched = passPhraseConfirmState.text.isNotEmpty() && passPhraseConfirmState.text.contentEquals(passPhraseState.text)

    Scaffold { paddingValues ->
        Column(
            modifier =
                Modifier
                    .padding(paddingValues)
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                horizontalArrangement = Arrangement.Start,
            ) {
                IconButton(
                    onClick = {
                        clearPassphrases()
                        onBackPressed()
                    },
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    painter = painterResource(R.drawable.ic_anon),
                    contentDescription = stringResource(R.string.app_logo, stringResource(R.string.app_name)),
                    modifier =
                        Modifier
                            .size(120.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.passphrase_encryption),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ListItem(
                    content = {
                        Text(
                            text = stringResource(R.string.passphrase),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    },
                    supportingContent = {
                        OutlinedSecureTextField(
                            state = passPhraseState,
                            label = { Text(stringResource(R.string.passphrase)) },
                            shape = MaterialTheme.shapes.medium,
                            textObfuscationMode = TextObfuscationMode.Hidden,
                            keyboardOptions =
                                KeyboardOptions(
                                    imeAction = ImeAction.Next,
                                    keyboardType = KeyboardType.Password,
                                    autoCorrectEnabled = false,
                                ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                )
                ListItem(
                    content = {
                        Text(
                            text = stringResource(R.string.confirm_passphrase),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    },
                    supportingContent = {
                        OutlinedSecureTextField(
                            state = passPhraseConfirmState,
                            label = { Text(stringResource(R.string.confirm_passphrase)) },
                            shape = MaterialTheme.shapes.medium,
                            textObfuscationMode = TextObfuscationMode.Hidden,
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions =
                                KeyboardOptions(
                                    imeAction = ImeAction.Done,
                                    keyboardType = KeyboardType.Password,
                                    autoCorrectEnabled = false,
                                ),
                            isError =
                                passPhraseConfirmState.text.isNotEmpty() &&
                                    !passPhraseConfirmState.text.contentEquals(passPhraseState.text),
                            supportingText = {
                                if (passPhraseConfirmState.text.isNotEmpty() &&
                                    !passPhraseConfirmState.text.contentEquals(passPhraseState.text)
                                ) {
                                    Text(text = stringResource(R.string.passphrases_do_not_match))
                                }
                            },
                        )
                    },
                )
            }

            Spacer(Modifier.height(16.dp))
            AnonOutlineButton(
                enabled = passPhraseMatched && passPhraseState.text.length >= 4,
                onClick = {
                    val passphrase = passPhraseState.text.toString()
                    clearPassphrases()
                    oNextPressed(passphrase)
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = 12.dp,
                        ),
            ) {
                Text(stringResource(R.string.next))
            }
        }
    }
}

@Preview(showBackground = true, device = "id:pixel_8")
@Composable
private fun SetupNodeComposablePreview() {
    AnonNeroTheme {
        SetupPassphrase()
    }
}
