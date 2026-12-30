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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.NeroKeyPayload
import dev.uhden.model.NeroKeyPayloadCodec
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.services.WalletState
import dev.uhden.ui.components.qr.QrCodeView
import dev.uhden.ui.onboard.OnboardingError
import dev.uhden.ui.onboard.OnboardingForm
import dev.uhden.ui.onboard.RecoveryWords
import dev.uhden.ui.onboard.SeedRestoreInput
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
import dev.uhden.util.KeyStoreHelper
import dev.uhden.util.MAX_RESTORE_HEIGHT
import dev.uhden.util.WALLET_PREFERENCES
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletProfileStore
import dev.uhden.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import org.koin.core.qualifier.named

private class SeedDisplayOwner(
    val wallet: Wallet,
    val profile: WalletProfile,
) {
    fun isCurrent(walletState: WalletState): Boolean =
        !AnonConfig.viewOnly && !walletState.backgroundSync && !walletState.backgroundSyncRunning &&
            WalletManager.instance?.wallet === wallet && WalletSession.profile == profile

    fun matchesBackingFile(walletState: WalletState): Boolean {
        val context = AnonConfig.context ?: return false
        val walletFile = WalletProfileStore.walletFile(context, profile)
        return isCurrent(walletState) && WalletManager.instance?.managedWalletAt(walletFile) === wallet
    }
}

private class RecoveryDetails(
    val words: List<String>,
    val legacy: List<String>?,
    val address: String?,
    val height: String?,
)

private class PrivateKeys(
    val view: String,
    val spend: String,
)

private enum class Disclosure { KEYS, EXPORT }

// Missing secondary fields must not prevent recovery of a verified mnemonic.
private inline fun <T> optionalDetail(read: () -> T): T? =
    try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

private suspend fun readRecovery(
    owner: SeedDisplayOwner,
    prefs: SharedPreferences,
    walletState: WalletState,
    enteredPassphrase: String,
): RecoveryDetails? =
    withContext(Dispatchers.IO) {
        walletState.walletNetworkMutex.withLock {
            check(owner.matchesBackingFile(walletState))
            val key = WalletProfileStore.passphraseHashKey(owner.profile)
            val hash = checkNotNull(prefs.getString(key, null))
            check(hash.isNotEmpty())
            val context = checkNotNull(AnonConfig.context)
            if (KeyStoreHelper.getCrazyPass(context, enteredPassphrase) != hash) return@withLock null
            currentCoroutineContext().ensureActive()
            check(owner.matchesBackingFile(walletState) && prefs.getString(key, null) == hash)
            val words = SeedRestoreInput.words(checkNotNull(owner.wallet.getSeed(enteredPassphrase)))
            check(SeedRestoreInput.hasSupportedCount(words))
            currentCoroutineContext().ensureActive()
            check(owner.isCurrent(walletState))
            val legacy =
                if (words.size == 16) {
                    optionalDetail {
                        SeedRestoreInput.words(owner.wallet.getLegacySeed(enteredPassphrase).orEmpty()).takeIf { it.size == 25 }
                    }
                } else {
                    null
                }
            val address = optionalDetail { owner.wallet.getAddress(0).takeIf { it.isNotBlank() } }
            val height =
                optionalDetail {
                    owner.wallet
                        .getRestoreHeight()
                        .takeIf { it in 0..MAX_RESTORE_HEIGHT }
                        ?.toString()
                }
            check(owner.matchesBackingFile(walletState) && prefs.getString(key, null) == hash)
            RecoveryDetails(words, legacy, address, height)
        }
    }

@Composable
fun SeedSettingsPage(onBackPress: () -> Unit = {}) {
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val profile by walletState.profile.collectAsState(WalletSession.profile)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow
        .collectAsState()
    // Dispose all disclosure state, including the QR window, on lock, pause or owner change.
    if (locked || lifecycle != Lifecycle.State.RESUMED) return
    val wallet = WalletManager.instance?.wallet
    val owner = remember(wallet, profile) { wallet?.let { SeedDisplayOwner(it, profile) } }
    if (owner == null || !owner.isCurrent(walletState)) {
        OnboardingForm(title = stringResource(R.string.settings_seed), onBack = onBackPress) {
            OnboardingError(stringResource(R.string.wallet_operation_failed))
        }
        return
    }
    key(owner) {
        var details by remember { mutableStateOf<RecoveryDetails?>(null) }
        val recovery = details
        if (recovery == null) {
            SeedPassphrase(owner, walletState, onBackPress) { details = it }
        } else {
            SeedDetails(owner, walletState, recovery, onBackPress)
        }
    }
}

@Composable
private fun SeedPassphrase(
    owner: SeedDisplayOwner,
    walletState: WalletState,
    onBackPress: () -> Unit,
    onVerified: (RecoveryDetails) -> Unit,
) {
    val prefs = koinInject<SharedPreferences>(named(WALLET_PREFERENCES))
    val scope = rememberCoroutineScope()
    val passPhraseState = remember { TextFieldState() }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }

    fun clear() {
        passPhraseState.clearText()
        passPhraseState.undoState.clearHistory()
    }

    DisposableEffect(Unit) { onDispose { clear() } }
    LaunchedEffect(passPhraseState.text) { error = null }

    fun verify() {
        if (checking || !owner.isCurrent(walletState)) return
        val candidate = passPhraseState.text.toString()
        checking = true
        error = null
        scope.launch {
            try {
                val result = readRecovery(owner, prefs, walletState, candidate)
                currentCoroutineContext().ensureActive()
                if (!owner.isCurrent(walletState) || !passPhraseState.text.contentEquals(candidate)) return@launch
                if (result == null) {
                    error = R.string.incorrect_passphrase
                } else {
                    clear()
                    onVerified(result)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = R.string.wallet_operation_failed
            } finally {
                checking = false
            }
        }
    }

    OnboardingForm(
        title = stringResource(R.string.enter_seed_phrase),
        onBack = {
            clear()
            onBackPress()
        },
    ) {
        Text(stringResource(R.string.seed_passphrase_prompt), style = MaterialTheme.typography.bodyLarge)
        OutlinedSecureTextField(
            state = passPhraseState,
            enabled = !checking,
            label = { Text(stringResource(R.string.passphrase)) },
            textObfuscationMode = TextObfuscationMode.Hidden,
            modifier = Modifier.fillMaxWidth(),
            isError = error != null,
            keyboardOptions =
                KeyboardOptions(imeAction = ImeAction.Done, keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            onKeyboardAction = { verify() },
        )
        error?.let { OnboardingError(stringResource(it)) }
        if (checking) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        AnonOutlineButton(enabled = !checking, onClick = ::verify) { Text(stringResource(R.string.view)) }
    }
}

@Composable
private fun SeedDetails(
    owner: SeedDisplayOwner,
    walletState: WalletState,
    details: RecoveryDetails,
    onBackPress: () -> Unit,
) {
    var showLegacy by remember { mutableStateOf(false) }
    var keys by remember { mutableStateOf<PrivateKeys?>(null) }
    var neroPayload by remember { mutableStateOf<String?>(null) }
    var requested by remember { mutableStateOf<Disclosure?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(requested) {
        val action = requested ?: return@LaunchedEffect
        error = null
        try {
            withContext(Dispatchers.IO) {
                walletState.walletNetworkMutex.withLock {
                    check(owner.matchesBackingFile(walletState) && !owner.wallet.isWatchOnly())
                    val revealed =
                        if (action == Disclosure.KEYS) {
                            val view = owner.wallet.getSecretViewKey()
                            val spend = owner.wallet.getSecretSpendKey()
                            check(NeroKeyPayloadCodec.isValidPrivateViewKey(view) && NeroKeyPayloadCodec.isValidPrivateViewKey(spend))
                            PrivateKeys(view, spend)
                        } else {
                            null
                        }
                    val payload =
                        if (action == Disclosure.EXPORT) {
                            NeroKeyPayloadCodec.encode(NeroKeyPayload.fromWallet(owner.wallet))
                        } else {
                            null
                        }
                    check(owner.matchesBackingFile(walletState))
                    revealed to payload
                }
            }.let { (revealed, payload) ->
                currentCoroutineContext().ensureActive()
                if (owner.isCurrent(walletState)) {
                    keys = revealed
                    neroPayload = payload
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = if (action == Disclosure.EXPORT) R.string.could_not_export else R.string.wallet_operation_failed
        } finally {
            requested = null
        }
    }

    if (!owner.isCurrent(walletState)) return
    val enabled = requested == null && neroPayload == null
    neroPayload?.let { payload -> ViewKeySheet(payload) { neroPayload = null } }
    OnboardingForm(title = stringResource(R.string.settings_seed), onBack = onBackPress) {
        Text(stringResource(R.string.onboard_save_seed), style = MaterialTheme.typography.bodyLarge)
        val legacy = details.legacy
        val words = if (showLegacy && legacy != null) legacy else details.words
        Text(
            text = stringResource(if (words.size == 25) R.string.legacy_seed else R.string.polyseed),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        RecoveryWords(words)
        if (legacy != null) {
            AnonOutlineButton(onClick = { showLegacy = !showLegacy }) {
                Text(stringResource(if (showLegacy) R.string.polyseed else R.string.legacy_seed))
            }
        } else if (words.size == 16) {
            Text(stringResource(R.string.seed_legacy_unavailable), style = MaterialTheme.typography.bodyMedium)
        }
        HorizontalDivider()
        RecoveryValue(stringResource(R.string.primary_address), details.address)
        RecoveryValue(stringResource(R.string.restore_height), details.height)
        HorizontalDivider()
        Text(stringResource(R.string.onboard_private_keys_warning), style = MaterialTheme.typography.bodyMedium)
        AnonOutlineButton(
            enabled = enabled,
            onClick = {
                if (keys != null) {
                    keys = null
                } else if (requested == null) {
                    requested = Disclosure.KEYS
                }
            },
        ) {
            Text(stringResource(if (keys == null) R.string.onboard_reveal_keys else R.string.onboard_hide_keys))
        }
        keys?.let {
            RecoveryValue(stringResource(R.string.view_key), it.view)
            RecoveryValue(stringResource(R.string.spend_key), it.spend)
        }
        if (requested != null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        error?.let { OnboardingError(stringResource(it)) }
        HorizontalDivider()
        Text(stringResource(R.string.onboard_view_only_warning), style = MaterialTheme.typography.bodyMedium)
        AnonOutlineButton(
            enabled = enabled,
            onClick = {
                if (requested == null) {
                    keys = null
                    requested = Disclosure.EXPORT
                }
            },
        ) { Text(stringResource(R.string.export_nero_keys)) }
    }
}

@Composable
private fun RecoveryValue(
    label: String,
    value: String?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(WalletLayout.gap)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        if (value == null) {
            OnboardingError(stringResource(R.string.wallet_operation_failed))
        } else {
            // Private material must not become selectable or enter clipboard history.
            Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = robotoMonoFamily)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewKeySheet(
    payload: String,
    dismiss: () -> Unit,
) {
    ModalBottomSheet(
        sheetState =
            rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = dismiss,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(WalletLayout.gutter),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(WalletLayout.gutter),
        ) {
            Text(stringResource(R.string.nero_keys), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.onboard_view_only_warning), style = MaterialTheme.typography.bodyMedium)
            QrCodeView(
                data = payload,
                contentDescription = stringResource(R.string.a11y_qr_code),
                modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f),
            )
            AnonOutlineButton(onClick = dismiss) { Text(stringResource(R.string.close)) }
        }
    }
}
