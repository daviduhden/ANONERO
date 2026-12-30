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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.google.zxing.qrcode.encoder.ByteMatrix
import dev.uhden.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val defaultEncoder = ZxingQrEncoder()

/**
 * Renders a QR code based on https://github.com/lightsparkdev/compose-qr-code.
 * Discard the previous matrix immediately when the request changes. [contentDescription]
 * describes the control, never the address, keys or other contents.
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
    var matrix by remember(data, encoder) { mutableStateOf<ByteMatrix?>(null) }
    var loading by remember(data, encoder) { mutableStateOf(true) }
    LaunchedEffect(data, encoder) {
        matrix =
            try {
                withContext(Dispatchers.Default) { encoder.encode(data) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        loading = false
    }
    val encoded = matrix
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (loading) {
            CircularProgressIndicator()
        } else if (encoded == null) {
            Text(stringResource(R.string.invalid_qr_code))
        } else {
            QrMatrixView(
                matrix = encoded,
                modifier = Modifier.fillMaxSize(),
                colors = colors,
                dotShape = dotShape,
                contentDescription = contentDescription,
            )
            if (overlayContent != null) {
                Box(modifier = Modifier.fillMaxSize(fraction = 0.25f)) { overlayContent() }
            }
        }
    }
}

/** Static and animated codes share the same quiet zone and square module rendering. */
@Composable
internal fun QrMatrixView(
    matrix: ByteMatrix,
    modifier: Modifier = Modifier,
    colors: QrCodeColors = QrCodeColors.default(),
    dotShape: DotShape = DotShape.Square,
    contentDescription: String? = null,
    onEncodingFailed: () -> Unit = {},
) {
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val geometry = qrGeometry(constraints.maxWidth, constraints.maxHeight, matrix.width)
        if (geometry == null || matrix.width != matrix.height) {
            LaunchedEffect(matrix) { onEncodingFailed() }
            Text(stringResource(R.string.invalid_qr_code))
            return@BoxWithConstraints
        }
        val canvas = Modifier.fillMaxSize().background(colors.background)
        Canvas(
            modifier =
                if (contentDescription == null) {
                    canvas
                } else {
                    canvas.semantics {
                        this.contentDescription = contentDescription
                    }
                },
        ) {
            val cellSize = geometry.cell.toFloat()
            val side = matrix.width * cellSize
            inset(
                left = geometry.left.toFloat(),
                top = geometry.top.toFloat(),
                right = size.width - geometry.left - side,
                bottom = size.height - geometry.top - side,
            ) {
                for (y in 0 until matrix.height) {
                    for (x in 0 until matrix.width) {
                        if (matrix.get(x, y).toInt() != 1) continue
                        when (dotShape) {
                            DotShape.Square -> {
                                drawRect(
                                    color = colors.foreground,
                                    topLeft = Offset(x * cellSize, y * cellSize),
                                    size = Size(cellSize, cellSize),
                                )
                            }

                            DotShape.Circle -> {
                                if (!isFinderCell(x, y, matrix.width)) {
                                    drawCircle(
                                        color = colors.foreground,
                                        center = Offset((x + 0.5f) * cellSize, (y + 0.5f) * cellSize),
                                        radius = cellSize / 2,
                                    )
                                }
                            }
                        }
                    }
                }
                if (dotShape == DotShape.Circle) drawFinderSquares(cellSize, colors, dotShape)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun QrCodeViewPreview() {
    QrCodeView("test", modifier = Modifier.size(300.dp))
}
