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

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.uhden.util.KeyStoreHelper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Zero handles model an exhausted or already-released JNI object without creating a wallet. */
@RunWith(AndroidJUnit4::class)
class NativeHandleFailureTest {
    private val invalidWallet = Wallet(0L)

    @Test
    fun invalidWalletHandleReportsCriticalStatusAndSafeZeroValues() {
        val status = invalidWallet.status
        assertSame(Wallet.StatusEnum.Status_Critical, status.status)
        assertEquals("wallet unavailable", status.errorString)
        assertFalse(status.isOk)
        assertFalse(invalidWallet.fullStatus.isOk)
        assertEquals("", invalidWallet.getPath())
        assertEquals("", invalidWallet.getFilename())
        assertNull(invalidWallet.getSeed(null))
        assertNull(invalidWallet.getLegacySeed(null))
        assertFalse(invalidWallet.isPolyseedSupported(null))
        assertEquals("", invalidWallet.getSeedLanguage())
        assertEquals(-1, invalidWallet.nettype())
        assertNull(invalidWallet.networkType)
        assertEquals(0L, invalidWallet.getBlockChainHeight())
        assertEquals(0L, invalidWallet.getApproximateBlockChainHeight())
        assertEquals(0L, invalidWallet.getDaemonBlockChainHeight())
        assertEquals(0L, invalidWallet.getDaemonBlockChainTargetHeight())
        assertEquals(-1L, invalidWallet.getBlockChainHeightChecked())
        assertEquals(-1L, invalidWallet.getApproximateBlockChainHeightChecked())
        assertEquals(-1L, invalidWallet.getDaemonBlockChainHeightChecked())
        assertEquals(-1L, invalidWallet.getDaemonBlockChainTargetHeightChecked())
        assertEquals(0, invalidWallet.getDefaultMixin())
        assertNull(invalidWallet.getUserNote("synthetic-tx"))
        assertNull(invalidWallet.getTxKey("synthetic-tx"))
    }

    @Test
    fun invalidWalletHandleRejectsValueReadsAndMutationsWithFixedFailures() {
        for (operation in listOf<() -> Any?>(
            { invalidWallet.getAddress(0) },
            { invalidWallet.getAddress(-1) },
            { invalidWallet.getRestoreHeight() },
            { invalidWallet.setRestoreHeight(1L) },
            { invalidWallet.setRestoreHeight(-1L) },
            { invalidWallet.balance },
            { invalidWallet.getBalanceAll() },
            { invalidWallet.getUnlockedBalance(0) },
            { invalidWallet.isWatchOnly() },
            { invalidWallet.getNumAccounts() },
            { invalidWallet.getNumSubaddressesFor(0) },
        )) {
            val failure = runCatching(operation).exceptionOrNull()
            assertTrue("Expected IllegalStateException", failure is IllegalStateException)
            assertNotNull(failure?.message)
        }
        assertFalse(invalidWallet.setPassword("synthetic-password"))
        assertFalse(invalidWallet.store())
        assertFalse(invalidWallet.setTrustedDaemon(true))
        assertFalse(invalidWallet.setTrustedDaemon(false))
        assertEquals("Wallet is unavailable", invalidWallet.importKeyImages("synthetic-import"))
        assertFalse(invalidWallet.setProxy("socks5://127.0.0.1:9050"))
        assertFalse(invalidWallet.clearProxy())
        assertFalse(invalidWallet.setUserNote("synthetic-tx", "synthetic note"))
        assertFalse(invalidWallet.init(0L))
        for (operation in listOf<() -> Unit>(
            { invalidWallet.setOffline(true) },
            { invalidWallet.setOffline(false) },
            invalidWallet::startRefresh,
            invalidWallet::pauseRefresh,
            invalidWallet::refreshAsync,
            invalidWallet::rescanBlockchainAsync,
        )) {
            val failure = assertThrows(IllegalStateException::class.java) { operation() }
            assertEquals("Wallet network control unavailable", failure.message)
        }
    }

    @Test
    fun invalidStagingTransactionHandlesNeverReportSuccess() {
        val pending = PendingTransaction(0L)
        assertSame(PendingTransaction.Status.Status_Error, pending.status)
        assertNull(pending.getErrorString())
        assertFalse(pending.commit("", true))
        assertThrows(IllegalStateException::class.java) { pending.getAmount() }
        assertThrows(IllegalStateException::class.java) { pending.getDust() }
        assertThrows(IllegalStateException::class.java) { pending.getFee() }
        assertEquals(0L, pending.getTxCount())
        assertNull(pending.getFirstTxIdJ())

        val unsigned = UnsignedTransaction(0L)
        assertSame(UnsignedTransaction.Status.Status_Critical, unsigned.status)
        assertNull(unsigned.errorString)
        assertEquals(0L, unsigned.txCount)
        assertThrows(IllegalStateException::class.java) { unsigned.address }
        assertThrows(IllegalStateException::class.java) { unsigned.amount }
        assertThrows(IllegalStateException::class.java) { unsigned.fee }
        assertThrows(IllegalStateException::class.java) { unsigned.firstTxId }
        assertThrows(IllegalStateException::class.java) { unsigned.paymentId }
        assertThrows(IllegalStateException::class.java) { unsigned.confirmationMessage }
        assertFalse(unsigned.sign("synthetic-output"))
    }

    @Test
    fun invalidBorrowedCollectionsRejectSnapshotRefreshAndStayEmpty() {
        val coins = checkNotNull(invalidWallet.coins)
        assertEquals(0, coins.getCount())
        assertTrue(coins.all.isEmpty())
        val coinsFailure = assertThrows(IllegalStateException::class.java) { coins.refresh() }
        assertEquals("Native wallet snapshot unavailable", coinsFailure.message)

        val history = checkNotNull(invalidWallet.history)
        assertEquals(0, history.getCount())
        assertTrue(history.all.isEmpty())
        val historyFailure =
            assertThrows(IllegalStateException::class.java) {
                history.refreshWithNotes(invalidWallet)
            }
        assertEquals("Native wallet snapshot unavailable", historyFailure.message)
    }

    @Test
    fun managerDaemonClearFailsClosedForManagerRpcAndDnsExports() {
        val manager = checkNotNull(WalletManager.instance)
        manager.setDaemon(null)
        assertNull(manager.getDaemonAddress())
        assertEquals("", manager.daemonUsername)
        assertEquals("", manager.daemonPassword)
        assertEquals(0, manager.getDaemonVersion())
        assertEquals(0L, manager.getBlockchainHeight())
        assertEquals(0L, manager.getBlockchainTargetHeight())
        assertEquals(0L, manager.getNetworkDifficulty())
        assertEquals(0.0, manager.getMiningHashRate(), 0.0)
        assertEquals(0L, manager.getBlockTarget())
        assertFalse(manager.isMining())
        assertFalse(manager.startMining("synthetic", false, true))
        assertFalse(manager.stopMining())
        assertEquals("", manager.resolveOpenAlias("synthetic", false).orEmpty())
    }

    @Test
    fun slowHashValidatesVariantAndInputLengthBounds() {
        val input = byteArrayOf(1, 2, 3, 4)
        assertNull(KeyStoreHelper.slowHash(input, -1))
        assertNull(KeyStoreHelper.slowHash(input, 3))
        val normal = KeyStoreHelper.slowHash(input, 0)
        assertNotNull(normal)
        assertEquals(32, normal!!.size)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), input)
        assertNull(KeyStoreHelper.slowHash(ByteArray(32), 1))
        assertNull(KeyStoreHelper.slowHash(ByteArray(32), 2))
        assertEquals(32, KeyStoreHelper.slowHash(ByteArray(200) { it.toByte() }, 1)?.size)
    }

    @Test
    fun paymentIdHelpersRejectMalformedInputAndRoundtripGeneratedIds() {
        assertFalse(Wallet.isPaymentIdValid(""))
        assertFalse(Wallet.isPaymentIdValid("not-a-payment-id"))
        assertFalse(Wallet.isPaymentIdValid("ab".repeat(31)))
        val generated = Wallet.generatePaymentId()
        assertEquals(16, generated.length)
        assertTrue(Wallet.isPaymentIdValid(generated))
        assertFalse(Wallet.isAddressValid(null, 0))
        assertFalse(Wallet.isAddressValid("not-an-address", 0))
        assertFalse(Wallet.isAddressValid("not-an-address", -1))
        assertTrue(Wallet.getPaymentIdFromAddress("not-an-address", 0).isNullOrEmpty())
    }
}
