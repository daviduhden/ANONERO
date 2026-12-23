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

package dev.uhden.ui.onboard

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RestoreOptionsDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun bothActionsAreCenteredAndStackedInTheDialog() {
        compose.setContent {
            MaterialTheme {
                RestoreOptionsDialog(onDismiss = {}, onSeed = {}, onBackup = {})
            }
        }

        val dialog = compose.onNode(isDialog()).fetchSemanticsNode().boundsInRoot
        val actions = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().map { it.boundsInRoot }
        assertEquals(2, actions.size)
        for (action in actions) {
            assertEquals(dialog.center.x, action.center.x, 1f)
        }
        assertEquals(actions.first().width, actions.last().width, 1f)
        assertTrue(actions.first().bottom <= actions.last().top)
    }
}
