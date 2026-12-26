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
import android.util.Log
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Alignment.Companion.CenterHorizontally
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.asLiveData
import androidx.lifecycle.viewModelScope
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.CoinsInfo
import dev.uhden.model.PendingTransaction
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.network.TransportController
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.WalletAccount
import dev.uhden.services.WalletState
import dev.uhden.ui.components.WalletProgressIndicator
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
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.util.Formats
import dev.uhden.util.MoneroAmount
import dev.uhden.util.WalletSession
import dev.uhden.util.backup.BackupHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import org.koin.java.KoinJavaComponent.inject
import timber.log.Timber

private const val TAG = "Send"

enum class SpendType {
    NORMAL,
    SWEEP,
}

internal enum class KeyImageAction {
    CONTINUE,
    EXCHANGE,
    REQUIRE_FULL_NODE,
}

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
 * Screen state and transaction construction for a single send.
 *
 * The ViewModel validates connection state, parses the amount, builds a wallet2 pending
 * transaction (including sweep and coin-control selections), and writes the unsigned
 * transaction to the cache for review/airgapped export. It does not broadcast: the review
 * screen owns the final commit/submit step.
 *
 * The amount path uses [dev.uhden.util.MoneroAmount.parseExact], like pay-to-many, so
 * malformed, zero, over-precise, or overflowing input is rejected before a transaction
 * object exists. URI amounts are carried as atomic Long values, never Double.
 */
class SendViewModel : ViewModel() {
    private val walletState: WalletState by inject(WalletState::class.java)
    private val walletHandler: AnonWalletHandler by inject(AnonWalletHandler::class.java)
    private val transportController: TransportController by inject(TransportController::class.java)
    private val _balance = walletState.unLockedBalance.asLiveData()
    private val _paymentUri = MutableLiveData<SendScreenRoute?>(null)
    private val _coinsSelected = MutableLiveData<Set<CoinsInfo>?>(emptySet())
    private var coinsJob: Job? = null
    private val scanGeneration =
        java.util.concurrent.atomic
            .AtomicLong(0)
    private val _txComposeError = MutableLiveData<SendError?>(null)
    private val _spendType = MutableLiveData(SpendType.NORMAL)
    val paymentUri = _paymentUri as LiveData<SendScreenRoute?>
    val spendType = _spendType as LiveData<SpendType>
    val coins: LiveData<Set<CoinsInfo>?> = _coinsSelected
    val txComposeError = _txComposeError as LiveData<SendError?>

    private fun writeUnsignedTransaction(
        owner: WalletAccount,
        pendingTx: PendingTransaction,
    ) {
        val cacheDir =
            AnonConfig.context?.cacheDir
                ?: throw IllegalStateException("cache directory unavailable")
        check(
            prepareUnsignedExport(cacheDir) {
                walletState.isCurrentAccount(owner) &&
                    owner.wallet.getPendingTx() === pendingTx &&
                    pendingTx.commit(it.path, true) &&
                    walletState.isCurrentAccount(owner)
            },
        ) {
            "unsigned transaction could not be written"
        }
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
        wallet: Wallet,
        addressField: String,
        amount: String,
        isSweep: Boolean,
        selectedCoins: Set<CoinsInfo>,
        paymentId: String? = null,
    ): PendingTransaction? {
        fun current() =
            walletState.isCurrentAccount(owner) &&
                owner.wallet === wallet &&
                WalletManager.instance?.wallet === wallet &&
                !walletState.backgroundSync &&
                !walletState.backgroundSyncRunning &&
                owner.wallet.getAccountIndex() == owner.index

        if (!current() || _coinsSelected.value != selectedCoins) {
            _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
            return null
        }
        val transport = transportController.config.value
        if (transport.validationError() != null) {
            _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
            return null
        }
        if (transport.mode == dev.uhden.network.TransportMode.SYSTEM_VPN &&
            !transportController.isVpnActive()
        ) {
            _txComposeError.postValue(SendError.NOT_CONNECTED)
            return null
        }
        return withContext(Dispatchers.IO) {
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
                    if (!current() || !wallet.validateAddress(addressField)) {
                        _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
                        return@withContext null
                    }
                    val requestedPaymentId = paymentId.orEmpty()
                    if (requestedPaymentId.isNotEmpty()) {
                        if (requestedPaymentId.length != 64 || !Wallet.isPaymentIdValid(requestedPaymentId)) {
                            _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
                            return@withContext null
                        }
                        val integratedPaymentId =
                            Wallet
                                .getPaymentIdFromAddress(addressField, AnonConfig.getNetworkType().value)
                                .orEmpty()
                        if (integratedPaymentId.isNotEmpty()) {
                            _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
                            return@withContext null
                        }
                    }
                    // Sweep ignores the amount; a normal send must never pass through Double or
                    // the native parser, which can accept values the review screen did not show.
                    val amountAtomic =
                        if (isSweep) {
                            0L
                        } else {
                            MoneroAmount.parseExact(amount)
                                ?: throw IllegalArgumentException("invalid amount")
                        }
                    if (AnonConfig.viewOnly && !isSweep) {
                        val viewOnlyBalance =
                            try {
                                wallet.viewOnlyBalanceFor(owner.index)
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
                    if (isSweep && selectedCoins.isEmpty()) {
                        if (wallet.fullStatus.connectionStatus != Wallet.ConnectionStatus.ConnectionStatus_Connected) {
                            _txComposeError.postValue(SendError.NOT_CONNECTED)
                            return@withContext null
                        }
                        if (!requireTransport()) return@withContext null
                        if (!current()) {
                            _txComposeError.postValue(SendError.WALLET_NOT_OPEN)
                            return@withContext null
                        }
                        val pendingTx =
                            wallet.createSweepTransaction(
                                dstAddr = addressField,
                                priority = PendingTransaction.Priority.Priority_Default,
                                keyImages = arrayListOf(),
                                paymentId = requestedPaymentId,
                            )
                        if (pendingTx == null || !pendingTx.getErrorString().isNullOrEmpty()) {
                            if (pendingTx != null && wallet.getPendingTx() === pendingTx) {
                                wallet.disposePendingTransaction()
                            }
                            _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
                            return@withContext null
                        }
                        if (!current() || wallet.getPendingTx() !== pendingTx) {
                            if (wallet.getPendingTx() === pendingTx) wallet.disposePendingTransaction()
                            _txComposeError.postValue(SendError.WALLET_NOT_OPEN)
                            return@withContext null
                        }

                        pendingForCleanup = pendingTx
                        writeUnsignedTransaction(owner, pendingTx)
                        if (!current() || wallet.getPendingTx() !== pendingTx) {
                            disposePending()
                            _txComposeError.postValue(SendError.WALLET_NOT_OPEN)
                            return@withContext null
                        }
                        pendingForCleanup = null
                        pendingTx
                    } else {
                        if (wallet.fullStatus.connectionStatus != Wallet.ConnectionStatus.ConnectionStatus_Connected) {
                            _txComposeError.postValue(SendError.NOT_CONNECTED)
                            return@withContext null
                        }
                        if (!requireTransport()) return@withContext null
                        if (!current()) {
                            _txComposeError.postValue(SendError.WALLET_NOT_OPEN)
                            return@withContext null
                        }
                        val pendingTx =
                            wallet.createTransaction(
                                dst_addr = addressField,
                                amount = amountAtomic,
                                sweepAll = isSweep,
                                selectedUtxos = selectedCoins.toList(),
                                paymentId = requestedPaymentId,
                            )

                        if (!pendingTx.getErrorString().isNullOrEmpty() ||
                            !current() ||
                            wallet.getPendingTx() !== pendingTx
                        ) {
                            if (wallet.getPendingTx() === pendingTx) wallet.disposePendingTransaction()
                            _txComposeError.postValue(SendError.CONSTRUCTION_FAILED)
                            return@withContext null
                        }
                        pendingForCleanup = pendingTx
                        writeUnsignedTransaction(owner, pendingTx)
                        if (!current() || wallet.getPendingTx() !== pendingTx) {
                            disposePending()
                            _txComposeError.postValue(SendError.WALLET_NOT_OPEN)
                            return@withContext null
                        }
                        pendingForCleanup = null
                        pendingTx
                    }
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

    fun handleScan(data: String) {
        val generation = scanGeneration.incrementAndGet()
        val owner = walletState.accountOwner.value
        val profile = WalletSession.profile
        val manager = WalletManager.instance
        viewModelScope.launch {
            val parsed =
                withContext(Dispatchers.Default) {
                    if (data.isEmpty()) null else SendScreenRoute.parse(data)
                }
            if (generation != scanGeneration.get()) return@launch
            if (parsed == null) {
                _txComposeError.value = SendError.INVALID_QR
            } else if (owner != null &&
                WalletSession.profile == profile &&
                WalletManager.instance === manager &&
                walletState.isCurrentAccount(owner) &&
                !walletState.backgroundSync &&
                !walletState.backgroundSyncRunning
            ) {
                _txComposeError.value = null
                _paymentUri.value = parsed
            } else {
                _txComposeError.value = SendError.WALLET_NOT_OPEN
            }
        }
    }

    fun setSpendType(type: SpendType) {
        _spendType.value = type
    }

    fun clearComposeError() {
        _txComposeError.value = null
    }

    // null means an explicit selection is unresolved or invalid. An empty set
    // allows the wallet to select outputs from the account's unlocked balance.
    val balance =
        MediatorLiveData<Long?>().apply {
            addSource(_balance) { updateComputedBalance() }
            addSource(_coinsSelected) { updateComputedBalance() }
        }

    private fun MediatorLiveData<Long?>.updateComputedBalance() {
        val selectedCoins = _coinsSelected.value
        val unlockedBal = _balance.value
        value =
            when {
                selectedCoins == null -> {
                    null
                }

                selectedCoins.isEmpty() -> {
                    unlockedBal
                }

                else -> {
                    try {
                        selectedCoins.fold(0L) { total, coin -> Math.addExact(total, coin.amount) }
                    } catch (_: ArithmeticException) {
                        null
                    }
                }
            }
    }

    fun clearCoins() {
        coinsJob?.cancel()
        coinsJob = null
        _txComposeError.value = null
        _coinsSelected.value = emptySet()
    }

    fun clearDraft() {
        scanGeneration.incrementAndGet()
        clearCoins()
        _paymentUri.value = null
        _spendType.value = SpendType.NORMAL
    }

    fun setCoins(coins: List<String>) {
        coinsJob?.cancel()
        _txComposeError.value = null
        if (coins.isEmpty()) {
            _coinsSelected.value = emptySet()
            return
        }

        // An unresolved or invalid selection must not become a wallet-wide sweep.
        _coinsSelected.value = null
        val requested = coins.toSet()
        val owner = walletState.accountOwner.value
        if (owner == null) {
            _txComposeError.value = SendError.WALLET_NOT_OPEN
            return
        }
        coinsJob =
            viewModelScope.launch {
                try {
                    val selected =
                        withContext(Dispatchers.IO) {
                            if (!walletState.isCurrentAccount(owner)) return@withContext null
                            val account = owner.wallet.getAccountIndex()
                            owner.wallet
                                .getUtxos()
                                .filter {
                                    it.pub_key in requested && !it.frozen && !it.spent &&
                                        it.unlocked && it.keyImageKnown && it.amount > 0L &&
                                        it.subaddrAccount == account
                                }.toSet()
                        }
                    if (selected != null && walletState.isCurrentAccount(owner) &&
                        selected.map { it.pub_key }.toSet() == requested
                    ) {
                        _coinsSelected.value = selected
                    } else {
                        _txComposeError.value =
                            if (selected == null || !walletState.isCurrentAccount(owner)) {
                                SendError.WALLET_NOT_OPEN
                            } else {
                                SendError.CONSTRUCTION_FAILED
                            }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    Timber.tag(TAG).e("coin selection failed")
                    _txComposeError.value = SendError.CONSTRUCTION_FAILED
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
    val snackbarHostState = remember { SnackbarHostState() }
    var addressField by rememberSaveable { mutableStateOf("") }
    var amountField by rememberSaveable { mutableStateOf("") }
    var paymentId by rememberSaveable { mutableStateOf("") }
    var preparingTx by remember { mutableStateOf(false) }
    var showCoinSelection by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var qrScannerParam by remember { mutableStateOf<SpendQRExchangeParam?>(null) }
    var keyImageResubmit by remember { mutableIntStateOf(0) }
    var checkedAddress by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var draftOwner by remember { mutableStateOf<WalletAccount?>(null) }
    val labelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.3f)
    val scope = rememberCoroutineScope()
    val sendViewModel = koinViewModel<SendViewModel>()
    val unlockedBalance by sendViewModel.balance.observeAsState(0L)
    val paymentUriFromScanner by sendViewModel.paymentUri.observeAsState(null)
    val spendType by sendViewModel.spendType.observeAsState(SpendType.NORMAL)
    val coinSelection by sendViewModel.coins.observeAsState(emptySet())
    val coins = coinSelection.orEmpty()
    val txComposeError by sendViewModel.txComposeError.observeAsState()
    val view = LocalView.current
    val walletState: WalletState by inject(WalletState::class.java)
    val owner by walletState.accountOwner.collectAsState(null)
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)

    val showIndefiniteLoading by walletState.isLoading.collectAsState(false)

    val unLockedAmount =
        Formats.getDisplayAmount(
            unlockedBalance ?: 0L,
        )
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val hideAmounts by walletState.hideAmountsFlow.collectAsState(false)
    val shownAmount =
        if (offline || hideAmounts) {
            Formats.maskAmount(unlockedBalance ?: 0L)
        } else {
            unLockedAmount
        }

    fun clearDraft() {
        showCoinSelection = false
        showScanner = false
        qrScannerParam = null
        keyImageResubmit = 0
        addressField = ""
        amountField = ""
        paymentId = ""
        checkedAddress = null
        sendViewModel.clearDraft()
    }

    LaunchedEffect(locked, owner) {
        val currentOwner = owner
        if (locked || currentOwner == null) {
            clearDraft()
            draftOwner = null
        } else if (draftOwner != null && draftOwner != currentOwner) {
            clearDraft()
            draftOwner = currentOwner
        } else {
            draftOwner = currentOwner
        }
    }

    LaunchedEffect(paymentUri, owner, locked) {
        if (!locked && owner != null && paymentUri != null && paymentUri.coins.isNotEmpty()) {
            sendViewModel.setCoins(paymentUri.coins)
        }
    }

    LaunchedEffect(paymentUriFromScanner, locked) {
        if (!locked) {
            paymentUriFromScanner?.let {
                if (it.address.isNotEmpty()) {
                    addressField = it.address
                }
                amountField =
                    if (it.amount > 0L) {
                        MoneroAmount.format(it.amount)
                    } else {
                        ""
                    }
                paymentId = it.paymentId.orEmpty()
            }
        }
    }

    LaunchedEffect(paymentUri, locked) {
        if (!locked) {
            paymentUri?.let {
                if (it.address.isNotEmpty()) {
                    addressField = it.address
                }
                amountField =
                    if (it.amount > 0L) {
                        MoneroAmount.format(it.amount)
                    } else {
                        ""
                    }
                paymentId = it.paymentId.orEmpty()
            }
        }
    }
    val sweep = spendType == SpendType.SWEEP

    LaunchedEffect(addressField, owner) {
        val address = addressField
        val currentOwner = owner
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
    val amountAtomic = MoneroAmount.parseExact(amountField)
    val availableBalance = unlockedBalance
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
        !locked && !offline && owner != null && addressValid == true && coinSelection != null &&
            availableBalance != null && !showIndefiniteLoading && amountErrorRes == null &&
            (sweep || (amountAtomic != null && (AnonConfig.viewOnly || amountAtomic < availableBalance)))
    val resources = LocalResources.current

    fun prepare(checkKeyImages: Boolean = false) {
        if (locked || !validSpend || preparingTx) return
        val currentOwner = owner ?: return
        if (!walletState.isCurrentAccount(currentOwner)) return
        val address = addressField
        val amount = amountField
        val isSweep = sweep
        val selectedPaymentId = paymentId.ifEmpty { null }
        val selectedCoins = coinSelection ?: return
        val wallet = currentOwner.wallet
        preparingTx = true
        scope.launch {
            try {
                if (checkKeyImages) {
                    val needsKeyImages = sendViewModel.requiresKeyImages(currentOwner) ?: return@launch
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

                val pendingTx =
                    sendViewModel.prepareTransaction(
                        currentOwner,
                        wallet,
                        address,
                        amount,
                        isSweep,
                        selectedCoins,
                        selectedPaymentId,
                    )
                if (pendingTx != null && walletState.isCurrentAccount(currentOwner) &&
                    currentOwner.wallet.getPendingTx() === pendingTx
                ) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    }
                    navigateToReview.invoke(
                        newReviewRoute(
                            ReviewRequest(
                                toAddress = address,
                                wallet = currentOwner.wallet,
                                profile = currentOwner.profile,
                                account = currentOwner.index,
                                paymentId = selectedPaymentId,
                            ),
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Timber.tag(TAG).e("send preparation failed")
            } finally {
                preparingTx = false
            }
        }
    }

    LaunchedEffect(keyImageResubmit) {
        if (keyImageResubmit > 0) {
            prepare(checkKeyImages = AnonConfig.viewOnly)
        }
    }

    val context = LocalContext.current

    if (showCoinSelection && !locked) {
        ModalBottomSheet(
            scrimColor = MaterialTheme.colorScheme.background,
            contentColor = Color.Transparent,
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
                    sendViewModel.setCoins(it.coins)
                },
            )
        }
    }

    BackHandler {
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
                    TextButton(onClick = onPayToMany, enabled = !preparingTx) {
                        Text(stringResource(R.string.pay_to_many))
                    }
                },
            )
        },
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier =
                    Modifier.padding(
                        bottom = 12.dp,
                    ),
            )
        },
    ) { padding ->
        if (preparingTx) {
            Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = CenterHorizontally,
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_anon),
                        contentDescription = stringResource(R.string.app_logo, stringResource(R.string.app_name)),
                        modifier =
                            Modifier
                                .size(110.dp),
                    )
                    CircularProgressIndicator(
                        modifier = Modifier.size(220.dp),
                        strokeWidth = 2.dp,
                    )
                }
                Text(
                    stringResource(R.string.constructing_transaction),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        } else {
            Column(
                modifier =
                    Modifier
                        .padding(padding)
                        .imePadding()
                        .padding(bottom = 0.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.Start,
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier =
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                ) {
                    WalletProgressIndicator()
                    ListItem(
                        content = {
                            Text(
                                text = stringResource(R.string.address),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        },
                        supportingContent = {
                            OutlinedTextField(
                                value = addressField,
                                label = { Text(stringResource(R.string.address)) },
                                shape = MaterialTheme.shapes.medium,
                                minLines = 4,
                                isError = addressValid == false,
                                supportingText = {
                                    if (addressValid == false) {
                                        Text(stringResource(R.string.invalid_address))
                                    }
                                },
                                enabled = !showIndefiniteLoading,
                                onValueChange = {
                                    addressField = it.trim()
                                    paymentId = ""
                                    sendViewModel.clearComposeError()
                                },
                                keyboardOptions =
                                    KeyboardOptions(
                                        imeAction = ImeAction.Next,
                                    ),
                                placeholder = {
                                    Text(
                                        text = "",
                                        color = labelColor,
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        },
                    )

                    ListItem(
                        content = {
                            Text(
                                text = stringResource(R.string.amount),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        },
                        supportingContent = {
                            OutlinedTextField(
                                value = amountField,
                                label = { Text(stringResource(R.string.amount)) },
                                shape = MaterialTheme.shapes.medium,
                                isError = amountErrorRes != null,
                                supportingText = {
                                    amountErrorRes?.let {
                                        Text(stringResource(it))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                keyboardOptions =
                                    KeyboardOptions(
                                        imeAction = ImeAction.Next,
                                        keyboardType = KeyboardType.Decimal,
                                    ),
                                enabled = !showIndefiniteLoading,
                                onValueChange = {
                                    amountField = it.trim()
                                    sendViewModel.clearComposeError()
                                },
                            )
                        },
                    )
                    Text(
                        if (sweep) {
                            stringResource(R.string.sweeping_balance_amount, shownAmount)
                        } else {
                            stringResource(R.string.available_balance_amount, shownAmount)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    FilterChip(
                        selected = sweep,
                        enabled = !offline,
                        onClick = {
                            amountField =
                                if (!sweep) {
                                    sendViewModel.setSpendType(SpendType.SWEEP)
                                    if (hideAmounts || offline) "" else unLockedAmount
                                } else {
                                    sendViewModel.setSpendType(SpendType.NORMAL)
                                    ""
                                }
                        },
                        label = { Text(stringResource(R.string.sweep_all)) },
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                    IconButton(
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        onClick = {
                            showScanner = true
                            qrScannerParam = null
                        },
                    ) {
                        Icon(AnonIcons.Scan, contentDescription = stringResource(R.string.scan))
                    }

                    txComposeError?.let { sendError ->
                        Text(
                            text = stringResource(sendError.messageRes),
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    if (coins.isNotEmpty()) {
                        Text(
                            text =
                                pluralStringResource(
                                    R.plurals.coins_selected_count,
                                    coins.size,
                                    coins.size,
                                ),
                            modifier =
                                Modifier
                                    .align(CenterHorizontally)
                                    .padding(
                                        horizontal = 16.dp,
                                        vertical = 8.dp,
                                    ).clickable {
                                        showCoinSelection = true
                                    }.padding(horizontal = 16.dp),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                AnonOutlineButton(
                    enabled = validSpend,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = 16.dp,
                            ),
                    onClick = { prepare(checkKeyImages = AnonConfig.viewOnly) },
                ) {
                    Text(stringResource(R.string.next))
                }
            }
        }
    }

    if (showScanner && !locked) {
        URQRScanner(
            onQRCodeScanned = {
                showScanner = false
                sendViewModel.handleScan(it)
            },
            onDismiss = {
                showScanner = false
            },
            onURResult = {
                when (it.getOrNull()) {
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
                        keyImageResubmit++
                    }

                    ImportEvents.IMPORT_UNSIGNED_TX -> {
                        val currentOwner = owner
                        if (!AnonConfig.viewOnly && currentOwner != null &&
                            walletState.isCurrentAccount(currentOwner)
                        ) {
                            navigateToReview.invoke(
                                newReviewRoute(
                                    ReviewRequest(
                                        toAddress = addressField,
                                        wallet = currentOwner.wallet,
                                        profile = currentOwner.profile,
                                        account = currentOwner.index,
                                    ),
                                ),
                            )
                        }
                    }

                    null -> {
                        val message =
                            resources.getString(
                                (it.exceptionOrNull() as? QrImportException)?.messageRes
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
