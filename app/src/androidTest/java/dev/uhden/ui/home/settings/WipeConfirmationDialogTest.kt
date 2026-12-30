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

package dev.uhden.ui.home.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.uhden.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exercise only the confirmation surface with a counter in place of a wallet. */
@RunWith(AndroidJUnit4::class)
class WipeConfirmationDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun keyboardDoneCannotSubmitEvenAfterAcknowledgment() {
        var requests = 0
        compose.setContent {
            MaterialTheme {
                WipeConfirmationDialog(viewOnly = false, rejected = false, onCancel = {}, onWipe = { requests++ })
            }
        }
        val wipe = compose.onNodeWithText(context.getString(R.string.wipe))
        wipe.assertIsNotEnabled()
        compose.onNode(isToggleable()).performScrollTo().performClick()
        wipe.assertIsEnabled()
        compose
            .onNode(hasSetTextAction())
            .performScrollTo()
            .performClick()
            .performImeAction()
        compose.runOnIdle { assertEquals(0, requests) }
        wipe.performClick()
        wipe.assertIsNotEnabled()
        compose.runOnIdle { assertEquals(1, requests) }
    }

    @Test
    fun viewOnlyWipeRequiresFreshAcknowledgmentAfterLock() {
        val visible = mutableStateOf(true)
        var requests = 0
        compose.setContent {
            MaterialTheme {
                if (visible.value) {
                    WipeConfirmationDialog(viewOnly = true, rejected = false, onCancel = {}, onWipe = { requests++ })
                }
            }
        }
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        val wipe = compose.onNodeWithText(context.getString(R.string.wipe))
        wipe.assertIsNotEnabled()
        compose.onNode(isToggleable()).performScrollTo().performClick()
        wipe.assertIsEnabled()
        compose.runOnIdle { visible.value = false }
        wipe.assertDoesNotExist()
        compose.runOnIdle { visible.value = true }
        wipe.assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.cancel)).performClick()
        compose.runOnIdle { assertEquals(0, requests) }
    }
}
