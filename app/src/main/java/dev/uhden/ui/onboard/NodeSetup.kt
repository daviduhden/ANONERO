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

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.capitalize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.node.Node
import dev.uhden.model.node.NodeFields
import dev.uhden.network.NodeAddressParser
import dev.uhden.network.NodeSelectionPolicy
import dev.uhden.network.TransportController
import dev.uhden.store.NodesRepository
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.util.WalletSession
import dev.uhden.util.commitEdit
import dev.uhden.util.nodePreferenceKey
import dev.uhden.util.safeBoolean
import dev.uhden.util.safeInt
import dev.uhden.util.safeString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.koin.compose.koinInject
import timber.log.Timber

private const val TAG = "NodeSetup"

@Composable
fun SetupNodeComposable(
    onBackPressed: () -> Unit = {},
    oNextPressed: () -> Unit = {},
) {
    var rpcHost by remember { mutableStateOf("") }
    var rpcUsername by remember { mutableStateOf("") }
    val rpcPassPhrase = remember { TextFieldState() }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val localContext = LocalContext.current
    val resources = LocalResources.current
    val profile = WalletSession.profile
    val scope = rememberCoroutineScope()
    val nodesRepository = koinInject<NodesRepository>()
    val transportController = koinInject<TransportController>()

    LaunchedEffect(profile) {
        val saved =
            withContext(Dispatchers.IO) {
                val prefs = localContext.getSharedPreferences(AnonConfig.PREFS, Context.MODE_PRIVATE)
                val hostKey = nodePreferenceKey(NodeFields.RPC_HOST, profile)
                val savedHost = prefs.safeString(hostKey, "").orEmpty()
                val username = prefs.safeString(nodePreferenceKey(NodeFields.RPC_USERNAME, profile), "").orEmpty()
                val password =
                    prefs.safeString(nodePreferenceKey(NodeFields.RPC_PASSWORD, profile), "").orEmpty()
                val rpcPort = prefs.safeInt(nodePreferenceKey(NodeFields.RPC_PORT, profile), Node.defaultRpcPort)
                val savedTls = prefs.safeBoolean(nodePreferenceKey(NodeFields.NODE_TLS, profile), false)
                val displayHost =
                    if (savedHost.isNotEmpty()) {
                        val savedNode =
                            Node()
                                .apply {
                                    host = savedHost
                                    this.rpcPort = rpcPort
                                }
                        "${if (savedTls) "https" else "http"}://${savedNode.hostPort}"
                    } else {
                        ""
                    }
                SavedNodeForm(displayHost, username, password)
            }
        rpcHost = saved.host
        rpcUsername = saved.username
        rpcPassPhrase.edit {
            replace(0, length, saved.password)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            rpcPassPhrase.clearText()
            rpcPassPhrase.undoState.clearHistory()
        }
    }

    BackHandler(enabled = saving) {}

    val labelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.3f)
    Scaffold { paddingValues ->
        Column(
            modifier =
                Modifier
                    .padding(paddingValues)
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    enabled = !saving,
                    onClick = {
                        if (saving) return@IconButton
                        rpcPassPhrase.clearText()
                        rpcPassPhrase.undoState.clearHistory()
                        onBackPressed()
                    },
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    painter = painterResource(R.drawable.ic_anon),
                    contentDescription = stringResource(R.string.app_logo, stringResource(R.string.app_name)),
                    modifier =
                        Modifier
                            .size(120.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.node_connection),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ListItem(
                    content = {
                        Text(
                            text =
                                stringResource(R.string.node)
                                    .replaceFirstChar { it.titlecase() },
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    },
                    supportingContent = {
                        OutlinedTextField(
                            value = rpcHost,
                            label = { Text(stringResource(R.string.node)) },
                            shape = MaterialTheme.shapes.medium,
                            onValueChange = {
                                rpcHost = it
                            },
                            keyboardOptions =
                                KeyboardOptions(
                                    imeAction = ImeAction.Next,
                                ),
                            isError = error.isNotEmpty(),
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
                            label = { Text(stringResource(R.string.username)) },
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
                            label = { Text(stringResource(R.string.password)) },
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
                if (error.isNotEmpty()) {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            AnonOutlineButton(
                enabled = !saving,
                onClick = {
                    if (saving) return@AnonOutlineButton
                    saving = true
                    val enteredHost = rpcHost
                    val enteredUsername = rpcUsername
                    val rpcPassword = rpcPassPhrase.text.toString()
                    scope.launch {
                        error = ""
                        try {
                            val errorRes =
                                withContext(Dispatchers.IO) {
                                    val prefs =
                                        localContext.getSharedPreferences(
                                            AnonConfig.PREFS,
                                            Context.MODE_PRIVATE,
                                        )
                                    val hostKey = nodePreferenceKey(NodeFields.RPC_HOST, profile)
                                    val tlsKey = nodePreferenceKey(NodeFields.NODE_TLS, profile)
                                    val portKey = nodePreferenceKey(NodeFields.RPC_PORT, profile)
                                    val usernameKey = nodePreferenceKey(NodeFields.RPC_USERNAME, profile)
                                    val passwordKey = nodePreferenceKey(NodeFields.RPC_PASSWORD, profile)
                                    val networkKey = nodePreferenceKey(NodeFields.RPC_NETWORK, profile)
                                    val nameKey = nodePreferenceKey(NodeFields.NODE_NAME, profile)
                                    val hadHost = prefs.contains(hostKey)
                                    val hadTls = prefs.contains(tlsKey)
                                    val hadPort = prefs.contains(portKey)
                                    val hadUsername = prefs.contains(usernameKey)
                                    val hadPassword = prefs.contains(passwordKey)
                                    val hadNetwork = prefs.contains(networkKey)
                                    val hadName = prefs.contains(nameKey)
                                    val previousHost = prefs.safeString(hostKey, null)
                                    val previousTls = prefs.safeBoolean(tlsKey, false)
                                    val previousPort = prefs.safeInt(portKey, Node.defaultRpcPort)
                                    val previousUsername = prefs.safeString(usernameKey, "").orEmpty()
                                    val previousPassword = prefs.safeString(passwordKey, "").orEmpty()
                                    val previousNetwork = prefs.safeString(networkKey, null)
                                    val previousName = prefs.safeString(nameKey, null)

                                    fun rollback(): Boolean =
                                        runCatching {
                                            prefs.commitEdit {
                                                if (hadHost) putString(hostKey, previousHost) else remove(hostKey)
                                                if (hadTls) putBoolean(tlsKey, previousTls) else remove(tlsKey)
                                                if (hadPort) putInt(portKey, previousPort) else remove(portKey)
                                                if (hadUsername) {
                                                    putString(usernameKey, previousUsername)
                                                } else {
                                                    remove(usernameKey)
                                                }
                                                if (hadPassword) {
                                                    putString(passwordKey, previousPassword)
                                                } else {
                                                    remove(passwordKey)
                                                }
                                                if (hadNetwork) {
                                                    putString(networkKey, previousNetwork)
                                                } else {
                                                    remove(networkKey)
                                                }
                                                if (hadName) putString(nameKey, previousName) else remove(nameKey)
                                            }
                                        }.getOrDefault(false)

                                    try {
                                        if (enteredHost.isEmpty()) {
                                            if (AnonConfig.viewOnly) {
                                                return@withContext R.string.node_required_view_only
                                            }
                                            // Explicitly cleared host selects offline-signer mode;
                                            // remove the old profile-scoped endpoint instead of
                                            // silently reconnecting to it on startup.
                                            val cleared =
                                                prefs.commitEdit {
                                                    remove(hostKey)
                                                    remove(tlsKey)
                                                    remove(portKey)
                                                    remove(usernameKey)
                                                    remove(passwordKey)
                                                    remove(networkKey)
                                                    remove(nameKey)
                                                }
                                            if (!cleared) {
                                                if (!rollback()) {
                                                    Timber.tag(TAG).w("Node preference rollback failed")
                                                }
                                                return@withContext R.string.node_storage_unavailable
                                            }
                                            return@withContext null
                                        }
                                        val parsed =
                                            NodeAddressParser.parse(enteredHost)
                                                ?: return@withContext R.string.invalid_url
                                        val nodeJson =
                                            JSONObject()
                                                .apply {
                                                    put(NodeFields.RPC_HOST.value, parsed.host)
                                                    put(NodeFields.NODE_TLS.value, parsed.useTls)
                                                    put(NodeFields.RPC_PORT.value, parsed.port)
                                                    put(NodeFields.RPC_USERNAME.value, enteredUsername)
                                                    put(NodeFields.RPC_PASSWORD.value, rpcPassword)
                                                    put(
                                                        NodeFields.RPC_NETWORK.value,
                                                        AnonConfig.getNetworkType().toString(),
                                                    )
                                                    put(NodeFields.NODE_NAME.value, "anon")
                                                }
                                        val node = Node.fromJson(nodeJson)
                                        if (node == null ||
                                            !NodeSelectionPolicy.accepts(
                                                transportController.config.value,
                                                node,
                                                AnonConfig.getNetworkType(),
                                            )
                                        ) {
                                            return@withContext when {
                                                node != null &&
                                                    NodeSelectionPolicy.clearnetTlsRequired(
                                                        transportController.config.value,
                                                        node,
                                                    ) -> R.string.clearnet_node_requires_tls

                                                NodeSelectionPolicy.remoteProxyTlsRequired(
                                                    transportController.config.value,
                                                ) -> R.string.remote_proxy_requires_tls

                                                else -> R.string.node_network_mismatch
                                            }
                                        }
                                        val persisted =
                                            prefs.commitEdit {
                                                putString(hostKey, parsed.host)
                                                putBoolean(tlsKey, parsed.useTls)
                                                putInt(portKey, parsed.port)
                                                putString(usernameKey, enteredUsername)
                                                putString(passwordKey, rpcPassword)
                                                putString(
                                                    networkKey,
                                                    AnonConfig.getNetworkType().toString(),
                                                )
                                                putString(nameKey, "anon")
                                            }
                                        if (!persisted) {
                                            if (!rollback()) {
                                                Timber.tag(TAG).w("Node preference rollback failed")
                                            }
                                            return@withContext R.string.node_storage_unavailable
                                        }
                                        if (!nodesRepository.addItem(node)) {
                                            if (!rollback()) {
                                                Timber.tag(TAG).w("Node preference rollback failed")
                                            }
                                            return@withContext R.string.node_storage_unavailable
                                        }
                                        null
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        Timber.tag(TAG).w("Node setup failed")
                                        R.string.node_storage_unavailable
                                    }
                                }
                            if (errorRes != null) {
                                error = resources.getString(errorRes)
                                return@launch
                            }
                            rpcPassPhrase.clearText()
                            rpcPassPhrase.undoState.clearHistory()
                            oNextPressed()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            Timber.tag(TAG).w("Node setup failed")
                            error = resources.getString(R.string.node_storage_unavailable)
                        } finally {
                            saving = false
                        }
                    }
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = 12.dp,
                        ),
            ) {
                Text(stringResource(R.string.next))
            }
        }
    }
}

private data class SavedNodeForm(
    val host: String,
    val username: String,
    val password: String,
)

@Preview(showBackground = true, device = "id:pixel_5")
@Composable
private fun SetupNodeComposablePreview() {
    AnonNeroTheme {
        SetupNodeComposable()
    }
}
