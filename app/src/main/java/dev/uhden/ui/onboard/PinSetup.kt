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

package dev.uhden.ui.onboard

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.twotone.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.util.ShakeConfig
import dev.uhden.util.rememberShakeController
import dev.uhden.util.shake
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val BACKSPACE_KEY = -2
const val CONFIRM_KEY = -3
val keys =
    listOf(
        1,
        2,
        3,
        4,
        5,
        6,
        7,
        8,
        9,
        BACKSPACE_KEY,
        0,
        CONFIRM_KEY,
    )

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PinSetup(
    changePin: Boolean = false,
    legacyBackupPin: Boolean = false,
    enterLabel: String? = null,
    onBackPress: (() -> Unit)? = null,
    onNext: (pin: String) -> Unit = {},
) {
    BackHandler(enabled = onBackPress != null) { onBackPress?.invoke() }
    val view = LocalView.current
    val pinEntered = remember { mutableStateListOf<Int>() }
    val currentPin = remember { mutableStateListOf<Int>() }
    val minimumDigits = if (legacyBackupPin) 4 else 5
    var confirming by remember { mutableStateOf(false) }
    var pinNotMatch by remember { mutableStateOf(false) }
    val errorColor: Color by animateColorAsState(
        if (pinNotMatch) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
        label = "error_anim",
    )
    val errorShake = rememberShakeController()
    val context = rememberCoroutineScope()
    val pinDigitsState = pluralStringResource(R.plurals.pin_digits_entered, currentPin.size, currentPin.size)

    Scaffold { paddingValues ->
        Column(
            modifier =
                Modifier
                    .padding(paddingValues)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (onBackPress != null) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.Start,
                ) {
                    IconButton(onClick = { onBackPress.invoke() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.a11y_back),
                        )
                    }
                }
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .weight(.2f),
                horizontalArrangement = Arrangement.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_anon),
                        contentDescription = stringResource(R.string.app_logo, stringResource(R.string.app_name)),
                        modifier =
                            Modifier
                                .size(200.dp),
                    )
                    Spacer(modifier = Modifier.height(32.dp))
                }
                Spacer(modifier = Modifier)
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(modifier = Modifier.padding(top = 24.dp))
                Text(
                    if (confirming) {
                        stringResource(R.string.confirm_pin)
                    } else {
                        enterLabel
                            ?: if (changePin) {
                                stringResource(R.string.enter_new_pin)
                            } else {
                                stringResource(
                                    R.string.enter_pin,
                                )
                            }
                    },
                )
                Spacer(modifier = Modifier.padding(top = 12.dp))
                Row(
                    Modifier
                        .height(24.dp)
                        .semantics { stateDescription = pinDigitsState }
                        .shake(errorShake),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(currentPin.size) {
                        Box(
                            modifier =
                                Modifier
                                    .size(18.dp)
                                    .animateContentSize()
                                    .clip(RoundedCornerShape(50))
                                    .background(errorColor)
                                    .padding(horizontal = 24.dp),
                        ) { }
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (pinNotMatch) {
                    Text(
                        stringResource(R.string.pins_do_not_match),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                } else if (!confirming) {
                    Text(
                        stringResource(R.string.pin_length_hint, minimumDigits),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Box(
                modifier =
                    Modifier
                        .weight(.9f)
                        .wrapContentHeight(),
            ) {
                LazyVerticalGrid(
                    modifier =
                        Modifier
                            .padding(top = 34.dp)
                            .padding(horizontal = 24.dp),
                    columns = GridCells.Fixed(3),
                    verticalArrangement = Arrangement.Top,
                    horizontalArrangement = Arrangement.Center,
                    contentPadding = PaddingValues(8.dp),
                ) {
                    items(keys.size) { index ->
                        val key = keys[index]
                        if (currentPin.size == 0 && key == BACKSPACE_KEY) {
                            return@items
                        }
                        if (currentPin.size < minimumDigits && key == CONFIRM_KEY) {
                            return@items
                        }
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(shape = CircleShape)
                                    .align(Alignment.Center)
                                    .semantics { role = Role.Button }
                                    .combinedClickable(
                                        onClick = {
                                            if (key == BACKSPACE_KEY && currentPin.isNotEmpty()) {
                                                currentPin.removeAt(currentPin.size - 1)
                                            } else if (key == CONFIRM_KEY) {
                                                if (confirming) {
                                                    if (currentPin.joinToString() == pinEntered.joinToString()) {
                                                        onNext.invoke(currentPin.joinToString(separator = ""))
                                                    } else {
                                                        currentPin.clear()
                                                        errorShake.shake(
                                                            ShakeConfig(
                                                                6,
                                                                translateX = 5f,
                                                            ),
                                                        )
                                                        context.launch {
                                                            pinNotMatch = true
                                                            repeat(6) {
                                                                delay(50)
                                                                view.performHapticFeedback(
                                                                    HapticFeedbackConstants.CONTEXT_CLICK,
                                                                )
                                                            }
                                                            delay(100)
                                                            pinNotMatch = false
                                                        }
                                                    }
                                                } else {
                                                    pinEntered.clear()
                                                    pinEntered.addAll(currentPin)
                                                    currentPin.clear()
                                                    confirming = true
                                                }
                                            } else {
                                                if (currentPin.size < 12) {
                                                    currentPin.add(key)
                                                }
                                            }
                                            view.performHapticFeedback(
                                                HapticFeedbackConstants.KEYBOARD_TAP,
                                            )
                                        },
                                        onLongClick = {
                                            if (key == BACKSPACE_KEY) {
                                                currentPin.clear()
                                                view.performHapticFeedback(
                                                    HapticFeedbackConstants.LONG_PRESS,
                                                )
                                            }
                                        },
                                    ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            if (key == -2 || key == -3) {
                                return@items Icon(
                                    imageVector =
                                        if (key == -2) AnonIcons.Backspace else Icons.TwoTone.Check,
                                    tint = MaterialTheme.colorScheme.onBackground,
                                    contentDescription =
                                        stringResource(
                                            if (key == BACKSPACE_KEY) R.string.a11y_backspace else R.string.confirm,
                                        ),
                                    modifier =
                                        Modifier
                                            .size(28.dp),
                                )
                            }
                            Text(
                                text = "$key",
                                style = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.ExtraBold,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, device = "id:pixel_8")
@Composable
private fun SetupNodeComposablePreview() {
    AnonNeroTheme {
        PinSetup()
    }
}
