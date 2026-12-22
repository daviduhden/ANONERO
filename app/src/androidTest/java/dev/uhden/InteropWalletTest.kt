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

package dev.uhden

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.uhden.model.NeroKeyPayload
import dev.uhden.model.NeroKeyPayloadCodec
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class InteropWalletTest {
    @Test
    fun disposableWalletExportsAValidNeroKeyPayload() {
        // NERO builds cannot provision a spend wallet; keep this disposable ANON fixture
        // from touching the view-only flavor contract. Exercise the payload codec in NERO.
        if (AnonConfig.viewOnly) {
            val payload =
                NeroKeyPayload(
                    primaryAddress = "4" + "A".repeat(94),
                    privateViewKey = "ab".repeat(32),
                    restoreHeight = 123_456L,
                    version = 1,
                )
            assertTrue(NeroKeyPayloadCodec.validate(payload))
            val encoded = NeroKeyPayloadCodec.encode(payload)
            val decoded = NeroKeyPayloadCodec.decode(encoded)
            assertEquals(payload.primaryAddress, decoded?.primaryAddress)
            assertEquals(payload.privateViewKey, decoded?.privateViewKey)
            assertEquals(payload.restoreHeight, decoded?.restoreHeight)
            assertFalse(encoded.contains("spend", ignoreCase = true))
            return
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "interop-wallet-${UUID.randomUUID()}")
        val walletFile = File(directory, "fixture")
        val manager = checkNotNull(WalletManager.instance)
        manager.init()
        var fullWallet: Wallet? = null
        var viewOnlyWallet: Wallet? = null
        try {
            assertTrue(directory.mkdirs() || directory.isDirectory)
            // Runtime-generated random throwaway credentials; no committed wallet or funds.
            val password = UUID.randomUUID().toString()
            fullWallet =
                manager.createWalletUnmanaged(
                    aFile = walletFile,
                    password = password,
                    passphrase = "",
                    language = "English",
                    height = 123_456L,
                )
            assertTrue(fullWallet.status.isOk)
            assertEquals(123_456L, fullWallet.getRestoreHeight())
            assertTrue(Wallet.getMaximumAllowedAmount() > 0L)
            val payload = NeroKeyPayload.fromWallet(fullWallet)
            assertEquals(1, payload.version)
            assertTrue(NeroKeyPayloadCodec.validate(payload))
            assertTrue(payload.primaryAddress.isNotBlank())
            assertTrue(payload.privateViewKey.length == 64)
            assertEquals(123_456L, payload.restoreHeight)

            val encoded = NeroKeyPayloadCodec.encode(payload)
            val decoded = NeroKeyPayloadCodec.decode(encoded)
            assertTrue(decoded?.primaryAddress == payload.primaryAddress)
            assertTrue(decoded?.privateViewKey == payload.privateViewKey)
            assertFalse(encoded.contains("spend", ignoreCase = true))

            val network = AnonConfig.getNetworkType().value
            assertTrue(Wallet.isAddressValid(payload.primaryAddress, network))
            assertFalse(Wallet.isAddressValid(payload.primaryAddress, (network + 1) % 3))

            // Synthetic ANON -> NERO handoff: restore only the exported view material.
            viewOnlyWallet =
                manager.createWalletWithKeysUnmanaged(
                    aFile = File(directory, "view-only-fixture"),
                    password = UUID.randomUUID().toString(),
                    language = "English",
                    restoreHeight = payload.restoreHeight,
                    addressString = payload.primaryAddress,
                    viewKeyString = payload.privateViewKey,
                    spendKeyString = "",
                )
            assertTrue(viewOnlyWallet.status.isOk)
            assertTrue(viewOnlyWallet.isWatchOnly())
            assertEquals(payload.primaryAddress, viewOnlyWallet.getAddress(0))
            assertEquals(payload.privateViewKey, viewOnlyWallet.getSecretViewKey())
            assertEquals(payload.restoreHeight, viewOnlyWallet.getRestoreHeight())
        } finally {
            viewOnlyWallet?.let { wallet ->
                assertTrue(manager.closeUnmanaged(wallet))
            }
            fullWallet?.let { wallet ->
                assertTrue(manager.closeUnmanaged(wallet))
            }
            directory.deleteRecursively()
        }
    }
}
