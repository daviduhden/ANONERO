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

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.uhden.R
import dev.uhden.model.Wallet
import dev.uhden.services.WalletState
import dev.uhden.util.Formats
import org.koin.java.KoinJavaComponent.inject
import java.util.Locale

/**
 * Observes Android connectivity for the progress display. A validated Android
 * network supplies a UI hint. Wallet connectivity comes from its own status flow.
 */
@Composable
fun networkConnected(): State<Boolean> {
    val context = LocalContext.current
    val initialNetwork =
        remember(context) {
            val cm = ContextCompat.getSystemService(context, ConnectivityManager::class.java)
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        }
    return produceState(
        initialValue = initialNetwork,
    ) {
        val cm =
            ContextCompat.getSystemService(context, ConnectivityManager::class.java)
                ?: return@produceState
        val request =
            NetworkRequest
                .Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                .build()
        val mainHandler = Handler(Looper.getMainLooper())
        val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    mainHandler.post { value = true }
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    capabilities: NetworkCapabilities,
                ) {
                    val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    mainHandler.post { value = validated }
                }

                override fun onLost(network: Network) {
                    mainHandler.post { value = false }
                }
            }
        try {
            cm.registerNetworkCallback(request, callback)
        } catch (_: RuntimeException) {
            return@produceState
        }
        awaitDispose {
            try {
                cm.unregisterNetworkCallback(callback)
            } catch (_: RuntimeException) {
                // The platform may already have removed the callback during teardown.
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletProgressIndicator(
    modifier: Modifier = Modifier,
    refreshIndicatorProgress: Float = 0.0f,
) {
    val walletState: WalletState by inject(WalletState::class.java)

    val showIndefiniteLoading by walletState.isLoading.collectAsState(initial = false)
    val syncProgress by walletState.syncProgress.collectAsState(initial = null)
    val connectionStatus by walletState.connectionStatus.collectAsState(initial = null)
    val isConnected = connectionStatus == Wallet.ConnectionStatus.ConnectionStatus_Connected
    val isNetworkConnected by networkConnected()
    val activeSync = syncProgress?.takeIf { it.left > 0L }
    val offline by walletState.offlineFlow.collectAsState(initial = walletState.offline)
    AnimatedVisibility(
        !offline &&
            (
                showIndefiniteLoading ||
                    activeSync != null ||
                    (refreshIndicatorProgress != 0.0f && isConnected && isNetworkConnected)
            ),
        modifier =
            modifier
                .animateContentSize(),
    ) {
        if (activeSync != null) {
            val progress = activeSync
            Column(
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier =
                    Modifier.padding(
                        vertical = 12.dp,
                    ),
            ) {
                LinearProgressIndicator(
                    progress = {
                        progress.progress
                    },
                    trackColor =
                        MaterialTheme.colorScheme.primary.copy(
                            alpha = 0.2f,
                        ),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                )
                if (progress.left > 50) {
                    Text(
                        pluralStringResource(
                            R.plurals.blocks_left_count,
                            progress.left.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                            Formats.convertNumber(progress.left, Locale.getDefault())
                                ?: progress.left.toString(),
                        ),
                        modifier = Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        } else if (refreshIndicatorProgress != 0.0f && !showIndefiniteLoading && isConnected && isNetworkConnected) {
            LinearProgressIndicator(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                progress = {
                    refreshIndicatorProgress
                },
                trackColor =
                    MaterialTheme.colorScheme.primary.copy(
                        alpha = 0.2f,
                    ),
            )
        } else {
            LinearProgressIndicator(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                trackColor =
                    MaterialTheme.colorScheme.primary.copy(
                        alpha = 0.2f,
                    ),
            )
        }
    }
}
