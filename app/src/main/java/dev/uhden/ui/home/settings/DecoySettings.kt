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

import android.content.Context
import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.WalletManager
import dev.uhden.services.WalletState
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.home.LockScreen
import dev.uhden.ui.home.LockScreenMode
import dev.uhden.ui.onboard.PinSetup
import dev.uhden.ui.onboard.SeedSetup
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.util.KeyStoreHelper
import dev.uhden.util.PREFS_DECOY_CONFIGURED
import dev.uhden.util.PREFS_DECOY_PASSPHRASE_HASH
import dev.uhden.util.PREFS_DURESS_PIN_HASH
import dev.uhden.util.PREFS_PASSPHRASE_HASH
import dev.uhden.util.PREFS_PIN_HASH
import dev.uhden.util.PinHash
import dev.uhden.util.WALLET_PREFERENCES
import dev.uhden.util.WalletKey
import dev.uhden.util.WalletPinSession
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletProfileStore
import dev.uhden.util.WalletSession
import dev.uhden.util.commitEdit
import dev.uhden.util.safeString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.qualifier.named
import timber.log.Timber

private const val TAG = "DecoySettings"

// Only stable resource identifiers may reach the UI.
private class DecoyException(
    val error: DecoyError,
) : Exception(error.name)

enum class DecoyError(
    @StringRes val messageRes: Int,
) {
    DURESS_PIN_DIFFERS(R.string.duress_pin_differs_normal),
    EXISTS(R.string.decoy_exists),
    REMOVE_FAILED(R.string.decoy_remove_failed),
    CREATION_FAILED(R.string.decoy_creation_failed),
    WRITE_FAILED(R.string.decoy_creation_failed),
    SEED_FAILED(R.string.decoy_seed_failed),
    CREDENTIALS_FAILED(R.string.decoy_credentials_failed),
    PASSPHRASE_DIFFERS(R.string.decoy_passphrase_differs),
}

internal enum class DecoyAction(
    @StringRes val progress: Int,
    @StringRes val failure: Int,
) {
    CREATE(R.string.creating_decoy_wallet, R.string.decoy_creation_failed),
    CHANGE_PIN(R.string.duress_pin_updating, R.string.decoy_credentials_failed),
    REMOVE(R.string.decoy_removing, R.string.decoy_remove_failed),
}

private enum class DecoyStatus { LOADING, EMPTY, CONFIGURED, INCOMPLETE, FAILED }

private enum class DecoyStep { OVERVIEW, PASSPHRASE, CREATE_PIN, CHANGE_PIN }

class DecoySettingsViewModel : ViewModel() {
    internal var pendingSeed by mutableStateOf<List<String>?>(null)
        private set
    internal var active by mutableStateOf<DecoyAction?>(null)
        private set
    internal var notice by mutableStateOf<Int?>(null)

    internal fun acknowledgeSeed() {
        pendingSeed = null
    }

    /** Latch the operation on Main before dispatch and retain its result across recreation. */
    internal fun submit(
        action: DecoyAction,
        work: () -> List<String>?,
    ) {
        if (active != null || pendingSeed != null) return
        active = action
        notice = null
        viewModelScope.launch {
            try {
                pendingSeed = withContext(Dispatchers.IO) { work() }
                notice =
                    when (action) {
                        DecoyAction.CREATE -> null
                        DecoyAction.CHANGE_PIN -> R.string.pin_changed_success
                        DecoyAction.REMOVE -> R.string.decoy_removed
                    }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: DecoyException) {
                notice = e.error.messageRes
            } catch (_: Exception) {
                notice = action.failure
            } finally {
                active = null
            }
        }
    }
}

/** A fresh main-wallet PIN verification bound to the exact wallet and stored gate. */
private class DecoySession(
    val context: Context,
    val prefs: SharedPreferences,
    private val owner: WalletPinSession,
    private val walletState: WalletState,
) {
    fun authorized(): Boolean =
        !AnonConfig.viewOnly && !owner.profile.isDecoy && owner.current() &&
            !walletState.backgroundSync && !walletState.backgroundSyncRunning

    fun status(): DecoyStatus =
        when {
            !authorized() -> DecoyStatus.FAILED
            WalletProfileStore.isDecoyConfigured(context, prefs) -> DecoyStatus.CONFIGURED
            WalletProfileStore.isDecoyTargetEmpty(context, prefs) -> DecoyStatus.EMPTY
            else -> DecoyStatus.INCOMPLETE
        }

    fun checkedPassphraseHash(passphrase: String): String {
        val mainHash = prefs.safeString(PREFS_PASSPHRASE_HASH, null)
        if (!authorized() || passphrase.length < MIN_DECOY_PASSPHRASE || mainHash.isNullOrEmpty()) {
            throw DecoyException(DecoyError.CREDENTIALS_FAILED)
        }
        val candidate = KeyStoreHelper.getCrazyPass(context, passphrase)
        if (candidate == mainHash) throw DecoyException(DecoyError.PASSPHRASE_DIFFERS)
        return candidate
    }

    fun checkPin(pin: String) {
        val mainHash = prefs.safeString(PREFS_PIN_HASH, null)
        if (!authorized() || mainHash.isNullOrEmpty()) throw DecoyException(DecoyError.CREDENTIALS_FAILED)
        if (PinHash.matches(pin, mainHash)) throw DecoyException(DecoyError.DURESS_PIN_DIFFERS)
    }

    fun changePin(pin: String) {
        WalletProfileStore.tryProfileMutation(onBusy = { throw DecoyException(DecoyError.CREDENTIALS_FAILED) }) {
            checkPin(pin)
            val hash = PinHash.hash(pin)
            if (status() != DecoyStatus.CONFIGURED || !authorized() || !prefs.replacePinHash(PREFS_DURESS_PIN_HASH, hash)) {
                throw DecoyException(DecoyError.CREDENTIALS_FAILED)
            }
        }
    }

    fun remove(expected: DecoyStatus) {
        WalletProfileStore.tryProfileMutation(onBusy = { throw DecoyException(DecoyError.REMOVE_FAILED) }) {
            val manager = WalletManager.instance ?: throw DecoyException(DecoyError.REMOVE_FAILED)
            if ((expected != DecoyStatus.CONFIGURED && expected != DecoyStatus.INCOMPLETE) ||
                status() != expected ||
                !manager.retryUnmanagedClose(WalletProfileStore.walletFile(context, WalletProfile.DECOY).path) ||
                !authorized() || !WalletProfileStore.removeProfile(context, prefs, WalletProfile.DECOY)
            ) {
                throw DecoyException(DecoyError.REMOVE_FAILED)
            }
        }
    }
}

/**
 * Decoy setup is restricted to the main wallet in ANON. The operation and
 * unacknowledged seed survive recreation in memory. Verification and field
 * contents expire whenever the authenticated subtree leaves composition.
 */
@Composable
fun DecoySettingsScreen(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
) {
    val prefs = koinInject<SharedPreferences>(named(WALLET_PREFERENCES))
    val walletState = koinInject<WalletState>()
    val model: DecoySettingsViewModel = koinViewModel()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val context = AnonConfig.context
    var verified by remember { mutableStateOf<DecoySession?>(null) }
    val session = verified
    val pendingSeed = model.pendingSeed
    val active = model.active

    fun leave() {
        if (model.active == null && model.pendingSeed == null) onBackPress()
    }
    BackHandler { leave() }
    LaunchedEffect(locked) { if (locked) verified = null }
    if (locked) return
    if (WalletSession.isDecoy || AnonConfig.viewOnly || context == null) {
        Column(
            modifier = modifier.fillMaxSize().padding(WalletLayout.section),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(if (context == null) R.string.app_context_unavailable else R.string.decoy_not_available))
            AnonOutlineButton(onClick = onBackPress) { Text(stringResource(R.string.back)) }
        }
        return
    }
    if (session == null || !session.authorized()) {
        LockScreen(
            mode = LockScreenMode.VERYFY_PIN,
            modifier = modifier.fillMaxSize(),
            onCancel = if (pendingSeed == null && active == null) ::leave else null,
            onVerified = { owner, _, _ ->
                val candidate = DecoySession(context, prefs, owner, walletState)
                if (candidate.authorized()) verified = candidate
            },
        )
        return
    }

    if (pendingSeed != null) {
        SeedSetup(
            seed = pendingSeed,
            oNextPressed = { if (session.authorized()) model.acknowledgeSeed() },
            onBackPressed = { /* Only explicit acknowledgment can discard this copy. */ },
        )
        return
    }
    if (active != null) {
        Column(
            modifier = modifier.fillMaxSize().padding(WalletLayout.section),
            verticalArrangement = Arrangement.spacedBy(WalletLayout.gutter, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator()
            Text(
                stringResource(active.progress),
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        return
    }
    model.notice?.let { notice ->
        CenteredAlertDialog(
            onDismissRequest = { model.notice = null },
            title = { Text(stringResource(R.string.decoy_duress_title), style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    stringResource(notice),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            },
            confirmButton = {
                TextButton(onClick = { model.notice = null }, modifier = Modifier.heightIn(min = WalletLayout.touch)) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }
    DecoyEditor(session, model, modifier, ::leave)
}

private const val MIN_DECOY_PASSPHRASE = 8

internal fun validDecoyPassphrase(
    passphrase: CharSequence,
    confirmation: CharSequence,
): Boolean = passphrase.length >= MIN_DECOY_PASSPHRASE && passphrase.contentEquals(confirmation)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DecoyEditor(
    session: DecoySession,
    model: DecoySettingsViewModel,
    modifier: Modifier,
    onBackPress: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(DecoyStep.OVERVIEW) }
    var status by remember { mutableStateOf(DecoyStatus.LOADING) }
    var showRemoveConfirm by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<DecoyError?>(null) }
    val passphraseState = remember { TextFieldState() }
    val confirmPassphraseState = remember { TextFieldState() }

    fun clearPassphrases() {
        for (field in listOf(passphraseState, confirmPassphraseState)) {
            field.clearText()
            field.undoState.clearHistory()
        }
    }

    DisposableEffect(Unit) { onDispose { clearPassphrases() } }
    LaunchedEffect(session, status) {
        if (status == DecoyStatus.LOADING) {
            status =
                try {
                    withContext(Dispatchers.IO) { session.status() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    DecoyStatus.FAILED
                }
        }
    }

    fun back() {
        if (checking || model.active != null) return
        error = null
        when (step) {
            DecoyStep.OVERVIEW -> {
                onBackPress()
            }

            DecoyStep.PASSPHRASE -> {
                clearPassphrases()
                step = DecoyStep.OVERVIEW
            }

            DecoyStep.CREATE_PIN -> {
                step = DecoyStep.PASSPHRASE
            }

            DecoyStep.CHANGE_PIN -> {
                step = DecoyStep.OVERVIEW
            }
        }
    }
    BackHandler { back() }

    if (step == DecoyStep.CREATE_PIN || step == DecoyStep.CHANGE_PIN) {
        val creating = step == DecoyStep.CREATE_PIN
        PinSetup(
            enterLabel = stringResource(if (creating) R.string.enter_duress_pin else R.string.new_duress_pin),
            onBackPress = ::back,
            onNext = next@{ pin ->
                if (!session.authorized() || model.active != null) return@next
                if (creating && step == DecoyStep.CREATE_PIN) {
                    val passphrase = passphraseState.text.toString()
                    if (!validDecoyPassphrase(passphrase, confirmPassphraseState.text)) {
                        step = DecoyStep.PASSPHRASE
                        return@next
                    }
                    model.submit(DecoyAction.CREATE) { createDecoy(session, pin, passphrase) }
                } else if (!creating && step == DecoyStep.CHANGE_PIN) {
                    model.submit(DecoyAction.CHANGE_PIN) {
                        session.changePin(pin)
                        null
                    }
                }
            },
        )
        return
    }

    fun checkPassphrase() {
        if (checking || step != DecoyStep.PASSPHRASE || !session.authorized()) return
        val candidate = passphraseState.text.toString()
        if (!validDecoyPassphrase(candidate, confirmPassphraseState.text)) return
        checking = true
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { session.checkedPassphraseHash(candidate) }
                if (session.authorized() && passphraseState.text.contentEquals(candidate) &&
                    confirmPassphraseState.text.contentEquals(candidate)
                ) {
                    step = DecoyStep.CREATE_PIN
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: DecoyException) {
                error = e.error
            } catch (_: Exception) {
                error = DecoyError.CREDENTIALS_FAILED
            } finally {
                checking = false
            }
        }
    }

    if (showRemoveConfirm) {
        CenteredAlertDialog(
            onDismissRequest = { showRemoveConfirm = false },
            title = { Text(stringResource(R.string.decoy_remove_title), style = MaterialTheme.typography.titleMedium) },
            text = { Text(stringResource(R.string.decoy_remove_warning), style = MaterialTheme.typography.bodyLarge) },
            confirmButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = WalletLayout.touch),
                    onClick = {
                        if (showRemoveConfirm && session.authorized()) {
                            showRemoveConfirm = false
                            val expected = status
                            model.submit(DecoyAction.REMOVE) {
                                session.remove(expected)
                                null
                            }
                        }
                    },
                ) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveConfirm = false }, modifier = Modifier.heightIn(min = WalletLayout.touch)) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.decoy_duress_title)) },
                navigationIcon = {
                    IconButton(onClick = ::back, enabled = !checking) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier.padding(padding).fillMaxSize().imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier =
                    Modifier
                        .widthIn(max = WalletLayout.maxWidth)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(WalletLayout.gutter),
                verticalArrangement = Arrangement.spacedBy(WalletLayout.gutter),
            ) {
                if (step == DecoyStep.PASSPHRASE) {
                    Text(stringResource(R.string.decoy_passphrase_hint), style = MaterialTheme.typography.bodyLarge)
                    OutlinedSecureTextField(
                        state = passphraseState,
                        enabled = !checking,
                        label = { Text(stringResource(R.string.decoy_passphrase_min)) },
                        textObfuscationMode = TextObfuscationMode.Hidden,
                        keyboardOptions =
                            KeyboardOptions(
                                imeAction = ImeAction.Next,
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false,
                            ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val mismatch =
                        confirmPassphraseState.text.isNotEmpty() &&
                            !confirmPassphraseState.text.contentEquals(passphraseState.text)
                    OutlinedSecureTextField(
                        state = confirmPassphraseState,
                        enabled = !checking,
                        label = { Text(stringResource(R.string.confirm_decoy_passphrase)) },
                        textObfuscationMode = TextObfuscationMode.Hidden,
                        isError = mismatch,
                        supportingText = {
                            if (mismatch) DecoyErrorMessage(R.string.passphrases_do_not_match)
                        },
                        keyboardOptions =
                            KeyboardOptions(
                                imeAction = ImeAction.Done,
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false,
                            ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    error?.let { DecoyErrorMessage(it.messageRes) }
                    if (checking) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    AnonOutlineButton(
                        enabled = !checking && validDecoyPassphrase(passphraseState.text, confirmPassphraseState.text),
                        onClick = ::checkPassphrase,
                    ) { Text(stringResource(R.string.continue_action)) }
                } else {
                    Text(stringResource(R.string.decoy_intro), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.decoy_limits),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    when (status) {
                        DecoyStatus.LOADING -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }

                        DecoyStatus.EMPTY -> {
                            AnonOutlineButton(onClick = { step = DecoyStep.PASSPHRASE }) {
                                Text(stringResource(R.string.setup_decoy_wallet))
                            }
                        }

                        DecoyStatus.CONFIGURED -> {
                            Text(stringResource(R.string.decoy_configured_help), style = MaterialTheme.typography.bodyLarge)
                            AnonOutlineButton(onClick = { step = DecoyStep.CHANGE_PIN }) {
                                Text(stringResource(R.string.change_duress_pin))
                            }
                        }

                        DecoyStatus.INCOMPLETE -> {
                            DecoyErrorMessage(R.string.decoy_incomplete)
                        }

                        DecoyStatus.FAILED -> {
                            DecoyErrorMessage(R.string.decoy_status_failed)
                            AnonOutlineButton(onClick = { status = DecoyStatus.LOADING }) { Text(stringResource(R.string.retry)) }
                        }
                    }
                    if (status == DecoyStatus.CONFIGURED || status == DecoyStatus.INCOMPLETE) {
                        AnonOutlineButton(onClick = { showRemoveConfirm = true }) {
                            Text(stringResource(R.string.remove_decoy_wallet), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DecoyErrorMessage(
    @StringRes message: Int,
) {
    Text(
        stringResource(message),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

private fun createDecoy(
    session: DecoySession,
    duressPin: String,
    passphrase: String,
): List<String> =
    WalletProfileStore.tryProfileMutation(onBusy = { throw DecoyException(DecoyError.CREATION_FAILED) }) {
        val context = session.context
        val prefs = session.prefs
        session.checkPin(duressPin)
        val candidatePassphraseHash = session.checkedPassphraseHash(passphrase)
        val file = WalletProfileStore.walletFile(context, WalletProfile.DECOY)
        if (!WalletProfileStore.isDecoyTargetEmpty(context, prefs)) {
            throw DecoyException(DecoyError.EXISTS)
        }
        val manager = WalletManager.instance
        if (manager == null) {
            throw DecoyException(DecoyError.CREATION_FAILED)
        }
        if (!session.authorized()) throw DecoyException(DecoyError.CREATION_FAILED)
        WalletProfileStore.resetEndpointConsent(prefs, WalletProfile.DECOY, keepOnboardingNode = false)
        val walletKey = WalletKey.newSecret()
        var created: dev.uhden.model.Wallet? = null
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
                    height = 0,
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
            if ((words.size != 16 && words.size != 25) || words.any { it.isBlank() }) {
                throw DecoyException(DecoyError.SEED_FAILED)
            }
            val restoreHeight = wallet.getRestoreHeight()
            // Do not publish credentials or seed-display success before native closure.
            if (!manager.closeUnmanaged(wallet)) throw DecoyException(DecoyError.WRITE_FAILED)
            created = null
            val pinHash = PinHash.hash(duressPin)
            val committed =
                session.authorized() &&
                    prefs.commitEdit {
                        putString(PREFS_DURESS_PIN_HASH, pinHash)
                        putString(PREFS_DECOY_PASSPHRASE_HASH, candidatePassphraseHash)
                        putBoolean(PREFS_DECOY_CONFIGURED, true)
                        putLong(WalletProfileStore.restoreHeightKey(WalletProfile.DECOY), restoreHeight)
                    }
            if (!committed || !WalletProfileStore.isDecoyConfigured(context, prefs)) {
                throw DecoyException(DecoyError.CREDENTIALS_FAILED)
            }
            // Publication is gated by fresh verification in DecoySettingsScreen.
            // A lock after a durable commit must not delete the new wallet.
            creationComplete = true
            words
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
            throw e
        }
    }
