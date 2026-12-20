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

package io.anonero.ui.home.spend.qr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sparrowwallet.hummingbird.ResultType
import com.sparrowwallet.hummingbird.URDecoder
import io.anonero.AnonConfig
import io.anonero.R
import io.anonero.model.AnonUrRegistryTypes
import io.anonero.model.Wallet
import io.anonero.model.WalletManager
import io.anonero.services.WalletState
import io.anonero.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import timber.log.Timber
import java.io.File

private const val TAG = "QRScanner"

enum class ImportEvents {
    IMPORT_OUTPUTS,
    IMPORT_KEY_IMAGES,
    IMPORT_UNSIGNED_TX,
}

// A second scan must never replace a file while wallet2 is reading it.
private val importMutex = Mutex()

internal fun persistImportedData(
    status: String?,
    current: () -> Boolean,
    store: () -> Boolean,
): Boolean = status.equals("imported", ignoreCase = true) && current() && store() && current()

private suspend fun processUrCode(
    result: URDecoder.Result,
    wallet: Wallet,
    walletState: WalletState,
    current: () -> Boolean,
): Result<ImportEvents> =
    withContext(Dispatchers.IO) {
        fun failure(message: Int) = Result.failure<ImportEvents>(Exception(AnonConfig.context?.getString(message)))
        if (!importMutex.tryLock()) return@withContext failure(R.string.wallet_operation_failed)
        var error = R.string.invalid_qr_code
        try {
            val ur = result.ur
            if (result.type != ResultType.SUCCESS || ur == null) return@withContext failure(error)
            val type = AnonUrRegistryTypes.fromUrTag(ur) ?: return@withContext failure(error)
            val filename =
                when (type) {
                    AnonUrRegistryTypes.XMR_TX_SIGNED -> {
                        return@withContext failure(R.string.signed_broadcast_unavailable)
                    }

                    AnonUrRegistryTypes.XMR_TX_UNSIGNED -> {
                        error = R.string.import_unsigned_failed
                        if (AnonConfig.viewOnly) return@withContext failure(error)
                        AnonConfig.IMPORT_UNSIGNED_TX_FILE
                    }

                    AnonUrRegistryTypes.XMR_OUTPUT -> {
                        error = R.string.import_outputs_failed
                        AnonConfig.IMPORT_OUTPUT_FILE
                    }

                    AnonUrRegistryTypes.XMR_KEY_IMAGE -> {
                        error = R.string.import_key_images_failed
                        AnonConfig.IMPORT_KEY_IMAGE_FILE
                    }
                }
            check(current())
            val file = File(checkNotNull(AnonConfig.context).cacheDir, filename)
            val event =
                try {
                    val bytes = ur.toBytes()
                    check(bytes.isNotEmpty())
                    file.writeBytes(bytes)
                    ensureActive()
                    check(current())
                    when (type) {
                        AnonUrRegistryTypes.XMR_OUTPUT -> {
                            check(persistImportedData(wallet.importOutputs(file.path), current) { wallet.store() })
                            ImportEvents.IMPORT_OUTPUTS
                        }

                        AnonUrRegistryTypes.XMR_KEY_IMAGE -> {
                            // wallet2 may check spent status with the daemon during import.
                            check(!walletState.offline && walletState.isTransportApplied(wallet))
                            check(persistImportedData(wallet.importKeyImages(file.path), current) { wallet.store() })
                            ImportEvents.IMPORT_KEY_IMAGES
                        }

                        AnonUrRegistryTypes.XMR_TX_UNSIGNED -> {
                            checkNotNull(wallet.loadUnsignedTransaction(file.path))
                            ImportEvents.IMPORT_UNSIGNED_TX
                        }

                        AnonUrRegistryTypes.XMR_TX_SIGNED -> {
                            return@withContext failure(R.string.signed_broadcast_unavailable)
                        }
                    }
                } catch (failure: Throwable) {
                    try {
                        check(file.delete() || !file.exists())
                    } catch (cleanup: Exception) {
                        failure.addSuppressed(cleanup)
                    }
                    throw failure
                }
            check(file.delete() || !file.exists())
            check(current())
            Result.success(event)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Timber.tag(TAG).w("QR import failed")
            failure(error)
        } finally {
            importMutex.unlock()
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun URQRScanner(
    showScanner: Boolean = false,
    onQRCodeScanned: (String) -> Unit,
    onURResult: (Result<ImportEvents>) -> Unit,
    onDismiss: () -> Unit = {},
) {
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val wallet = remember { WalletManager.instance?.wallet }
    val profile = remember { WalletSession.profile }

    fun current() =
        wallet != null && wallet === WalletManager.instance?.wallet && profile == WalletSession.profile &&
            !walletState.backgroundSync && !walletState.backgroundSyncRunning
    if (locked || wallet == null || !current()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    var detectedUR by remember { mutableStateOf<String?>(null) }
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )

    LaunchedEffect(showScanner) {
        if (showScanner) {
            sheetState.show()
        } else {
            sheetState.hide()
        }
    }
    if (showScanner) {
        ModalBottomSheet(
            scrimColor = MaterialTheme.colorScheme.background,
            contentColor = Color.Transparent,
            sheetState = sheetState,
            contentWindowInsets = {
                WindowInsets(
                    left = 0.dp,
                    top = 0.dp,
                    right = 0.dp,
                    bottom = 0.dp,
                )
            },
            properties =
                ModalBottomSheetProperties(
                    shouldDismissOnBackPress = !importing,
                ),
            shape = MaterialTheme.shapes.large,
            dragHandle = {
                Box(modifier = Modifier.height(0.dp))
            },
            onDismissRequest = {
                if (!importing) onDismiss()
            },
        ) {
            if (!importing) {
                io.anonero.ui.components.scanner.QRScanner(
                    onDismiss = { if (!importing) onDismiss() },
                    onQRCodeScanned = {
                        if (!importing && current()) onQRCodeScanned(it)
                    },
                    onUrRusult = { decoded ->
                        if (!importing && current()) {
                            importing = true
                            detectedUR = decoded.ur?.type
                            scope.launch {
                                try {
                                    val result = processUrCode(decoded, wallet, walletState, ::current)
                                    if (current()) onURResult(result) else onDismiss()
                                } finally {
                                    importing = false
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                val message =
                    when (detectedUR) {
                        AnonUrRegistryTypes.XMR_OUTPUT.type -> stringResource(R.string.importing_outputs)
                        AnonUrRegistryTypes.XMR_KEY_IMAGE.type -> stringResource(R.string.importing_key_images)
                        AnonUrRegistryTypes.XMR_TX_SIGNED.type -> stringResource(R.string.importing_signed_transaction)
                        AnonUrRegistryTypes.XMR_TX_UNSIGNED.type -> stringResource(R.string.importing_unsigned_transaction)
                        else -> ""
                    }
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(220.dp),
                            strokeWidth = 2.dp,
                        )
                        Text(
                            message,
                            textAlign = TextAlign.Center,
                            style =
                                MaterialTheme.typography.labelMedium.copy(
                                    color = Color.White,
                                ),
                        )
                    }
                }
            }
        }
    }
}
