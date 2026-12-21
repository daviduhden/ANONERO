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

package io.anonero.ui.home.sign

import AnonNeroTheme
import AnonOutlineButton
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import io.anonero.AnonConfig
import io.anonero.R
import io.anonero.model.Wallet
import io.anonero.model.WalletManager
import io.anonero.services.WalletState
import io.anonero.ui.home.LockScreen
import io.anonero.ui.home.LockScreenMode
import io.anonero.util.SecureClipboard
import io.anonero.util.WalletPinSession
import io.anonero.util.WalletProfile
import io.anonero.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
fun SignVerifyScreen(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
) {
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val profile by walletState.profile.collectAsState(WalletSession.profile)
    // Leaving the composition also removes the PIN window and cancels outstanding work.
    if (locked || walletState.backgroundSync) return
    BackHandler { onBackPress() }
    val wallet = WalletManager.instance?.wallet
    if (wallet == null) {
        Text(
            text = stringResource(R.string.wallet_not_open),
            modifier = modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.error,
        )
        return
    }
    val account by walletState.activeAccount.collectAsState(wallet.getAccountIndex())
    key(wallet, profile, account) {
        MessageForm(modifier, onBackPress, walletState, wallet, profile, account)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageForm(
    modifier: Modifier,
    onBackPress: () -> Unit,
    walletState: WalletState,
    wallet: Wallet,
    profile: WalletProfile,
    account: Int,
) {
    fun current() =
        WalletManager.instance?.wallet === wallet && WalletSession.profile == profile &&
            wallet.getAccountIndex() == account && !walletState.backgroundSync && !walletState.backgroundSyncRunning

    val canSign = !AnonConfig.viewOnly
    var message by remember { mutableStateOf("") }
    var signature by remember { mutableStateOf("") }
    var verifyAddress by remember { mutableStateOf("") }
    var primaryAddress by remember { mutableStateOf("") }
    var verifyMessage by remember { mutableStateOf("") }
    var verifySignature by remember { mutableStateOf("") }
    var verifyResult by remember { mutableStateOf<Boolean?>(null) }
    var signing by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var signError by remember { mutableStateOf(false) }
    var verifyError by remember { mutableStateOf(false) }
    var addressError by remember { mutableStateOf(false) }
    var addressEdited by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<MessageRequest?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        try {
            val address =
                withContext(Dispatchers.IO) {
                    check(current())
                    wallet.messageAddress(account)
                }
            if (current()) {
                primaryAddress = address
                if (!addressEdited) verifyAddress = address
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            addressError = true
        }
    }

    fun doSign(
        owner: WalletPinSession,
        request: MessageRequest,
    ) {
        fun authorized() = current() && owner.wallet === wallet && owner.profile == profile && owner.current()
        if (!canSign || signing || verifying || !request.matches(message, primaryAddress) || !current()) return
        signing = true
        signError = false
        signature = ""
        scope.launch {
            try {
                val result =
                    withContext(Dispatchers.IO) {
                        request.sign(
                            viewOnly = AnonConfig.viewOnly,
                            current = {
                                ensureActive()
                                authorized()
                            },
                            sign = owner.wallet::signMessage,
                            verify = owner.wallet::verifySignedMessage,
                        )
                    }
                if (request.matches(message, primaryAddress) && current()) {
                    if (result == null || !authorized()) signError = true else signature = result
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (current() && request.matches(message, primaryAddress)) signError = true
            } finally {
                signing = false
            }
        }
    }

    fun doVerify() {
        if (signing || verifying || pending != null || !current()) return
        val request = MessageRequest(verifyMessage, verifyAddress)
        val requestedSignature = verifySignature

        fun unchanged() = request.matches(verifyMessage, verifyAddress) && requestedSignature == verifySignature && current()
        verifying = true
        verifyResult = null
        verifyError = false
        scope.launch {
            try {
                val result =
                    withContext(Dispatchers.IO) {
                        check(current())
                        request.verify(requestedSignature) { text, address, proof ->
                            ensureActive()
                            check(current())
                            wallet.verifySignedMessage(text, address, proof)
                        }
                    }
                if (unchanged()) verifyResult = result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (unchanged()) verifyError = true
            } finally {
                verifying = false
            }
        }
    }

    pending?.let { request ->
        Dialog(
            properties =
                DialogProperties(
                    usePlatformDefaultWidth = false,
                    dismissOnClickOutside = true,
                    dismissOnBackPress = true,
                    decorFitsSystemWindows = false,
                    securePolicy = SecureFlagPolicy.SecureOn,
                ),
            onDismissRequest = { pending = null },
        ) {
            LockScreen(
                mode = LockScreenMode.VERYFY_PIN,
                modifier = Modifier.fillMaxSize(),
                onVerified = { owner, _, _ ->
                    if (pending === request) {
                        pending = null
                        doSign(owner, request)
                    }
                },
            )
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sign_verify_title)) },
                navigationIcon = {
                    IconButton(onClick = onBackPress) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (addressError) {
                item { Text(stringResource(R.string.wallet_operation_failed), color = MaterialTheme.colorScheme.error) }
            }
            if (canSign) {
                item {
                    Text(stringResource(R.string.sign_verify_explanation), style = MaterialTheme.typography.bodySmall)
                }
                item {
                    Text(
                        stringResource(
                            R.string.label_value,
                            stringResource(R.string.message_signing_address),
                            primaryAddress.ifEmpty { "-" },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                item {
                    OutlinedTextField(
                        value = message,
                        onValueChange = {
                            message = it
                            signature = ""
                            signError = false
                            pending = null
                        },
                        enabled = !signing && pending == null,
                        label = { Text(stringResource(R.string.message_to_sign)) },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    AnonOutlineButton(
                        enabled = message.isNotEmpty() && primaryAddress.isNotBlank() && !signing && !verifying && pending == null,
                        onClick = {
                            if (pending == null && current()) {
                                signature = ""
                                signError = false
                                pending = MessageRequest(message, primaryAddress)
                            }
                        },
                    ) {
                        if (signing) CircularProgressIndicator() else Text(stringResource(R.string.sign))
                    }
                }
                if (signError) {
                    item { Text(stringResource(R.string.signing_failed), color = MaterialTheme.colorScheme.error) }
                }
                if (signature.isNotEmpty()) {
                    item {
                        Text(stringResource(R.string.signature), style = MaterialTheme.typography.titleSmall)
                        Text(signature, fontFamily = FontFamily.Monospace)
                    }
                    item {
                        IconButton(onClick = {
                            if (current() && signature.isNotEmpty() && !SecureClipboard.copy(context, signature)) {
                                Toast.makeText(context, R.string.clipboard_copy_failed, Toast.LENGTH_LONG).show()
                            }
                        }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.copy_signature))
                        }
                    }
                }
            }
            item {
                Text(
                    stringResource(R.string.verify_signature),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
            item {
                OutlinedTextField(
                    value = verifyAddress,
                    onValueChange = {
                        addressEdited = true
                        verifyAddress = it.trim()
                        verifyError = false
                        verifyResult = null
                    },
                    enabled = !verifying,
                    label = { Text(stringResource(R.string.address)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                OutlinedTextField(
                    value = verifyMessage,
                    onValueChange = {
                        verifyMessage = it
                        verifyError = false
                        verifyResult = null
                    },
                    enabled = !verifying,
                    label = { Text(stringResource(R.string.message)) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                OutlinedTextField(
                    value = verifySignature,
                    onValueChange = {
                        verifySignature = it.trim()
                        verifyError = false
                        verifyResult = null
                    },
                    enabled = !verifying,
                    label = { Text(stringResource(R.string.signature)) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                AnonOutlineButton(
                    enabled =
                        !signing && !verifying && pending == null && verifyMessage.isNotEmpty() &&
                            verifyAddress.isNotEmpty() && verifySignature.isNotEmpty(),
                    onClick = { doVerify() },
                ) {
                    if (verifying) CircularProgressIndicator() else Text(stringResource(R.string.verify))
                }
            }
            if (verifyResult != null) {
                item {
                    Text(
                        if (verifyResult == true) {
                            stringResource(R.string.signature_valid)
                        } else {
                            stringResource(R.string.signature_invalid)
                        },
                        color =
                            if (verifyResult == true) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (verifyError) {
                item {
                    Text(
                        stringResource(R.string.wallet_operation_failed),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Preview(device = "id:pixel_5")
@Composable
private fun SignVerifyPreview() {
    AnonNeroTheme { SignVerifyScreen() }
}
