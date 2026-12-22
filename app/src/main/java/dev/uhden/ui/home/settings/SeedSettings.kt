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

package dev.uhden.ui.home.settings

import android.content.SharedPreferences
import android.util.Log
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.NeroKeyPayload
import dev.uhden.model.NeroKeyPayloadCodec
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.services.WalletState
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.components.qr.QrCodeColors
import dev.uhden.ui.components.qr.QrCodeView
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.util.KeyStoreHelper
import dev.uhden.util.ShakeConfig
import dev.uhden.util.WALLET_PREFERENCES
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletProfileStore
import dev.uhden.util.WalletSession
import dev.uhden.util.rememberShakeController
import dev.uhden.util.safeString
import dev.uhden.util.shake
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import org.koin.core.qualifier.named
import kotlin.random.Random

private data class SeedDisplayOwner(
    val wallet: Wallet,
    val profile: WalletProfile,
) {
    fun isCurrent(walletState: WalletState): Boolean =
        !walletState.backgroundSync && !walletState.backgroundSyncRunning &&
            WalletManager.instance?.wallet === wallet && WalletSession.profile == profile

    fun matchesBackingFile(walletState: WalletState): Boolean {
        val context = AnonConfig.context ?: return false
        val walletFile = WalletProfileStore.walletFile(context, profile)
        return isCurrent(walletState) && WalletManager.instance?.managedWalletAt(walletFile) === wallet
    }
}

fun generatePlaceHolderSeed(): List<String> =
    (1..16).map {
        (1..Random.nextInt(6, 8)).joinToString("") { "*" }
    }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SeedSettingsPage(onBackPress: () -> Unit = {}) {
    val prefs = koinInject<SharedPreferences>(named(WALLET_PREFERENCES))
    val placeholderSeed = remember { generatePlaceHolderSeed() }

    var seedWords by remember {
        mutableStateOf(
            generatePlaceHolderSeed(),
        )
    }
    var legacySeed by remember {
        mutableStateOf(
            generatePlaceHolderSeed(),
        )
    }
    val focusRequester = remember { FocusRequester() }
    var passPhraseDialog by remember { mutableStateOf(true) }
    var seedLoadFailed by remember { mutableStateOf(false) }
    var passphraseRejected by remember { mutableStateOf(false) }
    var legacyAvailable by remember { mutableStateOf(false) }
    val passPhraseState = remember { TextFieldState() }
    var neroPayload by remember { mutableStateOf("") }
    // nothing secret is composed until the passphrase checks out: the blur behind the
    // dialog is a no-op below Android 12
    var verifiedOwner by remember { mutableStateOf<SeedDisplayOwner?>(null) }
    var viewKeyText by remember { mutableStateOf("") }
    var spendKeyText by remember { mutableStateOf("") }
    var restoreHeightText by remember { mutableStateOf("") }
    var primaryAddress by remember { mutableStateOf("") }

    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val profile by walletState.profile.collectAsState(WalletSession.profile)
    val currentWallet = WalletManager.instance?.wallet
    val verified = !locked && verifiedOwner?.isCurrent(walletState) == true
    val errorShake = rememberShakeController()
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    var seedJob by remember { mutableStateOf<Job?>(null) }
    var submittedText by remember { mutableStateOf<CharSequence?>(null) }

    LaunchedEffect(passPhraseState.text) {
        if (submittedText != null && !passPhraseState.text.contentEquals(submittedText)) {
            seedJob?.cancel()
            submittedText = null
            seedLoadFailed = false
            passphraseRejected = false
        }
    }

    LaunchedEffect(locked, profile, currentWallet) {
        if (locked || !verified) {
            seedJob?.cancel()
            seedJob = null
            submittedText = null
            seedLoadFailed = false
            passphraseRejected = false
            legacyAvailable = false
            verifiedOwner = null
            seedWords = placeholderSeed
            legacySeed = placeholderSeed
            passPhraseState.clearText()
            passPhraseState.undoState.clearHistory()
            neroPayload = ""
            viewKeyText = ""
            spendKeyText = ""
            restoreHeightText = ""
            primaryAddress = ""
            // Dialogs have their own window and must not cover the PIN overlay.
            passPhraseDialog = !locked
        }
        if (!locked) {
            // wallet2 address access is a native call; keep it off the main thread.
            val owner = currentWallet?.let { SeedDisplayOwner(it, profile) }
            val address =
                withContext(Dispatchers.IO) {
                    walletState.walletNetworkMutex.withLock {
                        owner?.takeIf { it.isCurrent(walletState) }?.wallet?.getAddress(0)
                    }
                }
            if (owner?.isCurrent(walletState) == true) primaryAddress = address.orEmpty()
        }
    }

    LaunchedEffect(verifiedOwner, locked, profile, currentWallet) {
        val owner = verifiedOwner?.takeIf { it.isCurrent(walletState) } ?: return@LaunchedEffect
        val values =
            withContext(Dispatchers.IO) {
                walletState.walletNetworkMutex.withLock {
                    if (!owner.matchesBackingFile(walletState)) return@withLock null
                    Triple(
                        runCatching { owner.wallet.getSecretViewKey() }.getOrDefault(""),
                        runCatching { owner.wallet.getSecretSpendKey() }.getOrDefault(""),
                        runCatching { owner.wallet.getRestoreHeight().toString() }.getOrDefault(""),
                    )
                }
            }
        if (values != null && verifiedOwner === owner && owner.isCurrent(walletState)) {
            viewKeyText = values.first
            spendKeyText = values.second
            restoreHeightText = values.third
        }
    }

    val backgroundBlur: Float by animateFloatAsState(
        if (passPhraseDialog) 6f else 0f,
        label = "blur-radius",
    )

    fun exportForNero() {
        if (walletState.backgroundSync) return
        val owner = verifiedOwner?.takeIf { it.isCurrent(walletState) }
        if (owner == null) {
            passPhraseDialog = true
            return
        }
        scope.launch {
            val payload =
                withContext(Dispatchers.IO) {
                    walletState.walletNetworkMutex.withLock {
                        if (!owner.matchesBackingFile(walletState)) return@withLock null
                        try {
                            NeroKeyPayloadCodec.encode(NeroKeyPayload.fromWallet(owner.wallet))
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                    }
                }
            if (payload != null && verifiedOwner === owner && owner.isCurrent(walletState)) neroPayload = payload
        }
    }

    LaunchedEffect(passPhraseDialog, locked) {
        if (passPhraseDialog && !locked) {
            delay(100)
            focusRequester.requestFocus()
        }
    }

    fun dismissPassphrase() {
        seedJob?.cancel()
        submittedText = null
        passphraseRejected = false
        seedLoadFailed = false
        passPhraseState.clearText()
        passPhraseState.undoState.clearHistory()
        passPhraseDialog = false
    }

    fun getSeed() {
        val wallet = WalletManager.instance?.wallet ?: return
        val owner = SeedDisplayOwner(wallet, WalletSession.profile)
        if (!owner.isCurrent(walletState)) return
        seedJob?.cancel()
        seedLoadFailed = false
        passphraseRejected = false
        submittedText = passPhraseState.text
        val enteredPassphrase = passPhraseState.text.toString()
        seedJob =
            scope.launch {
                val seeds =
                    try {
                        withContext(Dispatchers.IO) {
                            walletState.walletNetworkMutex.withLock {
                                val hash = prefs.safeString(WalletProfileStore.passphraseHashKey(owner.profile), null)
                                val appContext = AnonConfig.context?.applicationContext
                                if (hash.isNullOrEmpty() || appContext == null) return@withLock null
                                val hashedPass = KeyStoreHelper.getCrazyPass(appContext, enteredPassphrase)
                                currentCoroutineContext().ensureActive()
                                if (hash != hashedPass || !owner.matchesBackingFile(walletState)) return@withLock null
                                val seedText = owner.wallet.getSeed(enteredPassphrase)
                                if (seedText.isNullOrEmpty()) throw IllegalStateException("seed unavailable")
                                val seed = seedText.split(" ")
                                currentCoroutineContext().ensureActive()
                                if (!owner.isCurrent(walletState)) return@withLock null
                                val legacyText = owner.wallet.getLegacySeed(enteredPassphrase)
                                val legacy = legacyText?.takeIf { it.isNotEmpty() }?.split(" ")
                                seed to legacy
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        currentCoroutineContext().ensureActive()
                        if (owner.isCurrent(walletState) && passPhraseState.text.contentEquals(enteredPassphrase)) seedLoadFailed = true
                        return@launch
                    }
                currentCoroutineContext().ensureActive()
                if (!owner.isCurrent(walletState) || !passPhraseState.text.contentEquals(enteredPassphrase)) return@launch
                if (seeds != null) {
                    val (seed, legacy) = seeds
                    seedWords = seed
                    verifiedOwner = owner
                    passPhraseDialog = false
                    submittedText = null
                    passPhraseState.clearText()
                    passPhraseState.undoState.clearHistory()
                    legacySeed = legacy ?: placeholderSeed
                    legacyAvailable = legacy?.isNotEmpty() == true
                } else {
                    passphraseRejected = true
                    errorShake.shake(
                        ShakeConfig(
                            6,
                            translateX = 5f,
                        ),
                    )
                    repeat(6) {
                        delay(50)
                        view.performHapticFeedback(
                            HapticFeedbackConstants.CONTEXT_CLICK,
                        )
                    }
                    delay(100)
                }
            }
    }
    if (neroPayload.isNotEmpty() && verified) {
        ModalBottomSheet(
            sheetState =
                rememberBottomSheetState(
                    initialValue = SheetValue.Hidden,
                    enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
                ),
            scrimColor =
                MaterialTheme.colorScheme.background.copy(
                    alpha = 0.5f,
                ),
            containerColor = MaterialTheme.colorScheme.background,
            properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = {
                neroPayload = ""
            },
        ) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(modifier = Modifier.padding(8.dp))
                Text(
                    stringResource(id = R.string.nero_keys),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                )
                Box(modifier = Modifier.padding(8.dp))
                QrCodeView(
                    data = neroPayload,
                    contentDescription = stringResource(R.string.a11y_qr_code),
                    colors =
                        QrCodeColors(
                            background = MaterialTheme.colorScheme.background,
                            foreground = MaterialTheme.colorScheme.onBackground,
                        ),
                    modifier =
                        Modifier
                            .size(320.dp)
                            .padding(20.dp),
                )
                Box(modifier = Modifier.padding(16.dp))
            }
        }
    }

    if (passPhraseDialog && !locked) {
        CenteredAlertDialog(
            modifier =
                Modifier
                    .shake(errorShake)
                    .border(
                        1.dp,
                        color =
                            MaterialTheme.colorScheme.onBackground.copy(
                                alpha = .2f,
                            ),
                        shape = MaterialTheme.shapes.medium,
                    ),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            properties =
                DialogProperties(
                    securePolicy = SecureFlagPolicy.SecureOn,
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false,
                ),
            title = {
                Text(
                    text = stringResource(id = R.string.enter_seed_phrase),
                    style =
                        MaterialTheme.typography.titleSmall.copy(
                            fontSize = 18.sp,
                        ),
                )
            },
            text = {
                OutlinedSecureTextField(
                    state = passPhraseState,
                    label = { Text(stringResource(R.string.passphrase)) },
                    isError = seedLoadFailed || passphraseRejected,
                    supportingText = {
                        if (passphraseRejected) {
                            Text(stringResource(R.string.incorrect_passphrase))
                        } else if (seedLoadFailed) {
                            Text(stringResource(R.string.wallet_operation_failed))
                        }
                    },
                    shape = MaterialTheme.shapes.small,
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onBackground,
                            unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                        ),
                    textObfuscationMode = TextObfuscationMode.Hidden,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .padding(
                                top = 8.dp,
                            ),
                    keyboardOptions =
                        KeyboardOptions(
                            imeAction = ImeAction.Done,
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                        ),
                    onKeyboardAction = { getSeed() },
                )
            },
            onDismissRequest = { dismissPassphrase() },
            confirmButton = {
                Button(
                    shape = MaterialTheme.shapes.small,
                    border =
                        BorderStroke(
                            1.dp,
                            color = MaterialTheme.colorScheme.onBackground,
                        ),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onBackground,
                        ),
                    onClick = {
                        getSeed()
                    },
                ) { Text(stringResource(id = R.string.view)) }
            },
            dismissButton = {
                Button(
                    onClick = {
                        dismissPassphrase()
                    },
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
                ) {
                    Text(
                        stringResource(id = R.string.cancel),
                        style =
                            MaterialTheme.typography.bodyMedium.copy(
                                color =
                                    MaterialTheme.colorScheme.onBackground.copy(
                                        alpha = 0.8f,
                                    ),
                            ),
                    )
                }
            },
        )
    }

    var showLegacy by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBackPress,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                title = {
                    Text(stringResource(R.string.settings_seed))
                },
            )
        },
    ) {
        Box(
            modifier =
                Modifier
                    .padding(it)
                    .blur(backgroundBlur.dp)
                    .padding(
                        horizontal = 8.dp,
                    ),
        ) {
            LazyColumn {
                item {
                    ListItem(
                        content = {
                            Text(
                                text = stringResource(id = R.string.primary_address),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        },
                        supportingContent = {
                            SelectionContainer {
                                Text(
                                    text =
                                        if (!locked && profile == WalletSession.profile &&
                                            WalletManager.instance?.wallet === currentWallet
                                        ) {
                                            primaryAddress
                                        } else {
                                            ""
                                        },
                                    modifier = Modifier.padding(start = 4.dp),
                                )
                            }
                        },
                    )
                }
                item {
                    HorizontalDivider(
                        thickness = 1.dp,
                    )
                }
                item {
                    ListItem(
                        content = {
                            Text(
                                text =
                                    if (showLegacy) {
                                        stringResource(
                                            id = R.string.legacy_seed,
                                        )
                                    } else {
                                        stringResource(id = R.string.polyseed)
                                    },
                                color = MaterialTheme.colorScheme.primary,
                                modifier =
                                    Modifier
                                        .padding(start = 4.dp)
                                        .animateContentSize(),
                            )
                        },
                        supportingContent = {
                            FlowRow(
                                modifier =
                                    Modifier
                                        .padding(4.dp)
                                        .fillMaxWidth()
                                        .animateContentSize()
                                        .clickable(
                                            onClickLabel = stringResource(if (showLegacy) R.string.polyseed else R.string.legacy_seed),
                                        ) {
                                            showLegacy = !showLegacy
                                        },
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(0.dp),
                            ) {
                                val legacyMissing = verified && !locked && showLegacy && !legacyAvailable
                                if (legacyMissing) {
                                    Text(
                                        stringResource(R.string.seed_legacy_unavailable),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(4.dp),
                                    )
                                } else {
                                    val seed =
                                        if (!verified || locked) {
                                            placeholderSeed
                                        } else if (showLegacy) {
                                            legacySeed
                                        } else {
                                            seedWords
                                        }
                                    seed.forEach {
                                        Text(
                                            it,
                                            modifier =
                                                Modifier
                                                    .padding(
                                                        4.dp,
                                                    ).background(
                                                        MaterialTheme.colorScheme.surfaceContainerHigh,
                                                        shape = RoundedCornerShape(8.dp),
                                                    ).padding(
                                                        vertical = 4.dp,
                                                        horizontal = 8.dp,
                                                    ),
                                        )
                                    }
                                }
                            }
                        },
                    )
                }

                item {
                    HorizontalDivider(
                        thickness = 1.dp,
                    )
                }
                item {
                    ListItem(
                        content = {
                            Text(
                                text = stringResource(id = R.string.view_key),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        },
                        supportingContent = {
                            // Private keys are not selectable so they cannot enter clipboard history.
                            Text(
                                text = if (verified && !locked) viewKeyText else "••••••••",
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        },
                    )
                }
                item {
                    HorizontalDivider(
                        thickness = 1.dp,
                    )
                }
                item {
                    ListItem(
                        content = {
                            Text(
                                text = stringResource(id = R.string.spend_key),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        },
                        supportingContent = {
                            Text(
                                text = if (verified && !locked) spendKeyText else "••••••••",
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        },
                    )
                }

                item {
                    HorizontalDivider(
                        thickness = 1.dp,
                    )
                }
                item {
                    ListItem(
                        content = {
                            Text(
                                text = stringResource(id = R.string.restore_height),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        },
                        supportingContent = {
                            SelectionContainer {
                                Text(
                                    text = if (verified) restoreHeightText else "",
                                    modifier = Modifier.padding(start = 4.dp),
                                )
                            }
                        },
                    )
                }
                item {
                    HorizontalDivider(
                        thickness = 1.dp,
                        modifier =
                            Modifier.padding(
                                bottom = 24.dp,
                            ),
                    )
                }
                item {
                    AnonOutlineButton(
                        modifier =
                            Modifier
                                .padding(
                                    horizontal = 8.dp,
                                ).fillMaxWidth(),
                        onClick = {
                            exportForNero()
                        },
                    ) {
                        Text(
                            stringResource(id = R.string.export_nero_keys),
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
                item {
                    Box(
                        Modifier.height(
                            44.dp,
                        ),
                    )
                }
            }
        }
    }
}

@Preview(device = "id:pixel_5")
@Composable
private fun SeedSettingsPre() {
    AnonNeroTheme {
        SeedSettingsPage()
    }
}
