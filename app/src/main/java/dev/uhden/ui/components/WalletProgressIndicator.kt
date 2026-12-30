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

package dev.uhden.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.uhden.R
import dev.uhden.model.Wallet
import dev.uhden.services.WalletState
import dev.uhden.ui.theme.WalletLayout
import org.koin.compose.koinInject
import java.text.NumberFormat

/** Android network validation cannot establish wallet connectivity or sync progress. */
@Composable
fun WalletProgressIndicator(modifier: Modifier = Modifier) {
    val walletState = koinInject<WalletState>()
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    if (offline || locked) return

    val loading by walletState.isLoading.collectAsStateWithLifecycle(false)
    val sync by walletState.syncProgress.collectAsStateWithLifecycle(null)
    val connection by walletState.connectionStatus.collectAsStateWithLifecycle(walletState.connectionStatusValue)
    val active =
        sync?.takeIf {
            it.left > 0L && connection == Wallet.ConnectionStatus.ConnectionStatus_Connected
        }
    if (!loading && active == null) return

    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = WalletLayout.gap),
        verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
    ) {
        val fraction = active?.progress?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
        if (fraction == null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        }
        val label =
            if (active == null) {
                stringResource(R.string.history_loading)
            } else {
                val locale = LocalResources.current.configuration.locales[0]
                val numbers = remember(locale) { NumberFormat.getIntegerInstance(locale) }
                pluralStringResource(
                    R.plurals.blocks_left_count,
                    active.left.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    numbers.format(active.left),
                )
            }
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
