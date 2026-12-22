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
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeGesturesPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dokar.sonner.ToastType
import com.dokar.sonner.Toaster
import com.dokar.sonner.rememberToasterState
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.WalletManager
import dev.uhden.model.node.Node
import dev.uhden.model.node.NodeFields
import dev.uhden.network.NodeAddressParser
import dev.uhden.network.NodeSelectionPolicy
import dev.uhden.network.TransportConfig
import dev.uhden.network.TransportController
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.WalletState
import dev.uhden.store.NodesRepository
import dev.uhden.ui.components.DaemonStatus
import dev.uhden.ui.components.WalletProgressIndicator
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.java.KoinJavaComponent.inject
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds

private const val TAG = "NodeSettings"

enum class NodeValidationError(
    @StringRes val messageRes: Int,
) {
    EMPTY_URL(R.string.url_cannot_be_empty),
    INVALID_URL(R.string.invalid_url),
    LWS_ACTIVE(R.string.disable_lws_restart),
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

    private val _prefsRevision = MutableStateFlow(0L)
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
        }.stateIn(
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
            val nodeJson =
                JSONObject()
                    .apply {
                        put(NodeFields.RPC_HOST.value, parsed.host)
                        put(NodeFields.NODE_TLS.value, parsed.useTls)
                        put(NodeFields.RPC_PORT.value, parsed.port)
                        put(NodeFields.RPC_USERNAME.value, rpcUsername)
                        put(NodeFields.RPC_PASSWORD.value, rpcPassPhrase)
                        put(
                            NodeFields.RPC_NETWORK.value,
                            AnonConfig.getNetworkType().toString(),
                        )
                        put(NodeFields.NODE_NAME.value, "anon")
                    }

            val node = Node.fromJson(nodeJson)
            if (node != null) {
                val error = policyError(node)
                if (error != null) {
                    uriValidationError.postValue(error)
                    return null
                }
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
            NodeSelectionPolicy.clearnetTlsRequired(config, node) -> NodeValidationError.CLEARNET_TLS_REQUIRED
            NodeSelectionPolicy.remoteProxyTlsRequired(config) -> NodeValidationError.REMOTE_PROXY_TLS_REQUIRED
            else -> NodeValidationError.NETWORK_MISMATCH
        }
    }

    suspend fun connect(node: Node) {
        val profile = WalletSession.profile
        val manager = WalletManager.instance
        val wallet = manager?.wallet
        withContext(Dispatchers.IO) {
            if (WalletSession.profile != profile || WalletManager.instance !== manager || manager?.wallet !== wallet) return@withContext
            if (walletState.backgroundSync || walletState.backgroundSyncRunning) {
                uriValidationError.postValue(NodeValidationError.CONNECT_FAILED)
                return@withContext
            }
            if (dev.uhden.util.LwsConfig
                    .load(prefs, profile)
                    .enabled ||
                wallet?.isLightWallet == true
            ) {
                // Changing backends requires a restart; do not mutate the active LWS.
                uriValidationError.postValue(NodeValidationError.LWS_ACTIVE)
                return@withContext
            }
            policyError(node)?.let { error ->
                uriValidationError.postValue(error)
                return@withContext
            }
            try {
                walletHandler.connectRpcNode(node, checkNotNull(wallet) { "Wallet unavailable" }, profile)
                walletState.setLoading(false)
                walletState.update()
                uriValidationError.postValue(null)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (WalletSession.profile != profile || WalletManager.instance !== manager || manager?.wallet !== wallet) {
                    return@withContext
                }
                wallet?.pauseRefresh()
                wallet?.setOffline(true)
                walletState.setOffline(true)
                val trustCleared =
                    wallet?.let { runCatching { it.setTrustedDaemon(false) }.getOrDefault(false) } == true
                if (!trustCleared && wallet != null) {
                    walletState.recordBackgroundSyncFault()
                }
                walletState.setConnectionStatus(dev.uhden.model.Wallet.ConnectionStatus.ConnectionStatus_Disconnected)
                walletState.setLoading(false)
                walletState.clearSyncState()
                Timber.tag(TAG).w("Node connection failed")
                uriValidationError.postValue(NodeValidationError.CONNECT_FAILED)
            }
        }
    }

    // Add a new item
    fun addItem(item: Node) {
        viewModelScope.launch {
            if (nodesRepository.addItem(item)) {
                uriValidationError.postValue(null)
            } else {
                uriValidationError.postValue(NodeValidationError.STORAGE_UNAVAILABLE)
            }
        }
    }

    // Store and connect in one serialized operation so the catalog cannot race the
    // active-endpoint write or connect a node that failed to persist.
    fun addAndConnect(item: Node) {
        viewModelScope.launch {
            uriValidationError.postValue(null)
            if (!nodesRepository.addItem(item)) {
                uriValidationError.postValue(NodeValidationError.STORAGE_UNAVAILABLE)
                return@launch
            }
            connect(item)
        }
    }

    // Remove an inactive catalog entry by exact record. The active endpoint is kept until
    // another node is selected so the wallet cannot keep using an orphaned preference.
    fun removeItem(item: Node) {
        if (activeNode.value == item) return
        viewModelScope.launch {
            if (!nodesRepository.removeItem(item)) {
                uriValidationError.postValue(NodeValidationError.STORAGE_UNAVAILABLE)
            }
        }
    }

    // Remove inactive records by URL
    fun removeItem(nodeString: String) {
        viewModelScope.launch {
            val active = activeNode.value
            if (active != null && active.toNodeString() == nodeString) return@launch
            if (!nodesRepository.removeItemByNodeString(nodeString)) {
                uriValidationError.postValue(NodeValidationError.STORAGE_UNAVAILABLE)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NodeSettings(onBackPress: () -> Unit = {}) {
    val nodeSettingsVM = koinViewModel<NodeSettingsViewModel>()
    var showNodeDetails by remember { mutableStateOf(false) }
    val walletState = koinInject<WalletState>()
    var showMenu by remember { mutableStateOf(false) }
    val availableNodes by nodeSettingsVM.nodes.collectAsState(arrayListOf())
    val transportConfig by nodeSettingsVM.transportConfig.collectAsState()
    val compatibleNodes =
        remember(availableNodes, transportConfig) {
            NodeSelectionPolicy.compatibleNodes(
                availableNodes,
                transportConfig,
                AnonConfig.getNetworkType(),
            )
        }
    val activeNode by nodeSettingsVM.activeNode.collectAsState(null)
    val connectionError by nodeSettingsVM.connectionError.observeAsState(null)
    val scope = rememberCoroutineScope()
    val toastState = rememberToasterState()
    val context = LocalContext.current
    val resources = LocalResources.current
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)

    LaunchedEffect(locked) {
        if (locked) {
            showNodeDetails = false
            showMenu = false
        }
    }

    if (showNodeDetails && !locked) {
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
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
            ) {
                Column {
                    TopAppBar(
                        title = {
                            Text(stringResource(R.string.add_node))
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = {
                                    showNodeDetails = false
                                    nodeSettingsVM.clearError()
                                },
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                            }
                        },
                    )
                    NodeForm(
                        onBackPress = {
                            showNodeDetails = false
                            nodeSettingsVM.clearError()
                        },
                        onConnect = { nodeSettingsVM.addAndConnect(it) },
                        nodeSettingsVM,
                    )
                }
            }
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = {
                        IconButton(
                            onClick = onBackPress,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                nodeSettingsVM.clearError()
                                showNodeDetails = true
                            },
                        ) { Text(stringResource(R.string.add_node)) }
                        IconButton(
                            colors =
                                IconButtonDefaults.iconButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onBackground,
                                ),
                            onClick = {
                                showMenu = !showMenu
                            },
                        ) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more))
                            DropdownMenu(
                                expanded = showMenu && !locked,
                                containerColor = MaterialTheme.colorScheme.background,
                                modifier =
                                    Modifier
                                        .border(
                                            1.dp,
                                            color =
                                                MaterialTheme.colorScheme.onBackground.copy(
                                                    alpha = .2f,
                                                ),
                                            shape = MaterialTheme.shapes.medium,
                                        ),
                                onDismissRequest = { showMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.resync_blockchain)) },
                                    onClick = {
                                        showMenu = false
                                        if (locked ||
                                            walletState.backgroundSync ||
                                            walletState.backgroundSyncRunning
                                        ) {
                                            return@DropdownMenuItem
                                        }
                                        scope.launch {
                                            val result =
                                                withContext(Dispatchers.IO) {
                                                    try {
                                                        walletState.resyncBlockchain()
                                                    } catch (cancelled: CancellationException) {
                                                        throw cancelled
                                                    } catch (_: Exception) {
                                                        Result.failure(Exception("Resync failed"))
                                                    }
                                                }
                                            if (result.isFailure) {
                                                toastState.show(
                                                    resources.getString(R.string.resync_failed),
                                                    type = ToastType.Warning,
                                                    duration = 6.seconds,
                                                )
                                            } else {
                                                toastState.show(
                                                    resources.getString(R.string.resync_initiated_this_may_take_a_while),
                                                    type = ToastType.Success,
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    },
                    title = {
                        Text(stringResource(R.string.nodes))
                    },
                )
                WalletProgressIndicator()
            }
        },
    ) {
        LazyColumn(modifier = Modifier.padding(it)) {
            connectionError?.let { validationError ->
                item(key = "error") {
                    Text(
                        text = stringResource(validationError.messageRes),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            if (activeNode != null) {
                item(key = activeNode?.toNodeString() ?: "active") {
                    NodeListItem(
                        activeNode!!,
                        modifier = Modifier.animateItem(),
                        active = true,
                        nodeSettingsVM = nodeSettingsVM,
                        onRemove = { nodeSettingsVM.removeItem(it) },
                    )
                }
            }
            if (activeNode == null && compatibleNodes.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.network_no_nodes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                    )
                }
            }
            if (compatibleNodes.isNotEmpty()) {
                item(key = "header") {
                    Column(
                        modifier =
                            Modifier
                                .padding(
                                    vertical = 12.dp,
                                    horizontal = 12.dp,
                                ).background(color = MaterialTheme.colorScheme.background),
                    ) {
                        Text(stringResource(R.string.available_nodes), style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.padding(4.dp))
                        HorizontalDivider()
                    }
                }
            }
            if (compatibleNodes.isNotEmpty()) {
                items(
                    compatibleNodes.size,
                    key = { i -> "${compatibleNodes[i].toNodeString()} :$i" },
                ) { index ->
                    val node = compatibleNodes[index]
                    if (activeNode != node) {
                        NodeListItem(
                            node,
                            modifier = Modifier.animateItem(),
                            active = false,
                            nodeSettingsVM = nodeSettingsVM,
                            onConnect = {
                                nodeSettingsVM.viewModelScope
                                    .launch {
                                        try {
                                            nodeSettingsVM.connect(node)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            Timber.tag(TAG).w("Node connection failed")
                                        }
                                    }
                            },
                            onRemove = { nodeSettingsVM.removeItem(node) },
                        )
                    }
                }
            }
        }
    }
    Toaster(
        state = toastState,
        maxVisibleToasts = 4,
        alignment = Alignment.BottomCenter,
        darkTheme = true,
        richColors = true,
        containerPadding =
            PaddingValues(
                bottom = 64.dp,
            ),
    )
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
    var menu by remember { mutableStateOf(false) }
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val daemonStatus by nodeSettingsVM.daemonStatusFlow.collectAsState(null)
    LaunchedEffect(locked) {
        if (locked) menu = false
    }

    ListItem(
        modifier =
            modifier
                .padding(
                    vertical = 8.dp,
                    horizontal = 8.dp,
                ).border(
                    1.dp,
                    color =
                        MaterialTheme.colorScheme.onBackground.copy(
                            alpha = .2f,
                        ),
                    shape = MaterialTheme.shapes.medium,
                ).clickable(enabled = !locked && !active) {
                    if (!locked && !active) menu = !menu
                },
        content = {
            Text(
                node.toNodeString(),
                style =
                    MaterialTheme
                        .typography.bodySmall,
            )
        },
        supportingContent = {
            if (active) {
                Text(
                    stringResource(
                        R.string.daemon_height,
                        daemonStatus?.daemonHeight?.takeIf { it >= 0L }?.toString() ?: "",
                    ),
                    style =
                        MaterialTheme
                            .typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
        trailingContent = {
            Row(
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (active) {
                    DaemonStatus(daemonStatus?.connectionStatus)
                } else {
                    val inactiveLabel = stringResource(R.string.node_status_inactive)
                    Box(
                        modifier =
                            Modifier
                                .size(12.dp)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant, shape = CircleShape)
                                .semantics { contentDescription = inactiveLabel },
                    )
                }
                DropdownMenu(
                    expanded = menu && !locked && !active,
                    shape = MaterialTheme.shapes.small,
                    border =
                        BorderStroke(
                            1.dp,
                            color =
                                MaterialTheme.colorScheme.onBackground.copy(
                                    alpha = .2f,
                                ),
                        ),
                    containerColor = MaterialTheme.colorScheme.background,
                    onDismissRequest = { menu = false },
                ) {
                    if (!active) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.connect)) },
                            onClick = {
                                onConnect(node)
                                menu = false
                            },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.remove_node)) },
                            onClick = {
                                onRemove(node)
                                menu = false
                            },
                        )
                    }
                }
            }
        },
    )
}

@Composable
fun NodeForm(
    onBackPress: () -> Unit = {},
    onConnect: (node: Node) -> Unit = {},
    nodeSettingsVM: NodeSettingsViewModel,
) {
    val connectionError by nodeSettingsVM.connectionError.observeAsState(null)
    var rpcHost by remember { mutableStateOf("") }
    var rpcUsername by remember { mutableStateOf("") }
    val rpcPassPhrase = remember { TextFieldState() }

    fun clearPassphrase() {
        rpcPassPhrase.clearText()
        rpcPassPhrase.undoState.clearHistory()
    }

    DisposableEffect(Unit) {
        onDispose { clearPassphrase() }
    }

    val labelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.3f)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .imePadding()
                .navigationBarsPadding(),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier =
                Modifier
                    .weight(8f)
                    .verticalScroll(
                        rememberScrollState(),
                    ),
            verticalArrangement = Arrangement.Top,
        ) {
            ListItem(
                content = {
                    Text(
                        text = stringResource(R.string.node_label),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                },
                supportingContent = {
                    OutlinedTextField(
                        value = rpcHost,
                        shape = MaterialTheme.shapes.medium,
                        onValueChange = {
                            rpcHost = it
                        },
                        keyboardOptions =
                            KeyboardOptions(
                                imeAction = ImeAction.Next,
                            ),
                        placeholder = {
                            Text(
                                text = stringResource(R.string.onion_address_example),
                                color = labelColor,
                            )
                        },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .focusable(),
                    )
                },
            )
            ListItem(
                content = {
                    Text(
                        text = stringResource(R.string.username),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                },
                supportingContent = {
                    OutlinedTextField(
                        value = rpcUsername,
                        shape = MaterialTheme.shapes.medium,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.optional),
                                color = labelColor,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions =
                            KeyboardOptions(
                                imeAction = ImeAction.Next,
                            ),
                        onValueChange = {
                            rpcUsername = it
                        },
                    )
                },
            )
            ListItem(
                content = {
                    Text(
                        text = stringResource(R.string.password),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                },
                supportingContent = {
                    OutlinedSecureTextField(
                        state = rpcPassPhrase,
                        shape = MaterialTheme.shapes.medium,
                        textObfuscationMode = TextObfuscationMode.Hidden,
                        keyboardOptions =
                            KeyboardOptions(
                                imeAction = ImeAction.Done,
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false,
                            ),
                        placeholder = {
                            Text(
                                text = stringResource(R.string.optional),
                                color = labelColor,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                connectionError?.let { validationError ->
                    Text(
                        stringResource(validationError.messageRes),
                        modifier =
                            Modifier.padding(
                                vertical = 12.dp,
                                horizontal = 8.dp,
                            ),
                        textAlign = TextAlign.Center,
                        style =
                            MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.error,
                            ),
                    )
                }
            }
        }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1.5f)
                    .padding(bottom = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            AnonOutlineButton(
                modifier =
                    Modifier
                        .fillMaxWidth(
                            .9f,
                        ),
                onClick = {
                    val node = nodeSettingsVM.validate(rpcHost, rpcUsername, rpcPassPhrase.text.toString())
                    if (node != null) {
                        clearPassphrase()
                        onConnect(node)
                        onBackPress.invoke()
                    }
                },
            ) {
                Text(stringResource(R.string.connect))
            }
        }
    }
}

@Preview(device = "id:pixel_5")
@Composable
private fun SeedSettingsPre() {
    AnonNeroTheme {
        NodeSettings()
    }
}
