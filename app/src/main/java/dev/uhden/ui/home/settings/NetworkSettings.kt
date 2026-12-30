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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import dev.uhden.network.TransportConfigError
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
import dev.uhden.ui.components.SettingsGroup
import dev.uhden.ui.components.SettingsSwitchItem
import dev.uhden.ui.components.WalletProgressIndicator
import dev.uhden.ui.components.walletContentWidth
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
import dev.uhden.util.LwsConfig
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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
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
    LWS_REPAIR(R.string.network_lws_repair),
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
    val lightWallet: StateFlow<Boolean> = walletState.lightWallet

    private val daemonInfo = walletState.daemonInfo
    private val _prefsRevision = MutableStateFlow(0L)
    val prefsRevision: StateFlow<Long> = _prefsRevision
    private val prefsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            _prefsRevision.update { it + 1 }
        }

    internal val backend =
        backendSnapshots(prefs, walletState.profile, _prefsRevision)
            .stateIn(viewModelScope, SharingStarted.Lazily, null)

    val activeNode: StateFlow<Node?> =
        combine(_nodes, daemonInfo, walletState.profile, _prefsRevision) { nodes, daemon, profile, _ ->
            val address = daemon?.daemon ?: return@combine null
            val useTls = prefs.safeBoolean(nodePreferenceKey(NodeFields.NODE_TLS, profile), false)
            val username = prefs.safeString(nodePreferenceKey(NodeFields.RPC_USERNAME, profile), "").orEmpty()
            val password = prefs.safeString(nodePreferenceKey(NodeFields.RPC_PASSWORD, profile), "").orEmpty()
            nodes.firstOrNull {
                it.hostPort == address && it.useTls == useTls && it.username == username && it.password == password
            }
        }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.Lazily, null)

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

    // A second tap must not enqueue a stale edit behind an in-flight network operation.
    private fun launchMutation(action: suspend () -> Unit) {
        viewModelScope.launch {
            if (!mutation.tryLock()) return@launch
            try {
                _busy.value = true
                _error.value = null
                withContext(Dispatchers.IO) { action() }
            } finally {
                _busy.value = false
                mutation.unlock()
            }
        }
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

        launchMutation {
            try {
                if (!isCurrent()) {
                    requestDraftReset()
                    return@launchMutation
                }
                if (walletState.backgroundSync || walletState.backgroundSyncRunning || walletState.backgroundSyncFaulted) {
                    _error.postValue(NetworkSettingsError.APPLY_FAILED)
                    requestDraftReset()
                    return@launchMutation
                }
                if (config.validationError() != null) {
                    _error.postValue(NetworkSettingsError.INVALID_CONFIG)
                    requestDraftReset()
                    return@launchMutation
                }
                val lws = LwsConfig.loadForSession(prefs, profile)
                if (lws == null) {
                    failClosedRoute()
                    _error.postValue(NetworkSettingsError.LWS_REPAIR)
                    requestDraftReset()
                    return@launchMutation
                }
                if (lws.enabled) {
                    if (LwsConfig.validate(lws.host, lws.port, lws.useTls) != null) {
                        _error.postValue(NetworkSettingsError.LWS_INVALID)
                        requestDraftReset()
                        return@launchMutation
                    }
                    if (LwsConfig.validateTransport(lws, config) != null) {
                        _error.postValue(NetworkSettingsError.LWS_INCOMPATIBLE)
                        requestDraftReset()
                        return@launchMutation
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
                walletHandler.saveTransportConfig(config, profile, wallet, reapply = true).getOrThrow()
                if (!isCurrent()) {
                    requestDraftReset()
                    return@launchMutation
                }
                val currentLws = LwsConfig.loadForSession(prefs, profile)
                if (currentLws == null) {
                    failClosedRoute()
                    _error.postValue(NetworkSettingsError.LWS_REPAIR)
                    requestDraftReset()
                    return@launchMutation
                }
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
                    return@launchMutation
                }
                // The transport is now saved. If the active LWS endpoint belongs to a
                // different network, keep the wallet offline instead of reusing the old
                // transport or connecting directly.
                if (lwsActive && LwsConfig.validateTransport(currentLws, config) != null) {
                    _error.postValue(NetworkSettingsError.LWS_INCOMPATIBLE)
                    requestDraftReset()
                    return@launchMutation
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
                                return@launchMutation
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
                    return@launchMutation
                }
                failClosedRoute()
                Timber.tag("NetworkSettings").w("Transport change failed")
                _error.postValue(errorFor(e))
                requestDraftReset()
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

        launchMutation {
            try {
                if (WalletSession.profile != profile || WalletManager.instance?.wallet !== wallet) return@launchMutation
                if (walletState.backgroundSync || walletState.backgroundSyncRunning || walletState.backgroundSyncFaulted) {
                    _error.postValue(NetworkSettingsError.APPLY_FAILED)
                    return@launchMutation
                }
                // An active light wallet must not be pointed at a full node. The LWS toggle takes
                // effect on restart, so refuse instead of changing trust or the backend.
                val savedLws = LwsConfig.loadForSession(prefs, profile)
                if (savedLws == null) {
                    failClosedRoute()
                    _error.postValue(NetworkSettingsError.LWS_REPAIR)
                    return@launchMutation
                }
                if (savedLws.enabled || wallet?.isLightWallet == true) {
                    _error.postValue(NetworkSettingsError.LWS_ACTIVE)
                    return@launchMutation
                }
                if (!NodeSelectionPolicy.accepts(config.value, node, AnonConfig.getNetworkType())) {
                    _error.postValue(NetworkSettingsError.NO_COMPATIBLE_NODE)
                    return@launchMutation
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
        launchMutation {
            if (WalletSession.profile != profile || WalletManager.instance !== manager || manager?.wallet !== wallet) {
                return@launchMutation
            }
            if (walletState.backgroundSync || walletState.backgroundSyncRunning || walletState.backgroundSyncFaulted) {
                _error.postValue(NetworkSettingsError.APPLY_FAILED)
                return@launchMutation
            }
            if (LwsConfig.loadForSession(prefs, profile) == null) {
                if (wallet != null) walletHandler.failClosedWalletRoute(wallet, profile)
                _error.postValue(NetworkSettingsError.LWS_REPAIR)
                return@launchMutation
            }
            val current = transportController.config.value
            val result =
                walletHandler.saveTransportConfig(
                    current.copy(
                        autoSelectNode = autoSelectNode ?: current.autoSelectNode,
                        preferTrustedNode = preferTrustedNode ?: current.preferTrustedNode,
                    ),
                    profile,
                    wallet,
                    reapply = false,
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
        }
    }

    fun isI2pJavaInstalled(): Boolean = transportController.isI2pJavaInstalled()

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

internal fun TransportStatus.labelRes(): Int =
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

@OptIn(ExperimentalMaterial3Api::class)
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
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    if (locked) return

    val profile by walletState.profile.collectAsState(initial = WalletSession.profile)
    val owner by walletState.accountOwner.collectAsState()
    val config by viewModel.config.collectAsStateWithLifecycle()
    val transport by viewModel.transportState.collectAsStateWithLifecycle()
    val connection by viewModel.walletConnection.collectAsStateWithLifecycle()
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val nodes by viewModel.nodes.collectAsStateWithLifecycle()
    val activeNode by viewModel.activeNode.collectAsStateWithLifecycle()
    val lightWallet by viewModel.lightWallet.collectAsStateWithLifecycle()
    val revision by viewModel.prefsRevision.collectAsState()
    val snapshot by viewModel.backend.collectAsStateWithLifecycle()
    val backend = snapshot?.takeIf { it.profile == profile && it.revision == revision }
    val state = backend?.let { backendState(it.session, lightWallet) }
    val lws = backend?.session
    val error by viewModel.error.observeAsState(null)
    val busy by viewModel.busy.observeAsState(false)
    val draftReset by viewModel.draftReset.collectAsState()
    val route = config.copy(autoSelectNode = false, preferTrustedNode = false)
    val initial = remember(route) { TransportDraft.from(route) }
    var draft by remember(profile, owner?.wallet, initial, draftReset) { mutableStateOf(initial) }
    val candidate = draft.candidate(config)
    val changed = if (candidate == null) draft != initial else !config.sameRoute(candidate)
    val incompatibility =
        if (lws?.enabled == true && candidate != null) {
            LwsConfig.validateTransport(lws, candidate)
        } else {
            null
        }
    val visibleNodes =
        remember(nodes, config) {
            NodeSelectionPolicy.compatibleNodes(nodes, config, AnonConfig.getNetworkType())
        }
    val currentNode = activeNode?.takeIf { it in visibleNodes }
    val rpc = state == BackendState.RPC
    val actionsEnabled = !busy && !changed
    var discard by remember(profile, owner?.wallet) { mutableStateOf(false) }

    fun back() {
        if (busy) return
        if (changed) discard = true else onBackPress()
    }
    BackHandler { back() }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(if (transportOnly) R.string.network_transport else R.string.settings_network_nodes),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = ::back, enabled = !busy) {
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
                        val status =
                            if (transport.mode == config.mode && config.validationError() == null) {
                                transport.status
                            } else {
                                TransportStatus.UNAVAILABLE
                            }
                        Text(
                            stringResource(
                                R.string.network_saved_route,
                                stringResource(config.mode.labelRes),
                                stringResource(status.labelRes()),
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        if (config.validationError() == null) {
                            Text(
                                stringResource(R.string.network_node_network, stringResource(config.nodeNetwork.labelRes())),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        } else {
                            NetworkWarning(R.string.network_error_config)
                        }
                        if (state == null) {
                            Text(stringResource(R.string.history_checking))
                        } else {
                            state.notice?.let { NetworkWarning(it) }
                            if (!transportOnly && state != BackendState.REPAIR_REQUIRED) {
                                val statusLabel =
                                    when {
                                        offline -> {
                                            R.string.offline
                                        }

                                        connection == Wallet.ConnectionStatus.ConnectionStatus_WrongVersion -> {
                                            R.string.node_status_wrong_version
                                        }

                                        status != TransportStatus.READY -> {
                                            R.string.disconnected
                                        }

                                        connection == Wallet.ConnectionStatus.ConnectionStatus_Connected -> {
                                            R.string.network_rpc_connected
                                        }

                                        connection == null -> {
                                            R.string.history_checking
                                        }

                                        else -> {
                                            R.string.disconnected
                                        }
                                    }
                                Text(
                                    stringResource(
                                        if (lightWallet) R.string.network_lws_status else R.string.network_rpc_status,
                                        stringResource(statusLabel),
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                if (rpc && currentNode != null) {
                                    Text(
                                        stringResource(R.string.network_selected_node, currentNode.toNodeString()),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = robotoMonoFamily,
                                    )
                                }
                                WalletProgressIndicator()
                            }
                        }
                        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        if (config.mode.usesEmbeddedTor && onShowTorLogs != null) {
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                enabled = actionsEnabled,
                                onClick = onShowTorLogs,
                            ) { Text(stringResource(R.string.tor_logs)) }
                        }
                    }
                }
            }
            if (!transportOnly && state == BackendState.REPAIR_REQUIRED) {
                item {
                    Button(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = onManageLws) {
                        Text(stringResource(R.string.network_lws_configure))
                    }
                }
            }
            item {
                SettingsGroup(stringResource(R.string.network_transport)) {
                    Column(Modifier.selectableGroup()) {
                        TransportMode.entries.forEach { mode ->
                            val selected = draft.mode == mode
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = WalletLayout.touch)
                                        .selectable(
                                            selected = selected,
                                            enabled = !busy,
                                            role = Role.RadioButton,
                                            onClick = { draft = draft.copy(mode = mode) },
                                        ).padding(horizontal = WalletLayout.gutter, vertical = WalletLayout.gap),
                                horizontalArrangement = Arrangement.spacedBy(WalletLayout.gutter),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = selected, onClick = null, enabled = !busy)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        stringResource(mode.labelRes),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (mode == config.mode && config.validationError() == null) {
                                        Text(
                                            stringResource(R.string.network_saved),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (draft.external) {
                item {
                    ProxyFields(draft, config, !busy) { draft = it }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
                    draft.destination?.let { destination ->
                        Text(
                            stringResource(R.string.network_node_network, stringResource(destination.labelRes())),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    when {
                        draft.mode.isTor -> {
                            Text(stringResource(R.string.network_tor_help), style = MaterialTheme.typography.bodyMedium)
                        }

                        draft.mode.isI2p -> {
                            Text(stringResource(R.string.network_warning_i2p), style = MaterialTheme.typography.bodyMedium)
                            if (draft.mode == TransportMode.I2P_JAVA) I2pSetup(viewModel, walletState, !busy)
                        }

                        draft.mode == TransportMode.SYSTEM_VPN -> {
                            Text(stringResource(R.string.network_warning_vpn_clearnet), style = MaterialTheme.typography.bodyMedium)
                            if (transport.mode == TransportMode.SYSTEM_VPN && transport.status == TransportStatus.UNAVAILABLE) {
                                Text(
                                    stringResource(R.string.network_warning_vpn, stringResource(R.string.app_name)),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }

                        draft.mode == TransportMode.CUSTOM_PROXY -> {
                            Text(stringResource(R.string.network_warning_custom), style = MaterialTheme.typography.bodyMedium)
                            if (candidate != null && NodeSelectionPolicy.remoteProxyTlsRequired(candidate)) {
                                Text(stringResource(R.string.network_remote_help), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    if (changed) Text(stringResource(R.string.network_unsaved), style = MaterialTheme.typography.bodyMedium)
                    incompatibility?.let { NetworkWarning(it.messageRes()) }
                    error?.let { if (it != NetworkSettingsError.LWS_REPAIR) NetworkWarning(it.messageRes) }
                    if (busy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(stringResource(R.string.network_applying))
                    }
                    Button(
                        modifier = Modifier.fillMaxWidth().heightIn(min = WalletLayout.touch),
                        enabled = !busy && lws != null && candidate != null && incompatibility == null,
                        onClick = { candidate?.let(viewModel::save) },
                    ) { Text(stringResource(R.string.network_apply)) }
                    if (changed) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy,
                            onClick = { draft = initial },
                        ) { Text(stringResource(R.string.network_discard)) }
                    }
                }
            }
            if (rpc) {
                item {
                    SettingsGroup(stringResource(R.string.network_nodes)) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.network_auto_select),
                            supporting = stringResource(R.string.network_auto_help),
                            checked = config.autoSelectNode,
                            enabled = actionsEnabled,
                            onCheckedChange = { viewModel.savePreferences(autoSelectNode = it) },
                        )
                        if (config.autoSelectNode) {
                            SettingsSwitchItem(
                                title = stringResource(R.string.network_prefer_trusted),
                                supporting = stringResource(R.string.network_trust_help),
                                checked = config.preferTrustedNode,
                                enabled = actionsEnabled,
                                onCheckedChange = { viewModel.savePreferences(preferTrustedNode = it) },
                            )
                        }
                    }
                }
                if (!transportOnly) {
                    if (visibleNodes.isEmpty()) {
                        item {
                            Text(stringResource(R.string.network_no_nodes), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    // Use positional keys. Neither endpoint identifiers nor credentials belong in saved state.
                    items(visibleNodes) { node ->
                        val selected = currentNode == node
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = WalletLayout.touch)
                                    .selectable(
                                        selected = selected,
                                        enabled = actionsEnabled && owner != null,
                                        role = Role.RadioButton,
                                        onClick = { viewModel.selectNode(node) },
                                    ).padding(vertical = WalletLayout.gap),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(WalletLayout.gutter),
                        ) {
                            RadioButton(selected = selected, onClick = null, enabled = actionsEnabled && owner != null)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(node.toNodeString(), style = MaterialTheme.typography.bodyMedium, fontFamily = robotoMonoFamily)
                                if (node.trusted) {
                                    Text(stringResource(R.string.network_catalog_trusted), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    item {
                        TextButton(modifier = Modifier.fillMaxWidth(), enabled = actionsEnabled, onClick = onManageNodes) {
                            Text(stringResource(R.string.network_manage_nodes))
                        }
                    }
                }
            }
            if (!transportOnly && lws != null) {
                item {
                    SettingsGroup(stringResource(R.string.network_lws)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(WalletLayout.gutter),
                            verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
                        ) {
                            Text(
                                stringResource(if (lws.enabled) R.string.network_lws_enabled else R.string.network_lws_disabled),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            if (lws.enabled) {
                                Text(lws.address, style = MaterialTheme.typography.bodyMedium, fontFamily = robotoMonoFamily)
                                Text(stringResource(R.string.lws_privacy_warning), style = MaterialTheme.typography.bodyMedium)
                                LwsConfig.validateTransport(lws, config)?.let { NetworkWarning(it.messageRes()) }
                            }
                            TextButton(modifier = Modifier.fillMaxWidth(), enabled = actionsEnabled, onClick = onManageLws) {
                                Text(stringResource(R.string.network_lws_configure))
                            }
                        }
                    }
                }
            }
        }
    }
    if (discard) {
        CenteredAlertDialog(
            onDismissRequest = { discard = false },
            title = { Text(stringResource(R.string.network_discard_question)) },
            text = { Text(stringResource(R.string.network_unsaved)) },
            confirmButton = {
                TextButton(onClick = {
                    discard = false
                    onBackPress()
                }) { Text(stringResource(R.string.network_discard)) }
            },
            dismissButton = {
                TextButton(onClick = { discard = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProxyFields(
    draft: TransportDraft,
    saved: TransportConfig,
    enabled: Boolean,
    onEdit: (TransportDraft) -> Unit,
) {
    val invalid = draft.validation(saved)
    val hostError =
        when (invalid) {
            TransportConfigError.EXTERNAL_PROXY_REQUIRED, TransportConfigError.INVALID_PROXY_HOST -> R.string.network_numeric_host
            TransportConfigError.EXTERNAL_PROXY_NOT_LOOPBACK -> R.string.network_local_host
            else -> null
        }
    val portError = parseNetworkPort(draft.port) == null
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
    ) {
        if (draft.mode == TransportMode.CUSTOM_PROXY) {
            Text(stringResource(R.string.network_choose_destination), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
                NodeNetwork.entries.forEach { network ->
                    FilterChip(
                        selected = draft.network == network,
                        enabled = enabled,
                        onClick = { onEdit(draft.copy(network = network)) },
                        label = { Text(stringResource(network.labelRes())) },
                        modifier = Modifier.heightIn(min = WalletLayout.touch),
                    )
                }
            }
        }
        OutlinedTextField(
            value = draft.host,
            onValueChange = { onEdit(draft.withHost(it)) },
            enabled = enabled,
            label = { Text(stringResource(R.string.network_proxy_host)) },
            singleLine = true,
            isError = hostError != null,
            supportingText = { hostError?.let { Text(stringResource(it)) } },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = draft.port,
            onValueChange = { onEdit(draft.withPort(it)) },
            enabled = enabled,
            label = { Text(stringResource(R.string.network_proxy_port)) },
            singleLine = true,
            isError = portError,
            supportingText = { if (portError) Text(stringResource(R.string.lws_error_port_range)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.network_proxy_external_hint), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun NetworkWarning(
    @StringRes message: Int,
) {
    Text(
        stringResource(message),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun I2pSetup(
    viewModel: NetworkSettingsViewModel,
    walletState: WalletState,
    enabled: Boolean,
) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    var installed by remember { mutableStateOf<Boolean?>(null) }
    var showWarning by remember { mutableStateOf(false) }
    var browserFailed by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    LaunchedEffect(refresh) {
        installed = withContext(Dispatchers.IO) { viewModel.isI2pJavaInstalled() }
    }
    Text(
        stringResource(R.string.network_i2p_java_instructions, stringResource(R.string.app_name)),
        style = MaterialTheme.typography.bodyMedium,
    )
    if (installed == false) {
        NetworkWarning(R.string.network_i2p_java_missing)
        TextButton(
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            onClick = { showWarning = true },
        ) { Text(stringResource(R.string.network_i2p_java_open), textAlign = TextAlign.Center) }
    }
    if (browserFailed) NetworkWarning(R.string.network_browser_failed)
    if (showWarning) {
        CenteredAlertDialog(
            onDismissRequest = { showWarning = false },
            title = { Text(stringResource(R.string.network_i2p_external_browser_title)) },
            text = { Text(stringResource(R.string.network_i2p_external_browser_warning, stringResource(R.string.app_name))) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showWarning = false
                        if (!walletState.backgroundSync && !walletState.backgroundSyncRunning) {
                            browserFailed =
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, "https://geti2p.net/en/download".toUri()))
                                    false
                                } catch (_: ActivityNotFoundException) {
                                    true
                                } catch (_: SecurityException) {
                                    true
                                }
                        }
                    },
                ) { Text(stringResource(R.string.network_i2p_external_browser_open)) }
            },
            dismissButton = {
                TextButton(onClick = { showWarning = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
