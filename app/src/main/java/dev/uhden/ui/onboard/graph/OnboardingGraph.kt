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

package dev.uhden.ui.onboard.graph

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.WalletManager
import dev.uhden.model.node.NodeFields
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.WalletState
import dev.uhden.services.startAnonService
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.home.graph.routes.HomeScreenRoute
import dev.uhden.ui.home.graph.routes.ProcessRoutePayloads
import dev.uhden.ui.home.settings.LogViewer
import dev.uhden.ui.home.settings.ProxySettings
import dev.uhden.ui.onboard.Mode
import dev.uhden.ui.onboard.OnboardLoadingComposable
import dev.uhden.ui.onboard.OnboardViewModel
import dev.uhden.ui.onboard.OnboardingError
import dev.uhden.ui.onboard.OnboardingWelcome
import dev.uhden.ui.onboard.PinSetup
import dev.uhden.ui.onboard.ProvisionStatus
import dev.uhden.ui.onboard.RestoreWallet
import dev.uhden.ui.onboard.SeedSetup
import dev.uhden.ui.onboard.SetupNodeComposable
import dev.uhden.ui.onboard.SetupPassphrase
import dev.uhden.ui.onboard.restore.RestorePreview
import dev.uhden.ui.onboard.viewonly.RestoreFromKeys
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletSession
import dev.uhden.util.nodePreferenceKey
import dev.uhden.util.safeString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import timber.log.Timber

@Serializable
data object LandingScreenRoute

@Serializable
data object OnboardingWelcomeScreen

@Serializable
data object OnboardingProxyScreen

@Serializable
data object OnboardPassPhraseScreen

@Serializable
data object OnboardLogsScreen

@Serializable
data object OnboardSeedScreen

@Serializable
data object OnboardPinScreen

@Serializable
data object OnboardNodeSetupScreen

@Serializable
data object OnboardRestoreScreen

@Serializable
data object OnboardRestoreNodeScreen

@Serializable
data object OnboardRestorePreviewScreen

@Serializable
data object OnboardImportKeysScreen

/**
 * Coordinates first-run creation, seed and backup restore, and view-only key import.
 * The activity selects this graph based on wallet file presence. The shared
 * [OnboardViewModel] carries setup state across destinations without serializing
 * the passphrase or restore payload into navigation arguments.
 */
fun NavGraphBuilder.onboardingGraph(
    navController: NavHostController,
    onboardViewModel: OnboardViewModel,
) {
    navigation<LandingScreenRoute>(
        startDestination = OnboardingWelcomeScreen,
    ) {
        composable<OnboardingWelcomeScreen> {
            val walletState = koinInject<WalletState>()
            val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
            OnboardingWelcome(
                locked = locked,
                onRestoreClick = {
                    onboardViewModel.setMode(Mode.RESTORE)
                    if (it != null) {
                        ProcessRoutePayloads.rememberRestoreUri(it)
                        navController.navigate(OnboardRestorePreviewScreen)
                    } else {
                        ProcessRoutePayloads.clearRestoreUri()
                        navController.navigate(OnboardRestoreScreen)
                    }
                },
                onCreateClick = {
                    onboardViewModel.setMode(Mode.CREATE)
                    navController.navigate(OnboardNodeSetupScreen)
                },
                onRestoreFromKeys = {
                    onboardViewModel.setMode(Mode.RESTORE)
                    navController.navigate(OnboardImportKeysScreen)
                },
                onProxySettings = {
                    navController.navigate(OnboardingProxyScreen)
                },
                onLogsScreen = {
                    navController.navigate(OnboardLogsScreen)
                },
            )
        }
        composable<OnboardingProxyScreen> {
            ProxySettings(
                onBackPress = {
                    navController.navigateUp()
                },
            )
        }
        composable<OnboardNodeSetupScreen> {
            val walletState = koinInject<WalletState>()
            val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
            if (locked) return@composable
            SetupNodeComposable(
                onBackPressed = {
                    onboardViewModel.clearSensitiveState()
                    navController.navigateUp()
                },
                oNextPressed = {
                    if (AnonConfig.viewOnly) {
                        navController.navigate(OnboardPinScreen)
                    } else {
                        navController.navigate(OnboardPassPhraseScreen)
                    }
                },
            )
        }
        composable<OnboardRestoreScreen> {
            val walletState = koinInject<WalletState>()
            val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
            if (locked) return@composable
            RestoreWallet(
                onboardViewModel = onboardViewModel,
                onBackPressed = {
                    onboardViewModel.clearSensitiveState()
                    navController.navigateUp()
                },
                oNextPressed = {
                    onboardViewModel.setRestorePayload(it)
                    navController
                        .navigate(OnboardNodeSetupScreen)
                },
            )
        }
        composable<OnboardRestorePreviewScreen> {
            val backUpPath = ProcessRoutePayloads.restoreUri()
            val context = LocalContext.current
            val walletState = koinInject<WalletState>()
            val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
            val walletHandler = koinInject<AnonWalletHandler>()
            if (locked) return@composable
            RestorePreview(
                backUpPath = backUpPath,
                locked = locked,
                onBackPressed = {
                    ProcessRoutePayloads.clearRestoreUri()
                    navController.navigateUp()
                },
                navigateTo = {
                    navController.navigate(it)
                },
                oNextPressed = {
                    ProcessRoutePayloads.clearRestoreUri()
                    // The restore left the re-keyed wallet managed. Configure a missing
                    // node before starting the service so the saved node is applied on
                    // startup rather than after an already-running offline session.
                    onboardViewModel.clearSensitiveState()
                    val profile = WalletSession.profile
                    walletState.setProfile(profile)
                    val prefs = AnonConfig.context?.getSharedPreferences(AnonConfig.PREFS, Context.MODE_PRIVATE)
                    // A backup of an offline signer has no node.
                    if (prefs?.safeString(nodePreferenceKey(NodeFields.RPC_HOST, profile), "").isNullOrEmpty()) {
                        navController.navigate(OnboardRestoreNodeScreen)
                    } else {
                        walletHandler.scope.launch { walletHandler.startService() }
                        runCatching { startAnonService(context) }
                            .onFailure { Timber.tag("OnboardingGraph").e("wallet service did not start") }
                        navController.navigate(HomeScreenRoute()) {
                            popUpTo(LandingScreenRoute) { inclusive = true }
                        }
                    }
                },
            )
        }
        composable<OnboardRestoreNodeScreen> {
            val context = LocalContext.current
            val walletState = koinInject<WalletState>()
            val walletHandler = koinInject<AnonWalletHandler>()
            val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
            if (locked) return@composable
            val finishRestore = finish@{
                if (walletState.backgroundSync || walletState.backgroundSyncRunning) return@finish
                val prefs = AnonConfig.context?.getSharedPreferences(AnonConfig.PREFS, Context.MODE_PRIVATE)
                val profile = WalletSession.profile
                val configuredHost =
                    prefs?.safeString(nodePreferenceKey(NodeFields.RPC_HOST, profile), "").orEmpty()
                if (AnonConfig.viewOnly && configuredHost.isBlank()) {
                    Timber.tag("OnboardingGraph").w("View-only restore requires a node")
                    android.widget.Toast
                        .makeText(context, R.string.node_required_view_only, android.widget.Toast.LENGTH_LONG)
                        .show()
                    return@finish
                }
                walletState.setProfile(profile)
                walletHandler.scope.launch { walletHandler.startService() }
                runCatching { startAnonService(context) }
                    .onFailure { Timber.tag("OnboardingGraph").e("wallet service did not start") }
                navController.navigate(HomeScreenRoute()) {
                    popUpTo(LandingScreenRoute) { inclusive = true }
                }
            }
            SetupNodeComposable(
                onBackPressed = finishRestore,
                oNextPressed = finishRestore,
            )
        }
        composable<OnboardPassPhraseScreen> {
            val walletState = koinInject<WalletState>()
            val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
            if (locked) return@composable
            SetupPassphrase(
                restoring = onboardViewModel.getMode() == Mode.RESTORE,
                onBackPressed = {
                    onboardViewModel.setPassPhrase("")
                    navController.navigateUp()
                },
                oNextPressed = {
                    onboardViewModel.setPassPhrase(it)
                    navController.navigate(OnboardPinScreen)
                },
            )
        }

        composable<OnboardLogsScreen> {
            LogViewer(
                onBackPress = {
                    navController.navigateUp()
                },
            )
        }

        composable<OnboardPinScreen> {
            val context = LocalContext.current.applicationContext
            val walletState = koinInject<WalletState>()
            val walletHandler = koinInject<AnonWalletHandler>()
            val status = onboardViewModel.status
            val restoring = onboardViewModel.getMode() == Mode.RESTORE
            val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
            val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow
                .collectAsState()
            val active = !locked && lifecycle == Lifecycle.State.RESUMED
            val busy = status == ProvisionStatus.RUNNING || status == ProvisionStatus.COMPLETE
            LaunchedEffect(status, active) {
                if (!active || status != ProvisionStatus.COMPLETE || walletState.backgroundSync) return@LaunchedEffect
                // A fresh PIN unlock starts its own service. Only start the original
                // session from here, and never keep a destroyed Activity in the worker.
                if (onboardViewModel.ownsInitialSession()) {
                    walletState.setProfile(WalletSession.profile)
                    walletHandler.scope.launch { walletHandler.startService() }
                    runCatching { startAnonService(context) }
                        .onFailure { Timber.tag("OnboardingGraph").e("Wallet service did not start") }
                }
                if (AnonConfig.viewOnly || restoring) {
                    onboardViewModel.clearSensitiveState()
                    navController.navigate(HomeScreenRoute()) {
                        popUpTo(LandingScreenRoute) { inclusive = true }
                    }
                } else {
                    navController.navigate(OnboardSeedScreen) {
                        popUpTo(OnboardPinScreen) { inclusive = true }
                    }
                }
            }
            if (locked) return@composable
            BackHandler(enabled = busy) { }
            if (busy) {
                OnboardLoadingComposable(stringResource(if (restoring) R.string.restoring_wallet else R.string.creating_wallet))
                return@composable
            }
            val failure =
                when (status) {
                    ProvisionStatus.TARGET_NOT_EMPTY -> R.string.wallet_target_not_empty
                    ProvisionStatus.FAILED -> if (restoring) R.string.restore_failed else R.string.unable_to_create_wallet
                    else -> null
                }
            if (active && failure != null) {
                OnboardErrorDialog(
                    showErrorMessage = stringResource(failure),
                    isRestoreMode = restoring,
                    onClose = onboardViewModel::dismissFailure,
                    onShowLogs = {
                        onboardViewModel.dismissFailure()
                        navController.navigate(OnboardLogsScreen)
                    },
                )
            }
            PinSetup(
                onBackPress = {
                    if (onboardViewModel.status == ProvisionStatus.IDLE) {
                        onboardViewModel.setPassPhrase("")
                        navController.navigateUp()
                    }
                },
                onNext = { pin ->
                    if (active) onboardViewModel.submitPin(pin, walletState)
                },
            )
        }
        composable<OnboardSeedScreen> {
            val walletState = koinInject<WalletState>()
            val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
            val profile by walletState.profile.collectAsState(WalletSession.profile)
            val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow
                .collectAsState()
            val active = !locked && lifecycle == Lifecycle.State.RESUMED && profile == WalletProfile.MAIN
            val wallet = if (active) WalletManager.instance?.wallet else null
            var seedAttempt by remember { mutableIntStateOf(0) }
            var seed by remember(active, wallet, seedAttempt) { mutableStateOf(emptyList<String>()) }
            var seedLoadFailed by remember(active, wallet, seedAttempt) { mutableStateOf(false) }
            LaunchedEffect(active, wallet, seedAttempt) {
                if (!active) return@LaunchedEffect
                try {
                    val words = onboardViewModel.seedWords(walletState, checkNotNull(wallet))
                    if (!walletState.backgroundSync && WalletSession.profile == WalletProfile.MAIN &&
                        WalletManager.instance?.wallet === wallet
                    ) {
                        seed = words
                    } else {
                        seedLoadFailed = true
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    seedLoadFailed = true
                }
            }
            SeedSetup(
                seed = seed,
                seedLoadFailed = seedLoadFailed,
                onRetry = { if (seedLoadFailed) seedAttempt++ },
                oNextPressed = {
                    if (active && !walletState.backgroundSync && WalletSession.profile == WalletProfile.MAIN &&
                        wallet != null && WalletManager.instance?.wallet === wallet
                    ) {
                        onboardViewModel.clearSensitiveState()
                        navController.navigate(HomeScreenRoute()) {
                            popUpTo(LandingScreenRoute) { inclusive = true }
                        }
                    }
                },
                // A wallet already exists. Only explicit confirmation may leave the seed.
                onBackPressed = { },
            )
        }
        composable<OnboardImportKeysScreen> {
            val walletState = koinInject<WalletState>()
            val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
            if (locked) return@composable
            RestoreFromKeys(
                oNextPressed = {
                    onboardViewModel.setNeroPayload(it)
                    navController.navigate(OnboardNodeSetupScreen)
                },
                onBackPressed = {
                    onboardViewModel.clearSensitiveState()
                    navController.navigateUp()
                },
            )
        }
    }
}

@Composable
fun OnboardErrorDialog(
    showErrorMessage: String?,
    isRestoreMode: Boolean,
    onClose: () -> Unit,
    onShowLogs: () -> Unit,
) {
    if (showErrorMessage == null) return
    CenteredAlertDialog(
        onDismissRequest = onClose,
        confirmButton = {
            Button(onClick = onClose) { Text(stringResource(R.string.close)) }
        },
        dismissButton = {
            TextButton(onClick = onShowLogs) { Text(stringResource(R.string.logs)) }
        },
        title = {
            Text(
                text = stringResource(if (isRestoreMode) R.string.wallet_restore_failed_title else R.string.wallet_create_failed_title),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = { OnboardingError(showErrorMessage) },
    )
}
