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
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import dev.uhden.ui.home.BottomNavigationItem

@Composable
internal fun MainBottomNavigation(
    selected: BottomNavigationItem,
    onTabSelected: (BottomNavigationItem) -> Unit,
) {
    NavigationBar {
        BottomNavigationItem.entries.forEach { item ->
            NavigationBarItem(
                selected = item == selected,
                onClick = { if (selected != item) onTabSelected(item) },
                icon = {
                    // The visible label already names this action for accessibility.
                    Icon(item.icon, contentDescription = null)
                },
                label = {
                    Text(
                        text = stringResource(item.title),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}
