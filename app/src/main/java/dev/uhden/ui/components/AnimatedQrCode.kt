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

package dev.uhden.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.qrcode.encoder.ByteMatrix
import com.sparrowwallet.hummingbird.UR
import com.sparrowwallet.hummingbird.UREncoder
import dev.uhden.R
import dev.uhden.ui.components.qr.QrMatrixView
import dev.uhden.ui.components.qr.ZxingQrEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Prepare the first matrix alongside the export, before presenting any frame to the user. */
class QrAnimation internal constructor(
    internal val payload: UR,
    internal val minimum: Int,
    internal val maximum: Int,
) {
    private val fragments = UREncoder(payload, maximum, minimum, 0)
    private val encoder = ZxingQrEncoder()
    internal val firstFrame = nextFrame()

    @Synchronized
    internal fun nextFrame(): ByteMatrix = checkNotNull(encoder.encode(fragments.nextPart().toString()))
}

/**
 * Present successive UR fragments only while the screen is active. Each wallet export
 * supplies a precomputed first frame from the same payload. Keep the startup delay so a
 * replacement code never flashes the preceding transfer's matrix.
 */
@Composable
fun AnimatedQrCode(
    modifier: Modifier = Modifier,
    Ur: UR,
    minFragmentLength: Int = 10,
    maxFragmentLength: Int = 60,
    fps: Int = 10,
    size: Dp = 300.dp,
    prepared: QrAnimation? = null,
    onEncodingFailed: () -> Unit = {},
) {
    require(fps in 1..1000)
    val frameDelayMillis = 1000L / fps
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow
        .collectAsState()
    val active = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    var frame by remember(Ur, prepared, minFragmentLength, maxFragmentLength, fps, active) { mutableStateOf<ByteMatrix?>(null) }
    var encodingFailed by remember(Ur, prepared, minFragmentLength, maxFragmentLength, fps) { mutableStateOf(false) }
    val deliverEncodingFailure by rememberUpdatedState(onEncodingFailed)

    LaunchedEffect(Ur, prepared, minFragmentLength, maxFragmentLength, fps, active) {
        if (!active) return@LaunchedEffect
        delay(100)
        encodingFailed = false
        try {
            val animation = prepared ?: QrAnimation(Ur, minFragmentLength, maxFragmentLength)
            check(animation.payload === Ur && animation.minimum == minFragmentLength && animation.maximum == maxFragmentLength)
            frame = animation.firstFrame
            while (true) {
                delay(frameDelayMillis)
                frame = withContext(Dispatchers.Default) { animation.nextFrame() }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            frame = null
            encodingFailed = true
            deliverEncodingFailure()
        }
    }

    val current = frame
    Box(
        modifier = modifier.widthIn(max = size).fillMaxWidth().aspectRatio(1f),
        contentAlignment = Alignment.Center,
    ) {
        if (encodingFailed) {
            Text(
                text = stringResource(R.string.could_not_export),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
        } else if (current != null) {
            QrMatrixView(
                matrix = current,
                contentDescription = stringResource(R.string.a11y_qr_code),
                modifier = Modifier.fillMaxSize(),
                onEncodingFailed = deliverEncodingFailure,
            )
        } else {
            CircularProgressIndicator()
        }
    }
}
