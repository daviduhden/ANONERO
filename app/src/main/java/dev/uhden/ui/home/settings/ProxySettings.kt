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

package dev.uhden.ui.home.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.LiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.asLiveData
import dev.uhden.R
import dev.uhden.services.TorService
import dev.uhden.services.WalletState
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/** Logs only: transport configuration belongs to NetworkSettingsViewModel. */
class ProxySettingsViewModel(
    torService: TorService,
) : ViewModel() {
    // StateFlow is replaced on every session clear; no cross-lock accumulator survives.
    val logs: LiveData<List<String>> = torService.torLogs.asLiveData()
}

/** Legacy routes share the same explicit transport editor as Network & Nodes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProxySettings(onBackPress: () -> Unit = {}) {
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    var showLogs by remember { mutableStateOf(false) }
    LaunchedEffect(locked) {
        if (locked) showLogs = false
    }
    NetworkSettings(
        onBackPress = onBackPress,
        onManageNodes = {},
        onManageLws = {},
        transportOnly = true,
        onShowTorLogs = { showLogs = true },
    )
    if (showLogs && !locked) {
        ModalBottomSheet(
            onDismissRequest = { showLogs = false },
            containerColor = MaterialTheme.colorScheme.background,
            properties =
                androidx.compose.material3.ModalBottomSheetProperties(
                    securePolicy = SecureFlagPolicy.SecureOn,
                ),
        ) {
            TorLogs()
        }
    }
}

@Composable
fun TorLogs() {
    val listState = rememberLazyListState()
    val proxyViewModel = koinViewModel<ProxySettingsViewModel>()
    val logs by proxyViewModel.logs.observeAsState(initial = emptyList())
    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) listState.scrollToItem(logs.lastIndex)
    }

    LazyColumn(
        state = listState,
        modifier =
            Modifier
                .padding(
                    horizontal = 8.dp,
                ).navigationBarsPadding()
                .fillMaxSize(),
        contentPadding = PaddingValues(0.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        item {
            Text(
                stringResource(id = R.string.tor_logs),
                textAlign = TextAlign.Center,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            vertical = 12.dp,
                        ),
            )
        }
        items(logs.size) { index ->
            val log = logs[index]
            val text =
                when (log) {
                    "Tor error event" -> stringResource(id = R.string.tor_log_error_event)
                    "Tor runtime event" -> stringResource(id = R.string.tor_log_runtime_event)
                    else -> log
                }
            Text(
                text,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onBackground,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Normal,
                maxLines = 30,
                lineHeight = 15.sp,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            vertical = 4.dp,
                        ).background(Color.Transparent),
            )
        }
    }
}
