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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.uhden.AnonConfig
import dev.uhden.BuildConfig
import dev.uhden.R
import dev.uhden.services.WalletState
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.components.SettingsActionItem
import dev.uhden.ui.components.SettingsChoiceRow
import dev.uhden.ui.components.SettingsGroup
import dev.uhden.ui.components.SettingsSwitchItem
import dev.uhden.ui.home.LockScreen
import dev.uhden.ui.home.LockScreenMode
import dev.uhden.ui.home.graph.routes.AccountsRoute
import dev.uhden.ui.home.graph.routes.DecoySettingsRoute
import dev.uhden.ui.home.graph.routes.LwsSettingsRoute
import dev.uhden.ui.home.graph.routes.NetworkSettingsRoute
import dev.uhden.ui.home.graph.routes.SecureWipeRoute
import dev.uhden.ui.home.graph.routes.SettingsExportBackUp
import dev.uhden.ui.home.graph.routes.SettingsLogs
import dev.uhden.ui.home.graph.routes.SettingsNodeRoute
import dev.uhden.ui.home.graph.routes.SettingsViewSeedRoute
import dev.uhden.ui.home.graph.routes.SignVerifyRoute
import dev.uhden.ui.onboard.PinSetup
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.ThemeMode
import dev.uhden.ui.theme.ThemeStore
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
import dev.uhden.util.AppLanguage
import dev.uhden.util.LocaleController
import dev.uhden.util.PinHash
import dev.uhden.util.StealthMode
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
import org.koin.compose.koinInject
import org.koin.core.qualifier.named

typealias NavigateTo<T> = (to: T) -> Unit

/**
 * Called under WalletProfileStore's provisioning guard. Even a failed
 * commit can replace the active PIN in memory. Restore that exact gate
 * before releasing the guard and never treat rollback as a successful edit.
 */
internal fun SharedPreferences.replacePinHash(
    key: String,
    replacement: String,
): Boolean {
    val previous = safeString(key, null)
    if (previous.isNullOrEmpty() || replacement.isEmpty()) return false
    var saved = false
    try {
        saved = commitEdit { putString(key, replacement) }
        return saved
    } finally {
        if (!saved) commitEdit { putString(key, previous) }
    }
}

private fun updateWalletPin(
    owner: WalletPinSession,
    newPin: String,
    walletState: WalletState,
    prefs: SharedPreferences,
): Boolean =
    WalletProfileStore.tryProfileMutation(onBusy = { false }) {
        val context = AnonConfig.context ?: return@tryProfileMutation false
        val other = if (owner.profile.isDecoy) WalletProfile.MAIN else WalletProfile.DECOY
        val otherKey = WalletProfileStore.pinHashKey(other)
        val otherHash = prefs.safeString(otherKey, null)
        if ((prefs.contains(otherKey) && (otherHash.isNullOrEmpty() || PinHash.matches(newPin, otherHash))) ||
            !WalletKey.exists(context, owner.profile.walletName)
        ) {
            return@tryProfileMutation false
        }
        val hash = PinHash.hash(newPin)
        owner.current() && !walletState.backgroundSync && !walletState.backgroundSyncRunning &&
            prefs.replacePinHash(WalletProfileStore.pinHashKey(owner.profile), hash)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsPage(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
    navigateTo: (param: Any) -> Unit = {},
) {
    val prefs = koinInject<SharedPreferences>(named(WALLET_PREFERENCES))
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val stealthEnabled by StealthMode.enabled.collectAsState()
    val stealthAutoLock by StealthMode.autoLockEnabled.collectAsState()
    val themeMode by ThemeStore.mode.collectAsState()
    var language by remember { mutableStateOf(LocaleController.load(prefs)) }
    val activity = LocalActivity.current
    val settingsScope = rememberCoroutineScope()
    var showLockScreen by remember { mutableStateOf(false) }
    var pinChangeOwner by remember { mutableStateOf<WalletPinSession?>(null) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    val editable = !locked && !saving

    BackHandler(enabled = saving) {}

    // Dialogs are separate windows. Revoke PIN verification and drop all
    // pending dialogs before the wallet can become interactive again.
    LaunchedEffect(locked) {
        if (locked) {
            showLockScreen = false
            pinChangeOwner = null
            showThemeDialog = false
            showLanguageDialog = false
            notice = null
        }
    }

    fun saveSetting(
        failure: Int = R.string.settings_save_failed,
        afterSave: () -> Unit = {},
        persist: () -> Boolean,
    ) {
        if (saving || walletState.backgroundSync || walletState.backgroundSyncRunning) return
        saving = true
        settingsScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) { persist() }
                if (!walletState.backgroundSync) {
                    if (saved) afterSave() else notice = failure
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!walletState.backgroundSync) notice = failure
            } finally {
                saving = false
                pinChangeOwner = null
            }
        }
    }

    val owner = pinChangeOwner
    if ((showLockScreen || owner != null) && !locked) {
        fun cancelPinChange() {
            if (!saving) {
                showLockScreen = false
                pinChangeOwner = null
            }
        }
        Dialog(
            properties =
                DialogProperties(
                    usePlatformDefaultWidth = false,
                    dismissOnClickOutside = !saving,
                    dismissOnBackPress = !saving,
                    decorFitsSystemWindows = false,
                    securePolicy = SecureFlagPolicy.SecureOn,
                ),
            onDismissRequest = ::cancelPinChange,
        ) {
            when {
                saving -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                owner == null -> {
                    LockScreen(
                        mode = LockScreenMode.VERYFY_PIN,
                        modifier = Modifier.fillMaxHeight(0.95f),
                        onCancel = ::cancelPinChange,
                        onVerified = { session, _, _ ->
                            if (showLockScreen && session.current() && !walletState.backgroundSync) {
                                showLockScreen = false
                                pinChangeOwner = session
                            }
                        },
                    )
                }

                else -> {
                    PinSetup(
                        changePin = true,
                        onBackPress = ::cancelPinChange,
                        onNext = { newPin ->
                            if (pinChangeOwner === owner) {
                                saveSetting(
                                    failure = R.string.pin_change_error,
                                    afterSave = { notice = R.string.pin_changed_success },
                                ) { updateWalletPin(owner, newPin, walletState, prefs) }
                            }
                        },
                    )
                }
            }
        }
    }
    if (showThemeDialog && !locked) {
        SettingsChoiceDialog(
            title = stringResource(R.string.theme),
            options = ThemeMode.entries,
            selected = themeMode,
            label = { themeLabel(it) },
            onDismiss = { showThemeDialog = false },
            onSelect = { mode ->
                showThemeDialog = false
                if (themeMode != mode) saveSetting { ThemeStore.set(prefs, mode) }
            },
        )
    }
    if (showLanguageDialog && !locked) {
        SettingsChoiceDialog(
            title = stringResource(R.string.language),
            options = AppLanguage.entries,
            selected = language,
            label = { stringResource(it.labelRes) },
            onDismiss = { showLanguageDialog = false },
            onSelect = { option ->
                showLanguageDialog = false
                if (activity != null && language != option) {
                    saveSetting(
                        afterSave = {
                            LocaleController.applyLanguage(activity, option)
                            language = option
                        },
                    ) { LocaleController.saveLanguage(prefs, option) }
                }
            },
        )
    }
    if (!locked) {
        notice?.let { message ->
            CenteredAlertDialog(
                onDismissRequest = { notice = null },
                title = { Text(stringResource(R.string.settings), style = MaterialTheme.typography.titleMedium) },
                text = {
                    Text(
                        stringResource(message),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                },
                confirmButton = {
                    TextButton(onClick = { notice = null }, modifier = Modifier.heightIn(min = WalletLayout.touch)) {
                        Text(stringResource(R.string.close))
                    }
                },
            )
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBackPress, enabled = editable) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                title = { Text(stringResource(R.string.settings)) },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier.widthIn(max = WalletLayout.maxWidth).fillMaxWidth(),
                contentPadding = PaddingValues(start = WalletLayout.gutter, end = WalletLayout.gutter, bottom = WalletLayout.section),
                verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
            ) {
                item {
                    SettingsGroup(stringResource(R.string.settings_appearance_privacy)) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.stealth_mode),
                            supporting = stringResource(R.string.stealth_mode_supporting),
                            checked = stealthEnabled,
                            enabled = editable,
                            onCheckedChange = { enabled ->
                                if (enabled) walletState.setHideAmounts(true)
                                saveSetting(failure = R.string.privacy_save_failed) { StealthMode.setEnabled(prefs, enabled) }
                            },
                        )
                        SettingsSwitchItem(
                            title = stringResource(R.string.auto_lock_stealth),
                            supporting = stringResource(R.string.auto_lock_stealth_supporting),
                            checked = stealthAutoLock,
                            enabled = editable,
                            onCheckedChange = { enabled ->
                                saveSetting(failure = R.string.privacy_save_failed) { StealthMode.setAutoLock(prefs, enabled) }
                            },
                        )
                        SettingsActionItem(
                            title = stringResource(R.string.theme),
                            supporting = themeLabel(themeMode),
                            enabled = editable,
                            onClick = { showThemeDialog = true },
                        )
                        SettingsActionItem(
                            title = stringResource(R.string.language),
                            supporting = stringResource(language.labelRes),
                            enabled = editable && activity != null,
                            onClick = { showLanguageDialog = true },
                        )
                    }
                }
                item {
                    SettingsGroup(stringResource(R.string.settings_connection)) {
                        SettingsActionItem(
                            title = stringResource(R.string.settings_network_nodes),
                            enabled = editable,
                            onClick = { navigateTo(NetworkSettingsRoute) },
                        )
                        if (!offline) {
                            SettingsActionItem(
                                title = stringResource(R.string.settings_node_settings),
                                enabled = editable,
                                onClick = { navigateTo(SettingsNodeRoute) },
                            )
                        }
                        SettingsActionItem(
                            title = stringResource(R.string.lws_settings_title),
                            supporting = stringResource(R.string.lws_settings_supporting),
                            enabled = editable,
                            onClick = { navigateTo(LwsSettingsRoute) },
                        )
                    }
                }
                item {
                    SettingsGroup(stringResource(R.string.wallet_title)) {
                        SettingsActionItem(
                            title = stringResource(R.string.accounts_settings_title),
                            supporting = stringResource(R.string.accounts_settings_supporting),
                            enabled = editable,
                            onClick = { navigateTo(AccountsRoute) },
                        )
                        SettingsActionItem(
                            title =
                                stringResource(
                                    if (AnonConfig.viewOnly) R.string.verify_signature else R.string.sign_verify_settings_title,
                                ),
                            supporting = stringResource(R.string.sign_verify_settings_supporting),
                            enabled = editable,
                            onClick = { navigateTo(SignVerifyRoute) },
                        )
                    }
                }
                item {
                    SettingsGroup(stringResource(R.string.settings_security)) {
                        SettingsActionItem(
                            title = stringResource(R.string.settings_change_pin),
                            enabled = editable,
                            onClick = { showLockScreen = true },
                        )
                        if (!AnonConfig.viewOnly) {
                            SettingsActionItem(
                                title = stringResource(R.string.settings_seed),
                                enabled = editable,
                                onClick = { navigateTo(SettingsViewSeedRoute) },
                            )
                            if (!WalletSession.isDecoy) {
                                SettingsActionItem(
                                    title = stringResource(R.string.settings_export_backup),
                                    enabled = editable,
                                    onClick = { navigateTo(SettingsExportBackUp) },
                                )
                                SettingsActionItem(
                                    title = stringResource(R.string.decoy_settings_title),
                                    supporting = stringResource(R.string.decoy_settings_supporting),
                                    enabled = editable,
                                    onClick = { navigateTo(DecoySettingsRoute) },
                                )
                            }
                        }
                        SettingsActionItem(
                            title = stringResource(R.string.settings_secure_wipe),
                            supporting = stringResource(R.string.settings_wipe_supporting),
                            destructive = true,
                            enabled = editable,
                            onClick = { navigateTo(SecureWipeRoute) },
                        )
                    }
                }
                item {
                    SettingsActionItem(
                        title = stringResource(R.string.view_logs),
                        supporting =
                            stringResource(
                                R.string.settings_app_version,
                                stringResource(R.string.app_name),
                                BuildConfig.VERSION_NAME,
                            ),
                        supportingStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = robotoMonoFamily),
                        enabled = editable,
                        onClick = { navigateTo(SettingsLogs) },
                    )
                }
            }
            if (saving) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun <T> SettingsChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) {
    var submitted by remember { mutableStateOf(false) }
    CenteredAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.selectableGroup()) {
                options.forEach { option ->
                    SettingsChoiceRow(
                        label = label(option),
                        selected = selected == option,
                        enabled = !submitted,
                        onSelect = {
                            if (!submitted) {
                                submitted = true
                                onSelect(option)
                            }
                        },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = WalletLayout.touch)) {
                Text(stringResource(R.string.close))
            }
        },
    )
}

@Composable
private fun themeLabel(mode: ThemeMode): String =
    when (mode) {
        ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
        ThemeMode.LIGHT -> stringResource(R.string.theme_light)
        ThemeMode.DARK -> stringResource(R.string.theme_dark)
        ThemeMode.OLED -> stringResource(R.string.theme_oled)
    }

@Preview(device = "id:pixel_5")
@Composable
private fun SettingsPagePrev() {
    AnonNeroTheme {
        SettingsPage()
    }
}
