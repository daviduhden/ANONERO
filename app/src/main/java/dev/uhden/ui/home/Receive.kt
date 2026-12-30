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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.Subaddress
import dev.uhden.services.WalletAccount
import dev.uhden.services.WalletState
import dev.uhden.ui.components.SubAddressLabelDialog
import dev.uhden.ui.components.qr.QrCodeView
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
import dev.uhden.ui.util.localizedDisplayLabel
import dev.uhden.util.MoneroAmount
import dev.uhden.util.SecureClipboard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import org.koin.java.KoinJavaComponent.inject

/**
 * Encode only the wallet-issued address and an optional exact amount. Never include a
 * local label, account index or payer identifier. Invalid input must suppress the QR.
 */
internal fun receivePayload(
    address: String,
    amount: String,
): String? {
    if (address.isEmpty() || address.any { it !in '0'..'9' && it !in 'a'..'z' && it !in 'A'..'Z' }) return null
    if (amount.isEmpty()) return address
    val atomic = MoneroAmount.parseExact(amount) ?: return null
    return "monero:$address?tx_amount=${MoneroAmount.format(atomic)}"
}

/** Re-read the selected index from the active account, never the latest or a neighboring address. */
internal fun List<Subaddress>.receiveAddress(
    account: Int,
    index: Int,
    expected: String? = null,
): Subaddress? {
    if (account < 0 || index < 0) return null
    return singleOrNull { it.accountIndex == account && it.addressIndex == index }
        ?.takeIf { it.address.isNotBlank() && (expected == null || it.address == expected) }
}

internal class ReceiveSession(
    val owner: WalletAccount,
) {
    var selectedIndex by mutableStateOf<Int?>(null)
    var amount by mutableStateOf("")
    var requested by mutableStateOf(false)
    var issuing by mutableStateOf(false)
    var loadFailed by mutableStateOf(false)
}

/**
 * The selection survives rotation and a lock in the same live navigation entry.
 * Only the index is retained across lock. Labels and addresses come from WalletState.
 */
internal enum class ReceiveIssueDisposition {
    ISSUED,
    FAILED,
    REARM,
}

internal fun receiveIssueDisposition(
    ownerCurrent: Boolean,
    issued: Subaddress?,
    accountIndex: Int,
): ReceiveIssueDisposition =
    when {
        !ownerCurrent -> {
            ReceiveIssueDisposition.REARM
        }

        issued != null && issued.accountIndex == accountIndex && issued.addressIndex > 0 -> {
            ReceiveIssueDisposition.ISSUED
        }

        else -> {
            ReceiveIssueDisposition.FAILED
        }
    }

internal class ReceiveViewModel : ViewModel() {
    private val walletState: WalletState by inject(WalletState::class.java)
    val session =
        walletState.accountOwner
            .map { it?.let(::ReceiveSession) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            walletState.backgroundSyncFlow.collect { locked ->
                if (locked) {
                    val current = session.value ?: return@collect
                    current.amount = ""
                    if (current.issuing || current.selectedIndex == null) {
                        // Discard the in-flight request so unlock issues a fresh address
                        // instead of leaving requested latched forever.
                        current.requested = false
                        current.loadFailed = false
                    }
                }
            }
        }
    }

    fun issue(form: ReceiveSession) {
        if (form !== session.value || form.issuing || !walletState.isCurrentAccount(form.owner)) return
        form.requested = true
        form.issuing = true
        form.loadFailed = false
        viewModelScope.launch {
            var issued: Subaddress? = null
            try {
                issued =
                    try {
                        withContext(Dispatchers.IO) { walletState.issueReceiveAddress(form.owner) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
            } finally {
                if (form === session.value) {
                    val ownerCurrent =
                        !walletState.backgroundSync && !walletState.backgroundSyncRunning &&
                            walletState.isCurrentAccount(form.owner)
                    val result = issued
                    when (receiveIssueDisposition(ownerCurrent, result, form.owner.index)) {
                        ReceiveIssueDisposition.ISSUED -> {
                            if (result != null) {
                                form.selectedIndex = result.addressIndex
                                form.amount = ""
                                form.loadFailed = false
                                form.requested = true
                            } else {
                                form.loadFailed = true
                                form.requested = false
                            }
                        }

                        ReceiveIssueDisposition.FAILED -> {
                            form.loadFailed = true
                            form.requested = false
                        }

                        ReceiveIssueDisposition.REARM -> {
                            form.loadFailed = false
                            form.requested = false
                        }
                    }
                }
                form.issuing = false
            }
        }
    }
}

/** Copy is a deliberate action on the displayed address, gated again just before clipboard access. */
@Composable
internal fun CopyReceiveAddress(
    owner: WalletAccount,
    address: Subaddress,
    payload: String,
    enabled: Boolean = true,
    stillDisplayed: () -> Boolean = { true },
) {
    val context = LocalContext.current
    val walletState = koinInject<WalletState>()
    val scope = rememberCoroutineScope()
    var copying by remember(owner, address.address, payload) { mutableStateOf(false) }
    AnonOutlineButton(
        enabled = enabled && !copying,
        onClick = {
            if (copying || !walletState.isCurrentAccount(owner) || !stillDisplayed()) return@AnonOutlineButton
            copying = true
            scope.launch {
                try {
                    val copied =
                        withContext(Dispatchers.IO) {
                            val current =
                                walletState.subAddresses
                                    .first()
                                    .receiveAddress(owner.index, address.addressIndex, address.address)
                            if (current == null || !walletState.isCurrentAccount(owner)) return@withContext false
                            // Serialize the last lock check with SecureClipboard.clear on lock.
                            synchronized(SecureClipboard) {
                                !walletState.backgroundSync && walletState.accountOwner.value == owner &&
                                    stillDisplayed() && SecureClipboard.copy(context, payload)
                            }
                        }
                    if (walletState.isCurrentAccount(owner)) {
                        val message = if (copied) R.string.copied_to_clipboard else R.string.clipboard_copy_failed
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    }
                } finally {
                    copying = false
                }
            }
        },
    ) {
        Text(stringResource(if (payload == address.address) R.string.receive_copy_address else R.string.receive_copy_request))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiveScreen(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
    navigateToSubAddresses: () -> Unit = {},
) {
    val walletState = koinInject<WalletState>()
    val vm = viewModel<ReceiveViewModel>()
    val account by walletState.accountOwner.collectAsState()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val hidden by walletState.hideAmountsFlow.collectAsState()
    val retained by vm.session.collectAsState()
    val form = retained?.takeIf { !locked && it.owner == account }
    val addresses by walletState.subAddresses.collectAsState(null)
    val index = form?.selectedIndex
    val issued =
        remember(addresses, form, index) {
            if (form == null || index == null) null else addresses?.receiveAddress(form.owner.index, index)
        }
    val loading =
        !locked && account != null &&
            (
                form == null ||
                    form.issuing ||
                    (!form.loadFailed && (!form.requested || (index != null && addresses == null)))
            )
    var labelDialog by remember(form, index) { mutableStateOf(false) }
    var saving by remember(form) { mutableStateOf(false) }
    var revealed by remember(form, index, hidden) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(form, form?.requested, form?.loadFailed, form?.issuing) {
        if (form != null && !form.requested && !form.loadFailed && !form.issuing) vm.issue(form)
    }

    if (labelDialog && form != null && issued != null && !locked) {
        SubAddressLabelDialog(
            label = issued.localizedDisplayLabel(),
            onSave = save@{ label ->
                labelDialog = false
                if (saving || form.issuing || form.selectedIndex != issued.addressIndex ||
                    !walletState.isCurrentAccount(form.owner)
                ) {
                    return@save
                }
                saving = true
                scope.launch {
                    try {
                        val saved =
                            withContext(Dispatchers.IO) {
                                walletState.isCurrentAccount(form.owner) && walletState.updateAddressLabel(form.owner, label, issued)
                            }
                        if (!saved && walletState.isCurrentAccount(form.owner)) {
                            Toast.makeText(context, R.string.wallet_operation_failed, Toast.LENGTH_SHORT).show()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        if (walletState.isCurrentAccount(form.owner)) {
                            Toast.makeText(context, R.string.wallet_operation_failed, Toast.LENGTH_SHORT).show()
                        }
                    } finally {
                        saving = false
                    }
                }
            },
            onCancel = { labelDialog = false },
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.receive)) },
                navigationIcon = {
                    IconButton(onClick = onBackPress) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                actions = {
                    IconButton(
                        onClick = { if (form != null && !saving) vm.issue(form) },
                        enabled = form != null && !loading && !saving,
                    ) {
                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.a11y_add_subaddress))
                    }
                    IconButton(
                        onClick = navigateToSubAddresses,
                        enabled = form != null && !loading && !saving,
                    ) {
                        Icon(AnonIcons.History, contentDescription = stringResource(R.string.a11y_subaddresses))
                    }
                },
            )
        },
    ) { padding ->
        if (locked) return@Scaffold
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = WalletLayout.maxWidth).fillMaxWidth().padding(WalletLayout.gutter),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
            ) {
                when {
                    loading -> {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.loading))
                    }

                    form == null -> {
                        Text(stringResource(R.string.wallet_not_open))
                    }

                    form.loadFailed || issued == null -> {
                        Text(
                            stringResource(R.string.wallet_operation_failed),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        AnonOutlineButton(onClick = { vm.issue(form) }) {
                            Text(stringResource(if (form.loadFailed) R.string.retry else R.string.a11y_add_subaddress))
                        }
                    }

                    else -> {
                        Text(
                            issued.localizedDisplayLabel(),
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.semantics { heading() },
                        )
                        TextButton(
                            enabled = !saving,
                            modifier = Modifier.heightIn(min = WalletLayout.touch),
                            onClick = { labelDialog = true },
                        ) {
                            Text(stringResource(R.string.set_subaddress_label))
                        }
                        val amount = form.amount
                        val visible = !hidden || revealed
                        val payload =
                            remember(issued.address, amount, visible) {
                                if (!visible && amount.isNotEmpty()) null else receivePayload(issued.address, amount)
                            }
                        if (payload != null) {
                            QrCodeView(
                                data = payload,
                                contentDescription = stringResource(R.string.a11y_qr_code),
                                modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f),
                            )
                        }
                        Text(
                            issued.address,
                            fontFamily = robotoMonoFamily,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                        if (visible) {
                            OutlinedTextField(
                                value = amount,
                                onValueChange = { value ->
                                    if (walletState.isCurrentAccount(form.owner) && !form.issuing) {
                                        form.amount = value.trim()
                                    }
                                },
                                label = { Text(stringResource(R.string.receive_amount)) },
                                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = robotoMonoFamily),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                                singleLine = true,
                                isError = payload == null,
                                supportingText = {
                                    Text(stringResource(if (payload == null) R.string.positive_amount else R.string.receive_amount_hint))
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (hidden) {
                            TextButton(
                                onClick = { revealed = !revealed },
                                modifier = Modifier.heightIn(min = WalletLayout.touch),
                            ) {
                                Text(stringResource(if (revealed) R.string.review_hide else R.string.receive_show_amount))
                            }
                        }
                        if (payload != null) {
                            CopyReceiveAddress(form.owner, issued, payload) {
                                form === vm.session.value && form.selectedIndex == issued.addressIndex &&
                                    !form.issuing && !form.loadFailed && form.amount == amount &&
                                    (amount.isEmpty() || !walletState.hideAmountsFlow.value || revealed)
                            }
                        }
                        Text(
                            stringResource(R.string.receive_verify),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
