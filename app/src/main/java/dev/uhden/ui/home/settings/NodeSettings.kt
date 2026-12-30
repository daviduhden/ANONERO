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

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.model.node.Node
import dev.uhden.model.node.NodeFields
import dev.uhden.network.NodeAddressParser
import dev.uhden.network.NodeSelectionPolicy
import dev.uhden.network.TransportConfig
import dev.uhden.network.TransportController
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.WalletAccount
import dev.uhden.services.WalletState
import dev.uhden.store.NodesRepository
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.components.SettingsSectionHeader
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.java.KoinJavaComponent.inject
import timber.log.Timber

private const val TAG = "NodeSettings"

enum class NodeValidationError(
    @StringRes val messageRes: Int,
) {
    EMPTY_URL(R.string.url_cannot_be_empty),
    INVALID_URL(R.string.invalid_url),
    LWS_ACTIVE(R.string.disable_lws_restart),
    LWS_REPAIR(R.string.network_lws_repair),
    TRANSPORT_INVALID(R.string.network_error_config),
    CONNECT_FAILED(R.string.connection_failed),
    STORAGE_UNAVAILABLE(R.string.node_storage_unavailable),
    NETWORK_MISMATCH(R.string.node_network_mismatch),
    CLEARNET_TLS_REQUIRED(R.string.clearnet_node_requires_tls),
    REMOTE_PROXY_TLS_REQUIRED(R.string.remote_proxy_requires_tls),
}

class NodeSettingsViewModel(
    private val prefs: SharedPreferences,
    private val nodesRepository: NodesRepository,
    private val transportController: TransportController,
) : ViewModel() {
    private val walletState: WalletState by inject(WalletState::class.java)

    private val walletHandler: AnonWalletHandler by inject(AnonWalletHandler::class.java)
    private val uriValidationError = MutableLiveData<NodeValidationError?>()
    private val _nodes = MutableStateFlow<List<Node>>(emptyList())
    private val daemonInfo = walletState.daemonInfo
    val nodes: StateFlow<List<Node>> = _nodes
    val transportConfig: StateFlow<TransportConfig> = transportController.config

    private val _busy = MutableStateFlow(false)
    internal val busy = _busy.asStateFlow()
    private val _prefsRevision = MutableStateFlow(0L)
    internal val prefsRevision = _prefsRevision.asStateFlow()
    internal val backend =
        backendSnapshots(prefs, walletState.profile, _prefsRevision)
            .stateIn(viewModelScope, SharingStarted.Lazily, null)
    private val prefsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            _prefsRevision.update { it + 1 }
        }

    val activeNode: StateFlow<Node?> =
        combine(nodes, daemonInfo, walletState.profile, _prefsRevision) { nodeList, daemonInfo, profile, _ ->
            val address = daemonInfo?.daemon ?: return@combine null
            val useTls = prefs.safeBoolean(nodePreferenceKey(NodeFields.NODE_TLS, profile), false)
            val username = prefs.safeString(nodePreferenceKey(NodeFields.RPC_USERNAME, profile), "").orEmpty()
            val password = prefs.safeString(nodePreferenceKey(NodeFields.RPC_PASSWORD, profile), "").orEmpty()
            nodeList.firstOrNull {
                it.hostPort == address && it.useTls == useTls && it.username == username && it.password == password
            }
        }.flowOn(Dispatchers.IO).stateIn(
            scope = viewModelScope,
            started = SharingStarted.Lazily,
            initialValue = null,
        )

    init {
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        // Observe items from the repository
        viewModelScope.launch {
            nodesRepository.nodesFlow.collect { itemList ->
                _nodes.value = itemList
            }
        }
    }

    override fun onCleared() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
    }

    val daemonStatusFlow: Flow<dev.uhden.model.node.DaemonInfo?> get() = walletState.daemonInfo

    val connectionError: LiveData<NodeValidationError?> get() = uriValidationError

    fun clearError() {
        uriValidationError.postValue(null)
    }

    fun validate(
        rpcUrl: String,
        rpcUsername: String,
        rpcPassPhrase: String,
    ): Node? {
        uriValidationError.postValue(null)
        if (rpcUrl.isBlank()) {
            uriValidationError.postValue(NodeValidationError.EMPTY_URL)
            return null
        }
        try {
            val parsed = NodeAddressParser.parse(rpcUrl)
            if (parsed == null) {
                uriValidationError.postValue(NodeValidationError.INVALID_URL)
                return null
            }
            val node =
                Node.fromSettings(
                    host = parsed.host,
                    rpcPort = parsed.port,
                    username = rpcUsername,
                    password = rpcPassPhrase,
                    lws = false,
                    useTls = parsed.useTls,
                )
            val error = policyError(node)
            if (error != null) {
                uriValidationError.postValue(error)
                return null
            }
            return node
        } catch (_: Exception) {
            Timber.tag(TAG).w("Invalid node configuration")
            uriValidationError.postValue(NodeValidationError.INVALID_URL)
            return null
        }
    }

    private fun policyError(node: Node): NodeValidationError? {
        val config = transportController.config.value
        if (NodeSelectionPolicy.accepts(config, node, AnonConfig.getNetworkType())) return null
        return when {
            config.validationError() != null -> NodeValidationError.TRANSPORT_INVALID
            config.nodeNetwork != node.network -> NodeValidationError.NETWORK_MISMATCH
            NodeSelectionPolicy.clearnetTlsRequired(config, node) -> NodeValidationError.CLEARNET_TLS_REQUIRED
            !node.useTls && NodeSelectionPolicy.remoteProxyTlsRequired(config) -> NodeValidationError.REMOTE_PROXY_TLS_REQUIRED
            else -> NodeValidationError.NETWORK_MISMATCH
        }
    }

    /** Capture one unlocked owner and reject duplicate taps instead of queueing obsolete catalog changes. */
    private fun submitChange(operation: suspend (WalletAccount) -> Unit) {
        val owner = walletState.accountOwner.value
        if (owner == null || !walletState.isCurrentAccount(owner)) {
            uriValidationError.postValue(NodeValidationError.CONNECT_FAILED)
            return
        }
        if (!_busy.compareAndSet(false, true)) return
        uriValidationError.postValue(null)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (!walletState.isCurrentAccount(owner)) return@withContext
                    val saved = LwsConfig.loadForSession(prefs, owner.profile)
                    if (saved == null) {
                        walletHandler.failClosedWalletRoute(owner.wallet, owner.profile)
                        uriValidationError.postValue(NodeValidationError.LWS_REPAIR)
                        return@withContext
                    }
                    if (saved.enabled || owner.wallet.isLightWallet) {
                        uriValidationError.postValue(NodeValidationError.LWS_ACTIVE)
                        return@withContext
                    }
                    operation(owner)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (walletState.isCurrentAccount(owner)) {
                    uriValidationError.postValue(NodeValidationError.STORAGE_UNAVAILABLE)
                }
            } finally {
                _busy.value = false
            }
        }
    }

    private suspend fun connect(
        node: Node,
        owner: WalletAccount,
    ) {
        val profile = owner.profile
        val manager = WalletManager.instance ?: return
        val wallet = owner.wallet
        if (!walletState.isCurrentAccount(owner) || manager.wallet !== wallet) return
        policyError(node)?.let { error ->
            uriValidationError.postValue(error)
            return
        }
        try {
            walletHandler.connectRpcNode(node, wallet, profile)
            walletState.walletNetworkMutex.withLock {
                if (!walletState.isCurrentAccount(owner)) return@withLock
                walletState.setLoading(false)
                walletState.update()
                uriValidationError.postValue(null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (WalletSession.profile != profile || WalletManager.instance !== manager || manager.wallet !== wallet) return
            walletHandler.failClosedWalletRoute(wallet, profile)
            Timber.tag(TAG).w("Node connection failed")
            uriValidationError.postValue(NodeValidationError.CONNECT_FAILED)
        }
    }

    fun addItem(item: Node) {
        submitChange {
            if (!nodesRepository.addItem(item)) {
                uriValidationError.postValue(NodeValidationError.STORAGE_UNAVAILABLE)
            }
        }
    }

    fun connect(node: Node) {
        submitChange { owner -> connect(node, owner) }
    }

    fun addAndConnect(item: Node) {
        submitChange { owner ->
            val validation = policyError(item)
            if (validation != null) {
                uriValidationError.postValue(validation)
                return@submitChange
            }
            if (!nodesRepository.addItem(item)) {
                uriValidationError.postValue(NodeValidationError.STORAGE_UNAVAILABLE)
                return@submitChange
            }
            connect(item, owner)
        }
    }

    fun removeItem(item: Node) {
        submitChange {
            if (activeNode.value == item) return@submitChange
            if (!nodesRepository.removeItem(item)) {
                uriValidationError.postValue(NodeValidationError.STORAGE_UNAVAILABLE)
            }
        }
    }

    fun removeItem(nodeString: String) {
        // A URL cannot distinguish records that use different RPC credentials.
        val exact = nodes.value.singleOrNull { it.toNodeString() == nodeString } ?: return
        removeItem(exact)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NodeSettings(onBackPress: () -> Unit = {}) {
    val nodeSettingsVM = koinViewModel<NodeSettingsViewModel>()
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    if (locked) return
    val owner by walletState.accountOwner.collectAsState()
    val lightWallet by walletState.lightWallet.collectAsStateWithLifecycle()
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val profile by walletState.profile.collectAsState(initial = WalletSession.profile)
    val availableNodes by nodeSettingsVM.nodes.collectAsStateWithLifecycle()
    val config by nodeSettingsVM.transportConfig.collectAsStateWithLifecycle()
    val revision by nodeSettingsVM.prefsRevision.collectAsState()
    val backend by nodeSettingsVM.backend.collectAsStateWithLifecycle()
    val state =
        backend?.takeIf { it.profile == profile && it.revision == revision }?.let { backendState(it.session, lightWallet) }
    val compatibleNodes =
        remember(availableNodes, config) {
            NodeSelectionPolicy.compatibleNodes(availableNodes, config, AnonConfig.getNetworkType())
        }
    val activeNode by nodeSettingsVM.activeNode.collectAsStateWithLifecycle()
    val active = activeNode?.takeIf { it in compatibleNodes }
    val inactive = remember(compatibleNodes, active) { compatibleNodes.filterNot { it == active } }
    val connectionError by nodeSettingsVM.connectionError.observeAsState(null)
    val busy by nodeSettingsVM.busy.collectAsState()
    val connection by walletState.connectionStatus.collectAsStateWithLifecycle(walletState.connectionStatusValue)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    var showNodeDetails by remember(owner, config) { mutableStateOf(false) }
    var rescan by remember(owner, config) { mutableStateOf(false) }
    var rescanning by remember(owner, config) { mutableStateOf(false) }
    var removal by remember(owner, config) { mutableStateOf<Node?>(null) }
    val editable = state == BackendState.RPC && owner != null && config.validationError() == null
    val canEdit = editable && !busy && !rescanning
    val canRescan = canEdit && !offline && connection == Wallet.ConnectionStatus.ConnectionStatus_Connected
    BackHandler(enabled = busy || rescanning) { }

    fun addNode() {
        nodeSettingsVM.clearError()
        showNodeDetails = true
    }

    if (showNodeDetails && editable) {
        Dialog(
            properties =
                DialogProperties(
                    usePlatformDefaultWidth = false,
                    dismissOnClickOutside = false,
                    dismissOnBackPress = true,
                    decorFitsSystemWindows = false,
                    securePolicy = SecureFlagPolicy.SecureOn,
                ),
            onDismissRequest = {
                showNodeDetails = false
                nodeSettingsVM.clearError()
            },
        ) {
            Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                TopAppBar(
                    title = { Text(stringResource(R.string.add_node)) },
                    navigationIcon = {
                        IconButton(onClick = {
                            showNodeDetails = false
                            nodeSettingsVM.clearError()
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                        }
                    },
                )
                NodeForm(
                    onBackPress = { showNodeDetails = false },
                    onConnect = { nodeSettingsVM.addAndConnect(it) },
                    nodeSettingsVM = nodeSettingsVM,
                )
            }
        }
    }

    if (rescan) {
        CenteredAlertDialog(
            title = { Text(stringResource(R.string.resync_blockchain)) },
            text = { Text(stringResource(R.string.history_rescan_warning)) },
            onDismissRequest = { rescan = false },
            confirmButton = {
                Button(
                    enabled = canRescan,
                    onClick = {
                        rescan = false
                        val captured = owner ?: return@Button
                        if (rescanning || !walletState.isCurrentAccount(captured)) return@Button
                        rescanning = true
                        scope.launch {
                            val accepted =
                                try {
                                    withContext(Dispatchers.IO) {
                                        walletState.isCurrentAccount(captured) &&
                                            walletState.resyncBlockchain().getOrNull() == true
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    false
                                } finally {
                                    rescanning = false
                                }
                            if (walletState.isCurrentAccount(captured)) {
                                val label =
                                    if (accepted) R.string.resync_initiated_this_may_take_a_while else R.string.resync_failed
                                snackbar.showSnackbar(resources.getString(label))
                            }
                        }
                    },
                ) { Text(stringResource(R.string.resync_blockchain)) }
            },
            dismissButton = {
                TextButton(onClick = { rescan = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    removal?.let { node ->
        CenteredAlertDialog(
            title = { Text(stringResource(R.string.remove_node)) },
            text = {
                Text(stringResource(R.string.network_remove_warning))
                Text(node.toNodeString(), fontFamily = robotoMonoFamily, style = MaterialTheme.typography.bodyMedium)
            },
            onDismissRequest = { removal = null },
            confirmButton = {
                Button(
                    enabled = canEdit && node in inactive,
                    onClick = {
                        removal = null
                        nodeSettingsVM.removeItem(node)
                    },
                ) { Text(stringResource(R.string.remove_node)) }
            },
            dismissButton = {
                TextButton(onClick = { removal = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBackPress, enabled = !busy && !rescanning) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                title = { Text(stringResource(R.string.nodes), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    IconButton(onClick = { rescan = true }, enabled = canRescan) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.resync_blockchain))
                    }
                    IconButton(onClick = ::addNode, enabled = canEdit) {
                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_node))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).walletContentWidth(),
            contentPadding = PaddingValues(WalletLayout.gutter),
            verticalArrangement = Arrangement.spacedBy(WalletLayout.gutter),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
                    Text(stringResource(config.mode.labelRes), style = MaterialTheme.typography.titleMedium)
                    if (config.validationError() != null) {
                        NetworkWarning(R.string.network_error_config)
                    } else {
                        Text(
                            stringResource(R.string.network_node_network, stringResource(config.nodeNetwork.labelRes())),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (state == null) {
                        Text(stringResource(R.string.history_checking))
                    } else {
                        state.notice?.let { NetworkWarning(it) }
                        if (state == BackendState.LWS) NetworkWarning(R.string.disable_lws_restart)
                    }
                    if (owner == null && state == BackendState.RPC) NetworkWarning(R.string.wallet_not_open)
                    if (busy || rescanning) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(stringResource(R.string.network_applying))
                    } else {
                        WalletProgressIndicator()
                    }
                    connectionError?.let { NetworkWarning(it.messageRes) }
                }
            }
            if (editable) {
                if (active != null) {
                    item {
                        NodeListItem(
                            node = active,
                            active = true,
                            nodeSettingsVM = nodeSettingsVM,
                            onConnect = { nodeSettingsVM.connect(it) },
                        )
                    }
                }
                if (compatibleNodes.isEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
                            Text(stringResource(R.string.network_no_nodes), style = MaterialTheme.typography.bodyLarge)
                            Button(modifier = Modifier.fillMaxWidth(), onClick = ::addNode, enabled = canEdit) {
                                Text(stringResource(R.string.add_node))
                            }
                        }
                    }
                }
                if (inactive.isNotEmpty()) item { SettingsSectionHeader(stringResource(R.string.available_nodes)) }
                // Lazy saved-state keys must not carry a daemon URL or credentials.
                items(inactive) { node ->
                    NodeListItem(
                        node = node,
                        nodeSettingsVM = nodeSettingsVM,
                        onConnect = { nodeSettingsVM.connect(it) },
                        onRemove = { removal = it },
                    )
                }
            }
        }
    }
}

@Composable
fun NodeListItem(
    node: Node,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    nodeSettingsVM: NodeSettingsViewModel,
    onConnect: (node: Node) -> Unit = {},
    onRemove: (node: Node) -> Unit = {},
) {
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val busy by nodeSettingsVM.busy.collectAsState()
    var menu by remember(node, locked, active, busy) { mutableStateOf(false) }
    if (locked) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (active) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(WalletLayout.gutter),
            verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(WalletLayout.gap),
            ) {
                Text(
                    node.toNodeString(),
                    modifier =
                        Modifier
                            .weight(1f)
                            .heightIn(min = WalletLayout.touch)
                            .then(
                                if (!active) {
                                    Modifier.clickable(enabled = !busy, onClickLabel = stringResource(R.string.more)) { menu = true }
                                } else {
                                    Modifier
                                },
                            ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = robotoMonoFamily,
                )
                if (!active) {
                    Box {
                        IconButton(onClick = { menu = true }, enabled = !busy) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more))
                        }
                        DropdownMenu(
                            expanded = menu && !locked && !active && !busy,
                            onDismissRequest = { menu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.connect)) },
                                onClick = {
                                    menu = false
                                    onConnect(node)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.remove_node)) },
                                onClick = {
                                    menu = false
                                    onRemove(node)
                                },
                            )
                        }
                    }
                }
            }
            if (node.trusted) {
                Text(stringResource(R.string.network_catalog_trusted), style = MaterialTheme.typography.bodyMedium)
            }
            if (active) {
                val daemon by nodeSettingsVM.daemonStatusFlow.collectAsStateWithLifecycle(initialValue = null)
                val offline by walletState.offlineFlow.collectAsState(walletState.offline)
                val status = daemon?.takeIf { it.daemon == node.hostPort }
                val connected = !offline && status?.connectionStatus == Wallet.ConnectionStatus.ConnectionStatus_Connected
                val label =
                    when {
                        offline -> {
                            R.string.offline
                        }

                        status == null -> {
                            R.string.node_status_checking
                        }

                        connected -> {
                            R.string.node_status_connected
                        }

                        status.connectionStatus == Wallet.ConnectionStatus.ConnectionStatus_WrongVersion -> {
                            R.string.node_status_wrong_version
                        }

                        else -> {
                            R.string.node_status_disconnected
                        }
                    }
                Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
                if (connected) {
                    status.daemonHeight.takeIf { it > 0L }?.let {
                        Text(stringResource(R.string.daemon_height, it.toString()), style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    TextButton(onClick = { onConnect(node) }, enabled = !busy) { Text(stringResource(R.string.retry)) }
                }
            }
        }
    }
}

@Composable
fun NodeForm(
    onBackPress: () -> Unit = {},
    onConnect: (node: Node) -> Unit = {},
    nodeSettingsVM: NodeSettingsViewModel,
) {
    val connectionError by nodeSettingsVM.connectionError.observeAsState(null)
    val config by nodeSettingsVM.transportConfig.collectAsStateWithLifecycle()
    val busy by nodeSettingsVM.busy.collectAsState()
    var rpcHost by remember { mutableStateOf("") }
    var rpcUsername by remember { mutableStateOf("") }
    var credentialsCleared by remember { mutableStateOf(false) }
    val rpcPassPhrase = remember { TextFieldState() }
    val passwordText = rpcPassPhrase.text

    fun clearPassphrase() {
        rpcPassPhrase.clearText()
        rpcPassPhrase.undoState.clearHistory()
    }

    LaunchedEffect(passwordText) {
        if (credentialsCleared && passwordText.isNotEmpty()) credentialsCleared = false
    }

    DisposableEffect(Unit) {
        onDispose { clearPassphrase() }
    }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .walletContentWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(WalletLayout.gutter),
        verticalArrangement = Arrangement.spacedBy(WalletLayout.gutter),
    ) {
        Text(
            stringResource(R.string.network_node_network, stringResource(config.nodeNetwork.labelRes())),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(stringResource(R.string.network_node_help), style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = rpcHost,
            onValueChange = { value ->
                if (!busy && value != rpcHost) {
                    if (rpcUsername.isNotEmpty() || rpcPassPhrase.text.isNotEmpty()) {
                        rpcUsername = ""
                        clearPassphrase()
                        credentialsCleared = true
                    }
                    rpcHost = value
                    nodeSettingsVM.clearError()
                }
            },
            label = { Text(stringResource(R.string.node_label)) },
            keyboardOptions =
                KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                ),
            enabled = !busy,
            isError = connectionError != null,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (credentialsCleared) {
            Text(
                stringResource(R.string.onboard_credentials_cleared),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        connectionError?.let { NetworkWarning(it.messageRes) }
        OutlinedTextField(
            value = rpcUsername,
            label = { Text(stringResource(R.string.username)) },
            placeholder = { Text(stringResource(R.string.optional)) },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
            onValueChange = {
                if (!busy) {
                    rpcUsername = it
                    credentialsCleared = false
                }
            },
            enabled = !busy,
            singleLine = true,
        )
        OutlinedSecureTextField(
            state = rpcPassPhrase,
            textObfuscationMode = TextObfuscationMode.Hidden,
            keyboardOptions =
                KeyboardOptions(
                    imeAction = ImeAction.Done,
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                ),
            label = { Text(stringResource(R.string.password)) },
            placeholder = { Text(stringResource(R.string.optional)) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.network_catalog_help), style = MaterialTheme.typography.bodyMedium)
        Button(
            enabled = !busy && rpcHost.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = WalletLayout.touch),
            onClick = {
                val node = nodeSettingsVM.validate(rpcHost, rpcUsername, rpcPassPhrase.text.toString())
                if (node != null) {
                    clearPassphrase()
                    onConnect(node)
                    onBackPress()
                }
            },
        ) { Text(stringResource(R.string.connect)) }
    }
}
