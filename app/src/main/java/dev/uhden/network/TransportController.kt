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

package dev.uhden.network

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import dev.uhden.services.TorService
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

private const val SOCKS_PROBE_TIMEOUT_MS = 3_000

/**
 * Identifies an acquired route. The generation invalidates old authorizations when
 * configuration changes or the provider is released. Embedded Tor also checks its
 * listener revision, and VPN mode checks the Android network handle.
 */
internal data class TransportAuthorization(
    val generation: Long,
    val endpoint: TransportEndpoint,
    val torGeneration: Long? = null,
    val vpnNetwork: Network? = null,
) {
    fun matchesState(
        state: TransportState,
        currentGeneration: Long,
    ): Boolean = generation == currentGeneration && state.status == TransportStatus.READY && state.endpoint == endpoint

    fun matchesTor(
        socket: TransportEndpoint.Socks5,
        revision: Long,
    ): Boolean = endpoint == socket && torGeneration == revision

    internal val usesExternalSocks: Boolean
        get() = torGeneration == null && endpoint is TransportEndpoint.Socks5
}

private val I2P_JAVA_PACKAGES =
    listOf(
        "net.i2p.android",
        "net.i2p.android.donate",
        "net.i2p.android.router",
    )

/**
 * One transport provider. Providers only acquire an endpoint; wallet2 is proxied by
 * [dev.uhden.services.AnonWalletHandler], so transport code never talks to the wallet.
 */
interface TransportProvider {
    val mode: TransportMode

    suspend fun acquire(): TransportEndpoint

    fun release()
}

private class EmbeddedTorProvider(
    private val torService: TorService,
) : TransportProvider {
    override val mode: TransportMode = TransportMode.EMBEDDED_TOR
    private var released = false

    override suspend fun acquire(): TransportEndpoint {
        synchronized(this) {
            if (released) throw TransportUnavailableException(TransportFailure.TRANSPORT_CHANGED)
            torService.start()
        }
        val deadline = 60_000L
        var waited = 0L
        while (torService.socks == null) {
            synchronized(this) {
                if (released) throw TransportUnavailableException(TransportFailure.TRANSPORT_CHANGED)
            }
            if (waited >= deadline) {
                throw TransportUnavailableException(TransportFailure.EMBEDDED_TOR_TIMEOUT)
            }
            delay(200)
            waited += 200
        }
        val socket =
            torService.socks
                ?: throw TransportUnavailableException(TransportFailure.TRANSPORT_CHANGED)
        return TransportEndpoint.Socks5(
            ProxyEndpoint(socket.address.value, socket.port.value),
        )
    }

    @Synchronized
    override fun release() {
        released = true
    }
}

private class ExternalSocksProvider(
    override val mode: TransportMode,
    private val config: TransportConfig,
) : TransportProvider {
    override suspend fun acquire(): TransportEndpoint {
        val endpoint =
            config.proxyEndpoint
                ?: throw TransportUnavailableException(TransportFailure.INVALID_CONFIGURATION)
        if (!probeSocks5Proxy(endpoint)) {
            throw TransportUnavailableException(TransportFailure.EXTERNAL_PROXY_UNREACHABLE)
        }
        return TransportEndpoint.Socks5(endpoint)
    }

    override fun release() = Unit
}

private suspend fun probeSocks5Proxy(endpoint: ProxyEndpoint): Boolean =
    withContext(Dispatchers.IO) {
        try {
            Socket().use { socket ->
                // The endpoint is validated as numeric/loopback, so this opens no DNS
                // path and never contacts a Monero node directly.
                socket.connect(InetSocketAddress(endpoint.host, endpoint.port), SOCKS_PROBE_TIMEOUT_MS)
                socket.soTimeout = SOCKS_PROBE_TIMEOUT_MS
                acceptsSocks5WithoutAuthentication(socket.getInputStream(), socket.getOutputStream())
            }
        } catch (_: IOException) {
            false
        }
    }

/**
 * The probe sends only the SOCKS5 method greeting. The caller closes the socket without
 * sending CONNECT, BIND, a destination, or wallet metadata.
 */
internal fun acceptsSocks5WithoutAuthentication(
    input: InputStream,
    output: OutputStream,
): Boolean {
    // RFC 1928: version 5, one offered method, no authentication.
    output.write(byteArrayOf(0x05, 0x01, 0x00))
    output.flush()
    return input.read() == 0x05 && input.read() == 0x00
}

/**
 * Owns the user's connectivity choice and produces the proxy endpoint consumed by the
 * wallet. It deliberately does not expose kmp-tor types.
 *
 * Switching transport releases the previous provider before persisting the new mode.
 * System VPN mode never returns a direct endpoint unless a VPN network is active, and
 * never changes to a direct connection on loss.
 */
class TransportController(
    context: Context,
    private val prefs: SharedPreferences,
    private val torService: TorService,
) {
    private val appContext = context.applicationContext
    private val connectivity =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val vpnBinding =
        VpnProcessBinding(
            activeVpn = ::currentVpnNetwork,
            boundNetwork = { connectivity.boundNetworkForProcess },
            bind = connectivity::bindProcessToNetwork,
        )

    private var activeProfile: WalletProfile = WalletSession.profile
    private val _config = MutableStateFlow(TransportConfig.load(prefs, activeProfile))
    val config: StateFlow<TransportConfig> = _config.asStateFlow()

    @Volatile
    private var monitoringVpn = false
    private var observedVpnNetwork: Network? = null
    private val _state =
        MutableStateFlow(
            TransportState(
                mode = _config.value.mode,
                status = TransportStatus.STOPPED,
                vpnActive = observedVpnNetwork != null,
            ),
        )
    val state: StateFlow<TransportState> = _state.asStateFlow()

    private var provider: TransportProvider? = null
    private var generation = 0L
    private val networkCallback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                synchronized(this@TransportController) {
                    if (network != observedVpnNetwork) refreshVpnState(null)
                }
            }

            override fun onLost(network: Network) {
                synchronized(this@TransportController) {
                    if (network == observedVpnNetwork) refreshVpnState(null)
                }
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) = refreshVpnState(network.takeIf { networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) })
        }

    init {
        synchronized(this) {
            ensureVpnMonitoring()
            refreshVpnState(currentVpnNetwork())
        }
    }

    @Synchronized
    private fun ensureVpnMonitoring(): Boolean {
        if (monitoringVpn) return true
        return try {
            connectivity.registerDefaultNetworkCallback(networkCallback)
            monitoringVpn = true
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            // Refuse direct authorization without loss notifications.
            false
        }
    }

    /**
     * Release the active provider and reload this profile's transport preferences even
     * when it is already selected. Restore uses this after clearing earlier endpoint
     * consent so subsequent node setup and startup see the same configuration.
     */
    @Synchronized
    fun reloadProfile(profile: WalletProfile) {
        release()
        torService.stop()
        torService.clearEventLogs()
        activeProfile = profile
        _config.value = TransportConfig.load(prefs, profile)
        _state.value =
            TransportState(
                mode = _config.value.mode,
                status = TransportStatus.STOPPED,
                vpnActive = hasVpnTransport(),
            )
    }

    /** Switch to the transport preferences belonging to the authenticated profile. */
    @Synchronized
    fun selectProfile(profile: WalletProfile) {
        if (profile == activeProfile) return
        reloadProfile(profile)
    }

    @Synchronized
    fun saveConfig(
        newConfig: TransportConfig,
        profile: WalletProfile,
    ): Result<Unit> {
        if (profile != activeProfile || profile != WalletSession.profile) {
            return Result.failure(CancellationException("Wallet profile changed"))
        }
        val error = newConfig.validationError()
        if (error != null) return Result.failure(IllegalArgumentException(error.name))
        val previous = _config.value
        val transportChanged = previous.requiresProviderRelease(newConfig)
        if (transportChanged) {
            release()
            if (previous.mode.usesEmbeddedTor && !newConfig.mode.usesEmbeddedTor) {
                torService.stop()
            }
        }
        val persisted = runCatching { newConfig.save(prefs, activeProfile) }.getOrDefault(false)
        if (!persisted) {
            // commit can update memory even when its disk write fails. Restore only
            // network configuration; never snapshot the preference map containing secrets.
            val restored = runCatching { previous.save(prefs, activeProfile) }.getOrDefault(false)
            release()
            _state.value =
                TransportState(
                    mode = previous.mode,
                    status = TransportStatus.ERROR,
                    failure = TransportFailure.INVALID_CONFIGURATION,
                    vpnActive = hasVpnTransport(),
                )
            val message =
                if (restored) {
                    "Transport configuration could not be persisted"
                } else {
                    "Transport configuration persistence and restoration failed"
                }
            return Result.failure(IOException(message))
        }
        _config.value = newConfig
        if (transportChanged) {
            _state.value =
                TransportState(
                    mode = newConfig.mode,
                    status = TransportStatus.STOPPED,
                    vpnActive = hasVpnTransport(),
                )
        }
        return Result.success(Unit)
    }

    // Acquisition can suspend while probing or bootstrapping. Only a result for the
    // generation captured before that work may publish route state.
    internal suspend fun authorize(): TransportAuthorization {
        val (current, authorizationGeneration) = synchronized(this) { _config.value to generation }

        fun publish(
            state: TransportState,
            vpnNetwork: Network? = null,
        ) {
            synchronized(this) {
                if (generation != authorizationGeneration || _config.value != current) {
                    throw TransportUnavailableException(TransportFailure.TRANSPORT_CHANGED)
                }
                if (state.endpoint == TransportEndpoint.Direct) {
                    if (vpnNetwork == null || !vpnBinding.pin(vpnNetwork)) {
                        val active = currentVpnNetwork()
                        val failure =
                            when (active) {
                                null -> TransportFailure.VPN_INACTIVE
                                vpnNetwork -> TransportFailure.INTERNAL_ERROR
                                else -> TransportFailure.TRANSPORT_CHANGED
                            }
                        generation++
                        _state.value =
                            state.copy(
                                status = TransportStatus.UNAVAILABLE,
                                endpoint = null,
                                failure = failure,
                                vpnActive = active != null,
                            )
                        throw TransportUnavailableException(failure)
                    }
                    observedVpnNetwork = vpnNetwork
                }
                _state.value = state
            }
        }
        val error = current.validationError()
        if (error != null) {
            publish(
                TransportState(
                    mode = current.mode,
                    status = TransportStatus.ERROR,
                    failure = TransportFailure.INVALID_CONFIGURATION,
                    vpnActive = hasVpnTransport(),
                ),
            )
            throw TransportUnavailableException(TransportFailure.INVALID_CONFIGURATION)
        }

        if (current.mode == TransportMode.I2P_JAVA && !isI2pJavaInstalled()) {
            publish(
                TransportState(
                    mode = current.mode,
                    status = TransportStatus.UNAVAILABLE,
                    failure = TransportFailure.I2P_APP_MISSING,
                    vpnActive = hasVpnTransport(),
                ),
            )
            throw TransportUnavailableException(TransportFailure.I2P_APP_MISSING)
        }
        if (current.mode == TransportMode.SYSTEM_VPN) {
            ensureVpnMonitoring()
            val vpnNetwork = currentVpnNetwork()
            if (vpnNetwork == null) {
                publish(
                    TransportState(
                        mode = current.mode,
                        status = TransportStatus.UNAVAILABLE,
                        failure = TransportFailure.VPN_INACTIVE,
                        vpnActive = false,
                    ),
                )
                throw TransportUnavailableException(TransportFailure.VPN_INACTIVE)
            }
            publish(
                TransportState(
                    mode = current.mode,
                    status = TransportStatus.READY,
                    endpoint = TransportEndpoint.Direct,
                    vpnActive = true,
                ),
                vpnNetwork = vpnNetwork,
            )
            return TransportAuthorization(authorizationGeneration, TransportEndpoint.Direct, vpnNetwork = vpnNetwork)
        }

        val active =
            synchronized(this) {
                if (generation != authorizationGeneration || _config.value != current) {
                    throw TransportUnavailableException(TransportFailure.TRANSPORT_CHANGED)
                }
                // applyProxy has already revoked the wallet's network access.
                // Never unbind on VPN loss, release or callback delivery.
                if (!vpnBinding.clearForProxy()) {
                    generation++
                    _state.value =
                        TransportState(
                            mode = current.mode,
                            status = TransportStatus.ERROR,
                            failure = TransportFailure.INTERNAL_ERROR,
                            vpnActive = hasVpnTransport(),
                        )
                    throw TransportUnavailableException(TransportFailure.INTERNAL_ERROR)
                }
                if (current.mode != TransportMode.EMBEDDED_TOR) {
                    torService.stop()
                }
                provider
                    ?.takeIf { it.mode == current.mode }
                    ?: factory(current).also { provider = it }
            }
        return try {
            val endpoint = active.acquire()
            val torGeneration =
                if (current.mode.usesEmbeddedTor) {
                    val socketEndpoint =
                        (endpoint as? TransportEndpoint.Socks5)?.endpoint
                            ?: throw TransportUnavailableException(TransportFailure.TRANSPORT_CHANGED)
                    if (!isValidLoopbackSocksEndpoint(socketEndpoint.host, socketEndpoint.port)) {
                        throw TransportUnavailableException(TransportFailure.TRANSPORT_CHANGED)
                    }
                    val (socket, revision) = torService.socksSnapshot()
                    if (socket == null ||
                        endpoint != TransportEndpoint.Socks5(ProxyEndpoint(socket.address.value, socket.port.value))
                    ) {
                        throw TransportUnavailableException(TransportFailure.TRANSPORT_CHANGED)
                    }
                    revision
                } else {
                    null
                }
            publish(
                TransportState(
                    mode = current.mode,
                    status = TransportStatus.READY,
                    endpoint = endpoint,
                    vpnActive = hasVpnTransport(),
                ),
            )
            TransportAuthorization(authorizationGeneration, endpoint, torGeneration = torGeneration)
        } catch (e: CancellationException) {
            synchronized(this) {
                if (generation == authorizationGeneration && _config.value == current) {
                    generation++
                    provider?.release()
                    provider = null
                    if (current.mode.usesEmbeddedTor) torService.stop()
                    _state.value =
                        TransportState(
                            mode = current.mode,
                            status = TransportStatus.STOPPED,
                            vpnActive = hasVpnTransport(),
                        )
                }
            }
            throw e
        } catch (e: TransportUnavailableException) {
            if (synchronized(this) { generation != authorizationGeneration || _config.value != current }) throw e
            releaseFailedProvider(authorizationGeneration, current)
            publish(
                TransportState(
                    mode = current.mode,
                    status = TransportStatus.UNAVAILABLE,
                    failure = e.failure,
                    vpnActive = hasVpnTransport(),
                ),
            )
            throw e
        } catch (e: Exception) {
            if (synchronized(this) { generation != authorizationGeneration || _config.value != current }) {
                throw TransportUnavailableException(TransportFailure.TRANSPORT_CHANGED)
            }
            releaseFailedProvider(authorizationGeneration, current)
            publish(
                TransportState(
                    mode = current.mode,
                    status = TransportStatus.ERROR,
                    failure = TransportFailure.INTERNAL_ERROR,
                    vpnActive = hasVpnTransport(),
                ),
            )
            throw TransportUnavailableException(TransportFailure.INTERNAL_ERROR)
        }
    }

    @Synchronized
    private fun releaseFailedProvider(
        authorizationGeneration: Long,
        current: TransportConfig,
    ) {
        if (generation != authorizationGeneration || _config.value != current) return
        provider?.release()
        provider = null
        if (current.mode.usesEmbeddedTor) torService.stop()
    }

    /**
     * Rechecks a route immediately before reusing it for a reconnect. External SOCKS
     * providers are probed again because their listener may have disappeared or been
     * replaced since acquisition. A failed probe invalidates the generation and clears
     * the READY endpoint; the caller must re-authorize through [authorize].
     */
    internal suspend fun revalidate(authorization: TransportAuthorization): Boolean {
        val mode =
            synchronized(this) {
                val current = _state.value
                if (current.mode != _config.value.mode || !authorization.matchesState(current, generation)) {
                    null
                } else {
                    current.mode
                }
            } ?: return false

        if (mode == TransportMode.SYSTEM_VPN || mode == TransportMode.EMBEDDED_TOR) {
            return isCurrent(authorization)
        }
        if (mode == TransportMode.I2P_JAVA && !isI2pJavaInstalled()) {
            invalidateExternalProxyAuthorization(authorization, mode, TransportFailure.I2P_APP_MISSING)
            return false
        }
        if (!authorization.usesExternalSocks) {
            invalidateExternalProxyAuthorization(authorization, mode)
            return false
        }
        val endpoint = (authorization.endpoint as TransportEndpoint.Socks5).endpoint
        val reachable =
            try {
                probeSocks5Proxy(endpoint)
            } catch (cancelled: CancellationException) {
                invalidateExternalProxyAuthorization(authorization, mode)
                throw cancelled
            } catch (_: Exception) {
                false
            }
        if (!reachable) {
            invalidateExternalProxyAuthorization(authorization, mode)
            return false
        }
        val stillCurrent =
            synchronized(this) {
                _config.value.mode == mode &&
                    _state.value.mode == mode &&
                    authorization.matchesState(_state.value, generation)
            }
        return stillCurrent && isCurrent(authorization)
    }

    @Synchronized
    private fun invalidateExternalProxyAuthorization(
        authorization: TransportAuthorization,
        mode: TransportMode,
        failure: TransportFailure = TransportFailure.EXTERNAL_PROXY_UNREACHABLE,
    ) {
        val current = _state.value
        if (current.mode != mode ||
            _config.value.mode != mode ||
            !authorization.matchesState(current, generation)
        ) {
            return
        }
        generation++
        provider?.release()
        provider = null
        _state.value =
            TransportState(
                mode = mode,
                status = TransportStatus.UNAVAILABLE,
                endpoint = null,
                failure = failure,
                vpnActive = hasVpnTransport(),
            )
    }

    @Synchronized
    internal fun isCurrent(authorization: TransportAuthorization): Boolean {
        val current = _state.value
        if (current.mode != _config.value.mode || !authorization.matchesState(current, generation)) {
            return false
        }
        return when (current.mode) {
            TransportMode.SYSTEM_VPN -> {
                vpnBinding.isCurrent(authorization.vpnNetwork)
            }

            TransportMode.EMBEDDED_TOR -> {
                val (socket, revision) = torService.socksSnapshot()
                socket != null &&
                    authorization.matchesTor(TransportEndpoint.Socks5(ProxyEndpoint(socket.address.value, socket.port.value)), revision)
            }

            else -> {
                authorization.endpoint is TransportEndpoint.Socks5
            }
        }
    }

    /** Drops the active endpoint. Callers must re-authorize before the next wallet call. */
    @Synchronized
    fun release() {
        generation++
        provider?.release()
        provider = null
        _state.value =
            TransportState(
                mode = _config.value.mode,
                status = TransportStatus.STOPPED,
                vpnActive = hasVpnTransport(),
            )
    }

    fun isVpnActive(): Boolean = hasVpnTransport()

    /**
     * Detects the official I2P for Android package variants. Package visibility is
     * declared in AndroidManifest.xml; this never starts or configures the app.
     */
    @Suppress("DEPRECATION")
    fun isI2pJavaInstalled(): Boolean =
        I2P_JAVA_PACKAGES.any { packageName ->
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    appContext.packageManager.getPackageInfo(
                        packageName,
                        android.content.pm.PackageManager.PackageInfoFlags
                            .of(0),
                    )
                } else {
                    appContext.packageManager.getPackageInfo(packageName, 0)
                }
            }.isSuccess
        }

    /** Forget every in-memory route after a wipe removed the persisted network settings. */
    @Synchronized
    fun resetForWipe() {
        release()
        torService.stop()
        torService.clearEventLogs()
        activeProfile = WalletSession.profile
        _config.value = TransportConfig.load(prefs, activeProfile)
        _state.value =
            TransportState(
                mode = _config.value.mode,
                status = TransportStatus.STOPPED,
                vpnActive = hasVpnTransport(),
            )
    }

    @Synchronized
    fun dispose() {
        val registered = monitoringVpn
        monitoringVpn = false
        release()
        if (registered) connectivity.unregisterNetworkCallback(networkCallback)
    }

    private fun factory(config: TransportConfig): TransportProvider =
        when (config.mode) {
            TransportMode.EMBEDDED_TOR -> {
                EmbeddedTorProvider(torService)
            }

            TransportMode.ORBOT,
            TransportMode.INVIZIBLE_TOR,
            TransportMode.I2PD,
            TransportMode.INVIZIBLE_I2P,
            TransportMode.I2P_JAVA,
            TransportMode.CUSTOM_PROXY,
            -> {
                ExternalSocksProvider(config.mode, config)
            }

            TransportMode.SYSTEM_VPN -> {
                throw TransportUnavailableException(TransportFailure.VPN_INACTIVE)
            }
        }

    private fun hasVpnTransport(): Boolean = currentVpnNetwork() != null

    private fun currentVpnNetwork(): Network? {
        if (!monitoringVpn) return null
        return try {
            val network = connectivity.activeNetwork ?: return null
            val capabilities = connectivity.getNetworkCapabilities(network) ?: return null
            network.takeIf { capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            null
        }
    }

    @Synchronized
    private fun refreshVpnState(network: Network?) {
        if (!monitoringVpn) return
        val previousNetwork = observedVpnNetwork
        observedVpnNetwork = network
        val current = _state.value
        if (current.mode == TransportMode.SYSTEM_VPN &&
            network != previousNetwork && (current.vpnActive || current.endpoint != null)
        ) {
            generation++
            if (network != null) {
                _state.value =
                    current.copy(
                        status = TransportStatus.UNAVAILABLE,
                        endpoint = null,
                        failure = TransportFailure.TRANSPORT_CHANGED,
                        vpnActive = true,
                    )
                return
            }
        }
        _state.value = current.observeVpn(network != null)
    }
}
