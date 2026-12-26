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

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.PendingTransaction
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.WalletAccount
import dev.uhden.services.WalletState
import dev.uhden.ui.home.graph.routes.ReviewRequest
import dev.uhden.ui.home.graph.routes.ReviewTransactionRoute
import dev.uhden.ui.home.graph.routes.SendScreenRoute
import dev.uhden.ui.home.graph.routes.newReviewRoute
import dev.uhden.ui.home.spend.prepareUnsignedExport
import dev.uhden.ui.home.spend.qr.ExportType
import dev.uhden.ui.home.spend.qr.ImportEvents
import dev.uhden.ui.home.spend.qr.QRExchangeScreen
import dev.uhden.ui.home.spend.qr.QrImportException
import dev.uhden.ui.home.spend.qr.SpendQRExchangeParam
import dev.uhden.ui.home.spend.qr.URQRScanner
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.util.AddressValidationSnapshot
import dev.uhden.util.Formats
import dev.uhden.util.MoneroAmount
import dev.uhden.util.MultiPaymentPolicy
import dev.uhden.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import org.koin.java.KoinJavaComponent.inject
import timber.log.Timber

private const val TAG = "PayToMany"

/** Stable resource IDs keep wallet2 diagnostic text out of user-facing errors. */
enum class PayToManyError(
    @StringRes val messageRes: Int,
) {
    WALLET_NOT_OPEN(R.string.wallet_not_open),
    NOT_CONNECTED(R.string.wallet_not_connected_to_node_please_check_network),
    KEY_IMAGES_REQUIRE_FULL_NODE(R.string.key_images_require_trusted_daemon),
    EXPORT_FAILED(R.string.could_not_export_unsigned),
    INSUFFICIENT_FUNDS(R.string.total_exceeds_balance),
    CONSTRUCTION_FAILED(R.string.transaction_construction_failed),
}

data class RecipientInput(
    val address: String = "",
    val amount: String = "",
)

/*
 * Validates an exact XMR decimal string and converts it to atomic units. Floating point
 * is never used: amounts in Monero must be exact to 10^-12 XMR.
 */
fun parseExactAmount(text: String): Long? = MoneroAmount.parseExact(text)

/**
 * Builds one pending payment from a snapshot of destination and atomic-amount pairs.
 * Rechecks the wallet, profile, and applied transport after address validation because
 * those can change before construction. The review screen owns submission.
 */
class PayToManyViewModel : ViewModel() {
    private val walletHandler: AnonWalletHandler by inject(AnonWalletHandler::class.java)
    private val walletState: WalletState by inject(WalletState::class.java)
    private val _error = MutableStateFlow<PayToManyError?>(null)
    val error: StateFlow<PayToManyError?> = _error
    private val _preparing = MutableStateFlow(false)
    val preparing: StateFlow<Boolean> = _preparing

    fun clearError() {
        _error.value = null
    }

    fun reportError(error: PayToManyError) {
        _error.value = error
    }

    internal suspend fun prepare(
        owner: WalletAccount,
        recipients: List<Pair<String, Long>>,
    ): PendingTransaction? =
        withContext(Dispatchers.IO) {
            if (!_preparing.compareAndSet(false, true)) return@withContext null
            try {
                walletState.walletNetworkMutex.withLock {
                    _error.value = null
                    var pendingForCleanup: PendingTransaction? = null

                    fun disposePending() {
                        val wallet = owner.wallet
                        val current = pendingForCleanup
                        if (current != null && wallet.getPendingTx() === current) {
                            wallet.disposePendingTransaction()
                        }
                        pendingForCleanup = null
                    }
                    try {
                        val request = recipients.toList()
                        if (MultiPaymentPolicy.totalOrNull(request) == null) {
                            _error.value = PayToManyError.CONSTRUCTION_FAILED
                            return@withContext null
                        }
                        val wallet = owner.wallet
                        if (!walletState.isCurrentAccount(owner)) {
                            _error.value = PayToManyError.WALLET_NOT_OPEN
                            return@withContext null
                        }
                        if (!hasAppliedTransport(wallet) ||
                            wallet.fullStatus.connectionStatus != Wallet.ConnectionStatus.ConnectionStatus_Connected
                        ) {
                            _error.value = PayToManyError.NOT_CONNECTED
                            return@withContext null
                        }
                        if (!walletState.isCurrentAccount(owner) ||
                            request.any { !wallet.validateAddress(it.first) }
                        ) {
                            _error.value = PayToManyError.CONSTRUCTION_FAILED
                            return@withContext null
                        }
                        if (!walletState.isCurrentAccount(owner) || !hasAppliedTransport(wallet)) {
                            _error.value = PayToManyError.NOT_CONNECTED
                            return@withContext null
                        }
                        val pending =
                            wallet.createTransactionMultDest(
                                account = owner.index,
                                destinations = request.map { it.first },
                                amounts = request.map { it.second },
                            )
                        pendingForCleanup = pending

                        fun ownsDraft() = walletState.isCurrentAccount(owner) && wallet.getPendingTx() === pending
                        check(ownsDraft() && pending.getErrorString().isNullOrEmpty()) { "Multi-destination construction failed" }
                        if (!ownsDraft() || !hasAppliedTransport(wallet)) {
                            disposePending()
                            _error.value = PayToManyError.NOT_CONNECTED
                            return@withContext null
                        }
                        val cacheDir = AnonConfig.context?.cacheDir
                        val exported =
                            cacheDir != null &&
                                prepareUnsignedExport(cacheDir) {
                                    ownsDraft() && pending.commit(it.path, true) && ownsDraft()
                                }
                        if (!exported) {
                            disposePending()
                            Timber.tag(TAG).e("Unsigned export failed")
                            _error.value = PayToManyError.EXPORT_FAILED
                            return@withContext null
                        }
                        if (!ownsDraft()) {
                            disposePending()
                            _error.value = PayToManyError.WALLET_NOT_OPEN
                            return@withContext null
                        }
                        pendingForCleanup = null
                        pending
                    } catch (cancelled: CancellationException) {
                        disposePending()
                        throw cancelled
                    } catch (_: Exception) {
                        disposePending()
                        Timber.tag(TAG).e("Multi-destination transaction preparation failed")
                        _error.value = PayToManyError.CONSTRUCTION_FAILED
                        null
                    }
                }
            } finally {
                _preparing.value = false
            }
        }

    /**
     * A view-only wallet needs the spend wallet's key images before it can build an
     * unsigned set. Use the same conservative fee reserve as the single-recipient flow.
     */
    internal suspend fun requiresKeyImages(
        owner: WalletAccount,
        total: Long,
    ): Boolean? =
        withContext(Dispatchers.IO) {
            walletState.walletNetworkMutex.withLock {
                val wallet = owner.wallet
                if (!walletState.isCurrentAccount(owner)) {
                    _error.value = PayToManyError.WALLET_NOT_OPEN
                    return@withLock null
                }
                if (!hasAppliedTransport(wallet)) {
                    _error.value = PayToManyError.NOT_CONNECTED
                    return@withLock null
                }
                val unknownKeyImages =
                    try {
                        wallet.hasUnknownKeyImages()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        _error.value = PayToManyError.CONSTRUCTION_FAILED
                        return@withLock null
                    }
                if (!walletState.isCurrentAccount(owner)) {
                    _error.value = PayToManyError.WALLET_NOT_OPEN
                    return@withLock null
                }
                when (keyImageAction(unknownKeyImages, wallet.isLightWallet)) {
                    KeyImageAction.CONTINUE -> {
                        Unit
                    }

                    KeyImageAction.EXCHANGE -> {
                        return@withLock true
                    }

                    KeyImageAction.REQUIRE_FULL_NODE -> {
                        _error.value = PayToManyError.KEY_IMAGES_REQUIRE_FULL_NODE
                        return@withLock null
                    }
                }
                val insufficient =
                    try {
                        total >= wallet.viewOnlyBalanceFor(owner.index)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        _error.value = PayToManyError.CONSTRUCTION_FAILED
                        return@withLock null
                    }
                if (!walletState.isCurrentAccount(owner)) {
                    _error.value = PayToManyError.WALLET_NOT_OPEN
                    return@withLock null
                }
                if (insufficient) {
                    _error.value = PayToManyError.INSUFFICIENT_FUNDS
                    return@withLock null
                }
                false
            }
        }

    private fun hasAppliedTransport(wallet: Wallet): Boolean =
        try {
            walletHandler.requireAppliedTransport(wallet)
            true
        } catch (_: IllegalStateException) {
            false
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PayToManyScreen(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
    navigateToReview: (ReviewTransactionRoute) -> Unit = {},
) {
    val walletState = koinInject<WalletState>()
    val owner by walletState.accountOwner.collectAsState()
    key(owner) {
        PaymentForm(modifier, onBackPress, navigateToReview, walletState, owner)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaymentForm(
    modifier: Modifier,
    onBackPress: () -> Unit,
    navigateToReview: (ReviewTransactionRoute) -> Unit,
    walletState: WalletState,
    owner: WalletAccount?,
) {
    val viewModel = viewModel<PayToManyViewModel>()
    val scope = rememberCoroutineScope()
    val error by viewModel.error.collectAsState()
    val preparing by viewModel.preparing.collectAsState()
    val unlockedBalanceState by walletState.unLockedBalance.collectAsState(null)
    val unlockedBalance = unlockedBalanceState ?: 0L
    val hideAmounts by walletState.hideAmountsFlow.collectAsState(false)
    val offline by walletState.offlineFlow.collectAsState(false)
    val amountsHidden = hideAmounts || offline
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val recipients =
        rememberSaveable(
            saver =
                listSaver<SnapshotStateList<RecipientInput>, String>(
                    save = { list -> list.flatMap { listOf(it.address, it.amount) } },
                    restore = { saved ->
                        mutableStateListOf<RecipientInput>().apply {
                            saved.chunked(2).forEach { pair ->
                                add(RecipientInput(pair.getOrElse(0) { "" }, pair.getOrElse(1) { "" }))
                            }
                        }
                    },
                ),
        ) {
            mutableStateListOf(RecipientInput(), RecipientInput())
        }
    var submitted by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var scanningRecipient by remember { mutableStateOf<Int?>(null) }
    var qrScannerParam by remember { mutableStateOf<SpendQRExchangeParam?>(null) }
    var keyImageResubmit by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val resources = LocalResources.current

    fun clearDraft() {
        recipients.clear()
        recipients.add(RecipientInput())
        recipients.add(RecipientInput())
        submitted = false
        showScanner = false
        scanningRecipient = null
        qrScannerParam = null
        keyImageResubmit = 0
        viewModel.clearError()
    }

    LaunchedEffect(locked) {
        if (locked) clearDraft()
    }

    LaunchedEffect(owner) {
        if (owner != null) {
            scanningRecipient = null
            showScanner = false
            viewModel.clearError()
        }
    }

    BackHandler { onBackPress() }

    val inputSnapshot = recipients.toList()
    val addresses = inputSnapshot.map { it.address }
    val parsed = inputSnapshot.map { parseExactAmount(it.amount) }
    // Keep the address list beside its results. Adding or removing a row can make
    // a previous result stale even when the address at a given index is unchanged.
    val validation by produceState<AddressValidationSnapshot?>(initialValue = null, addresses) {
        val checked =
            withContext(Dispatchers.IO) {
                val wallet = owner?.wallet
                addresses.map { address -> address.isNotBlank() && wallet?.validateAddress(address) == true }
            }
        value = AddressValidationSnapshot(addresses, checked)
    }
    val amountsValid = parsed.all { it != null }
    val request = inputSnapshot.mapIndexed { index, recipient -> recipient.address to (parsed[index] ?: 0L) }
    val total = MultiPaymentPolicy.totalOrNull(request)
    val valid =
        !locked && !offline && owner != null && validation?.allValidFor(addresses) == true && amountsValid &&
            total != null && (AnonConfig.viewOnly || total < unlockedBalance)

    fun submit(checkKeyImages: Boolean) {
        if (locked || preparing || submitted) return
        val currentOwner = owner ?: return
        if (!valid || !walletState.isCurrentAccount(currentOwner)) return
        val clickInputs = recipients.toList()
        val clickAddresses = clickInputs.map { it.address }
        if (validation?.allValidFor(clickAddresses) != true) return
        val destinations = ArrayList<Pair<String, Long>>(clickInputs.size)
        for (recipient in clickInputs) {
            val clickAmount = parseExactAmount(recipient.amount) ?: return
            destinations.add(recipient.address to clickAmount)
        }
        val clickTotal = MultiPaymentPolicy.totalOrNull(destinations) ?: return
        if (!checkKeyImages && clickTotal >= unlockedBalance) {
            viewModel.reportError(PayToManyError.INSUFFICIENT_FUNDS)
            return
        }
        submitted = true
        scope.launch {
            try {
                if (checkKeyImages) {
                    val needsKeyImages = viewModel.requiresKeyImages(currentOwner, clickTotal) ?: return@launch
                    if (!walletState.isCurrentAccount(currentOwner)) return@launch
                    if (needsKeyImages) {
                        qrScannerParam =
                            SpendQRExchangeParam(
                                exportType = ExportType.OUTPUT,
                                title = resources.getString(R.string.outputs),
                                ctaText = resources.getString(R.string.scan_key_images),
                            )
                        return@launch
                    }
                }
                val pending = viewModel.prepare(currentOwner, destinations)
                if (pending != null && walletState.isCurrentAccount(currentOwner) &&
                    currentOwner.wallet.getPendingTx() === pending
                ) {
                    navigateToReview(
                        newReviewRoute(
                            ReviewRequest(
                                toAddress = "",
                                addresses = destinations.map { it.first },
                                amounts = destinations.map { it.second },
                                wallet = currentOwner.wallet,
                                profile = currentOwner.profile,
                                account = currentOwner.index,
                            ),
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Timber.tag(TAG).e("Multi-destination preparation failed")
            } finally {
                submitted = false
            }
        }
    }

    LaunchedEffect(keyImageResubmit) {
        if (keyImageResubmit > 0) {
            submit(checkKeyImages = true)
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.pay_to_many)) },
                navigationIcon = {
                    IconButton(onClick = onBackPress) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                actions = {
                    if (!AnonConfig.viewOnly) {
                        IconButton(
                            enabled = !locked && !preparing && !submitted,
                            onClick = {
                                scanningRecipient = null
                                qrScannerParam = null
                                showScanner = true
                            },
                        ) {
                            Icon(AnonIcons.Scan, contentDescription = stringResource(R.string.scan))
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).imePadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.pay_to_many_description),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            items(recipients.size) { index ->
                val recipient = recipients[index]
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.pay_to_many_recipient, index + 1),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        if (recipients.size > 1) {
                            IconButton(enabled = !preparing && !submitted, onClick = { recipients.removeAt(index) }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.remove_recipient))
                            }
                        }
                    }
                    OutlinedTextField(
                        enabled = !preparing && !submitted,
                        value = recipient.address,
                        onValueChange = {
                            viewModel.clearError()
                            recipients[index] = recipient.copy(address = it.trim())
                        },
                        label = { Text(stringResource(R.string.address)) },
                        isError = recipient.address.isNotBlank() && validation?.isValidAt(addresses, index) != true,
                        supportingText = {
                            if (recipient.address.isNotBlank() && validation?.isValidAt(addresses, index) != true) {
                                Text(stringResource(R.string.invalid_address))
                            }
                        },
                        minLines = 2,
                        trailingIcon = {
                            IconButton(
                                enabled = !locked && !preparing && !submitted,
                                onClick = {
                                    scanningRecipient = index
                                    qrScannerParam = null
                                    showScanner = true
                                },
                            ) {
                                Icon(AnonIcons.Scan, contentDescription = stringResource(R.string.scan))
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    )
                    OutlinedTextField(
                        enabled = !preparing && !submitted,
                        value = recipient.amount,
                        onValueChange = {
                            viewModel.clearError()
                            recipients[index] = recipient.copy(amount = it.trim())
                        },
                        label = { Text(stringResource(R.string.amount)) },
                        isError = recipient.amount.isNotBlank() && parsed[index] == null,
                        supportingText = {
                            if (recipient.amount.isNotBlank() && parsed[index] == null) {
                                Text(stringResource(R.string.positive_amount))
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions =
                            KeyboardOptions(
                                imeAction = ImeAction.Next,
                                keyboardType = KeyboardType.Decimal,
                            ),
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(R.string.total), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (amountsHidden) Formats.maskAmount(total ?: 0L) else Formats.getExactDisplayAmount(total ?: 0L),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            item {
                Text(
                    stringResource(
                        R.string.available_balance_amount,
                        if (amountsHidden) {
                            Formats.maskAmount(unlockedBalance)
                        } else {
                            Formats.getDisplayAmount(unlockedBalance)
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
                if (total != null && total >= unlockedBalance) {
                    Text(
                        stringResource(R.string.total_exceeds_balance),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (error != null) {
                item {
                    Text(
                        error?.let { stringResource(it.messageRes) } ?: "",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        enabled = !preparing && !submitted && recipients.size < MultiPaymentPolicy.MAX_RECIPIENTS,
                        onClick = {
                            if (recipients.size < MultiPaymentPolicy.MAX_RECIPIENTS) recipients.add(RecipientInput())
                        },
                    ) {
                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_recipient))
                    }
                    AnonOutlineButton(
                        enabled = valid && !preparing && !submitted,
                        modifier = Modifier.weight(1f),
                        onClick = { submit(checkKeyImages = AnonConfig.viewOnly) },
                    ) {
                        if (preparing) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(R.string.next))
                        }
                    }
                }
            }
        }
    }

    if (showScanner && !locked) {
        URQRScanner(
            acceptUr = scanningRecipient == null,
            onQRCodeScanned = { code ->
                val target = scanningRecipient
                val requestedOwner = owner
                val profile = WalletSession.profile
                val manager = WalletManager.instance
                scanningRecipient = null
                showScanner = false
                scope.launch {
                    val parsed =
                        withContext(Dispatchers.IO) {
                            if (code.isEmpty()) null else SendScreenRoute.parse(code)
                        }
                    if (locked) return@launch
                    val targetIndex = target?.takeIf { it in recipients.indices }
                    if (parsed != null &&
                        parsed.paymentId == null &&
                        requestedOwner != null &&
                        WalletSession.profile == profile &&
                        WalletManager.instance === manager &&
                        walletState.isCurrentAccount(requestedOwner) &&
                        !walletState.backgroundSync &&
                        !walletState.backgroundSyncRunning
                    ) {
                        val index =
                            targetIndex
                                ?: recipients.indexOfFirst { it.address.isBlank() }.takeIf { it >= 0 }
                                ?: 0
                        if (index in recipients.indices) {
                            val recipient = recipients[index]
                            recipients[index] =
                                recipient.copy(
                                    address = parsed.address,
                                    amount =
                                        if (recipient.amount.isBlank() && parsed.amount > 0L) {
                                            MoneroAmount.format(parsed.amount)
                                        } else {
                                            recipient.amount
                                        },
                                )
                        }
                    } else {
                        val message =
                            resources.getString(
                                if (parsed?.paymentId != null) {
                                    R.string.payment_id_unsupported_pay_to_many
                                } else {
                                    R.string.invalid_qr_code
                                },
                            )
                        android.widget.Toast
                            .makeText(context, message, android.widget.Toast.LENGTH_LONG)
                            .show()
                    }
                }
            },
            onDismiss = {
                scanningRecipient = null
                showScanner = false
            },
            onURResult = { result ->
                if (scanningRecipient != null) {
                    scanningRecipient = null
                    showScanner = false
                    android.widget.Toast
                        .makeText(context, resources.getString(R.string.invalid_qr_code), android.widget.Toast.LENGTH_LONG)
                        .show()
                } else {
                    when (result.getOrNull()) {
                        ImportEvents.IMPORT_OUTPUTS -> {
                            showScanner = false
                            qrScannerParam =
                                SpendQRExchangeParam(
                                    exportType = ExportType.IMAGE,
                                    title = resources.getString(R.string.key_images),
                                    ctaText = resources.getString(R.string.scan_unsigned_tx),
                                )
                        }

                        ImportEvents.IMPORT_KEY_IMAGES -> {
                            showScanner = false
                            keyImageResubmit++
                        }

                        ImportEvents.IMPORT_UNSIGNED_TX -> {
                            showScanner = false
                            val currentOwner = owner
                            if (!AnonConfig.viewOnly && currentOwner != null &&
                                walletState.isCurrentAccount(currentOwner)
                            ) {
                                navigateToReview(
                                    newReviewRoute(
                                        ReviewRequest(
                                            toAddress = "",
                                            wallet = currentOwner.wallet,
                                            profile = currentOwner.profile,
                                            account = currentOwner.index,
                                        ),
                                    ),
                                )
                            }
                        }

                        null -> {
                            showScanner = false
                            val message =
                                resources.getString(
                                    (result.exceptionOrNull() as? QrImportException)?.messageRes
                                        ?: R.string.invalid_qr_code,
                                )
                            android.widget.Toast
                                .makeText(context, message, android.widget.Toast.LENGTH_LONG)
                                .show()
                        }
                    }
                }
            },
            showScanner = showScanner,
        )
    }

    if (qrScannerParam != null && !locked) {
        QRExchangeScreen(
            params = qrScannerParam!!,
            onBackPressed = {
                qrScannerParam = null
            },
            onNavigateToHome = {
                qrScannerParam = null
                showScanner = false
                onBackPress()
            },
            onCtaCalled = {
                qrScannerParam = null
                scanningRecipient = null
                showScanner = true
            },
            modifier = Modifier,
        )
    }
}

@Preview(device = "id:pixel_5")
@Composable
private fun PayToManyPreview() {
    AnonNeroTheme { PayToManyScreen() }
}
