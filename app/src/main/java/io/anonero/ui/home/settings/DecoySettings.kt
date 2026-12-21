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

package io.anonero.ui.home.settings

import AnonNeroTheme
import AnonOutlineButton
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.anonero.AnonConfig
import io.anonero.R
import io.anonero.model.WalletManager
import io.anonero.services.WalletState
import io.anonero.ui.components.CenteredAlertDialog
import io.anonero.ui.onboard.PinSetup
import io.anonero.util.KeyStoreHelper
import io.anonero.util.PREFS_DECOY_CONFIGURED
import io.anonero.util.PREFS_DECOY_PASSPHRASE_HASH
import io.anonero.util.PREFS_DURESS_PIN_HASH
import io.anonero.util.PREFS_PIN_HASH
import io.anonero.util.PinHash
import io.anonero.util.WALLET_PREFERENCES
import io.anonero.util.WalletKey
import io.anonero.util.WalletPinSession
import io.anonero.util.WalletProfile
import io.anonero.util.WalletProfileStore
import io.anonero.util.WalletSession
import io.anonero.util.commitEdit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import org.koin.core.qualifier.named
import timber.log.Timber

private const val TAG = "DecoySettings"

// Localizable decoy failures. Internal wallet2 text is logged, never displayed.
private class DecoyException(
    val error: DecoyError,
) : Exception(error.name)

enum class DecoyError(
    @StringRes val messageRes: Int,
) {
    DURESS_PIN_DIFFERS(R.string.duress_pin_differs_normal),
    CONTEXT_UNAVAILABLE(R.string.app_context_unavailable),
    EXISTS(R.string.decoy_exists),
    CREATION_FAILED(R.string.decoy_creation_failed),
    WRITE_FAILED(R.string.decoy_creation_failed),
    SEED_FAILED(R.string.decoy_seed_failed),
    CREDENTIALS_FAILED(R.string.decoy_credentials_failed),
    PASSPHRASE_DIFFERS(R.string.decoy_passphrase_differs),
}

/**
 * Main-profile-only configuration for the decoy wallet and duress PIN.
 *
 * The screen requires a fresh PIN verification before destructive actions, hides itself in
 * the decoy session and the view-only build, and rolls back a failed decoy creation. It is
 * not a plausible-deniability feature; see `WalletProfiles.kt` and the security model.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DecoySettingsScreen(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
) {
    val prefs = koinInject<android.content.SharedPreferences>(named(WALLET_PREFERENCES))
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val context = AnonConfig.context
    val scope = rememberCoroutineScope()
    var verified by remember { mutableStateOf<WalletPinSession?>(null) }
    val initialConfigured = context?.let { WalletProfileStore.isDecoyConfigured(it, prefs) } ?: false
    var configured by remember { mutableStateOf(initialConfigured) }
    var showPassphrase by remember { mutableStateOf(false) }
    var showDuressPin by remember { mutableStateOf(false) }
    var showChangeDuress by remember { mutableStateOf(false) }
    var showRemoveConfirm by remember { mutableStateOf(false) }
    val passphraseState = remember { TextFieldState() }
    val confirmPassphraseState = remember { TextFieldState() }
    var error by remember { mutableStateOf<DecoyError?>(null) }
    var creating by remember { mutableStateOf(false) }
    var seed: List<String>? by remember { mutableStateOf(null) }

    BackHandler { onBackPress() }

    LaunchedEffect(locked) {
        if (locked) {
            // Dialog windows can sit above the lock overlay; never leave a destructive
            // action reachable without re-entering the main PIN.
            verified = null
            showPassphrase = false
            showDuressPin = false
            showChangeDuress = false
            showRemoveConfirm = false
            passphraseState.clearText()
            passphraseState.undoState.clearHistory()
            confirmPassphraseState.clearText()
            confirmPassphraseState.undoState.clearHistory()
            seed = null
            error = null
        }
    }

    if (WalletSession.isDecoy || AnonConfig.viewOnly) {
        // Never expose decoy configuration from the decoy session itself. The NERO
        // view-only build has no spend key, so provisioning a second full wallet there
        // would contradict the build's security model.
        Column(
            modifier = modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.decoy_not_available))
        }
        return
    }

    val owner = verified
    if (owner == null || !owner.current() || locked) {
        io.anonero.ui.home.LockScreen(
            mode = io.anonero.ui.home.LockScreenMode.VERYFY_PIN,
            modifier = modifier.fillMaxSize(),
            onVerified = { session, _, _ -> verified = session },
        )
        return
    }

    if (seed != null) {
        io.anonero.ui.onboard.SeedSetup(
            seed = seed!!,
            oNextPressed = {
                seed = null
                configured = true
            },
            onBackPressed = {
                seed = null
                configured = true
            },
        )
        return
    }

    if (showDuressPin) {
        PinSetup(
            enterLabel = stringResource(R.string.enter_duress_pin),
            onBackPress = {
                showDuressPin = false
                showPassphrase = true
                creating = false
            },
            onNext = { pin ->
                scope.launch(Dispatchers.IO) {
                    val sameAsMain =
                        PinHash.matches(
                            pin,
                            prefs.getString(PREFS_PIN_HASH, ""),
                        )
                    withContext(Dispatchers.Main) {
                        if (sameAsMain) {
                            error = DecoyError.DURESS_PIN_DIFFERS
                            showDuressPin = false
                            showPassphrase = true
                        } else {
                            creating = true
                            createDecoy(
                                pin,
                                passphraseState.text.toString(),
                                context,
                                prefs,
                                scope,
                                owner,
                                walletState,
                            ) { result, message ->
                                showDuressPin = false
                                creating = false
                                if (result == null) {
                                    error = message
                                    showPassphrase = true
                                } else {
                                    seed = result
                                }
                            }
                        }
                    }
                }
            },
        )
        return
    }

    if (showChangeDuress) {
        PinSetup(
            enterLabel = stringResource(R.string.new_duress_pin),
            onBackPress = { showChangeDuress = false },
            onNext = { pin ->
                scope.launch(Dispatchers.IO) {
                    val sameAsMain =
                        PinHash.matches(
                            pin,
                            prefs.getString(PREFS_PIN_HASH, ""),
                        )
                    val newHash = if (sameAsMain) null else PinHash.hash(pin)
                    val updated =
                        newHash != null && context != null &&
                            WalletProfileStore.tryProfileMutation(onBusy = { false }) {
                                owner.current() && !walletState.backgroundSync && !walletState.backgroundSyncRunning &&
                                    WalletProfileStore.isDecoyConfigured(context, prefs) &&
                                    prefs.commitEdit { putString(PREFS_DURESS_PIN_HASH, newHash) }
                            }
                    withContext(Dispatchers.Main) {
                        when {
                            sameAsMain -> error = DecoyError.DURESS_PIN_DIFFERS
                            updated -> showChangeDuress = false
                            else -> error = DecoyError.CREDENTIALS_FAILED
                        }
                    }
                }
            },
        )
        return
    }

    if (showRemoveConfirm) {
        CenteredAlertDialog(
            onDismissRequest = { showRemoveConfirm = false },
            title = { Text(stringResource(R.string.decoy_remove_title)) },
            text = {
                Text(stringResource(R.string.decoy_remove_warning))
            },
            confirmButton = {
                TextButton(onClick = {
                    showRemoveConfirm = false
                    val ctx = context ?: return@TextButton
                    scope.launch(Dispatchers.IO) {
                        val removed =
                            try {
                                WalletProfileStore.tryProfileMutation(onBusy = { false }) {
                                    val manager = checkNotNull(WalletManager.instance)
                                    owner.current() && !walletState.backgroundSync && !walletState.backgroundSyncRunning &&
                                        manager.retryUnmanagedClose(WalletProfileStore.walletFile(ctx, WalletProfile.DECOY).path) &&
                                        WalletProfileStore.removeProfile(ctx, prefs, WalletProfile.DECOY)
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                false
                            }
                        withContext(Dispatchers.Main) {
                            if (removed) {
                                configured = false
                                error = null
                            } else {
                                error = DecoyError.WRITE_FAILED
                            }
                        }
                    }
                }) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveConfirm = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.decoy_duress_title)) },
                navigationIcon = {
                    IconButton(onClick = onBackPress) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.decoy_intro),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            item {
                Text(
                    stringResource(R.string.decoy_limits),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (creating) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.creating_decoy_wallet), modifier = Modifier.padding(top = 12.dp))
                    }
                }
            }
            if (!configured && !showPassphrase) {
                item {
                    AnonOutlineButton(onClick = {
                        error = null
                        showPassphrase = true
                    }) {
                        Text(stringResource(R.string.setup_decoy_wallet))
                    }
                }
            }
            if (!configured && showPassphrase) {
                item {
                    Text(
                        stringResource(R.string.decoy_passphrase_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                item {
                    OutlinedSecureTextField(
                        state = passphraseState,
                        label = { Text(stringResource(R.string.decoy_passphrase_min)) },
                        textObfuscationMode = TextObfuscationMode.Hidden,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    OutlinedSecureTextField(
                        state = confirmPassphraseState,
                        label = { Text(stringResource(R.string.confirm_decoy_passphrase)) },
                        textObfuscationMode = TextObfuscationMode.Hidden,
                        isError =
                            confirmPassphraseState.text.isNotEmpty() && !confirmPassphraseState.text.contentEquals(passphraseState.text),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    AnonOutlineButton(
                        enabled =
                            passphraseState.text.length >= 8 &&
                                passphraseState.text.contentEquals(
                                    confirmPassphraseState.text,
                                ) && !creating,
                        onClick = {
                            val context = context
                            if (context == null) {
                                error = DecoyError.CONTEXT_UNAVAILABLE
                                return@AnonOutlineButton
                            }
                            scope.launch(Dispatchers.IO) {
                                val mainPassHash =
                                    prefs.getString(
                                        io.anonero.util.PREFS_PASSPHRASE_HASH,
                                        "",
                                    )
                                val candidate = KeyStoreHelper.getCrazyPass(context, passphraseState.text.toString())
                                withContext(Dispatchers.Main) {
                                    if (mainPassHash == candidate) {
                                        error = DecoyError.PASSPHRASE_DIFFERS
                                    } else {
                                        error = null
                                        showDuressPin = true
                                    }
                                }
                            }
                        },
                    ) { Text(stringResource(R.string.continue_action)) }
                }
            }
            if (!configured && context != null && !WalletProfileStore.isDecoyTargetEmpty(context, prefs)) {
                item {
                    AnonOutlineButton(onClick = { showRemoveConfirm = true }) {
                        Text(stringResource(R.string.remove_decoy_wallet))
                    }
                }
            }
            if (configured) {
                item {
                    Text(
                        stringResource(R.string.decoy_configured_help),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                item {
                    AnonOutlineButton(onClick = {
                        error = null
                        showChangeDuress = true
                    }) {
                        Text(stringResource(R.string.change_duress_pin))
                    }
                }
                item {
                    AnonOutlineButton(onClick = { showRemoveConfirm = true }) {
                        Text(stringResource(R.string.remove_decoy_wallet))
                    }
                }
            }
            error?.let { decoyError ->
                item {
                    Text(
                        stringResource(decoyError.messageRes),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

private fun createDecoy(
    duressPin: String,
    passphrase: String,
    context: android.content.Context?,
    prefs: android.content.SharedPreferences,
    scope: kotlinx.coroutines.CoroutineScope,
    owner: WalletPinSession,
    walletState: WalletState,
    onDone: (List<String>?, DecoyError?) -> Unit,
) {
    if (context == null) {
        onDone(null, DecoyError.CONTEXT_UNAVAILABLE)
        return
    }
    scope.launch(Dispatchers.IO) {
        WalletProfileStore.tryProfileMutation(
            onBusy = { withContext(Dispatchers.Main) { onDone(null, DecoyError.CREATION_FAILED) } },
        ) {
            fun authorized() =
                !owner.profile.isDecoy && owner.current() && !walletState.backgroundSync && !walletState.backgroundSyncRunning
            if (!authorized()) {
                withContext(Dispatchers.Main) { onDone(null, DecoyError.CREATION_FAILED) }
                return@launch
            }
            if (PinHash.matches(duressPin, prefs.getString(PREFS_PIN_HASH, null))) {
                withContext(Dispatchers.Main) { onDone(null, DecoyError.DURESS_PIN_DIFFERS) }
                return@launch
            }
            val file = WalletProfileStore.walletFile(context, WalletProfile.DECOY)
            if (!WalletProfileStore.isDecoyTargetEmpty(context, prefs)) {
                withContext(Dispatchers.Main) { onDone(null, DecoyError.EXISTS) }
                return@launch
            }
            val manager = WalletManager.instance ?: return@launch
            val walletKey = WalletKey.newSecret()
            var created: io.anonero.model.Wallet? = null
            var creationComplete = false

            fun rollback(): Boolean {
                val auxiliary = created
                if (auxiliary != null) {
                    try {
                        if (!manager.closeUnmanaged(auxiliary)) return false
                        created = null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        Timber.tag(TAG).e("Decoy wallet close failed; recovery data retained")
                        return false
                    }
                }
                return WalletProfileStore.removeProfile(context, prefs, WalletProfile.DECOY)
            }
            try {
                WalletKey.store(context, file.name, walletKey)
                val wallet =
                    manager.createWalletUnmanaged(
                        aFile = file,
                        password = walletKey,
                        passphrase = passphrase,
                        language = "English",
                        height = 1,
                    )
                created = wallet
                if (wallet.status.isOk != true) {
                    Timber.tag(TAG).e("decoy creation status is not OK")
                    throw DecoyException(DecoyError.CREATION_FAILED)
                }
                if (!wallet.store()) {
                    Timber.tag(TAG).e("decoy store failed")
                    throw DecoyException(DecoyError.WRITE_FAILED)
                }
                val words = wallet.getSeed(passphrase)?.split(" ").orEmpty()
                if (words.isEmpty() || words.any { it.isBlank() }) throw DecoyException(DecoyError.SEED_FAILED)
                val restoreHeight = wallet.getRestoreHeight()
                // Do not publish credentials or seed-display success before native closure.
                if (!manager.closeUnmanaged(wallet)) throw DecoyException(DecoyError.WRITE_FAILED)
                created = null
                val committed =
                    authorized() &&
                        prefs.commitEdit {
                            putString(PREFS_DURESS_PIN_HASH, PinHash.hash(duressPin))
                            putString(
                                PREFS_DECOY_PASSPHRASE_HASH,
                                KeyStoreHelper.getCrazyPass(context, passphrase),
                            )
                            putBoolean(PREFS_DECOY_CONFIGURED, true)
                            putLong(WalletProfileStore.restoreHeightKey(WalletProfile.DECOY), restoreHeight)
                        }
                if (!committed || !WalletProfileStore.isDecoyConfigured(context, prefs)) {
                    throw DecoyException(DecoyError.CREDENTIALS_FAILED)
                }
                creationComplete = true
                withContext(Dispatchers.Main) {
                    if (authorized()) onDone(words, null) else onDone(null, DecoyError.CREATION_FAILED)
                }
            } catch (cancelled: CancellationException) {
                if (!creationComplete) {
                    try {
                        rollback()
                    } catch (cleanup: Exception) {
                        cancelled.addSuppressed(cleanup)
                    }
                }
                throw cancelled
            } catch (e: Exception) {
                Timber.tag(TAG).e("Decoy creation failed")
                if (!creationComplete && !rollback()) {
                    Timber.tag(TAG).e("Decoy recovery data retained after cleanup failure")
                }
                val mapped = (e as? DecoyException)?.error ?: DecoyError.CREATION_FAILED
                withContext(Dispatchers.Main) { onDone(null, mapped) }
            }
        }
    }
}

@Preview(device = "id:pixel_5")
@Composable
private fun DecoyPreview() {
    AnonNeroTheme { DecoySettingsScreen() }
}
