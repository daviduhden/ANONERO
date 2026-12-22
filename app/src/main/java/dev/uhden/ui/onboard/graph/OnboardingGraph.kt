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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.dialog
import androidx.navigation.compose.navigation
import androidx.navigation.toRoute
import dev.uhden.AnonConfig
import dev.uhden.R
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
import dev.uhden.ui.onboard.OnboardingWelcome
import dev.uhden.ui.onboard.PinSetup
import dev.uhden.ui.onboard.RestoreWallet
import dev.uhden.ui.onboard.SeedSetup
import dev.uhden.ui.onboard.SetupNodeComposable
import dev.uhden.ui.onboard.SetupPassphrase
import dev.uhden.ui.onboard.restore.RestorePreview
import dev.uhden.ui.onboard.viewonly.RestoreFromKeys
import dev.uhden.util.RestoreTargetNotEmptyException
import dev.uhden.util.WalletSession
import dev.uhden.util.nodePreferenceKey
import dev.uhden.util.safeString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
data class OnboardLoading(
    val message: String,
)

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
        dialog<OnboardLoading>(
            dialogProperties =
                DialogProperties(
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false,
                    securePolicy = SecureFlagPolicy.SecureOn,
                ),
        ) {
            OnboardLoadingComposable(loadingState = it.toRoute())
        }
        composable<OnboardingWelcomeScreen> {
            OnboardingWelcome(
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
            val resources = LocalResources.current
            val walletState = koinInject<WalletState>()
            val walletHandler = koinInject<AnonWalletHandler>()
            RestorePreview(
                backUpPath = backUpPath,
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
                    // a backup of an offline signer has no node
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
            val finishRestore = finish@{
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
            BackHandler { finishRestore() }
            SetupNodeComposable(
                onBackPressed = finishRestore,
                oNextPressed = finishRestore,
            )
        }
        composable<OnboardPassPhraseScreen> {
            BackHandler {
                onboardViewModel.clearSensitiveState()
                navController.navigateUp()
            }
            SetupPassphrase(
                onBackPressed = {
                    onboardViewModel.clearSensitiveState()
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
            var showErrorMessage by remember { mutableStateOf<String?>(null) }
            var submitting by remember { mutableStateOf(false) }
            val context = LocalContext.current
            val resources = LocalResources.current
            val walletState = koinInject<WalletState>()
            val walletHandler = koinInject<AnonWalletHandler>()
            OnboardErrorDialog(
                showErrorMessage = showErrorMessage,
                isRestoreMode = onboardViewModel.getMode() == Mode.RESTORE,
                onClose = {
                    showErrorMessage = null
                },
                onShowLogs = {
                    showErrorMessage = null
                    navController.navigate(OnboardLogsScreen)
                },
            )
            PinSetup(
                onNext = next@{ pin ->
                    if (submitting) return@next
                    submitting = true
                    var loadingMessage = resources.getString(R.string.creating_wallet)
                    if (onboardViewModel.getMode() == Mode.RESTORE) {
                        loadingMessage = resources.getString(R.string.restoring_wallet)
                    }
                    navController.navigate(OnboardLoading(loadingMessage))
                    onboardViewModel.viewModelScope.launch {
                        try {
                            if (AnonConfig.viewOnly) {
                                onboardViewModel.createViewOnly(pin)
                            } else if (onboardViewModel.getMode() == Mode.RESTORE) {
                                withContext(Dispatchers.IO) {
                                    onboardViewModel.restoreFromSeed(pin)
                                }
                            } else {
                                onboardViewModel.create(pin)
                            }
                            // The newly created/restored wallet is managed. Publish the
                            // profile and start the normal proxy/init/refresh pipeline
                            // before Home renders; otherwise the first session is inert.
                            walletState.setProfile(WalletSession.profile)
                            walletHandler.scope.launch { walletHandler.startService() }
                            runCatching { startAnonService(context) }
                                .onFailure { Timber.tag("OnboardingGraph").e("wallet service did not start") }
                            delay(600)
                            if (AnonConfig.viewOnly || onboardViewModel.getMode() == Mode.RESTORE) {
                                onboardViewModel.clearSensitiveState()
                                navController.navigate(HomeScreenRoute()) {
                                    popUpTo(LandingScreenRoute) { inclusive = true }
                                }
                            } else {
                                navController.navigate(OnboardSeedScreen)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            submitting = false
                            navController.popBackStack()
                            showErrorMessage =
                                resources.getString(
                                    if (failure is RestoreTargetNotEmptyException) {
                                        R.string.wallet_target_not_empty
                                    } else if (onboardViewModel.getMode() == Mode.RESTORE) {
                                        R.string.restore_failed
                                    } else {
                                        R.string.unable_to_create_wallet
                                    },
                                )
                        }
                    }
                },
            )
        }
        composable<OnboardSeedScreen> {
            var seedLoadFailed by remember { mutableStateOf(false) }
            var seedAttempt by remember { mutableIntStateOf(0) }
            val seed by produceState(initialValue = emptyList<String>(), seedAttempt) {
                value = emptyList()
                seedLoadFailed = false
                value =
                    try {
                        withContext(Dispatchers.IO) {
                            onboardViewModel
                                .getSeed()
                                .trim()
                                .split(Regex("\\s+"))
                                .filter { it.isNotEmpty() }
                                .also { check(it.isNotEmpty()) }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        seedLoadFailed = true
                        emptyList()
                    }
            }
            SeedSetup(
                seed = seed,
                seedLoadFailed = seedLoadFailed,
                onRetry = {
                    if (seedLoadFailed) {
                        seedLoadFailed = false
                        seedAttempt++
                    }
                },
                oNextPressed = {
                    onboardViewModel.clearSensitiveState()
                    navController.navigate(HomeScreenRoute()) {
                        popUpTo(LandingScreenRoute) { inclusive = true }
                    }
                },
                // The wallet already exists. Do not navigate back to the PIN screen or
                // reload the seed from a saved-state route; require the explicit Next.
                onBackPressed = { },
            )
        }
        composable<OnboardImportKeysScreen> {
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
    if (showErrorMessage != null) {
        CenteredAlertDialog(
            onDismissRequest = onClose,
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
                    onClick = onClose,
                ) { Text(stringResource(R.string.close)) }
            },
            modifier =
                Modifier
                    .border(
                        1.dp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = .2f),
                        shape = MaterialTheme.shapes.medium,
                    ),
            dismissButton = {
                Button(
                    onClick = onShowLogs,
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
                        stringResource(R.string.logs),
                        style =
                            MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                            ),
                    )
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    text =
                        stringResource(
                            if (isRestoreMode) {
                                R.string.wallet_restore_failed_title
                            } else {
                                R.string.wallet_create_failed_title
                            },
                        ),
                )
            },
            text = {
                Text(
                    text = showErrorMessage,
                    style =
                        MaterialTheme.typography.titleSmall.copy(
                            color = MaterialTheme.colorScheme.error,
                        ),
                )
            },
        )
    }
}
