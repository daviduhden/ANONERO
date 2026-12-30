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

package dev.uhden.services

import android.content.SharedPreferences
import androidx.core.content.edit
import dev.uhden.AnonConfig
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.model.node.DaemonInfo
import dev.uhden.model.node.Node
import dev.uhden.model.node.NodeFields
import dev.uhden.network.NodeSelectionPolicy
import dev.uhden.network.ProxyEndpoint
import dev.uhden.network.TransportAuthorization
import dev.uhden.network.TransportConfig
import dev.uhden.network.TransportController
import dev.uhden.network.TransportEndpoint
import dev.uhden.network.TransportMode
import dev.uhden.network.TransportStatus
import dev.uhden.store.NodesRepository
import dev.uhden.util.KeyStoreHelper
import dev.uhden.util.LwsConfig
import dev.uhden.util.LwsConsentApproval
import dev.uhden.util.PREFS_PIN_HASH
import dev.uhden.util.PinHash
import dev.uhden.util.WalletKey
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletProfileStore
import dev.uhden.util.WalletSession
import dev.uhden.util.commitEdit
import dev.uhden.util.nodePreferenceKey
import dev.uhden.util.safeBoolean
import dev.uhden.util.safeInt
import dev.uhden.util.safeLong
import dev.uhden.util.safeString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

class InvalidPin : Exception("invalid pin")

private const val TAG = "AnonWalletHandler"

class UnableToCloseWallet : Exception()

class UnableToWipeWallet : Exception()

enum class WalletStartupOutcome {
    READY,
    READY_OFFLINE,
    FAILED,
}

enum class LwsSettingsFailure {
    SESSION_CHANGED,
    CONSENT_REQUIRED,
    CONFIG_CHANGED,
    TRANSPORT_CHANGED,
    PROFILE_BUSY,
    PERSIST_FAILED,
}

class LwsSettingsException(
    val failure: LwsSettingsFailure,
    cause: Throwable? = null,
) : Exception(failure.name, cause)

/**
 * Coordinates wallet profile selection and the managed wallet's lifecycle.
 *
 * This class is the boundary between UI intent and wallet2: it resolves a PIN to a
 * [WalletProfile], opens the corresponding wallet (or the decoy), applies the proxy,
 * configures the daemon and LWS, starts refresh/background sync, and wipes the active
 * profile. It deliberately keeps the live wallet in [WalletManager] rather than owning a
 * second handle.
 *
 * See the repository `AGENTS.md` for the security invariants. The important local rules
 * are: fail closed on a missing Keystore secret, never cross profiles, and never
 * initialize/connect a wallet without applying its network policy first.
 */
class AnonWalletHandler(
    private val prefs: SharedPreferences,
    private val walletState: WalletState,
    private val torService: TorService,
    private val transportController: TransportController,
    private val nodesRepository: NodesRepository,
) {
    // startService/reapply perform blocking wallet2, file, and proxy operations. Use the
    // IO pool, not Default, so they cannot starve CPU-bound coroutines.
    private val _scope = CoroutineScope(Dispatchers.IO) + SupervisorJob()

    // Network transitions may take transportApplyMutex while holding walletNetworkMutex.
    // Provider-loss observers take only transportApplyMutex. Background-sync lock
    // transitions share these same locks through WalletState.
    private val transportApplyMutex = walletState.transportApplyMutex
    private val walletNetworkMutex = walletState.walletNetworkMutex

    private data class AppliedTransport(
        val wallet: Wallet,
        val profile: WalletProfile,
        val authorization: TransportAuthorization,
        val transport: TransportConfig,
        val lws: LwsConfig,
    )

    private data class EmbeddedTorRecovery(
        val wallet: Wallet,
        val profile: WalletProfile,
        val transport: TransportConfig,
        val lws: LwsConfig,
    )

    @Volatile
    private var appliedTransport: AppliedTransport? = null

    @Volatile
    private var embeddedTorRecovery: EmbeddedTorRecovery? = null

    val scope get() = _scope

    init {
        walletState.isTransportApplied = ::hasAppliedTransport
        walletState.disposePendingDraft = {
            // Provider loss can raise a fault under transportApplyMutex alone. Never
            // free a handle in use by a payment, or take the two locks in reverse.
            val wallet = WalletManager.instance?.wallet
            val profile = WalletSession.profile
            if (wallet != null) {
                scope.launch {
                    walletNetworkMutex.withLock {
                        if (WalletManager.instance?.wallet === wallet && WalletSession.profile == profile &&
                            walletState.backgroundSyncFaulted
                        ) {
                            wallet.disposePendingTransaction()
                        }
                    }
                }
            }
        }
        scope.launch {
            torService.socksFlow.collect { socket ->
                if (!transportController.config.value.mode.usesEmbeddedTor) {
                    if (embeddedTorRecovery != null) pauseAfterTransportLoss()
                    return@collect
                }
                pauseAfterTransportLoss()
                if (socket != null && embeddedTorRecovery != null) {
                    scope.launch { recoverAfterEmbeddedTorRestart() }
                }
            }
        }
        scope.launch {
            transportController.state.collect { pauseAfterTransportLoss() }
        }
    }

    private suspend fun pauseAfterTransportLoss() {
        transportApplyMutex.withLock {
            val applied = appliedTransport
            if (applied == null) {
                val recovery = embeddedTorRecovery ?: return
                val config = transportController.config.value
                val state = transportController.state.value
                val lws = LwsConfig.loadForSession(prefs, recovery.profile)
                if (!config.mode.usesEmbeddedTor ||
                    !config.sameRoute(recovery.transport) ||
                    lws != recovery.lws ||
                    state.mode != config.mode ||
                    state.status != TransportStatus.READY ||
                    WalletManager.instance?.wallet !== recovery.wallet ||
                    WalletSession.profile != recovery.profile
                ) {
                    embeddedTorRecovery = null
                }
                return
            }
            if (transportController.isCurrent(applied.authorization)) return
            val config = transportController.config.value
            val state = transportController.state.value
            val canRecover =
                applied.transport.mode.usesEmbeddedTor &&
                    applied.authorization.endpoint is TransportEndpoint.Socks5 &&
                    config.mode.usesEmbeddedTor &&
                    config.sameRoute(applied.transport) &&
                    LwsConfig.loadForSession(prefs, applied.profile) == applied.lws &&
                    state.mode == config.mode &&
                    state.status == TransportStatus.READY &&
                    state.endpoint == applied.authorization.endpoint &&
                    WalletManager.instance?.wallet === applied.wallet &&
                    WalletSession.profile == applied.profile &&
                    !walletState.backgroundSync &&
                    !walletState.backgroundSyncRunning &&
                    !walletState.backgroundSyncFaulted
            appliedTransport = null
            embeddedTorRecovery =
                if (canRecover) {
                    EmbeddedTorRecovery(
                        applied.wallet,
                        applied.profile,
                        applied.transport,
                        applied.lws,
                    )
                } else {
                    null
                }
            val wallet = applied.wallet
            if (WalletManager.instance?.wallet !== wallet || WalletSession.profile != applied.profile) return
            walletState.revokeNetwork(wallet)
        }
    }

    private suspend fun recoverAfterEmbeddedTorRestart() {
        val target =
            transportApplyMutex.withLock {
                val pending = embeddedTorRecovery ?: return
                val manager = WalletManager.instance
                val config = transportController.config.value
                val lws = LwsConfig.loadForSession(prefs, pending.profile)
                val state = transportController.state.value
                val stillValid =
                    config.mode.usesEmbeddedTor &&
                        config.sameRoute(pending.transport) &&
                        lws == pending.lws &&
                        state.mode == config.mode &&
                        state.status == TransportStatus.READY &&
                        manager?.wallet === pending.wallet &&
                        WalletSession.profile == pending.profile &&
                        !walletState.backgroundSync &&
                        !walletState.backgroundSyncRunning &&
                        !walletState.backgroundSyncFaulted &&
                        torService.socks != null
                embeddedTorRecovery = null
                if (!stillValid) return
                pending
            }

        val manager = WalletManager.instance ?: return
        walletNetworkMutex.withLock {
            val config = transportController.config.value
            val lws = LwsConfig.loadForSession(prefs, target.profile)
            val state = transportController.state.value
            val stillValid =
                WalletManager.instance === manager &&
                    manager.wallet === target.wallet &&
                    WalletSession.profile == target.profile &&
                    appliedTransport == null &&
                    config.mode.usesEmbeddedTor &&
                    config.sameRoute(target.transport) &&
                    lws == target.lws &&
                    state.mode == config.mode &&
                    state.status == TransportStatus.READY &&
                    torService.socks != null &&
                    !walletState.backgroundSync &&
                    !walletState.backgroundSyncRunning &&
                    !walletState.backgroundSyncFaulted
            if (!stillValid) return
            try {
                startCurrentWalletService(manager, target.wallet, target.profile)
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) { failClosedEmbeddedTorRecovery(target) }
                throw cancelled
            } catch (_: Exception) {
                failClosedEmbeddedTorRecovery(target)
                Timber.tag(TAG).w("Embedded Tor transport recovery failed")
            }
        }
    }

    private suspend fun failClosedEmbeddedTorRecovery(target: EmbeddedTorRecovery) {
        transportApplyMutex.withLock {
            embeddedTorRecovery = null
            val applied = appliedTransport
            if (applied != null && applied.wallet === target.wallet && applied.profile == target.profile) {
                appliedTransport = null
            }
            if (WalletManager.instance?.wallet !== target.wallet || WalletSession.profile != target.profile) return
            walletState.revokeNetwork(target.wallet)
        }
    }

    /** Serialize listener reconnects with route, LWS and profile mutations. */
    private suspend fun reconnectCurrentWallet(
        wallet: Wallet,
        profile: WalletProfile,
    ) = walletNetworkMutex.withLock {
        if (WalletManager.instance?.wallet !== wallet || WalletSession.profile != profile) return@withLock
        val applied = appliedTransport
        if (applied == null || applied.wallet !== wallet || applied.profile != profile) {
            failClosedReconnect(wallet, profile)
            return@withLock
        }
        if (!reconnectRouteCurrent(wallet, profile, applied)) {
            failClosedReconnect(wallet, profile)
            return@withLock
        }
        val transport = transportController.config.value
        val lws = LwsConfig.loadForSession(prefs, profile)
        val revalidated =
            try {
                transportController.revalidate(applied.authorization)
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) { failClosedReconnect(wallet, profile) }
                throw cancelled
            } catch (_: Exception) {
                false
            }
        if (!transport.sameRoute(applied.transport) ||
            lws != applied.lws ||
            !revalidated ||
            !reconnectRouteCurrent(wallet, profile, applied)
        ) {
            failClosedReconnect(wallet, profile)
            return@withLock
        }
        val lightWallet = wallet.isLightWallet
        try {
            check(wallet.setTrustedDaemon(false)) { "Could not apply daemon trust policy" }
            check(wallet.init(0, lightWallet = lightWallet)) { "Wallet initialization failed" }
            checkReconnectRouteCurrent(wallet, profile, applied)
            if (lightWallet) {
                // Login must succeed after every init before refresh is restarted.
                requireLwsSession(wallet)
                wallet.setOffline(false)
                checkReconnectRouteCurrent(wallet, profile, applied)
                requireLwsSession(wallet)
                check(wallet.loginToUntrustedLws()) { "LWS login failed" }
                requireLwsSession(wallet)
            } else {
                // Reconnect must never inherit an earlier key image approval.
                check(wallet.setTrustedDaemon(false)) { "Could not apply daemon trust policy" }
            }
            checkReconnectRouteCurrent(wallet, profile, applied)
            wallet.startRefresh()
            walletState.update()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { failClosedReconnect(wallet, profile) }
            throw cancelled
        } catch (_: Exception) {
            failClosedReconnect(wallet, profile)
            Timber.tag(TAG).w("Wallet reconnect failed; refresh paused")
        }
    }

    private fun reconnectRouteCurrent(
        wallet: Wallet,
        profile: WalletProfile,
        applied: AppliedTransport,
    ): Boolean =
        WalletManager.instance?.wallet === wallet &&
            WalletSession.profile == profile &&
            appliedTransport === applied &&
            !walletState.offline &&
            !walletState.backgroundSyncFaulted &&
            transportController.config.value.sameRoute(applied.transport) &&
            LwsConfig.loadForSession(prefs, profile) == applied.lws &&
            transportController.isCurrent(applied.authorization)

    private fun checkReconnectRouteCurrent(
        wallet: Wallet,
        profile: WalletProfile,
        applied: AppliedTransport,
    ) {
        check(reconnectRouteCurrent(wallet, profile, applied)) { "Wallet transport changed during reconnect" }
    }

    private suspend fun failClosedReconnect(
        wallet: Wallet,
        profile: WalletProfile,
    ) {
        transportApplyMutex.withLock { revokeWalletTransportLocked(wallet, profile) }
    }

    internal suspend fun failClosedWalletRoute(
        wallet: Wallet,
        profile: WalletProfile,
    ) {
        transportApplyMutex.withLock { revokeWalletTransportLocked(wallet, profile) }
    }

    /** Caller holds transportApplyMutex. Preserve a still-valid embedded Tor recovery. */
    private fun revokeWalletTransportLocked(
        wallet: Wallet,
        profile: WalletProfile,
    ) {
        if (WalletManager.instance?.wallet !== wallet || WalletSession.profile != profile) return
        val applied = appliedTransport
        if (applied != null && applied.wallet === wallet && applied.profile == profile) {
            appliedTransport = null
        }
        val recovery = embeddedTorRecovery
        if (recovery != null) {
            val config = transportController.config.value
            val state = transportController.state.value
            val validRecovery =
                recovery.wallet === wallet &&
                    recovery.profile == profile &&
                    config.mode.usesEmbeddedTor &&
                    config.sameRoute(recovery.transport) &&
                    LwsConfig.loadForSession(prefs, recovery.profile) == recovery.lws &&
                    state.mode == TransportMode.EMBEDDED_TOR &&
                    state.status == TransportStatus.READY &&
                    torService.socks != null &&
                    !walletState.backgroundSync &&
                    !walletState.backgroundSyncRunning &&
                    !walletState.backgroundSyncFaulted
            if (!validRecovery) embeddedTorRecovery = null
        }
        walletState.revokeNetwork(wallet)
    }

    private fun hasAppliedTransport(wallet: Wallet): Boolean {
        if (walletState.backgroundSyncFaulted) return false
        val applied = appliedTransport ?: return false
        return applied.wallet === wallet && WalletManager.instance?.wallet === wallet &&
            WalletSession.profile == applied.profile && transportController.isCurrent(applied.authorization)
    }

    /** Capture only the credential-free URL and the exact live authorization. */
    internal suspend fun keyImageTarget(wallet: Wallet): KeyImageApproval? =
        walletNetworkMutex.withLock {
            val applied = appliedTransport ?: return@withLock null
            val manager = WalletManager.instance ?: return@withLock null
            val owner = walletState.accountOwner.value ?: return@withLock null
            val url = manager.getDaemonAddress()?.takeIf { it.isNotBlank() } ?: return@withLock null
            val target =
                KeyImageApproval(url) {
                    appliedTransport === applied && hasAppliedTransport(wallet) &&
                        owner.wallet === wallet && walletState.isCurrentAccount(owner) &&
                        wallet.isInitialized && !wallet.isLightWallet && !walletState.offline &&
                        walletState.connectionStatusValue == Wallet.ConnectionStatus.ConnectionStatus_Connected &&
                        !applied.lws.enabled && LwsConfig.loadForSession(prefs, applied.profile) == applied.lws &&
                        manager === WalletManager.instance && manager.getDaemonAddress() == url &&
                        transportController.config.value.sameRoute(applied.transport) &&
                        applied.transport.matchesAppliedProxy(applied.authorization.endpoint, manager.proxy, wallet.appliedProxy)
                }
            target.takeIf { it.isCurrent() }
        }

    /** Reject new network operations when the wallet has no current applied endpoint. */
    fun requireAppliedTransport(wallet: Wallet) {
        check(!walletState.offline) { "Wallet transport is unavailable" }
        requireAppliedProxy(wallet)
    }

    private fun requireAppliedProxy(wallet: Wallet) {
        check(hasAppliedTransport(wallet)) { "Wallet transport is unavailable" }
    }

    /** Check the exact native configuration immediately before disclosing the view key. */
    private fun walletOperationsAllowed(): Boolean =
        walletState.isFreshUnlockStarting() ||
            (!walletState.backgroundSync && !walletState.backgroundSyncRunning && !walletState.backgroundSyncFaulted)

    private fun requireLwsSession(wallet: Wallet) {
        val applied = checkNotNull(appliedTransport)
        val manager = checkNotNull(WalletManager.instance)
        check(
            wallet.isInitialized && wallet.isLightWallet &&
                walletOperationsAllowed() &&
                applied.wallet === wallet && manager.wallet === wallet &&
                WalletSession.profile == applied.profile &&
                LwsConfig.loadForSession(prefs, applied.profile) == applied.lws &&
                transportController.config.value.sameRoute(applied.transport) &&
                applied.lws.matchesSession(
                    applied.transport,
                    applied.authorization.endpoint,
                    manager.getDaemonAddress(),
                    manager.proxy,
                    wallet.appliedProxy,
                ) &&
                appliedTransport === applied && !walletState.backgroundSyncFaulted &&
                transportController.isCurrent(applied.authorization),
        ) { "LWS session changed before login" }
    }

    private fun activateAppliedTransport(wallet: Wallet) {
        requireAppliedProxy(wallet)
        walletState.setOffline(false)
        requireAppliedTransport(wallet)
    }

    /**
     * Resolves MAIN/DECOY for [pin], closes any previous managed wallet before resetting
     * the session, verifies the Keystore binding and legacy migration, upgrades a legacy
     * PIN hash, and throws [InvalidPin] on any failure so the caller keeps the lock screen.
     */
    suspend fun openWallet(pin: String): Wallet =
        walletNetworkMutex.withLock {
            WalletProfileStore.tryProfileMutationSuspend(onBusy = { throw InvalidPin() }) {
                openVerifiedWallet(pin)
            }
        }

    private suspend fun openVerifiedWallet(pin: String): Wallet {
        val context = AnonConfig.context!!
        val profile = WalletProfileStore.resolvePin(context, prefs, pin) ?: throw InvalidPin()
        val freshUnlock = walletState.requiresFreshUnlock
        val walletFile = WalletProfileStore.walletFile(context, profile)
        val walletName = walletFile.name

        // Opening any profile must not leave a previous wallet, its listener, or its keys
        // referenced. This also covers a retry after a failed open: the failed wallet may
        // still be managed with a non-OK status, and replacing it would leak its native
        // handle. A close failure is fatal; do not leave two profiles reachable.
        val current = WalletManager.instance?.wallet
        transportApplyMutex.withLock {
            if (current != null) {
                val closed =
                    runCatching {
                        current.pauseRefresh()
                        current.close()
                    }.onFailure { Timber.tag(TAG).e("could not close previous wallet") }
                        .getOrDefault(false)
                if (!closed) {
                    Timber.tag(TAG).e("could not close previous wallet")
                    throw InvalidPin()
                }
            }
            // Even an empty managed slot may carry stale session state from a failed open/wipe.
            WalletSession.reset()
            appliedTransport = null
            embeddedTorRecovery = null
        }
        walletState.resetSession(profile, preserveLock = freshUnlock)

        if (profile == WalletProfile.MAIN) {
            val recovered =
                WalletManager.instance?.withWalletPathClosed(walletFile.path) {
                    WalletKey.recoverInterruptedMigration(context, walletFile.path, walletName)
                    true
                }
            if (recovered != true) throw InvalidPin()
        }
        val bound = WalletKey.exists(context, walletName)
        val anonWallet =
            if (bound) {
                // Keystore-bound: the PIN never encrypts the wallet, it gates access to the
                // wrapped secret. Verify it in software, then open with that secret.
                val key =
                    try {
                        WalletKey.load(context, walletName)
                    } catch (e: Exception) {
                        // key gone (device change, Keystore reset) -- the wallet cannot be opened
                        // on this device; the seed/backup is the only recovery
                        Timber.tag(TAG).e("wallet key unavailable")
                        throw InvalidPin()
                    }
                WalletManager.instance?.openWallet(walletFile.path, key)
            } else if (profile == WalletProfile.MAIN) {
                // Legacy PIN-encrypted wallet: opening with the PIN verifies it. On success,
                // migrate it to a Keystore-bound key. The decoy is only ever created through
                // the Keystore path and must never fall back to a legacy open.
                WalletManager.instance?.openWallet(walletFile.path, pin)
            } else {
                Timber.tag(TAG).e("decoy wallet key unavailable")
                throw InvalidPin()
            }

        if (anonWallet?.status?.isOk != true) {
            runCatching { anonWallet?.close() }
                .onFailure { Timber.tag(TAG).e("could not close failed wallet") }
            Timber.tag(TAG).e("Wallet open failed")
            throw InvalidPin()
        }
        if (profile == WalletProfile.MAIN) {
            try {
                WalletKey.discardMigrationSnapshots(walletFile.path)
                if (!bound) migrateToKeystore(walletFile, walletName, anonWallet, pin)
            } catch (failure: Exception) {
                anonWallet.close()
                throw failure
            }
        }
        try {
            if (!WalletProfileStore.upgradeVerifiedPin(prefs, profile, pin)) throw InvalidPin()
        } catch (failure: Exception) {
            anonWallet.close()
            throw failure
        }
        WalletSession.select(profile)
        transportController.selectProfile(profile)
        return anonWallet
    }

    /*
     * One-time migration of a legacy PIN-encrypted wallet to a Keystore-wrapped random
     * key. Snapshot the keys file, re-encrypt with the new secret, wrap it, then drop the
     * snapshots only after the migration verifies. Any failure refuses this unlock and
     * retains the snapshots for a retry with the wallet closed.
     */
    private fun migrateToKeystore(
        walletFile: File,
        walletName: String,
        wallet: Wallet,
        pin: String,
    ) {
        val context = AnonConfig.context!!
        // wallet2 keys the cache with the password as well as the keys file, so both are
        // snapshotted and both are restored together
        val snapshots = WalletKey.migrationSnapshots(walletFile.path)
        var rekeyed = false
        try {
            snapshots.forEach { (snapshot, live) ->
                // copy to a temp file, then rename it to the snapshot
                val partial = File(snapshot.path + ".tmp")
                live.copyTo(partial, overwrite = true)
                if (!partial.renameTo(snapshot)) throw Exception("snapshot failed: ${snapshot.name}")
            }
            val key = WalletKey.newSecret()
            rekeyed = true // from here the files on disk may already be keyed to `key`
            if (!wallet.setPassword(key)) {
                throw Exception("Wallet password change failed")
            }
            if (!wallet.store()) {
                throw Exception("store failed after re-key")
            }
            WalletKey.store(context, walletName, key)
            check(WalletKey.load(context, walletName) == key) { "Wallet credential verification failed" }
            // the gate must match this exact PIN, which just opened the wallet; always
            // rewrite it rather than trusting whatever was there
            val committed =
                prefs
                    .edit()
                    .putString(PREFS_PIN_HASH, PinHash.hash(pin))
                    .commit()
            if (!committed) throw Exception("could not persist the migrated PIN hash")
            Timber.tag(TAG).i("wallet migrated to a keystore-bound key")
        } catch (failure: Exception) {
            Timber.tag(TAG).e("Keystore migration failed; rolling back")
            val cleanupFailure = runCatching { WalletKey.remove(context, walletName) }.exceptionOrNull()
            if (cleanupFailure != null) failure.addSuppressed(cleanupFailure)
            // Put the open wallet back on the PIN first: it keeps storing on every refresh,
            // and a store keyed to the abandoned secret would undo a file-level rollback.
            // That re-writes keys and cache from memory, current and PIN-keyed.
            val restoredInMemory =
                !rekeyed ||
                    runCatching { wallet.setPassword(pin) && wallet.store() }.getOrDefault(false)
            if (!restoredInMemory) {
                // A live wallet with an uncertain password must never overwrite recovery files.
                // Keep both snapshots until a subsequent open can restore them after close.
                throw InvalidPin()
            }
            // Even when the wallet was restored to the legacy PIN in memory, a failed
            // migration must fail closed, keep the recovery snapshots, and refuse to treat
            // this session as successfully migrated. The next open retries migration.
            throw InvalidPin()
        }
        WalletKey.discardMigrationSnapshots(walletFile.path)
    }

    /**
     * Validates profile/wallet session and exact consent baseline/route; revokes the
     * applied route and marks the wallet offline before persisting any enable/disable
     * change. Disabling preserves the stored endpoint. Serialized with startup, RPC
     * changes and LWS reauthorization.
     */
    internal suspend fun saveLwsSettings(
        profile: WalletProfile,
        wallet: Wallet,
        config: LwsConfig,
        consent: LwsConsentApproval?,
    ) = withContext(Dispatchers.IO) {
        walletNetworkMutex.withLock {
            fun current() =
                WalletSession.profile == profile && WalletManager.instance?.wallet === wallet &&
                    !walletState.backgroundSync && !walletState.backgroundSyncRunning &&
                    !walletState.backgroundSyncFaulted
            if (!current()) throw LwsSettingsException(LwsSettingsFailure.SESSION_CHANGED)
            val previous = LwsConfig.load(prefs, profile)
            val previousSession = LwsConfig.loadForSession(prefs, profile)
            val normalized = config.copy(host = LwsConfig.normalizeHost(config.host))
            val effective = if (normalized.enabled) normalized else previous.copy(enabled = false)
            val transport = transportController.config.value
            if (effective.enabled) {
                require(LwsConfig.validate(effective.host, effective.port, effective.useTls) == null)
                require(LwsConfig.validateTransport(effective, transport) == null)
                val requiresConsent = LwsConfig.requiresConsent(previous, effective)
                if (consent != null &&
                    (
                        consent.baseline != previous ||
                            consent.approved != effective ||
                            !consent.transport.sameRoute(transport)
                    )
                ) {
                    throw LwsSettingsException(LwsSettingsFailure.CONSENT_REQUIRED)
                }
                if (requiresConsent && consent == null) {
                    throw LwsSettingsException(LwsSettingsFailure.CONSENT_REQUIRED)
                }
            } else if (consent != null) {
                throw LwsSettingsException(LwsSettingsFailure.CONSENT_REQUIRED)
            }
            // A no-op preference write can itself fail. Only an intact record may
            // skip revocation, including when the editor displays disabled defaults.
            if (previousSession == effective) return@withLock
            transportApplyMutex.withLock {
                if (!current()) throw LwsSettingsException(LwsSettingsFailure.SESSION_CHANGED)
                appliedTransport = null
                embeddedTorRecovery = null
                if (!walletState.revokeNetwork(wallet)) throw LwsSettingsException(LwsSettingsFailure.SESSION_CHANGED)
            }
            WalletProfileStore.tryProfileMutation(onBusy = { throw LwsSettingsException(LwsSettingsFailure.PROFILE_BUSY) }) {
                if (!current()) throw LwsSettingsException(LwsSettingsFailure.SESSION_CHANGED)
                if (!transportController.config.value.sameRoute(transport)) {
                    throw LwsSettingsException(LwsSettingsFailure.TRANSPORT_CHANGED)
                }
                if (LwsConfig.load(prefs, profile) != previous || LwsConfig.loadForSession(prefs, profile) != previousSession) {
                    throw LwsSettingsException(LwsSettingsFailure.CONFIG_CHANGED)
                }
                try {
                    LwsConfig.save(prefs, effective, profile)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    throw LwsSettingsException(LwsSettingsFailure.PERSIST_FAILED, e)
                }
            }
        }
    }

    /** Serialize transport and LWS configuration changes through the wallet network lock. */
    internal suspend fun saveTransportConfig(
        config: TransportConfig,
        profile: WalletProfile,
        wallet: Wallet?,
        reapply: Boolean,
    ): Result<Unit> =
        walletNetworkMutex.withLock {
            if (WalletSession.profile != profile || WalletManager.instance?.wallet !== wallet) {
                return@withLock Result.failure(CancellationException("Wallet session changed"))
            }
            if (walletState.backgroundSync || walletState.backgroundSyncRunning || walletState.backgroundSyncFaulted) {
                return@withLock Result.failure(IllegalStateException("Wallet is locked"))
            }
            val lws =
                LwsConfig.loadForSession(prefs, profile)
                    ?: return@withLock Result.failure(IllegalStateException("LWS configuration requires repair"))
            if (lws.enabled && LwsConfig.validateTransport(lws, config) != null) {
                return@withLock Result.failure(IllegalStateException("LWS destination is incompatible with the selected transport"))
            }
            if (reapply && wallet != null) {
                failClosedWalletRoute(wallet, profile)
            }
            if (WalletSession.profile != profile || WalletManager.instance?.wallet !== wallet ||
                walletState.backgroundSync || walletState.backgroundSyncRunning || walletState.backgroundSyncFaulted
            ) {
                return@withLock Result.failure(CancellationException("Wallet session changed"))
            }
            if (!reapply && !transportController.config.value.sameRoute(config)) {
                return@withLock Result.failure(IllegalStateException("Transport changed"))
            }
            transportController.saveConfig(config, profile)
        }

    /**
     * Applies the authenticated transport under the network locks, installs a fresh wallet
     * listener and starts refresh/foreground sync. Failure revokes route/trust and leaves
     * the wallet locked, offline and faulted.
     */
    suspend fun startService() {
        if (startServiceWithOutcome() == WalletStartupOutcome.FAILED) {
            Timber.tag(TAG).e("Wallet service start failed")
        }
    }

    /** Startup path that exposes the route readiness outcome to the unlock coordinator. */
    internal suspend fun startServiceWithOutcome(): WalletStartupOutcome {
        val manager = WalletManager.instance ?: return WalletStartupOutcome.FAILED
        val wallet = manager.wallet ?: return WalletStartupOutcome.FAILED
        val profile = WalletSession.profile
        return walletNetworkMutex.withLock {
            fun current() = WalletManager.instance === manager && manager.wallet === wallet && WalletSession.profile == profile
            if (!current()) return@withLock WalletStartupOutcome.FAILED
            val startupLockEpoch = walletState.lockRequestGeneration

            fun startupCurrent() = current() && walletState.lockRequestGeneration == startupLockEpoch
            try {
                transportApplyMutex.withLock {
                    appliedTransport = null
                    embeddedTorRecovery = null
                    check(walletState.revokeNetwork(wallet))
                }
                val transportReady: () -> Boolean = { hasAppliedTransport(wallet) }
                val reconnect: suspend () -> Unit = { reconnectCurrentWallet(wallet, profile) }
                val failClosed: suspend () -> Unit = { failClosedReconnect(wallet, profile) }
                wallet.setListener(MoneroHandlerThread(wallet, walletState, scope, transportReady, reconnect, failClosed))
                wallet.refreshHistory()
                check(startupCurrent()) { "Wallet startup interrupted" }
                val routeActive = startCurrentWalletService(manager, wallet, profile, ::startupCurrent)
                if (!current()) {
                    cleanupFailedStart(manager, wallet, profile, false)
                    return@withLock WalletStartupOutcome.FAILED
                }
                if (!startupCurrent() || walletState.backgroundSyncFaulted) {
                    cleanupFailedStart(manager, wallet, profile, true)
                    return@withLock WalletStartupOutcome.FAILED
                }
                if (routeActive) {
                    if (walletState.offline || !hasAppliedTransport(wallet)) {
                        cleanupFailedStart(manager, wallet, profile, true)
                        return@withLock WalletStartupOutcome.FAILED
                    }
                    WalletStartupOutcome.READY
                } else {
                    if (!walletState.offline || hasAppliedTransport(wallet)) {
                        cleanupFailedStart(manager, wallet, profile, true)
                        return@withLock WalletStartupOutcome.FAILED
                    }
                    WalletStartupOutcome.READY_OFFLINE
                }
            } catch (cancelled: CancellationException) {
                cleanupFailedStart(manager, wallet, profile, current())
                throw cancelled
            } catch (_: Exception) {
                if (current() && settleStartupOffline(manager, wallet, profile)) {
                    // Missing nodes, rejected LWS logins and unreachable providers are
                    // recoverable configuration failures. Keep the authenticated wallet
                    // offline without locking the user out of Settings or Secure Wipe.
                    Timber.tag(TAG).e("Wallet service started offline")
                    WalletStartupOutcome.READY_OFFLINE
                } else {
                    cleanupFailedStart(manager, wallet, profile, current())
                    Timber.tag(TAG).e("Wallet service start failed")
                    WalletStartupOutcome.FAILED
                }
            }
        }
    }

    /**
     * Fail-closed offline startup for recoverable route, node or LWS failures. Revokes
     * every route and native network control without faulting the authenticated session.
     */
    private suspend fun settleStartupOffline(
        manager: WalletManager,
        wallet: Wallet,
        profile: WalletProfile,
    ): Boolean =
        withContext(NonCancellable) {
            transportApplyMutex.withLock {
                if (WalletManager.instance !== manager || manager.wallet !== wallet || WalletSession.profile != profile) {
                    return@withLock false
                }
                appliedTransport = null
                embeddedTorRecovery = null
                walletState.setOffline(true)
                walletState.setConnectionStatus(Wallet.ConnectionStatus.ConnectionStatus_Disconnected)
                walletState.setLoading(false)
                walletState.clearSyncState()
                walletState.updateDaemon(
                    DaemonInfo(
                        daemon = null,
                        Wallet.ConnectionStatus.ConnectionStatus_Disconnected,
                        daemonHeight = 0L,
                    ),
                )
                val revoked = walletState.revokeNetwork(wallet)
                walletState.update()
                if (transportController.config.value.mode.usesEmbeddedTor) {
                    torService.stop()
                }
                revoked && !walletState.backgroundSyncFaulted
            }
        }

    /**
     * Abandons a wallet that never reached a ready unlocked session. Keeps the state
     * locked, offline and faulted, revokes any route, and attempts a serialized close.
     */
    internal suspend fun abandonFailedWallet(wallet: Wallet) {
        val manager = WalletManager.instance ?: return
        walletNetworkMutex.withLock {
            if (manager.wallet !== wallet) return@withLock
            transportApplyMutex.withLock {
                if (manager.wallet !== wallet) return@withLock
                appliedTransport = null
                embeddedTorRecovery = null
                walletState.revokeNetwork(wallet)
                walletState.recordBackgroundSyncFault()
                val closed =
                    try {
                        manager.close(wallet) { WalletSession.reset() }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        false
                    }
                if (!closed) {
                    Timber.tag(TAG).e("Failed unlock wallet close failed; keeping the session locked")
                }
            }
        }
    }

    /**
     * Teardown variant for the activity. The caller holds [walletNetworkMutex] then
     * [transportApplyMutex] in the documented order.
     */
    internal fun teardownWalletLocked(wallet: Wallet): Boolean {
        if (WalletManager.instance?.wallet !== wallet) return false
        appliedTransport = null
        embeddedTorRecovery = null
        val revoked = walletState.revokeNetwork(wallet)
        if (!revoked) {
            Timber.tag(TAG).w("Wallet teardown network revocation incomplete")
        }
        val stored =
            try {
                wallet.store()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        val closed =
            try {
                wallet.close()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        return stored && closed
    }

    private suspend fun cleanupFailedStart(
        manager: WalletManager,
        wallet: Wallet,
        profile: WalletProfile,
        current: Boolean,
    ) {
        if (!current) return
        withContext(NonCancellable) {
            transportApplyMutex.withLock {
                if (WalletManager.instance !== manager || manager.wallet !== wallet || WalletSession.profile != profile) return@withLock
                appliedTransport = null
                embeddedTorRecovery = null
                walletState.setOffline(true)
                walletState.setConnectionStatus(Wallet.ConnectionStatus.ConnectionStatus_Disconnected)
                walletState.setLoading(false)
                walletState.clearSyncState()
                walletState.updateDaemon(
                    DaemonInfo(
                        daemon = null,
                        Wallet.ConnectionStatus.ConnectionStatus_Disconnected,
                        daemonHeight = 0L,
                    ),
                )
                walletState.revokeNetwork(wallet)
                walletState.recordBackgroundSyncFault()
                walletState.update()
                if (transportController.config.value.mode.usesEmbeddedTor) {
                    torService.stop()
                }
            }
        }
    }

    private suspend fun startCurrentWalletService(
        manager: WalletManager,
        wallet: Wallet,
        profile: WalletProfile,
        startupCurrent: () -> Boolean = { true },
    ): Boolean {
        val transport = transportController.config.value
        val lws = checkNotNull(LwsConfig.loadForSession(prefs, profile)) { "LWS configuration requires repair" }
        val lwsActive = lws.enabled
        val hostKey = nodePreferenceKey(NodeFields.RPC_HOST, profile)
        val portKey = nodePreferenceKey(NodeFields.RPC_PORT, profile)
        val usernameKey = nodePreferenceKey(NodeFields.RPC_USERNAME, profile)
        val passwordKey = nodePreferenceKey(NodeFields.RPC_PASSWORD, profile)
        val tlsKey = nodePreferenceKey(NodeFields.NODE_TLS, profile)
        val host =
            (if (lwsActive) lws.host else prefs.safeString(hostKey, "")).orEmpty().let { raw ->
                if (raw.isEmpty()) "" else ProxyEndpoint.normalizeHost(raw)
            }
        val rpcPort =
            if (lwsActive) {
                lws.port
            } else if (prefs.contains(portKey)) {
                prefs.safeInt(portKey, 0)
            } else {
                Node.defaultRpcPort
            }
        val rpcUsername =
            (if (lwsActive) "" else prefs.safeString(usernameKey, "")).orEmpty()
        val rpcPassphrase =
            (if (lwsActive) "" else prefs.safeString(passwordKey, "")).orEmpty()
        // nothing to load without a node/LWS
        if (host.isNotEmpty()) walletState.setLoading(true)
        walletState.update()
        if (lwsActive) {
            check(wallet.setTrustedDaemon(false)) { "Could not apply daemon trust policy" }
            // The LWS receives the view key. Its destination must match the
            // selected network. Only direct loopback may omit clearnet TLS.
            val compatibility = LwsConfig.validateTransport(lws, transport)
            if (compatibility != null) throw Exception(compatibility.technicalMessage)
            val validation = LwsConfig.validate(lws.host, lws.port, lws.useTls)
            if (validation != null) throw Exception(validation.technicalMessage)
        }
        // no node (offline signer): nothing to route, leave the transport off
        if (host.isNotEmpty()) {
            check(startupCurrent()) { "Wallet startup interrupted" }
            applyProxy(wallet, profile)
        } else {
            // Do not feed a previous profile's daemon, proxy or login to the offline signer.
            manager.setDaemon(null)
            check(manager.clearProxy()) { "Could not clear manager proxy for offline signer" }
            check(wallet.clearProxy()) { "Could not clear wallet proxy for offline signer" }
        }
        // A profile switch or close can replace this session while Tor is starting.
        if (WalletManager.instance !== manager || manager.wallet !== wallet || WalletSession.profile != profile) {
            throw CancellationException("Wallet session changed during transport setup")
        }
        check(startupCurrent()) { "Wallet startup interrupted" }
        check(transportController.config.value.sameRoute(transport) && LwsConfig.loadForSession(prefs, profile) == lws) {
            "Wallet network settings changed during startup"
        }
        if (host.isNotEmpty()) {
            var node =
                Node.fromSettings(
                    host,
                    rpcPort,
                    rpcUsername,
                    rpcPassphrase,
                    lwsActive,
                    if (lwsActive) {
                        lws.useTls
                    } else if (prefs.contains(tlsKey)) {
                        // A wrong-typed TLS flag fails closed toward TLS.
                        prefs.safeBoolean(tlsKey, true)
                    } else {
                        false
                    },
                )
            if (!lwsActive &&
                !NodeSelectionPolicy.accepts(transport, node, AnonConfig.getNetworkType())
            ) {
                val replacement =
                    if (transport.autoSelectNode) {
                        NodeSelectionPolicy.select(
                            nodesRepository.getAll(),
                            transport,
                            AnonConfig.getNetworkType(),
                        )
                    } else {
                        null
                    }
                if (replacement == null) {
                    throw Exception("No compatible node for the selected transport")
                }
                if (WalletManager.instance !== manager || manager.wallet !== wallet || WalletSession.profile != profile) {
                    throw CancellationException("Wallet session changed during node selection")
                }
                check(transportController.config.value.sameRoute(transport) && LwsConfig.loadForSession(prefs, profile) == lws) {
                    "Wallet network settings changed during node selection"
                }
                check(persistNode(replacement, profile)) { "Cannot persist selected node" }
                node = replacement
            }
            updateDaemon(wallet, node, lightWallet = lwsActive)
            walletState.setLoading(true)
        }
        walletState.update()
        if (wallet.isSynchronized) {
            wallet.refreshHistory()
        }
        check(startupCurrent()) { "Wallet startup interrupted" }
        if (host.isNotEmpty()) requireAppliedProxy(wallet)
        check(wallet.init(0, lightWallet = lwsActive)) { "Wallet initialization failed" }
        if (WalletManager.instance !== manager || manager.wallet !== wallet || WalletSession.profile != profile) {
            throw CancellationException("Wallet session changed during initialization")
        }
        check(startupCurrent()) { "Wallet startup interrupted" }
        check(transportController.config.value.sameRoute(transport) && LwsConfig.loadForSession(prefs, profile) == lws) {
            "Wallet network settings changed during initialization"
        }
        check(wallet.isInitialized) { "Wallet initialization incomplete" }
        val restoreHeightKey = WalletProfileStore.restoreHeightKey(profile)
        val restoreHeight =
            if (prefs.contains(restoreHeightKey)) prefs.safeLong(restoreHeightKey, -1L) else 0L
        if (!lwsActive && restoreHeight != 0L) {
            check(restoreHeight > 0L) { "Invalid saved restore height" }
            wallet.setRestoreHeight(restoreHeight)
        }
        if (host.isNotEmpty()) requireAppliedProxy(wallet)
        if (lwsActive) {
            // Keep the remote index untrusted even when login fails or throws.
            // wallet2 requests account creation with the public address and view key.
            requireLwsSession(wallet)
            wallet.setOffline(false)
            requireLwsSession(wallet)
            if (!wallet.loginToUntrustedLws()) {
                throw Exception("LWS login failed")
            }
            requireLwsSession(wallet)
        } else if (host.isNotEmpty()) {
            check(wallet.setTrustedDaemon(false)) { "Could not apply daemon trust policy" }
        } else {
            check(wallet.setTrustedDaemon(false)) { "Could not apply daemon trust policy" }
            wallet.setOffline(true)
        }
        wallet.refreshHistory()
        if (host.isNotEmpty()) {
            check(startupCurrent()) { "Wallet startup interrupted" }
            activateAppliedTransport(wallet)
            wallet.startRefresh()
        }
        walletState.update()
        return host.isNotEmpty()
    }

    /**
     * Pauses the current wallet before acquiring a route. Publishes an applied
     * authorization only after both native proxy updates and the session rechecks.
     * The caller can then initialize the backend and resume refresh on success.
     */
    private suspend fun applyProxy(
        wallet: Wallet,
        profile: WalletProfile,
    ) {
        transportApplyMutex.withLock {
            check(walletOperationsAllowed()) { "Wallet is locked" }
            val manager = checkNotNull(WalletManager.instance) { "Wallet manager unavailable" }
            val context = checkNotNull(AnonConfig.context) { "Wallet context unavailable" }
            if (WalletSession.profile != profile || manager.managedWalletAt(WalletProfileStore.walletFile(context, profile)) !== wallet) {
                throw CancellationException("Wallet session changed before acquiring transport")
            }
            val transport = transportController.config.value
            val lws = checkNotNull(LwsConfig.loadForSession(prefs, profile)) { "LWS configuration requires repair" }
            appliedTransport = null
            embeddedTorRecovery = null
            check(walletState.revokeNetwork(wallet))
            val authorization = transportController.authorize()
            if (WalletManager.instance !== manager || manager.wallet !== wallet || WalletSession.profile != profile) {
                throw CancellationException("Wallet session changed while acquiring transport")
            }
            check(
                !walletState.backgroundSyncFaulted &&
                    transportController.config.value.sameRoute(transport) &&
                    LwsConfig.loadForSession(prefs, profile) == lws &&
                    transportController.isCurrent(authorization),
            ) {
                "Wallet transport changed before applying the proxy"
            }
            applyEndpoint(manager, wallet, authorization.endpoint)
            if (WalletManager.instance !== manager || manager.wallet !== wallet || WalletSession.profile != profile) {
                throw CancellationException("Wallet session changed while applying transport")
            }
            check(transportController.isCurrent(authorization)) { "Wallet transport changed while applying the proxy" }
            appliedTransport = AppliedTransport(wallet, profile, authorization, transport, lws)
            embeddedTorRecovery = null
        }
    }

    /**
     * Re-applies the selected transport to an active LWS backend. This is required after
     * a transport change: the old HTTP client must not keep using the previous proxy.
     * The caller marks the wallet offline if this throws.
     */
    internal suspend fun reapplyLightWallet(
        wallet: Wallet,
        profile: WalletProfile,
    ) = walletNetworkMutex.withLock { reapplyCurrentLightWallet(wallet, profile) }

    private suspend fun reapplyCurrentLightWallet(
        wallet: Wallet,
        profile: WalletProfile,
    ) {
        val manager = checkNotNull(WalletManager.instance) { "Wallet manager unavailable" }
        val context = checkNotNull(AnonConfig.context) { "Wallet context unavailable" }
        if (WalletSession.profile != profile || manager.managedWalletAt(WalletProfileStore.walletFile(context, profile)) !== wallet) {
            throw CancellationException("Wallet session changed before LWS configuration")
        }
        check(
            !walletState.backgroundSync &&
                !walletState.backgroundSyncRunning &&
                !walletState.backgroundSyncFaulted,
        ) { "Wallet is locked" }
        check(wallet.isLightWallet) { "LWS settings require a wallet restart" }
        val transport = transportController.config.value
        val lws = checkNotNull(LwsConfig.loadForSession(prefs, profile)) { "LWS configuration requires repair" }
        if (!lws.enabled) throw IllegalStateException("LWS is not enabled")
        val compatibility = LwsConfig.validateTransport(lws, transport)
        if (compatibility != null) throw IllegalStateException(compatibility.technicalMessage)
        val validation = LwsConfig.validate(lws.host, lws.port, lws.useTls)
        if (validation != null) throw IllegalStateException(validation.technicalMessage)
        try {
            check(wallet.setTrustedDaemon(false)) { "Could not apply daemon trust policy" }
            applyProxy(wallet, profile)
            if (WalletManager.instance !== manager || manager.wallet !== wallet || WalletSession.profile != profile) {
                throw CancellationException("Wallet session changed while preparing LWS")
            }
            check(transportController.config.value.sameRoute(transport) && LwsConfig.loadForSession(prefs, profile) == lws) {
                "Wallet network settings changed while preparing LWS"
            }
            val node =
                Node.fromSettings(
                    lws.host,
                    lws.port,
                    "",
                    "",
                    lws = true,
                    useTls = lws.useTls,
                )
            updateDaemon(wallet, node, lightWallet = true)
            requireAppliedProxy(wallet)
            check(wallet.init(0, lightWallet = true)) { "LWS initialization failed" }
            if (WalletManager.instance !== manager || manager.wallet !== wallet || WalletSession.profile != profile) {
                throw CancellationException("Wallet session changed during LWS initialization")
            }
            check(transportController.config.value.sameRoute(transport) && LwsConfig.loadForSession(prefs, profile) == lws) {
                "Wallet network settings changed during LWS initialization"
            }
            requireLwsSession(wallet)
            // Offline mode disables wallet2's HTTP connector. Keep refresh paused
            // and the UI offline until this exact session has authenticated.
            wallet.setOffline(false)
            requireLwsSession(wallet)
            check(wallet.loginToUntrustedLws()) { "LWS login failed" }
            requireLwsSession(wallet)
            activateAppliedTransport(wallet)
            wallet.startRefresh()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { failClosedWalletRoute(wallet, profile) }
            throw cancelled
        } catch (e: Exception) {
            failClosedWalletRoute(wallet, profile)
            throw e
        }
    }

    /**
     * With a live RPC wallet, re-applies proxy/init/trust before persisting the node; with
     * no wallet, persists only. Rejects locked sessions and active LWS.
     */
    internal suspend fun connectRpcNode(
        node: Node,
        wallet: Wallet?,
        profile: WalletProfile,
    ) = walletNetworkMutex.withLock { connectCurrentRpcNode(node, wallet, profile) }

    private suspend fun connectCurrentRpcNode(
        node: Node,
        wallet: Wallet?,
        profile: WalletProfile,
    ) {
        if (WalletSession.profile != profile || WalletManager.instance?.wallet !== wallet) {
            throw CancellationException("Wallet session changed before RPC configuration")
        }
        check(
            !walletState.backgroundSync &&
                !walletState.backgroundSyncRunning &&
                !walletState.backgroundSyncFaulted,
        ) { "Wallet is locked" }
        val transport = transportController.config.value
        check(LwsConfig.loadForSession(prefs, profile)?.enabled == false) { "LWS settings require a wallet restart" }
        require(NodeSelectionPolicy.accepts(transport, node, AnonConfig.getNetworkType())) {
            "Node network does not match the selected transport"
        }
        if (wallet != null) {
            check(WalletManager.instance?.wallet === wallet && !wallet.isLightWallet) {
                "Current wallet cannot change RPC node"
            }
            try {
                applyProxy(wallet, profile)
                check(
                    WalletManager.instance?.wallet === wallet && WalletSession.profile == profile &&
                        transportController.config.value.sameRoute(transport) && !wallet.isLightWallet &&
                        LwsConfig.loadForSession(prefs, profile)?.enabled == false,
                ) { "Wallet session changed while preparing RPC" }
                updateDaemon(wallet, node, lightWallet = false)
                requireAppliedProxy(wallet)
                check(wallet.init(0, lightWallet = false)) { "Node initialization failed" }
                requireAppliedProxy(wallet)
                check(wallet.setTrustedDaemon(false)) { "Could not apply daemon trust policy" }
                check(
                    WalletManager.instance?.wallet === wallet && WalletSession.profile == profile &&
                        transportController.config.value.sameRoute(transport) && LwsConfig.loadForSession(prefs, profile)?.enabled == false,
                ) { "Wallet session changed before saving RPC" }
                check(persistNode(node, profile)) { "Cannot persist selected node" }
                activateAppliedTransport(wallet)
                wallet.startRefresh()
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) { failClosedWalletRoute(wallet, profile) }
                throw cancelled
            } catch (e: Exception) {
                failClosedWalletRoute(wallet, profile)
                throw e
            }
        } else {
            check(
                WalletManager.instance?.wallet === null && WalletSession.profile == profile &&
                    transportController.config.value.sameRoute(transport) && LwsConfig.loadForSession(prefs, profile)?.enabled == false,
            ) { "Wallet session changed before saving RPC" }
            check(persistNode(node, profile)) { "Cannot persist selected node" }
        }
    }

    private fun applyEndpoint(
        manager: WalletManager,
        wallet: Wallet,
        endpoint: TransportEndpoint,
    ) {
        val previousManager = manager.proxy
        val previousWallet = wallet.appliedProxy
        try {
            when (endpoint) {
                is TransportEndpoint.Socks5 -> {
                    val address = endpoint.endpoint.formatted
                    check(manager.setProxy(address)) { "Transport proxy was rejected" }
                    if (!wallet.setProxy(address)) {
                        throw IllegalStateException("Wallet proxy was rejected")
                    }
                }

                TransportEndpoint.Direct -> {
                    check(manager.clearProxy()) { "Clearing the proxy was rejected" }
                    if (!wallet.clearProxy()) {
                        throw IllegalStateException("Clearing the wallet proxy was rejected")
                    }
                }
            }
        } catch (e: Exception) {
            // Restore both sides. If rollback cannot be verified, fail closed and require
            // reopening the wallet rather than leaving a half-applied route.
            val managerRestored =
                if (previousManager.isNotEmpty()) manager.setProxy(previousManager) else manager.clearProxy()
            val walletRestored =
                if (previousWallet.isNotEmpty()) wallet.setProxy(previousWallet) else wallet.clearProxy()
            if (!managerRestored || !walletRestored) {
                walletState.revokeNetwork(wallet)
                walletState.recordBackgroundSyncFault()
                throw IllegalStateException("Transport proxy rollback failed", e)
            }
            throw e
        }
    }

    private fun persistNode(
        node: Node,
        profile: WalletProfile,
    ): Boolean {
        val hostKey = nodePreferenceKey(NodeFields.RPC_HOST, profile)
        val tlsKey = nodePreferenceKey(NodeFields.NODE_TLS, profile)
        val portKey = nodePreferenceKey(NodeFields.RPC_PORT, profile)
        val usernameKey = nodePreferenceKey(NodeFields.RPC_USERNAME, profile)
        val passwordKey = nodePreferenceKey(NodeFields.RPC_PASSWORD, profile)
        val networkKey = nodePreferenceKey(NodeFields.RPC_NETWORK, profile)
        val nameKey = nodePreferenceKey(NodeFields.NODE_NAME, profile)
        val hadHost = prefs.contains(hostKey)
        val hadPort = prefs.contains(portKey)
        val hadUsername = prefs.contains(usernameKey)
        val hadPassword = prefs.contains(passwordKey)
        val hadNetwork = prefs.contains(networkKey)
        val hadName = prefs.contains(nameKey)
        val hadTls = prefs.contains(tlsKey)
        val previousHost = prefs.safeString(hostKey, null)
        val previousPort = prefs.safeInt(portKey, 0)
        val previousUsername = prefs.safeString(usernameKey, "")
        val previousPassword = prefs.safeString(passwordKey, "")
        val previousNetwork = prefs.safeString(networkKey, null)
        val previousName = prefs.safeString(nameKey, null)
        val previousTls = prefs.safeBoolean(tlsKey, false)
        val saved =
            prefs.commitEdit {
                putString(hostKey, node.host)
                putBoolean(tlsKey, node.useTls)
                putInt(portKey, node.rpcPort)
                putString(usernameKey, node.username)
                putString(passwordKey, node.password)
                putString(networkKey, AnonConfig.getNetworkType().toString())
                putString(nameKey, node.name)
            }
        if (saved) return true
        // A failed commit may have changed the in-memory preference map. Restore the
        // captured active endpoint or fail closed instead of leaving mixed credentials.
        val restored =
            runCatching {
                prefs.commitEdit {
                    if (hadHost) putString(hostKey, previousHost) else remove(hostKey)
                    if (hadPort) putInt(portKey, previousPort) else remove(portKey)
                    if (hadUsername) putString(usernameKey, previousUsername) else remove(usernameKey)
                    if (hadPassword) putString(passwordKey, previousPassword) else remove(passwordKey)
                    if (hadNetwork) putString(networkKey, previousNetwork) else remove(networkKey)
                    if (hadName) putString(nameKey, previousName) else remove(nameKey)
                    if (hadTls) putBoolean(tlsKey, previousTls) else remove(tlsKey)
                }
            }.getOrDefault(false)
        check(restored) { "Node preference rollback failed" }
        return false
    }

    private fun updateDaemon(
        wallet: Wallet,
        node: Node,
        lightWallet: Boolean,
    ) {
        val manager = checkNotNull(WalletManager.instance) { "Wallet manager unavailable" }
        check(walletOperationsAllowed()) { "Wallet is locked" }
        requireAppliedProxy(wallet)
        walletState.setLoading(true)
        wallet.pauseRefresh()
        walletState.setOffline(true)
        // Callers state the backend explicitly: startup applies the pending mode before
        // wallet.init(), and a pending enable/disable must not change trust or skip the
        // node-network check for the current RPC wallet.
        val lwsActive = lightWallet
        try {
            if (!lwsActive) {
                require(NodeSelectionPolicy.accepts(transportController.config.value, node, AnonConfig.getNetworkType())) {
                    "Node network does not match the selected transport"
                }
            }
            check(wallet.setTrustedDaemon(false)) { "Could not apply daemon trust policy" }
            manager.setDaemon(node, lightWallet = lwsActive)
            requireAppliedProxy(wallet)
            // LWS callers enable the connector after init and session validation.
            wallet.setOffline(lwsActive)
            walletState.updateDaemon(
                DaemonInfo(
                    daemon = node.hostPort,
                    Wallet.ConnectionStatus.ConnectionStatus_Disconnected,
                    daemonHeight = 0L,
                ),
            )
            check(wallet.setTrustedDaemon(false)) { "Could not apply daemon trust policy" }
            walletState.setLoading(false)
        } catch (e: Exception) {
            if (manager.wallet !== wallet) throw e
            walletState.revokeNetwork(wallet)
            walletState.updateDaemon(
                DaemonInfo(
                    daemon = null,
                    Wallet.ConnectionStatus.ConnectionStatus_Disconnected,
                    daemonHeight = 0L,
                ),
            )
            walletState.setConnectionStatus(Wallet.ConnectionStatus.ConnectionStatus_Disconnected)
            walletState.clearSyncState()
            walletState.setLoading(false)
            throw e
        }
    }

    /**
     * Verifies the active profile/session and passphrase hash, closes the wallet under
     * the network locks, removes only that profile via the close callback, and resets the
     * session to MAIN; refuses locked or mismatched sessions.
     */
    internal suspend fun wipe(
        wallet: Wallet,
        profile: WalletProfile,
        passPhrase: String,
    ): Boolean =
        walletNetworkMutex.withLock {
            val context = AnonConfig.context ?: throw UnableToWipeWallet()
            val manager = WalletManager.instance ?: throw UnableToWipeWallet()
            val walletFile = WalletProfileStore.walletFile(context, profile)

            fun isAuthorizedSession() =
                WalletSession.profile == profile &&
                    manager.managedWalletAt(walletFile) === wallet &&
                    !walletState.backgroundSync && !walletState.backgroundSyncRunning
            if (!isAuthorizedSession()) throw UnableToWipeWallet()
            val hashKey = WalletProfileStore.passphraseHashKey(profile)
            val hash = prefs.safeString(hashKey, null)
            if (hash.isNullOrEmpty() || KeyStoreHelper.getCrazyPass(context, passPhrase) != hash) return@withLock false

            WalletProfileStore.tryProfileMutationSuspend(onBusy = { throw UnableToWipeWallet() }) {
                if (!isAuthorizedSession() || prefs.safeString(hashKey, null) != hash) throw UnableToWipeWallet()
                transportApplyMutex.withLock {
                    if (!isAuthorizedSession() || prefs.safeString(hashKey, null) != hash) throw UnableToWipeWallet()
                    appliedTransport = null
                    embeddedTorRecovery = null
                    if (!walletState.revokeNetwork(wallet)) throw UnableToCloseWallet()
                    if (!isAuthorizedSession()) throw UnableToCloseWallet()
                    var profileRemoved = false
                    val closed =
                        manager.close(wallet) {
                            profileRemoved = WalletProfileStore.removeProfile(context, prefs, profile, manager)
                        }
                    if (!closed) throw UnableToCloseWallet()
                    // Native close succeeded, so the old session is no longer usable even
                    // if credential cleanup reported a partial deletion.
                    WalletSession.reset()
                    walletState.resetSession(WalletProfile.MAIN)
                    appliedTransport = null
                    embeddedTorRecovery = null
                    if (!profileRemoved) throw UnableToWipeWallet()
                }
                true
            }
        }
}
