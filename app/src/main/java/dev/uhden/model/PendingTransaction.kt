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

package dev.uhden.model

/**
 * A wallet2 pending transaction, before or after commit.
 *
 * The native object is created by `Wallet.createTransaction*` and is owned by wallet2.
 * [handle] is a borrowed pointer; the wallet releases it through `Wallet.disposeTransaction`
 * when the wallet replaces or closes the pending transaction. A transaction with a non-OK
 * [status] must not be committed or treated as broadcast.
 */
class PendingTransaction internal constructor(
    @Volatile
    override var handle: Long,
    internal val payment: PendingPayment? = null,
) : StagingTransaction {
    internal fun invalidate() {
        handle = 0L
    }

    val status: Status
        get() = Status.values()[getStatusJ()]

    external fun getStatusJ(): Int

    external fun getErrorString(): String?

    // commit transaction or save to file if filename is provided.
    external fun commit(
        filename: String?,
        overwrite: Boolean,
    ): Boolean

    external fun getAmount(): Long

    external fun getDust(): Long

    external fun getFee(): Long

    external fun getFirstTxIdJ(): String?

    external fun getTxCount(): Long

    enum class Status {
        Status_Ok,
        Status_Error,
        Status_Critical,
    }

    enum class Priority(
        value: Int,
    ) {
        Priority_Default(0),
        Priority_Low(1),
        Priority_Medium(2),
        Priority_High(3),
        Priority_Last(4),
        ;

        companion object {
            fun fromInteger(n: Int): Priority? {
                when (n) {
                    0 -> return Priority_Default
                    1 -> return Priority_Low
                    2 -> return Priority_Medium
                    3 -> return Priority_High
                }
                return null
            }
        }
    }

    companion object {
        init {
            System.loadLibrary("anonero")
        }
    }
}

/** The exact ordered request supplied to JNI. Only a sweep leaves the amount to wallet2. */
internal class PendingPayment(
    private val account: Int,
    private val addresses: List<String>,
    private val amounts: List<Long>?,
    internal val paymentId: String? = null,
) {
    fun review(
        currentAccount: Int,
        nativeAmount: Long,
    ): List<SigningSummary.Destination>? {
        if (account != currentAccount || nativeAmount <= 0L) return null
        val values = amounts ?: listOf(nativeAmount)
        if (addresses.isEmpty() || addresses.size != values.size) return null
        var remaining = nativeAmount
        val rows =
            addresses.mapIndexed { index, address ->
                val value = values[index]
                if (address.isBlank() || value <= 0L || value > remaining) return null
                remaining -= value
                SigningSummary.Destination(address, value)
            }
        return rows.takeIf { remaining == 0L }
    }
}
