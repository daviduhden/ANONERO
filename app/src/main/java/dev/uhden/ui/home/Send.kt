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

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment.Companion.CenterHorizontally
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.CoinsInfo
import dev.uhden.model.PendingTransaction
import dev.uhden.model.Wallet
import dev.uhden.network.TransportController
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.WalletAccount
import dev.uhden.services.WalletState
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.components.WalletProgressIndicator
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
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
import dev.uhden.util.Formats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import org.koin.java.KoinJavaComponent.inject
import timber.log.Timber

private const val TAG = "Send"

internal class SendDraft(
    val owner: WalletAccount,
) {
    var input by mutableStateOf(SendInput())
    var selectedCoins by mutableStateOf<Set<CoinsInfo>?>(emptySet())
    var routeApplied by mutableStateOf(false)
    var preparing by mutableStateOf(false)
}

internal enum class KeyImageAction {
    CONTINUE,
    EXCHANGE,
    REQUIRE_FULL_NODE,
}

/** Pay to Many uses automatic input selection, so an active manual selection needs a warning. */
internal fun payToManyRequiresSelectionConfirmation(selectedCoins: Set<CoinsInfo>?): Boolean =
    selectedCoins?.isNotEmpty() == true

internal data class PreparedSendTransaction(
    val transaction: PendingTransaction,
    val amount: Long,
)

internal fun keyImageAction(
    unknown: Boolean,
    lightWallet: Boolean,
): KeyImageAction =
    when {
        !unknown -> KeyImageAction.CONTINUE
        lightWallet -> KeyImageAction.REQUIRE_FULL_NODE
        else -> KeyImageAction.EXCHANGE
    }

enum class SendError(
    @StringRes val messageRes: Int,
) {
    WALLET_NOT_OPEN(R.string.wallet_not_open),
    NOT_CONNECTED(R.string.wallet_not_connected_to_node_please_check_network),
    KEY_IMAGES_REQUIRE_FULL_NODE(R.string.key_images_require_trusted_daemon),
    CONSTRUCTION_FAILED(R.string.transaction_construction_failed),
    INSUFFICIENT_FUNDS(R.string.total_exceeds_balance),
    INVALID_QR(R.string.invalid_qr_code),
}

/**
 * The draft and coin selection survive configuration changes in this navigation entry.
 * Construction keeps the native wrapper in memory. Review owns export and broadcast.
 */
class SendViewModel : ViewModel() {
    private val walletState: WalletState by inject(WalletState::class.java)
    private val walletHandler: AnonWalletHandler by inject(AnonWalletHandler::class.java)
    private val transportController: TransportController by inject(TransportController::class.java)
    internal val draft = walletState.paymentDraft(viewModelScope, ::SendDraft)
    private var coinsJob: Job? = null
    private val _txComposeError = MutableLiveData<SendError?>(null)
    val txComposeError: LiveData<SendError?> = _txComposeError

    internal fun applyRoute(
        form: SendDraft,
        request: SendScreenRoute,
    ) {
        if (form.routeApplied || form !== draft.value || !walletState.isCurrentAccount(form.owner)) return
        if (request.address.isNotBlank()) form.input = SendInput.from(request)
        if (request.coins.isNotEmpty()) setCoins(form, request.coins)
        form.routeApplied = true
    }

    internal suspend fun requiresKeyImages(owner: WalletAccount): Boolean? =
        withContext(Dispatchers.IO) {
            walletState.walletNetworkMutex.withLock {
                val wallet = owner.wallet
                if (!walletState.isCurrentAccount(owner)) return@withLock null
                if (walletState.offline || !walletState.isTransportApplied(wallet)) {
                    _txComposeError.postValue(SendError.NOT_CONNECTED)
                    return@withLock null
                }
                val unknown =
                    try {
                        wallet.hasUnknownKeyImages()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
                        return@withLock null
                    }
                if (!walletState.isCurrentAccount(owner)) return@withLock null
                when (keyImageAction(unknown, wallet.isLightWallet)) {
                    KeyImageAction.CONTINUE -> {
                        false
                    }

                    KeyImageAction.EXCHANGE -> {
                        true
                    }

                    KeyImageAction.REQUIRE_FULL_NODE -> {
                        _txComposeError.postValue(SendError.KEY_IMAGES_REQUIRE_FULL_NODE)
                        null
                    }
                }
            }
        }

    internal suspend fun prepareTransaction(
        owner: WalletAccount,
        input: SendInput,
        selectedCoins: Set<CoinsInfo>,
    ): PreparedSendTransaction? {
        val wallet = owner.wallet
        val form = draft.value

        fun current() =
            form != null && form === draft.value && form.owner == owner &&
                form.input === input && form.selectedCoins == selectedCoins &&
                walletState.isCurrentAccount(owner)

        val amountAtomic = input.atomicAmount()
        if (!current() || amountAtomic == null) {
            _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
            return null
        }
        val transport = transportController.config.value
        if (transport.validationError() != null) {
            _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
            return null
        }
        return withContext(Dispatchers.IO) {
            if (transport.mode == dev.uhden.network.TransportMode.SYSTEM_VPN &&
                !transportController.isVpnActive()
            ) {
                _txComposeError.postValue(SendError.NOT_CONNECTED)
                return@withContext null
            }
            walletState.walletNetworkMutex.withLock {
                var pendingForCleanup: PendingTransaction? = null

                fun disposePending() {
                    val current = pendingForCleanup ?: return
                    if (wallet.getPendingTx() === current) wallet.disposePendingTransaction()
                    pendingForCleanup = null
                }

                fun requireTransport(): Boolean =
                    try {
                        walletHandler.requireAppliedTransport(wallet)
                        true
                    } catch (_: IllegalStateException) {
                        _txComposeError.postValue(SendError.NOT_CONNECTED)
                        false
                    }
                try {
                    if (!current() || !wallet.validateAddress(input.address)) {
                        _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
                        return@withContext null
                    }
                    val requestedPaymentId = input.paymentId.orEmpty()
                    if (requestedPaymentId.isNotEmpty()) {
                        if (requestedPaymentId.length != 64 || !Wallet.isPaymentIdValid(requestedPaymentId)) {
                            _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
                            return@withContext null
                        }
                        val integratedPaymentId =
                            Wallet
                                .getPaymentIdFromAddress(input.address, AnonConfig.getNetworkType().value)
                                .orEmpty()
                        if (integratedPaymentId.isNotEmpty()) {
                            _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
                            return@withContext null
                        }
                    }
                    if (AnonConfig.viewOnly && !input.sweep) {
                        val viewOnlyBalance =
                            try {
                                wallet.viewOnlyBalanceFor(owner.index)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
                                return@withContext null
                            }
                        if (amountAtomic >= viewOnlyBalance) {
                            _txComposeError.postValue(SendError.INSUFFICIENT_FUNDS)
                            return@withContext null
                        }
                    }
                    _txComposeError.postValue(null)
                    if (!requireTransport()) return@withContext null
                    if (wallet.fullStatus.connectionStatus != Wallet.ConnectionStatus.ConnectionStatus_Connected) {
                        _txComposeError.postValue(SendError.NOT_CONNECTED)
                        return@withContext null
                    }
                    if (!requireTransport()) return@withContext null
                    if (!current()) {
                        _txComposeError.postValue(SendError.WALLET_NOT_OPEN)
                        return@withContext null
                    }
                    // A refresh can discover outputs after the interactive preflight.
                    if (AnonConfig.viewOnly) check(!wallet.hasUnknownKeyImages())
                    if (!current() || !requireTransport()) return@withContext null
                    // Wallet.createTransaction selects wallet2's sweep path for either
                    // an explicit set of outputs or an unrestricted account sweep.
                    val pendingTx =
                        wallet.createTransaction(
                            dst_addr = input.address,
                            amount = amountAtomic,
                            sweepAll = input.sweep,
                            selectedUtxos = selectedCoins.toList(),
                            paymentId = requestedPaymentId,
                        )
                    pendingForCleanup = pendingTx
                    ensureActive()
                    if (!current() || wallet.getPendingTx() !== pendingTx || !pendingTx.getErrorString().isNullOrEmpty()) {
                        _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
                        return@withContext null
                    }
                    if (!requireTransport()) return@withContext null
                    // Capture the wallet2 sweep or exact amount off Main before review opens.
                    val nativeAmount = pendingTx.getAmount()
                    if (!current() || wallet.getPendingTx() !== pendingTx || nativeAmount <= 0L) {
                        _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
                        return@withContext null
                    }
                    pendingForCleanup = null
                    PreparedSendTransaction(pendingTx, nativeAmount)
                } catch (cancelled: CancellationException) {
                    disposePending()
                    throw cancelled
                } catch (e: Exception) {
                    disposePending()
                    _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
                    Timber.tag(TAG).e("send transaction construction failed")
                    null
                } finally {
                    disposePending()
                }
            }
        }
    }

    internal fun handleScan(
        form: SendDraft,
        data: String,
    ) {
        if (form !== draft.value || !walletState.isCurrentAccount(form.owner) || form.preparing) return
        // Disarm a prior sweep immediately. A later edit invalidates this exact scan.
        val waiting = SendInput()
        form.input = waiting
        viewModelScope.launch {
            val parsed =
                try {
                    withContext(Dispatchers.Default) { SendScreenRoute.parse(data) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            if (form !== draft.value || form.input !== waiting || !walletState.isCurrentAccount(form.owner)) return@launch
            if (parsed == null) {
                _txComposeError.value = SendError.INVALID_QR
            } else {
                _txComposeError.value = null
                form.input = SendInput.from(parsed)
            }
        }
    }

    internal fun reportPreparationFailure() {
        _txComposeError.value = SendError.CONSTRUCTION_FAILED
    }

    fun clearComposeError() {
        _txComposeError.value = null
    }

    internal fun setCoins(
        form: SendDraft,
        coins: List<String>,
    ) {
        val owner = form.owner
        if (form !== draft.value || !walletState.isCurrentAccount(owner) || form.preparing) return
        coinsJob?.cancel()
        _txComposeError.value = null
        // Only a new form starts without restrictions. An invalid explicit selection
        // cannot turn into an empty set, which would let wallet2 use the whole account.
        form.selectedCoins = null
        val requested = coins.toSet()
        if (requested.isEmpty() || requested.size != coins.size || requested.any(String::isBlank)) {
            _txComposeError.value = SendError.CONSTRUCTION_FAILED
            return
        }
        coinsJob =
            viewModelScope.launch {
                try {
                    val selected =
                        withContext(Dispatchers.IO) {
                            walletState.walletNetworkMutex.withLock {
                                if (!walletState.isCurrentAccount(owner)) return@withLock null
                                resolveSelectedOutputs(requested, owner.wallet.getUtxos(), owner.index)
                            }
                        }
                    if (form !== draft.value || !walletState.isCurrentAccount(owner)) return@launch
                    if (selected != null) {
                        form.selectedCoins = selected
                    } else {
                        _txComposeError.value = SendError.CONSTRUCTION_FAILED
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (form === draft.value) _txComposeError.value = SendError.CONSTRUCTION_FAILED
                }
            }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendScreen(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
    navigateToReview: (route: ReviewTransactionRoute) -> Unit = {},
    navigateToHome: () -> Unit = {},
    onPayToMany: () -> Unit = {},
    paymentUri: SendScreenRoute? = null,
) {
    val sendViewModel = koinViewModel<SendViewModel>()
    val walletState: WalletState by inject(WalletState::class.java)
    val owner by walletState.accountOwner.collectAsState()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val retained by sendViewModel.draft.collectAsState()
    val form = retained?.takeIf { !locked && it.owner == owner }
    val input = form?.input
    val addressField = input?.address.orEmpty()
    val amountField = input?.amount.orEmpty()
    val sweep = input?.sweep == true
    val preparingTx = form?.preparing == true
    var showCoinSelection by remember(form) { mutableStateOf(false) }
    var showScanner by remember(form) { mutableStateOf(false) }
    var qrScannerParam by remember(form) { mutableStateOf<SpendQRExchangeParam?>(null) }
    var checkedAddress by remember(form) { mutableStateOf<Pair<String, Boolean>?>(null) }
    var confirmPayToMany by remember(form) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val coinSelection = form?.selectedCoins
    val coins = coinSelection.orEmpty()
    var awaitingKeyImages by remember(form, input, coinSelection) { mutableStateOf<SendInput?>(null) }
    val txComposeError by sendViewModel.txComposeError.observeAsState()
    val showIndefiniteLoading by walletState.isLoading.collectAsState(false)
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val hideAmounts by walletState.hideAmountsFlow.collectAsState()
    val unlockedBalance by walletState.unLockedBalance.collectAsState(null)
    val availableBalance = remember(coinSelection, unlockedBalance) { selectedBalance(coinSelection, unlockedBalance) }
    val shownAmount =
        when {
            offline || hideAmounts -> Formats.HIDDEN_AMOUNT
            availableBalance == null -> null
            else -> Formats.getExactDisplayAmount(availableBalance)
        }
    val editable = form != null && !preparingTx && !showIndefiniteLoading && (paymentUri == null || form.routeApplied)

    LaunchedEffect(form, paymentUri) {
        if (form != null && paymentUri != null) sendViewModel.applyRoute(form, paymentUri)
    }

    fun edit(change: (SendInput) -> SendInput) {
        if (form == null || form.preparing || !walletState.isCurrentAccount(form.owner)) return
        sendViewModel.clearComposeError()
        form.input = change(form.input)
    }

    LaunchedEffect(addressField, form) {
        val address = addressField
        val currentOwner = form?.owner
        if (address.isBlank() || currentOwner == null) {
            checkedAddress = null
        } else {
            val valid =
                withContext(Dispatchers.IO) {
                    try {
                        currentOwner.wallet.validateAddress(address)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        Timber.tag(TAG).e("send address validation failed")
                        false
                    }
                }
            val stillCurrent =
                try {
                    walletState.isCurrentAccount(currentOwner)
                } catch (_: Exception) {
                    false
                }
            checkedAddress = if (stillCurrent) address to valid else null
        }
    }

    // A result can still belong to the previous edit while validation is running.
    val addressValid = checkedAddress?.takeIf { it.first == addressField }?.second
    val amountAtomic = remember(input) { input?.atomicAmount() }
    val amountErrorRes: Int? =
        when {
            sweep || amountField.isBlank() -> {
                null
            }

            amountAtomic == null -> {
                R.string.positive_amount
            }

            !AnonConfig.viewOnly && availableBalance != null && amountAtomic >= availableBalance -> {
                R.string.total_exceeds_balance
            }

            else -> {
                null
            }
        }
    val validSpend =
        editable && !offline && addressValid == true && coinSelection != null && amountErrorRes == null &&
            amountAtomic != null && (AnonConfig.viewOnly || (availableBalance != null && amountAtomic < availableBalance))
    val resources = LocalResources.current

    fun prepare(checkKeyImages: Boolean) {
        if (form == null || input == null || !validSpend || form.preparing || form.input !== input) return
        val currentOwner = form.owner
        if (!walletState.isCurrentAccount(currentOwner)) return
        val selectedPaymentId = input.paymentId
        val selectedCoins = coinSelection ?: return
        form.preparing = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                if (checkKeyImages) {
                    val needsKeyImages = sendViewModel.requiresKeyImages(currentOwner) ?: return@launch
                    if (!walletState.isCurrentAccount(currentOwner) || form !== sendViewModel.draft.value) return@launch
                    if (needsKeyImages) {
                        awaitingKeyImages = input
                        qrScannerParam =
                            SpendQRExchangeParam(
                                exportType = ExportType.OUTPUT,
                                title = resources.getString(R.string.outputs),
                                ctaText = resources.getString(R.string.scan_key_images),
                            )
                        return@launch
                    }
                }

                val prepared = sendViewModel.prepareTransaction(currentOwner, input, selectedCoins)
                val pendingTx = prepared?.transaction
                if (prepared != null && pendingTx != null && walletState.isCurrentAccount(currentOwner) &&
                    form === sendViewModel.draft.value && form.input === input &&
                    currentOwner.wallet.getPendingTx() === pendingTx
                ) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    }
                    navigateToReview.invoke(
                        newReviewRoute(
                            ReviewRequest(
                                toAddress = input.address,
                                draftKind = ReviewDraftKind.SINGLE_PENDING,
                                singleAmount = prepared.amount,
                                wallet = currentOwner.wallet,
                                profile = currentOwner.profile,
                                account = currentOwner.index,
                                paymentId = selectedPaymentId,
                                draftTransaction = pendingTx,
                            ),
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                if (form === sendViewModel.draft.value) sendViewModel.reportPreparationFailure()
                Timber.tag(TAG).e("send preparation failed")
            } finally {
                form.preparing = false
            }
        }
    }

    val context = LocalContext.current

    if (showCoinSelection && form != null && !locked) {
        ModalBottomSheet(
            sheetState =
                rememberBottomSheetState(
                    initialValue = SheetValue.Hidden,
                    enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
                ),
            contentWindowInsets = {
                WindowInsets(
                    left = 0.dp,
                    top = 0.dp,
                    right = 0.dp,
                    bottom = 0.dp,
                )
            },
            shape = MaterialTheme.shapes.large,
            dragHandle = {
                Box(modifier = Modifier.height(0.dp))
            },
            properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = {
                showCoinSelection = false
            },
        ) {
            CoinsScreen(
                // CoinsScreen and setCoins identify coins by pub_key; passing the key image
                // matched nothing, silently cleared the selection and could turn the send
                // into a sweep of every output
                selected = coins.map { it.pub_key }.toSet(),
                onBackPress = {
                    showCoinSelection = false
                },
                navigateToSpend = {
                    showCoinSelection = false
                    sendViewModel.setCoins(form, it.coins)
                },
            )
        }
    }

    BackHandler(enabled = !confirmPayToMany) {
        if (!preparingTx) onBackPress()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.send))
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBackPress,
                        enabled = !preparingTx,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                actions = {
                    // This is the general wallet scanner. Recipient-only fields never import wallet data.
                    IconButton(
                        enabled = form != null && !preparingTx,
                        onClick = {
                            awaitingKeyImages = null
                            showScanner = true
                            qrScannerParam = null
                        },
                    ) {
                        Icon(AnonIcons.Scan, contentDescription = stringResource(R.string.scan))
                    }
                },
            )
        },
    ) { padding ->
        if (preparingTx) {
            Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = CenterHorizontally,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(WalletLayout.touch))
                Text(
                    stringResource(R.string.constructing_transaction),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(WalletLayout.gutter).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        } else {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .imePadding()
                        .verticalScroll(rememberScrollState()),
                horizontalAlignment = CenterHorizontally,
            ) {
                Column(
                    modifier =
                        Modifier
                            .widthIn(max = WalletLayout.maxWidth)
                            .fillMaxWidth()
                            .padding(WalletLayout.gutter),
                    verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
                ) {
                    WalletProgressIndicator()
                    OutlinedTextField(
                        value = addressField,
                        onValueChange = { value -> edit { it.editAddress(value) } },
                        label = { Text(stringResource(R.string.address)) },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = robotoMonoFamily),
                        enabled = editable,
                        minLines = 2,
                        maxLines = 6,
                        isError = addressValid == false,
                        supportingText = {
                            if (addressValid == false) Text(stringResource(R.string.invalid_address))
                        },
                        keyboardOptions = KeyboardOptions(imeAction = if (sweep) ImeAction.Done else ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    input?.paymentId?.let {
                        Text(stringResource(R.string.payment_id), style = MaterialTheme.typography.titleMedium)
                        Text(it, style = MaterialTheme.typography.bodyMedium, fontFamily = robotoMonoFamily)
                    }
                    if (!sweep) {
                        OutlinedTextField(
                            value = amountField,
                            onValueChange = { value -> edit { it.editAmount(value) } },
                            label = { Text(stringResource(R.string.payment_amount_xmr)) },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = robotoMonoFamily),
                            enabled = editable,
                            singleLine = true,
                            isError = amountErrorRes != null,
                            supportingText = {
                                amountErrorRes?.let { Text(stringResource(it)) }
                            },
                            keyboardOptions =
                                KeyboardOptions(
                                    imeAction = ImeAction.Done,
                                    keyboardType = KeyboardType.Decimal,
                                ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (shownAmount != null) {
                        Text(
                            stringResource(
                                if (sweep) R.string.sweeping_balance_amount else R.string.available_balance_amount,
                                shownAmount,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilterChip(
                        selected = sweep,
                        enabled = editable && !offline && coinSelection != null,
                        onClick = { edit { it.toggleSweep() } },
                        label = { Text(stringResource(R.string.sweep_all)) },
                        modifier = Modifier.heightIn(min = WalletLayout.touch),
                    )
                    if (sweep) {
                        Text(
                            stringResource(R.string.payment_sweep_notice),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    if (coins.isNotEmpty() || (form != null && coinSelection == null && txComposeError != null)) {
                        TextButton(
                            enabled = editable && !offline,
                            onClick = { showCoinSelection = true },
                            modifier = Modifier.heightIn(min = WalletLayout.touch),
                        ) {
                            Text(
                                if (coins.isEmpty()) {
                                    stringResource(R.string.coins)
                                } else {
                                    pluralStringResource(R.plurals.coins_selected_count, coins.size, coins.size)
                                },
                            )
                        }
                    }
                    val error =
                        when {
                            locked -> null
                            offline -> R.string.payment_offline
                            txComposeError != null -> txComposeError?.messageRes
                            owner == null && !showIndefiniteLoading -> R.string.wallet_not_open
                            else -> null
                        }
                    error?.let {
                        Text(
                            stringResource(it),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    AnonOutlineButton(
                        enabled = validSpend,
                        modifier = Modifier.fillMaxWidth().padding(top = WalletLayout.gap),
                        onClick = { prepare(checkKeyImages = AnonConfig.viewOnly) },
                    ) {
                        Text(stringResource(R.string.review_payment))
                    }
                    TextButton(
                        onClick = {
                            if (payToManyRequiresSelectionConfirmation(coinSelection)) {
                                confirmPayToMany = true
                            } else {
                                onPayToMany()
                            }
                        },
                        enabled = editable,
                        modifier = Modifier.fillMaxWidth().heightIn(min = WalletLayout.touch),
                    ) {
                        Text(stringResource(R.string.pay_to_many))
                    }
                }
            }
        }
    }

    if (confirmPayToMany && form != null && !locked) {
        CenteredAlertDialog(
            onDismissRequest = { confirmPayToMany = false },
            title = { Text(stringResource(R.string.pay_to_many_selection_title)) },
            text = { Text(stringResource(R.string.pay_to_many_selection_body)) },
            dismissButton = {
                TextButton(onClick = { confirmPayToMany = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmPayToMany = false
                        if (form === sendViewModel.draft.value && editable &&
                            walletState.isCurrentAccount(form.owner)
                        ) {
                            onPayToMany()
                        }
                    },
                ) {
                    Text(stringResource(R.string.pay_to_many_selection_continue))
                }
            },
        )
    }

    if (showScanner && form != null && !locked) {
        URQRScanner(
            onQRCodeScanned = {
                awaitingKeyImages = null
                showScanner = false
                sendViewModel.handleScan(form, it)
            },
            onDismiss = {
                awaitingKeyImages = null
                showScanner = false
            },
            onURResult = { result ->
                val requested = awaitingKeyImages
                awaitingKeyImages = null
                if (form !== sendViewModel.draft.value || !walletState.isCurrentAccount(form.owner)) {
                    showScanner = false
                    return@URQRScanner
                }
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
                        // A manual import must not start a different payment.
                        if (AnonConfig.viewOnly && requested === form.input && form.selectedCoins == coinSelection) {
                            prepare(checkKeyImages = true)
                        } else {
                            android.widget.Toast
                                .makeText(context, R.string.key_images_imported, android.widget.Toast.LENGTH_LONG)
                                .show()
                        }
                    }

                    ImportEvents.IMPORT_UNSIGNED_TX -> {
                        val currentOwner = form.owner
                        if (!AnonConfig.viewOnly && walletState.isCurrentAccount(currentOwner)) {
                            val unsigned = currentOwner.wallet.getUnsginedTx()
                            if (unsigned != null &&
                                currentOwner.wallet.getUnsignedTxAccount() == currentOwner.index
                            ) {
                                navigateToReview.invoke(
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
                showScanner = false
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
                navigateToHome.invoke()
            },
            onCtaCalled = {
                qrScannerParam = null
                showScanner = true
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Preview(device = "id:pixel_5")
@Composable
private fun SendScreenPrev() {
    SendScreen(modifier = Modifier)
}
