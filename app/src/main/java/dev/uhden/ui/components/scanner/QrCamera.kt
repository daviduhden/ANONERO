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

package dev.uhden.ui.components.scanner

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.ViewGroup
import androidx.activity.compose.LocalActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.PermissionStatus
import com.google.accompanist.permissions.rememberPermissionState
import com.sparrowwallet.hummingbird.URDecoder
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.services.WalletState
import dev.uhden.ui.MainActivity
import org.koin.compose.koinInject
import timber.log.Timber
import java.util.concurrent.Executors

private const val TAG = "QrCamera"

/**
 * Deliver a decoded scan result before dismissing the scanner.
 *
 * Callers can reject callbacks once their scanner is closed, so dismissal must not
 * withhold a result that the active preview already accepted. Dismissal still runs if
 * delivery throws.
 */
internal fun deliverScanResult(
    deliver: () -> Unit,
    dismiss: () -> Unit,
) {
    try {
        deliver()
    } finally {
        dismiss()
    }
}

@Composable
fun QRScannerDialog(
    modifier: Modifier = Modifier,
    show: Boolean,
    onDismiss: () -> Unit,
    onUrRusult: (URDecoder.Result) -> Unit = {},
    onQRCodeScanned: (String) -> Unit,
) {
    if (show) {
        QRScannerDialogContent(
            modifier = modifier,
            onDismiss = onDismiss,
            onUrRusult = onUrRusult,
            onQRCodeScanned = onQRCodeScanned,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QRScannerDialogContent(
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit,
    onUrRusult: (URDecoder.Result) -> Unit,
    onQRCodeScanned: (String) -> Unit,
) {
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    LaunchedEffect(locked) {
        if (locked) onDismiss()
    }
    if (locked) return

    ModalBottomSheet(
        modifier = modifier,
        onDismissRequest = onDismiss,
        containerColor = Color.Transparent,
        sheetState = sheetState,
        scrimColor = MaterialTheme.colorScheme.background,
        contentColor = Color.Transparent,
        contentWindowInsets = {
            WindowInsets(
                left = 0.dp,
                top = 0.dp,
                right = 0.dp,
                bottom = 0.dp,
            )
        },
        shape = MaterialTheme.shapes.large,
        dragHandle = {
            Box(modifier = Modifier.height(0.dp))
        },
        properties =
            ModalBottomSheetProperties(
                shouldDismissOnBackPress = true,
                securePolicy = SecureFlagPolicy.SecureOn,
            ),
    ) {
        Box(Modifier.padding(0.dp)) {
            QRScanner(
                onDismiss = onDismiss,
                onQRCodeScanned = { code ->
                    deliverScanResult(
                        deliver = { onQRCodeScanned.invoke(code) },
                        dismiss = onDismiss,
                    )
                },
                onUrRusult = { result ->
                    deliverScanResult(
                        deliver = { onUrRusult(result) },
                        dismiss = onDismiss,
                    )
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Full-screen CameraX QR scanner with runtime camera permission handling.
 *
 * Runs in a modal bottom sheet from [QRScannerDialog]. The scanner decodes plain QR strings
 * and UR fragments; UR assembly is delegated to [URDecoder] and reported through
 * [onUrRusult] (the historical spelling is kept for source compatibility). The camera
 * executor is created per composition and must be shut down when the scanner is disposed;
 * the preview is unbound on dispose as well.
 */
@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun QRScanner(
    onQRCodeScanned: (String) -> Unit,
    modifier: Modifier = Modifier,
    onUrRusult: (URDecoder.Result) -> Unit = {},
    onDismiss: () -> Unit = {},
) {
    val context = LocalContext.current
    val permissionActivity = LocalActivity.current as? MainActivity
    val cameraPermissionState = rememberPermissionState(permission = Manifest.permission.CAMERA)
    LaunchedEffect(cameraPermissionState.status) {
        permissionActivity?.endPermissionPrompt()
    }
    DisposableEffect(Unit) {
        onDispose { permissionActivity?.endPermissionPrompt() }
    }
    var scanProgress by remember { mutableFloatStateOf(0.0f) }
    var cameraError by remember { mutableStateOf(false) }
    var cameraAttempt by remember { mutableIntStateOf(0) }
    val progressAnimDuration = 800
    val progressAnimation by animateFloatAsState(
        targetValue = scanProgress,
        animationSpec = tween(durationMillis = progressAnimDuration, easing = FastOutSlowInEasing),
    )
    val widthInPx: Float
    val heightInPx: Float
    val view = LocalView.current

    with(LocalDensity.current) {
        widthInPx = 240.dp.toPx()
        heightInPx = 240.dp.toPx()
    }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    Box(
        modifier = modifier.fillMaxSize(),
    ) {
        when (cameraPermissionState.status) {
            is PermissionStatus.Denied -> {
                // A first request and a permanently denied permission can both lack a rationale.
                var requestAttempted by remember { mutableStateOf(false) }
                var settingsUnavailable by remember { mutableStateOf(false) }
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface)
                            .navigationBarsPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        AnonIcons.ScanQrCode,
                        contentDescription = null, // The permission explanation names the action.
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(72.dp),
                    )
                    Text(
                        stringResource(
                            when {
                                settingsUnavailable -> R.string.camera_settings_unavailable
                                requestAttempted -> R.string.camera_permission_required
                                else -> R.string.camera_permission_message
                            },
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                    Button(
                        onClick = {
                            settingsUnavailable = false
                            requestAttempted = true
                            permissionActivity?.beginPermissionPrompt()
                            try {
                                cameraPermissionState.launchPermissionRequest()
                            } catch (_: RuntimeException) {
                                permissionActivity?.endPermissionPrompt()
                            }
                        },
                    ) { Text(stringResource(R.string.allow)) }
                    TextButton(
                        onClick = {
                            val intent =
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                            try {
                                context.startActivity(intent)
                            } catch (_: ActivityNotFoundException) {
                                settingsUnavailable = true
                            } catch (_: SecurityException) {
                                settingsUnavailable = true
                            }
                        },
                    ) { Text(stringResource(R.string.open_app_settings), textAlign = TextAlign.Center) }
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
                }
            }

            PermissionStatus.Granted -> {
                Box {
                    ScannerPreview(
                        retryKey = cameraAttempt,
                        onError = { cameraError = true },
                        onText = onQRCodeScanned,
                        onUr = onUrRusult,
                        onProgress = { progress ->
                            if (progress != scanProgress) {
                                if ((progress * 10).toInt() > (scanProgress * 10).toInt()) {
                                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                }
                                scanProgress = progress
                            }
                        },
                    )
                    Canvas(
                        modifier =
                            Modifier
                                .size(240.dp)
                                .align(Alignment.Center)
                                .onGloballyPositioned { layoutCoordinates ->
                                    canvasSize = layoutCoordinates.size
                                },
                    ) {
                        if (canvasSize != IntSize.Zero) {
                            val offset =
                                Offset(
                                    x = (canvasSize.width - widthInPx) / 2,
                                    y = (canvasSize.height - heightInPx) / 2,
                                )
                            // Draw L-shaped corner markers
                            val cornerLength = widthInPx * 0.32f
                            val strokeWidth = 3.dp.toPx()
                            val cornerPadding = 4.dp.toPx()
                            val cornerRadius = 8.dp.toPx()

                            // Top corner left
                            drawLine(
                                color = Color.White,
                                start =
                                    Offset(
                                        offset.x - cornerPadding,
                                        offset.y - cornerPadding + cornerLength,
                                    ),
                                end =
                                    Offset(
                                        offset.x - cornerPadding,
                                        offset.y - cornerPadding + cornerRadius,
                                    ),
                                strokeWidth = strokeWidth,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = Color.White,
                                start =
                                    Offset(
                                        offset.x - cornerPadding + cornerRadius,
                                        offset.y - cornerPadding,
                                    ),
                                end =
                                    Offset(
                                        offset.x - cornerPadding + cornerLength,
                                        offset.y - cornerPadding,
                                    ),
                                strokeWidth = strokeWidth,
                                cap = StrokeCap.Round,
                            )
                            drawArc(
                                color = Color.White,
                                startAngle = 180f,
                                sweepAngle = 90f,
                                useCenter = false,
                                topLeft =
                                    Offset(
                                        offset.x - cornerPadding,
                                        offset.y - cornerPadding,
                                    ) + Offset(0f, 0f),
                                size = Size(cornerRadius * 2, cornerRadius * 2),
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                            )

                            // Top corner, right
                            drawLine(
                                color = Color.White,
                                start =
                                    Offset(
                                        offset.x + widthInPx + cornerPadding - cornerLength,
                                        offset.y - cornerPadding,
                                    ),
                                end =
                                    Offset(
                                        offset.x + widthInPx + cornerPadding - cornerRadius,
                                        offset.y - cornerPadding,
                                    ),
                                strokeWidth = strokeWidth,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = Color.White,
                                start =
                                    Offset(
                                        offset.x + widthInPx + cornerPadding,
                                        offset.y - cornerPadding + cornerRadius,
                                    ),
                                end =
                                    Offset(
                                        offset.x + widthInPx + cornerPadding,
                                        offset.y - cornerPadding + cornerLength,
                                    ),
                                strokeWidth = strokeWidth,
                                cap = StrokeCap.Round,
                            )
                            drawArc(
                                color = Color.White,
                                startAngle = 270f,
                                sweepAngle = 90f,
                                useCenter = false,
                                topLeft =
                                    Offset(
                                        offset.x + widthInPx + cornerPadding - cornerRadius * 2,
                                        offset.y - cornerPadding,
                                    ),
                                size = Size(cornerRadius * 2, cornerRadius * 2),
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                            )

                            // Bottom corner left
                            drawLine(
                                color = Color.White,
                                start =
                                    Offset(
                                        offset.x - cornerPadding,
                                        offset.y + heightInPx + cornerPadding - cornerLength,
                                    ),
                                end =
                                    Offset(
                                        offset.x - cornerPadding,
                                        offset.y + heightInPx + cornerPadding - cornerRadius,
                                    ),
                                strokeWidth = strokeWidth,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = Color.White,
                                start =
                                    Offset(
                                        offset.x - cornerPadding + cornerRadius,
                                        offset.y + heightInPx + cornerPadding,
                                    ),
                                end =
                                    Offset(
                                        offset.x - cornerPadding + cornerLength,
                                        offset.y + heightInPx + cornerPadding,
                                    ),
                                strokeWidth = strokeWidth,
                                cap = StrokeCap.Round,
                            )
                            drawArc(
                                color = Color.White,
                                startAngle = 90f,
                                sweepAngle = 90f,
                                useCenter = false,
                                topLeft =
                                    Offset(
                                        offset.x - cornerPadding,
                                        offset.y + heightInPx + cornerPadding - cornerRadius * 2,
                                    ),
                                size = Size(cornerRadius * 2, cornerRadius * 2),
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                            )

                            // Bottom corner right
                            drawLine(
                                color = Color.White,
                                start =
                                    Offset(
                                        offset.x + widthInPx + cornerPadding,
                                        offset.y + heightInPx + cornerPadding - cornerLength,
                                    ),
                                end =
                                    Offset(
                                        offset.x + widthInPx + cornerPadding,
                                        offset.y + heightInPx + cornerPadding - cornerRadius,
                                    ),
                                strokeWidth = strokeWidth,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = Color.White,
                                start =
                                    Offset(
                                        offset.x + widthInPx + cornerPadding - cornerLength,
                                        offset.y + heightInPx + cornerPadding,
                                    ),
                                end =
                                    Offset(
                                        offset.x + widthInPx + cornerPadding - cornerRadius,
                                        offset.y + heightInPx + cornerPadding,
                                    ),
                                strokeWidth = strokeWidth,
                                cap = StrokeCap.Round,
                            )
                            drawArc(
                                color = Color.White,
                                startAngle = 0f,
                                sweepAngle = 90f,
                                useCenter = false,
                                topLeft =
                                    Offset(
                                        offset.x + widthInPx + cornerPadding - cornerRadius * 2,
                                        offset.y + heightInPx + cornerPadding - cornerRadius * 2,
                                    ),
                                size = Size(cornerRadius * 2, cornerRadius * 2),
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                            )
                        }
                    }
                    if (scanProgress != 0.0f) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(172.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.Black.copy(alpha = 0.5f))
                                        .align(Alignment.Center),
                            ) {
                                Text(
                                    "${(scanProgress * 100).toInt()}%",
                                    textAlign = TextAlign.Center,
                                    color = Color.White,
                                    modifier =
                                        Modifier
                                            .align(Alignment.Center)
                                            .semantics { liveRegion = LiveRegionMode.Polite },
                                    style =
                                        MaterialTheme.typography.bodyLarge.copy(
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                )
                            }
                            CircularProgressIndicator(
                                strokeWidth = 6.dp,
                                modifier =
                                    Modifier
                                        .padding(24.dp)
                                        .align(Alignment.Center)
                                        .size(180.dp),
                                progress = {
                                    progressAnimation
                                },
                            )
                        }
                    }
                    if (cameraError) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surface),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    stringResource(R.string.camera_unavailable),
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 24.dp),
                                )
                                Spacer(Modifier.height(16.dp))
                                Button(
                                    onClick = {
                                        cameraError = false
                                        cameraAttempt++
                                    },
                                ) {
                                    Text(stringResource(R.string.retry))
                                }
                            }
                        }
                    }
                    Button(
                        modifier =
                            Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = 16.dp),
                        onClick = onDismiss,
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null) // The button text labels the action.
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.close))
                    }
                }
            }
        }
    }
}

@Composable
private fun ScannerPreview(
    retryKey: Int,
    onError: () -> Unit,
    onText: (String) -> Unit,
    onUr: (URDecoder.Result) -> Unit,
    onProgress: (Float) -> Unit,
) {
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    val owner = LocalLifecycleOwner.current
    val deliverError by rememberUpdatedState(onError)
    val deliverText by rememberUpdatedState(onText)
    val deliverUr by rememberUpdatedState(onUr)
    val deliverProgress by rememberUpdatedState(onProgress)
    val scannerLabel = stringResource(R.string.a11y_qr_scanner)
    AndroidView(
        modifier = Modifier.fillMaxSize().semantics { contentDescription = scannerLabel },
        factory = { context ->
            PreviewView(context).also {
                it.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                previewView = it
            }
        },
    )
    val surface = previewView ?: return
    DisposableEffect(surface, owner, retryKey) {
        val main = ContextCompat.getMainExecutor(surface.context)
        val worker = Executors.newSingleThreadExecutor()
        val preview = Preview.Builder().build().also { it.surfaceProvider = surface.surfaceProvider }
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        val decoder = URDecoder()
        var provider: ProcessCameraProvider? = null
        // Disposal, camera binding, and UI delivery all run on the main thread.
        var active = true
        // The single analysis worker exclusively owns the decoder and completion flag.
        var complete = false
        analysis.setAnalyzer(
            worker,
            QrCodeAnalyzerBoofcv { code ->
                if (!complete) {
                    val text = code.text
                    if (text.startsWith("ur:", ignoreCase = true)) {
                        decoder.receivePart(text)
                        val result = decoder.result
                        if (result != null) {
                            complete = true
                            main.execute { if (active) deliverUr(result) }
                        } else {
                            val progress = decoder.estimatedPercentComplete.toFloat()
                            main.execute { if (active) deliverProgress(progress) }
                        }
                    } else {
                        complete = true
                        main.execute { if (active) deliverText(text) }
                    }
                }
            },
        )
        val future = ProcessCameraProvider.getInstance(surface.context)
        future.addListener({
            if (active) {
                try {
                    provider = future.get()
                    provider?.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                } catch (_: Exception) {
                    Timber.tag(TAG).e("Camera preview could not be started")
                    main.execute { if (active) deliverError() }
                }
            }
        }, main)
        onDispose {
            active = false
            try {
                analysis.clearAnalyzer()
                provider?.unbind(preview, analysis)
            } finally {
                worker.shutdown()
            }
        }
    }
}
