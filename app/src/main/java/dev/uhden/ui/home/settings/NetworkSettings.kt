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

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.model.node.Node
import dev.uhden.model.node.NodeFields
import dev.uhden.network.NodeNetwork
import dev.uhden.network.NodeSelectionPolicy
import dev.uhden.network.TransportConfig
import dev.uhden.network.TransportController
import dev.uhden.network.TransportFailure
import dev.uhden.network.TransportMode
import dev.uhden.network.TransportState
import dev.uhden.network.TransportStatus
import dev.uhden.network.parseNetworkPort
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.SyncProgress
import dev.uhden.services.WalletState
import dev.uhden.store.NodesRepository
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.components.SettingsSectionHeader
import dev.uhden.ui.components.SettingsSwitchItem
import dev.uhden.util.Formats
import dev.uhden.util.LwsConfig
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletSession
import dev.uhden.util.nodePreferenceKey
import dev.uhden.util.safeBoolean
import dev.uhden.util.safeString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import timber.log.Timber
import java.io.IOException

enum class NetworkSettingsError(
    @StringRes val messageRes: Int,
) {
    INVALID_CONFIG(R.string.network_error_config),
    APPLY_FAILED(R.string.network_error_apply),
    NO_COMPATIBLE_NODE(R.string.network_error_no_node),
    VPN_INACTIVE(R.string.network_error_vpn),
    I2P_APP_MISSING(R.string.network_error_i2p_app),
    EXTERNAL_PROXY_UNREACHABLE(R.string.network_error_external_proxy_unreachable),
    EMBEDDED_TOR_TIMEOUT(R.string.network_error_tor_timeout),
    LWS_INCOMPATIBLE(R.string.lws_transport_incompatible),
    LWS_INVALID(R.string.lws_error_invalid_config),
    LWS_ENABLE_RESTART_REQUIRED(R.string.network_lws_enable_restart_required),
    LWS_DISABLE_RESTART_REQUIRED(R.string.network_lws_disable_restart_required),
    LWS_ACTIVE(R.string.disable_lws_restart),
}

class NetworkSettingsViewModel(
    private val prefs: SharedPreferences,
    private val transportController: TransportController,
    private val nodesRepository: NodesRepository,
    private val walletState: WalletState,
    private val walletHandler: AnonWalletHandler,
) : ViewModel() {
    private val mutation = Mutex()
    private val _nodes = MutableStateFlow<List<Node>>(emptyList())
    val nodes: StateFlow<List<Node>> = _nodes

    val config: StateFlow<TransportConfig> = transportController.config
    val transportState: StateFlow<TransportState> = transportController.state
    val walletConnection: StateFlow<Wallet.ConnectionStatus?> =
        walletState.connectionStatus.stateIn(viewModelScope, SharingStarted.Lazily, null)
    val syncProgress: StateFlow<SyncProgress?> =
        walletState.syncProgress.stateIn(viewModelScope, SharingStarted.Lazily, null)
    val lightWallet: StateFlow<Boolean> =
        walletState.lightWallet.stateIn(viewModelScope, SharingStarted.Lazily, false)

    private val daemonInfo = walletState.daemonInfo
    private val _prefsRevision = MutableStateFlow(0L)
    val prefsRevision: StateFlow<Long> = _prefsRevision
    private val prefsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            _prefsRevision.update { it + 1 }
        }

    val activeNode: StateFlow<Node?> =
        combine(_nodes, daemonInfo, walletState.profile, _prefsRevision) { nodes, daemon, profile, _ ->
            val address = daemon?.daemon ?: return@combine null
            val useTls = prefs.safeBoolean(nodePreferenceKey(NodeFields.NODE_TLS, profile), false)
            val username = prefs.safeString(nodePreferenceKey(NodeFields.RPC_USERNAME, profile), "").orEmpty()
            val password = prefs.safeString(nodePreferenceKey(NodeFields.RPC_PASSWORD, profile), "").orEmpty()
            nodes.firstOrNull {
                it.hostPort == address && it.useTls == useTls && it.username == username && it.password == password
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    private val _error = MutableLiveData<NetworkSettingsError?>()
    val error: LiveData<NetworkSettingsError?> get() = _error

    private val _busy = MutableLiveData(false)
    val busy: LiveData<Boolean> get() = _busy

    private val _draftReset = MutableStateFlow(0L)
    val draftReset: StateFlow<Long> = _draftReset

    init {
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        viewModelScope.launch {
            nodesRepository.nodesFlow.collect { _nodes.value = it }
        }
    }

    override fun onCleared() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
    }

    private fun requestDraftReset() {
        _draftReset.value = _draftReset.value + 1
    }

    /**
     * Pauses the live wallet before changing the configured transport. A saved
     * configuration can still leave the wallet disconnected if applying it fails
     * or the current backend is incompatible with the new network.
     */
    fun save(config: TransportConfig) {
        if (walletState.backgroundSync || walletState.backgroundSyncRunning) {
            _error.postValue(NetworkSettingsError.APPLY_FAILED)
            requestDraftReset()
            return
        }
        if (config.validationError() != null) {
            _error.postValue(NetworkSettingsError.INVALID_CONFIG)
            requestDraftReset()
            return
        }
        val profile = WalletSession.profile
        val manager = WalletManager.instance
        val wallet = manager?.wallet

        fun isCurrent() = WalletSession.profile == profile && WalletManager.instance === manager && manager?.wallet === wallet

        suspend fun failClosedRoute() {
            if (!isCurrent()) return
            if (wallet != null) {
                walletHandler.failClosedWalletRoute(wallet, profile)
            } else {
                walletState.setOffline(true)
                walletState.setConnectionStatus(Wallet.ConnectionStatus.ConnectionStatus_Disconnected)
                walletState.setLoading(false)
                walletState.clearSyncState()
            }
        }

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                mutation.withLock {
                    _busy.postValue(true)
                    _error.postValue(null)
                    try {
                        if (!isCurrent()) {
                            requestDraftReset()
                            return@withLock
                        }
                        if (walletState.backgroundSync || walletState.backgroundSyncRunning || walletState.backgroundSyncFaulted) {
                            _error.postValue(NetworkSettingsError.APPLY_FAILED)
                            requestDraftReset()
                            return@withLock
                        }
                        if (config.validationError() != null) {
                            _error.postValue(NetworkSettingsError.INVALID_CONFIG)
                            requestDraftReset()
                            return@withLock
                        }
                        val lws = LwsConfig.load(prefs, profile)
                        if (lws.enabled) {
                            if (LwsConfig.validate(lws.host, lws.port, lws.useTls) != null) {
                                _error.postValue(NetworkSettingsError.LWS_INVALID)
                                requestDraftReset()
                                return@withLock
                            }
                            if (LwsConfig.validateTransport(lws, config) != null) {
                                _error.postValue(NetworkSettingsError.LWS_INCOMPATIBLE)
                                requestDraftReset()
                                return@withLock
                            }
                        }
                        val walletNetwork = AnonConfig.getNetworkType()

                        fun selectedNodeFor(current: TransportConfig): Node? {
                            val active = activeNode.value
                            return if (current.autoSelectNode) {
                                NodeSelectionPolicy.select(_nodes.value, current, walletNetwork, active)
                            } else {
                                active?.takeIf { NodeSelectionPolicy.accepts(current, it, walletNetwork) }
                            }
                        }
                        val offlineSigner =
                            wallet != null &&
                                !lws.enabled &&
                                !wallet.isLightWallet &&
                                activeNode.value == null &&
                                prefs
                                    .safeString(nodePreferenceKey(NodeFields.RPC_HOST, profile), "")
                                    .orEmpty()
                                    .isBlank()
                        if (wallet != null) {
                            // Cancellation while waiting for a replacement route must leave
                            // callbacks and foreground operations offline as well as wallet2.
                            walletState.setOffline(true)
                            walletState.setConnectionStatus(Wallet.ConnectionStatus.ConnectionStatus_Disconnected)
                            walletState.setLoading(false)
                            wallet.pauseRefresh()
                            wallet.setOffline(true)
                        }
                        walletHandler.saveTransportConfig(config, profile).getOrThrow()
                        if (!isCurrent()) {
                            requestDraftReset()
                            return@withLock
                        }
                        val currentLws = LwsConfig.load(prefs, profile)
                        val lwsActive = currentLws.enabled && wallet?.isLightWallet == true
                        val lwsPendingEnable = currentLws.enabled && wallet != null && wallet.isLightWallet != true
                        val lwsPendingDisable = !currentLws.enabled && wallet?.isLightWallet == true
                        if (lwsPendingEnable || lwsPendingDisable) {
                            _error.postValue(
                                if (lwsPendingEnable) {
                                    NetworkSettingsError.LWS_ENABLE_RESTART_REQUIRED
                                } else {
                                    NetworkSettingsError.LWS_DISABLE_RESTART_REQUIRED
                                },
                            )
                            requestDraftReset()
                            return@withLock
                        }
                        // The transport is now saved. If the active LWS endpoint belongs to a
                        // different network, keep the wallet offline instead of reusing the old
                        // transport or connecting directly.
                        if (lwsActive && LwsConfig.validateTransport(currentLws, config) != null) {
                            _error.postValue(NetworkSettingsError.LWS_INCOMPATIBLE)
                            requestDraftReset()
                            return@withLock
                        }
                        if (wallet != null) {
                            if (lwsActive) {
                                walletHandler.reapplyLightWallet(wallet, profile)
                            } else {
                                val selected = selectedNodeFor(config)
                                if (selected != null) {
                                    walletHandler.connectRpcNode(selected, wallet, profile)
                                } else {
                                    // Keep the saved transport but leave the wallet offline until a
                                    // compatible node is added or selected for the new network.
                                    failClosedRoute()
                                    walletState.setOffline(true)
                                    walletState.setConnectionStatus(
                                        Wallet.ConnectionStatus.ConnectionStatus_Disconnected,
                                    )
                                    walletState.clearSyncState()
                                    if (!offlineSigner) {
                                        _error.postValue(NetworkSettingsError.NO_COMPATIBLE_NODE)
                                        requestDraftReset()
                                        return@withLock
                                    }
                                }
                            }
                        }
                        walletState.setLoading(false)
                    } catch (e: CancellationException) {
                        withContext(NonCancellable) { failClosedRoute() }
                        requestDraftReset()
                        throw e
                    } catch (e: Exception) {
                        if (!isCurrent()) {
                            requestDraftReset()
                            return@withLock
                        }
                        failClosedRoute()
                        Timber.tag("NetworkSettings").w("Transport change failed")
                        _error.postValue(errorFor(e))
                        requestDraftReset()
                    } finally {
                        _busy.postValue(false)
                    }
                }
            }
        }
    }

    fun selectNode(node: Node) {
        if (walletState.backgroundSync || walletState.backgroundSyncRunning) {
            _error.postValue(NetworkSettingsError.APPLY_FAILED)
            return
        }
        val profile = WalletSession.profile
        val wallet = WalletManager.instance?.wallet

        suspend fun failClosedRoute() {
            if (WalletSession.profile != profile || WalletManager.instance?.wallet !== wallet) return
            if (wallet != null) {
                walletHandler.failClosedWalletRoute(wallet, profile)
            } else {
                walletState.setOffline(true)
                walletState.setConnectionStatus(Wallet.ConnectionStatus.ConnectionStatus_Disconnected)
                walletState.setLoading(false)
                walletState.clearSyncState()
            }
        }

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                mutation.withLock {
                    _busy.postValue(true)
                    _error.postValue(null)
                    try {
                        if (WalletSession.profile != profile || WalletManager.instance?.wallet !== wallet) return@withLock
                        if (walletState.backgroundSync || walletState.backgroundSyncRunning || walletState.backgroundSyncFaulted) {
                            _error.postValue(NetworkSettingsError.APPLY_FAILED)
                            return@withLock
                        }
                        // An active light wallet must not be pointed at a full node. The LWS toggle takes
                        // effect on restart, so refuse instead of changing trust or the backend.
                        if (LwsConfig.load(prefs, profile).enabled || wallet?.isLightWallet == true) {
                            _error.postValue(NetworkSettingsError.LWS_ACTIVE)
                            return@withLock
                        }
                        if (!NodeSelectionPolicy.accepts(config.value, node, AnonConfig.getNetworkType())) {
                            _error.postValue(NetworkSettingsError.NO_COMPATIBLE_NODE)
                            return@withLock
                        }

                        walletHandler.connectRpcNode(node, wallet, profile)
                        _error.postValue(null)
                    } catch (e: CancellationException) {
                        withContext(NonCancellable) { failClosedRoute() }
                        throw e
                    } catch (e: Exception) {
                        failClosedRoute()
                        Timber.tag("NetworkSettings").w("Node selection failed")
                        _error.postValue(errorFor(e))
                    } finally {
                        _busy.postValue(false)
                    }
                }
            }
        }
    }

    fun savePreferences(
        autoSelectNode: Boolean? = null,
        preferTrustedNode: Boolean? = null,
    ) {
        if (walletState.backgroundSync || walletState.backgroundSyncRunning) {
            _error.postValue(NetworkSettingsError.APPLY_FAILED)
            return
        }
        val profile = WalletSession.profile
        val manager = WalletManager.instance
        val wallet = manager?.wallet
        viewModelScope.launch(Dispatchers.IO) {
            mutation.withLock {
                _busy.postValue(true)
                try {
                    _error.postValue(null)
                    if (WalletSession.profile != profile || WalletManager.instance !== manager || manager?.wallet !== wallet) {
                        return@withLock
                    }
                    if (walletState.backgroundSync || walletState.backgroundSyncRunning || walletState.backgroundSyncFaulted) {
                        _error.postValue(NetworkSettingsError.APPLY_FAILED)
                        return@withLock
                    }
                    val current = transportController.config.value
                    val result =
                        walletHandler.saveTransportConfig(
                            current.copy(
                                autoSelectNode = autoSelectNode ?: current.autoSelectNode,
                                preferTrustedNode = preferTrustedNode ?: current.preferTrustedNode,
                            ),
                            profile,
                        )
                    result.onFailure { e ->
                        if (WalletSession.profile == profile && WalletManager.instance?.wallet === wallet) {
                            if (wallet != null) {
                                walletHandler.failClosedWalletRoute(wallet, profile)
                            } else {
                                walletState.setOffline(true)
                                walletState.setConnectionStatus(
                                    Wallet.ConnectionStatus.ConnectionStatus_Disconnected,
                                )
                                walletState.setLoading(false)
                                walletState.clearSyncState()
                            }
                        }
                        _error.postValue(errorFor(e))
                    }
                } finally {
                    _busy.postValue(false)
                }
            }
        }
    }

    fun isI2pJavaInstalled(): Boolean = transportController.isI2pJavaInstalled()

    fun lwsConfig(profile: WalletProfile): LwsConfig = LwsConfig.load(prefs, profile)

    private fun errorFor(e: Throwable): NetworkSettingsError =
        when (e) {
            is dev.uhden.network.TransportUnavailableException -> {
                when (e.failure) {
                    TransportFailure.VPN_INACTIVE -> NetworkSettingsError.VPN_INACTIVE
                    TransportFailure.I2P_APP_MISSING -> NetworkSettingsError.I2P_APP_MISSING
                    TransportFailure.EXTERNAL_PROXY_UNREACHABLE -> NetworkSettingsError.EXTERNAL_PROXY_UNREACHABLE
                    TransportFailure.EMBEDDED_TOR_TIMEOUT -> NetworkSettingsError.EMBEDDED_TOR_TIMEOUT
                    else -> NetworkSettingsError.APPLY_FAILED
                }
            }

            is IllegalArgumentException -> {
                NetworkSettingsError.INVALID_CONFIG
            }

            is IOException -> {
                NetworkSettingsError.APPLY_FAILED
            }

            else -> {
                NetworkSettingsError.APPLY_FAILED
            }
        }
}

internal val TransportMode.labelRes: Int
    get() =
        when (this) {
            TransportMode.EMBEDDED_TOR -> R.string.network_embedded_tor
            TransportMode.ORBOT -> R.string.network_orbot
            TransportMode.INVIZIBLE_TOR -> R.string.network_invizible_tor
            TransportMode.SYSTEM_VPN -> R.string.network_system_vpn
            TransportMode.I2PD -> R.string.network_i2pd
            TransportMode.INVIZIBLE_I2P -> R.string.network_invizible_i2p
            TransportMode.I2P_JAVA -> R.string.network_i2p_java
            TransportMode.CUSTOM_PROXY -> R.string.network_custom_proxy
        }

private fun TransportStatus.labelRes(): Int =
    when (this) {
        TransportStatus.STOPPED -> R.string.network_status_stopped
        TransportStatus.READY -> R.string.network_status_ready
        TransportStatus.UNAVAILABLE -> R.string.network_status_unavailable
        TransportStatus.ERROR -> R.string.network_status_error
    }

internal fun NodeNetwork.labelRes(): Int =
    when (this) {
        NodeNetwork.CLEARNET -> R.string.network_clearnet
        NodeNetwork.ONION -> R.string.network_onion
        NodeNetwork.I2P -> R.string.network_i2p
    }

private fun dev.uhden.util.LwsValidationError.messageResForUi(): Int =
    when (this) {
        dev.uhden.util.LwsValidationError.HOST_EMPTY -> R.string.lws_error_host_empty
        dev.uhden.util.LwsValidationError.HOST_TOO_LONG -> R.string.lws_error_host_too_long
        dev.uhden.util.LwsValidationError.HOST_HAS_SCHEME_OR_PORT -> R.string.lws_error_host_format
        dev.uhden.util.LwsValidationError.HOST_INVALID -> R.string.lws_error_host_invalid
        dev.uhden.util.LwsValidationError.PORT_RANGE -> R.string.lws_error_port_range
        dev.uhden.util.LwsValidationError.NETWORK_MISMATCH -> R.string.lws_network_mismatch
        dev.uhden.util.LwsValidationError.CLEARNET_REQUIRES_TLS -> R.string.lws_clearnet_requires_tls
        dev.uhden.util.LwsValidationError.TRANSPORT_INVALID -> R.string.lws_transport_invalid
        dev.uhden.util.LwsValidationError.REMOTE_PROXY_REQUIRES_TLS -> R.string.lws_remote_proxy_requires_tls
    }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NetworkSettings(
    onBackPress: () -> Unit,
    onManageNodes: () -> Unit,
    onManageLws: () -> Unit,
    modifier: Modifier = Modifier,
    transportOnly: Boolean = false,
    onShowTorLogs: (() -> Unit)? = null,
) {
    val viewModel = koinViewModel<NetworkSettingsViewModel>()
    val context = LocalContext.current
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    var showI2pDownloadWarning by remember { mutableStateOf(false) }
    LaunchedEffect(locked) {
        if (locked) showI2pDownloadWarning = false
    }
    val config by viewModel.config.collectAsState()
    val transport by viewModel.transportState.collectAsState()
    val walletConnection by viewModel.walletConnection.collectAsState()
    val syncProgress by viewModel.syncProgress.collectAsState()
    val nodes by viewModel.nodes.collectAsState()
    val activeNode by viewModel.activeNode.collectAsState()
    val error by viewModel.error.observeAsState(null)
    val busy by viewModel.busy.observeAsState(false)
    val lightWallet by viewModel.lightWallet.collectAsState()
    val draftReset by viewModel.draftReset.collectAsState()
    val prefsRevision by viewModel.prefsRevision.collectAsState()
    var selectedMode by remember { mutableStateOf(config.mode) }
    var hostDrafts by remember { mutableStateOf(mapOf(config.mode to config.proxyHost)) }
    var portDrafts by remember {
        mutableStateOf(mapOf(config.mode to (config.proxyPort.takeIf { it > 0 }?.toString() ?: "")))
    }
    var customNetwork by remember { mutableStateOf(config.customNodeNetwork) }
    LaunchedEffect(config.mode, config.proxyHost, config.proxyPort, config.customNodeNetwork, draftReset) {
        selectedMode = config.mode
        hostDrafts = mapOf(config.mode to config.proxyHost)
        portDrafts = mapOf(config.mode to (config.proxyPort.takeIf { it > 0 }?.toString() ?: ""))
        customNetwork = config.customNodeNetwork
    }
    val host = hostDrafts[selectedMode].orEmpty()
    val port = portDrafts[selectedMode].orEmpty()
    val i2pJavaInstalled by
        produceState(initialValue = false) {
            value = withContext(Dispatchers.IO) { viewModel.isI2pJavaInstalled() }
        }
    val profile by walletState.profile.collectAsState(initial = WalletSession.profile)
    val lws = remember(profile, prefsRevision) { viewModel.lwsConfig(profile) }
    val lwsCompatibility =
        if (lws.enabled) LwsConfig.validateTransport(lws, config) else null

    BackHandler(enabled = busy) { }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_network_nodes)) },
                actions = {
                    onShowTorLogs?.let { showLogs ->
                        TextButton(onClick = showLogs, enabled = !busy) {
                            Text(stringResource(R.string.tor_logs))
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBackPress, enabled = !busy) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        text = stringResource(R.string.network_status),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text =
                            stringResource(
                                R.string.network_mode_status,
                                stringResource(transport.mode.labelRes),
                                stringResource(transport.status.labelRes()),
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    activeNode?.let {
                        Text(
                            text = stringResource(R.string.network_active_node, it.name ?: it.hostPort),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Text(
                        text = stringResource(R.string.network_node_network, stringResource(config.nodeNetwork.labelRes())),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text =
                            stringResource(
                                if (lightWallet) R.string.network_lws_status else R.string.network_rpc_status,
                                if (walletConnection == Wallet.ConnectionStatus.ConnectionStatus_Connected) {
                                    stringResource(R.string.network_rpc_connected)
                                } else {
                                    stringResource(R.string.disconnected)
                                },
                            ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    error?.let {
                        Text(
                            text = stringResource(it.messageRes),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (busy) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                }
            }
            item { HorizontalDivider() }
            item { SettingsSectionHeader(stringResource(R.string.network_transport)) }
            items(TransportMode.entries.toList()) { mode ->
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = mode == selectedMode,
                                enabled = !busy,
                                role = Role.RadioButton,
                                onClick = { selectedMode = mode },
                            ).padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = mode == selectedMode,
                        onClick = null,
                        enabled = !busy,
                    )
                    Column(Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp)) {
                        Text(
                            text = stringResource(mode.labelRes),
                            style = MaterialTheme.typography.bodyLarge,
                            color =
                                if (mode == selectedMode) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                        )
                        if (mode == config.mode) {
                            Text(
                                text = stringResource(R.string.a11y_selected),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            item {
                Column(Modifier.fillMaxWidth()) {
                    error?.let {
                        Text(
                            text = stringResource(it.messageRes),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    TextButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        onClick = {
                            viewModel.save(
                                config.copy(
                                    mode = selectedMode,
                                    proxyHost = host,
                                    proxyPort = parseNetworkPort(port) ?: 0,
                                    customNodeNetwork = customNetwork,
                                ),
                            )
                        },
                    ) {
                        Text(stringResource(R.string.network_apply), textAlign = TextAlign.Center)
                    }
                }
            }
            if (selectedMode.requiresProxy && !selectedMode.usesEmbeddedTor) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        OutlinedTextField(
                            value = host,
                            onValueChange = { hostDrafts = hostDrafts + (selectedMode to it) },
                            label = { Text(stringResource(R.string.network_proxy_host)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = port,
                            onValueChange = { portDrafts = portDrafts + (selectedMode to it) },
                            label = { Text(stringResource(R.string.network_proxy_port)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = stringResource(R.string.network_proxy_external_hint),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        if (selectedMode == TransportMode.CUSTOM_PROXY) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NodeNetwork.entries.forEach { network ->
                                    FilterChip(
                                        selected = customNetwork == network,
                                        onClick = { customNetwork = network },
                                        label = { Text(stringResource(network.labelRes())) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (selectedMode == TransportMode.SYSTEM_VPN) {
                item {
                    Text(
                        text = stringResource(R.string.network_warning_vpn_clearnet),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                if (transport.status == TransportStatus.UNAVAILABLE) {
                    item {
                        Text(
                            text = stringResource(R.string.network_warning_vpn, stringResource(R.string.app_name)),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            if (selectedMode.isI2p) {
                item {
                    Text(
                        text = stringResource(R.string.network_warning_i2p),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            if (selectedMode == TransportMode.I2P_JAVA) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(stringResource(R.string.network_i2p_java_instructions, stringResource(R.string.app_name)))
                        if (!i2pJavaInstalled) {
                            Text(
                                text = stringResource(R.string.network_i2p_java_missing),
                                color = MaterialTheme.colorScheme.error,
                            )
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    if (!locked) showI2pDownloadWarning = true
                                },
                            ) {
                                Text(stringResource(R.string.network_i2p_java_open), textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
            if (selectedMode == TransportMode.CUSTOM_PROXY) {
                item {
                    Text(
                        text = stringResource(R.string.network_warning_custom),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            item { HorizontalDivider() }
            item {
                SettingsSwitchItem(
                    title = stringResource(R.string.network_auto_select),
                    checked = config.autoSelectNode,
                    enabled = !busy,
                    onCheckedChange = { viewModel.savePreferences(autoSelectNode = it) },
                )
            }
            item {
                SettingsSwitchItem(
                    title = stringResource(R.string.network_prefer_trusted),
                    checked = config.preferTrustedNode,
                    enabled = !busy,
                    onCheckedChange = { viewModel.savePreferences(preferTrustedNode = it) },
                )
            }
            if (!transportOnly) {
                item { SettingsSectionHeader(stringResource(R.string.network_lws)) }
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(
                            text =
                                stringResource(
                                    if (lws.enabled) R.string.network_lws_enabled else R.string.network_lws_disabled,
                                ),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        if (lws.enabled && !lightWallet) {
                            Text(
                                text = stringResource(R.string.network_lws_pending_enable),
                                color = MaterialTheme.colorScheme.tertiary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (!lws.enabled && lightWallet) {
                            Text(
                                text = stringResource(R.string.network_lws_pending_disable),
                                color = MaterialTheme.colorScheme.tertiary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (lws.enabled) {
                            Text(lws.address, style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = stringResource(R.string.network_node_network, stringResource(lws.network.labelRes())),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (lwsCompatibility != null) {
                                Text(
                                    text = stringResource(lwsCompatibility.messageResForUi()),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            syncProgress?.let {
                                Text(
                                    text =
                                        pluralStringResource(
                                            R.plurals.blocks_left_count,
                                            it.left.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                                            Formats.convertNumber(it.left, java.util.Locale.getDefault()) ?: it.left.toString(),
                                        ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.lws_privacy_warning),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = onManageLws) {
                            Text(stringResource(R.string.network_lws_configure), textAlign = TextAlign.Center)
                        }
                    }
                }
                item { SettingsSectionHeader(stringResource(R.string.network_nodes)) }
                val visibleNodes =
                    NodeSelectionPolicy.compatibleNodes(
                        nodes,
                        config,
                        AnonConfig.getNetworkType(),
                    )
                if (visibleNodes.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.network_no_nodes),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
                items(visibleNodes) { node ->
                    val isActiveNode = activeNode == node
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = isActiveNode,
                                    enabled = !busy,
                                    role = Role.RadioButton,
                                    onClick = { viewModel.selectNode(node) },
                                ).padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isActiveNode,
                            onClick = null,
                            enabled = !busy,
                        )
                        Column(Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp)) {
                            Text(
                                text = node.name ?: node.hostPort,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text =
                                    stringResource(
                                        R.string.network_node_summary,
                                        node.hostPort,
                                        stringResource(node.network.labelRes()),
                                    ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (node.trusted) {
                                Text(stringResource(R.string.network_trusted), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                item {
                    TextButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = onManageNodes) {
                        Text(stringResource(R.string.network_manage_nodes), textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
    if (showI2pDownloadWarning && !locked) {
        CenteredAlertDialog(
            onDismissRequest = { showI2pDownloadWarning = false },
            title = { Text(stringResource(R.string.network_i2p_external_browser_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.network_i2p_external_browser_warning,
                        stringResource(R.string.app_name),
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showI2pDownloadWarning = false
                        if (!locked && !walletState.backgroundSync && !walletState.backgroundSyncRunning) {
                            val uri = "https://geti2p.net/en/download".toUri()
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            }.onFailure { e ->
                                if (e is ActivityNotFoundException) {
                                    Timber.tag("NetworkSettings").w("No browser for I2P download")
                                }
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.network_i2p_external_browser_open))
                }
            },
            dismissButton = {
                TextButton(onClick = { showI2pDownloadWarning = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
