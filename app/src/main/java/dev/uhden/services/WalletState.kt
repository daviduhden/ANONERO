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

import androidx.compose.ui.util.fastDistinctBy
import androidx.compose.ui.util.fastFilter
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.model.AccountInfo
import dev.uhden.model.CoinsInfo
import dev.uhden.model.Subaddress
import dev.uhden.model.TransactionInfo
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.model.node.DaemonInfo
import dev.uhden.ui.home.LockScreenShortCut
import dev.uhden.ui.home.graph.routes.ProcessRoutePayloads
import dev.uhden.ui.util.getAllUsedSubAddresses
import dev.uhden.ui.util.issueSubaddress
import dev.uhden.ui.util.latestSubaddress
import dev.uhden.util.SecureClipboard
import dev.uhden.util.WalletKey
import dev.uhden.util.WalletPinSession
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletProfileStore
import dev.uhden.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class SyncProgress(
    val progress: Float,
    val left: Long,
)

/**
 * Immutable owner snapshot (wallet/profile/account index) captured before dispatch.
 * Revalidate with [WalletState.isCurrentAccount] before publishing account data.
 */
internal data class WalletAccount(
    val wallet: Wallet,
    val index: Int,
    val profile: WalletProfile,
)

private const val TAG = "WalletState"
private const val SYNC_PUBLISH_INTERVAL_NANOS = 200_000_000L

private enum class NativeBackgroundSync {
    NOT_ATTEMPTED,
    RUNNING,
    FAULT,
}

/**
 * Process-wide, UI-facing state derived from the managed wallet.
 *
 * It reads balances, history, accounts, subaddresses and outputs from the wallet owned by
 * [WalletManager]. The service and refresh listener supply transport status and progress.
 * Views and ViewModels observe the resulting flows as the current session's UI snapshot.
 *
 * Account and output mutations synchronize with snapshot reads. The lock transitions use
 * a dedicated mutex because they may suspend, and unlock requires prior PIN verification.
 * Lock order is [walletNetworkMutex] then [transportApplyMutex] (see withOperationLocks);
 * [dev.uhden.services.AnonWalletHandler] shares these locks. Never acquire them in the
 * opposite order. Background-sync lock transitions take both.
 */
class WalletState {
    @Volatile
    internal var isTransportApplied: (Wallet) -> Boolean = { false }

    @Volatile
    internal var hasManagedWallet: () -> Boolean = { WalletManager.instance?.wallet != null }

    @Volatile
    internal var disposePendingDraft: () -> Unit = {}

    private var _blockUpdates = AtomicBoolean(false)
    val hideAmountsFlow = MutableStateFlow(false)
    private val _isLoading = MutableStateFlow(false)
    private val _backgroundSync = MutableStateFlow(false)

    @Volatile
    private var nativeBackgroundSync = NativeBackgroundSync.NOT_ATTEMPTED

    // True when no transport route is applied, an LWS lock paused refresh, or background
    // sync faulted. Never treat an offline wallet as connected or ready for network work.
    private val _offline = MutableStateFlow(false)
    private val _incomingTx = MutableSharedFlow<Long>(extraBufferCapacity = 8)
    private val incomingSession = AtomicLong()
    private val _lightWallet = MutableStateFlow(false)
    private val _transactions = MutableStateFlow<List<TransactionInfo>>(listOf())
    private val _subAddresses = MutableStateFlow<List<Subaddress>>(listOf())
    private val _balanceInfo = MutableStateFlow<Long?>(null)
    private val _unLockedBalance = MutableStateFlow<Long?>(null)
    private val _walletStatus = MutableStateFlow<Wallet.Status?>(null)
    private val _accountOwner = MutableStateFlow<WalletAccount?>(null)
    private val _coins = MutableStateFlow<List<CoinsInfo>>(arrayListOf())
    private val _accounts = MutableStateFlow<List<AccountInfo>>(emptyList())
    private val _activeAccount = MutableStateFlow(0)
    private val _profile = MutableStateFlow(WalletSession.profile)
    private val _syncProgress = MutableStateFlow<SyncProgress?>(null)
    private val _connectedDaemon = MutableStateFlow<DaemonInfo?>(null)
    private val _connectionStatus = MutableStateFlow<Wallet.ConnectionStatus?>(null)
    private val _unlockShortcut = Channel<LockScreenShortCut>(capacity = 1)
    val unlockShortcut = _unlockShortcut.receiveAsFlow()
    private val bgSyncMutex = Mutex()

    @Volatile
    private var freshWalletUnlockRequired = false
    internal val walletNetworkMutex = Mutex()
    internal val transportApplyMutex = Mutex()

    private suspend fun <T> withOperationLocks(block: suspend () -> T): T {
        walletNetworkMutex.lock()
        try {
            transportApplyMutex.lock()
            try {
                return block()
            } finally {
                transportApplyMutex.unlock()
            }
        } finally {
            walletNetworkMutex.unlock()
        }
    }

    val transactions: Flow<List<TransactionInfo>> = _transactions

    val balanceInfo: Flow<Long?> = _balanceInfo
    val unLockedBalance: Flow<Long?> = _unLockedBalance
    val isLoading: Flow<Boolean> = _isLoading
    val isSyncing get(): Boolean = _syncProgress.value != null
    val backgroundSync get(): Boolean = _backgroundSync.value
    internal val backgroundSyncFaulted get() = nativeBackgroundSync == NativeBackgroundSync.FAULT
    val backgroundSyncRunning get(): Boolean = nativeBackgroundSync == NativeBackgroundSync.RUNNING
    val backgroundSyncFlow: Flow<Boolean> = _backgroundSync
    val requiresFreshUnlock get(): Boolean = freshWalletUnlockRequired

    /** Whether network work is currently disallowed; false does not imply a ready route. */
    val offline get(): Boolean = _offline.value
    val offlineFlow: Flow<Boolean> = _offline
    val lightWallet: Flow<Boolean> = _lightWallet

    val walletStatus: Flow<Wallet.Status?> = _walletStatus
    val walletStatusValue: Wallet.Status? get() = _walletStatus.value
    val syncProgress: Flow<SyncProgress?> = _syncProgress

    internal val accountOwner = _accountOwner.asStateFlow()
    val coins: Flow<List<CoinsInfo>> = _coins
    val subAddresses: Flow<List<Subaddress>> = _subAddresses
    val accounts: Flow<List<AccountInfo>> = _accounts
    val activeAccount: Flow<Int> = _activeAccount
    val profile: Flow<WalletProfile> = _profile
    val isDecoySession: Boolean get() = _profile.value.isDecoy

    val walletConnectionStatus: Flow<Wallet.ConnectionStatus?> = _connectionStatus

    val daemonInfo: Flow<DaemonInfo?> = _connectedDaemon
    val connectionStatus: Flow<Wallet.ConnectionStatus?> = _connectionStatus
    val connectionStatusValue: Wallet.ConnectionStatus? get() = _connectionStatus.value
    val incomingTx = _incomingTx.asSharedFlow()

    internal fun isCurrentIncomingEvent(session: Long): Boolean = session == incomingSession.get()

    @Synchronized
    fun update() {
        if (_blockUpdates.get()) return
        getWallet?.let { wallet ->
            _lightWallet.value = wallet.isLightWallet
            if (wallet.isInitialized) {
                _balanceInfo.value =
                    try {
                        if (AnonConfig.viewOnly) {
                            wallet.viewOnlyBalanceFor(wallet.getAccountIndex())
                        } else {
                            wallet.balance
                        }
                    } catch (_: IllegalStateException) {
                        null
                    }
                _unLockedBalance.value =
                    try {
                        if (AnonConfig.viewOnly) wallet.viewOnlyBalanceFor(wallet.getAccountIndex()) else wallet.unlockedBalance
                    } catch (_: IllegalStateException) {
                        null
                    }
                val status = wallet.status
                status.connectionStatus = _connectionStatus.value
                _walletStatus.value = status
                if (status.errorString.isNotEmpty()) {
                    // Do not persist wallet2's raw error text: it can include a node or
                    // file path. The UI still receives the structured status.
                    Timber.tag(TAG).i("Wallet status reports an error")
                }
            }
            val oldTxCount = _transactions.value.size
            val updatedTxs =
                (
                    wallet.history?.all?.sortedWith(comparator = { o1, o2 ->
                        o2.timestamp.compareTo(o1.timestamp)
                    }) ?: listOf()
                ).fastDistinctBy {
                    it.getListKey()
                }
            _transactions.update { updatedTxs }
            // Compare against an existing snapshot to avoid treating the initial
            // history load as a batch of incoming notifications.
            if (oldTxCount > 0 && updatedTxs.size > oldTxCount) {
                val hasNewIncoming =
                    updatedTxs.take(updatedTxs.size - oldTxCount).any {
                        it.direction == TransactionInfo.Direction.Direction_In
                    }
                if (hasNewIncoming) {
                    _incomingTx.tryEmit(incomingSession.get())
                }
            }
            if (!backgroundSync) {
                val account = wallet.getAccountIndex()
                _accountOwner.value = if (wallet.history?.accountIndex == account) WalletAccount(wallet, account, _profile.value) else null
                refreshSubaddresses(wallet)
                _activeAccount.update { account }
                _coins.update {
                    (wallet.coins?.all ?: listOf()).fastFilter {
                        !it.spent && it.subaddrAccount == account
                    }
                }
                _accounts.update { readAccounts(wallet) }
            }
        }
    }

    private inline fun attemptStateChange(
        label: String,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Timber.tag(TAG).w("$label failed")
        }
    }

    private fun readAccounts(wallet: Wallet): List<AccountInfo> {
        val count = runCatching { wallet.getNumAccounts() }.getOrDefault(0)
        if (count <= 0) return emptyList()
        return (0 until count).mapNotNull { index ->
            runCatching {
                AccountInfo(
                    index = index,
                    label = wallet.getAccountLabelFor(index),
                    address = wallet.getAddress(index),
                    balance =
                        if (AnonConfig.viewOnly) {
                            wallet.viewOnlyBalanceFor(index)
                        } else {
                            wallet.getBalanceFor(index)
                        },
                    unlockedBalance =
                        if (AnonConfig.viewOnly) {
                            wallet.viewOnlyBalanceFor(index)
                        } else {
                            wallet.getUnlockedBalanceFor(index)
                        },
                )
            }.getOrNull()
        }
    }

    // Every open starts a fresh UI session, even when reopening the same profile.
    // A fresh unlock for a closed light-wallet session preserves the lock overlay until
    // the wallet is authenticated and reopened.
    @Synchronized
    fun resetSession(
        profile: WalletProfile,
        preserveLock: Boolean = false,
    ) {
        val keepLock = preserveLock && freshWalletUnlockRequired && _backgroundSync.value
        AnonConfig.context?.let { AnonConfig.clearSpendCacheFiles(it) }
        ProcessRoutePayloads.clearWalletPayloads()
        _profile.value = profile
        _transactions.value = emptyList()
        _subAddresses.value = emptyList()
        _coins.value = emptyList()
        _accounts.value = emptyList()
        _activeAccount.value = 0
        _accountOwner.value = null
        _balanceInfo.value = null
        _unLockedBalance.value = null
        _walletStatus.value = null
        lastSyncPublishNanos = 0L
        _syncProgress.value = null
        _connectedDaemon.value = null
        _connectionStatus.value = null
        nativeBackgroundSync = NativeBackgroundSync.NOT_ATTEMPTED
        _isLoading.value = false
        _lightWallet.value = false
        if (!keepLock) {
            _backgroundSync.value = false
            freshWalletUnlockRequired = false
            _offline.value = false
        }
        incomingSession.incrementAndGet()
        while (_unlockShortcut.tryReceive().isSuccess) {
            // Discard actions queued for the previous wallet session.
        }
    }

    @Synchronized
    internal fun completeFreshUnlock(profile: WalletProfile) {
        if (!freshWalletUnlockRequired) return
        _profile.value = profile
        _backgroundSync.value = false
        nativeBackgroundSync = NativeBackgroundSync.NOT_ATTEMPTED
        freshWalletUnlockRequired = false
        _offline.value = false
    }

    @Synchronized
    fun setProfile(profile: WalletProfile) {
        if (nativeBackgroundSync == NativeBackgroundSync.FAULT) return
        if (_profile.value != profile) resetSession(profile)
    }

    /*
     * Selects a subaddress account. This is not a wallet switch: all accounts share the
     * same keys and wallet file. History and coins are re-read for the new major index
     * so balances from one account never appear under another.
     */
    suspend fun selectAccount(index: Int): Boolean =
        walletNetworkMutex.withLock {
            synchronized(this) {
                if (backgroundSync || backgroundSyncRunning) return@withLock false
                val wallet = getWallet ?: return@withLock false
                try {
                    if (index < 0 || index >= wallet.getNumAccounts()) return@withLock false
                    if (index != wallet.getAccountIndex()) {
                        // Invalidate the visible owner before native disposal so concurrent
                        // construction checks fail closed during the account switch.
                        _accountOwner.value = null
                        // Drafts belong to one account. Invalidate the native objects and any
                        // in-memory navigation requests before changing the active index.
                        wallet.disposePendingTransaction()
                        AnonConfig.context?.let { AnonConfig.clearSpendCacheFiles(it) }
                        ProcessRoutePayloads.clearWalletPayloads()
                    }
                    // Selection can change the local wallet index before native snapshot refresh
                    // fails. Never leave old-account amounts/outputs beneath the current index.
                    _transactions.value = emptyList()
                    _subAddresses.value = emptyList()
                    _coins.value = emptyList()
                    _accountOwner.value = null
                    _balanceInfo.value = null
                    _unLockedBalance.value = null
                    wallet.setAccountIndex(index)
                    wallet.coins?.refresh()
                    update()
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    Timber.tag(TAG).e("Account selection failed")
                    false
                } finally {
                    _activeAccount.value = wallet.getAccountIndex()
                }
            }
        }

    suspend fun addAccount(label: String): Boolean =
        walletNetworkMutex.withLock {
            synchronized(this) {
                if (backgroundSync || backgroundSyncRunning) return@withLock false
                val wallet = getWallet ?: return@withLock false
                try {
                    val trimmed = label.trim()
                    val accountLabel =
                        if (trimmed.isNotEmpty()) {
                            trimmed
                        } else {
                            AnonConfig.context?.getString(R.string.account_default_label, wallet.getNumAccounts())
                                ?: return@withLock false
                        }
                    wallet.addAccount(accountLabel)
                    if (!wallet.store()) return@withLock false
                    update()
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    Timber.tag(TAG).e("addAccount failed")
                    false
                }
            }
        }

    suspend fun updateAccountLabel(
        accountIndex: Int,
        label: String,
    ): Boolean =
        walletNetworkMutex.withLock {
            synchronized(this) {
                if (backgroundSync || backgroundSyncRunning) return@withLock false
                val wallet = getWallet ?: return@withLock false
                val normalized = label.trim()
                if (normalized.isEmpty() || normalized.length > 32) return@withLock false
                try {
                    if (accountIndex !in 0 until wallet.getNumAccounts()) return@withLock false
                    val previous = wallet.getAccountLabelFor(accountIndex)
                    wallet.setAccountLabelFor(accountIndex, normalized)
                    if (!wallet.store()) {
                        attemptStateChange("Account label rollback") {
                            wallet.setAccountLabelFor(accountIndex, previous)
                        }
                        update()
                        return@withLock false
                    }
                    update()
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    Timber.tag(TAG).e("updateAccountLabel failed")
                    false
                }
            }
        }

    internal fun isCurrentAccount(owner: WalletAccount): Boolean =
        !backgroundSync && !backgroundSyncRunning && _accountOwner.value == owner &&
            getWallet === owner.wallet && WalletSession.profile == owner.profile &&
            owner.wallet.getAccountIndex() == owner.index

    /** Verifies an active-account output through [dev.uhden.model.Coins] before storing. */
    internal suspend fun setOutputFrozen(
        owner: WalletAccount,
        output: CoinsInfo,
    ): Boolean =
        walletNetworkMutex.withLock {
            synchronized(this) {
                WalletProfileStore.tryProfileMutation(onBusy = { false }) {
                    val wallet = owner.wallet

                    if (!isCurrentAccount(owner) || output !in _coins.value) return@tryProfileMutation false
                    if (wallet.isLightWallet) return@tryProfileMutation false
                    try {
                        val coins = wallet.coins ?: return@tryProfileMutation false
                        coins.changeFrozen(output, owner.index)
                        if (!isCurrentAccount(owner)) {
                            _coins.value = emptyList()
                            return@tryProfileMutation false
                        }
                        _coins.value = coins.all.fastFilter { !it.spent && it.subaddrAccount == owner.index }
                        val stored = wallet.store()
                        if (!stored) {
                            // Compensate the in-memory flag when persistence failed so a later
                            // spend cannot use a state the UI reported as failed.
                            try {
                                val current = coins.all.firstOrNull { it.pub_key.equals(output.pub_key, ignoreCase = true) }
                                if (current != null) coins.changeFrozen(current, owner.index)
                                _coins.value = coins.all.fastFilter { !it.spent && it.subaddrAccount == owner.index }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                _coins.value = emptyList()
                                Timber.tag(TAG).e("Output freeze rollback failed")
                            }
                        }
                        // Publish the observed native balances/rows even when persistence fails,
                        // so the UI never keeps advertising a stale spendable balance.
                        update()
                        stored && isCurrentAccount(owner)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        _coins.value = emptyList()
                        Timber.tag(TAG).e("setOutputFrozen failed")
                        false
                    }
                }
            }
        }

    fun setLoading(b: Boolean) {
        this._isLoading.update { b }
    }

    fun emitUnlockShortcut(shortcut: LockScreenShortCut) {
        _unlockShortcut.trySend(shortcut)
    }

    suspend fun enterBackgroundSync(): Boolean {
        bgSyncMutex.lock()
        try {
            if (getWallet == null || backgroundSync) return false
            // Publish the lock and discard sensitive UI state before waiting for network or
            // lifecycle locks, so a long Tor/refresh operation cannot expose the unlocked UI.
            _backgroundSync.value = true
            nativeBackgroundSync = NativeBackgroundSync.NOT_ATTEMPTED
            clearSensitiveLockState()
            emitUnlockShortcut(LockScreenShortCut.HOME)
            return withOperationLocks {
                val wallet = getWallet
                if (wallet == null) {
                    _backgroundSync.value = false
                    nativeBackgroundSync = NativeBackgroundSync.NOT_ATTEMPTED
                    return@withOperationLocks false
                }
                try {
                    wallet.disposePendingTransaction()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Timber.tag(TAG).w("Could not clear pending draft on lock")
                }
                if (AnonConfig.viewOnly) return@withOperationLocks true
                _blockUpdates.set(true)
                try {
                    if (wallet.isLightWallet || offline || !isTransportApplied(wallet)) {
                        // Light-wallet refresh needs the spend key, and an offline or
                        // unapplied route must not start background sync. Close the native
                        // wallet so spend capability is gone while locked, and require a
                        // fresh PIN-authenticated open.
                        val manager = WalletManager.instance
                        val context = AnonConfig.context
                        val profile = WalletSession.profile
                        val closed =
                            try {
                                wallet.pauseRefresh()
                                wallet.setOffline(true)
                                manager != null && context != null &&
                                    manager.managedWalletAt(WalletProfileStore.walletFile(context, profile)) === wallet &&
                                    manager.close(wallet) { WalletSession.reset() }
                            } catch (cancelled: CancellationException) {
                                markBackgroundSyncFault(wallet)
                                throw cancelled
                            } catch (_: Exception) {
                                false
                            }
                        if (!closed) {
                            markBackgroundSyncFault(wallet)
                            Timber.tag(TAG).e("Could not close light-wallet session for lock")
                            return@withOperationLocks false
                        }
                        setOffline(true)
                        nativeBackgroundSync = NativeBackgroundSync.NOT_ATTEMPTED
                        freshWalletUnlockRequired = true
                        Timber.tag(TAG).i("Closed wallet session for lock")
                        return@withOperationLocks true
                    }
                    if (offline || !isTransportApplied(wallet)) {
                        // Never let a lost or unapplied transport start a fresh network path
                        // while entering the locked background-sync mode.
                        markBackgroundSyncFault(wallet)
                        Timber.tag(TAG).w("Cannot enter background sync without an applied transport")
                        return@withOperationLocks false
                    }
                    if (wallet.isInitialized && wallet.startBackgroundSync()) {
                        nativeBackgroundSync = NativeBackgroundSync.RUNNING
                        Timber.tag(TAG).i("Entered background sync")
                        return@withOperationLocks true
                    }
                    // Failure may leave spend keys live. Keep the overlay locked and stop
                    // network activity; recovery requires a fresh wallet session.
                    markBackgroundSyncFault(wallet)
                    Timber.tag(TAG).e("Native background sync did not start")
                    return@withOperationLocks false
                } catch (cancelled: CancellationException) {
                    markBackgroundSyncFault(wallet)
                    throw cancelled
                } catch (_: Exception) {
                    markBackgroundSyncFault(wallet)
                    Timber.tag(TAG).e("startBackgroundSync error")
                    return@withOperationLocks false
                } finally {
                    _blockUpdates.set(false)
                }
            }
        } finally {
            bgSyncMutex.unlock()
        }
    }

    private fun markBackgroundSyncFault(wallet: Wallet) {
        if (getWallet !== wallet) return
        recordBackgroundSyncFault()
        try {
            try {
                wallet.pauseRefresh()
            } finally {
                wallet.setOffline(true)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Timber.tag(TAG).e("Could not pause background sync after lock fault")
        }
    }

    private fun clearSensitiveLockState() {
        AnonConfig.context?.applicationContext?.let {
            SecureClipboard.clear(it)
            AnonConfig.clearSpendCacheFiles(it)
        }
        ProcessRoutePayloads.clearWalletPayloads()
    }

    internal fun recordBackgroundSyncFault() {
        nativeBackgroundSync = NativeBackgroundSync.FAULT
        _backgroundSync.value = true
        freshWalletUnlockRequired = true
        clearSensitiveLockState()
        try {
            disposePendingDraft()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Timber.tag(TAG).w("Could not clear pending draft on lock fault")
        }
        setOffline(true)
        setConnectionStatus(Wallet.ConnectionStatus.ConnectionStatus_Disconnected)
        setLoading(false)
    }

    /*
     * Leaves background sync and restores the spend key. [pin] must already have been
     * verified against the PIN hash by the lock screen. wallet2 wants the wallet password,
     * which for a keystore-bound wallet is the device secret, not the PIN; only a legacy
     * wallet that never migrated is still keyed to the PIN.
     */
    internal suspend fun exitBackgroundSync(
        pin: String,
        owner: WalletPinSession?,
    ): Boolean {
        bgSyncMutex.lock()
        try {
            return withOperationLocks {
                if (nativeBackgroundSync == NativeBackgroundSync.FAULT || freshWalletUnlockRequired) {
                    return@withOperationLocks false
                }
                val context = AnonConfig.context ?: return@withOperationLocks false
                WalletProfileStore.tryProfileMutation(onBusy = { false }) {
                    if (owner == null || !owner.current()) return@tryProfileMutation false
                    val wallet = owner.wallet
                    // An overlay can be active without native background sync, such as while a
                    // session is still starting. A recorded native fault is rejected above.
                    if (!backgroundSyncRunning) {
                        _backgroundSync.value = false
                        update()
                        return@tryProfileMutation true
                    }
                    if (AnonConfig.viewOnly) {
                        _backgroundSync.value = false
                        nativeBackgroundSync = NativeBackgroundSync.NOT_ATTEMPTED
                        update()
                        return@tryProfileMutation true
                    }
                    var stopped = false
                    _blockUpdates.set(true)
                    try {
                        val walletName = owner.profile.walletName
                        val password =
                            if (WalletKey.exists(context, walletName)) WalletKey.load(context, walletName) else pin
                        if (wallet.stopBackgroundSync(password)) {
                            _backgroundSync.value = false
                            nativeBackgroundSync = NativeBackgroundSync.NOT_ATTEMPTED
                            stopped = true
                        } else {
                            Timber.tag(TAG).e("stopBackgroundSync returned false")
                        }
                    } catch (cancelled: CancellationException) {
                        markBackgroundSyncFault(wallet)
                        throw cancelled
                    } catch (_: Exception) {
                        markBackgroundSyncFault(wallet)
                        Timber.tag(TAG).e("stopBackgroundSync error")
                    } finally {
                        _blockUpdates.set(false)
                    }
                    if (!stopped) return@tryProfileMutation false
                    // Publish the refreshed wallet state only after _blockUpdates is cleared.
                    update()
                    try {
                        if (!offline && isTransportApplied(wallet)) wallet.startRefresh()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Spend-key restoration succeeded, but keep the wallet visibly offline if
                        // the resume request fails rather than reporting a ready connection.
                        attemptStateChange("Wallet offline fallback") {
                            wallet.setOffline(true)
                        }
                        setOffline(true)
                        Timber.tag(TAG).e("Could not restart refresh after unlock")
                    }
                    Timber.tag(TAG).i("Exited background sync")
                    true
                }
            }
        } finally {
            bgSyncMutex.unlock()
        }
    }

    fun setConnectionStatus(status: Wallet.ConnectionStatus) {
        _connectionStatus.value = status
        _connectedDaemon.update { it?.copy(connectionStatus = status) }
    }

    @Synchronized
    internal fun recordDaemonStatus(
        wallet: Wallet,
        status: Wallet.ConnectionStatus,
        height: Long,
    ) {
        if (getWallet !== wallet || offline || !isTransportApplied(wallet)) return
        _connectionStatus.value = status
        _connectedDaemon.update { it?.copy(connectionStatus = status, daemonHeight = height) }
    }

    fun updateDaemon(daemonInfo: DaemonInfo) {
        this._connectedDaemon.update { daemonInfo }
    }

    /** LWS reports scan and chain heights separately. Only an exact positive match completes a scan. */
    internal fun updateLwsProgress(
        scanned: Long,
        chain: Long,
    ): Boolean {
        if (chain <= 0L || scanned !in 0L until chain) {
            clearSyncState()
            return chain > 0L && scanned == chain
        }
        // A rounded Float can otherwise signal completion with blocks still outstanding.
        val progress = (scanned.toDouble() / chain).toFloat().coerceAtMost(Math.nextDown(1f))
        syncUpdate(SyncProgress(progress, chain - scanned))
        return false
    }

    fun syncUpdate(syncProgress: SyncProgress) {
        val done = syncProgress.progress == 1f || syncProgress.left == 0L
        val now = System.nanoTime()
        if (!done && _syncProgress.value != null && now - lastSyncPublishNanos < SYNC_PUBLISH_INTERVAL_NANOS) {
            return
        }
        lastSyncPublishNanos = now
        _syncProgress.update { if (done) null else syncProgress }
        if (done && !_offline.value && !backgroundSync && !backgroundSyncFaulted && hasManagedWallet()) {
            _connectionStatus.update { Wallet.ConnectionStatus.ConnectionStatus_Connected }
        }
    }

    /** Clear transient progress after transport loss or a failed route apply without marking connected. */
    internal fun clearSyncState() {
        lastSyncPublishNanos = 0L
        _syncProgress.value = null
    }

    fun toggleHideAmounts() {
        hideAmountsFlow.update { !it }
    }

    fun setHideAmounts(hidden: Boolean) {
        hideAmountsFlow.value = hidden
    }

    fun setOffline(offline: Boolean) {
        _offline.update { offline || backgroundSyncFaulted }
    }

    private fun refreshSubaddresses(wallet: Wallet) {
        _subAddresses.value =
            try {
                wallet.getAllUsedSubAddresses().reversed()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IllegalStateException) {
                emptyList()
            } catch (_: ArithmeticException) {
                emptyList()
            }
    }

    internal suspend fun latestReceiveAddress(owner: WalletAccount): Subaddress? =
        walletNetworkMutex.withLock {
            synchronized(this) {
                if (!isCurrentAccount(owner)) return@withLock null
                try {
                    owner.wallet.latestSubaddress(owner.index)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: IllegalStateException) {
                    null
                } catch (_: ArithmeticException) {
                    null
                }
            }
        }

    internal suspend fun issueReceiveAddress(owner: WalletAccount): Subaddress? =
        walletNetworkMutex.withLock {
            synchronized(this) {
                WalletProfileStore.tryProfileMutation(onBusy = { null }) {
                    if (!isCurrentAccount(owner)) return@tryProfileMutation null
                    val address =
                        try {
                            owner.wallet.issueSubaddress(owner.index)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: IllegalStateException) {
                            null
                        } catch (_: ArithmeticException) {
                            null
                        } ?: return@tryProfileMutation null
                    if (!isCurrentAccount(owner)) return@tryProfileMutation null
                    refreshSubaddresses(owner.wallet)
                    address
                }
            }
        }

    internal suspend fun setTransactionNote(
        wallet: Wallet,
        profile: WalletProfile,
        transactionInfo: TransactionInfo,
        note: String,
    ): Boolean =
        walletNetworkMutex.withLock {
            synchronized(this) {
                val hash = transactionInfo.hash ?: return@withLock false
                if (backgroundSync || backgroundSyncRunning || getWallet !== wallet ||
                    WalletSession.profile != profile ||
                    _transactions.value.none {
                        it.hash == hash &&
                            it.accountIndex == transactionInfo.accountIndex &&
                            it.direction == transactionInfo.direction
                    }
                ) {
                    return@withLock false
                }
                try {
                    val previous = wallet.getUserNote(hash).orEmpty()
                    if (!wallet.setUserNote(hash, note)) return@withLock false
                    if (!wallet.store()) {
                        attemptStateChange("Transaction note rollback") {
                            check(wallet.setUserNote(hash, previous)) { "rejected" }
                        }
                        wallet.refreshHistory()
                        if (getWallet === wallet && WalletSession.profile == profile) update()
                        return@withLock false
                    }
                    wallet.refreshHistory()
                    if (getWallet === wallet && WalletSession.profile == profile) update()
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
            }
        }

    suspend fun updateAddressLabel(
        label: String,
        address: Subaddress,
    ): Boolean =
        walletNetworkMutex.withLock {
            synchronized(this) {
                WalletProfileStore.tryProfileMutation(onBusy = { false }) {
                    val wallet = getWallet ?: return@tryProfileMutation false
                    if (backgroundSync || backgroundSyncRunning || address.accountIndex != wallet.getAccountIndex()) {
                        return@tryProfileMutation false
                    }
                    val normalized = Subaddress.normalizeLabel(label) ?: return@tryProfileMutation false
                    try {
                        if (wallet.getSubaddress(address.accountIndex, address.addressIndex) != address.address) {
                            return@tryProfileMutation false
                        }
                        val previous = wallet.getSubaddressLabel(address.addressIndex)
                        if (previous == normalized) return@tryProfileMutation true
                        wallet.setSubaddressLabel(address.addressIndex, normalized)
                        if (wallet.getSubaddressLabel(address.addressIndex) != normalized || !wallet.store()) {
                            attemptStateChange("Subaddress label rollback") {
                                wallet.setSubaddressLabel(address.addressIndex, previous)
                            }
                            refreshSubaddresses(wallet)
                            return@tryProfileMutation false
                        }
                        refreshSubaddresses(wallet)
                        true
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: IllegalStateException) {
                        false
                    }
                }
            }
        }

    suspend fun refresh() {
        if (!refreshRunning.compareAndSet(false, true)) return
        try {
            walletNetworkMutex.withLock {
                val wallet = getWallet ?: return@withLock
                val profile = WalletSession.profile
                if (!wallet.isInitialized || backgroundSync || backgroundSyncRunning ||
                    WalletManager.instance?.wallet !== wallet || WalletSession.profile != profile
                ) {
                    return@withLock
                }
                try {
                    if (!offline && isTransportApplied(wallet) &&
                        connectionStatusValue == Wallet.ConnectionStatus.ConnectionStatus_Connected
                    ) {
                        setLoading(true)
                        wallet.startRefresh()
                    }
                    wallet.refreshHistory()
                } catch (cancelled: CancellationException) {
                    setLoading(false)
                    throw cancelled
                } catch (failure: Exception) {
                    setLoading(false)
                    throw failure
                }
            }
        } finally {
            refreshRunning.set(false)
        }
    }

    suspend fun resyncBlockchain(): Result<Boolean> {
        if (!resyncRunning.compareAndSet(false, true)) {
            return Result.failure(Exception("A blockchain rescan is already active"))
        }
        return try {
            walletNetworkMutex.withLock {
                try {
                    val wallet = getWallet
                    if (wallet == null || backgroundSync || backgroundSyncRunning || offline ||
                        !isTransportApplied(wallet) ||
                        connectionStatusValue != Wallet.ConnectionStatus.ConnectionStatus_Connected
                    ) {
                        return@withLock Result.failure(Exception("Please connect to daemon for resync"))
                    }
                    setLoading(true)
                    wallet.rescanBlockchainAsync()
                    Result.success(true)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    Timber.tag(TAG).e("Rescan request failed")
                    Result.failure(e)
                } finally {
                    setLoading(false)
                }
            }
        } finally {
            resyncRunning.set(false)
        }
    }

    private val resyncRunning = AtomicBoolean(false)
    private val refreshRunning = AtomicBoolean(false)

    @Volatile
    private var lastSyncPublishNanos = 0L

    private val getWallet get() = WalletManager.instance?.wallet
}
