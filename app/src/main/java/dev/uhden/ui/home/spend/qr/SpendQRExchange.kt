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

import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sparrowwallet.hummingbird.UR
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.AnonUrRegistryTypes
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.services.WalletState
import dev.uhden.ui.components.AnimatedQrCode
import dev.uhden.ui.home.graph.routes.ReviewRequest
import dev.uhden.ui.home.spend.QR_MAX_FRAGMENT_LENGTH
import dev.uhden.ui.home.spend.QR_MIN_FRAGMENT_LENGTH
import dev.uhden.ui.home.spend.ReviewTransactionScreen
import dev.uhden.ui.home.spend.encodeQrExport
import dev.uhden.ui.home.spend.isRegularNonEmptyExport
import dev.uhden.ui.home.spend.prepareSpendExport
import dev.uhden.ui.home.spend.readQrExport
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import timber.log.Timber
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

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

private fun deleteScratchFile(file: File?) {
    if (file == null) return
    try {
        Files.deleteIfExists(file.toPath())
    } catch (_: Exception) {
        Timber.tag(TAG).w("Could not delete spend export")
    }
}

/** Scratch export tied to its originating wallet and profile. A null UR allows file export only. */
internal data class SpendQrArtifact(
    val file: File,
    val wallet: Wallet,
    val profile: WalletProfile,
    val ur: UR?,
)

class QRExchangeScreenViewModel : ViewModel() {
    internal suspend fun prepareExport(
        exportType: ExportType,
        wallet: Wallet,
        profile: WalletProfile,
        walletState: WalletState,
    ): SpendQrArtifact? =
        withContext(Dispatchers.IO) {
            walletState.walletNetworkMutex.withLock {
                prepareExportLocked(exportType, wallet, profile, walletState)
            }
        }

    private suspend fun prepareExportLocked(
        exportType: ExportType,
        wallet: Wallet,
        profile: WalletProfile,
        walletState: WalletState,
    ): SpendQrArtifact? {
        val cacheDir = AnonConfig.context?.cacheDir ?: return null

        fun isCurrent() =
            WalletManager.instance?.wallet === wallet && WalletSession.profile == profile &&
                !walletState.backgroundSync && !walletState.backgroundSyncRunning
        if (!isCurrent()) return null
        val filename =
            when (exportType) {
                ExportType.OUTPUT -> AnonConfig.EXPORT_OUTPUT_FILE
                ExportType.IMAGE -> AnonConfig.EXPORT_KEY_IMAGE_FILE
                ExportType.SIGNED_TX -> AnonConfig.EXPORT_SIGNED_TX_FILE
                ExportType.UN_SIGNED_TX -> AnonConfig.EXPORT_UNSIGNED_TX_FILE
            }
        val file = File(cacheDir, filename)
        return try {
            val registryType =
                when (exportType) {
                    ExportType.OUTPUT -> {
                        if (!prepareSpendExport(file) { wallet.exportOutputs(it.absolutePath, true) }) return null
                        AnonUrRegistryTypes.XMR_OUTPUT
                    }

                    ExportType.IMAGE -> {
                        if (!prepareSpendExport(file) { wallet.exportKeyImages(it.absolutePath, true) }) return null
                        AnonUrRegistryTypes.XMR_KEY_IMAGE
                    }

                    ExportType.SIGNED_TX -> {
                        AnonUrRegistryTypes.XMR_TX_SIGNED
                    }

                    ExportType.UN_SIGNED_TX -> {
                        AnonUrRegistryTypes.XMR_TX_UNSIGNED
                    }
                }
            if (!file.isRegularNonEmptyExport() || !isCurrent()) {
                deleteScratchFile(file)
                return null
            }
            val ur = file.readQrExport()?.let { encodeQrExport(registryType, it) }
            if (!file.isRegularNonEmptyExport() || !isCurrent()) {
                deleteScratchFile(file)
                return null
            }
            SpendQrArtifact(file, wallet, profile, ur)
        } catch (cancelled: CancellationException) {
            deleteScratchFile(file)
            throw cancelled
        } catch (_: Exception) {
            deleteScratchFile(file)
            Timber.tag(TAG).w("Could not prepare spend export")
            null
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
    val profile by walletState.profile.collectAsStateWithLifecycle(initialValue = WalletSession.profile)
    val accountOwner by walletState.accountOwner.collectAsState(null)
    val initialWallet = remember(params.exportType) { WalletManager.instance?.wallet }
    val initialProfile = remember(params.exportType) { WalletSession.profile }
    val initialAccount = remember(params.exportType) { initialWallet?.getAccountIndex() }
    var prepared by remember(params.exportType) { mutableStateOf<SpendQrArtifact?>(null) }
    var qrEncodingFailed by remember(params.exportType) { mutableStateOf(false) }
    var fileAvailable by remember(params.exportType) { mutableStateOf(true) }
    var loading by remember(params.exportType) { mutableStateOf(true) }
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)

    fun current(): Boolean {
        if (initialWallet == null || initialWallet !== WalletManager.instance?.wallet ||
            WalletSession.profile != initialProfile || initialWallet.getAccountIndex() != initialAccount ||
            accountOwner?.wallet !== initialWallet || accountOwner?.index != initialAccount ||
            walletState.backgroundSync || walletState.backgroundSyncRunning
        ) {
            return false
        }
        return when (params.exportType) {
            ExportType.UN_SIGNED_TX, ExportType.SIGNED_TX -> reviewedExportCurrent?.invoke() == true
            ExportType.OUTPUT, ExportType.IMAGE -> true
        }
    }
    val artifact =
        if (locked || !current()) {
            null
        } else {
            prepared?.takeIf { it.profile == profile && it.wallet === WalletManager.instance?.wallet }
        }
    val ur = artifact?.ur?.takeIf { !qrEncodingFailed }
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()

    val titleStyle =
        MaterialTheme.typography.bodyLarge.copy(
            color = MaterialTheme.colorScheme.primary,
            fontSize = 20.sp,
        )

    val preparedFile = prepared?.file
    DisposableEffect(preparedFile) {
        onDispose {
            if (preparedFile != null) deleteScratchFile(preparedFile)
        }
    }

    LaunchedEffect(params.exportType, locked, profile, accountOwner, initialWallet, initialProfile, initialAccount) {
        if (locked) {
            prepared = null
            loading = true
            return@LaunchedEffect
        }
        if (!current()) {
            prepared = null
            loading = false
            return@LaunchedEffect
        }
        prepared = null
        qrEncodingFailed = false
        loading = true
        val result = initialWallet?.let { viewModel.prepareExport(params.exportType, it, initialProfile, walletState) }
        if (!locked && current()) {
            prepared = result
            fileAvailable = result != null
        } else {
            deleteScratchFile(result?.file)
            prepared = null
        }
        loading = false
    }

    // The picker can return after the wallet changes, so the callback rechecks the artifact owner.
    val saveExport =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/octet-stream"),
        ) { uri ->
            val export = artifact
            if (uri != null && export != null) {
                scope.launch(Dispatchers.IO) {
                    val saved =
                        try {
                            if (walletState.backgroundSync || walletState.backgroundSyncRunning ||
                                !current() || WalletManager.instance?.wallet !== export.wallet ||
                                WalletSession.profile != export.profile || !export.file.isRegularNonEmptyExport()
                            ) {
                                false
                            } else {
                                Files.newInputStream(export.file.toPath(), LinkOption.NOFOLLOW_LINKS).use { input ->
                                    context.contentResolver.openOutputStream(uri)?.use { input.copyTo(it) } != null
                                }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            Timber.tag(TAG).w("Could not save spend export")
                            false
                        }
                    if (saved) deleteScratchFile(export.file)
                    withContext(Dispatchers.Main) {
                        if (saved) fileAvailable = false
                        Toast
                            .makeText(
                                context,
                                if (saved) {
                                    resources.getString(R.string.file_saved)
                                } else {
                                    resources.getString(R.string.could_not_save_file)
                                },
                                Toast.LENGTH_SHORT,
                            ).show()
                    }
                }
            }
        }

    // Retain the launcher across the system picker, but never leave a dialog above the lock overlay.
    if (locked) return
    if (!current()) {
        LaunchedEffect(Unit) { onBackPressed() }
        return
    }

    BackHandler {
        onBackPressed()
    }

    ModalBottomSheet(
        scrimColor = MaterialTheme.colorScheme.background,
        contentColor = Color.Transparent,
        sheetState =
            rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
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
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = {
            onBackPressed.invoke()
        },
    ) {
        Scaffold(
            modifier = modifier,
            topBar = {
                TopAppBar(
                    title = {
                        Text("")
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                onBackPressed.invoke()
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                        }
                    },
                    actions = {
                    },
                )
            },
        ) {
            Box(
                modifier =
                    Modifier
                        .padding(it)
                        .navigationBarsPadding(),
            ) {
                Column(
                    modifier =
                        Modifier
                            .align(Alignment.Center)
                            .fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(
                            text = params.title,
                            style = titleStyle,
                            textAlign = TextAlign.Center,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                        )
                        if (ur != null) {
                            AnimatedQrCode(
                                Ur = ur,
                                modifier =
                                    Modifier
                                        .size(300.dp)
                                        .align(Alignment.CenterHorizontally)
                                        .padding(8.dp),
                                minFragmentLength = QR_MIN_FRAGMENT_LENGTH,
                                maxFragmentLength = QR_MAX_FRAGMENT_LENGTH,
                                fps = 15,
                                onEncodingFailed = { qrEncodingFailed = true },
                            )
                        } else if (loading) {
                            CircularProgressIndicator(
                                modifier =
                                    Modifier
                                        .padding(16.dp)
                                        .size(140.dp)
                                        .align(Alignment.CenterHorizontally),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else if (artifact == null) {
                            Text(stringResource(R.string.could_not_export))
                        } else {
                            Text(stringResource(R.string.qr_export_too_large))
                        }
                        TextButton(
                            enabled = artifact != null && fileAvailable,
                            onClick = {
                                artifact?.file?.takeIf { current() && fileAvailable }?.let {
                                    saveExport.launch(it.name)
                                }
                            },
                            modifier =
                                Modifier
                                    .padding(top = 8.dp)
                                    .align(Alignment.CenterHorizontally),
                        ) {
                            Text(stringResource(R.string.export_as_file), textAlign = TextAlign.Center)
                        }
                    }
                    if (params.ctaText.isNotBlank()) {
                        Button(
                            shape = MaterialTheme.shapes.small,
                            border =
                                BorderStroke(
                                    1.dp,
                                    color = MaterialTheme.colorScheme.outline,
                                ),
                            colors =
                                ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.background,
                                ),
                            contentPadding =
                                PaddingValues(
                                    all = 12.dp,
                                ),
                            modifier = Modifier.fillMaxWidth(0.85f),
                            enabled =
                                artifact != null &&
                                    (
                                        ur != null ||
                                            params.exportType == ExportType.SIGNED_TX ||
                                            params.exportType == ExportType.UN_SIGNED_TX
                                    ),
                            onClick = {
                                if (params.exportType == ExportType.SIGNED_TX) {
                                    onNavigateToHome()
                                } else {
                                    onCtaCalled.invoke()
                                }
                            },
                        ) {
                            Text(
                                params.ctaText,
                                textAlign = TextAlign.Center,
                                style =
                                    MaterialTheme.typography.bodyMedium.copy(
                                        color =
                                            MaterialTheme.colorScheme.onBackground.copy(
                                                alpha = 0.8f,
                                            ),
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview
@Composable
private fun ReviewTransactionScreenPreview() {
    AnonNeroTheme {
        ReviewTransactionScreen(
            ReviewRequest("address"),
        )
    }
}
