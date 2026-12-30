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

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestorePreviewCredentialTest {
    @Test
    fun `back from PIN keeps legacy passphrase and clears v4 seed credential`() {
        assertTrue(pinBackClearsCredential(4))
        assertFalse(pinBackClearsCredential(1))
        assertFalse(pinBackClearsCredential(2))
        assertFalse(pinBackClearsCredential(3))
    }
}
