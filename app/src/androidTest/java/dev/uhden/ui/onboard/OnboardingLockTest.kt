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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.ui.onboard.restore.LegacyRestoreConfirmation
import dev.uhden.ui.onboard.restore.RestorePreview
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnboardingLockTest {
    @get:Rule
    val compose = createComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun lockedWelcomeDisablesOnboardingActionsAndDismissesRestoreOptions() {
        val locked = mutableStateOf(false)
        compose.setContent {
            MaterialTheme { OnboardingWelcome(locked = locked.value) }
        }
        val primary =
            if (AnonConfig.viewOnly) {
                context.getString(R.string.import_view_keys)
            } else {
                context.getString(R.string.create_wallet)
            }
        if (!AnonConfig.viewOnly) {
            compose.onNodeWithText(context.getString(R.string.restore_wallet)).performClick()
            compose.onNode(isDialog()).assertExists()
        }
        compose.runOnIdle { locked.value = true }
        compose.onNodeWithText(primary).assertIsNotEnabled()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun legacyBackupWarningSeparatesCancelFromConfirmation() {
        val visible = mutableStateOf(true)
        var confirmations = 0
        compose.setContent {
            MaterialTheme {
                if (visible.value) {
                    LegacyRestoreConfirmation(
                        onCancel = { visible.value = false },
                        onConfirm = {
                            confirmations++
                            visible.value = false
                        },
                    )
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.restore_v1_warning)).assertExists()
        compose.onNodeWithText(context.getString(R.string.cancel)).performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(0, confirmations)
            visible.value = true
        }
        compose.onNodeWithText(context.getString(R.string.restore_v1_trust)).performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, confirmations) }
    }

    @Test
    fun lockedRestorePreviewRemovesPassphraseDialog() {
        val locked = mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                RestorePreview(
                    backUpPath = "content://synthetic/backup",
                    locked = locked.value,
                )
            }
        }
        compose.onNode(isDialog()).assertExists()
        compose.runOnIdle { locked.value = true }
        compose.onNode(isDialog()).assertDoesNotExist()
    }
}
