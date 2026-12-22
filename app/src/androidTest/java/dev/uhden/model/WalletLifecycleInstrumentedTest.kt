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

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.uhden.AnonConfig
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WalletLifecycleInstrumentedTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = checkNotNull(WalletManager.instance).also { it.init() }

    private fun fixtureDirectory(label: String): File =
        File(context.cacheDir, "$label-${UUID.randomUUID()}").also {
            assertTrue(it.mkdirs() || it.isDirectory)
        }

    private fun expectFailedOpen(
        path: String,
        password: String,
    ) {
        var opened: Wallet? = null
        try {
            opened = runCatching { manager.openWalletUnmanaged(path, password) }.getOrNull()
            if (opened != null) {
                assertFalse("Failed open must not report a usable wallet", opened.status.isOk)
            }
        } finally {
            opened?.let { assertTrue(manager.closeUnmanaged(it)) }
        }
        assertFalse(manager.hasUnmanagedWalletAt(path))
    }

    @Test
    fun invalidRestoreHeightIsRejectedBeforeCreatingWalletFiles() {
        val directory = fixtureDirectory("wallet-negative-height")
        try {
            val file = File(directory, "wallet")
            assertThrows(IllegalArgumentException::class.java) {
                manager.createWalletUnmanaged(
                    aFile = file,
                    password = UUID.randomUUID().toString(),
                    passphrase = "",
                    language = "English",
                    height = -1L,
                )
            }
            assertFalse(file.exists())
            assertFalse(File(file.path + ".keys").exists())
            assertFalse(manager.hasUnmanagedWalletAt(file.path))
            assertFalse(manager.hasUnmanagedWalletIn(directory))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun missingWalletOpenFailsClosedWithoutRetainingOwnership() {
        val directory = fixtureDirectory("wallet-missing-open")
        try {
            val missing = File(directory, "missing")
            expectFailedOpen(missing.path, UUID.randomUUID().toString())
            assertFalse(manager.hasUnmanagedWalletAt(missing.path))
            assertFalse(manager.hasUnmanagedWalletIn(directory))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun invalidSyntheticKeysNeverLeaveARetainedWallet() {
        val directory = fixtureDirectory("wallet-invalid-keys")
        var opened: Wallet? = null
        try {
            val file = File(directory, "keys")
            try {
                opened =
                    manager.createWalletWithKeysUnmanaged(
                        aFile = file,
                        password = UUID.randomUUID().toString(),
                        language = "English",
                        restoreHeight = 0L,
                        addressString = "not-a-monero-address",
                        viewKeyString = "ab".repeat(32),
                        spendKeyString = "",
                    )
                assertFalse("Invalid synthetic keys must not create a usable wallet", opened.status.isOk)
            } catch (_: IllegalStateException) {
                // The wallet manager returns its fixed acquisition failure.
            } finally {
                opened?.let { assertTrue(manager.closeUnmanaged(it)) }
                opened = null
            }
            assertFalse(manager.hasUnmanagedWalletAt(file.path))
            assertFalse(manager.hasUnmanagedWalletIn(directory))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun managedCreateRespectsFlavorAndReleasesTheSlotOnFailureOrClose() {
        val directory = fixtureDirectory("wallet-managed-create")
        var created: Wallet? = null
        try {
            val file = File(directory, "managed")
            val password = UUID.randomUUID().toString()
            if (AnonConfig.viewOnly) {
                assertThrows(WalletConfigurationFailure::class.java) {
                    manager.createWallet(
                        aFile = file,
                        password = password,
                        passphrase = "",
                        language = "English",
                        height = 0L,
                    )
                }
                assertTrue(manager.isManagedWalletIdle())
                assertFalse(manager.hasUnmanagedWalletAt(file.path))
            } else {
                created =
                    manager.createWallet(
                        aFile = file,
                        password = password,
                        passphrase = "",
                        language = "English",
                        height = 0L,
                    )
                assertTrue(created.status.isOk)
                assertFalse(created.isWatchOnly())
                assertTrue(created.getRestoreHeight() > 0L)
                assertEquals(created, manager.wallet)
                assertEquals(created, manager.managedWalletAt(file))
                val closed = created
                assertTrue(manager.close(closed))
                created = null
                assertTrue(manager.isManagedWalletIdle())
                assertFalse(closed.status.isOk)
            }
        } finally {
            created?.let { wallet ->
                try {
                    manager.close(wallet)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Best-effort cleanup of a test wallet.
                }
            }
            assertTrue(manager.isManagedWalletIdle())
            directory.deleteRecursively()
        }
    }

    @Test
    fun disposableFullWalletSurvivesCloseAndRejectsWrongPasswordAndDuplicateOpen() {
        if (AnonConfig.viewOnly) {
            // Shared open-failure and managed-rejection cases cover NERO without provisioning spend wallets.
            assertTrue(AnonConfig.viewOnly)
            return
        }
        val directory = fixtureDirectory("wallet-lifecycle")
        var created: Wallet? = null
        var reopened: Wallet? = null
        try {
            val file = File(directory, "fixture")
            val password = UUID.randomUUID().toString()
            created =
                manager.createWalletUnmanaged(
                    aFile = file,
                    password = password,
                    passphrase = "",
                    language = "English",
                    height = 123_456L,
                )
            assertTrue(created.status.isOk)
            val address = created.getAddress(0)
            val viewKey = created.getSecretViewKey()
            assertEquals(123_456L, created.getRestoreHeight())
            assertTrue(created.store())
            val closed = created
            assertTrue(manager.closeUnmanaged(closed))
            created = null
            assertThrows(IllegalStateException::class.java) { manager.closeUnmanaged(closed) }
            assertFalse(closed.status.isOk)
            assertThrows(IllegalStateException::class.java) { closed.getAddress(0) }
            assertFalse(closed.store())

            expectFailedOpen(file.path, "wrong-${UUID.randomUUID()}")
            assertFalse(manager.hasUnmanagedWalletAt(file.path))

            reopened = manager.openWalletUnmanaged(file.path, password)
            assertTrue(reopened.status.isOk)
            assertEquals(address, reopened.getAddress(0))
            assertEquals(viewKey, reopened.getSecretViewKey())
            assertEquals(123_456L, reopened.getRestoreHeight())
            assertFalse(reopened.isWatchOnly())
            assertTrue(reopened.store())
            val history = checkNotNull(reopened.history)
            val coins = checkNotNull(reopened.coins)
            assertTrue(history.all.isEmpty())
            assertTrue(coins.all.isEmpty())

            val duplicateFailure =
                assertThrows(IllegalStateException::class.java) {
                    manager.openWalletUnmanaged(file.path, password)
                }
            assertNotNull(duplicateFailure.message)
            assertTrue(manager.hasUnmanagedWalletAt(file.path))
            assertEquals(address, reopened.getAddress(0))

            val closedAgain = reopened
            assertTrue(manager.closeUnmanaged(closedAgain))
            reopened = null
            assertThrows(IllegalStateException::class.java) {
                manager.closeUnmanaged(closedAgain)
            }
            assertTrue(history.all.isEmpty())
            assertTrue(coins.all.isEmpty())
            assertEquals(0, history.getCount())
            assertEquals(0, coins.getCount())
            assertThrows(IllegalStateException::class.java) {
                history.refreshWithNotes(closedAgain)
            }
            assertThrows(IllegalStateException::class.java) { coins.refresh() }
        } finally {
            for (wallet in listOfNotNull(created, reopened)) {
                try {
                    manager.closeUnmanaged(wallet)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Best-effort cleanup of a test wallet.
                }
            }
            directory.deleteRecursively()
        }
    }
}
