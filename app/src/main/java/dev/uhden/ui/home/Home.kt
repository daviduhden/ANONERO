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

package dev.uhden.ui.home

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.uhden.R
import dev.uhden.services.WalletState
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.components.MainBottomNavigation
import dev.uhden.ui.home.PayToManyScreen
import dev.uhden.ui.home.accounts.AccountsScreen
import dev.uhden.ui.home.addresses.SubAddressDetailScreen
import dev.uhden.ui.home.addresses.SubAddressesScreen
import dev.uhden.ui.home.graph.routes.AccountsRoute
import dev.uhden.ui.home.graph.routes.CoinsScreenRoute
import dev.uhden.ui.home.graph.routes.DecoySettingsRoute
import dev.uhden.ui.home.graph.routes.HomeScreenRoute
import dev.uhden.ui.home.graph.routes.LwsSettingsRoute
import dev.uhden.ui.home.graph.routes.NetworkSettingsRoute
import dev.uhden.ui.home.graph.routes.PayToManyRoute
import dev.uhden.ui.home.graph.routes.ProcessRoutePayloads
import dev.uhden.ui.home.graph.routes.ProxySettingsRoute
import dev.uhden.ui.home.graph.routes.ReceiveRoute
import dev.uhden.ui.home.graph.routes.ReviewTransactionRoute
import dev.uhden.ui.home.graph.routes.SecureWipeRoute
import dev.uhden.ui.home.graph.routes.SendRoute
import dev.uhden.ui.home.graph.routes.SettingsExportBackUp
import dev.uhden.ui.home.graph.routes.SettingsLogs
import dev.uhden.ui.home.graph.routes.SettingsNodeRoute
import dev.uhden.ui.home.graph.routes.SettingsRoute
import dev.uhden.ui.home.graph.routes.SettingsViewSeedRoute
import dev.uhden.ui.home.graph.routes.SignVerifyRoute
import dev.uhden.ui.home.graph.routes.SubAddressDetailRoute
import dev.uhden.ui.home.graph.routes.SubAddressesRoute
import dev.uhden.ui.home.graph.routes.TransactionDetailRoute
import dev.uhden.ui.home.graph.routes.TransactionsRoute
import dev.uhden.ui.home.settings.DecoySettingsScreen
import dev.uhden.ui.home.settings.ExportBackUp
import dev.uhden.ui.home.settings.LogViewer
import dev.uhden.ui.home.settings.LwsSettingsScreen
import dev.uhden.ui.home.settings.NetworkSettings
import dev.uhden.ui.home.settings.NodeSettings
import dev.uhden.ui.home.settings.ProxySettings
import dev.uhden.ui.home.settings.SecureWipe
import dev.uhden.ui.home.settings.SeedSettingsPage
import dev.uhden.ui.home.settings.SettingsPage
import dev.uhden.ui.home.sign.SignVerifyScreen
import dev.uhden.ui.home.spend.ReviewTransactionScreen
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.util.isIgnoringBatteryOptimizations
import org.koin.compose.koinInject

/**
 * Hosts the bottom-navigation graph and translates lock-screen shortcuts into navigation.
 *
 * The battery-optimization prompt is shown because a foreground wallet sync can be killed
 * by aggressive OEM power management. The dialog is advisory; the app does not require the
 * exemption to function.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@SuppressLint("BatteryLife")
@Composable
fun HomeScreenComposable(
    modifier: Modifier = Modifier,
    mainNavController: NavHostController?,
) {
    val bottomNavController = rememberNavController()
    val context = LocalContext.current
    val navBackStackEntry by bottomNavController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: TransactionsRoute
    val isTopLevelRoute = getRoutes().any { it.getRouteAsString == currentRoute }
    var showBottomNavigation by remember { mutableStateOf(isTopLevelRoute) }
    var showBatteryManagerDialog by remember { mutableStateOf(false) }
    var batteryDialogDismissed by rememberSaveable { mutableStateOf(false) }
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val currentAccount by walletState.accountOwner.collectAsState(null)
    val payloadAllowed = !locked && currentAccount != null

    val startDestination: Any = TransactionsRoute

    LaunchedEffect(Unit) {
        walletState.unlockShortcut.collect { shortcut ->
            when (shortcut) {
                LockScreenShortCut.HOME -> {
                    bottomNavController.navigate(TransactionsRoute) {
                        popUpTo(TransactionsRoute) { inclusive = true }
                        launchSingleTop = true
                    }
                }

                LockScreenShortCut.RECEIVE -> {
                    bottomNavController.navigate(ReceiveRoute) {
                        popUpTo(TransactionsRoute) { inclusive = false }
                        launchSingleTop = true
                    }
                }

                LockScreenShortCut.SEND -> {
                    bottomNavController.navigate(SendRoute()) {
                        popUpTo(TransactionsRoute) { inclusive = false }
                        launchSingleTop = true
                    }
                }
            }
        }
    }

    LaunchedEffect(isTopLevelRoute) {
        showBottomNavigation = isTopLevelRoute
    }

    LaunchedEffect(batteryDialogDismissed) {
        if (!batteryDialogDismissed && !context.isIgnoringBatteryOptimizations()) {
            showBatteryManagerDialog = true
        }
    }

    LaunchedEffect(locked) {
        if (locked) {
            showBatteryManagerDialog = false
            ProcessRoutePayloads.clearWalletPayloads()
        }
    }

    if (showBatteryManagerDialog && !locked) {
        CenteredAlertDialog(
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = {
                batteryDialogDismissed = true
                showBatteryManagerDialog = false
            },
            title = {
                Text(stringResource(R.string.battery_optimization_title))
            },
            text = {
                Text(stringResource(R.string.battery_optimization_message, stringResource(R.string.app_name)))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        try {
                            context.startActivity(intent)
                        } catch (_: ActivityNotFoundException) {
                            // Some vendor builds omit the battery optimization settings screen.
                        }
                        batteryDialogDismissed = true
                        showBatteryManagerDialog = false
                    },
                ) {
                    Text(stringResource(R.string.enable))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        batteryDialogDismissed = true
                        showBatteryManagerDialog = false
                    },
                ) {
                    Text(
                        stringResource(R.string.cancel),
                        style = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.primary),
                    )
                }
            },
            modifier =
                Modifier.border(
                    1.dp,
                    color =
                        MaterialTheme.colorScheme.onBackground.copy(
                            alpha = .2f,
                        ),
                    shape = MaterialTheme.shapes.medium,
                ),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        )
    }

    SharedTransitionLayout {
        Scaffold(
            contentWindowInsets =
                WindowInsets(
                    top = 0.dp,
                    bottom = 0.dp,
                ),
            bottomBar = {
                AnimatedVisibility(
                    visible = showBottomNavigation,
                    enter =
                        slideInVertically(
                            initialOffsetY = { it }, // Slide in from the bottom
                            animationSpec = tween(durationMillis = 500),
                        ),
                    exit =
                        slideOutVertically(
                            targetOffsetY = { it }, // Slide out to the bottom
                            animationSpec = tween(durationMillis = 500),
                        ),
                ) {
                    MainBottomNavigation(
                        currentRoute = currentRoute,
                        onTabSelected = {
                            bottomNavController.navigate(it.route) {
                                popUpTo(bottomNavController.graph.startDestinationId)
                                launchSingleTop = true
                            }
                        },
                    )
                }
            },
        ) { paddingValues ->
            Box(modifier = modifier.padding(0.dp)) {
                NavHost(bottomNavController, startDestination = startDestination, exitTransition = {
                    fadeOut(animationSpec = tween(340))
                }, enterTransition = {
                    fadeIn(animationSpec = tween(340))
                }) {
                    composable<TransactionsRoute> {
                        TransactionScreen(
                            modifier = Modifier.padding(paddingValues),
                            onItemClick = {
                                it.hash?.takeIf { paymentId -> paymentId.isNotBlank() }?.let { paymentId ->
                                    showBottomNavigation = false
                                    bottomNavController.navigate(
                                        TransactionDetailRoute(
                                            token = ProcessRoutePayloads.rememberTransactionDetail(paymentId),
                                        ),
                                    )
                                }
                            },
                            navigateToShortCut = {
                                when (it) {
                                    LockScreenShortCut.HOME -> {}

                                    LockScreenShortCut.RECEIVE -> {
                                        bottomNavController.navigate(ReceiveRoute)
                                    }

                                    LockScreenShortCut.SEND -> {
                                        bottomNavController.navigate(SendRoute())
                                    }
                                }
                            },
                            navigateTo = {
                                if (it is CoinsScreenRoute || it is AccountsRoute ||
                                    it is SignVerifyRoute || it is PayToManyRoute ||
                                    it is DecoySettingsRoute || it is LwsSettingsRoute
                                ) {
                                    showBottomNavigation = false
                                }
                                bottomNavController.navigate(it)
                            },
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedContentScope = this@composable,
                        )
                    }
                    composable<ReceiveRoute> {
                        ReceiveScreen(
                            modifier = Modifier.padding(paddingValues),
                            onBackPress = {
                                bottomNavController.popBackStack()
                            },
                            navigateToSubAddresses = {
                                showBottomNavigation = false
                                bottomNavController.navigate(SubAddressesRoute)
                            },
                        )
                    }
                    composable<TransactionDetailRoute> { navBackStackEntry ->
                        val txDetailRoute = navBackStackEntry.toRoute<TransactionDetailRoute>()
                        val token = txDetailRoute.token
                        val transactionId = if (payloadAllowed) ProcessRoutePayloads.transactionId(token) else null
                        if (transactionId != null) {
                            TransactionDetailScreen(
                                transactionId = transactionId,
                                sharedTransitionScope = this@SharedTransitionLayout,
                                animatedContentScope = this@composable,
                                onBackPress = {
                                    ProcessRoutePayloads.removeTransactionDetail(token)
                                    bottomNavController.popBackStack()
                                },
                                modifier = Modifier.padding(paddingValues),
                            )
                        } else if (!locked) {
                            LaunchedEffect(Unit) {
                                ProcessRoutePayloads.removeTransactionDetail(token)
                                bottomNavController.popBackStack()
                            }
                        }
                    }
                    composable<SendRoute> { backStackEntry ->
                        val sendRoute = backStackEntry.toRoute<SendRoute>()
                        val token = sendRoute.token
                        val paymentUri = if (payloadAllowed) ProcessRoutePayloads.send(token) else null
                        SendScreen(
                            navigateToHome = {
                                ProcessRoutePayloads.removeSend(token)
                                bottomNavController.popBackStack(
                                    route = TransactionsRoute,
                                    inclusive = false,
                                )
                            },
                            navigateToReview = {
                                ProcessRoutePayloads.removeSend(token)
                                bottomNavController.navigate(it)
                            },
                            modifier =
                                Modifier.padding(
                                    bottom = paddingValues.calculateBottomPadding(),
                                ),
                            onBackPress = {
                                ProcessRoutePayloads.removeSend(token)
                                bottomNavController.popBackStack()
                            },
                            paymentUri = paymentUri,
                            onPayToMany = {
                                showBottomNavigation = false
                                bottomNavController.navigate(PayToManyRoute)
                            },
                        )
                    }
                    composable<ReviewTransactionRoute> { backStackEntry ->
                        val reviewRoute = backStackEntry.toRoute<ReviewTransactionRoute>()
                        val token = reviewRoute.token
                        val request = if (payloadAllowed) ProcessRoutePayloads.review(token) else null
                        ReviewTransactionScreen(
                            request,
                            modifier = Modifier.padding(paddingValues),
                            navigateToHome = {
                                ProcessRoutePayloads.removeReview(token)
                                bottomNavController.popBackStack(
                                    route = TransactionsRoute,
                                    inclusive = false,
                                )
                            },
                            onFinished = {
                                ProcessRoutePayloads.removeReview(token)
                                bottomNavController.popBackStack(
                                    route = TransactionsRoute,
                                    inclusive = false,
                                )
                            },
                            onBackPressed = {
                                ProcessRoutePayloads.removeReview(token)
                                bottomNavController.popBackStack()
                            },
                        )
                    }
                    composable<SettingsRoute> {
                        SettingsPage(
                            modifier = Modifier.padding(paddingValues),
                            onBackPress = {
                                showBottomNavigation = true
                                bottomNavController.popBackStack()
                            },
                            navigateTo = {
                                showBottomNavigation = false
                                bottomNavController.navigate(it)
                            },
                        )
                    }
                    composable<AccountsRoute> {
                        AccountsScreen(
                            modifier = Modifier.padding(paddingValues),
                            onBackPress = {
                                showBottomNavigation = true
                                bottomNavController.popBackStack()
                            },
                        )
                    }
                    composable<PayToManyRoute> {
                        PayToManyScreen(
                            modifier = Modifier.padding(paddingValues),
                            onBackPress = {
                                showBottomNavigation = true
                                bottomNavController.popBackStack()
                            },
                            navigateToReview = {
                                showBottomNavigation = false
                                bottomNavController.navigate(it)
                            },
                        )
                    }
                    composable<SignVerifyRoute> {
                        SignVerifyScreen(
                            modifier = Modifier.padding(paddingValues),
                            onBackPress = {
                                showBottomNavigation = true
                                bottomNavController.popBackStack()
                            },
                        )
                    }
                    composable<DecoySettingsRoute> {
                        DecoySettingsScreen(
                            modifier = Modifier.padding(paddingValues),
                            onBackPress = {
                                showBottomNavigation = true
                                bottomNavController.popBackStack()
                            },
                        )
                    }
                    composable<LwsSettingsRoute> {
                        LwsSettingsScreen(
                            modifier = Modifier.padding(paddingValues),
                            onBackPress = {
                                showBottomNavigation = true
                                bottomNavController.popBackStack()
                            },
                        )
                    }
                    composable<SettingsViewSeedRoute> {
                        SeedSettingsPage(
                            onBackPress = {
                                bottomNavController.popBackStack()
                            },
                        )
                    }
                    composable<SettingsExportBackUp> {
                        ExportBackUp(
                            onBackPress = {
                                bottomNavController.popBackStack()
                            },
                        )
                    }
                    composable<SettingsLogs> {
                        LogViewer(
                            onBackPress = {
                                bottomNavController.popBackStack()
                            },
                        )
                    }
                    composable<CoinsScreenRoute> {
                        CoinsScreen(
                            onBackPress = {
                                showBottomNavigation = true
                                bottomNavController.popBackStack()
                            },
                            navigateToSpend = { request ->
                                showBottomNavigation = true
                                bottomNavController.navigate(
                                    SendRoute(ProcessRoutePayloads.rememberSend(request)),
                                )
                            },
                        )
                    }
                    composable<NetworkSettingsRoute> {
                        NetworkSettings(
                            onBackPress = {
                                bottomNavController.popBackStack()
                            },
                            onManageNodes = {
                                bottomNavController.navigate(SettingsNodeRoute)
                            },
                            onManageLws = {
                                bottomNavController.navigate(LwsSettingsRoute)
                            },
                        )
                    }
                    composable<ProxySettingsRoute> {
                        ProxySettings(
                            onBackPress = {
                                bottomNavController.popBackStack()
                            },
                        )
                    }
                    composable<SecureWipeRoute> {
                        SecureWipe(
                            onBackPress = {
                                showBottomNavigation = true
                                bottomNavController.popBackStack()
                            },
                            requestClearScreen = {
                                showBottomNavigation = it
                            },
                            goToHome = {
                                // The wallet that was open is gone. Reopening the process
                                // lets startup decide between the remaining profile's lock
                                // screen and onboarding; navigating to onboarding here would
                                // invite a main wallet to overwrite a surviving decoy.
                                (context as? dev.uhden.ui.MainActivity)?.finishAffinity()
                            },
                        )
                    }
                    composable<SettingsNodeRoute> {
                        NodeSettings(
                            onBackPress = {
                                bottomNavController.popBackStack()
                            },
                        )
                    }
                    composable<SubAddressesRoute> {
                        SubAddressesScreen(
                            onBackPress = {
                                showBottomNavigation = true
                                bottomNavController.popBackStack()
                            },
                            navigateToDetails = { address ->
                                bottomNavController.navigate(
                                    SubAddressDetailRoute(
                                        token = ProcessRoutePayloads.rememberSubaddress(address),
                                    ),
                                )
                            },
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedContentScope = this@composable,
                        )
                    }
                    composable<SubAddressDetailRoute> { backStackEntry ->
                        val token = backStackEntry.toRoute<SubAddressDetailRoute>().token
                        val subAddress = if (payloadAllowed) ProcessRoutePayloads.subaddress(token) else null
                        if (subAddress != null) {
                            SubAddressDetailScreen(
                                subAddress = subAddress,
                                onBackPress = {
                                    ProcessRoutePayloads.removeSubaddress(token)
                                    bottomNavController.popBackStack()
                                },
                                onTransactionClick = {
                                    it.hash?.let { paymentId ->
                                        bottomNavController.navigate(
                                            TransactionDetailRoute(
                                                token = ProcessRoutePayloads.rememberTransactionDetail(paymentId),
                                            ),
                                        )
                                    }
                                },
                                sharedTransitionScope = this@SharedTransitionLayout,
                                animatedContentScope = this@composable,
                            )
                        } else if (!locked) {
                            LaunchedEffect(Unit) {
                                ProcessRoutePayloads.removeSubaddress(token)
                                bottomNavController.popBackStack()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(device = "id:pixel_8")
@Composable
private fun HomeScreenComposablePrev() {
    AnonNeroTheme {
        HomeScreenComposable(mainNavController = null)
    }
}
