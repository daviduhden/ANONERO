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
 * Wallet2 coin-control view for the active wallet.
 *
 * [all] is the latest native output snapshot. Consumers filter spent outputs and scope
 * the list to the active account. Transaction construction uses the key image
 * (`CoinsInfo.key`). Freeze and thaw use the output public key and check the refreshed
 * flag because the JNI mutation returns no result.
 *
 * The [handle] is borrowed from wallet2 and is valid only while the owning wallet is open.
 */
class Coins(
    @Volatile
    private var handle: Long,
) {
    internal fun invalidate() {
        handle = 0L
        all = emptyList()
    }

    @Volatile
    var all: List<CoinsInfo> = ArrayList()
        private set

    @Synchronized
    fun refresh() {
        val transactionInfos = refreshJ()
        all = transactionInfos
    }

    private external fun refreshJ(): List<CoinsInfo>

    external fun getCount(): Int

    // wallet2 replaces borrowed rows on refresh. Keep both reads and the
    // mutation under the same monitor as every other refresh of this wallet.
    @Synchronized
    internal fun changeFrozen(
        output: CoinsInfo,
        account: Int,
    ) {
        refresh()
        check(all.matchesOutput(output, account, output.frozen)) { "Output changed" }
        if (output.frozen) thawJ(output.pub_key) else setFrozenJ(output.pub_key)
        all = emptyList()
        refresh()
        check(all.matchesOutput(output, account, !output.frozen)) { "Output state not confirmed" }
    }

    private external fun setFrozenJ(publicKey: String)

    private external fun thawJ(publicKey: String)

    companion object {
        init {
            System.loadLibrary("anonero")
        }
    }
}

internal fun List<CoinsInfo>.matchesOutput(
    output: CoinsInfo,
    account: Int,
    frozen: Boolean,
): Boolean {
    val key = output.pub_key
    if (account < 0 || output.subaddrAccount != account || output.spent ||
        key.length != 64 || key.any { it !in '0'..'9' && it !in 'a'..'f' }
    ) {
        return false
    }
    val row = singleOrNull { it.pub_key.equals(key, ignoreCase = true) } ?: return false
    return row.subaddrAccount == account && !row.spent && row.frozen == frozen &&
        row.hash == output.hash && row.creationTime == output.creationTime && row.pub_key == key
}
