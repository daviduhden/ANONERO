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

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.ui.home.graph.routes.AccountsRoute
import dev.uhden.ui.home.graph.routes.SettingsRoute
import dev.uhden.ui.home.graph.routes.TransactionsRoute
import dev.uhden.ui.home.graph.routes.WalletHistoryRoute

internal enum class BottomNavigationItem(
    @StringRes val title: Int,
    val icon: ImageVector,
    val route: Any,
) {
    WALLET(R.string.wallet_title, AnonIcons.Home, TransactionsRoute),
    HISTORY(R.string.transactions, AnonIcons.History, WalletHistoryRoute),
    ACCOUNTS(R.string.accounts, Icons.Default.AccountCircle, AccountsRoute),
    SETTINGS(R.string.settings, Icons.Default.Settings, SettingsRoute),
}

/** A payment, review or receipt must be exited explicitly before changing tabs. */
internal fun NavDestination.walletTab(): BottomNavigationItem? =
    when {
        hasRoute<TransactionsRoute>() -> BottomNavigationItem.WALLET
        hasRoute<WalletHistoryRoute>() -> BottomNavigationItem.HISTORY
        hasRoute<AccountsRoute>() -> BottomNavigationItem.ACCOUNTS
        hasRoute<SettingsRoute>() -> BottomNavigationItem.SETTINGS
        else -> null
    }
