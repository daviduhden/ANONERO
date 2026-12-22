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

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnonConfigCacheTest {
    @Test
    fun `spend cache cleanup matches only the fixed interchange files`() {
        val names =
            listOf(
                AnonConfig.EXPORT_OUTPUT_FILE,
                AnonConfig.IMPORT_OUTPUT_FILE,
                AnonConfig.EXPORT_KEY_IMAGE_FILE,
                AnonConfig.IMPORT_KEY_IMAGE_FILE,
                AnonConfig.EXPORT_UNSIGNED_TX_FILE,
                AnonConfig.IMPORT_UNSIGNED_TX_FILE,
                AnonConfig.EXPORT_SIGNED_TX_FILE,
                AnonConfig.IMPORT_SIGNED_TX_FILE,
            )
        names.forEach { name -> assertTrue(name, AnonConfig.isSpendCacheFile(name)) }
        for (name in listOf("export_wallet_outputs.out.bak", "notes.txt", "export_signed_tx.stx.tmp", "")) {
            assertFalse(name, AnonConfig.isSpendCacheFile(name))
        }
    }
}
