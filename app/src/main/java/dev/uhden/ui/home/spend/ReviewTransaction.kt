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
import dev.uhden.ui.home.graph.routes.ReviewDraftKind
import dev.uhden.ui.home.graph.routes.ReviewRequest
import dev.uhden.ui.home.spend.qr.ExportType
import dev.uhden.ui.home.spend.qr.QRExchangeScreen
import dev.uhden.ui.home.spend.qr.SpendQRExchangeParam
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.ui.theme.SuccessColor
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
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

/**
 * Return [expected] only while [retained] still holds that exact request instance.
 * Clearing the retained request drops recipient data and rejects late callbacks.
 */
internal fun currentReviewRequest(
    retained: ReviewRequest?,
    expected: ReviewRequest,
): ReviewRequest? = retained?.takeIf { it === expected }

/**
 * Check that a process-only request still names the wallet's exact current draft and
 * that the draft shape and app role agree. [pending] and [unsigned] are opaque wrapper
 * identities here so JVM tests can exercise rejection without loading native code.
 */
internal fun reviewDraftBindingMatches(
    draftKind: ReviewDraftKind,
    captured: Any?,
    pending: Any?,
    unsigned: Any?,
    unsignedAccount: Int?,
    account: Int?,
    viewOnly: Boolean,
): Boolean {
    if (captured == null) return false
    return when (draftKind) {
        ReviewDraftKind.SINGLE_PENDING, ReviewDraftKind.MULTI_PENDING -> {
            pending != null && unsigned == null && captured === pending
        }

        ReviewDraftKind.UNSIGNED_IMPORT -> {
            !viewOnly && unsigned != null && pending == null && captured === unsigned &&
                account != null && unsignedAccount == account
        }
    }
}

/** Reject request shapes whose kind and captured fields disagree. */
internal fun ReviewRequest.hasConsistentFields(): Boolean =
    when (draftKind) {
        ReviewDraftKind.SINGLE_PENDING -> {
            toAddress.isNotBlank() && addresses.isEmpty() && amounts.isEmpty() &&
                singleAmount != null && singleAmount > 0L
        }

        ReviewDraftKind.MULTI_PENDING -> {
            toAddress.isEmpty() && singleAmount == null && addresses.isNotEmpty() &&
                addresses.size == amounts.size && addresses.size <= MultiPaymentPolicy.MAX_RECIPIENTS &&
                addresses.none(String::isBlank) && amounts.all { it > 0L } &&
                MultiPaymentPolicy.totalOrNull(addresses.zip(amounts)) != null
        }

        ReviewDraftKind.UNSIGNED_IMPORT -> {
            toAddress.isEmpty() && addresses.isEmpty() && amounts.isEmpty() &&
                singleAmount == null && paymentId == null
        }
    }

/** Null blocks confirmation. An empty list means the raw wallet2 sentence is the entire review. */
internal fun ReviewModel.reviewDestinations(request: ReviewRequest?): List<SigningSummary.Destination>? {
    val expectedRequest = request ?: return null
    if (!expectedRequest.hasConsistentFields()) return null
    if (pendingRows != null && (summary != null || confirmationMessage != null)) return null
    return when (expectedRequest.draftKind) {
        ReviewDraftKind.UNSIGNED_IMPORT -> {
            if (pendingRows != null) return null
            if (confirmationMessage != null) {
                if (summary == null && confirmationMessage.isNotBlank()) emptyList() else null
            } else if (summary != null) {
                summary.destinations.takeIf { summary.txCount == 1L && it.isNotEmpty() }
            } else {
                null
            }
        }

        ReviewDraftKind.SINGLE_PENDING -> {
            if (summary != null || confirmationMessage != null) return null
            if (amount <= 0L || expectedRequest.singleAmount != amount) return null
            val expectedPaymentId = expectedRequest.paymentId?.takeIf { it.isNotEmpty() }
            if (paymentId != expectedPaymentId) return null
            pendingRows?.takeIf { it == listOf(SigningSummary.Destination(expectedRequest.toAddress, amount)) }
        }

        ReviewDraftKind.MULTI_PENDING -> {
            if (summary != null || confirmationMessage != null || amount <= 0L) return null
            val expectedPaymentId = expectedRequest.paymentId?.takeIf { it.isNotEmpty() }
            if (paymentId != expectedPaymentId) return null
            val payments = expectedRequest.addresses.zip(expectedRequest.amounts)
            if (MultiPaymentPolicy.totalOrNull(payments) != amount) return null
            val expected = payments.map { (address, value) -> SigningSummary.Destination(address, value) }
            pendingRows?.takeIf { it == expected }
        }
    }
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

internal fun reviewVisible(
    hidden: Boolean,
    revealed: Boolean,
    locked: Boolean,
): Boolean = !locked && (!hidden || revealed)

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
    reviewRequest: ReviewRequest?,
) : ViewModel() {
    private val walletHandler: AnonWalletHandler by inject(AnonWalletHandler::class.java)
    private val walletState: WalletState by inject(WalletState::class.java)

    private data class ReviewOwner(
        val wallet: Wallet,
        val profile: WalletProfile,
        val account: Int,
    )

    @Volatile
    private var reviewRequest: ReviewRequest? = reviewRequest

    private val reviewStateLock = Any()

    @Volatile
    private var owner: ReviewOwner? = null

    // Bind the reviewed native object to the wallet, profile, and account that produced it.
    private fun currentReviewWallet(request: ReviewRequest): Wallet {
        val reviewOwner = checkNotNull(owner) { "No reviewed wallet session" }
        val wallet = reviewOwner.wallet
        check(reviewRequest === request) { "Review request unavailable" }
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

    private fun requireCurrentDraft(
        request: ReviewRequest,
        wallet: Wallet,
    ): Any {
        val captured = request.draftTransaction
        check(
            reviewDraftBindingMatches(
                request.draftKind,
                captured,
                wallet.getPendingTx(),
                wallet.getUnsginedTx(),
                wallet.getUnsignedTxAccount(),
                request.account,
                AnonConfig.viewOnly,
            ),
        ) { "Reviewed transaction changed" }
        return checkNotNull(captured)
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
        val current =
            if (AnonConfig.viewOnly) {
                (
                    request.draftKind == ReviewDraftKind.SINGLE_PENDING ||
                        request.draftKind == ReviewDraftKind.MULTI_PENDING
                ) &&
                    reviewDraftBindingMatches(
                        request.draftKind,
                        request.draftTransaction,
                        wallet.getPendingTx(),
                        wallet.getUnsginedTx(),
                        wallet.getUnsignedTxAccount(),
                        session.account,
                        AnonConfig.viewOnly,
                    ) &&
                    pendingTransaction != null &&
                    pendingTransaction === request.draftTransaction &&
                    pendingTransaction === wallet.getPendingTx()
            } else {
                request.draftKind == ReviewDraftKind.UNSIGNED_IMPORT &&
                    reviewDraftBindingMatches(
                        request.draftKind,
                        request.draftTransaction,
                        wallet.getPendingTx(),
                        wallet.getUnsginedTx(),
                        wallet.getUnsignedTxAccount(),
                        session.account,
                        AnonConfig.viewOnly,
                    ) &&
                    unsignedTransaction != null &&
                    unsignedTransaction === request.draftTransaction &&
                    unsignedTransaction === wallet.getUnsginedTx() &&
                    wallet.getUnsignedTxAccount() == session.account
            }
        return current && reviewRequest === request
    }

    fun clearDraft() {
        synchronized(reviewStateLock) {
            reviewRequest = null
            pendingTransaction = null
            unsignedTransaction = null
            pendingReviewedValid = false
            unsignedReviewedValid = false
            owner = null
            reviewModel.value = null
            // Drop any queued snapshot publication so recipient rows cannot reappear.
            reviewModel.postValue(null)
            _reviewLoadFailed.value = true
            signingNeedsMoreOutputs = false
        }
    }

    /** Recreate the reviewed NERO unsigned export so repeated QR/file export cannot fail stale. */
    suspend fun exportPendingTransaction(destination: File): Boolean =
        walletState.walletNetworkMutex.withLock {
            if (!AnonConfig.viewOnly) return@withLock false
            val request = reviewRequest ?: return@withLock false
            if (request.draftKind == ReviewDraftKind.UNSIGNED_IMPORT) return@withLock false
            val wallet = currentReviewWallet(request)
            val tx = pendingTransaction ?: return@withLock false
            check(request.draftTransaction === tx) { "Reviewed transaction changed" }
            check(pendingReviewedValid) { "Reviewed transaction unavailable" }
            check(wallet.getPendingTx() === tx) { "Reviewed transaction changed" }
            requireCurrentDraft(request, wallet)
            prepareSpendExport(destination) {
                tx.commit(it.absolutePath, true) && isReviewedExportCurrent()
            }
        }

    suspend fun signReviewedTransaction(destination: File): Boolean =
        walletState.walletNetworkMutex.withLock {
            signingNeedsMoreOutputs = false
            if (AnonConfig.viewOnly) return@withLock false
            val request = reviewRequest ?: return@withLock false
            if (request.draftKind != ReviewDraftKind.UNSIGNED_IMPORT) return@withLock false
            val wallet = currentReviewWallet(request)
            val reviewOwner = checkNotNull(owner)
            val tx = unsignedTransaction ?: return@withLock false
            check(request.draftTransaction === tx) { "Reviewed transaction changed" }
            check(wallet.getUnsginedTx() === tx) { "Reviewed transaction changed" }
            check(wallet.getUnsignedTxAccount() == reviewOwner.account) { "Reviewed transaction account changed" }
            check(unsignedReviewedValid) { "Reviewed transaction unavailable" }
            requireCurrentDraft(request, wallet)
            prepareSpendExport(destination) {
                if (!tx.sign(it.absolutePath)) {
                    currentReviewWallet(request)
                    val error = tx.errorString.orEmpty()
                    signingNeedsMoreOutputs =
                        error.contains("omit more outputs") ||
                        error.contains("No record of output") ||
                        error.contains("export_outputs all")
                    return@prepareSpendExport false
                }
                currentReviewWallet(request).store() && isReviewedExportCurrent()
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

    fun isUnsignedTransaction(): Boolean = reviewRequest != null && unsignedTransaction != null

    var signingNeedsMoreOutputs: Boolean = false
        private set

    init {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                walletState.walletNetworkMutex.withLock {
                    val request = checkNotNull(reviewRequest) { "Review request unavailable" }
                    check(request.hasConsistentFields()) { "Review request is inconsistent" }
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
                    check(
                        reviewDraftBindingMatches(
                            request.draftKind,
                            request.draftTransaction,
                            pending,
                            unsigned,
                            wallet.getUnsignedTxAccount(),
                            session.account,
                            AnonConfig.viewOnly,
                        ),
                    ) { "Review draft changed or role mismatch" }
                    val snapshot =
                        if (unsigned != null) {
                            check(request.draftKind == ReviewDraftKind.UNSIGNED_IMPORT) {
                                "Review draft kind mismatch"
                            }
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
                            check(request.draftKind != ReviewDraftKind.UNSIGNED_IMPORT) {
                                "Review draft kind mismatch"
                            }
                            val pendingTx = checkNotNull(pending)
                            val amount = pendingTx.getAmount()
                            val fee = pendingTx.getFee()
                            check(pendingTx.status == PendingTransaction.Status.Status_Ok && fee >= 0L)
                            check(pendingTx.getTxCount() == 1L)
                            if (request.draftKind == ReviewDraftKind.SINGLE_PENDING) {
                                check(request.singleAmount == amount) { "Single payment amount changed" }
                            } else {
                                check(request.singleAmount == null) { "Multi payment amount changed" }
                            }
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
                    val currentRequest =
                        currentReviewRequest(reviewRequest, request)
                            ?: error("Review request unavailable")
                    check(
                        reviewDraftBindingMatches(
                            currentRequest.draftKind,
                            currentRequest.draftTransaction,
                            wallet.getPendingTx(),
                            wallet.getUnsginedTx(),
                            wallet.getUnsignedTxAccount(),
                            session.account,
                            AnonConfig.viewOnly,
                        ),
                    ) { "Review draft changed" }
                    synchronized(reviewStateLock) {
                        check(currentReviewRequest(reviewRequest, request) != null) {
                            "Review request unavailable"
                        }
                        unsignedTransaction = unsigned
                        pendingTransaction = if (unsigned == null) pending else null
                        owner = session
                        if (unsigned != null) unsignedReviewedValid = true else pendingReviewedValid = true
                        reviewModel.postValue(snapshot)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _reviewLoadFailed.postValue(true)
            }
        }
    }

    fun broadcast() {
        val request = reviewRequest
        if (request == null || request.draftKind == ReviewDraftKind.UNSIGNED_IMPORT ||
            AnonConfig.viewOnly || broadcastingTx.value != BroadcastState.STAGING
        ) {
            return
        }
        // Keep the reservation through terminal states, even before LiveData delivers them.
        if (!broadcastInProgress.compareAndSet(false, true)) return
        broadcastingTx.value = BroadcastState.IN_PROGRESS

        viewModelScope.launch(Dispatchers.IO) {
            var submitted = false
            try {
                walletState.walletNetworkMutex.withLock {
                    val request =
                        reviewRequest
                            ?: throw IllegalStateException("Review request unavailable")
                    if (request.draftKind == ReviewDraftKind.UNSIGNED_IMPORT) {
                        throw IllegalStateException("Review draft kind changed")
                    }
                    val wallet = currentReviewWallet(request)
                    val tx =
                        pendingTransaction
                            ?: throw IllegalStateException("No pending transaction to broadcast")
                    check(request.draftTransaction === tx) { "Reviewed transaction changed" }
                    check(wallet.getPendingTx() === tx) { "Reviewed transaction changed" }
                    check(pendingReviewedValid) { "Reviewed transaction unavailable" }
                    requireCurrentDraft(request, wallet)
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
                                val reviewedWallet = currentReviewWallet(request)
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

    fun returnToReview() {
        if (reviewRequest == null || AnonConfig.viewOnly || broadcastingTx.value != BroadcastState.ERROR) return
        broadcastingTx.value = BroadcastState.STAGING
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
    val hidden by walletState.hideAmountsFlow.collectAsState()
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

    val titleStyle = MaterialTheme.typography.titleMedium
    val subTitleStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = robotoMonoFamily)
    // Local to the displayed snapshot. Never change the wallet-wide privacy preference.
    var revealed by remember(reviewModel, reviewRequest, locked, hidden, broadcastState) { mutableStateOf(false) }
    val visible = reviewVisible(hidden, revealed, locked)

    // After a broadcast, back must leave the flow: popping to Send showed the filled-in
    // form again, one tap from sending the same payment twice. Mid-broadcast it waits.
    val leave = {
        if (!signing) {
            when (broadcastState) {
                BroadcastState.SUCCESS -> onFinished()
                BroadcastState.IN_PROGRESS -> Unit
                BroadcastState.ERROR -> onFinished()
                else -> onBackPressed()
            }
        }
    }
    BackHandler { leave() }

    if (qrScannerParam != null && !locked && reviewRequest != null) {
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
            viewModel.isUnsignedTransaction() -> stringResource(R.string.review_sign)
            AnonConfig.viewOnly -> stringResource(R.string.review_export)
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
                    if (hidden && revealed && !locked) {
                        TextButton(onClick = { revealed = false }) {
                            Text(stringResource(R.string.review_hide))
                        }
                    }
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
                        AnonOutlineButton(onClick = { viewModel.returnToReview() }) {
                            Text(stringResource(R.string.review_again))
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
                        if (!visible) {
                            item {
                                Text(stringResource(R.string.amounts_hidden_review), modifier = Modifier.padding(WalletLayout.gutter))
                                AnonOutlineButton(
                                    enabled = !locked,
                                    onClick = { if (!walletState.backgroundSync) revealed = true },
                                ) {
                                    Text(stringResource(R.string.review_reveal))
                                }
                            }
                            return@LazyColumn
                        }
                        reviewRequest?.account?.let { account ->
                            item {
                                // Imported files record the selected account at load time,
                                // not proof that every input belongs to that account.
                                Text(
                                    stringResource(
                                        if (viewModel.isUnsignedTransaction()) R.string.review_selected else R.string.review_source,
                                        account,
                                    ),
                                    style = titleStyle,
                                    modifier = Modifier.padding(WalletLayout.gutter),
                                )
                            }
                        }
                        val rawSummary = review.confirmationMessage
                        if (rawSummary != null) {
                            item {
                                ListItem(
                                    content = { Text(stringResource(R.string.what_will_be_signed), style = titleStyle) },
                                    supportingContent = { Text(rawSummary, style = subTitleStyle) },
                                )
                            }
                        } else {
                            destinations.forEachIndexed { index, destination ->
                                item {
                                    ReviewValue(
                                        label =
                                            if (destinations.size == 1) {
                                                stringResource(R.string.address)
                                            } else {
                                                stringResource(R.string.address_index_of_count, index + 1, destinations.size)
                                            },
                                        amount = destination.amount,
                                        address = destination.address,
                                    )
                                }
                            }
                            review.summary?.let { summary ->
                                item {
                                    Text(
                                        stringResource(R.string.review_set_details, summary.txCount, summary.minRingSize),
                                        modifier = Modifier.padding(WalletLayout.gutter),
                                    )
                                }
                                summary.change?.let { change ->
                                    item { ReviewValue(stringResource(R.string.review_change), change.amount, change.address) }
                                }
                            }
                            item { ReviewValue(stringResource(R.string.amount), review.amount) }
                            item { ReviewValue(stringResource(R.string.fee), review.fee) }
                            item { ReviewValue(stringResource(R.string.total), review.total, emphasized = true) }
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
                                enabled = !signing && broadcastState == BroadcastState.STAGING && visible,
                                onClick = {
                                    if (signing ||
                                        !reviewVisible(walletState.hideAmountsFlow.value, revealed, walletState.backgroundSync) ||
                                        reviewModel !== review || broadcastState != BroadcastState.STAGING
                                    ) {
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

@Composable
private fun ReviewValue(
    label: String,
    amount: Long,
    address: String? = null,
    emphasized: Boolean = false,
) {
    ListItem(
        content = { Text(label, style = MaterialTheme.typography.titleMedium) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
                if (address != null) Text(address, fontFamily = robotoMonoFamily)
                Text(
                    stringResource(R.string.review_amount_xmr, Formats.getExactDisplayAmount(amount)),
                    style = if (emphasized) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                    fontFamily = robotoMonoFamily,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        },
    )
}

@Preview
@Composable
private fun ReviewTransactionScreenPreview() {
    AnonNeroTheme {
        ReviewTransactionScreen(
            ReviewRequest(
                toAddress = "address",
                draftKind = ReviewDraftKind.SINGLE_PENDING,
                singleAmount = 1L,
            ),
        )
    }
}
