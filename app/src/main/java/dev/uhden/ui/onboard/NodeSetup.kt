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

package dev.uhden.ui.onboard

import android.content.SharedPreferences
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.WalletManager
import dev.uhden.model.node.Node
import dev.uhden.model.node.NodeFields
import dev.uhden.network.NodeAddressParser
import dev.uhden.network.NodeSelectionPolicy
import dev.uhden.network.TransportConfig
import dev.uhden.network.TransportController
import dev.uhden.services.WalletState
import dev.uhden.store.NodesRepository
import dev.uhden.ui.home.settings.labelRes
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.util.WALLET_PREFERENCES
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletSession
import dev.uhden.util.commitEdit
import dev.uhden.util.nodePreferenceKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import org.koin.core.qualifier.named
import timber.log.Timber

private const val TAG = "NodeSetup"

/**
 * Read only this profile. A malformed value must stop loading instead of
 * replacing the saved endpoint with an empty offline form.
 */
private class NodePreferences(
    private val prefs: SharedPreferences,
    profile: WalletProfile,
) {
    private val hostKey = nodePreferenceKey(NodeFields.RPC_HOST, profile)
    private val tlsKey = nodePreferenceKey(NodeFields.NODE_TLS, profile)
    private val portKey = nodePreferenceKey(NodeFields.RPC_PORT, profile)
    private val usernameKey = nodePreferenceKey(NodeFields.RPC_USERNAME, profile)
    private val passwordKey = nodePreferenceKey(NodeFields.RPC_PASSWORD, profile)
    private val networkKey = nodePreferenceKey(NodeFields.RPC_NETWORK, profile)
    private val nameKey = nodePreferenceKey(NodeFields.NODE_NAME, profile)
    private val trustedKey = nodePreferenceKey(NodeFields.NODE_TRUSTED, profile)

    private val host = prefs.getString(hostKey, null)
    private val tls = if (prefs.contains(tlsKey)) prefs.getBoolean(tlsKey, false) else null
    private val port = if (prefs.contains(portKey)) prefs.getInt(portKey, 0) else null
    private val network = prefs.getString(networkKey, null)
    private val name = prefs.getString(nameKey, null)
    private val trusted = if (prefs.contains(trustedKey)) prefs.getBoolean(trustedKey, false) else null
    val username = prefs.getString(usernameKey, null)
    val password = prefs.getString(passwordKey, null)
    val url: String
        get() {
            if (host.isNullOrEmpty()) return ""
            val endpoint =
                Node().apply {
                    this.host = this@NodePreferences.host
                    rpcPort = this@NodePreferences.port ?: Node.defaultRpcPort
                }
            return "${if (tls == true) "https" else "http"}://${endpoint.hostPort}"
        }

    fun write(node: Node?): Boolean =
        prefs.commitEdit {
            remove(trustedKey)
            if (node == null) {
                remove(hostKey)
                remove(portKey)
                remove(tlsKey)
                remove(usernameKey)
                remove(passwordKey)
                remove(networkKey)
                remove(nameKey)
            } else {
                putString(hostKey, node.host)
                putInt(portKey, node.rpcPort)
                putBoolean(tlsKey, node.useTls)
                putString(usernameKey, node.username)
                putString(passwordKey, node.password)
                putString(networkKey, AnonConfig.getNetworkType().toString())
                putString(nameKey, node.name)
            }
        }

    fun restore(): Boolean =
        prefs.commitEdit {
            if (host == null) remove(hostKey) else putString(hostKey, host)
            if (port == null) remove(portKey) else putInt(portKey, port)
            if (tls == null) remove(tlsKey) else putBoolean(tlsKey, tls)
            if (username == null) remove(usernameKey) else putString(usernameKey, username)
            if (password == null) remove(passwordKey) else putString(passwordKey, password)
            if (network == null) remove(networkKey) else putString(networkKey, network)
            if (name == null) remove(nameKey) else putString(nameKey, name)
            if (trusted == null) remove(trustedKey) else putBoolean(trustedKey, trusted)
        }
}

/** Run under the wallet network lock. A refused, failed or canceled insertion
 * must not leave the new endpoint active in SharedPreferences. */
internal suspend fun saveOnboardingNode(
    prefs: SharedPreferences,
    profile: WalletProfile,
    node: Node?,
    add: suspend (Node) -> Boolean,
): Boolean {
    val previous = NodePreferences(prefs, profile)
    var complete = false
    try {
        complete = previous.write(node) && (node == null || add(node))
        return complete
    } finally {
        if (!complete && !previous.restore()) Timber.tag(TAG).w("Node preference rollback failed")
    }
}

@Composable
fun SetupNodeComposable(
    onBackPressed: () -> Unit = {},
    oNextPressed: () -> Unit = {},
) {
    val prefs = koinInject<SharedPreferences>(named(WALLET_PREFERENCES))
    val walletState = koinInject<WalletState>()
    val nodesRepository = koinInject<NodesRepository>()
    val transportController = koinInject<TransportController>()
    val config by transportController.config.collectAsState()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val profile = WalletSession.profile
    val wallet = remember(profile, locked) { WalletManager.instance?.wallet }
    val scope = rememberCoroutineScope()
    var rpcHost by remember { mutableStateOf("") }
    var rpcUsername by remember { mutableStateOf("") }
    val rpcPassPhrase = remember { TextFieldState() }
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var credentialsCleared by remember { mutableStateOf(false) }

    fun clearCredentials() {
        rpcUsername = ""
        rpcPassPhrase.clearText()
        rpcPassPhrase.undoState.clearHistory()
    }

    fun current(): Boolean =
        WalletSession.profile == profile && WalletManager.instance?.wallet === wallet &&
            !walletState.backgroundSync && !walletState.backgroundSyncRunning

    DisposableEffect(Unit) { onDispose { clearCredentials() } }
    LaunchedEffect(profile, retry) {
        clearCredentials()
        rpcHost = ""
        error = null
        credentialsCleared = false
        loading = true
        loadFailed = false
        try {
            val saved =
                withContext(Dispatchers.IO) {
                    walletState.walletNetworkMutex.withLock { NodePreferences(prefs, profile) }
                }
            if (!current()) {
                loadFailed = true
                return@LaunchedEffect
            }
            rpcHost = saved.url
            if (rpcHost.isNotEmpty()) {
                rpcUsername = saved.username.orEmpty()
                rpcPassPhrase.edit { replace(0, length, saved.password.orEmpty()) }
                rpcPassPhrase.undoState.clearHistory()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadFailed = true
        } finally {
            loading = false
        }
    }

    fun submit() {
        if (saving || loading || loadFailed || !current()) return
        val enteredHost = rpcHost
        val enteredUsername = rpcUsername
        val rpcPassword = rpcPassPhrase.text.toString()
        val selected = config
        saving = true
        error = null
        scope.launch {
            try {
                error =
                    withContext(Dispatchers.IO) {
                        walletState.walletNetworkMutex.withLock {
                            if (!current() || selected != transportController.config.value ||
                                selected != TransportConfig.load(prefs, profile)
                            ) {
                                return@withLock R.string.node_network_mismatch
                            }
                            val endpoint =
                                if (enteredHost.isEmpty()) {
                                    if (AnonConfig.viewOnly) return@withLock R.string.node_required_view_only
                                    null
                                } else {
                                    val parsed = NodeAddressParser.parse(enteredHost) ?: return@withLock R.string.invalid_url
                                    val node =
                                        Node.fromSettings(
                                            parsed.host,
                                            parsed.port,
                                            enteredUsername,
                                            rpcPassword,
                                            lws = false,
                                            useTls = parsed.useTls,
                                        )
                                    when {
                                        NodeSelectionPolicy.accepts(selected, node, AnonConfig.getNetworkType()) -> {
                                            node
                                        }

                                        NodeSelectionPolicy.clearnetTlsRequired(selected, node) -> {
                                            return@withLock R.string.clearnet_node_requires_tls
                                        }

                                        NodeSelectionPolicy.remoteProxyTlsRequired(selected) && !node.useTls -> {
                                            return@withLock R.string.remote_proxy_requires_tls
                                        }

                                        else -> {
                                            return@withLock R.string.node_network_mismatch
                                        }
                                    }
                                }
                            val saved = saveOnboardingNode(prefs, profile, endpoint) { node -> nodesRepository.addItem(node) }
                            if (saved) null else R.string.node_storage_unavailable
                        }
                    }
                if (error == null && current()) {
                    clearCredentials()
                    oNextPressed()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = R.string.node_storage_unavailable
            } finally {
                saving = false
            }
        }
    }

    val editable = !saving && !loading && !loadFailed && !locked
    OnboardingForm(
        title = stringResource(R.string.node_connection),
        backEnabled = !saving && !locked,
        onBack = {
            if (!saving) {
                clearCredentials()
                onBackPressed()
            }
        },
    ) {
        Text(
            text =
                stringResource(
                    R.string.onboard_transport,
                    stringResource(config.mode.labelRes),
                    stringResource(config.nodeNetwork.labelRes()),
                ),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = stringResource(if (AnonConfig.viewOnly) R.string.node_required_view_only else R.string.onboard_offline_hint),
            style = MaterialTheme.typography.bodyLarge,
        )
        when {
            loading -> {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            loadFailed -> {
                OnboardingError(stringResource(R.string.onboard_node_load_failed))
                AnonOutlineButton(onClick = { retry++ }) { Text(stringResource(R.string.retry)) }
            }

            else -> {
                OutlinedTextField(
                    value = rpcHost,
                    label = { Text(stringResource(R.string.node)) },
                    enabled = editable,
                    singleLine = true,
                    onValueChange = { value ->
                        if (!saving && value != rpcHost) {
                            if (rpcUsername.isNotEmpty() || rpcPassPhrase.text.isNotEmpty()) {
                                clearCredentials()
                                credentialsCleared = true
                            }
                            rpcHost = value
                            error = null
                        }
                    },
                    keyboardOptions =
                        KeyboardOptions(
                            imeAction = ImeAction.Next,
                            keyboardType = KeyboardType.Uri,
                            autoCorrectEnabled = false,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                    isError = error != null,
                )
                if (credentialsCleared) {
                    Text(stringResource(R.string.onboard_credentials_cleared), style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedTextField(
                    value = rpcUsername,
                    label = { Text(stringResource(R.string.username)) },
                    placeholder = { Text(stringResource(R.string.optional)) },
                    singleLine = true,
                    enabled = editable && rpcHost.isNotEmpty(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
                    onValueChange = {
                        if (!saving) {
                            rpcUsername = it
                            credentialsCleared = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedSecureTextField(
                    state = rpcPassPhrase,
                    enabled = editable && rpcHost.isNotEmpty(),
                    label = { Text(stringResource(R.string.password)) },
                    placeholder = { Text(stringResource(R.string.optional)) },
                    textObfuscationMode = TextObfuscationMode.Hidden,
                    keyboardOptions =
                        KeyboardOptions(
                            imeAction = ImeAction.Done,
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { OnboardingError(stringResource(it)) }
                if (saving) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                AnonOutlineButton(
                    enabled = !saving && editable && (!AnonConfig.viewOnly || rpcHost.isNotEmpty()),
                    onClick = ::submit,
                ) {
                    Text(
                        stringResource(if (!AnonConfig.viewOnly && rpcHost.isEmpty()) R.string.onboard_continue_offline else R.string.next),
                    )
                }
            }
        }
    }
}
