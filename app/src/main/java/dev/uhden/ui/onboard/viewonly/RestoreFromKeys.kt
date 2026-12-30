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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import com.sparrowwallet.hummingbird.ResultType
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.NeroKeyPayload
import dev.uhden.model.NeroKeyPayloadCodec
import dev.uhden.ui.components.scanner.QRScannerDialog
import dev.uhden.ui.onboard.OnboardingError
import dev.uhden.ui.onboard.OnboardingForm
import dev.uhden.ui.onboard.SeedRestoreInput
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.ui.theme.WalletLayout
import kotlinx.coroutines.CancellationException

// A versioned view-only payload contains only an address, view key, height and version.
private const val MAX_VIEW_KEY_INPUT = 16 * 1024

internal fun replaceViewKeyScan(
    raw: String?,
    clear: () -> Unit,
): NeroKeyPayload? {
    // Even a malformed scan supersedes the previous wallet. Never leave it submittable.
    clear()
    if (raw == null || raw.length > MAX_VIEW_KEY_INPUT) return null
    return NeroKeyPayloadCodec.decode(raw)
}

@Composable
fun RestoreFromKeys(
    onBackPressed: () -> Unit = {},
    oNextPressed: (NeroKeyPayload) -> Unit = {},
) {
    val viewKey = remember { TextFieldState() }
    var primaryAddress by remember { mutableStateOf("") }
    var restoreHeight by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<Int?>(null) }
    var showScanner by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }

    fun clearKeyInputs() {
        viewKey.clearText()
        viewKey.undoState.clearHistory()
        primaryAddress = ""
        restoreHeight = ""
    }

    fun applyScannedPayload(raw: String?) {
        if (!showScanner || submitted) return
        showScanner = false
        val payload = replaceViewKeyScan(raw, ::clearKeyInputs)
        if (payload == null) {
            error = R.string.invalid_qr_code
            return
        }
        error = null
        primaryAddress = payload.primaryAddress
        viewKey.edit { replace(0, length, payload.privateViewKey) }
        viewKey.undoState.clearHistory()
        restoreHeight = payload.restoreHeight.toString()
    }

    DisposableEffect(Unit) {
        onDispose { clearKeyInputs() }
    }
    LaunchedEffect(viewKey.text) {
        if (viewKey.text.isNotEmpty() || error != R.string.invalid_qr_code) error = null
    }

    QRScannerDialog(
        show = showScanner,
        onQRCodeScanned = ::applyScannedPayload,
        onUrRusult = { result ->
            val raw =
                if (result.type == ResultType.SUCCESS) {
                    try {
                        result.ur
                            ?.toBytes()
                            ?.takeIf { it.size <= MAX_VIEW_KEY_INPUT }
                            ?.decodeToString(throwOnInvalidSequence = true)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }
            applyScannedPayload(raw)
        },
        onDismiss = { showScanner = false },
    )
    val editable = !submitted && !showScanner
    val heightValid = restoreHeight.isNotBlank() && SeedRestoreInput.isValidHeightInput(restoreHeight)
    OnboardingForm(
        title = stringResource(R.string.import_view_keys),
        backEnabled = !submitted,
        onBack = {
            clearKeyInputs()
            onBackPressed()
        },
    ) {
        Text(stringResource(R.string.onboard_view_only_warning), style = MaterialTheme.typography.bodyLarge)
        AnonOutlineButton(enabled = editable, onClick = { showScanner = true }) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(WalletLayout.gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The adjacent label already names the scan action.
                Icon(AnonIcons.Scan, contentDescription = null)
                Text(stringResource(R.string.scan))
            }
        }
        if (error == R.string.invalid_qr_code) OnboardingError(stringResource(R.string.invalid_qr_code))
        OutlinedTextField(
            value = primaryAddress,
            label = { Text(stringResource(R.string.primary_address)) },
            enabled = editable,
            onValueChange = {
                primaryAddress = it
                error = null
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedSecureTextField(
            state = viewKey,
            enabled = editable,
            label = { Text(stringResource(R.string.private_view_key)) },
            textObfuscationMode = TextObfuscationMode.Hidden,
            keyboardOptions =
                KeyboardOptions(
                    imeAction = ImeAction.Next,
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                ),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = restoreHeight,
            label = { Text(stringResource(R.string.restore_height)) },
            enabled = editable,
            singleLine = true,
            onValueChange = {
                restoreHeight = it
                error = null
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, keyboardType = KeyboardType.Number),
            isError = restoreHeight.isNotEmpty() && !heightValid,
            supportingText = {
                if (restoreHeight.isNotEmpty() && !heightValid) {
                    OnboardingError(stringResource(R.string.invalid_restore_height))
                } else {
                    Text(stringResource(R.string.onboard_restore_height_hint))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (error == R.string.onboard_invalid_view_keys) OnboardingError(stringResource(R.string.onboard_invalid_view_keys))
        AnonOutlineButton(
            enabled = editable && primaryAddress.isNotBlank() && viewKey.text.isNotEmpty() && heightValid,
            onClick = {
                if (submitted || showScanner || !SeedRestoreInput.isValidHeightInput(restoreHeight)) return@AnonOutlineButton
                val height = restoreHeight.trim().toLongOrNull() ?: return@AnonOutlineButton
                val payload =
                    NeroKeyPayload(
                        primaryAddress = primaryAddress,
                        privateViewKey = viewKey.text.toString(),
                        restoreHeight = height,
                        version = AnonConfig.NERO_KEY_PAYLOAD_VERSION,
                    )
                if (!NeroKeyPayloadCodec.validate(payload)) {
                    error = R.string.onboard_invalid_view_keys
                    return@AnonOutlineButton
                }
                submitted = true
                clearKeyInputs()
                oNextPressed(payload)
            },
        ) { Text(stringResource(R.string.next)) }
    }
}

@Preview(showBackground = true, widthDp = 320, heightDp = 520)
@Composable
private fun RestoreFromKeysPreview() {
    AnonNeroTheme { RestoreFromKeys() }
}
