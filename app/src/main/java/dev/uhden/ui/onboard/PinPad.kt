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

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
import dev.uhden.util.rememberShakeController
import dev.uhden.util.shake

internal const val LEGACY_PIN_MIN = 4
internal const val NEW_PIN_MIN = 5
internal const val PIN_MAX = 12

/** Keep control actions out of the PIN, including when a stale tap follows a clear. */
internal class PinEntry(
    private val minimum: Int,
) {
    private val digits = mutableStateListOf<Int>()
    val size: Int get() = digits.size
    val ready: Boolean get() = size in minimum..PIN_MAX

    fun append(digit: Int) {
        if (digit in 0..9 && size < PIN_MAX) digits.add(digit)
    }

    fun backspace() {
        if (digits.isNotEmpty()) digits.removeAt(digits.lastIndex)
    }

    fun clear() = digits.clear()

    fun capture(other: PinEntry) {
        clear()
        digits.addAll(other.digits)
        other.clear()
    }

    fun matches(other: PinEntry): Boolean =
        ready && other.ready && size == other.size && digits.indices.all { digits[it] == other.digits[it] }

    fun take(): String? {
        if (!ready) return null
        return digits.joinToString(separator = "").also { clear() }
    }
}

private sealed interface PinKey {
    class Digit(
        val value: Int,
    ) : PinKey

    data object Backspace : PinKey

    data object Confirm : PinKey
}

@Composable
internal fun PinPad(
    entry: PinEntry,
    title: String,
    error: String?,
    onConfirm: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    shuffled: Boolean = false,
    inputEnabled: () -> Boolean = { true },
    checking: Boolean = false,
    navigation: (@Composable () -> Unit)? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    val keys =
        remember(shuffled) {
            val ordered = (1..9).toList() + 0
            val digits = if (shuffled) ordered.shuffled() else ordered
            buildList<PinKey> {
                digits.take(9).forEach { add(PinKey.Digit(it)) }
                add(PinKey.Backspace)
                add(PinKey.Digit(digits.last()))
                add(PinKey.Confirm)
            }
        }
    DisposableEffect(entry) { onDispose { entry.clear() } }
    val view = LocalView.current
    val errorShake = rememberShakeController()
    LaunchedEffect(error) { if (error != null) errorShake.shake(view) }
    val count = pluralStringResource(R.plurals.pin_digits_entered, entry.size, entry.size)
    val color = if (error == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error

    val header: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
        ) {
            if (navigation != null) Row(Modifier.fillMaxWidth()) { navigation() }
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Row(
                modifier = Modifier.height(20.dp).semantics { stateDescription = count }.shake(errorShake),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(entry.size) { Box(Modifier.size(12.dp).background(color, CircleShape)) }
            }
            if (error != null) {
                Text(
                    error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                )
            } else if (hint != null) {
                Text(
                    hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            if (checking) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
    Scaffold(modifier = modifier) { padding ->
        BoxWithConstraints(
            modifier = Modifier.padding(padding).fillMaxSize().padding(WalletLayout.gutter),
            contentAlignment = Alignment.Center,
        ) {
            val sideBySide = maxWidth >= 500.dp && maxHeight < 520.dp
            val keyHeight = (maxHeight * 0.1f).coerceIn(WalletLayout.touch, 76.dp)
            val keypad: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
                    repeat(4) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
                            repeat(3) { column ->
                                PinButton(
                                    key = keys[row * 3 + column],
                                    entry = entry,
                                    inputEnabled = inputEnabled,
                                    keyHeight = keyHeight,
                                    modifier = Modifier.weight(1f),
                                    onEdit = onEdit,
                                    onConfirm = onConfirm,
                                )
                            }
                        }
                    }
                }
            }
            if (sideBySide) {
                Row(
                    modifier = Modifier.widthIn(max = WalletLayout.maxWidth).fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(WalletLayout.section),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        header()
                        actions?.invoke()
                    }
                    Box(Modifier.weight(1f)) { keypad() }
                }
            } else {
                Column(
                    modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(WalletLayout.gutter),
                ) {
                    header()
                    keypad()
                    actions?.invoke()
                }
            }
        }
    }
}

@Composable
private fun PinButton(
    key: PinKey,
    entry: PinEntry,
    inputEnabled: () -> Boolean,
    keyHeight: Dp,
    modifier: Modifier,
    onEdit: () -> Unit,
    onConfirm: () -> Unit,
) {
    val button = modifier.heightIn(min = keyHeight)
    if ((key == PinKey.Backspace && entry.size == 0) || (key == PinKey.Confirm && !entry.ready)) {
        Box(button)
        return
    }
    val view = LocalView.current
    val enabled = inputEnabled() && (key !is PinKey.Digit || entry.size < PIN_MAX)
    val colors = MaterialTheme.colorScheme
    val background =
        when {
            !enabled -> colors.surfaceContainerLow
            key == PinKey.Confirm -> colors.primary
            else -> colors.surfaceContainerHigh
        }
    val foreground =
        when {
            !enabled -> colors.onSurfaceVariant
            key == PinKey.Confirm -> colors.onPrimary
            else -> colors.onSurface
        }
    val clear: (() -> Unit)? =
        if (key == PinKey.Backspace) {
            {
                if (inputEnabled()) {
                    entry.clear()
                    onEdit()
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
            }
        } else {
            null
        }
    Box(
        modifier =
            button
                .clip(MaterialTheme.shapes.large)
                .background(background)
                .combinedClickable(
                    enabled = enabled,
                    role = Role.Button,
                    onLongClick = clear,
                    onLongClickLabel = if (clear != null) stringResource(R.string.a11y_clear_pin) else null,
                    onClick = {
                        if (!inputEnabled()) return@combinedClickable
                        when (key) {
                            is PinKey.Digit -> {
                                entry.append(key.value)
                                onEdit()
                            }

                            PinKey.Backspace -> {
                                entry.backspace()
                                onEdit()
                            }

                            PinKey.Confirm -> {
                                if (entry.ready) onConfirm()
                            }
                        }
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    },
                ),
        contentAlignment = Alignment.Center,
    ) {
        when (key) {
            is PinKey.Digit -> {
                Text(
                    text = key.value.toString(),
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = robotoMonoFamily,
                    color = foreground,
                )
            }

            PinKey.Backspace -> {
                Icon(AnonIcons.Backspace, stringResource(R.string.a11y_backspace), tint = foreground)
            }

            PinKey.Confirm -> {
                Icon(Icons.TwoTone.Check, stringResource(R.string.confirm), tint = foreground)
            }
        }
    }
}
