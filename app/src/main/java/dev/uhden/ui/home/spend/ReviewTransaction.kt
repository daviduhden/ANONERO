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

package dev.uhden.ui.home.spend

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.PendingTransaction
import dev.uhden.model.SigningSummary
import dev.uhden.model.UnsignedTransaction
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.model.acceptsUnsignedTransaction
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.WalletState
import dev.uhden.ui.home.graph.routes.ReviewRequest
import dev.uhden.ui.home.spend.qr.ExportType
import dev.uhden.ui.home.spend.qr.QRExchangeScreen
import dev.uhden.ui.home.spend.qr.SpendQRExchangeParam
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.ui.theme.SuccessColor
import dev.uhden.util.Formats
import dev.uhden.util.MultiPaymentPolicy
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import org.koin.java.KoinJavaComponent.inject
import timber.log.Timber
import java.io.File

enum class BroadcastState {
    STAGING,
    IN_PROGRESS,
    SUCCESS,
    ERROR,
}

data class ReviewModel(
    val amount: Long,
    val fee: Long,
    val total: Long,
    val pendingRows: List<SigningSummary.Destination>? = null,
    // Rows parsed from wallet2's confirmation sentence; imported unsigned sets only.
    val summary: SigningSummary? = null,
    // The raw sentence, shown only when it could not be parsed into rows.
    val confirmationMessage: String? = null,
    val paymentId: String? = null,
)

/** Null blocks confirmation. An empty list means the raw wallet2 sentence is the entire review. */
internal fun ReviewModel.reviewDestinations(request: ReviewRequest?): List<SigningSummary.Destination>? {
    val expectedRequest = request ?: return null
    if (pendingRows != null && (summary != null || confirmationMessage != null)) return null
    if (confirmationMessage != null) {
        return if (summary == null && confirmationMessage.isNotBlank()) emptyList() else null
    }
    if (summary != null) return summary.destinations.takeIf { summary.txCount == 1L && it.isNotEmpty() }

    if (amount <= 0L || expectedRequest.addresses.size != expectedRequest.amounts.size) return null
    val expectedPaymentId = expectedRequest.paymentId?.takeIf { it.isNotEmpty() }
    if (paymentId != expectedPaymentId) return null
    if (expectedRequest.addresses.isEmpty()) {
        if (expectedRequest.toAddress.isBlank()) return null
        return pendingRows?.takeIf { it == listOf(SigningSummary.Destination(expectedRequest.toAddress, amount)) }
    }
    if (expectedRequest.toAddress.isNotEmpty() || expectedRequest.addresses.size > MultiPaymentPolicy.MAX_RECIPIENTS) return null
    val payments = expectedRequest.addresses.zip(expectedRequest.amounts)
    if (MultiPaymentPolicy.totalOrNull(payments) != amount) return null
    val expected = payments.map { (address, value) -> SigningSummary.Destination(address, value) }
    return pendingRows?.takeIf { it == expected }
}

/**
 * Builds review state for an imported wallet2 unsigned transaction from its
 * confirmation sentence. Blank, malformed or overflowing input returns null.
 */
internal fun importedReviewModel(
    confirmationMessage: String,
    paymentId: String? = null,
): ReviewModel? {
    if (confirmationMessage.isBlank()) return null
    val normalizedPaymentId = paymentId?.takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) }
    val summary =
        SigningSummary.parse(confirmationMessage) ?: return ReviewModel(
            amount = 0L,
            fee = 0L,
            total = 0L,
            summary = null,
            confirmationMessage = confirmationMessage,
            paymentId = normalizedPaymentId,
        )
    return try {
        ReviewModel(
            amount = summary.amount,
            fee = summary.fee,
            total = Math.addExact(summary.amount, summary.fee),
            summary = summary,
            paymentId = normalizedPaymentId,
        )
    } catch (_: ArithmeticException) {
        null
    }
}

private const val TAG = "ReviewTransaction"

/**
 * Review and broadcast state for a pending or imported transaction.
 *
 * Pending payments require agreement between the request sent to wallet2, its
 * returned amount and the navigation rows. For an imported unsigned transaction, rows come from
 * [UnsignedTransaction.confirmationMessage] parsed by [SigningSummary]; the advisory
 * scalar getters are not a review source. If the summary cannot be parsed, the raw sentence
 * is shown instead.
 *
 * Broadcasting is deliberately separate from construction. A successful commit/submit must
 * be reflected as [BroadcastState.SUCCESS] only after wallet2 returns success; callers must
 * not navigate back to a prefilled send form after a broadcast.
 */
class ReviewTransactionViewModel(
    private val reviewRequest: ReviewRequest?,
) : ViewModel() {
    private val walletHandler: AnonWalletHandler by inject(AnonWalletHandler::class.java)
    private val walletState: WalletState by inject(WalletState::class.java)

    private data class ReviewOwner(
        val wallet: Wallet,
        val profile: WalletProfile,
        val account: Int,
    )

    @Volatile
    private var owner: ReviewOwner? = null

    // Bind the reviewed native object to the wallet, profile, and account that produced it.
    private fun currentReviewWallet(): Wallet {
        val reviewOwner = checkNotNull(owner) { "No reviewed wallet session" }
        val wallet = reviewOwner.wallet
        val request = checkNotNull(reviewRequest) { "Review request unavailable" }
        val activeOwner = walletState.accountOwner.value
        check(
            WalletManager.instance?.wallet === wallet &&
                WalletSession.profile == reviewOwner.profile &&
                wallet.getAccountIndex() == reviewOwner.account &&
                request.wallet === wallet &&
                request.profile == reviewOwner.profile &&
                request.account == reviewOwner.account &&
                activeOwner?.wallet === wallet &&
                activeOwner.index == reviewOwner.account &&
                activeOwner.profile == reviewOwner.profile &&
                !walletState.backgroundSync && !walletState.backgroundSyncRunning,
        ) { "Reviewed wallet session changed" }
        return wallet
    }

    fun isReviewedExportCurrent(): Boolean {
        val session = owner ?: return false
        val request = reviewRequest ?: return false
        val wallet = session.wallet
        val activeOwner = walletState.accountOwner.value
        if (WalletManager.instance?.wallet !== wallet || WalletSession.profile != session.profile ||
            wallet.getAccountIndex() != session.account ||
            request.wallet !== wallet || request.profile != session.profile || request.account != session.account ||
            activeOwner?.wallet !== wallet || activeOwner.index != session.account ||
            activeOwner.profile != session.profile ||
            walletState.backgroundSync || walletState.backgroundSyncRunning
        ) {
            return false
        }
        return if (AnonConfig.viewOnly) {
            pendingTransaction != null && pendingTransaction === wallet.getPendingTx()
        } else {
            unsignedTransaction != null &&
                unsignedTransaction === wallet.getUnsginedTx() &&
                wallet.getUnsignedTxAccount() == session.account
        }
    }

    fun clearDraft() {
        pendingTransaction = null
        unsignedTransaction = null
        pendingReviewedValid = false
        unsignedReviewedValid = false
        owner = null
        reviewModel.value = null
        _reviewLoadFailed.value = true
        signingNeedsMoreOutputs = false
    }

    /** Recreate the reviewed NERO unsigned export so repeated QR/file export cannot fail stale. */
    suspend fun exportPendingTransaction(destination: File): Boolean =
        walletState.walletNetworkMutex.withLock {
            if (!AnonConfig.viewOnly) return@withLock false
            val wallet = currentReviewWallet()
            val tx = pendingTransaction ?: return@withLock false
            check(pendingReviewedValid) { "Reviewed transaction unavailable" }
            check(wallet.getPendingTx() === tx) { "Reviewed transaction changed" }
            prepareSpendExport(destination) {
                tx.commit(it.absolutePath, true) && isReviewedExportCurrent()
            }
        }

    suspend fun signReviewedTransaction(destination: File): Boolean =
        walletState.walletNetworkMutex.withLock {
            signingNeedsMoreOutputs = false
            if (AnonConfig.viewOnly) return@withLock false
            val wallet = currentReviewWallet()
            val reviewOwner = checkNotNull(owner)
            val tx = checkNotNull(unsignedTransaction)
            check(wallet.getUnsginedTx() === tx) { "Reviewed transaction changed" }
            check(wallet.getUnsignedTxAccount() == reviewOwner.account) { "Reviewed transaction account changed" }
            check(unsignedReviewedValid) { "Reviewed transaction unavailable" }
            prepareSpendExport(destination) {
                if (!tx.sign(it.absolutePath)) {
                    currentReviewWallet()
                    val error = tx.errorString.orEmpty()
                    signingNeedsMoreOutputs =
                        error.contains("omit more outputs") ||
                        error.contains("No record of output") ||
                        error.contains("export_outputs all")
                    return@prepareSpendExport false
                }
                currentReviewWallet().store() && isReviewedExportCurrent()
            }
        }

    private val broadcastInProgress =
        java.util.concurrent.atomic
            .AtomicBoolean(false)
    private val reviewModel = MutableLiveData<ReviewModel?>(null)
    private val broadcastingTx = MutableLiveData(BroadcastState.STAGING)

    val getBroadcastingTxState get() = broadcastingTx
    val reviewModelLive: LiveData<ReviewModel?> get() = reviewModel
    val reviewLoadFailed: LiveData<Boolean> get() = _reviewLoadFailed

    private val _reviewLoadFailed = MutableLiveData(false)

    private var pendingTransaction: PendingTransaction? = null
    private var unsignedTransaction: UnsignedTransaction? = null
    private var pendingReviewedValid = false
    private var unsignedReviewedValid = false

    fun isUnsignedTransaction(): Boolean = unsignedTransaction != null

    var signingNeedsMoreOutputs: Boolean = false
        private set

    init {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                walletState.walletNetworkMutex.withLock {
                    val request = checkNotNull(reviewRequest) { "Review request unavailable" }
                    val wallet = checkNotNull(WalletManager.instance?.wallet)
                    val session = ReviewOwner(wallet, WalletSession.profile, wallet.getAccountIndex())
                    val activeOwner =
                        checkNotNull(walletState.accountOwner.value) { "Review owner unavailable" }
                    check(
                        request.wallet === wallet &&
                            request.profile == session.profile &&
                            request.account == session.account &&
                            activeOwner.wallet === wallet &&
                            activeOwner.index == session.account &&
                            activeOwner.profile == session.profile,
                    ) { "Review request session changed" }
                    val pending = wallet.getPendingTx()
                    val unsigned = wallet.getUnsginedTx()
                    val snapshot =
                        if (unsigned != null) {
                            // Use wallet2's actual signing summary. Preserve a nonempty raw
                            // sentence when parsing fails, but never attach an empty review.
                            check(wallet.getUnsignedTxAccount() == session.account) {
                                "Unsigned transaction account changed"
                            }
                            check(acceptsUnsignedTransaction(unsigned.status, unsigned.txCount))
                            val message = unsigned.confirmationMessage
                            check(message.isNotBlank())
                            checkNotNull(importedReviewModel(message, unsigned.paymentId))
                        } else {
                            val pendingTx = checkNotNull(pending)
                            val amount = pendingTx.getAmount()
                            val fee = pendingTx.getFee()
                            check(pendingTx.status == PendingTransaction.Status.Status_Ok && fee >= 0L)
                            check(pendingTx.getTxCount() == 1L)
                            val payment = checkNotNull(pendingTx.payment)
                            val rows = checkNotNull(payment.review(session.account, amount))
                            ReviewModel(
                                amount = amount,
                                fee = fee,
                                total = Math.addExact(amount, fee),
                                pendingRows = rows,
                                paymentId = payment.paymentId,
                            )
                        }
                    check(
                        WalletManager.instance?.wallet === wallet &&
                            WalletSession.profile == session.profile &&
                            wallet.getAccountIndex() == session.account &&
                            activeOwner.wallet === wallet &&
                            activeOwner.index == session.account &&
                            activeOwner.profile == session.profile &&
                            !walletState.backgroundSync && !walletState.backgroundSyncRunning,
                    )
                    unsignedTransaction = unsigned
                    pendingTransaction = if (unsigned == null) pending else null
                    owner = session
                    if (unsigned != null) unsignedReviewedValid = true else pendingReviewedValid = true
                    reviewModel.postValue(snapshot)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _reviewLoadFailed.postValue(true)
            }
        }
    }

    fun broadcast() {
        if (AnonConfig.viewOnly || broadcastingTx.value != BroadcastState.STAGING) return
        // Keep the reservation through terminal states, even before LiveData delivers them.
        if (!broadcastInProgress.compareAndSet(false, true)) return
        broadcastingTx.value = BroadcastState.IN_PROGRESS

        viewModelScope.launch(Dispatchers.IO) {
            var submitted = false
            try {
                walletState.walletNetworkMutex.withLock {
                    val wallet = currentReviewWallet()
                    val tx =
                        pendingTransaction
                            ?: throw IllegalStateException("No pending transaction to broadcast")
                    check(wallet.getPendingTx() === tx) { "Reviewed transaction changed" }
                    check(pendingReviewedValid) { "Reviewed transaction unavailable" }
                    check(tx.status == PendingTransaction.Status.Status_Ok)
                    walletHandler.requireAppliedTransport(wallet)
                    check(wallet.send(tx)) { "Failed to send transaction" }
                    val recovered =
                        completeAcceptedBroadcast(
                            publishAcceptance = {
                                submitted = true
                                broadcastingTx.postValue(BroadcastState.SUCCESS)
                            },
                            refreshAndStore = {
                                val reviewedWallet = currentReviewWallet()
                                val stored = reviewedWallet.store()
                                reviewedWallet.refreshHistory()
                                if (!walletState.offline) {
                                    walletHandler.requireAppliedTransport(reviewedWallet)
                                    reviewedWallet.startRefresh()
                                }
                                stored
                            },
                        )
                    if (!recovered) Timber.tag(TAG).w("Post-broadcast wallet recovery failed")
                }
            } catch (cancelled: CancellationException) {
                // If nothing was submitted, do not leave the screen stuck in IN_PROGRESS:
                // STAGING is the only state that allows a deliberate retry.
                if (!submitted) {
                    broadcastingTx.postValue(BroadcastState.STAGING)
                    broadcastInProgress.set(false)
                }
                throw cancelled
            } catch (_: Exception) {
                if (!submitted) {
                    broadcastingTx.postValue(BroadcastState.ERROR)
                    broadcastInProgress.set(false)
                }
            }
        }
    }

    fun retryBroadcast() {
        if (AnonConfig.viewOnly || broadcastingTx.value != BroadcastState.ERROR) return
        broadcastingTx.value = BroadcastState.STAGING
        broadcast()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewTransactionScreen(
    reviewRequest: ReviewRequest?,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit = {},
    navigateToHome: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    var qrScannerParam by remember { mutableStateOf<SpendQRExchangeParam?>(null) }
    var signing by remember { mutableStateOf(false) }
    val viewModel = viewModel { ReviewTransactionViewModel(reviewRequest) }
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val hideAmounts by walletState.hideAmountsFlow.collectAsState(false)
    val reviewModel by viewModel.reviewModelLive.observeAsState()
    val reviewLoadFailed by viewModel.reviewLoadFailed.observeAsState(false)
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val broadcastState by viewModel.getBroadcastingTxState.observeAsState(BroadcastState.STAGING)

    DisposableEffect(Unit) {
        onDispose { AnonConfig.context?.let { AnonConfig.clearSpendCacheFiles(it) } }
    }

    LaunchedEffect(locked, reviewRequest) {
        if (locked || reviewRequest == null) {
            qrScannerParam = null
            signing = false
            viewModel.clearDraft()
        }
    }
    LaunchedEffect(broadcastState) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            when (broadcastState) {
                BroadcastState.SUCCESS -> view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                BroadcastState.ERROR -> view.performHapticFeedback(HapticFeedbackConstants.REJECT)
                else -> Unit
            }
        }
    }

    val titleStyle =
        MaterialTheme.typography.bodyLarge.copy(
            color = MaterialTheme.colorScheme.primary,
            fontSize = 20.sp,
        )
    val subTitleStyle =
        MaterialTheme.typography.bodyMedium.copy(
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 14.sp,
        )

    // After a broadcast, back must leave the flow: popping to Send showed the filled-in
    // form again, one tap from sending the same payment twice. Mid-broadcast it waits.
    val leave = {
        if (!signing) {
            when (viewModel.getBroadcastingTxState.value) {
                BroadcastState.SUCCESS -> onFinished()
                BroadcastState.IN_PROGRESS -> Unit
                BroadcastState.ERROR -> onFinished()
                else -> onBackPressed()
            }
        }
    }
    BackHandler { leave() }

    if (qrScannerParam != null && !locked) {
        QRExchangeScreen(
            params = qrScannerParam!!,
            reviewedExportCurrent = viewModel::isReviewedExportCurrent,
            onBackPressed = {
                qrScannerParam = null
            },
            onNavigateToHome = {
                navigateToHome.invoke()
            },
            onCtaCalled = {
                val exportType = qrScannerParam?.exportType
                qrScannerParam = null
                if (exportType == ExportType.SIGNED_TX || exportType == ExportType.UN_SIGNED_TX) {
                    navigateToHome.invoke()
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }

    val context = LocalContext.current
    val resources = LocalResources.current
    val ctaText =
        when {
            viewModel.isUnsignedTransaction() -> stringResource(R.string.confirm).replaceFirstChar { it.titlecase() }
            AnonConfig.viewOnly -> stringResource(R.string.unsigned_tx)
            else -> stringResource(R.string.broadcast_tx)
        }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.review_payment))
                },
                navigationIcon = {
                    IconButton(
                        onClick = { leave() },
                        enabled = !signing && broadcastState != BroadcastState.IN_PROGRESS,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                actions = {
                },
            )
        },
    ) {
        Box(
            modifier =
                Modifier
                    .padding(it)
                    .padding(bottom = 0.dp),
        ) {
            val review = reviewModel
            val destinations = remember(review, reviewRequest) { review?.reviewDestinations(reviewRequest) }
            val hiddenRawReview = hideAmounts && review?.confirmationMessage != null
            if (review == null && !reviewLoadFailed) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else if (reviewLoadFailed || review == null || destinations == null) {
                Text(
                    text = stringResource(R.string.wallet_operation_failed),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                AnimatedVisibility(
                    visible = broadcastState == BroadcastState.ERROR,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            stringResource(R.string.broadcast_failed_generic),
                            style =
                                MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.error,
                                ),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.size(16.dp))
                        AnonOutlineButton(onClick = { viewModel.retryBroadcast() }) {
                            Text(stringResource(R.string.retry))
                        }
                        TextButton(onClick = onFinished) {
                            Text(stringResource(R.string.close))
                        }
                    }
                }
                AnimatedVisibility(
                    visible = broadcastState == BroadcastState.SUCCESS,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null, // The adjacent success text conveys the result.
                            tint = SuccessColor,
                            modifier = Modifier.size(44.dp),
                        )
                        Text(stringResource(R.string.success))
                    }
                }
                AnimatedVisibility(
                    visible = broadcastState == BroadcastState.IN_PROGRESS,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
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
                            stringResource(R.string.broadcast_in_progress),
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }
                AnimatedVisibility(
                    visible = broadcastState == BroadcastState.STAGING,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    LazyColumn(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp),
                    ) {
                        val rawSummary = review.confirmationMessage
                        if (rawSummary != null) {
                            // wallet2's sentence could not be parsed into rows; show it as-is and
                            // nothing else -- the advisory getters are never a fallback
                            item {
                                ListItem(
                                    content = { Text(stringResource(R.string.what_will_be_signed), style = titleStyle) },
                                    supportingContent = {
                                        Text(
                                            if (hideAmounts) stringResource(R.string.amounts_hidden_review) else rawSummary,
                                            style = subTitleStyle,
                                        )
                                    },
                                )
                            }
                        } else {
                            destinations.forEachIndexed { index, destination ->
                                item {
                                    ListItem(
                                        content = {
                                            Text(
                                                if (destinations.size == 1) {
                                                    stringResource(R.string.address)
                                                } else {
                                                    stringResource(
                                                        R.string.address_index_of_count,
                                                        index + 1,
                                                        destinations.size,
                                                    )
                                                },
                                                style = titleStyle,
                                            )
                                        },
                                        supportingContent = {
                                            Text(
                                                if (destinations.size == 1) {
                                                    destination.address
                                                } else {
                                                    "${destination.address}\n" +
                                                        if (hideAmounts) {
                                                            Formats.maskAmount(destination.amount)
                                                        } else {
                                                            Formats.getExactDisplayAmount(destination.amount)
                                                        }
                                                },
                                                style = subTitleStyle,
                                            )
                                        },
                                    )
                                }
                            }
                            review.summary?.let { summary ->
                                item {
                                    Text(
                                        stringResource(R.string.review_set_details, summary.txCount, summary.minRingSize),
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                                summary.change?.let { change ->
                                    item {
                                        ListItem(
                                            content = { Text(stringResource(R.string.review_change), style = titleStyle) },
                                            supportingContent = {
                                                Text(
                                                    "${change.address}\n" +
                                                        if (hideAmounts) {
                                                            Formats.maskAmount(change.amount)
                                                        } else {
                                                            Formats.getExactDisplayAmount(change.amount)
                                                        },
                                                    style = subTitleStyle,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                            item {
                                ListItem(
                                    content = { Text(stringResource(R.string.amount), style = titleStyle) },
                                    supportingContent = {
                                        Text(
                                            if (hideAmounts) {
                                                Formats.maskAmount(review.amount)
                                            } else {
                                                Formats.getExactDisplayAmount(review.amount)
                                            },
                                            style = subTitleStyle,
                                        )
                                    },
                                )
                            }
                            item {
                                ListItem(
                                    content = { Text(stringResource(R.string.fee), style = titleStyle) },
                                    supportingContent = {
                                        Text(
                                            if (hideAmounts) {
                                                Formats.maskAmount(review.fee)
                                            } else {
                                                Formats.getExactDisplayAmount(review.fee)
                                            },
                                            style = subTitleStyle,
                                        )
                                    },
                                )
                            }
                            item {
                                ListItem(
                                    content = { Text(stringResource(R.string.total), style = titleStyle) },
                                    supportingContent = {
                                        Text(
                                            if (hideAmounts) {
                                                Formats.maskAmount(review.total)
                                            } else {
                                                Formats.getExactDisplayAmount(review.total)
                                            },
                                            textAlign = TextAlign.Center,
                                            style = MaterialTheme.typography.titleLarge,
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .padding(
                                                        vertical = 24.dp,
                                                    ),
                                        )
                                    },
                                )
                            }
                        }
                        review.paymentId?.takeIf { it.isNotEmpty() }?.let { paymentId ->
                            item {
                                ListItem(
                                    content = { Text(stringResource(R.string.payment_id), style = titleStyle) },
                                    supportingContent = {
                                        Text(paymentId, style = subTitleStyle, fontFamily = FontFamily.Monospace)
                                    },
                                )
                            }
                        }
                        if (AnonConfig.viewOnly) {
                            item { Text(stringResource(R.string.signed_broadcast_unavailable)) }
                        } else if (viewModel.isUnsignedTransaction()) {
                            item { Text(stringResource(R.string.signed_export_only_hint)) }
                        }
                        // Place confirmation after the full review, including the NERO warning.
                        item {
                            AnonOutlineButton(
                                enabled = !signing && broadcastState == BroadcastState.STAGING && !hiddenRawReview,
                                onClick = {
                                    if (hiddenRawReview || reviewModel !== review || broadcastState != BroadcastState.STAGING) {
                                        return@AnonOutlineButton
                                    }
                                    if (viewModel.isUnsignedTransaction()) {
                                        if (signing) return@AnonOutlineButton
                                        signing = true
                                        scope
                                            .launch {
                                                val signedTransaction =
                                                    File(
                                                        context.cacheDir,
                                                        AnonConfig.EXPORT_SIGNED_TX_FILE,
                                                    )
                                                // sign the object that was reviewed, not a re-read of the
                                                // file; ring signatures are CPU-heavy, so off the main thread
                                                val signed =
                                                    try {
                                                        withContext(Dispatchers.Default) {
                                                            viewModel.signReviewedTransaction(signedTransaction)
                                                        }
                                                    } catch (cancelled: CancellationException) {
                                                        throw cancelled
                                                    } catch (_: Exception) {
                                                        false
                                                    } finally {
                                                        // always release the button, or a failed sign leaves
                                                        // it disabled with no way to retry
                                                        signing = false
                                                    }
                                                if (signed && viewModel.isReviewedExportCurrent()) {
                                                    qrScannerParam =
                                                        SpendQRExchangeParam(
                                                            exportType = ExportType.SIGNED_TX,
                                                            title = resources.getString(R.string.signed_tx),
                                                            ctaText = resources.getString(R.string.finish),
                                                        )
                                                } else {
                                                    Timber.tag(TAG).e("Signing failed")
                                                    val message =
                                                        if (viewModel.signingNeedsMoreOutputs) {
                                                            resources.getString(
                                                                R.string.signing_failed_with_hint,
                                                                resources.getString(R.string.signing_failed),
                                                                resources.getString(R.string.signing_hint_omit_outputs),
                                                            )
                                                        } else {
                                                            resources.getString(R.string.signing_failed)
                                                        }
                                                    android.widget.Toast
                                                        .makeText(
                                                            context,
                                                            message,
                                                            android.widget.Toast.LENGTH_LONG,
                                                        ).show()
                                                }
                                            }.invokeOnCompletion { error ->
                                                if (error != null) {
                                                    Timber
                                                        .tag(TAG)
                                                        .w("Unsigned transaction signing failed")
                                                }
                                            }
                                    } else {
                                        if (AnonConfig.viewOnly) {
                                            if (!viewModel.isReviewedExportCurrent()) {
                                                android.widget.Toast
                                                    .makeText(
                                                        context,
                                                        R.string.wallet_operation_failed,
                                                        android.widget.Toast.LENGTH_LONG,
                                                    ).show()
                                                return@AnonOutlineButton
                                            }
                                            if (signing) return@AnonOutlineButton
                                            signing = true
                                            scope
                                                .launch {
                                                    val unsignedTransaction =
                                                        File(
                                                            context.cacheDir,
                                                            AnonConfig.EXPORT_UNSIGNED_TX_FILE,
                                                        )
                                                    val exported =
                                                        try {
                                                            withContext(Dispatchers.IO) {
                                                                viewModel.exportPendingTransaction(unsignedTransaction)
                                                            }
                                                        } catch (cancelled: CancellationException) {
                                                            throw cancelled
                                                        } catch (_: Exception) {
                                                            false
                                                        } finally {
                                                            signing = false
                                                        }
                                                    if (exported && viewModel.isReviewedExportCurrent()) {
                                                        qrScannerParam =
                                                            SpendQRExchangeParam(
                                                                exportType = ExportType.UN_SIGNED_TX,
                                                                title = resources.getString(R.string.unsigned_tx),
                                                                ctaText = resources.getString(R.string.close),
                                                            )
                                                    } else {
                                                        android.widget.Toast
                                                            .makeText(
                                                                context,
                                                                R.string.could_not_export_unsigned,
                                                                android.widget.Toast.LENGTH_LONG,
                                                            ).show()
                                                    }
                                                }.invokeOnCompletion { error ->
                                                    if (error != null) {
                                                        Timber.tag(TAG).w("Unsigned transaction export failed")
                                                    }
                                                }
                                        } else {
                                            viewModel.broadcast()
                                        }
                                    }
                                },
                                modifier =
                                    Modifier
                                        .fillMaxWidth(),
                            ) {
                                if (signing) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                        )
                                        Text(ctaText)
                                    }
                                } else {
                                    Text(ctaText)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview
@Composable
private fun ReviewTransactionScreenPreview() {
    AnonNeroTheme {
        ReviewTransactionScreen(
            ReviewRequest("address"),
        )
    }
}
