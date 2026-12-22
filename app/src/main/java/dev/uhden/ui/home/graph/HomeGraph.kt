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

package dev.uhden.ui.home.graph

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.navigation
import dev.uhden.ui.home.HomeScreenComposable
import dev.uhden.ui.home.LockScreen
import dev.uhden.ui.home.graph.routes.Home
import dev.uhden.ui.home.graph.routes.HomeScreenRoute
import dev.uhden.ui.home.graph.routes.LockScreenRoute

/**
 * Entry graph for an existing wallet. The launch-time status selects Home or PIN entry.
 *
 * This PIN route opens a wallet. The activity hosts a separate overlay for unlocking
 * background sync because that lock can cover any destination in the Home graph.
 */
fun NavGraphBuilder.homeGraph(
    navController: NavHostController,
    startAtHome: Boolean,
) {
    navigation<Home>(
        startDestination = if (startAtHome) HomeScreenRoute() else LockScreenRoute,
    ) {
        composable<HomeScreenRoute> {
            HomeScreenComposable(mainNavController = navController)
        }
        composable<LockScreenRoute> {
            val walletState = org.koin.compose.koinInject<dev.uhden.services.WalletState>()
            LockScreen(
                onUnLocked = { _, shortCut ->
                    navController.navigate(HomeScreenRoute()) {
                        popUpTo(LockScreenRoute) {
                            inclusive = true
                        }
                    }
                    if (shortCut != dev.uhden.ui.home.LockScreenShortCut.HOME) {
                        walletState.emitUnlockShortcut(shortCut)
                    }
                },
            )
        }
    }
}
