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
 * Wallet-owned transaction list for one account.
 *
 * [handle] is a `jlong` borrowed from wallet2; it is valid only while the owning
 * [Wallet] is open. [refreshWithNotes] pulls the native list, drops transactions whose
 * account does not match [accountIndex], and reloads user notes from wallet2.
 */
class TransactionHistory(
    @Volatile
    private var handle: Long,
    accountIndex: Int,
) {
    internal fun invalidate() {
        handle = 0L
        all = emptyList()
    }

    @Volatile
    var accountIndex: Int = accountIndex
        private set

    @Volatile
    var all: List<TransactionInfo> = emptyList()
        private set

    external fun getCount(): Int

    @Synchronized
    fun refreshWithNotes(wallet: Wallet) {
        val account = wallet.getAccountIndex()
        if (accountIndex != account) all = emptyList()
        val snapshot = refreshJ()
        snapshot.removeAll { it.accountIndex != account }
        for (info in snapshot) {
            info.notes = wallet.getUserNote(info.hash)
        }
        check(wallet.getAccountIndex() == account) { "History account changed" }
        all = snapshot
        accountIndex = account
    }

    private external fun refreshJ(): MutableList<TransactionInfo>

    companion object {
        init {
            System.loadLibrary("anonero")
        }
    }
}
