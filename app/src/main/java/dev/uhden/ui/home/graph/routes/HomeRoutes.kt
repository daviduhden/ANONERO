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

package dev.uhden.ui.home.graph.routes

import dev.uhden.model.Subaddress
import dev.uhden.ui.home.LockScreenShortCut
import dev.uhden.util.WalletProfile
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class HomeScreenRoute(
    val lockScreenShortCut: LockScreenShortCut? = null,
)

@Serializable
data object LockScreenRoute

@Serializable
data object Home

@Serializable
data object TransactionsRoute

/** The original TransactionsRoute remains the wallet start destination. */
@Serializable
data object WalletHistoryRoute

@Serializable
data class TransactionDetailRoute(
    val token: String,
)

@Serializable
data object ReceiveRoute

@Serializable
data class ReviewTransactionRoute(
    val token: String,
)

/** Which native draft shape a process-only review request is allowed to bind. */
enum class ReviewDraftKind {
    SINGLE_PENDING,
    MULTI_PENDING,
    UNSIGNED_IMPORT,
}

/**
 * Process-memory review request; never serialized into navigation or saved state.
 * [wallet] and [draftTransaction] are opaque identities compared by reference so JVM
 * tests do not initialize JNI. [singleAmount] captures the exact native amount for a
 * single-recipient pending payment.
 */
data class ReviewRequest(
    val toAddress: String,
    val draftKind: ReviewDraftKind,
    val addresses: List<String> = emptyList(),
    val amounts: List<Long> = emptyList(),
    val singleAmount: Long? = null,
    val wallet: Any? = null,
    val profile: WalletProfile? = null,
    val account: Int? = null,
    val paymentId: String? = null,
    val draftTransaction: Any? = null,
)

internal fun newReviewRoute(request: ReviewRequest): ReviewTransactionRoute =
    ReviewTransactionRoute(ProcessRoutePayloads.rememberReview(request))

@Serializable
data object AccountsRoute

@Serializable
data object PayToManyRoute

@Serializable
data object SignVerifyRoute

@Serializable
data object DecoySettingsRoute

@Serializable
data object LwsSettingsRoute

@Serializable
data object SettingsRoute

@Serializable
data object SettingsViewSeedRoute

@Serializable
data object SettingsExportBackUp

@Serializable
data object SettingsLogs

@Serializable
data object CoinsScreenRoute

@Serializable
data object SettingsNodeRoute

@Serializable
data object ProxySettingsRoute

@Serializable
data object NetworkSettingsRoute

@Serializable
data object SecureWipeRoute

@Serializable
data object SubAddressesRoute

@Serializable
data class SubAddressDetailRoute(
    val token: String,
)

/**
 * Holds navigation payloads in process memory only. Routes carry at most an opaque
 * random token, so process death restores a route whose payload is absent and screens
 * fail closed instead of recovering stale recipients, amounts, addresses or backup URIs.
 */
internal object ProcessRoutePayloads {
    private val lock = Any()
    private val sendRequests = mutableMapOf<String, SendScreenRoute>()
    private val reviewRequests = mutableMapOf<String, ReviewRequest>()
    private val transactionIds = mutableMapOf<String, String>()
    private val subaddresses = mutableMapOf<String, Subaddress>()
    private var restoreUri: String? = null

    private fun newToken(): String = UUID.randomUUID().toString()

    fun rememberSend(request: SendScreenRoute): String =
        synchronized(lock) {
            val token = newToken()
            sendRequests[token] = request
            token
        }

    fun send(token: String?): SendScreenRoute? =
        token?.let {
            synchronized(lock) { sendRequests[it] }
        }

    fun removeSend(token: String?) {
        token?.let {
            synchronized(lock) { sendRequests.remove(it) }
        }
    }

    fun rememberReview(request: ReviewRequest): String =
        synchronized(lock) {
            val token = newToken()
            reviewRequests[token] = request
            token
        }

    fun review(token: String?): ReviewRequest? =
        token?.let {
            synchronized(lock) { reviewRequests[it] }
        }

    fun removeReview(token: String?) {
        token?.let {
            synchronized(lock) { reviewRequests.remove(it) }
        }
    }

    fun rememberTransactionDetail(transactionId: String): String =
        synchronized(lock) {
            val token = newToken()
            transactionIds[token] = transactionId
            token
        }

    fun transactionId(token: String?): String? =
        token?.let {
            synchronized(lock) { transactionIds[it] }
        }

    fun removeTransactionDetail(token: String?) {
        token?.let {
            synchronized(lock) { transactionIds.remove(it) }
        }
    }

    fun rememberSubaddress(subaddress: Subaddress): String =
        synchronized(lock) {
            val token = newToken()
            subaddresses[token] = subaddress
            token
        }

    fun subaddress(token: String?): Subaddress? =
        token?.let {
            synchronized(lock) { subaddresses[it] }
        }

    fun removeSubaddress(token: String?) {
        token?.let {
            synchronized(lock) { subaddresses.remove(it) }
        }
    }

    fun rememberRestoreUri(uri: String) {
        synchronized(lock) { restoreUri = uri }
    }

    fun restoreUri(): String? = synchronized(lock) { restoreUri }

    fun clearRestoreUri() {
        synchronized(lock) { restoreUri = null }
    }

    /** Drop wallet-scoped payloads on lock, profile change or account switch. */
    fun clearWalletPayloads() {
        synchronized(lock) {
            sendRequests.clear()
            reviewRequests.clear()
            transactionIds.clear()
            subaddresses.clear()
            restoreUri = null
        }
    }
}
