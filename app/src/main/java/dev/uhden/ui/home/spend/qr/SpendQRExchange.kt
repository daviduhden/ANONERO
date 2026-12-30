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

package dev.uhden.ui.home.spend.qr

import android.content.ContentResolver
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.AnonUrRegistryTypes
import dev.uhden.services.WalletAccount
import dev.uhden.services.WalletState
import dev.uhden.ui.components.AnimatedQrCode
import dev.uhden.ui.components.QrAnimation
import dev.uhden.ui.components.walletContentWidth
import dev.uhden.ui.home.spend.QR_MAX_FRAGMENT_LENGTH
import dev.uhden.ui.home.spend.QR_MIN_FRAGMENT_LENGTH
import dev.uhden.ui.home.spend.encodeQrExport
import dev.uhden.ui.home.spend.isRegularNonEmptyExport
import dev.uhden.ui.home.spend.prepareSpendExport
import dev.uhden.ui.home.spend.readQrExport
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.ui.theme.WalletLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import timber.log.Timber
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime

@Serializable
data class SpendQRExchangeParam(
    val exportType: ExportType,
    val title: String,
    val ctaText: String,
)

enum class ExportType {
    OUTPUT,
    IMAGE,
    SIGNED_TX,
    UN_SIGNED_TX,
}

private const val TAG = "SpendQRExchange"

private fun deleteScratchFile(file: File) {
    try {
        Files.deleteIfExists(file.toPath())
    } catch (_: Exception) {
        Timber.tag(TAG).w("Could not delete spend export")
    }
}

/** Cache filenames are reused. An old picker or disposer must not open or delete a new export. */
internal data class ExportFileIdentity(
    val key: Any,
    val size: Long,
    val modified: FileTime,
)

internal fun File.exportIdentity(): ExportFileIdentity? {
    if (!isRegularNonEmptyExport()) return null
    return try {
        val attributes = Files.readAttributes(toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        if (!attributes.isRegularFile || attributes.size() <= 0L) return null
        ExportFileIdentity(attributes.fileKey() ?: return null, attributes.size(), attributes.lastModifiedTime())
    } catch (_: Exception) {
        null
    }
}

/** Stop copying after cancellation, owner changes, early EOF or unexpected file growth. */
internal fun copyCurrentExport(
    input: InputStream,
    output: OutputStream,
    expectedSize: Long,
    current: () -> Boolean,
): Boolean {
    if (expectedSize <= 0L) return false
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    try {
        var remaining = expectedSize
        while (remaining > 0) {
            if (!current()) return false
            val read = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
            if (read <= 0 || !current()) return false
            output.write(buffer, 0, read)
            remaining -= read
        }
        return current() && input.read() == -1 && current()
    } finally {
        buffer.fill(0)
    }
}

internal class SpendQrArtifact(
    val file: File,
    val identity: ExportFileIdentity,
    val owner: WalletAccount,
    val animation: QrAnimation?,
    val encodingFailed: Boolean,
) {
    /** Use the same mutex as construction so a pending cleanup cannot remove a replacement. */
    suspend fun release(walletState: WalletState) {
        walletState.walletNetworkMutex.withLock {
            if (file.exportIdentity() == identity) deleteScratchFile(file)
        }
    }
}

internal fun exportAllowed(
    type: ExportType,
    viewOnly: Boolean,
): Boolean =
    when (type) {
        ExportType.OUTPUT, ExportType.UN_SIGNED_TX -> viewOnly
        ExportType.IMAGE, ExportType.SIGNED_TX -> !viewOnly
    }

class QRExchangeScreenViewModel : ViewModel() {
    internal suspend fun prepareExport(
        exportType: ExportType,
        owner: WalletAccount,
        walletState: WalletState,
        reviewedExportCurrent: (() -> Boolean)?,
    ): SpendQrArtifact? =
        walletState.walletNetworkMutex.withLock {
            val cacheDir = AnonConfig.context?.cacheDir ?: return@withLock null
            val wallet = owner.wallet

            fun isCurrent() =
                walletState.isCurrentAccount(owner) && exportAllowed(exportType, AnonConfig.viewOnly) &&
                    when (exportType) {
                        ExportType.SIGNED_TX, ExportType.UN_SIGNED_TX -> reviewedExportCurrent?.invoke() == true
                        ExportType.IMAGE, ExportType.OUTPUT -> true
                    }
            if (!isCurrent()) return@withLock null
            val filename =
                when (exportType) {
                    ExportType.OUTPUT -> AnonConfig.EXPORT_OUTPUT_FILE
                    ExportType.IMAGE -> AnonConfig.EXPORT_KEY_IMAGE_FILE
                    ExportType.SIGNED_TX -> AnonConfig.EXPORT_SIGNED_TX_FILE
                    ExportType.UN_SIGNED_TX -> AnonConfig.EXPORT_UNSIGNED_TX_FILE
                }
            val file = File(cacheDir, filename)
            var transferred = false
            try {
                val registryType =
                    when (exportType) {
                        ExportType.OUTPUT -> {
                            if (!prepareSpendExport(file) { wallet.exportOutputs(it.absolutePath, true) }) return@withLock null
                            AnonUrRegistryTypes.XMR_OUTPUT
                        }

                        ExportType.IMAGE -> {
                            if (!prepareSpendExport(file) { wallet.exportKeyImages(it.absolutePath, true) }) return@withLock null
                            AnonUrRegistryTypes.XMR_KEY_IMAGE
                        }

                        ExportType.SIGNED_TX -> {
                            AnonUrRegistryTypes.XMR_TX_SIGNED
                        }

                        ExportType.UN_SIGNED_TX -> {
                            AnonUrRegistryTypes.XMR_TX_UNSIGNED
                        }
                    }
                val identity = file.exportIdentity() ?: return@withLock null
                if (!isCurrent()) return@withLock null
                val payload = file.readQrExport()
                val ur = payload?.let { encodeQrExport(registryType, it) }
                val animation =
                    ur?.let {
                        try {
                            QrAnimation(it, QR_MIN_FRAGMENT_LENGTH, QR_MAX_FRAGMENT_LENGTH)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                    }
                if (!isCurrent() || file.exportIdentity() != identity) return@withLock null
                val artifact = SpendQrArtifact(file, identity, owner, animation, payload != null && animation == null)
                transferred = true
                artifact
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Timber.tag(TAG).w("Could not prepare spend export")
                null
            } finally {
                if (!transferred) deleteScratchFile(file)
            }
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QRExchangeScreen(
    params: SpendQRExchangeParam,
    onCtaCalled: () -> Unit,
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
    onNavigateToHome: () -> Unit,
    reviewedExportCurrent: (() -> Boolean)? = null,
) {
    val viewModel = viewModel<QRExchangeScreenViewModel>()
    val walletState = koinInject<WalletState>()
    val accountOwner by walletState.accountOwner.collectAsState()
    val initial = remember(params.exportType) { accountOwner }
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    var prepared by remember(params.exportType) { mutableStateOf<SpendQrArtifact?>(null) }
    var selected by remember(params.exportType) { mutableStateOf<SpendQrArtifact?>(null) }
    var saving by remember(params.exportType) { mutableStateOf(false) }
    var saved by remember(params.exportType) { mutableStateOf(false) }
    var qrEncodingFailed by remember(params.exportType) { mutableStateOf(false) }
    var loading by remember(params.exportType) { mutableStateOf(true) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun current(): Boolean {
        if (initial == null || accountOwner != initial || !walletState.isCurrentAccount(initial) ||
            !exportAllowed(params.exportType, AnonConfig.viewOnly)
        ) {
            return false
        }
        return when (params.exportType) {
            ExportType.UN_SIGNED_TX, ExportType.SIGNED_TX -> reviewedExportCurrent?.invoke() == true
            ExportType.OUTPUT, ExportType.IMAGE -> true
        }
    }

    val artifact = prepared?.takeIf { !locked && it.owner == initial && current() }
    val animation = artifact?.animation?.takeUnless { qrEncodingFailed }
    val ur = animation?.payload
    val busy = saving || selected != null

    LaunchedEffect(params.exportType, locked, accountOwner) {
        prepared = null
        selected = null
        saved = false
        qrEncodingFailed = false
        if (locked || initial == null || !current()) return@LaunchedEffect
        loading = true
        var lease: SpendQrArtifact? = null
        try {
            // Capture ownership on IO so cancellation on return to Main still releases the file.
            withContext(Dispatchers.IO) {
                lease = viewModel.prepareExport(params.exportType, initial, walletState, reviewedExportCurrent)
            }
            if (!current()) return@LaunchedEffect
            prepared = lease
            loading = false
            if (lease != null) awaitCancellation()
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { lease?.release(walletState) }
        }
    }

    fun showSaveResult(success: Boolean) {
        if (current()) {
            Toast.makeText(context, if (success) R.string.file_saved else R.string.could_not_save_file, Toast.LENGTH_SHORT).show()
        }
    }

    // Only the exact artifact that opened the picker can write to its destination.
    val saveExport =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            val export = selected
            selected = null
            if (uri != null) {
                if (export == null || export !== artifact || uri.scheme != ContentResolver.SCHEME_CONTENT ||
                    saving || saved || !current()
                ) {
                    showSaveResult(false)
                } else {
                    saving = true
                    scope.launch {
                        try {
                            val success =
                                try {
                                    withContext(Dispatchers.IO) {
                                        fun valid(): Boolean {
                                            ensureActive()
                                            return current() && prepared === export
                                        }
                                        val input =
                                            walletState.walletNetworkMutex.withLock {
                                                if (!valid() || export.file.exportIdentity() != export.identity) return@withLock null
                                                Files.newInputStream(export.file.toPath(), LinkOption.NOFOLLOW_LINKS)
                                            } ?: return@withContext false
                                        // The external provider must never hold the wallet operation lock.
                                        input.use { source ->
                                            if (!valid() || export.file.exportIdentity() != export.identity) return@use false
                                            context.contentResolver.openOutputStream(uri)?.use { sink ->
                                                copyCurrentExport(source, sink, export.identity.size, ::valid)
                                            } == true && valid()
                                        }
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    Timber.tag(TAG).w("Could not save spend export")
                                    false
                                }
                            if (current() && prepared === export) {
                                saved = success
                                showSaveResult(success)
                                if (success) withContext(Dispatchers.IO) { export.release(walletState) }
                            }
                        } finally {
                            saving = false
                        }
                    }
                }
            }
        }

    if (locked) return
    if (!current()) {
        LaunchedEffect(Unit) { onBackPressed() }
        return
    }
    BackHandler { if (!busy) onBackPressed() }

    ModalBottomSheet(
        sheetState =
            rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
        contentWindowInsets = { WindowInsets(0.dp, 0.dp, 0.dp, 0.dp) },
        shape = MaterialTheme.shapes.large,
        dragHandle = null,
        properties =
            ModalBottomSheetProperties(
                shouldDismissOnBackPress = !busy,
                securePolicy = SecureFlagPolicy.SecureOn,
            ),
        onDismissRequest = { if (!busy) onBackPressed() },
    ) {
        Scaffold(
            modifier = modifier,
            topBar = {
                TopAppBar(
                    title = { Text(params.title) },
                    navigationIcon = {
                        IconButton(onClick = onBackPressed, enabled = !busy) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .walletContentWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(WalletLayout.gutter),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
            ) {
                val instructions =
                    when (params.exportType) {
                        ExportType.OUTPUT -> R.string.exchange_outputs
                        ExportType.IMAGE -> R.string.exchange_images
                        ExportType.UN_SIGNED_TX -> R.string.exchange_unsigned
                        ExportType.SIGNED_TX -> R.string.exchange_signed
                    }
                Text(
                    text = stringResource(instructions),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                when {
                    loading -> {
                        CircularProgressIndicator()
                    }

                    artifact == null -> {
                        Text(
                            stringResource(R.string.could_not_export),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    ur != null -> {
                        AnimatedQrCode(
                            Ur = ur,
                            minFragmentLength = QR_MIN_FRAGMENT_LENGTH,
                            maxFragmentLength = QR_MAX_FRAGMENT_LENGTH,
                            fps = 15,
                            size = 360.dp,
                            prepared = animation,
                            onEncodingFailed = { qrEncodingFailed = true },
                        )
                    }

                    else -> {
                        Text(
                            stringResource(
                                if (qrEncodingFailed ||
                                    artifact.encodingFailed
                                ) {
                                    R.string.exchange_encoding_failed
                                } else {
                                    R.string.qr_export_too_large
                                },
                            ),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                if (artifact != null) {
                    Text(
                        stringResource(R.string.exchange_file_warning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (saved) {
                        Text(
                            stringResource(R.string.file_saved),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    } else {
                        TextButton(
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = WalletLayout.touch),
                            onClick = {
                                if (selected == null && !saving && !saved && prepared === artifact && current()) {
                                    selected = artifact
                                    try {
                                        artifact.file.let { saveExport.launch(it.name) }
                                    } catch (_: RuntimeException) {
                                        selected = null
                                        showSaveResult(false)
                                    }
                                }
                            },
                        ) {
                            Text(stringResource(if (saving) R.string.exchange_saving else R.string.export_as_file))
                        }
                    }
                    if (params.ctaText.isNotBlank()) {
                        val canContinue =
                            ur != null || (
                                saved && (
                                    params.exportType == ExportType.SIGNED_TX || params.exportType == ExportType.UN_SIGNED_TX
                                )
                            )
                        AnonOutlineButton(
                            enabled = !busy && canContinue,
                            onClick = {
                                if (current() && !saving && selected == null && canContinue) {
                                    if (params.exportType == ExportType.SIGNED_TX) onNavigateToHome() else onCtaCalled()
                                }
                            },
                        ) {
                            Text(params.ctaText)
                        }
                    }
                }
            }
        }
    }
}
