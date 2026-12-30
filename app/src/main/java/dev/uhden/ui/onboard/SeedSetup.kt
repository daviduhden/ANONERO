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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.uhden.R
import dev.uhden.ui.components.walletContentWidth
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily

@Composable
fun SeedSetup(
    oNextPressed: () -> Unit = {},
    onBackPressed: () -> Unit = {},
    seed: List<String> = emptyList(),
    seedLoadFailed: Boolean = false,
    onRetry: (() -> Unit)? = null,
) {
    BackHandler { onBackPressed() }
    var acknowledged by remember(seed, seedLoadFailed) { mutableStateOf(false) }
    val complete = SeedRestoreInput.hasSupportedCount(seed) && seed.none { it.isBlank() }
    Scaffold { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .walletContentWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(WalletLayout.gutter),
            verticalArrangement = Arrangement.spacedBy(WalletLayout.gutter),
        ) {
            Text(
                stringResource(if (seed.size == 25) R.string.legacy_seed else R.string.polyseed_mnemonic),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            when {
                seedLoadFailed || (seed.isNotEmpty() && !complete) -> {
                    OnboardingError(stringResource(R.string.wallet_operation_failed))
                    onRetry?.let { retry ->
                        AnonOutlineButton(onClick = retry) { Text(stringResource(R.string.retry)) }
                    }
                }

                !complete -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                else -> {
                    Text(stringResource(R.string.onboard_save_seed), style = MaterialTheme.typography.bodyLarge)
                    RecoveryWords(seed)
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = WalletLayout.touch)
                                .toggleable(value = acknowledged, role = Role.Checkbox, onValueChange = { acknowledged = it }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(WalletLayout.gap),
                    ) {
                        Checkbox(checked = acknowledged, onCheckedChange = null)
                        Text(stringResource(R.string.onboard_confirm_seed), style = MaterialTheme.typography.bodyMedium)
                    }
                    AnonOutlineButton(
                        enabled = acknowledged,
                        onClick = {
                            if (acknowledged) {
                                acknowledged = false
                                oNextPressed()
                            }
                        },
                    ) { Text(stringResource(R.string.next)) }
                }
            }
        }
    }
}

/** Keep numbers attached to words and preserve reading order as the window changes. */
@Composable
internal fun RecoveryWords(words: List<String>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 304.dp * LocalDensity.current.fontScale) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
            words.chunked(columns).forEachIndexed { row, group ->
                Row(horizontalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
                    group.forEachIndexed { column, word ->
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = "${row * columns + column + 1}. $word",
                                modifier = Modifier.padding(WalletLayout.gap),
                                style = MaterialTheme.typography.bodyLarge,
                                fontFamily = robotoMonoFamily,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 320, heightDp = 480, fontScale = 1.5f)
@Composable
private fun SeedSetupErrorPreview() {
    AnonNeroTheme { SeedSetup(seedLoadFailed = true, onRetry = {}) }
}
