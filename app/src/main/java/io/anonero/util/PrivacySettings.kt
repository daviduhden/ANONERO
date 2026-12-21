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

package io.anonero.util

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.PersistableBundle
import androidx.core.content.edit
import io.anonero.network.NodeNetwork
import io.anonero.network.ProxyEndpoint
import io.anonero.network.TransportConfig
import io.anonero.network.TransportMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Reduces casual visual and notification exposure. It is not an anonymity guarantee:
 * the Android system, screen-capture-privileged apps, a rooted device, or a forensic
 * image can still observe much of what the app does. FLAG_SECURE (set unconditionally in
 * MainActivity) is the actual protection for the recents thumbnail and screenshots.
 */
object StealthMode {
    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled

    fun isEnabled(prefs: SharedPreferences): Boolean = prefs.getBoolean(PREFS_STEALTH_MODE, false)

    fun load(prefs: SharedPreferences) {
        _enabled.value = isEnabled(prefs)
    }

    fun setEnabled(
        prefs: SharedPreferences,
        enabled: Boolean,
    ) {
        prefs.edit { putBoolean(PREFS_STEALTH_MODE, enabled) }
        _enabled.value = enabled
    }

    fun autoLock(prefs: SharedPreferences): Boolean = prefs.getBoolean(PREFS_STEALTH_AUTO_LOCK, true)

    fun setAutoLock(
        prefs: SharedPreferences,
        enabled: Boolean,
    ) = prefs.edit { putBoolean(PREFS_STEALTH_AUTO_LOCK, enabled) }

    fun notificationTitle(
        context: Context,
        stealth: Boolean,
    ): String = context.getString(if (stealth) io.anonero.R.string.private_service_title else io.anonero.R.string.app_name)

    fun notificationBody(
        context: Context,
        stealth: Boolean,
        normal: String,
    ): String = if (stealth) context.getString(io.anonero.R.string.private_service_body) else normal

    fun incomingBody(
        context: Context,
        stealth: Boolean,
    ): String = context.getString(if (stealth) io.anonero.R.string.private_activity_body else io.anonero.R.string.transaction_received)
}

/** Timed expiry never keeps a copy of the user's text or reads a replacement clip. */
object SecureClipboard {
    private const val EXPIRY_MARKER = "expiry"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var expiry: Job? = null

    // Security transitions clear unconditionally, even after a process restart.
    @Synchronized
    fun clear(context: Context) {
        if (access(context) { it.clearPrimaryClip() }) {
            expiry?.cancel()
            expiry = null
        }
    }

    @Synchronized
    fun copy(
        context: Context,
        text: String,
        clearAfterMs: Long = 60_000L,
    ): Boolean {
        if (text.isEmpty() || clearAfterMs <= 0) return false
        val app = context.applicationContext
        val marker = UUID.randomUUID().toString()
        val clip = ClipData.newPlainText("", text)
        clip.description.extras =
            PersistableBundle().apply {
                val sensitiveKey =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        ClipDescription.EXTRA_IS_SENSITIVE
                    } else {
                        "android.content.extra.IS_SENSITIVE"
                    }
                putBoolean(sensitiveKey, true)
                putString(EXPIRY_MARKER, marker)
            }
        if (!access(app) { it.setPrimaryClip(clip) }) return false
        expiry?.cancel()
        expiry =
            scope.launch {
                delay(clearAfterMs)
                expire(app, marker)
            }
        return true
    }

    @Synchronized
    private fun expire(
        app: Context,
        marker: String,
    ) {
        access(app) { manager ->
            val current = manager.primaryClipDescription?.extras?.getString(EXPIRY_MARKER)
            if (current == marker) manager.clearPrimaryClip()
        }
    }

    private inline fun access(
        context: Context,
        action: (ClipboardManager) -> Unit,
    ): Boolean =
        try {
            val manager = context.getSystemService(ClipboardManager::class.java)
            if (manager == null) {
                false
            } else {
                action(manager)
                true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            // Access may be denied or the clipboard service unavailable. Never log the clip.
            false
        }
}

/**
 * A Monero light-wallet server compatible with the MyMonero/LWS REST API that wallet2
 * speaks in light-wallet mode. Only the wallet's view key and public address are sent;
 * the spend key never leaves the device. The server can still see every incoming
 * transaction, amount, and the approximate timing, and can lie about chain state.
 * Communications use the transport selected in TransportController; the destination
 * network must match that transport and only direct loopback may omit clearnet TLS.
 */
enum class LwsValidationError(
    val technicalMessage: String,
) {
    HOST_EMPTY("Host cannot be empty"),
    HOST_TOO_LONG("Host is too long"),
    HOST_HAS_SCHEME_OR_PORT("Enter only the host name, without scheme, path or port"),
    HOST_INVALID("Invalid host name"),
    PORT_RANGE("Port must be between 1 and 65535"),
    NETWORK_MISMATCH("LWS destination does not match the selected transport network"),
    CLEARNET_REQUIRES_TLS("Clearnet LWS requires TLS except for system VPN loopback"),
}

data class LwsConfig(
    val enabled: Boolean,
    val host: String,
    val port: Int,
    val useTls: Boolean = false,
) {
    val network: NodeNetwork get() = NodeNetwork.fromHost(host)

    val address: String get() = "${if (useTls) "https" else "http"}://$host:$port"

    companion object {
        const val DEFAULT_PORT = 8443
        private val hostLabel = Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?")

        internal fun preferenceKeys(profile: WalletProfile): List<String> =
            if (profile.isDecoy) {
                listOf(PREFS_DECOY_LWS_ENABLED, PREFS_DECOY_LWS_HOST, PREFS_DECOY_LWS_PORT, PREFS_DECOY_LWS_TLS)
            } else {
                // Preserve installed MAIN configurations without copying their consent.
                listOf(PREFS_LWS_ENABLED, PREFS_LWS_HOST, PREFS_LWS_PORT, PREFS_LWS_TLS)
            }

        fun load(
            prefs: SharedPreferences,
            profile: WalletProfile = WalletSession.profile,
        ): LwsConfig {
            val keys = preferenceKeys(profile)
            return LwsConfig(
                enabled = prefs.getBoolean(keys[0], false),
                host = prefs.getString(keys[1], "").orEmpty().trim(),
                port = prefs.getInt(keys[2], DEFAULT_PORT),
                useTls = prefs.getBoolean(keys[3], false),
            )
        }

        fun save(
            prefs: SharedPreferences,
            config: LwsConfig,
            profile: WalletProfile = WalletSession.profile,
        ) {
            val keys = preferenceKeys(profile)
            val saved =
                prefs.commitEdit {
                    putBoolean(keys[0], config.enabled)
                    putString(keys[1], config.host)
                    putInt(keys[2], config.port)
                    putBoolean(keys[3], config.useTls)
                }
            if (!saved) {
                // A failed commit may already have changed the in-memory preferences.
                check(prefs.commitEdit { putBoolean(keys[0], false) }) { "Could not disable LWS after write failure" }
                error("Could not persist LWS configuration")
            }
        }

        /*
         * Host is a DNS name, .onion address, or IPv4 literal. No scheme, credentials,
         * path, whitespace or embedded port: the port is a separate, validated field.
         *
         * Returns stable codes; the UI maps them to translated resources and the
         * technical text is only for logs and internal exceptions.
         */
        fun validateHost(host: String): LwsValidationError? {
            val h = host.trim()
            if (h.isEmpty()) return LwsValidationError.HOST_EMPTY
            if (h.length > 253) return LwsValidationError.HOST_TOO_LONG
            if (h.contains("://") || h.contains('/') || h.contains('@') || h.contains(' ') ||
                h.contains(':')
            ) {
                return LwsValidationError.HOST_HAS_SCHEME_OR_PORT
            }
            if (h.split('.').any { !hostLabel.matches(it) }) return LwsValidationError.HOST_INVALID
            return null
        }

        fun validatePort(port: Int): LwsValidationError? = if (port !in 1..65535) LwsValidationError.PORT_RANGE else null

        fun validate(
            host: String,
            port: Int,
            useTls: Boolean = false,
        ): LwsValidationError? = validateHost(host) ?: validatePort(port) ?: clearnetTlsError(host, useTls)

        fun validateTransport(
            config: LwsConfig,
            transport: TransportConfig,
        ): LwsValidationError? {
            if (config.network != transport.nodeNetwork) {
                return LwsValidationError.NETWORK_MISMATCH
            }
            if (config.network == NodeNetwork.CLEARNET &&
                !config.useTls &&
                // SOCKS loopback belongs to the proxy, possibly on a different device.
                (transport.mode != TransportMode.SYSTEM_VPN || !isLocalHost(config.host))
            ) {
                return LwsValidationError.CLEARNET_REQUIRES_TLS
            }
            return null
        }

        /**
         * A new enabled server causes the view key to be disclosed to a different
         * operator. Re-saving the same server, or disabling LWS, needs no consent.
         */
        fun requiresConsent(
            previous: LwsConfig,
            next: LwsConfig,
        ): Boolean =
            next.enabled &&
                (
                    !previous.enabled ||
                        previous.host != next.host ||
                        previous.port != next.port ||
                        previous.useTls != next.useTls
                )

        fun isLocalHost(host: String): Boolean = ProxyEndpoint.isLoopback(host)

        private fun clearnetTlsError(
            host: String,
            useTls: Boolean,
        ): LwsValidationError? =
            if (NodeNetwork.fromHost(host) == NodeNetwork.CLEARNET &&
                !useTls &&
                !isLocalHost(host)
            ) {
                LwsValidationError.CLEARNET_REQUIRES_TLS
            } else {
                null
            }
    }
}
