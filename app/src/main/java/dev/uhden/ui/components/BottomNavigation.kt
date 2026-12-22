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

package dev.uhden.ui.components

import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.uhden.ui.home.BottomNavigationItem
import dev.uhden.ui.home.getRoutes

val BottomNavHeight = 44.dp

@Composable
fun MainBottomNavigation(
    currentRoute: Any,
    onTabSelected: (BottomNavigationItem) -> Unit,
) {
    var selectedItem by remember { mutableIntStateOf(0) }
    LaunchedEffect(key1 = currentRoute) {
        getRoutes().forEachIndexed { index, bottomNavigationItem ->
            val isSelected =
                if (currentRoute is String) {
                    currentRoute.contains(bottomNavigationItem.getRouteAsString)
                } else {
                    currentRoute == bottomNavigationItem.getRouteAsString
                }
            if (isSelected) {
                selectedItem = index
            }
        }
    }
    val navigationItemColors =
        NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.primary,
            indicatorColor =
                MaterialTheme.colorScheme.primary.copy(
                    alpha = 0.2f,
                ),
            selectedTextColor = MaterialTheme.colorScheme.primary,
        )

    NavigationBar(
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.primary,
    ) {
        getRoutes().forEachIndexed { item, bottomNavigationItem ->
            val isSelected = selectedItem == item
            NavigationBarItem(
                selected = isSelected,
                colors = navigationItemColors,
                onClick = {
                    if (!isSelected) {
                        onTabSelected(bottomNavigationItem)
                    }
                },
                icon = {
                    Icon(
                        bottomNavigationItem.icon,
                        contentDescription = null,
                    )
                },
                label = {
                    Text(
                        bottomNavigationItem.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}
