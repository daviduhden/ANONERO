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

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.ui.components.walletContentWidth
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.WalletLayout

@Composable
fun OnboardingWelcome(
    locked: Boolean = false,
    onCreateClick: () -> Unit = {},
    onRestoreClick: (backupPath: String?) -> Unit = {},
    onRestoreFromKeys: () -> Unit = {},
    onProxySettings: () -> Unit = {},
    onLogsScreen: () -> Unit = {},
) {
    var restoreOptions by remember { mutableStateOf(false) }
    var pickerFailed by remember { mutableStateOf(false) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            restoreOptions = false
            if (uri != null && !locked) onRestoreClick(uri.toString())
        }
    LaunchedEffect(locked) {
        if (locked) {
            restoreOptions = false
            pickerFailed = false
        }
    }

    if (restoreOptions && !locked) {
        RestoreOptionsDialog(
            onDismiss = { restoreOptions = false },
            onSeed = {
                restoreOptions = false
                onRestoreClick(null)
            },
            onBackup = {
                restoreOptions = false
                try {
                    launcher.launch(arrayOf("*/*"))
                } catch (_: ActivityNotFoundException) {
                    pickerFailed = true
                } catch (_: SecurityException) {
                    pickerFailed = true
                }
            },
        )
    }

    Scaffold { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .walletContentWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(WalletLayout.section),
            verticalArrangement = Arrangement.spacedBy(WalletLayout.gutter, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The adjacent heading names the product.
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier =
                    Modifier
                        .size(104.dp)
                        .background(colorResource(R.color.ic_launcher_background), MaterialTheme.shapes.extraLarge),
            )
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(if (AnonConfig.viewOnly) R.string.onboard_nero_intro else R.string.onboard_anon_intro),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            val action = Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(min = WalletLayout.touch)
            if (AnonConfig.viewOnly) {
                Button(onClick = onRestoreFromKeys, modifier = action, enabled = !locked) {
                    Text(stringResource(R.string.import_view_keys), textAlign = TextAlign.Center)
                }
            } else {
                Button(onClick = onCreateClick, modifier = action, enabled = !locked) {
                    Text(stringResource(R.string.create_wallet), textAlign = TextAlign.Center)
                }
                OutlinedButton(
                    onClick = {
                        if (locked) return@OutlinedButton
                        pickerFailed = false
                        restoreOptions = true
                    },
                    modifier = action,
                    enabled = !locked,
                ) {
                    Text(stringResource(R.string.restore_wallet), textAlign = TextAlign.Center)
                }
                if (pickerFailed) OnboardingError(stringResource(R.string.onboard_picker_failed))
            }
            TextButton(
                onClick = { if (!locked) onProxySettings() },
                modifier = action,
                enabled = !locked,
            ) {
                // The adjacent label already describes the action.
                Icon(Icons.Default.Settings, contentDescription = null)
                Spacer(Modifier.width(WalletLayout.gap))
                Text(stringResource(R.string.proxy), textAlign = TextAlign.Center)
            }
            TextButton(
                onClick = { if (!locked) onLogsScreen() },
                modifier = action,
                enabled = !locked,
            ) {
                Text(stringResource(R.string.view_logs), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
internal fun RestoreOptionsDialog(
    onDismiss: () -> Unit,
    onSeed: () -> Unit,
    onBackup: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(WalletLayout.section),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(WalletLayout.gutter),
            ) {
                Text(
                    text = stringResource(R.string.restore_options),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.onboard_restore_options_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                val action = Modifier.fillMaxWidth().heightIn(min = WalletLayout.touch)
                Button(onClick = onSeed, modifier = action) {
                    Text(stringResource(R.string.restore_from_seed), textAlign = TextAlign.Center)
                }
                OutlinedButton(onClick = onBackup, modifier = action) {
                    Text(stringResource(R.string.restore_from_backup), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Preview(heightDp = 360, widthDp = 640, fontScale = 1.5f)
@Composable
private fun OnboardingWelcomePreview() {
    AnonNeroTheme { OnboardingWelcome() }
}
