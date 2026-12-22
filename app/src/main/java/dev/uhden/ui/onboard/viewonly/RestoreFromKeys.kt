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

package dev.uhden.ui.onboard.viewonly

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.focusable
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.sparrowwallet.hummingbird.ResultType
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.NeroKeyPayload
import dev.uhden.model.NeroKeyPayloadCodec
import dev.uhden.ui.components.scanner.QRScannerDialog
import dev.uhden.ui.onboard.SeedRestoreInput
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton

@Composable
fun RestoreFromKeys(
    onBackPressed: () -> Unit = {},
    oNextPressed: (NeroKeyPayload) -> Unit = {},
) {
    val viewKey = remember { TextFieldState() }
    var primaryAddress by remember { mutableStateOf("") }
    var restoreHeight by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var showScanner by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val resources = LocalResources.current

    fun clearKeyInputs() {
        viewKey.clearText()
        viewKey.undoState.clearHistory()
        primaryAddress = ""
        restoreHeight = ""
    }

    fun applyScannedPayload(raw: String) {
        error = ""
        try {
            val payload =
                NeroKeyPayloadCodec.decode(raw)
                    ?: throw IllegalArgumentException("invalid view-only payload")
            primaryAddress = payload.primaryAddress
            viewKey.edit {
                replace(0, length, payload.privateViewKey)
            }
            restoreHeight = payload.restoreHeight.toString()
        } catch (_: Exception) {
            error = resources.getString(R.string.invalid_qr_code)
        }
        showScanner = false
    }

    DisposableEffect(Unit) {
        onDispose { clearKeyInputs() }
    }

    QRScannerDialog(
        show = showScanner,
        onQRCodeScanned = { applyScannedPayload(it) },
        onUrRusult = { result ->
            val raw =
                if (result.type == ResultType.SUCCESS) {
                    try {
                        result.ur?.toBytes()?.decodeToString()
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }
            if (raw == null) {
                error = resources.getString(R.string.invalid_qr_code)
                showScanner = false
            } else {
                applyScannedPayload(raw)
            }
        },
        onDismiss = {
            showScanner = false
        },
    )

    BackHandler { onBackPressed() }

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
                        .padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = {
                        clearKeyInputs()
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
                    text = stringResource(R.string.import_view_keys),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ListItem(
                    content = {
                        Text(
                            text = stringResource(R.string.primary_address),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    },
                    supportingContent = {
                        OutlinedTextField(
                            value = primaryAddress,
                            label = { Text(stringResource(R.string.primary_address)) },
                            shape = MaterialTheme.shapes.medium,
                            onValueChange = {
                                primaryAddress = it
                            },
                            keyboardOptions =
                                KeyboardOptions(
                                    imeAction = ImeAction.Next,
                                ),
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .focusable(),
                        )
                    },
                )

                ListItem(
                    content = {
                        Text(
                            text = stringResource(R.string.private_view_key),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    },
                    supportingContent = {
                        OutlinedSecureTextField(
                            state = viewKey,
                            label = { Text(stringResource(R.string.private_view_key)) },
                            shape = MaterialTheme.shapes.medium,
                            textObfuscationMode = TextObfuscationMode.Hidden,
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions =
                                KeyboardOptions(
                                    imeAction = ImeAction.Next,
                                    keyboardType = KeyboardType.Password,
                                    autoCorrectEnabled = false,
                                ),
                        )
                    },
                )
                ListItem(
                    content = {
                        Text(
                            text = stringResource(R.string.restore_height),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    },
                    supportingContent = {
                        OutlinedTextField(
                            value = restoreHeight,
                            label = { Text(stringResource(R.string.restore_height)) },
                            shape = MaterialTheme.shapes.medium,
                            onValueChange = {
                                restoreHeight = it
                            },
                            keyboardOptions =
                                KeyboardOptions(
                                    imeAction = ImeAction.Done,
                                    keyboardType = KeyboardType.Number,
                                ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                )
                IconButton(
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    onClick = {
                        showScanner = true
                    },
                ) {
                    Icon(AnonIcons.Scan, contentDescription = stringResource(R.string.scan))
                }
                if (error.isNotEmpty()) {
                    Text(
                        text = error,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.error,
                        modifier =
                            Modifier
                                .padding(top = 8.dp)
                                .fillMaxWidth(),
                    )
                }
            }
            val enabled =
                primaryAddress.isNotEmpty() && viewKey.text.isNotEmpty() && restoreHeight.isNotEmpty()
            Spacer(Modifier.height(16.dp))
            AnonOutlineButton(
                onClick = {
                    if (enabled) {
                        val trimmedHeight = restoreHeight.trim()
                        val height = trimmedHeight.toLongOrNull()
                        if (height == null || !SeedRestoreInput.isValidHeightInput(trimmedHeight)) {
                            error = resources.getString(R.string.invalid_restore_height)
                        } else {
                            val payload =
                                NeroKeyPayload(
                                    primaryAddress = primaryAddress,
                                    privateViewKey = viewKey.text.toString(),
                                    restoreHeight = height,
                                    version = AnonConfig.NERO_KEY_PAYLOAD_VERSION,
                                )
                            if (!NeroKeyPayloadCodec.validate(payload)) {
                                error = resources.getString(R.string.invalid_qr_code)
                            } else {
                                clearKeyInputs()
                                oNextPressed(payload)
                            }
                        }
                    }
                },
                enabled = enabled,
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

@Preview(showBackground = true, device = "id:pixel_5")
@Composable
private fun SetupNodeComposablePreview() {
    AnonNeroTheme {
        RestoreFromKeys()
    }
}
