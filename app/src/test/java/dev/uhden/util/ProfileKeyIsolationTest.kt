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

package dev.uhden.util

import dev.uhden.model.node.NodeFields
import dev.uhden.network.PREFS_TRANSPORT_MODE
import dev.uhden.network.TransportConfig
import dev.uhden.testutil.FakeSharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileKeyIsolationTest {
    @Test
    fun `a newly provisioned wallet cannot reuse view key consent or stale nodes`() {
        for (profile in WalletProfile.entries) {
            val other = WalletProfile.entries.single { it != profile }
            val store = FakeSharedPreferences()
            val old = LwsConfig(true, "previous.example.onion", 8443, true)
            WalletProfile.entries.forEach {
                LwsConfig.save(store.prefs, old, it)
                NodeFields.entries.forEach { field -> store.putRaw(nodePreferenceKey(field, it), "previous") }
            }
            WalletProfileStore.resetEndpointConsent(store.prefs, profile, keepOnboardingNode = false)
            assertEquals(false, LwsConfig.loadForSession(store.prefs, profile)?.enabled)
            assertEquals(old, LwsConfig.loadForSession(store.prefs, other))
            NodeFields.entries.forEach {
                assertFalse(store.prefs.contains(nodePreferenceKey(it, profile)))
                assertTrue(store.prefs.contains(nodePreferenceKey(it, other)))
            }
        }
    }

    @Test
    fun `only interactive main onboarding keeps its chosen node and any reset failure stops provisioning`() {
        val store = FakeSharedPreferences(mapOf(PREFS_LWS_ENABLED to "corrupt"))
        val node = nodePreferenceKey(NodeFields.RPC_HOST, WalletProfile.MAIN)
        store.putRaw(node, "chosen.example.onion")
        store.failNextCommit()
        assertThrows(IllegalStateException::class.java) {
            WalletProfileStore.resetEndpointConsent(store.prefs, WalletProfile.MAIN, keepOnboardingNode = true)
        }
        assertEquals("corrupt", store.rawValue(PREFS_LWS_ENABLED))
        assertEquals("chosen.example.onion", store.rawValue(node))
        WalletProfileStore.resetEndpointConsent(store.prefs, WalletProfile.MAIN, keepOnboardingNode = true)
        assertFalse(store.prefs.contains(PREFS_LWS_ENABLED))
        assertEquals("chosen.example.onion", store.rawValue(node))
        assertThrows(IllegalArgumentException::class.java) {
            WalletProfileStore.resetEndpointConsent(store.prefs, WalletProfile.DECOY, keepOnboardingNode = true)
        }
        store.putRaw(PREFS_PIN_HASH, "occupied")
        assertThrows(IllegalStateException::class.java) {
            WalletProfileStore.resetEndpointConsent(store.prefs, WalletProfile.MAIN, keepOnboardingNode = false)
        }
        assertEquals("chosen.example.onion", store.rawValue(node))
    }

    @Test
    fun `decoy provisioning clears stale transport keys while main onboarding keeps its route`() {
        val store = FakeSharedPreferences()
        val mainKeys = TransportConfig.preferenceKeys(WalletProfile.MAIN)
        val decoyKeys = TransportConfig.preferenceKeys(WalletProfile.DECOY)
        mainKeys.forEach { store.putRaw(it, "synthetic-main") }
        decoyKeys.forEach { store.putRaw(it, "synthetic-decoy") }

        WalletProfileStore.resetEndpointConsent(store.prefs, WalletProfile.DECOY, keepOnboardingNode = false)
        decoyKeys.forEach { assertFalse(it, store.prefs.contains(it)) }
        mainKeys.forEach { assertTrue(it, store.prefs.contains(it)) }

        WalletProfileStore.resetEndpointConsent(store.prefs, WalletProfile.MAIN, keepOnboardingNode = true)
        mainKeys.forEach { assertTrue(it, store.prefs.contains(it)) }

        WalletProfileStore.resetEndpointConsent(store.prefs, WalletProfile.MAIN, keepOnboardingNode = false)
        mainKeys.forEach { assertFalse(it, store.prefs.contains(it)) }
    }

    @Test
    fun `decoy configuration requires complete credentials including the passphrase verifier`() {
        val incomplete =
            FakeSharedPreferences(
                mapOf(
                    PREFS_DECOY_CONFIGURED to true,
                    PREFS_DURESS_PIN_HASH to "synthetic-pin-verifier",
                ),
            )
        assertFalse(WalletProfileStore.hasCompleteDecoyCredentials(incomplete.prefs))

        incomplete.putRaw(PREFS_DECOY_PASSPHRASE_HASH, "")
        assertFalse(WalletProfileStore.hasCompleteDecoyCredentials(incomplete.prefs))

        incomplete.putRaw(PREFS_DECOY_PASSPHRASE_HASH, "synthetic-passphrase-verifier")
        assertTrue(WalletProfileStore.hasCompleteDecoyCredentials(incomplete.prefs))

        val unconfigured =
            FakeSharedPreferences(
                mapOf(
                    PREFS_DECOY_CONFIGURED to false,
                    PREFS_DURESS_PIN_HASH to "synthetic-pin-verifier",
                    PREFS_DECOY_PASSPHRASE_HASH to "synthetic-passphrase-verifier",
                ),
            )
        assertFalse(WalletProfileStore.hasCompleteDecoyCredentials(unconfigured.prefs))

        val wrongTypes =
            FakeSharedPreferences(
                mapOf(
                    PREFS_DECOY_CONFIGURED to 1,
                    PREFS_DURESS_PIN_HASH to "synthetic-pin-verifier",
                    PREFS_DECOY_PASSPHRASE_HASH to "synthetic-passphrase-verifier",
                ),
            )
        assertFalse(WalletProfileStore.hasCompleteDecoyCredentials(wrongTypes.prefs))
    }

    @Test
    fun `credential and restore-height keys are profile scoped`() {
        assertEquals(PREFS_PIN_HASH, WalletProfileStore.pinHashKey(WalletProfile.MAIN))
        assertEquals(PREFS_DURESS_PIN_HASH, WalletProfileStore.pinHashKey(WalletProfile.DECOY))
        assertEquals(PREFS_PASSPHRASE_HASH, WalletProfileStore.passphraseHashKey(WalletProfile.MAIN))
        assertEquals(PREFS_DECOY_PASSPHRASE_HASH, WalletProfileStore.passphraseHashKey(WalletProfile.DECOY))
        assertEquals(RESTORE_HEIGHT, WalletProfileStore.restoreHeightKey(WalletProfile.MAIN))
        assertEquals("decoyRestoreHeight", WalletProfileStore.restoreHeightKey(WalletProfile.DECOY))
        assertNotEquals(WalletProfileStore.pinHashKey(WalletProfile.MAIN), WalletProfileStore.pinHashKey(WalletProfile.DECOY))
        assertNotEquals(
            WalletProfileStore.passphraseHashKey(WalletProfile.MAIN),
            WalletProfileStore.passphraseHashKey(WalletProfile.DECOY),
        )
    }

    @Test
    fun `node preference keys are unique and decoy names are explicit`() {
        val mainKeys = mutableSetOf<String>()
        val decoyKeys = mutableSetOf<String>()
        for (field in NodeFields.entries) {
            val main = nodePreferenceKey(field, WalletProfile.MAIN)
            val decoy = nodePreferenceKey(field, WalletProfile.DECOY)
            assertEquals(field.value, main)
            assertTrue(decoy.startsWith("decoy"))
            assertNotEquals(field.toString(), main, decoy)
            assertTrue(mainKeys.add(main))
            assertTrue(decoyKeys.add(decoy))
        }
        assertTrue(mainKeys.intersect(decoyKeys).isEmpty())
        assertEquals("decoyHost", nodePreferenceKey(NodeFields.RPC_HOST, WalletProfile.DECOY))
        assertEquals("decoyPassphrase", nodePreferenceKey(NodeFields.RPC_PASSWORD, WalletProfile.DECOY))
    }

    @Test
    fun `all removable profile keys are disjoint`() {
        fun keys(profile: WalletProfile): Set<String> =
            buildSet {
                addAll(LwsConfig.preferenceKeys(profile))
                addAll(TransportConfig.preferenceKeys(profile))
                NodeFields.entries.forEach { add(nodePreferenceKey(it, profile)) }
                add(WalletProfileStore.pinHashKey(profile))
                add(WalletProfileStore.passphraseHashKey(profile))
                add(WalletProfileStore.restoreHeightKey(profile))
            }

        val main = keys(WalletProfile.MAIN)
        val decoy = keys(WalletProfile.DECOY)
        assertTrue(main.isNotEmpty())
        assertTrue(decoy.isNotEmpty())
        assertTrue("Overlapping keys: ${main.intersect(decoy)}", main.intersect(decoy).isEmpty())
        assertFalse(decoy.contains(PREFS_LWS_ENABLED))
        assertFalse(decoy.contains(PREFS_TRANSPORT_MODE))
        assertTrue(main.containsAll(LwsConfig.preferenceKeys(WalletProfile.MAIN)))
        assertTrue(decoy.containsAll(LwsConfig.preferenceKeys(WalletProfile.DECOY)))
    }

    @Test
    fun `legacy verified pin upgrade is written once and fails closed on commit failure`() {
        val legacyHash = CrazyPassEncoder.encode("1234".toByteArray() + ByteArray(28))
        val store = FakeSharedPreferences(mapOf(PREFS_PIN_HASH to legacyHash))
        assertTrue(WalletProfileStore.upgradeVerifiedPin(store.prefs, WalletProfile.MAIN, "1234"))
        val upgraded = store.prefs.getString(PREFS_PIN_HASH, null)
        assertTrue(!PinHash.isLegacy(upgraded))
        assertTrue(PinHash.matches("1234", upgraded))
        assertTrue(WalletProfileStore.upgradeVerifiedPin(store.prefs, WalletProfile.MAIN, "1234"))

        assertFalse(WalletProfileStore.upgradeVerifiedPin(FakeSharedPreferences().prefs, WalletProfile.MAIN, "1234"))
        assertFalse(
            WalletProfileStore.upgradeVerifiedPin(
                FakeSharedPreferences(mapOf(PREFS_PIN_HASH to 7)).prefs,
                WalletProfile.MAIN,
                "1234",
            ),
        )
        val failing = FakeSharedPreferences(mapOf(PREFS_PIN_HASH to legacyHash))
        failing.failNextCommit()
        assertFalse(WalletProfileStore.upgradeVerifiedPin(failing.prefs, WalletProfile.MAIN, "1234"))
    }

    @Test
    fun `wallet session selection resets to main`() {
        try {
            WalletSession.select(WalletProfile.DECOY)
            assertEquals(WalletProfile.DECOY, WalletSession.profile)
            assertTrue(WalletSession.isDecoy)
            WalletSession.reset()
            assertEquals(WalletProfile.MAIN, WalletSession.profile)
            assertFalse(WalletSession.isDecoy)
        } finally {
            WalletSession.reset()
        }
    }

    @Test
    fun `suspended mutation refuses concurrent entry and releases after cancellation`() =
        runBlocking {
            val outer =
                WalletProfileStore.tryProfileMutationSuspend(onBusy = { error("busy before first lock") }) {
                    assertFalse(
                        WalletProfileStore.tryProfileMutationSuspend(onBusy = { false }) {
                            error("nested mutation must not run")
                        },
                    )
                    true
                }
            assertTrue(outer)
            assertTrue(
                WalletProfileStore.tryProfileMutationSuspend(onBusy = { false }) {
                    true
                },
            )

            val cancellation = CancellationException("synthetic cancellation")
            val thrown =
                runCatching {
                    WalletProfileStore.tryProfileMutationSuspend<Unit>(
                        onBusy = { error("busy while cancellation case starts") },
                    ) {
                        throw cancellation
                    }
                }.exceptionOrNull()
            assertSame(cancellation, thrown)
            assertTrue(
                WalletProfileStore.tryProfileMutationSuspend(onBusy = { false }) {
                    true
                },
            )
        }
}
