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

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingWelcome(
    onCreateClick: () -> Unit = {},
    onRestoreClick: (backupPath: String?) -> Unit = {},
    onRestoreFromKeys: () -> Unit = {},
    onProxySettings: () -> Unit = {},
    onLogsScreen: () -> Unit = {},
) {
    var restoreOptions by remember { mutableStateOf(false) }
    val logsLabel = stringResource(R.string.logs)

    val launcher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) {
            restoreOptions = false
            if (it == null) {
                return@rememberLauncherForActivityResult
            }
            onRestoreClick(it.toString())
        }

    if (restoreOptions) {
        RestoreOptionsDialog(
            onDismiss = { restoreOptions = false },
            onSeed = {
                restoreOptions = false
                onRestoreClick(null)
            },
            onBackup = {
                restoreOptions = false
                launcher.launch(arrayOf("*/*"))
            },
        )
    }

    Scaffold { paddingValues ->
        Column(
            modifier =
                Modifier
                    .padding(paddingValues)
                    .padding(16.dp)
                    .fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.size(24.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    painter = painterResource(R.drawable.ic_anon),
                    contentDescription = stringResource(R.string.app_logo, stringResource(R.string.app_name)),
                    modifier =
                        Modifier
                            .size(120.dp)
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onLongPress = { onLogsScreen() },
                                )
                            }.semantics {
                                customActions =
                                    listOf(
                                        androidx.compose.ui.semantics.CustomAccessibilityAction(
                                            logsLabel,
                                        ) {
                                            onLogsScreen()
                                            true
                                        },
                                    )
                            },
                )
            }
            Column(
                modifier =
                    Modifier
                        .fillMaxHeight(0.5f)
                        .weight(1.2f),
                verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.Bottom),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!AnonConfig.viewOnly) {
                    AnonOutlineButton(
                        onClick = onCreateClick,
                        modifier = Modifier.width(220.dp),
                    ) {
                        Text(stringResource(R.string.create_wallet))
                    }
                }
                AnonOutlineButton(
                    onClick = {
                        if (AnonConfig.viewOnly) {
                            onRestoreFromKeys()
                        } else {
                            restoreOptions = true
                        }
                    },
                    modifier = Modifier.width(220.dp),
                ) {
                    Text(stringResource(R.string.restore_wallet), color = MaterialTheme.colorScheme.primary)
                }
                TextButton(
                    onClick = onProxySettings,
                    modifier = Modifier.width(220.dp),
                ) {
                    // The adjacent label already describes the action.
                    Icon(Icons.Default.Settings, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.proxy), textAlign = TextAlign.Center)
                }
                Spacer(modifier = Modifier.height(32.dp))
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
            modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.onBackground.copy(alpha = 0.2f)),
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.restore_options),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleSmall,
                    fontSize = 18.sp,
                    textAlign = TextAlign.Center,
                )
                val buttonModifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                Button(
                    onClick = onSeed,
                    modifier = buttonModifier,
                    shape = MaterialTheme.shapes.small,
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onBackground,
                            contentColor = MaterialTheme.colorScheme.background,
                        ),
                ) {
                    Text(stringResource(R.string.restore_from_seed), textAlign = TextAlign.Center)
                }
                Button(
                    onClick = onBackup,
                    modifier = buttonModifier,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            contentColor = MaterialTheme.colorScheme.onBackground,
                        ),
                ) {
                    Text(stringResource(R.string.restore_from_backup), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Preview(heightDp = 640, widthDp = 380)
@Composable
private fun OnboardingWelcomePreview() {
    AnonNeroTheme {
        OnboardingWelcome()
    }
}
