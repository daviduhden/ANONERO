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

package dev.uhden.ui.home

import dev.uhden.R
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyImageActionTest {
    @Test
    fun `unknown key images in a light wallet require a full node before exchange`() {
        assertEquals(KeyImageAction.REQUIRE_FULL_NODE, keyImageAction(unknown = true, lightWallet = true))
        assertEquals(KeyImageAction.EXCHANGE, keyImageAction(unknown = true, lightWallet = false))
        assertEquals(R.string.key_images_require_trusted_daemon, SendError.KEY_IMAGES_REQUIRE_FULL_NODE.messageRes)
        assertEquals(R.string.key_images_require_trusted_daemon, PayToManyError.KEY_IMAGES_REQUIRE_FULL_NODE.messageRes)
    }

    @Test
    fun `known key images continue to the balance check on either backend`() {
        assertEquals(KeyImageAction.CONTINUE, keyImageAction(unknown = false, lightWallet = true))
        assertEquals(KeyImageAction.CONTINUE, keyImageAction(unknown = false, lightWallet = false))
    }
}
