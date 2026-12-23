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

package dev.uhden.ui.home

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.Subaddress
import dev.uhden.services.WalletState
import dev.uhden.ui.components.SubAddressLabelDialog
import dev.uhden.ui.components.qr.QrCodeColors
import dev.uhden.ui.components.qr.QrCodeView
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.ui.util.localizedDisplayLabel
import dev.uhden.util.SecureClipboard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.inject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiveScreen(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
    navigateToSubAddresses: () -> Unit = {},
) {
    val walletState: WalletState by inject(WalletState::class.java)
    val account by walletState.accountOwner.collectAsState(null)
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val owner = account.takeUnless { locked }
    var address by remember(account) { mutableStateOf<Subaddress?>(null) }
    var savedAddressIndex by rememberSaveable(account) { mutableStateOf<Int?>(null) }
    var savedAddress by rememberSaveable(account) { mutableStateOf("") }
    var savedAddressLabel by rememberSaveable(account) { mutableStateOf("") }
    var labelDialog by remember(account) { mutableStateOf(false) }
    var issuing by remember(account) { mutableStateOf(false) }
    var loading by remember(account) { mutableStateOf(true) }
    var loadFailed by remember(account) { mutableStateOf(false) }
    var reloadKey by remember(account) { mutableIntStateOf(0) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun requestNewAddress() {
        if (locked || issuing) return
        val currentOwner = owner ?: return
        if (!walletState.isCurrentAccount(currentOwner)) return
        issuing = true
        scope.launch {
            try {
                val issued =
                    withContext(Dispatchers.IO) {
                        walletState.issueReceiveAddress(currentOwner)
                    }
                if (issued != null && walletState.isCurrentAccount(currentOwner)) {
                    address = issued
                    savedAddressIndex = issued.addressIndex
                    savedAddress = issued.address
                    savedAddressLabel = issued.label
                    loadFailed = false
                } else if (walletState.isCurrentAccount(currentOwner)) {
                    if (address == null) {
                        loadFailed = true
                    } else {
                        Toast.makeText(context, R.string.wallet_operation_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (walletState.isCurrentAccount(currentOwner)) {
                    if (address == null) {
                        loadFailed = true
                    } else {
                        Toast.makeText(context, R.string.wallet_operation_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            } finally {
                issuing = false
            }
        }
    }

    LaunchedEffect(account, locked, reloadKey) {
        if (locked) {
            labelDialog = false
            loading = false
            return@LaunchedEffect
        }
        val currentOwner =
            account ?: run {
                loading = false
                return@LaunchedEffect
            }
        if (address != null) {
            loading = false
            issuing = false
            return@LaunchedEffect
        }
        val savedIndex = savedAddressIndex
        if (savedAddress.isNotEmpty() && savedIndex != null) {
            address = Subaddress(currentOwner.index, savedIndex, savedAddress, savedAddressLabel)
            loading = false
            issuing = false
            return@LaunchedEffect
        }
        loading = true
        loadFailed = false
        issuing = true
        val issuedAddress =
            try {
                withContext(Dispatchers.IO) {
                    walletState.issueReceiveAddress(currentOwner)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } finally {
                issuing = false
            }
        if (walletState.isCurrentAccount(currentOwner)) {
            if (issuedAddress != null) {
                address = issuedAddress
                savedAddressIndex = issuedAddress.addressIndex
                savedAddress = issuedAddress.address
                savedAddressLabel = issuedAddress.label
                loadFailed = false
            } else if (address == null) {
                loadFailed = true
            }
        }
        loading = false
    }
    val issued = address
    if (labelDialog && issued != null && !locked) {
        SubAddressLabelDialog(
            label = issued.localizedDisplayLabel(),
            onSave = save@{ label ->
                labelDialog = false
                val currentOwner = owner
                if (locked || currentOwner == null || !walletState.isCurrentAccount(currentOwner)) {
                    return@save
                }
                scope.launch {
                    try {
                        val saved = withContext(Dispatchers.IO) { walletState.updateAddressLabel(label, issued) }
                        if (saved && walletState.isCurrentAccount(currentOwner)) {
                            address = Subaddress(issued.accountIndex, issued.addressIndex, issued.address, label)
                            savedAddressLabel = label
                        } else if (!saved) {
                            Toast.makeText(context, R.string.wallet_operation_failed, Toast.LENGTH_SHORT).show()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        Toast.makeText(context, R.string.wallet_operation_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onCancel = {
                labelDialog = false
            },
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.receive))
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBackPress,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                actions = {
                    IconButton(
                        onClick = { requestNewAddress() },
                        enabled = !locked && owner != null && !issuing && !loading,
                    ) {
                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.a11y_add_subaddress))
                    }
                    IconButton(
                        onClick = navigateToSubAddresses,
                    ) {
                        Icon(AnonIcons.History, contentDescription = stringResource(R.string.a11y_subaddresses))
                    }
                },
            )
        },
    ) {
        if (issued != null) {
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxSize(),
                contentPadding = it,
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Top,
            ) {
                item {
                    Text(
                        text = issued.localizedDisplayLabel(),
                        textAlign = TextAlign.Center,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable(onClickLabel = stringResource(R.string.edit)) {
                                    labelDialog = true
                                },
                        style =
                            MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                    )
                }
                item {
                    Spacer(Modifier.height(24.dp))
                }
                item {
                    QrCodeView(
                        data = issued.address,
                        contentDescription = stringResource(R.string.a11y_qr_code),
                        colors =
                            QrCodeColors(
                                background = MaterialTheme.colorScheme.background,
                                foreground = MaterialTheme.colorScheme.onBackground,
                            ),
                        modifier =
                            Modifier
                                .size(300.dp)
                                .padding(18.dp),
                    )
                }
                item {
                    Text(
                        issued.address,
                        textAlign = TextAlign.Center,
                        modifier =
                            Modifier.width(300.dp).clickable(onClickLabel = stringResource(R.string.copy)) {
                                val copied = SecureClipboard.copy(context, issued.address)
                                val result = if (copied) R.string.copied_to_clipboard else R.string.clipboard_copy_failed
                                Toast.makeText(context, result, Toast.LENGTH_SHORT).show()
                            },
                    )
                }
                item {
                    Spacer(Modifier.height(18.dp))
                }
            }
        } else if (loading) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(it),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.loading))
                }
            }
        } else {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(it)
                        .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(
                            if (loadFailed || owner != null) R.string.wallet_operation_failed else R.string.wallet_not_open,
                        ),
                        textAlign = TextAlign.Center,
                    )
                    if (owner != null) {
                        Spacer(Modifier.height(16.dp))
                        AnonOutlineButton(
                            onClick = {
                                loadFailed = false
                                loading = true
                                reloadKey++
                            },
                        ) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                }
            }
        }
    }
}

@Preview(device = "id:pixel")
@Composable
private fun ReceiveScreenPreview() {
    AnonNeroTheme {
        ReceiveScreen()
    }
}
