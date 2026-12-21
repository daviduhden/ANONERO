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

package io.anonero.ui.home.settings

import AnonNeroTheme
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.anonero.R
import io.anonero.model.WalletManager
import io.anonero.network.TransportConfig
import io.anonero.network.parseNetworkPort
import io.anonero.services.AnonWalletHandler
import io.anonero.services.WalletState
import io.anonero.ui.components.CenteredAlertDialog
import io.anonero.ui.components.SettingsSwitchItem
import io.anonero.util.LwsConfig
import io.anonero.util.LwsValidationError
import io.anonero.util.WALLET_PREFERENCES
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.core.qualifier.named

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LwsSettingsScreen(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
) {
    val prefs = koinInject<android.content.SharedPreferences>(named(WALLET_PREFERENCES))
    val handler = koinInject<AnonWalletHandler>()
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val scope = rememberCoroutineScope()
    val profile = io.anonero.util.WalletSession.profile
    val wallet = remember(profile) { WalletManager.instance?.wallet }
    var saving by remember(profile) { mutableStateOf(false) }
    // Both the editable fields and the consent baseline belong to this profile.
    val loaded = remember(profile) { LwsConfig.load(prefs, profile) }
    var enabled by remember(profile) { mutableStateOf(loaded.enabled) }
    var host by remember(profile) { mutableStateOf(loaded.host) }
    var portText by remember(profile) { mutableStateOf(loaded.port.toString()) }
    var useTls by remember(profile) { mutableStateOf(loaded.useTls) }
    var error by remember(profile) { mutableStateOf<Int?>(null) }
    var saved by remember(profile) { mutableStateOf(false) }
    var pendingConfig by remember(profile) { mutableStateOf<LwsConfig?>(null) }
    val transport = TransportConfig.load(prefs)
    val parsedPort = parseNetworkPort(portText)
    val transportCompatible =
        parsedPort != null && LwsConfig.validate(host, parsedPort, useTls) == null &&
            LwsConfig.validateTransport(LwsConfig(true, host, parsedPort, useTls), transport) == null

    LaunchedEffect(locked) {
        if (locked) pendingConfig = null
    }
    BackHandler { onBackPress() }
    BackHandler(enabled = pendingConfig != null) { pendingConfig = null }

    fun persist(
        config: LwsConfig,
        confirmed: Boolean,
    ) {
        if (saving || walletState.backgroundSync || walletState.backgroundSyncRunning) return
        saving = true
        scope.launch {
            try {
                handler.saveLwsSettings(profile, checkNotNull(wallet), config, confirmed)
                host = config.host
                portText = config.port.toString()
                useTls = config.useTls
                saved = true
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = R.string.network_status_error
            } finally {
                saving = false
            }
        }
    }

    fun save() {
        error = null
        saved = false
        if (!enabled) {
            // Disabling must work even when the editor contains an invalid endpoint.
            val previous = LwsConfig.load(prefs, profile)
            val disabled =
                if (parsedPort == null) {
                    previous.copy(enabled = false)
                } else {
                    LwsConfig(false, host.trim(), parsedPort, useTls)
                }
            persist(disabled, confirmed = false)
            return
        }
        val port = parsedPort
        if (port == null) {
            error = R.string.lws_error_port_range
            return
        }
        val candidate = LwsConfig(true, host.trim(), port, useTls)
        val validation = LwsConfig.validate(host, port, useTls)
        if (validation != null) {
            error = validation.messageRes()
            return
        }
        val compatibility = LwsConfig.validateTransport(candidate, TransportConfig.load(prefs))
        if (compatibility != null) {
            error = compatibility.messageRes()
            return
        }
        val isNewServer = LwsConfig.requiresConsent(LwsConfig.load(prefs, profile), candidate)
        if (isNewServer) {
            pendingConfig = candidate
        } else {
            persist(candidate, confirmed = false)
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.lws_title)) },
                navigationIcon = {
                    IconButton(onClick = onBackPress) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                actions = {
                    TextButton(enabled = !saving, onClick = { save() }) { Text(stringResource(R.string.save)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SettingsSwitchItem(
                    title = stringResource(R.string.use_lws),
                    supporting = stringResource(R.string.lws_supporting),
                    enabled = !saving,
                    checked = enabled,
                    onCheckedChange = {
                        saved = false
                        error = null
                        enabled = it
                    },
                )
            }
            item {
                OutlinedTextField(
                    enabled = !saving,
                    value = host,
                    onValueChange = {
                        saved = false
                        error = null
                        host = it.trim()
                    },
                    label = { Text(stringResource(R.string.lws_host)) },
                    placeholder = { Text("lws.example.onion") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                OutlinedTextField(
                    enabled = !saving,
                    value = portText,
                    onValueChange = {
                        saved = false
                        error = null
                        portText = it
                    },
                    label = { Text(stringResource(R.string.lws_port)) },
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            imeAction = ImeAction.Done,
                            keyboardType = KeyboardType.Number,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                SettingsSwitchItem(
                    title = stringResource(R.string.lws_tls),
                    supporting = stringResource(R.string.lws_tls_supporting),
                    enabled = !saving,
                    checked = useTls,
                    onCheckedChange = {
                        saved = false
                        error = null
                        useTls = it
                    },
                )
            }
            item {
                Text(
                    text =
                        stringResource(
                            R.string.lws_transport_network,
                            stringResource(
                                when (transport.nodeNetwork) {
                                    io.anonero.network.NodeNetwork.CLEARNET -> R.string.network_clearnet
                                    io.anonero.network.NodeNetwork.ONION -> R.string.network_onion
                                    io.anonero.network.NodeNetwork.I2P -> R.string.network_i2p
                                },
                            ),
                        ),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (enabled) {
                item {
                    Text(
                        text =
                            stringResource(
                                if (transportCompatible) {
                                    R.string.lws_transport_compatible
                                } else {
                                    R.string.lws_transport_incompatible
                                },
                            ),
                        color =
                            if (transportCompatible) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            item {
                Text(
                    stringResource(R.string.lws_privacy_warning),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            item {
                Text(
                    stringResource(R.string.lws_restart_warning, stringResource(R.string.app_name)),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            error?.let { errorResource ->
                item {
                    Text(
                        stringResource(errorResource),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (saved) {
                item {
                    Text(
                        stringResource(R.string.lws_saved_restart, stringResource(R.string.app_name)),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
    if (locked) return
    pendingConfig?.let { config ->
        CenteredAlertDialog(
            onDismissRequest = { pendingConfig = null },
            title = { Text(stringResource(R.string.lws_consent_title)) },
            text = { Text("${config.address}\n\n${stringResource(R.string.lws_privacy_warning)}") },
            confirmButton = {
                TextButton(
                    onClick = {
                        persist(config, confirmed = true)
                        pendingConfig = null
                    },
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfig = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

private fun LwsValidationError.messageRes(): Int =
    when (this) {
        LwsValidationError.HOST_EMPTY -> R.string.lws_error_host_empty
        LwsValidationError.HOST_TOO_LONG -> R.string.lws_error_host_too_long
        LwsValidationError.HOST_HAS_SCHEME_OR_PORT -> R.string.lws_error_host_format
        LwsValidationError.HOST_INVALID -> R.string.lws_error_host_invalid
        LwsValidationError.PORT_RANGE -> R.string.lws_error_port_range
        LwsValidationError.NETWORK_MISMATCH -> R.string.lws_network_mismatch
        LwsValidationError.CLEARNET_REQUIRES_TLS -> R.string.lws_clearnet_requires_tls
    }

@Preview(device = "id:pixel_5")
@Composable
private fun LwsSettingsPreview() {
    AnonNeroTheme { LwsSettingsScreen() }
}
