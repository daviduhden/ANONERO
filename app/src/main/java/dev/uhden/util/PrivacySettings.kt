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

package dev.uhden.util

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.PersistableBundle
import androidx.core.content.edit
import dev.uhden.network.NodeNetwork
import dev.uhden.network.ProxyEndpoint
import dev.uhden.network.TransportConfig
import dev.uhden.network.TransportEndpoint
import dev.uhden.network.TransportMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File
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

    fun isEnabled(prefs: SharedPreferences): Boolean =
        try {
            prefs.getBoolean(PREFS_STEALTH_MODE, false)
        } catch (_: ClassCastException) {
            // A corrupted privacy preference must not disable redaction.
            true
        }

    fun load(prefs: SharedPreferences) {
        _enabled.value = isEnabled(prefs)
    }

    fun setEnabled(
        prefs: SharedPreferences,
        enabled: Boolean,
    ): Boolean {
        val persisted = prefs.commitEdit { putBoolean(PREFS_STEALTH_MODE, enabled) }
        if (persisted) _enabled.value = enabled
        return persisted
    }

    fun autoLock(prefs: SharedPreferences): Boolean =
        try {
            prefs.getBoolean(PREFS_STEALTH_AUTO_LOCK, true)
        } catch (_: ClassCastException) {
            true
        }

    fun setAutoLock(
        prefs: SharedPreferences,
        enabled: Boolean,
    ): Boolean = prefs.commitEdit { putBoolean(PREFS_STEALTH_AUTO_LOCK, enabled) }

    fun notificationTitle(
        context: Context,
        stealth: Boolean,
    ): String = context.getString(if (stealth) dev.uhden.R.string.private_service_title else dev.uhden.R.string.app_name)

    fun notificationBody(
        context: Context,
        stealth: Boolean,
        normal: String,
    ): String = if (stealth) context.getString(dev.uhden.R.string.private_service_body) else normal

    fun incomingBody(
        context: Context,
        stealth: Boolean,
    ): String = context.getString(if (stealth) dev.uhden.R.string.private_activity_body else dev.uhden.R.string.transaction_received)
}

/** Timed expiry never keeps a copy of the user's text or reads a replacement clip. */
object SecureClipboard {
    private const val EXPIRY_MARKER = "expiry"
    private const val EXPIRY_MARKER_FILE = "clipboard_expiry_marker"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var expiry: Job? = null

    // Security transitions clear unconditionally, even after a process restart.
    @Synchronized
    fun clear(context: Context) {
        val app = context.applicationContext
        expiry?.cancel()
        expiry = null
        if (!access(app) { it.clearPrimaryClip() }) {
            // Keep the marker so recoverPending can finish clearing this app-owned copy
            // when clipboard access becomes available again.
            Timber.tag("SecureClipboard").w("Clipboard clear deferred")
        } // Keep the marker until a foreground owner can verify or replace the clipboard.
    }

    /*
     * Recover an app-owned clipboard copy after process death or a background expiry
     * that could not access the clipboard. Only the transient random marker is persisted;
     * a replaced or unrelated clipboard is never cleared.
     */
    @Synchronized
    fun recoverPending(context: Context) {
        // The in-process timer still owns an unexpired copy.
        if (expiry?.isActive == true) return
        val app = context.applicationContext
        val marker = readPersistedMarker(app) ?: return
        resolveOwnedClip(app, marker)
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
        val previousMarker = readPersistedMarker(app)
        if (!persistMarker(app, marker)) {
            restoreMarker(app, previousMarker)
            return false
        }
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
        if (!access(app) { it.setPrimaryClip(clip) }) {
            restoreMarker(app, previousMarker)
            return false
        }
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
        resolveOwnedClip(app, marker)
    }

    @Synchronized
    private fun resolveOwnedClip(
        app: Context,
        marker: String,
    ) {
        if (readPersistedMarker(app) != marker) return
        try {
            val manager = app.getSystemService(ClipboardManager::class.java) ?: return
            // false can mean denied access while backgrounded as well as an empty
            // clipboard; deleting the marker here would abandon a still-present copy.
            if (!manager.hasPrimaryClip()) return
            // A null description usually means clipboard access is currently denied.
            // Keep the marker so a foreground recovery can finish the cleanup.
            val description = manager.primaryClipDescription ?: return
            val current = description.extras?.getString(EXPIRY_MARKER)
            if (current == marker) manager.clearPrimaryClip()
            // Matching content was cleared, or the user replaced it with a readable clip.
            deletePersistedMarker(app)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            // Keep the marker for a later retry; never log clipboard contents.
        }
    }

    private fun markerFile(app: Context): File = File(app.noBackupFilesDir, EXPIRY_MARKER_FILE)

    private fun readPersistedMarker(app: Context): String? =
        try {
            val file = markerFile(app)
            if (!file.isFile) {
                null
            } else {
                file.readText().takeIf { it.isNotEmpty() }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }

    private fun persistMarker(
        app: Context,
        marker: String,
    ): Boolean =
        try {
            val file = markerFile(app)
            val parent = file.parentFile
            if (parent != null && !parent.isDirectory && !parent.mkdirs()) return false
            file.writeText(marker)
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }

    private fun deletePersistedMarker(app: Context) {
        try {
            val file = markerFile(app)
            if (file.exists()) file.delete()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Marker cleanup must never interrupt a lock, wipe, or expiry.
        }
    }

    private fun restoreMarker(
        app: Context,
        previous: String?,
    ) {
        if (previous == null) {
            deletePersistedMarker(app)
        } else if (!persistMarker(app, previous)) {
            deletePersistedMarker(app)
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

/** Stable validation codes mapped to localized UI strings; technicalMessage is internal. */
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
    TRANSPORT_INVALID("Selected transport configuration is invalid"),
    REMOTE_PROXY_REQUIRES_TLS("TLS is required through a remote custom SOCKS5 proxy"),
}

/** Exact consent approval: the saved baseline, the server and the transport the user saw. */
data class LwsConsentApproval(
    val baseline: LwsConfig,
    val approved: LwsConfig,
    val transport: TransportConfig,
)

/**
 * An endpoint for the monero-lws REST API used by wallet2. Login uses the
 * public address and view key. Requests also reveal scan and transaction metadata.
 * The spend key never leaves the device. The server can still see every incoming
 * transaction, amount, and the approximate timing, and can lie about chain state.
 * Communications use the transport selected in TransportController; the destination
 * network must match that transport and only direct loopback may omit clearnet TLS.
 */
data class LwsConfig(
    val enabled: Boolean,
    val host: String,
    val port: Int,
    val useTls: Boolean = false,
) {
    val network: NodeNetwork get() = NodeNetwork.fromHost(host)

    val address: String
        get() {
            val uriHost = if (':' in host && !host.startsWith("[")) "[$host]" else host
            return "${if (useTls) "https" else "http"}://$uriHost:$port"
        }

    /** The acquired endpoint, wallet and manager must agree before wallet2 may log in. */
    internal fun matchesSession(
        transport: TransportConfig,
        endpoint: TransportEndpoint,
        daemon: String?,
        managerProxy: String,
        walletProxy: String,
    ): Boolean {
        if (!enabled || daemon != address || validate(host, port, useTls) != null || validateTransport(this, transport) != null) {
            return false
        }
        return transport.matchesAppliedProxy(endpoint, managerProxy, walletProxy)
    }

    companion object {
        const val DEFAULT_PORT = 8443
        private val hostLabel = Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?")

        /** Canonical stored host: strip IPv6 brackets and normalize localhost to numeric loopback. */
        fun normalizeHost(host: String): String {
            val trimmed = host.trim()
            val unbracketed =
                if (trimmed.startsWith("[") && trimmed.endsWith("]") && ':' in trimmed) {
                    trimmed.substring(1, trimmed.length - 1).trim()
                } else {
                    trimmed
                }
            return if (unbracketed.equals("localhost", ignoreCase = true)) "127.0.0.1" else unbracketed
        }

        internal fun preferenceKeys(profile: WalletProfile): List<String> =
            if (profile.isDecoy) {
                listOf(PREFS_DECOY_LWS_ENABLED, PREFS_DECOY_LWS_HOST, PREFS_DECOY_LWS_PORT, PREFS_DECOY_LWS_TLS)
            } else {
                // MAIN keeps the legacy key names so installed configurations still load;
                // this does not copy consent to DECOY.
                listOf(PREFS_LWS_ENABLED, PREFS_LWS_HOST, PREFS_LWS_PORT, PREFS_LWS_TLS)
            }

        fun load(
            prefs: SharedPreferences,
            profile: WalletProfile = WalletSession.profile,
        ): LwsConfig {
            val keys = preferenceKeys(profile)
            return try {
                val host = prefs.getString(keys[1], "").orEmpty()
                val loaded =
                    LwsConfig(
                        enabled = prefs.getBoolean(keys[0], false),
                        host = normalizeHost(host),
                        port = prefs.getInt(keys[2], DEFAULT_PORT),
                        useTls = prefs.getBoolean(keys[3], false),
                    )
                // Editor defaults cannot authorize disclosure to a different port or a TLS downgrade.
                if (loaded.enabled && (!keys.all(prefs::contains) || validate(loaded.host, loaded.port, loaded.useTls) != null)) {
                    loaded.copy(enabled = false)
                } else {
                    loaded
                }
            } catch (_: ClassCastException) {
                // Type corruption must not keep a view-key server enabled or crash startup.
                // The user has to enter and save a valid configuration again.
                LwsConfig(enabled = false, host = "", port = DEFAULT_PORT, useTls = false)
            }
        }

        fun save(
            prefs: SharedPreferences,
            config: LwsConfig,
            profile: WalletProfile = WalletSession.profile,
        ) {
            val keys = preferenceKeys(profile)
            val host = normalizeHost(config.host)
            if (config.enabled) {
                require(validate(host, config.port, config.useTls) == null) {
                    "Invalid LWS configuration cannot be persisted"
                }
            }
            val previous = load(prefs, profile)
            val saved =
                prefs.commitEdit {
                    putBoolean(keys[0], config.enabled)
                    putString(keys[1], host)
                    putInt(keys[2], config.port)
                    putBoolean(keys[3], config.useTls)
                }
            if (!saved) {
                // A failed commit may already have changed the in-memory preferences.
                // Restore the saved endpoint fields but force LWS off so a failed write
                // cannot leave view-key disclosure enabled.
                check(
                    prefs.commitEdit {
                        putBoolean(keys[0], false)
                        putString(keys[1], previous.host)
                        putInt(keys[2], previous.port)
                        putBoolean(keys[3], previous.useTls)
                    },
                ) { "Could not disable LWS after write failure" }
                error("Could not persist LWS configuration")
            }
        }

        /*
         * Host is a DNS name, .onion/.i2p address, strict IPv4 or IPv6 literal. No scheme,
         * credentials, path, whitespace or embedded port: the port is a separate field.
         *
         * Returns stable codes; the UI maps them to translated resources and the
         * technical text is only for logs and internal exceptions.
         */
        fun validateHost(host: String): LwsValidationError? {
            val raw = host
            if (raw.isEmpty()) return LwsValidationError.HOST_EMPTY
            if (raw != raw.trim()) return LwsValidationError.HOST_INVALID
            if (raw.length > 253) return LwsValidationError.HOST_TOO_LONG
            if (raw.any { it.isWhitespace() } || raw.contains("://") || raw.contains('/') || raw.contains('@')) {
                return LwsValidationError.HOST_HAS_SCHEME_OR_PORT
            }
            val bracketed = raw.startsWith("[") || raw.endsWith("]")
            val candidate =
                if (bracketed) {
                    if (!(raw.startsWith("[") && raw.endsWith("]"))) {
                        return LwsValidationError.HOST_INVALID
                    }
                    val inner = raw.substring(1, raw.length - 1)
                    if (inner.isEmpty() || ':' !in inner || !ProxyEndpoint.isNumericOrLoopback(inner)) {
                        return LwsValidationError.HOST_INVALID
                    }
                    inner
                } else {
                    raw
                }
            if (':' in candidate) {
                if (!ProxyEndpoint.isNumericOrLoopback(candidate)) {
                    return LwsValidationError.HOST_HAS_SCHEME_OR_PORT
                }
                return null
            }
            if (candidate.length > 253) return LwsValidationError.HOST_TOO_LONG
            val labels = candidate.split('.')
            if (labels.any { !hostLabel.matches(it) }) return LwsValidationError.HOST_INVALID
            val numericTail = labels.lastOrNull()?.all { it in '0'..'9' } == true
            if ((candidate.all { it in '0'..'9' || it == '.' } || numericTail) &&
                !ProxyEndpoint.isNumericOrLoopback(candidate)
            ) {
                return LwsValidationError.HOST_INVALID
            }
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
            validateHost(config.host)?.let { return it }
            validatePort(config.port)?.let { return it }
            if (transport.validationError() != null) {
                return LwsValidationError.TRANSPORT_INVALID
            }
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
            if (transport.mode == TransportMode.CUSTOM_PROXY &&
                !ProxyEndpoint.isLoopback(transport.proxyHost) &&
                !config.useTls
            ) {
                return LwsValidationError.REMOTE_PROXY_REQUIRES_TLS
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
                        normalizeHost(previous.host) != normalizeHost(next.host) ||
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
