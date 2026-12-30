/*
 * Copyright (c) 2026, David Uhden Collado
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

import dev.uhden.model.CoinsInfo
import dev.uhden.model.validateCoinSelection
import dev.uhden.services.WalletAccount
import dev.uhden.services.WalletState
import dev.uhden.ui.home.graph.routes.SendScreenRoute
import dev.uhden.util.MoneroAmount
import dev.uhden.util.MultiPaymentPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Keep a form in its navigation entry's ViewModel, including while Review covers it.
 * A lock or account change discards the form even when its screen is out of composition.
 * Android saved state must never carry recipients, amounts, payment IDs or selected outputs.
 */
internal fun <T : Any> WalletState.paymentDraft(
    scope: CoroutineScope,
    create: (WalletAccount) -> T,
): StateFlow<T?> = paymentDraft(scope, accountOwner, backgroundSyncFlow, create)

internal fun <Owner : Any, T : Any> paymentDraft(
    scope: CoroutineScope,
    owners: Flow<Owner?>,
    locks: Flow<Boolean>,
    create: (Owner) -> T,
): StateFlow<T?> =
    combine(owners, locks) { owner, locked -> owner.takeUnless { locked } }
        .distinctUntilChanged()
        .map { owner -> owner?.let(create) }
        .stateIn(scope, SharingStarted.Eagerly, null)

/** One immutable snapshot of the fields that determine single-recipient payment intent. */
internal class SendInput(
    val address: String = "",
    val amount: String = "",
    val paymentId: String? = null,
    val sweep: Boolean = false,
) {
    fun editAddress(value: String): SendInput {
        val edited = value.trim()
        return if (edited == address) this else SendInput(edited, amount)
    }

    fun editAmount(value: String): SendInput = SendInput(address, value.trim(), paymentId)

    fun toggleSweep(): SendInput = SendInput(address, paymentId = paymentId, sweep = !sweep)

    /** Only an explicit sweep with no entered amount may delegate the amount to wallet2. */
    fun atomicAmount(): Long? =
        if (sweep) {
            0L.takeIf { amount.isEmpty() }
        } else {
            MoneroAmount.parseExact(amount)
        }

    companion object {
        fun from(request: SendScreenRoute): SendInput =
            SendInput(
                address = request.address,
                amount = if (request.amount > 0L) MoneroAmount.format(request.amount) else "",
                paymentId = request.paymentId?.takeIf { it.isNotEmpty() },
            )
    }
}

/** Resolve every requested output once, then apply the same checks as wallet construction. */
internal fun resolveSelectedOutputs(
    requested: Set<String>,
    outputs: List<CoinsInfo>,
    account: Int,
): Set<CoinsInfo>? {
    if (requested.isEmpty() || requested.any(String::isBlank)) return null
    val selected = outputs.filter { it.pub_key in requested }
    if (selected.size != requested.size || selected.map { it.pub_key }.toSet() != requested) return null
    return try {
        validateCoinSelection(selected.map { it.key }, outputs, account, null)
        selected.toSet()
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: ArithmeticException) {
        null
    }
}

/** An unresolved or invalid explicit selection must never authorize an unrestricted sweep. */
internal fun selectedBalance(
    coins: Set<CoinsInfo>?,
    unlocked: Long?,
): Long? =
    when {
        coins == null -> {
            null
        }

        coins.isEmpty() -> {
            unlocked
        }

        else -> {
            try {
                coins.fold(0L) { total, coin -> Math.addExact(total, coin.amount) }
            } catch (_: ArithmeticException) {
                null
            }
        }
    }

/** Bind native construction to the ordered rows, including each exact amount. */
internal fun List<RecipientInput>.matchesPayment(request: List<Pair<String, Long>>): Boolean =
    size == request.size &&
        indices.all { index ->
            val row = get(index)
            row.address == request[index].first && MoneroAmount.parseExact(row.amount) == request[index].second
        }

/**
 * A row scan replaces both fields. A general scan may fill an empty row or append one,
 * but cannot silently replace an existing recipient when all rows are occupied.
 */
internal fun scannedRecipients(
    current: List<RecipientInput>,
    target: Int?,
    request: SendScreenRoute,
): List<RecipientInput>? {
    if (request.paymentId != null || request.address.isBlank() || request.amount < 0L) return null
    if (current.size !in 1..MultiPaymentPolicy.MAX_RECIPIENTS) return null
    val recipient = RecipientInput(request.address, if (request.amount > 0L) MoneroAmount.format(request.amount) else "")
    if (target == null) {
        val empty = current.indexOfFirst { it.address.isBlank() && it.amount.isBlank() }
        if (empty < 0) return if (current.size < MultiPaymentPolicy.MAX_RECIPIENTS) current + recipient else null
        return current.toMutableList().apply { set(empty, recipient) }
    }
    if (target !in current.indices) return null
    return current.toMutableList().apply { set(target, recipient) }
}
