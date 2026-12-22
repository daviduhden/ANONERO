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

package dev.uhden.ui.components.qr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.uhden.R

private val defaultEncoder = ZxingQrEncoder()

/**
 * Renders a QR code from [data], based on https://github.com/lightsparkdev/compose-qr-code.
 *
 * @param data The data to encode into a QR code.
 * @param modifier The Compose modifier to apply to the QR code.
 * @param colors The color palette to use for the QR code; defaults to black and white.
 * @param dotShape The shape of individual dots; defaults to square.
 * @param encoder Encoder injected so tests can stub QR encoding.
 * @param overlayContent Optional content overlaid on the center, limited to 25% of the QR size.
 * @param contentDescription Optional generic accessibility label, never the encoded payload.
 */
@Composable
fun QrCodeView(
    data: String,
    modifier: Modifier = Modifier,
    colors: QrCodeColors = QrCodeColors.default(),
    dotShape: DotShape = DotShape.Square,
    encoder: QrEncoder = defaultEncoder,
    overlayContent: (@Composable () -> Unit)? = null,
    contentDescription: String? = null,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        QrCodeView(
            data,
            modifier = Modifier.fillMaxSize(),
            colors = colors,
            dotShape = dotShape,
            encoder = encoder,
            contentDescription = contentDescription,
        )
        if (overlayContent != null) {
            Box(modifier = Modifier.fillMaxSize(fraction = 0.25f)) {
                overlayContent()
            }
        }
    }
}

/**
 * Draws the encoded module matrix. Finder patterns are drawn separately to retain
 * their concentric structure when the other modules use a circular shape.
 */
@Composable
fun QrCodeView(
    data: String,
    modifier: Modifier = Modifier,
    colors: QrCodeColors = QrCodeColors.default(),
    dotShape: DotShape = DotShape.Square,
    encoder: QrEncoder = defaultEncoder,
    contentDescription: String? = null,
) {
    val encodedData = remember(data, encoder) { encoder.encode(data) }
    val describedModifier =
        if (contentDescription != null) {
            modifier.semantics { this.contentDescription = contentDescription }
        } else {
            modifier
        }

    if (encodedData == null) {
        Box(describedModifier.background(colors.background), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.invalid_qr_code), color = colors.foreground)
        }
        return
    }
    Canvas(modifier = describedModifier.background(colors.background)) {
        encodedData.let { matrix ->
            val cellSize = size.width / matrix.width
            for (x in 0 until matrix.width) {
                for (y in 0 until matrix.height) {
                    if (matrix.get(x, y) != 1.toByte() || isFinderCell(x, y, matrix.width)) continue
                    when (dotShape) {
                        DotShape.Square -> {
                            drawRect(
                                color = colors.foreground,
                                topLeft = Offset(x * cellSize, y * cellSize),
                                size = Size(cellSize, cellSize),
                            )
                        }

                        DotShape.Circle -> {
                            drawCircle(
                                color = colors.foreground,
                                center =
                                    Offset(
                                        x * cellSize + cellSize / 2,
                                        y * cellSize + cellSize / 2,
                                    ),
                                radius = cellSize / 2,
                            )
                        }
                    }
                }
            }
            drawFinderSquares(cellSize, colors, dotShape)
        }
    }
}

@Preview(showBackground = true)
@Composable
fun QrCodeViewPreview() {
    QrCodeView(
        "test",
        modifier = Modifier.size(400.dp),
        colors =
            QrCodeColors(
                background = Color.White,
                foreground = Color.Black,
            ),
        dotShape = DotShape.Square,
    )
}
