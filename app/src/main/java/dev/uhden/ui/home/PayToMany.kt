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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.WalletAccount
import dev.uhden.services.WalletState
import dev.uhden.ui.home.graph.routes.ReviewDraftKind
import dev.uhden.ui.home.graph.routes.ReviewRequest
import dev.uhden.ui.home.graph.routes.ReviewTransactionRoute
import dev.uhden.ui.home.graph.routes.SendScreenRoute
import dev.uhden.ui.home.graph.routes.newReviewRoute
import dev.uhden.ui.home.spend.qr.ExportType
import dev.uhden.ui.home.spend.qr.ImportEvents
import dev.uhden.ui.home.spend.qr.QRExchangeScreen
import dev.uhden.ui.home.spend.qr.QrImportException
import dev.uhden.ui.home.spend.qr.SpendQRExchangeParam
import dev.uhden.ui.home.spend.qr.URQRScanner
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
import dev.uhden.util.AddressValidationSnapshot
import dev.uhden.util.Formats
import dev.uhden.util.MoneroAmount
import dev.uhden.util.MultiPaymentPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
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
    INSUFFICIENT_FUNDS(R.string.total_exceeds_balance),
    CONSTRUCTION_FAILED(R.string.transaction_construction_failed),
}

data class RecipientInput(
    val address: String = "",
    val amount: String = "",
)

internal class PayToManyDraft(
    val owner: WalletAccount,
) {
    val recipients = mutableStateListOf(RecipientInput(), RecipientInput())
    var submitted by mutableStateOf(false)
}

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
    internal val draft = walletState.paymentDraft(viewModelScope, ::PayToManyDraft)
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
                        val form = draft.value

                        fun current() =
                            form != null && form === draft.value && form.owner == owner &&
                                walletState.isCurrentAccount(owner) && form.recipients.toList().matchesPayment(request)
                        if (!current()) {
                            _error.value = PayToManyError.WALLET_NOT_OPEN
                            return@withContext null
                        }
                        if (!hasAppliedTransport(wallet) ||
                            wallet.fullStatus.connectionStatus != Wallet.ConnectionStatus.ConnectionStatus_Connected
                        ) {
                            _error.value = PayToManyError.NOT_CONNECTED
                            return@withContext null
                        }
                        if (!current() ||
                            request.any { !wallet.validateAddress(it.first) }
                        ) {
                            _error.value = PayToManyError.CONSTRUCTION_FAILED
                            return@withContext null
                        }
                        if (!current() || !hasAppliedTransport(wallet)) {
                            _error.value = PayToManyError.NOT_CONNECTED
                            return@withContext null
                        }
                        // Refresh may discover new outputs while waiting for the construction lock.
                        if (AnonConfig.viewOnly) check(!wallet.hasUnknownKeyImages())
                        if (!current() || !hasAppliedTransport(wallet)) {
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
                        ensureActive()

                        fun ownsDraft() = current() && wallet.getPendingTx() === pending
                        check(ownsDraft() && pending.getErrorString().isNullOrEmpty()) { "Multi-destination construction failed" }
                        if (!ownsDraft() || !hasAppliedTransport(wallet)) {
                            disposePending()
                            _error.value = PayToManyError.NOT_CONNECTED
                            return@withContext null
                        }
                        // Keep the native request in memory until Review explicitly authorizes export.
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
     * unsigned set. Only check the spendable balance after unknown images are resolved.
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
                val action = keyImageAction(unknownKeyImages, wallet.isLightWallet)
                if (action == KeyImageAction.EXCHANGE) return@withLock true
                if (action != KeyImageAction.CONTINUE) {
                    _error.value = PayToManyError.KEY_IMAGES_REQUIRE_FULL_NODE
                    return@withLock null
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
    val viewModel = viewModel<PayToManyViewModel>()
    val account by walletState.accountOwner.collectAsState()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val retained by viewModel.draft.collectAsState()
    val draft = retained?.takeIf { !locked && it.owner == account }
    key(draft) {
        PaymentForm(modifier, onBackPress, navigateToReview, walletState, viewModel, draft)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaymentForm(
    modifier: Modifier,
    onBackPress: () -> Unit,
    navigateToReview: (ReviewTransactionRoute) -> Unit,
    walletState: WalletState,
    viewModel: PayToManyViewModel,
    draft: PayToManyDraft?,
) {
    val scope = rememberCoroutineScope()
    val error by viewModel.error.collectAsState()
    val preparing by viewModel.preparing.collectAsState()
    val unlockedBalanceState by walletState.unLockedBalance.collectAsState(null)
    val unlockedBalance = unlockedBalanceState ?: 0L
    val hideAmounts by walletState.hideAmountsFlow.collectAsState()
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val amountsHidden = hideAmounts || offline
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val owner = draft?.owner
    val recipients = draft?.recipients ?: remember { mutableStateListOf<RecipientInput>() }
    val submitted = draft?.submitted == true
    var readingQr by remember { mutableStateOf(false) }
    val busy = preparing || submitted || readingQr
    val editable = !locked && !busy && draft != null
    var showScanner by remember { mutableStateOf(false) }
    var scanningRecipient by remember { mutableStateOf<Int?>(null) }
    var qrScannerParam by remember { mutableStateOf<SpendQRExchangeParam?>(null) }
    val context = LocalContext.current
    val resources = LocalResources.current

    LaunchedEffect(draft) { viewModel.clearError() }

    BackHandler { if (!busy) onBackPress() }

    val inputSnapshot = recipients.toList()
    var awaitingKeyImages by remember(inputSnapshot) { mutableStateOf<List<RecipientInput>?>(null) }
    val addresses = remember(inputSnapshot) { inputSnapshot.map { it.address } }
    val parsed = remember(inputSnapshot) { inputSnapshot.map { parseExactAmount(it.amount) } }
    // A prior result is never usable for a changed row or a different number of rows.
    val validation by produceState<AddressValidationSnapshot?>(initialValue = null, addresses) {
        val previous = value
        val checked =
            withContext(Dispatchers.IO) {
                val wallet = owner?.wallet
                addresses.mapIndexed { index, address ->
                    when {
                        wallet == null || address.isBlank() -> {
                            false
                        }

                        previous != null && previous.addresses.getOrNull(index) == address -> {
                            previous.valid.getOrNull(index) == true
                        }

                        else -> {
                            try {
                                wallet.validateAddress(address)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                false
                            }
                        }
                    }
                }
            }
        value = AddressValidationSnapshot(addresses, checked)
    }
    val amountsValid = parsed.all { it != null }
    val total =
        remember(inputSnapshot) {
            MultiPaymentPolicy.totalOrNull(inputSnapshot.mapIndexed { index, recipient -> recipient.address to (parsed[index] ?: 0L) })
        }
    val valid =
        !locked && !offline && owner != null && validation?.allValidFor(addresses) == true && amountsValid &&
            total != null && (AnonConfig.viewOnly || total < unlockedBalance)

    fun submit(checkKeyImages: Boolean) {
        if (locked || preparing || readingQr || draft == null || draft.submitted || viewModel.draft.value !== draft) return
        val currentOwner = draft.owner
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
        draft.submitted = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                if (checkKeyImages) {
                    val needsKeyImages = viewModel.requiresKeyImages(currentOwner, clickTotal) ?: return@launch
                    if (!walletState.isCurrentAccount(currentOwner) || draft !== viewModel.draft.value) return@launch
                    if (needsKeyImages) {
                        awaitingKeyImages = clickInputs
                        qrScannerParam =
                            SpendQRExchangeParam(
                                exportType = ExportType.OUTPUT,
                                title = resources.getString(R.string.outputs),
                                ctaText = resources.getString(R.string.scan_key_images),
                            )
                        return@launch
                    }
                }
                if (draft !== viewModel.draft.value || clickInputs != recipients.toList()) return@launch
                val pending = viewModel.prepare(currentOwner, destinations)
                if (pending != null && walletState.isCurrentAccount(currentOwner) &&
                    draft === viewModel.draft.value && clickInputs == recipients.toList() &&
                    currentOwner.wallet.getPendingTx() === pending
                ) {
                    navigateToReview(
                        newReviewRoute(
                            ReviewRequest(
                                toAddress = "",
                                draftKind = ReviewDraftKind.MULTI_PENDING,
                                addresses = destinations.map { it.first },
                                amounts = destinations.map { it.second },
                                wallet = currentOwner.wallet,
                                profile = currentOwner.profile,
                                account = currentOwner.index,
                                draftTransaction = pending,
                            ),
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                viewModel.reportError(PayToManyError.CONSTRUCTION_FAILED)
                Timber.tag(TAG).e("Multi-destination preparation failed")
            } finally {
                draft.submitted = false
            }
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.pay_to_many)) },
                navigationIcon = {
                    IconButton(onClick = onBackPress, enabled = !busy) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                actions = {
                    if (!AnonConfig.viewOnly) {
                        IconButton(
                            enabled = editable,
                            onClick = {
                                awaitingKeyImages = null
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
            modifier = Modifier.padding(padding).imePadding().fillMaxWidth(),
            contentPadding = PaddingValues(WalletLayout.gutter),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
        ) {
            item {
                Text(
                    stringResource(R.string.pay_to_many_description),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.widthIn(max = WalletLayout.maxWidth).fillMaxWidth(),
                )
            }
            items(inputSnapshot.size) { index ->
                val recipient = inputSnapshot[index]
                val rowLabel = stringResource(R.string.pay_to_many_recipient, index + 1)
                val invalidAddress =
                    recipient.address.isNotBlank() && validation?.matches(addresses) == true &&
                        validation?.isValidAt(addresses, index) != true
                Column(
                    modifier = Modifier.widthIn(max = WalletLayout.maxWidth).fillMaxWidth().padding(top = WalletLayout.gap),
                    verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            rowLabel,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        if (recipients.size > 1) {
                            IconButton(
                                enabled = editable,
                                modifier = Modifier.semantics { stateDescription = rowLabel },
                                onClick = {
                                    if (recipients.size > 1 && recipients.getOrNull(index) === recipient) {
                                        recipients.removeAt(index)
                                        viewModel.clearError()
                                    }
                                },
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.remove_recipient))
                            }
                        }
                    }
                    OutlinedTextField(
                        enabled = editable,
                        value = recipient.address,
                        onValueChange = {
                            viewModel.clearError()
                            recipients.getOrNull(index)?.let { latest ->
                                recipients[index] = latest.copy(address = it.trim())
                            }
                        },
                        label = { Text(stringResource(R.string.address)) },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = robotoMonoFamily),
                        isError = invalidAddress,
                        supportingText = { if (invalidAddress) Text(stringResource(R.string.invalid_address)) },
                        minLines = 2,
                        maxLines = 6,
                        trailingIcon = {
                            IconButton(
                                enabled = editable,
                                modifier = Modifier.semantics { stateDescription = rowLabel },
                                onClick = {
                                    awaitingKeyImages = null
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
                        enabled = editable,
                        value = recipient.amount,
                        onValueChange = {
                            viewModel.clearError()
                            recipients.getOrNull(index)?.let { latest ->
                                recipients[index] = latest.copy(amount = it.trim())
                            }
                        },
                        label = { Text(stringResource(R.string.payment_amount_xmr)) },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = robotoMonoFamily),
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
                Column(
                    modifier = Modifier.widthIn(max = WalletLayout.maxWidth).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
                ) {
                    TextButton(
                        enabled = editable && recipients.size < MultiPaymentPolicy.MAX_RECIPIENTS,
                        modifier = Modifier.heightIn(min = WalletLayout.touch),
                        onClick = {
                            if (recipients.size < MultiPaymentPolicy.MAX_RECIPIENTS) {
                                recipients.add(RecipientInput())
                                viewModel.clearError()
                            }
                        },
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null) // The adjacent label names the action.
                        Text(stringResource(R.string.add_recipient), modifier = Modifier.padding(start = WalletLayout.gap))
                    }
                    Text(
                        stringResource(R.string.total),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = WalletLayout.gap),
                    )
                    Text(
                        when {
                            amountsHidden -> Formats.HIDDEN_AMOUNT
                            total == null -> stringResource(R.string.payment_incomplete)
                            else -> Formats.getExactDisplayAmount(total)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        fontFamily = if (amountsHidden || total != null) robotoMonoFamily else null,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (amountsHidden || unlockedBalanceState != null) {
                        Text(
                            stringResource(
                                R.string.available_balance_amount,
                                if (amountsHidden) Formats.HIDDEN_AMOUNT else Formats.getExactDisplayAmount(unlockedBalance),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val message =
                        when {
                            locked -> {
                                null
                            }

                            owner == null -> {
                                R.string.wallet_not_open
                            }

                            offline -> {
                                R.string.payment_offline
                            }

                            error != null -> {
                                error?.messageRes
                            }

                            amountsValid && addresses.isNotEmpty() && addresses.none(String::isBlank) && total == null -> {
                                R.string.payment_total_overflow
                            }

                            !AnonConfig.viewOnly && total != null && unlockedBalanceState != null && total >= unlockedBalance -> {
                                R.string.total_exceeds_balance
                            }

                            else -> {
                                null
                            }
                        }
                    message?.let {
                        Text(
                            stringResource(it),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    AnonOutlineButton(
                        enabled = editable && valid,
                        modifier = Modifier.fillMaxWidth().padding(top = WalletLayout.gap),
                        onClick = { submit(checkKeyImages = AnonConfig.viewOnly) },
                    ) {
                        if (preparing || submitted) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                            Text(
                                stringResource(R.string.constructing_transaction),
                                modifier = Modifier.padding(start = WalletLayout.gap),
                            )
                        } else {
                            Text(stringResource(R.string.review_payment))
                        }
                    }
                }
            }
        }
    }

    if (showScanner && draft != null && !locked) {
        URQRScanner(
            acceptUr = scanningRecipient == null,
            onQRCodeScanned = { code ->
                awaitingKeyImages = null
                val target = scanningRecipient
                val before = recipients.toList()
                scanningRecipient = null
                showScanner = false
                readingQr = true
                scope.launch {
                    try {
                        val request =
                            try {
                                withContext(Dispatchers.IO) { SendScreenRoute.parse(code) }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                null
                            }
                        if (locked || viewModel.draft.value !== draft || !walletState.isCurrentAccount(draft.owner) ||
                            draft.submitted || recipients.toList() != before
                        ) {
                            return@launch
                        }
                        val updated = request?.let { scannedRecipients(before, target, it) }
                        if (updated != null) {
                            recipients.clear()
                            recipients.addAll(updated)
                            viewModel.clearError()
                        } else {
                            val message =
                                when {
                                    request?.paymentId != null -> {
                                        R.string.payment_id_unsupported_pay_to_many
                                    }

                                    request != null && target == null && before.size == MultiPaymentPolicy.MAX_RECIPIENTS -> {
                                        R.string.payment_scan_limit
                                    }

                                    else -> {
                                        R.string.invalid_qr_code
                                    }
                                }
                            android.widget.Toast
                                .makeText(context, message, android.widget.Toast.LENGTH_LONG)
                                .show()
                        }
                    } finally {
                        readingQr = false
                    }
                }
            },
            onDismiss = {
                awaitingKeyImages = null
                scanningRecipient = null
                showScanner = false
            },
            onURResult = { result ->
                val requested = awaitingKeyImages
                awaitingKeyImages = null
                if (draft !== viewModel.draft.value || !walletState.isCurrentAccount(draft.owner)) {
                    showScanner = false
                    return@URQRScanner
                }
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
                            if (AnonConfig.viewOnly && requested == recipients.toList()) {
                                submit(checkKeyImages = true)
                            } else {
                                android.widget.Toast
                                    .makeText(context, R.string.key_images_imported, android.widget.Toast.LENGTH_LONG)
                                    .show()
                            }
                        }

                        ImportEvents.IMPORT_UNSIGNED_TX -> {
                            showScanner = false
                            val currentOwner = draft.owner
                            if (!AnonConfig.viewOnly && walletState.isCurrentAccount(currentOwner)) {
                                val unsigned = currentOwner.wallet.getUnsginedTx()
                                if (unsigned != null &&
                                    currentOwner.wallet.getUnsignedTxAccount() == currentOwner.index
                                ) {
                                    navigateToReview(
                                        newReviewRoute(
                                            ReviewRequest(
                                                toAddress = "",
                                                draftKind = ReviewDraftKind.UNSIGNED_IMPORT,
                                                wallet = currentOwner.wallet,
                                                profile = currentOwner.profile,
                                                account = currentOwner.index,
                                                draftTransaction = unsigned,
                                            ),
                                        ),
                                    )
                                }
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
                awaitingKeyImages = null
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
