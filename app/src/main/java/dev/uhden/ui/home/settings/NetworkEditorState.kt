/*
 * Copyright (c) 2026, David Uhden Collado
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
import androidx.annotation.StringRes
import dev.uhden.R
import dev.uhden.network.NodeNetwork
import dev.uhden.network.TransportConfig
import dev.uhden.network.TransportConfigError
import dev.uhden.network.TransportMode
import dev.uhden.network.parseNetworkPort
import dev.uhden.util.LwsConfig
import dev.uhden.util.WalletProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

/** UI-only values. Invalid input stays in the field and never becomes a different valid endpoint. */
internal data class TransportDraft(
    val mode: TransportMode,
    val network: NodeNetwork?,
    private val hosts: Map<TransportMode, String>,
    private val ports: Map<TransportMode, String>,
) {
    val external: Boolean get() = mode.requiresProxy && !mode.usesEmbeddedTor
    val host: String get() = hosts[mode].orEmpty()
    val port: String get() = ports[mode].orEmpty()
    val destination: NodeNetwork? get() = mode.fixedNodeNetwork ?: network

    fun withHost(input: String) = copy(hosts = hosts + (mode to input))

    fun withPort(input: String) = copy(ports = ports + (mode to input))

    fun validation(saved: TransportConfig): TransportConfigError? =
        when {
            destination == null -> TransportConfigError.CUSTOM_NETWORK_REQUIRED
            else -> proposed(saved).validationError()
        }

    fun candidate(saved: TransportConfig): TransportConfig? =
        if (validation(saved) == null) proposed(saved) else null

    private fun proposed(saved: TransportConfig): TransportConfig =
        saved.copy(
            mode = mode,
            proxyHost = if (external) host else "",
            proxyPort = if (external) parseNetworkPort(port) ?: 0 else 0,
            customNodeNetwork = if (mode == TransportMode.CUSTOM_PROXY && network != null) network else saved.customNodeNetwork,
        )

    companion object {
        fun from(saved: TransportConfig) =
            TransportDraft(
                mode = saved.mode,
                // An absent or broken custom route must not select clearnet on the user's behalf.
                network = saved.customNodeNetwork.takeIf { saved.mode == TransportMode.CUSTOM_PROXY && saved.validationError() == null },
                hosts = mapOf(saved.mode to saved.proxyHost),
                ports = mapOf(saved.mode to (saved.proxyPort.takeIf { it > 0 }?.toString() ?: "")),
            )
    }
}

internal enum class BackendState(
    @StringRes val notice: Int? = null,
) {
    REPAIR_REQUIRED(R.string.network_lws_repair),
    PENDING_ENABLE(R.string.network_lws_enable_restart_required),
    PENDING_DISABLE(R.string.network_lws_disable_restart_required),
    RPC,
    LWS,
}

internal fun backendState(
    saved: LwsConfig?,
    lightWallet: Boolean,
): BackendState =
    when {
        saved == null -> BackendState.REPAIR_REQUIRED
        saved.enabled && !lightWallet -> BackendState.PENDING_ENABLE
        !saved.enabled && lightWallet -> BackendState.PENDING_DISABLE
        saved.enabled -> BackendState.LWS
        else -> BackendState.RPC
    }

/** A missing snapshot means loading. A snapshot with no session blocks both backends. */
internal class BackendSnapshot(
    val profile: WalletProfile,
    val revision: Long,
    val session: LwsConfig?,
)

internal fun backendSnapshots(
    prefs: SharedPreferences,
    profiles: Flow<WalletProfile>,
    revisions: Flow<Long>,
): Flow<BackendSnapshot> =
    combine(profiles, revisions) { profile, revision ->
        withContext(Dispatchers.IO) {
            BackendSnapshot(profile, revision, LwsConfig.loadForSession(prefs, profile))
        }
    }
