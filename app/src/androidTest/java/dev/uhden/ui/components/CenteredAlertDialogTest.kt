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

package dev.uhden.ui.components

import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CenteredAlertDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun singleActionIsCentered() {
        compose.setContent {
            MaterialTheme {
                CenteredAlertDialog(
                    onDismissRequest = {},
                    title = { Text("Title") },
                    text = { Text("Message") },
                    confirmButton = { TextButton(onClick = {}) { Text("OK") } },
                )
            }
        }
        val center =
            compose
                .onNode(isDialog())
                .fetchSemanticsNode()
                .boundsInRoot.center.x
        val action = compose.onNode(hasClickAction()).fetchSemanticsNode().boundsInRoot
        assertEquals(center, action.center.x, 1f)
    }

    @Test
    fun compactActionsAreCenteredAsAGroup() {
        checkPair(wide = false)
    }

    @Test
    fun wrappedActionsAreCenteredIndividually() {
        checkPair(wide = true)
    }

    private fun checkPair(wide: Boolean) {
        val width = if (wide) 300.dp else 72.dp
        compose.setContent {
            MaterialTheme {
                CenteredAlertDialog(
                    onDismissRequest = {},
                    title = { Text("Title") },
                    text = { Text("Message") },
                    dismissButton = { TextButton(onClick = {}, modifier = Modifier.width(width)) { Text("A") } },
                    confirmButton = { TextButton(onClick = {}, modifier = Modifier.width(width)) { Text("B") } },
                )
            }
        }
        val center =
            compose
                .onNode(isDialog())
                .fetchSemanticsNode()
                .boundsInRoot.center.x
        val actions = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().map { it.boundsInRoot }
        assertEquals(2, actions.size)
        val (first, second) = actions
        if (wide) {
            assertTrue(first.bottom <= second.top)
            assertEquals(center, first.center.x, 1f)
            assertEquals(center, second.center.x, 1f)
        } else {
            assertEquals(first.center.y, second.center.y, 1f)
            assertEquals(center, (first.center.x + second.center.x) / 2f, 1f)
        }
    }
}
