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

package dev.uhden.services

import dev.uhden.model.Wallet
import dev.uhden.model.node.DaemonInfo
import dev.uhden.ui.home.LockScreenShortCut
import dev.uhden.ui.home.graph.routes.ProcessRoutePayloads
import dev.uhden.util.WalletProfile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercises session and lock flow transitions without opening a native wallet. */
class WalletStateSessionTest {
    @Test
    fun `lock fault rejects unlock profile changes and online state until session reset`() =
        runBlocking {
            val state = WalletState()
            state.resetSession(WalletProfile.MAIN)
            state.recordBackgroundSyncFault()

            state.setOffline(false)
            state.setProfile(WalletProfile.DECOY)

            assertTrue(state.backgroundSync)
            assertTrue(state.backgroundSyncFaulted)
            assertTrue(state.offline)
            assertFalse(state.backgroundSyncRunning)
            assertEquals(WalletProfile.MAIN, state.profile.first())
            assertFalse(state.exitBackgroundSync("", null))
            assertTrue(state.requiresFreshUnlock)
            state.resetSession(WalletProfile.MAIN, preserveLock = true)
            assertTrue(state.backgroundSync)
            assertTrue(state.requiresFreshUnlock)
            state.completeFreshUnlock(WalletProfile.MAIN)
            assertFalse(state.backgroundSync)
            assertFalse(state.requiresFreshUnlock)
            state.resetSession(WalletProfile.MAIN)

            assertFalse(state.backgroundSync)
            assertFalse(state.backgroundSyncFaulted)
        }

    @Test
    fun `connection changes update only the cached daemon and reset discards it`() =
        runBlocking {
            val state = WalletState()
            val connected = Wallet.ConnectionStatus.ConnectionStatus_Connected
            val disconnected = Wallet.ConnectionStatus.ConnectionStatus_Disconnected
            state.updateDaemon(DaemonInfo("node.example", connected, 500L))

            state.setConnectionStatus(disconnected)

            assertEquals(disconnected, state.walletConnectionStatus.first())
            assertEquals(DaemonInfo("node.example", disconnected, 500L), state.daemonInfo.first())
            state.resetSession(WalletProfile.DECOY)
            assertNull(state.daemonInfo.first())
        }

    @Test
    fun `reopening the same profile clears residual sync and queued actions`() =
        runBlocking {
            val state = WalletState()
            state.resetSession(WalletProfile.MAIN)
            state.setOffline(true)
            state.setLoading(true)
            state.setConnectionStatus(dev.uhden.model.Wallet.ConnectionStatus.ConnectionStatus_Connected)
            state.syncUpdate(SyncProgress(0.5f, 100L))
            state.emitUnlockShortcut(LockScreenShortCut.HOME)

            state.resetSession(WalletProfile.MAIN)

            assertFalse(state.offline)
            assertFalse(state.isLoading.first())
            assertFalse(state.isSyncing)
            assertFalse(state.backgroundSync)
            assertFalse(state.backgroundSyncRunning)
            assertNull(state.connectionStatus.first())
            assertNull(state.connectionStatusValue)
            assertNull(state.syncProgress.first())
            // A shortcut queued by the previous session must not reach a new collector.
            assertNull(withTimeoutOrNull(50L) { state.unlockShortcut.first() })
        }

    @Test
    fun `activity request locks before its worker runs and respects completed onboarding cleanup`() =
        runBlocking {
            val state = WalletState()
            state.managedWallet = { null }
            val before = state.lockRequestGeneration
            val worker = state.requestBackgroundSync(this)

            assertTrue(state.backgroundSync)
            assertEquals(before + 1L, state.lockRequestGeneration)
            assertTrue(state.dismissLockWithoutWallet())
            worker.join()
            assertFalse(state.backgroundSync)
            assertFalse(state.requiresFreshUnlock)
        }

    @Test
    fun `lock without a managed wallet clears payloads and latches fresh unlock`() =
        runBlocking {
            val state = WalletState()
            state.managedWallet = { null }
            ProcessRoutePayloads.rememberRestoreUri("content://synthetic/restore")

            val entered = state.enterBackgroundSync()

            assertFalse(entered)
            assertTrue(state.backgroundSync)
            assertTrue(state.requiresFreshUnlock)
            assertTrue(state.offline)
            assertEquals(
                Wallet.ConnectionStatus.ConnectionStatus_Disconnected,
                state.connectionStatus.first(),
            )
            assertNull(ProcessRoutePayloads.restoreUri())

            val generation = state.lockRequestGeneration
            state.resetSession(WalletProfile.MAIN)
            assertTrue(state.backgroundSync)
            assertTrue(state.requiresFreshUnlock)
            assertTrue(state.offline)
            // A lock request during the open invalidates completion for the old epoch.
            assertFalse(state.completeFreshUnlock(WalletProfile.MAIN, generation - 1))
            assertTrue(state.requiresFreshUnlock)
            assertTrue(
                state.completeFreshUnlock(
                    WalletProfile.MAIN,
                    expectedLockEpoch = generation,
                    expectOffline = true,
                ),
            )
            assertFalse(state.backgroundSync)
            assertFalse(state.requiresFreshUnlock)
            assertTrue(state.offline)
            state.resetSession(WalletProfile.MAIN)
        }

    @Test
    fun `lock latch without a configured wallet can be dismissed after cleanup`() =
        runBlocking {
            val state = WalletState()
            state.managedWallet = { null }
            state.enterBackgroundSync()
            assertTrue(state.requiresFreshUnlock)

            assertTrue(state.dismissLockWithoutWallet())
            assertFalse(state.backgroundSync)
            assertFalse(state.requiresFreshUnlock)
            assertTrue(state.offline)
            assertFalse(state.dismissLockWithoutWallet())
            state.resetSession(WalletProfile.MAIN)
        }

    @Test
    fun `completion preserves later fault and offline signer state`() =
        runBlocking {
            val faulted = WalletState()
            faulted.resetSession(WalletProfile.MAIN)
            faulted.recordBackgroundSyncFault()
            assertFalse(
                faulted.completeFreshUnlock(
                    WalletProfile.MAIN,
                    expectedLockEpoch = faulted.lockRequestGeneration,
                    expectOffline = false,
                ),
            )
            assertTrue(faulted.backgroundSync)
            assertTrue(faulted.backgroundSyncFaulted)
            assertTrue(faulted.requiresFreshUnlock)
            assertTrue(faulted.offline)

            val offlineSigner = WalletState()
            offlineSigner.managedWallet = { null }
            offlineSigner.resetSession(WalletProfile.MAIN)
            offlineSigner.enterBackgroundSync()
            val generation = offlineSigner.lockRequestGeneration
            offlineSigner.resetSession(WalletProfile.MAIN, preserveLock = true)
            assertTrue(
                offlineSigner.completeFreshUnlock(
                    WalletProfile.MAIN,
                    expectedLockEpoch = generation,
                    expectOffline = true,
                ),
            )
            assertFalse(offlineSigner.backgroundSync)
            assertFalse(offlineSigner.requiresFreshUnlock)
            assertTrue(offlineSigner.offline)
            offlineSigner.resetSession(WalletProfile.MAIN)

            val laterOffline = WalletState()
            laterOffline.managedWallet = { null }
            laterOffline.resetSession(WalletProfile.MAIN)
            laterOffline.enterBackgroundSync()
            val laterGeneration = laterOffline.lockRequestGeneration
            laterOffline.resetSession(WalletProfile.MAIN, preserveLock = true)
            laterOffline.setOffline(false)
            laterOffline.setOffline(true)
            assertFalse(
                laterOffline.completeFreshUnlock(
                    WalletProfile.MAIN,
                    expectedLockEpoch = laterGeneration,
                    expectOffline = false,
                ),
            )
            assertTrue(laterOffline.backgroundSync)
            assertTrue(laterOffline.requiresFreshUnlock)
            assertTrue(laterOffline.offline)
            laterOffline.resetSession(WalletProfile.MAIN)
        }

    @Test
    fun `switching profiles starts with empty wallet data`() =
        runBlocking {
            val state = WalletState()
            state.resetSession(WalletProfile.MAIN)
            state.setProfile(WalletProfile.DECOY)

            assertEquals(WalletProfile.DECOY, state.profile.first())
            assertEquals(0, state.activeAccount.first())
            assertEquals(emptyList<Any>(), state.transactions.first())
            assertEquals(emptyList<Any>(), state.accounts.first())
            assertEquals(emptyList<Any>(), state.coins.first())
            assertNull(state.balanceInfo.first())
            assertNull(state.unLockedBalance.first())
            assertNull(state.accountOwner.first())
            assertNull(state.daemonInfo.first())
        }
}
