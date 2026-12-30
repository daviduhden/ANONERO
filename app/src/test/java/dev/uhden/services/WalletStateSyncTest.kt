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
import dev.uhden.util.WalletProfile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletStateSyncTest {
    @Test
    fun `every native revocation runs despite failures`() {
        for (failure in 0..3) {
            val calls = mutableListOf<Int>()
            val success =
                revokeNetworkAccess(
                    offline = {
                        calls.add(1)
                        check(failure != 1)
                    },
                    pause = {
                        calls.add(2)
                        check(failure != 2)
                    },
                    untrust = {
                        calls.add(3)
                        failure != 3
                    },
                )
            assertEquals(listOf(1, 2, 3), calls)
            assertEquals(failure == 0, success)
        }
    }

    @Test
    fun `invalid heights cannot confirm a full refresh`() {
        assertFalse(validRefreshHeights(0, 0, false))
        assertFalse(validRefreshHeights(0, 10, false))
        assertFalse(validRefreshHeights(11, 10, false))
        assertFalse(validRefreshHeights(-1, 10, true))
        assertTrue(validRefreshHeights(0, 10, true))
        assertTrue(validRefreshHeights(10, 10, false))
    }

    @Test
    fun `rounded progress cannot confirm connection with a block remaining`() =
        runBlocking {
            val state = WalletState()
            state.hasManagedWallet = { true }
            state.syncUpdate(SyncProgress(1f, 1L))
            assertTrue(state.isSyncing)
            assertTrue(checkNotNull(state.syncProgress.first()).progress < 1f)
            assertNull(state.connectionStatusValue)
        }

    @Test
    fun `light wallet scan clears progress on catch-up and invalid heights without granting connectivity`() =
        runBlocking {
            val state = WalletState()
            state.hasManagedWallet = { true }
            assertFalse(state.updateLwsProgress(42L, 100L))
            assertTrue(state.isSyncing)
            assertEquals(58L, state.syncProgress.first()?.left)
            assertTrue(state.updateLwsProgress(100L, 100L))
            assertFalse(state.isSyncing)
            assertNull(state.syncProgress.first())
            assertFalse(state.updateLwsProgress(99_999_999L, 100_000_000L))
            assertEquals(1L, state.syncProgress.first()?.left)
            assertFalse(state.updateLwsProgress(101L, 100L))
            assertFalse(state.isSyncing)
            assertNull(state.syncProgress.first())
            assertFalse(state.updateLwsProgress(0L, 0L))
            assertFalse(state.updateLwsProgress(-1L, 100L))
            assertNull(state.connectionStatus.first())
        }

    @Test
    fun `sync completion clears progress and marks the wallet connected`() =
        runBlocking {
            val state = WalletState()
            state.hasManagedWallet = { true }
            state.syncUpdate(SyncProgress(0.5f, 100L))
            assertTrue(state.isSyncing)
            assertEquals(SyncProgress(0.5f, 100L), state.syncProgress.first())
            assertNull(state.connectionStatus.first())

            state.syncUpdate(SyncProgress(0f, 0L))
            assertFalse(state.isSyncing)
            assertNull(state.syncProgress.first())
            assertEquals(
                Wallet.ConnectionStatus.ConnectionStatus_Connected,
                state.connectionStatus.first(),
            )
        }

    @Test
    fun `sync completion without a managed wallet never marks the session connected`() =
        runBlocking {
            val state = WalletState()
            state.hasManagedWallet = { false }
            state.syncUpdate(SyncProgress(0.5f, 100L))
            state.syncUpdate(SyncProgress(0f, 0L))
            assertFalse(state.isSyncing)
            assertNull(state.syncProgress.first())
            assertNull(state.connectionStatus.first())
        }

    @Test
    fun `clearSyncState drops progress without marking the wallet connected`() =
        runBlocking {
            val state = WalletState()
            state.syncUpdate(SyncProgress(0.25f, 10L))
            state.clearSyncState()
            assertFalse(state.isSyncing)
            assertNull(state.syncProgress.first())
            assertNull(state.connectionStatus.first())
            assertNull(state.connectionStatusValue)
        }

    @Test
    fun `background sync fault is idempotent and ignores profile changes`() =
        runBlocking {
            val state = WalletState()
            state.resetSession(WalletProfile.MAIN)
            state.recordBackgroundSyncFault()
            state.recordBackgroundSyncFault()
            assertTrue(state.backgroundSync)
            assertTrue(state.backgroundSyncFaulted)
            assertTrue(state.offline)
            assertEquals(
                Wallet.ConnectionStatus.ConnectionStatus_Disconnected,
                state.connectionStatus.first(),
            )
            state.setProfile(WalletProfile.DECOY)
            assertEquals(WalletProfile.MAIN, state.profile.first())
            state.setOffline(false)
            assertTrue(state.offline)
            state.resetSession(WalletProfile.MAIN)
            assertFalse(state.backgroundSyncFaulted)
            assertFalse(state.offline)
        }

    @Test
    fun `amount masking state toggles independently`() =
        runBlocking {
            val state = WalletState()
            assertFalse(state.hideAmountsFlow.first())
            state.toggleHideAmounts()
            assertTrue(state.hideAmountsFlow.first())
            state.setHideAmounts(false)
            assertFalse(state.hideAmountsFlow.first())
        }
}
