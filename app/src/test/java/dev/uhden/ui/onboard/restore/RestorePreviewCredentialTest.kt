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

package dev.uhden.ui.onboard.restore

import dev.uhden.model.Backup
import dev.uhden.model.BackupMeta
import dev.uhden.model.BackupPayload
import dev.uhden.model.NodeBackup
import dev.uhden.model.WalletBackup
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RestorePreviewCredentialTest {
    private val legacy =
        BackupPayload(
            backup =
                Backup(
                    meta = BackupMeta("test", 0L),
                    node = NodeBackup("", false, "", "", 0, ""),
                    wallet = WalletBackup("", 0L, false, false, 1, 1, null, seed = null),
                ),
            version = 1,
        )

    @Test
    fun `legacy restore requires one explicit confirmation per attempt`() {
        val pending = LegacyRestoreConsent(legacy)
        assertFalse(pending.consume(legacy))
        assertFalse(pending.confirm(legacy))
        val approved = LegacyRestoreConsent(legacy)
        assertTrue(approved.confirm(legacy))
        assertFalse(approved.confirm(legacy))
        assertTrue(approved.consume(legacy))
        assertFalse(approved.consume(legacy))
        assertFalse(approved.confirm(legacy))
    }

    @Test
    fun `canceling the dialog or backing out of PIN invalidates the attempt`() {
        val cancelled = LegacyRestoreConsent(legacy)
        cancelled.cancel()
        assertFalse(cancelled.confirm(legacy))
        val back = LegacyRestoreConsent(legacy)
        assertTrue(back.confirm(legacy))
        back.cancel()
        assertFalse(back.consume(legacy))
        assertFalse(LegacyRestoreConsent(legacy).consume(legacy))
    }

    @Test
    fun `equal metadata in another preview cannot share approval`() {
        val missing = LegacyRestoreConsent(legacy)
        assertFalse(missing.confirm(null))
        assertFalse(missing.confirm(legacy))
        val replacement = legacy.copy()
        val pending = LegacyRestoreConsent(legacy)
        assertFalse(pending.confirm(replacement))
        assertFalse(pending.confirm(legacy))
        val approved = LegacyRestoreConsent(legacy)
        assertTrue(approved.confirm(legacy))
        assertFalse(approved.consume(replacement))
        assertFalse(approved.consume(legacy))
    }

    @Test
    fun `authenticated backups cannot enter legacy approval`() {
        for (version in 2..4) {
            val payload = legacy.copy(version = version, pinKeyedCopy = if (version == 4) false else null)
            payload.validateCredentials(authenticated = true)
            assertThrows(IllegalArgumentException::class.java) {
                LegacyRestoreConsent(payload)
            }
        }
    }

    @Test
    fun `back from PIN keeps legacy passphrase and clears v4 seed credential`() {
        assertTrue(pinBackClearsCredential(4))
        assertFalse(pinBackClearsCredential(1))
        assertFalse(pinBackClearsCredential(2))
        assertFalse(pinBackClearsCredential(3))
    }
}
