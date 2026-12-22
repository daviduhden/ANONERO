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
