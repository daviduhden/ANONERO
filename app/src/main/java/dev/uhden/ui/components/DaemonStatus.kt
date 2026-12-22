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

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.uhden.R
import dev.uhden.model.Wallet
import dev.uhden.ui.theme.SuccessColor

@Composable
fun DaemonStatus(
    connectionStatus: Wallet.ConnectionStatus?,
    modifier: Modifier = Modifier,
) {
    val color: Color =
        when (connectionStatus) {
            null -> {
                MaterialTheme.colorScheme.primary
            }

            Wallet.ConnectionStatus.ConnectionStatus_Disconnected -> {
                MaterialTheme.colorScheme.error
            }

            Wallet.ConnectionStatus.ConnectionStatus_Connected -> {
                SuccessColor
            }

            Wallet.ConnectionStatus.ConnectionStatus_WrongVersion -> {
                MaterialTheme.colorScheme.error
            }
        }

    val statusLabel =
        stringResource(
            when (connectionStatus) {
                null -> R.string.node_status_checking
                Wallet.ConnectionStatus.ConnectionStatus_Disconnected -> R.string.node_status_disconnected
                Wallet.ConnectionStatus.ConnectionStatus_Connected -> R.string.node_status_connected
                Wallet.ConnectionStatus.ConnectionStatus_WrongVersion -> R.string.node_status_wrong_version
            },
        )
    val animatedColor by animateColorAsState(
        color,
        label = "color",
    )
    Box(modifier = modifier.semantics { contentDescription = statusLabel }) {
        Box(
            modifier =
                Modifier
                    .size(12.dp)
                    .background(animatedColor, shape = CircleShape),
        )
    }
}
