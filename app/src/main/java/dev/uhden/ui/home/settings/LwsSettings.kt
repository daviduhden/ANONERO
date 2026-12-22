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

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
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
import dev.uhden.R
import dev.uhden.model.WalletManager
import dev.uhden.network.TransportController
import dev.uhden.network.TransportFailure
import dev.uhden.network.TransportUnavailableException
import dev.uhden.network.parseNetworkPort
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.LwsSettingsException
import dev.uhden.services.LwsSettingsFailure
import dev.uhden.services.WalletState
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.components.SettingsSwitchItem
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.util.LwsConfig
import dev.uhden.util.LwsConsentApproval
import dev.uhden.util.LwsValidationError
import dev.uhden.util.WALLET_PREFERENCES
import dev.uhden.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import org.koin.core.qualifier.named

/**
 * Profile/wallet-bound LWS editor. Loads the saved config and consent baseline; enabling
 * or changing a server requires exact consent; disabling preserves the stored endpoint;
 * edits reset on lock or session change.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LwsSettingsScreen(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
) {
    val prefs = koinInject<android.content.SharedPreferences>(named(WALLET_PREFERENCES))
    val handler = koinInject<AnonWalletHandler>()
    val transportController = koinInject<TransportController>()
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val profile by walletState.profile.collectAsState(initial = WalletSession.profile)
    val scope = rememberCoroutineScope()
    val wallet = WalletManager.instance?.wallet
    val stateKey = profile to wallet
    var saving by remember(stateKey) { mutableStateOf(false) }
    // Both the editable fields and the consent baseline belong to this profile/wallet.
    val loaded = remember(stateKey) { LwsConfig.load(prefs, profile) }
    var enabled by remember(stateKey) { mutableStateOf(loaded.enabled) }
    var host by remember(stateKey) { mutableStateOf(loaded.host) }
    var portText by remember(stateKey) { mutableStateOf(loaded.port.toString()) }
    var useTls by remember(stateKey) { mutableStateOf(loaded.useTls) }
    var error by remember(stateKey) { mutableStateOf<Int?>(null) }
    var saved by remember(stateKey) { mutableStateOf(false) }
    var pendingConsent by remember(stateKey) { mutableStateOf<LwsConsentApproval?>(null) }
    val transport by transportController.config.collectAsState()
    val parsedPort = parseNetworkPort(portText)
    val candidateHost = LwsConfig.normalizeHost(host)
    val transportCompatible =
        parsedPort != null && LwsConfig.validate(candidateHost, parsedPort, useTls) == null &&
            LwsConfig.validateTransport(LwsConfig(true, candidateHost, parsedPort, useTls), transport) == null

    fun resetFromSaved() {
        val current = LwsConfig.load(prefs, profile)
        enabled = current.enabled
        host = current.host
        portText = current.port.toString()
        useTls = current.useTls
    }

    LaunchedEffect(locked, stateKey) {
        pendingConsent = null
        error = null
        saved = false
        if (locked) resetFromSaved()
    }
    BackHandler(enabled = !locked && pendingConsent != null) { pendingConsent = null }
    BackHandler(enabled = !locked && pendingConsent == null) {
        if (!saving) onBackPress()
    }
    BackHandler(enabled = !locked && saving) { }
    if (locked) return

    fun persist(
        config: LwsConfig,
        consent: LwsConsentApproval?,
    ) {
        if (saving || walletState.backgroundSync || walletState.backgroundSyncRunning || walletState.backgroundSyncFaulted) return
        val currentWallet = wallet
        if (profile != WalletSession.profile || currentWallet == null || WalletManager.instance?.wallet !== currentWallet) {
            error = R.string.lws_error_session_changed
            resetFromSaved()
            return
        }
        saving = true
        scope.launch {
            try {
                withContext(NonCancellable) {
                    handler.saveLwsSettings(profile, currentWallet, config, consent)
                }
                host = config.host
                portText = config.port.toString()
                useTls = config.useTls
                enabled = config.enabled
                pendingConsent = null
                saved = true
                error = null
            } catch (cancelled: CancellationException) {
                pendingConsent = null
                throw cancelled
            } catch (e: Exception) {
                pendingConsent = null
                val failure = (e as? LwsSettingsException)?.failure
                if (failure == LwsSettingsFailure.SESSION_CHANGED ||
                    failure == LwsSettingsFailure.CONSENT_REQUIRED ||
                    failure == LwsSettingsFailure.CONFIG_CHANGED
                ) {
                    resetFromSaved()
                } else {
                    enabled = LwsConfig.load(prefs, profile).enabled
                }
                error =
                    if (e is IllegalArgumentException) {
                        LwsConfig.validate(config.host, config.port, config.useTls)?.messageRes()
                            ?: LwsConfig.validateTransport(config, transportController.config.value)?.messageRes()
                            ?: R.string.network_status_error
                    } else {
                        e.lwsErrorRes()
                    }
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
            persist(previous.copy(enabled = false), null)
            return
        }
        val port = parsedPort
        if (port == null) {
            error = R.string.lws_error_port_range
            return
        }
        val candidate = LwsConfig(true, candidateHost, port, useTls)
        val validation = LwsConfig.validate(candidate.host, port, useTls)
        if (validation != null) {
            error = validation.messageRes()
            return
        }
        val compatibility = LwsConfig.validateTransport(candidate, transport)
        if (compatibility != null) {
            error = compatibility.messageRes()
            return
        }
        val baseline = LwsConfig.load(prefs, profile)
        if (LwsConfig.requiresConsent(baseline, candidate)) {
            pendingConsent = LwsConsentApproval(baseline, candidate, transport)
        } else {
            persist(candidate, null)
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.lws_title)) },
                navigationIcon = {
                    IconButton(onClick = onBackPress, enabled = !saving) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                actions = {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(end = 12.dp).size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                    TextButton(enabled = !saving, onClick = { save() }) { Text(stringResource(R.string.save)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).imePadding(),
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
                if (error != null || saved) {
                    Text(
                        text =
                            if (error != null) {
                                stringResource(error!!)
                            } else {
                                stringResource(R.string.lws_saved_restart, stringResource(R.string.app_name))
                            },
                        color =
                            if (error != null) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            item {
                OutlinedTextField(
                    enabled = !saving && enabled,
                    value = host,
                    onValueChange = {
                        saved = false
                        error = null
                        host = it.trim()
                    },
                    label = { Text(stringResource(R.string.lws_host)) },
                    placeholder = { Text(stringResource(R.string.lws_host_example)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                OutlinedTextField(
                    enabled = !saving && enabled,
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
                    enabled = !saving && enabled,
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
                            stringResource(transport.nodeNetwork.labelRes()),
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
        }
    }
    pendingConsent?.let { consent ->
        val config = consent.approved
        val tlsLabel = stringResource(if (config.useTls) R.string.lws_tls_enabled else R.string.lws_tls_disabled)
        CenteredAlertDialog(
            onDismissRequest = { pendingConsent = null },
            title = { Text(stringResource(R.string.lws_consent_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.lws_consent_body,
                        stringResource(
                            R.string.lws_consent_summary,
                            config.address,
                            stringResource(consent.transport.mode.labelRes),
                            stringResource(config.network.labelRes()),
                            tlsLabel,
                        ),
                        stringResource(R.string.lws_privacy_warning),
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingConsent = null
                        persist(config, consent)
                    },
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConsent = null }) {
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
        LwsValidationError.TRANSPORT_INVALID -> R.string.lws_transport_invalid
        LwsValidationError.REMOTE_PROXY_REQUIRES_TLS -> R.string.lws_remote_proxy_requires_tls
    }

private fun Throwable.lwsErrorRes(): Int {
    if (this is LwsSettingsException) {
        return when (failure) {
            LwsSettingsFailure.SESSION_CHANGED -> R.string.lws_error_session_changed
            LwsSettingsFailure.CONSENT_REQUIRED -> R.string.lws_error_consent_changed
            LwsSettingsFailure.CONFIG_CHANGED -> R.string.lws_error_consent_changed
            LwsSettingsFailure.TRANSPORT_CHANGED -> R.string.lws_error_transport_changed
            LwsSettingsFailure.PROFILE_BUSY -> R.string.lws_error_profile_busy
            LwsSettingsFailure.PERSIST_FAILED -> R.string.lws_error_persist_failed
        }
    }
    if (this is TransportUnavailableException) {
        return when (failure) {
            TransportFailure.EXTERNAL_PROXY_UNREACHABLE -> R.string.network_error_external_proxy_unreachable
            TransportFailure.EMBEDDED_TOR_TIMEOUT -> R.string.network_error_tor_timeout
            TransportFailure.VPN_INACTIVE -> R.string.network_error_vpn
            TransportFailure.I2P_APP_MISSING -> R.string.network_error_i2p_app
            else -> R.string.network_error_apply
        }
    }
    val technicalMessage = message.orEmpty()
    LwsValidationError.entries.firstOrNull { it.technicalMessage == technicalMessage }?.let {
        return it.messageRes()
    }
    return when (technicalMessage) {
        "LWS settings require a wallet restart" -> R.string.network_lws_restart_required
        "Transport configuration changed" -> R.string.lws_error_transport_changed
        else -> R.string.network_status_error
    }
}

@Preview(device = "id:pixel_5")
@Composable
private fun LwsSettingsPreview() {
    AnonNeroTheme { LwsSettingsScreen() }
}
