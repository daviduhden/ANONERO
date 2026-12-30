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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import dev.uhden.ui.components.SettingsGroup
import dev.uhden.ui.components.SettingsSwitchItem
import dev.uhden.ui.components.walletContentWidth
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
import dev.uhden.util.LwsConfig
import dev.uhden.util.LwsConsentApproval
import dev.uhden.util.LwsValidationError
import dev.uhden.util.WALLET_PREFERENCES
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import org.koin.core.qualifier.named

private class LwsBaseline(
    val editor: LwsConfig,
    val session: LwsConfig?,
)

/** Editor values are never evidence that a session was authorized. */
private suspend fun readBaseline(
    prefs: android.content.SharedPreferences,
    profile: WalletProfile,
): LwsBaseline =
    withContext(Dispatchers.IO) {
        val session = LwsConfig.loadForSession(prefs, profile)
        LwsBaseline(session ?: LwsConfig.load(prefs, profile), session)
    }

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
    if (locked) return
    val profile by walletState.profile.collectAsState(initial = WalletSession.profile)
    val wallet = WalletManager.instance?.wallet
    val stateKey = profile to wallet
    val scope = rememberCoroutineScope()
    var baseline by remember(stateKey) { mutableStateOf<LwsBaseline?>(null) }
    LaunchedEffect(stateKey) { baseline = readBaseline(prefs, profile) }
    val loaded = baseline
    if (loaded == null) {
        LinearProgressIndicator(modifier = modifier.fillMaxWidth())
        return
    }
    val previous = loaded.editor
    val repair = loaded.session == null
    val transport by transportController.config.collectAsState()
    val lightWallet by walletState.lightWallet.collectAsStateWithLifecycle()
    var saving by remember(stateKey) { mutableStateOf(false) }
    var enabled by remember(stateKey, loaded) { mutableStateOf(previous.enabled) }
    var host by remember(stateKey, loaded) { mutableStateOf(previous.host) }
    var portText by remember(stateKey, loaded) { mutableStateOf(previous.port.toString()) }
    var useTls by remember(stateKey, loaded) { mutableStateOf(previous.useTls) }
    var error by remember(stateKey) { mutableStateOf<Int?>(null) }
    var saved by remember(stateKey) { mutableStateOf(false) }
    var pendingConsent by remember(stateKey) { mutableStateOf<LwsConsentApproval?>(null) }
    val hostError = if (enabled) LwsConfig.validateHost(host) else null
    val port = parseNetworkPort(portText)
    val candidate =
        if (enabled && port != null && hostError == null) {
            LwsConfig(true, LwsConfig.normalizeHost(host), port, useTls)
        } else {
            null
        }
    val incompatibility =
        candidate?.let {
            LwsConfig.validate(it.host, it.port, it.useTls) ?: LwsConfig.validateTransport(it, transport)
        }
    val valid = !enabled || (candidate != null && incompatibility == null)
    val modified = repair || enabled != previous.enabled || (enabled && candidate != previous)

    fun clearFeedback() {
        error = null
        saved = false
    }

    LaunchedEffect(transport) {
        val consent = pendingConsent
        if (consent != null && !consent.transport.sameRoute(transport)) {
            pendingConsent = null
            error = R.string.lws_error_transport_changed
        }
    }
    BackHandler {
        if (pendingConsent != null) {
            pendingConsent = null
        } else if (!saving) {
            onBackPress()
        }
    }

    fun persist(
        config: LwsConfig,
        consent: LwsConsentApproval?,
    ) {
        if (saving || walletState.backgroundSync || walletState.backgroundSyncRunning || walletState.backgroundSyncFaulted) return
        val currentWallet = wallet
        if (profile != WalletSession.profile || currentWallet == null || WalletManager.instance?.wallet !== currentWallet) {
            error = R.string.lws_error_session_changed
            return
        }
        saving = true
        pendingConsent = null
        scope.launch {
            try {
                withContext(NonCancellable) {
                    handler.saveLwsSettings(profile, currentWallet, config, consent)
                }
                val result = readBaseline(prefs, profile)
                if (walletState.backgroundSync || profile != WalletSession.profile || WalletManager.instance?.wallet !== currentWallet) {
                    return@launch
                }
                baseline = result
                saved = result.session == config
                error = if (saved) null else R.string.lws_error_consent_changed
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                baseline = readBaseline(prefs, profile)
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
        if (saving || !valid || !modified) return
        clearFeedback()
        if (!enabled) {
            // An explicit disabled save also repairs incomplete preferences without using a draft host.
            persist(previous.copy(enabled = false), null)
            return
        }
        val next = candidate ?: return
        if (repair || LwsConfig.requiresConsent(previous, next)) {
            pendingConsent = LwsConsentApproval(previous, next, transport)
        } else {
            persist(next, null)
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.lws_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBackPress, enabled = !saving) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .walletContentWidth()
                    .imePadding(),
            contentPadding = PaddingValues(WalletLayout.gutter),
            verticalArrangement = Arrangement.spacedBy(WalletLayout.gutter),
        ) {
            item {
                SettingsGroup(stringResource(R.string.network_status)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(WalletLayout.gutter),
                        verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
                    ) {
                        Text(
                            stringResource(
                                R.string.network_mode_status,
                                stringResource(transport.mode.labelRes),
                                stringResource(transport.nodeNetwork.labelRes()),
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        val state = backendState(loaded.session, lightWallet)
                        state.notice?.let { NetworkWarning(it) }
                        if (!repair) {
                            Text(
                                stringResource(
                                    R.string.network_lws_status,
                                    stringResource(
                                        if (previous.enabled) R.string.network_lws_enabled else R.string.network_lws_disabled,
                                    ),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
            item {
                SettingsSwitchItem(
                    title = stringResource(R.string.use_lws),
                    supporting = stringResource(R.string.lws_supporting),
                    enabled = !saving,
                    checked = enabled,
                    onCheckedChange = {
                        clearFeedback()
                        enabled = it
                    },
                )
            }
            if (enabled) {
                item {
                    OutlinedTextField(
                        enabled = !saving,
                        value = host,
                        onValueChange = {
                            clearFeedback()
                            host = it
                        },
                        label = { Text(stringResource(R.string.lws_host)) },
                        supportingText = {
                            Text(stringResource(hostError?.messageRes() ?: R.string.network_lws_host_help))
                        },
                        isError = hostError != null,
                        singleLine = true,
                        keyboardOptions =
                            KeyboardOptions(
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Next,
                            ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    OutlinedTextField(
                        enabled = !saving,
                        value = portText,
                        onValueChange = {
                            clearFeedback()
                            portText = it
                        },
                        label = { Text(stringResource(R.string.lws_port)) },
                        isError = port == null,
                        supportingText = { if (port == null) Text(stringResource(R.string.lws_error_port_range)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, keyboardType = KeyboardType.Number),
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
                            clearFeedback()
                            useTls = it
                        },
                    )
                }
                if (candidate != null) {
                    item {
                        if (incompatibility != null) {
                            NetworkWarning(incompatibility.messageRes())
                        } else {
                            Text(candidate.address, style = MaterialTheme.typography.bodyLarge, fontFamily = robotoMonoFamily)
                            Text(stringResource(R.string.lws_transport_compatible), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                item { Text(stringResource(R.string.lws_privacy_warning), style = MaterialTheme.typography.bodyMedium) }
            }
            item {
                Text(
                    stringResource(R.string.lws_restart_warning, stringResource(R.string.app_name)),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
                    if (saving) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    error?.let { NetworkWarning(it) }
                    if (saved) {
                        Text(
                            stringResource(R.string.lws_saved_restart, stringResource(R.string.app_name)),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    Button(
                        enabled = !saving && valid && modified && pendingConsent == null,
                        onClick = ::save,
                        modifier = Modifier.fillMaxWidth().heightIn(min = WalletLayout.touch),
                    ) {
                        val label =
                            when {
                                repair && !enabled -> R.string.network_lws_confirm_disabled
                                enabled -> R.string.network_lws_review
                                else -> R.string.save
                            }
                        Text(stringResource(label))
                    }
                }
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
                    style = MaterialTheme.typography.bodyLarge,
                )
            },
            confirmButton = {
                Button(
                    enabled = !saving && consent.transport.sameRoute(transport) && consent.approved == candidate && valid,
                    onClick = { persist(config, consent) },
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingConsent = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

internal fun LwsValidationError.messageRes(): Int =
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
