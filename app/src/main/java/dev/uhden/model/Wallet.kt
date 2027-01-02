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

package dev.uhden.model

import dev.uhden.services.KeyImageApproval
import timber.log.Timber
import java.io.File

/**
 * Kotlin facade over one native wallet2 wallet handle.
 *
 * The object itself is a thin wrapper: [handle] is a raw pointer owned by the native
 * layer, and every `external` method forwards to the JNI adapter in
 * `app/src/main/cpp/anonero.cpp`. It is valid only while [WalletManager] still owns the
 * wallet; closing the wallet makes the handle unusable.
 *
 * [accountIndex] is the active subaddress account, shared by balance, history, and
 * transaction construction. It is not a wallet identity: all accounts belong to the same
 * wallet file and keys. A [Wallet] created for the decoy profile is a different native
 * wallet, not another account.
 *
 * Methods that mutate wallet state or store it to disk block on native I/O. Use them off
 * the main thread and keep the managed instance in [WalletManager].
 */
class Wallet {
    @Volatile
    var isSynchronized = false

    @Volatile
    var isInitialized = false

    // True while wallet2 is talking to a monero-lws server instead of a monerod.
    @Volatile
    var isLightWallet = false
        private set

    /** Last proxy URI accepted by the native wallet, used to roll back failed changes. */
    @Volatile
    internal var appliedProxy: String = ""
        private set

    @Volatile
    private var accountIndex = 0
    private var handle: Long = 0
    private var listenerHandle: Long = 0
    private val listenerLifecycle = Any()

    @Volatile
    private var pendingTransaction: PendingTransaction? = null

    @Volatile
    private var unsignedTransaction: UnsignedTransaction? = null

    @Volatile
    private var unsignedAccount: Int? = null

    // One monitor per borrowed wallet2 collection, including concurrent first access.
    private val historyLazy = lazy { TransactionHistory(getHistoryJ(), accountIndex) }
    private val coinsLazy = lazy { Coins(getCoinsJ()) }
    val history: TransactionHistory? get() = historyLazy.value
    val coins: Coins? get() = coinsLazy.value
    private val draftLock = Any()
    private val draftDisposalLock = Any()
    private val retainedPendingDisposals = RetainedDraftFailures<PendingTransaction>()
    private val retainedUnsignedDisposals = RetainedDraftFailures<UnsignedTransaction>()

    internal fun invalidateBorrowedHandles() {
        if (historyLazy.isInitialized()) historyLazy.value.invalidate()
        if (coinsLazy.isInitialized()) coinsLazy.value.invalidate()
    }

    internal constructor(handle: Long) {
        this.handle = handle
    }

    fun getPendingTx(): PendingTransaction? = pendingTransaction

    fun getUnsginedTx(): UnsignedTransaction? = unsignedTransaction

    internal fun getUnsignedTxAccount(): Int? = unsignedAccount

    internal constructor(handle: Long, accountIndex: Int) {
        this.handle = handle
        this.accountIndex = accountIndex
    }

    fun getAccountIndex(): Int = accountIndex

    fun setAccountIndex(accountIndex: Int) {
        this.accountIndex = accountIndex
        refreshHistory()
    }

    val name: String
        get() = getPath()?.let { File(it).name }.toString()

    /** Returns the recovery words for display/backup. Treat the result as a secret. */
    external fun getSeed(offset: String?): String?

    /** Returns legacy-mnemonic recovery words. Treat the result as a secret. */
    external fun getLegacySeed(offset: String?): String?

    external fun isPolyseedSupported(offset: String?): Boolean

    external fun getSeedLanguage(): String?

    val status: Status
        get() = statusWithErrorString()
    val fullStatus: Status
        get() {
            val walletStatus = statusWithErrorString()
            walletStatus.connectionStatus = connectionStatus
            return walletStatus
        }

    private external fun statusWithErrorString(): Status

    @Synchronized
    external fun setPassword(password: String?): Boolean

    val address: String
        get() = getAddress(accountIndex)

    fun getAddress(accountIndex: Int): String = getAddressJ(accountIndex, 0)

    private fun getSubaddress(addressIndex: Int): String = getAddressJ(accountIndex, addressIndex)

    fun getSubaddress(
        accountIndex: Int,
        addressIndex: Int,
    ): String = getAddressJ(accountIndex, addressIndex)

    private external fun getAddressJ(
        accountIndex: Int,
        addressIndex: Int,
    ): String

    internal fun buildSubaddressObject(
        accountIndex: Int,
        subAddressIndex: Int,
    ): Subaddress =
        Subaddress(
            accountIndex,
            subAddressIndex,
            getAddressJ(accountIndex, subAddressIndex).also { check(it.isNotBlank()) { "Subaddress unavailable" } },
            getSubaddressLabel(accountIndex, subAddressIndex),
        )

    fun getSubaddressObject(subAddressIndex: Int): Subaddress = getSubaddressObject(accountIndex, subAddressIndex)

    fun getSubaddressObject(
        accountIndex: Int,
        subAddressIndex: Int,
    ): Subaddress {
        val subaddress = buildSubaddressObject(accountIndex, subAddressIndex)
        for (info in history?.all.orEmpty()) {
            if (info.accountIndex == accountIndex && info.addressIndex == subAddressIndex &&
                info.direction == TransactionInfo.Direction.Direction_In
            ) {
                subaddress.amount = Math.addExact(subaddress.amount, info.amount)
            }
        }
        return subaddress
    }

    // Public account label; the wallet's own "Untitled account" default is replaced by a shorter label.
    fun getAccountLabelFor(accountIndex: Int): String = getAccountLabel(accountIndex)

    internal fun storedAccountLabel(accountIndex: Int): String = getSubaddressLabel(accountIndex, 0)

    fun setAccountLabelFor(
        accountIndex: Int,
        label: String?,
    ) = setSubaddressLabel(accountIndex, 0, label)

    fun getBalanceFor(accountIndex: Int): Long = getBalance(accountIndex)

    fun getUnlockedBalanceFor(accountIndex: Int): Long = getUnlockedBalance(accountIndex)

    fun getNumSubaddressesFor(accountIndex: Int): Int = getNumSubaddresses(accountIndex)

    external fun getPath(): String?

    val networkType: NetworkType?
        get() = NetworkType.fromInteger(nettype())

    external fun nettype(): Int

    external fun getIntegratedAddress(paymentId: String?): String?

    /** Returns the private view key. Only use for explicit key export/backup flows. */
    external fun getSecretViewKey(): String

    /** Returns the private spend key. Only use for explicit key export/backup flows. */
    external fun getSecretSpendKey(): String

    fun store(): Boolean = store("")

    @Synchronized
    external fun store(path: String?): Boolean

    fun close(): Boolean = WalletManager.instance?.close(this) == true

    external fun getFilename(): String

    /**
     * Initializes wallet2 with the manager's current daemon and proxy snapshot. Returns
     * false when this is not the managed wallet, TLS/LWS inputs are incomplete, or
     * wallet2 rejects the configuration. Refresh is started separately after routing.
     */
    fun init(
        upperTransactionSizeLimit: Long,
        lightWallet: Boolean = false,
    ): Boolean {
        isInitialized = false
        isLightWallet = false
        appliedProxy = ""
        val manager = WalletManager.instance ?: return false
        if (manager.wallet !== this) return false
        val daemon = manager.getDaemonAddress().orEmpty()
        if (lightWallet && daemon.isEmpty()) return false
        val useTls = daemon.startsWith("https://", ignoreCase = true)
        isInitialized =
            initJ(
                daemon,
                upperTransactionSizeLimit,
                manager.daemonUsername,
                manager.daemonPassword,
                manager.proxy,
                useTls,
                lightWallet,
            )
        if (isInitialized) {
            isLightWallet = lightWallet
            appliedProxy = manager.proxy
        }
        return isInitialized
    }

    private external fun initJ(
        daemonAddress: String,
        upperTransactionSizeLimit: Long,
        daemonUsername: String,
        daemonPassword: String,
        proxyAddress: String,
        useTls: Boolean,
        lightWallet: Boolean,
    ): Boolean

    // Registers/logs in this wallet with the LWS server. Only valid in light-wallet mode.
    internal fun loginToUntrustedLws(): Boolean = untrustedLwsLogin({ setTrustedDaemon(false) }, ::lightWalletLogin)

    private external fun lightWalletLogin(): Boolean

    external fun getRestoreHeight(): Long

    external fun setRestoreHeight(height: Long)

    private val connectionStatus: ConnectionStatus
        get() {
            val s = getConnectionStatusJ()
            return ConnectionStatus.values()[s]
        }

    private external fun getConnectionStatusJ(): Int

    /** JNI accepts only false and checks the resulting wallet2 trust state. */
    external fun setTrustedDaemon(trusted: Boolean): Boolean

    external fun setOffline(offline: Boolean)

    fun setProxy(address: String?): Boolean {
        val accepted = setProxyJ(address)
        if (accepted) appliedProxy = address.orEmpty()
        return accepted
    }

    fun clearProxy(): Boolean {
        val accepted = setProxyJ("")
        if (accepted) appliedProxy = ""
        return accepted
    }

    private external fun setProxyJ(address: String?): Boolean

    val balance: Long
        get() = getBalance(accountIndex)

    private external fun getBalance(accountIndex: Int): Long

    external fun viewOnlyBalance(): Long

    external fun viewOnlyBalanceFor(accountIndex: Int): Long

    external fun getBalanceAll(): Long

    val unlockedBalance: Long
        get() = getUnlockedBalance(accountIndex)

    external fun getUnlockedBalanceAll(): Long

    external fun getUnlockedBalance(accountIndex: Int): Long

    external fun isWatchOnly(): Boolean

    external fun getBlockChainHeight(): Long

    /** Returns the wallet height, or -1 when the handle is unavailable or the read fails. */
    internal fun getBlockChainHeightChecked(): Long = getBlockChainHeightCheckedJ()

    private external fun getBlockChainHeightCheckedJ(): Long

    external fun getApproximateBlockChainHeight(): Long

    /** Returns the approximate height, or -1 when the handle or read is unavailable. */
    internal fun getApproximateBlockChainHeightChecked(): Long = getApproximateBlockChainHeightCheckedJ()

    private external fun getApproximateBlockChainHeightCheckedJ(): Long

    external fun getDaemonBlockChainHeight(): Long

    /** Returns the daemon height, or -1 when the handle or read is unavailable. */
    internal fun getDaemonBlockChainHeightChecked(): Long = getDaemonBlockChainHeightCheckedJ()

    private external fun getDaemonBlockChainHeightCheckedJ(): Long

    external fun getDaemonBlockChainTargetHeight(): Long

    /** Returns the daemon target height, or -1 when the handle or read is unavailable. */
    internal fun getDaemonBlockChainTargetHeightChecked(): Long = getDaemonBlockChainTargetHeightCheckedJ()

    private external fun getDaemonBlockChainTargetHeightCheckedJ(): Long

    external fun startRefresh()

    external fun pauseRefresh()

    external fun refresh(): Boolean

    external fun refreshAsync()

    private external fun rescanBlockchainAsyncJ()

    fun rescanBlockchainAsync() {
        isSynchronized = false
        rescanBlockchainAsyncJ()
    }

    // Both transaction wrappers share a review slot. Replacing a draft invalidates
    // any previously loaded unsigned set as well. Clear a wrapper handle only after the
    // native disposal reports success. A failed disposal keeps the wrapper owned by this
    // wallet, preventing close until a later disposal retry succeeds.
    private fun disposePending(transaction: PendingTransaction): Boolean =
        synchronized(draftDisposalLock) { disposePendingLocked(transaction) }

    private fun disposePendingLocked(transaction: PendingTransaction): Boolean {
        val disposed = runCatching { disposeTransaction(transaction) }.getOrDefault(false)
        if (disposed) {
            transaction.invalidate()
            retainedPendingDisposals.markDisposed(transaction)
            return true
        }
        retainedPendingDisposals.retain(transaction)
        Timber.tag("Wallet").w("Pending transaction disposal failed; wrapper retained")
        return false
    }

    private fun disposeUnsigned(transaction: UnsignedTransaction): Boolean =
        synchronized(draftDisposalLock) { disposeUnsignedLocked(transaction) }

    private fun disposeUnsignedLocked(transaction: UnsignedTransaction): Boolean {
        val disposed = runCatching { disposeUnsignedTransaction(transaction) }.getOrDefault(false)
        if (disposed) {
            transaction.invalidate()
            retainedUnsignedDisposals.markDisposed(transaction)
            return true
        }
        retainedUnsignedDisposals.retain(transaction)
        Timber.tag("Wallet").w("Unsigned transaction disposal failed; wrapper retained")
        return false
    }

    internal fun disposePendingTransaction(): Boolean =
        synchronized(draftDisposalLock) {
            var allDisposed = true
            for (pending in retainedPendingDisposals.snapshot()) {
                if (!disposePendingLocked(pending)) allDisposed = false
            }
            for (unsigned in retainedUnsignedDisposals.snapshot()) {
                if (!disposeUnsignedLocked(unsigned)) allDisposed = false
            }
            val pending: PendingTransaction?
            val unsigned: UnsignedTransaction?
            synchronized(draftLock) {
                pending = pendingTransaction
                pendingTransaction = null
                unsigned = unsignedTransaction
                unsignedTransaction = null
                unsignedAccount = null
            }
            pending?.let { if (!disposePendingLocked(it)) allDisposed = false }
            unsigned?.let { if (!disposeUnsignedLocked(it)) allDisposed = false }
            allDisposed &&
                !retainedPendingDisposals.hasFailures() &&
                !retainedUnsignedDisposals.hasFailures()
        }

    /** True while failed native disposal keeps a draft wrapper owned by this wallet. */
    internal fun hasRetainedDraftDisposals(): Boolean = retainedPendingDisposals.hasFailures() || retainedUnsignedDisposals.hasFailures()

    fun createSweepTransaction(
        dstAddr: String,
        priority: PendingTransaction.Priority,
        keyImages: ArrayList<String>,
        paymentId: String = "",
    ): PendingTransaction? {
        val account = accountIndex
        val preferredInputs = ArrayList(keyImages)
        checkExplicitSelection(preferredInputs, account, null)
        disposePendingTransaction()
        val txHandle = createSweepTransaction(dstAddr, paymentId, 0, priority.ordinal, account, preferredInputs)
        if (txHandle == 0L) return null
        val created =
            PendingTransaction(
                txHandle,
                PendingPayment(account, listOf(dstAddr), null, paymentId.ifEmpty { null }),
            )
        if (!acceptPending(created)) return null
        if (accountIndex != account) {
            disposePending(created)
            return null
        }
        synchronized(draftLock) {
            pendingTransaction = created
            unsignedTransaction = null
            unsignedAccount = null
        }
        return created
    }

    private fun acceptPending(created: PendingTransaction): Boolean {
        val accepted =
            try {
                created.status == PendingTransaction.Status.Status_Ok &&
                    created.getErrorString().isNullOrEmpty()
            } catch (_: Exception) {
                false
            }
        if (accepted) {
            return true
        }
        disposePending(created)
        return false
    }

    private external fun createTransactionJ(
        dstAddr: String,
        paymentId: String,
        amount: Long,
        mixinCount: Int,
        priority: Int,
        accountIndex: Int,
        keyImages: ArrayList<String>,
    ): Long

    private external fun signAndExportJ(
        inputFile: String?,
        outputFile: String?,
    ): String?

    /*
     * Builds a pending transaction for the active account. selectedUtxos are key images
     * from coin control; when non-empty, checkExplicitSelection verifies the selection before
     * wallet2 constructs anything. sweepAll uses the native sweep path and ignores the
     * amount. The returned transaction replaces any previous pending transaction.
     */
    @Throws(Exception::class)
    fun createTransaction(
        dst_addr: String?,
        amount: Long,
        sweepAll: Boolean = false,
        mixin_count: Int = 0,
        priority: PendingTransaction.Priority = PendingTransaction.Priority.Priority_Default,
        selectedUtxos: List<CoinsInfo> = arrayListOf(),
        paymentId: String = "",
    ): PendingTransaction {
        val account = accountIndex
        val destination = requireNotNull(dst_addr)
        val priority: Int = priority.ordinal
        val preferredInputs = selectedUtxos.map { it.key }.toCollection(ArrayList())
        checkExplicitSelection(preferredInputs, account, if (sweepAll) null else amount)
        disposePendingTransaction()
        val txHandle =
            if (sweepAll) {
                createSweepTransaction(
                    destination,
                    paymentId,
                    mixin_count,
                    priority,
                    account,
                    preferredInputs,
                )
            } else {
                createTransactionJ(
                    destination,
                    paymentId,
                    amount,
                    mixin_count,
                    priority,
                    account,
                    preferredInputs,
                )
            }
        if (txHandle == 0L) throw Exception("transaction construction returned no transaction")
        val request =
            PendingPayment(
                account,
                listOf(destination),
                if (sweepAll) null else listOf(amount),
                paymentId.ifEmpty { null },
            )
        val created = PendingTransaction(txHandle, request)
        if (!acceptPending(created)) throw Exception("transaction construction failed")
        if (accountIndex != account) {
            disposePending(created)
            throw Exception("Payment account changed")
        }
        synchronized(draftLock) {
            pendingTransaction = created
            unsignedTransaction = null
            unsignedAccount = null
        }
        return created
    }

    /*
     * Native multi-destination transaction. wallet2 builds one transaction set with all
     * outputs at once; this is not several independent sends. Amounts are in atomic
     * units and must have been parsed without floating point.
     */
    @Throws(Exception::class)
    fun createTransactionMultDest(
        account: Int,
        destinations: List<String>,
        amounts: List<Long>,
        priority: PendingTransaction.Priority = PendingTransaction.Priority.Priority_Default,
        selectedUtxos: List<CoinsInfo> = emptyList(),
    ): PendingTransaction {
        val addressesSnapshot = destinations.toList()
        val amountsSnapshot = amounts.toList()
        require(addressesSnapshot.isNotEmpty()) { "no destinations" }
        require(addressesSnapshot.size == amountsSnapshot.size) { "destination/amount count mismatch" }
        require(amountsSnapshot.all { it > 0 }) { "amounts must be positive" }
        val total = amountsSnapshot.fold(0L) { acc, value -> Math.addExact(acc, value) }
        require(total > 0L)
        check(account == accountIndex) { "Payment account changed" }
        val preferredInputs = selectedUtxos.map { it.key }.toCollection(ArrayList())
        checkExplicitSelection(preferredInputs, account, total)
        disposePendingTransaction()
        val txHandle =
            createTransactionMultDestJ(
                addressesSnapshot.toTypedArray(),
                amountsSnapshot.toLongArray(),
                0,
                priority.ordinal,
                account,
                preferredInputs,
            )
        if (txHandle == 0L) throw Exception("transaction construction returned no transaction")
        val created = PendingTransaction(txHandle, PendingPayment(account, addressesSnapshot, amountsSnapshot))
        if (!acceptPending(created)) throw Exception("transaction construction failed")
        if (accountIndex != account) {
            disposePending(created)
            throw Exception("Payment account changed")
        }
        synchronized(draftLock) {
            pendingTransaction = created
            unsignedTransaction = null
            unsignedAccount = null
        }
        return created
    }

    private external fun createTransactionMultDestJ(
        destinations: Array<String>,
        amounts: LongArray,
        mixinCount: Int,
        priority: Int,
        accountIndex: Int,
        keyImages: ArrayList<String>,
    ): Long

    // Exact fee estimate from wallet2 for the destination set. 0 means unavailable.
    fun estimateTransactionFee(
        destinations: List<Pair<String, Long>>,
        priority: PendingTransaction.Priority = PendingTransaction.Priority.Priority_Default,
    ): Long {
        if (destinations.isEmpty()) return 0
        return estimateTransactionFeeJ(
            destinations.map { it.first }.toTypedArray(),
            destinations.map { it.second }.toLongArray(),
            priority.ordinal,
        )
    }

    private external fun estimateTransactionFeeJ(
        destinations: Array<String>,
        amounts: LongArray,
        priority: Int,
    ): Long

    // Native close uses this same monitor. Check ownership after acquiring it so
    // a queued read cannot dereference a wallet closed during PIN approval.
    private fun <T> messageOperation(action: () -> T): T {
        val manager = checkNotNull(WalletManager.instance)
        return withListenerLifecycle {
            check(manager.wallet === this) { "Message wallet unavailable" }
            action()
        }
    }

    internal fun messageAddress(account: Int): String =
        messageOperation {
            check(account >= 0 && account == accountIndex)
            getAddress(account).also { check(it.isNotBlank()) }
        }

    // Standard UTF-8 keeps non-BMP characters and embedded NULs intact across JNI.
    internal fun signMessage(
        message: String,
        address: String,
    ): String =
        messageOperation {
            require(message.isNotEmpty() && address.isNotBlank())
            check(address == getAddress(accountIndex)) { "Signing account changed" }
            signMessageJ(message.encodeToByteArray(throwOnInvalidSequence = true), address.toByteArray(Charsets.UTF_8))
        }

    private external fun signMessageJ(
        message: ByteArray,
        address: ByteArray,
    ): String

    // A valid wallet2 signature does not establish a person's identity.
    fun verifySignedMessage(
        message: String,
        address: String,
        signature: String,
    ): Boolean =
        messageOperation {
            require(message.isNotEmpty() && address.isNotBlank() && signature.isNotBlank())
            verifySignedMessageJ(
                message.encodeToByteArray(throwOnInvalidSequence = true),
                address.encodeToByteArray(throwOnInvalidSequence = true),
                signature.encodeToByteArray(throwOnInvalidSequence = true),
            )
        }

    private external fun verifySignedMessageJ(
        message: ByteArray,
        address: ByteArray,
        signature: ByteArray,
    ): Boolean

    fun send(pendingTransaction: PendingTransaction): Boolean = pendingTransaction.commit("", overwrite = true)

    @Throws(java.lang.Exception::class)
    fun getUtxos(): List<CoinsInfo> = coins?.all ?: listOf()

    // Refresh before construction to catch outputs that changed while the UI held
    // the selection. An empty selection leaves input selection to wallet2.
    private fun checkExplicitSelection(
        keyImages: List<String>,
        account: Int,
        amount: Long?,
    ) {
        if (keyImages.isEmpty()) return
        val snapshot = checkNotNull(coins) { "current wallet outputs unavailable" }
        snapshot.refresh()
        validateCoinSelection(keyImages, snapshot.all, account, amount)
        check(accountIndex == account) { "active account changed" }
    }

    private external fun createSweepTransaction(
        dstAddr: String,
        paymentId: String,
        mixinCount: Int,
        priority: Int,
        accountIndex: Int,
        keyImages: ArrayList<String>,
    ): Long

    fun createSweepUnmixableTransaction(): PendingTransaction? {
        val account = accountIndex
        disposePendingTransaction()
        val txHandle = createSweepUnmixableTransactionJ()
        if (txHandle == 0L) return null
        val created = PendingTransaction(txHandle)
        if (!acceptPending(created)) return null
        if (accountIndex != account) {
            disposePending(created)
            return null
        }
        synchronized(draftLock) {
            pendingTransaction = created
            unsignedTransaction = null
            unsignedAccount = null
        }
        return created
    }

    private external fun createSweepUnmixableTransactionJ(): Long

    private external fun disposeTransaction(pendingTransaction: PendingTransaction?): Boolean

    private external fun disposeUnsignedTransaction(unsignedTransaction: UnsignedTransaction?): Boolean

    private external fun getHistoryJ(): Long

    private external fun getCoinsJ(): Long

    external fun exportOutputs(
        filename: String?,
        all: Boolean,
    ): Boolean

    external fun importOutputs(filename: String?): String?

    external fun exportKeyImages(
        filename: String?,
        all: Boolean,
    ): Boolean

    fun hasUnknownKeyImages(): Boolean =
        messageOperation {
            hasUnknownKeyImagesJ()
        }

    private external fun hasUnknownKeyImagesJ(): Boolean

    // JNI returns "Imported" on success or a fixed status message for failure.
    external fun importKeyImages(filename: String?): String?

    internal fun importApprovedKeyImages(
        filename: String,
        approval: KeyImageApproval,
        onResetFailure: () -> Unit,
    ): String? =
        approval.importOnce(
            ensureUntrusted = { WalletManager.instance?.wallet === this && setTrustedDaemon(false) },
            onResetFailure = onResetFailure,
        ) { endpoint ->
            check(WalletManager.instance?.wallet === this && isInitialized && !isLightWallet)
            importApprovedKeyImagesJ(filename, endpoint)
        }

    private external fun importApprovedKeyImagesJ(
        filename: String,
        approvedDaemon: String,
    ): String?

    fun loadUnsignedTransaction(inputFile: String?): UnsignedTransaction? {
        // Load and validate the replacement before discarding an existing draft. A
        // malformed QR/file must not erase the user's current pending or unsigned set.
        val account = accountIndex
        val unsignedTx: Long = loadUnsignedTx(inputFile)
        if (unsignedTx == 0L) return null
        val loaded = UnsignedTransaction(unsignedTx)
        var accepted = false
        try {
            if (!acceptsUnsignedTransaction(loaded.status, loaded.txCount)) return null
            if (accountIndex != account) return null
            val replaced =
                synchronized(draftLock) {
                    if (accountIndex != account) return null
                    val previous = pendingTransaction to unsignedTransaction
                    pendingTransaction = null
                    unsignedTransaction = loaded
                    unsignedAccount = account
                    accepted = true
                    previous
                }
            replaced.first?.let(::disposePending)
            replaced.second?.let(::disposeUnsigned)
            return loaded
        } finally {
            if (!accepted) {
                disposeUnsigned(loaded)
            }
        }
    }

    private external fun submitTransaction(filename: String?): String?

    private external fun loadUnsignedTx(inputFile: String?): Long

    fun refreshHistory() {
        history?.refreshWithNotes(this)
    }

    external fun stopBackgroundSync(password: String?): Boolean

    external fun startBackgroundSync(): Boolean

    fun refreshCoins() {
        if (isSynchronized) {
            coins?.refresh()
        }
    }

    /** Explicit output/key-image imports change the native transfer set even offline. */
    internal fun refreshCoinsAfterImport() {
        coins?.refresh()
    }

    private external fun setListenerJ(listener: WalletListener?): Long

    fun setListener(listener: WalletListener?) {
        synchronized(listenerLifecycle) {
            if (listenerHandle == 0L && listener == null) return
            val installed = setListenerJ(listener)
            check(installed != 0L) { "Wallet listener setup failed" }
            listenerHandle = installed
        }
    }

    // Use a separate monitor from store(), which wallet2 callbacks can invoke during close.
    internal fun <T> withListenerLifecycle(action: () -> T): T = synchronized(listenerLifecycle, action)

    external fun getDefaultMixin(): Int

    external fun setDefaultMixin(mixin: Int)

    external fun setUserNote(
        txid: String?,
        note: String?,
    ): Boolean

    external fun getUserNote(txid: String?): String?

    external fun getTxKey(txid: String?): String?

    fun addAccount() = addAccount(NEW_ACCOUNT_NAME)

    external fun addAccount(label: String?)

    var accountLabel: String?
        get() = getAccountLabel(accountIndex)
        set(label) {
            setAccountLabel(accountIndex, label)
        }

    private fun getAccountLabel(accountIndex: Int): String {
        var label = getSubaddressLabel(accountIndex, 0)
        if (label == NEW_ACCOUNT_NAME) {
            val address = getAddress(accountIndex)
            check(address.length >= 12) { "Account address unavailable" }
            label = address.take(6) + "\u2026" + address.takeLast(6)
        }
        return label
    }

    fun getSubaddressLabel(addressIndex: Int): String = getSubaddressLabel(accountIndex, addressIndex)

    private external fun getSubaddressLabel(
        accountIndex: Int,
        addressIndex: Int,
    ): String

    private fun setAccountLabel(
        accountIndex: Int,
        label: String?,
    ) {
        setSubaddressLabel(accountIndex, 0, label)
    }

    fun setSubaddressLabel(
        addressIndex: Int,
        label: String?,
    ) {
        setSubaddressLabel(accountIndex, addressIndex, label)
        refreshHistory()
    }

    private external fun setSubaddressLabel(
        accountIndex: Int,
        addressIndex: Int,
        label: String?,
    )

    external fun getNumAccounts(): Int

    val numSubAddresses: Int
        get() = getNumSubaddresses(accountIndex)

    private external fun getNumSubaddresses(accountIndex: Int): Int

    external fun addSubaddress(
        accountIndex: Int,
        label: String?,
    )

    val deviceType: Device
        get() = deviceTypeFromNative(getDeviceTypeJ())

    internal fun deviceTypeFromNative(device: Int): Device =
        when (device) {
            0 -> Device.Device_Software
            1 -> Device.Device_Ledger
            2 -> Device.Device_Trezor
            else -> Device.Device_Undefined
        }

    private external fun getDeviceTypeJ(): Int

    fun validateAddress(addressField: String): Boolean =
        WalletManager.instance?.networkType?.value?.let {
            isAddressValid(
                addressField,
                it,
            )
        } == true

    enum class Device(
        val accountLookahead: Int,
        val subaddressLookahead: Int,
    ) {
        Device_Undefined(0, 0),
        Device_Software(50, 200),
        Device_Ledger(5, 20),
        Device_Trezor(5, 20),
    }

    enum class StatusEnum {
        Status_Ok,
        Status_Error,
        Status_Critical,
    }

    enum class ConnectionStatus {
        ConnectionStatus_Disconnected,
        ConnectionStatus_Connected,
        ConnectionStatus_WrongVersion,
    }

    class Status internal constructor(
        status: Int,
        val errorString: String,
    ) {
        val status: StatusEnum
        var connectionStatus: ConnectionStatus? = null // optional

        init {
            this.status = StatusEnum.entries.toTypedArray()[status]
        }

        val isOk: Boolean
            get() = (
                status == StatusEnum.Status_Ok &&
                    (connectionStatus == null || connectionStatus == ConnectionStatus.ConnectionStatus_Connected)
            )

        override fun toString(): String = "Wallet.Status: $status/$errorString/$connectionStatus"
    }

    companion object {
        const val SWEEP_ALL = Long.MAX_VALUE

        // Matches wallet2's default account label; keep in sync with upstream generate_new_account().
        private const val NEW_ACCOUNT_NAME = "Untitled account"

        init {
            System.loadLibrary("anonero")
        }

        @JvmStatic
        external fun getDisplayAmount(amount: Long): String

        @JvmStatic
        external fun generatePaymentId(): String

        @JvmStatic
        external fun isPaymentIdValid(payment_id: String): Boolean

        @JvmStatic
        external fun isAddressValid(
            address: String?,
            networkType: Int,
        ): Boolean

        @JvmStatic
        external fun getPaymentIdFromAddress(
            address: String?,
            networkType: Int,
        ): String?

        @JvmStatic
        external fun getMaximumAllowedAmount(): Long
    }
}

/** Initialization or login may change wallet2 state. Refuse refresh if the post-login policy cannot be verified. */
internal inline fun untrustedLwsLogin(
    setUntrusted: () -> Boolean,
    login: () -> Boolean,
): Boolean {
    if (!setUntrusted()) return false
    return try {
        login()
    } finally {
        check(setUntrusted()) { "Could not restore untrusted LWS policy" }
    }
}

/**
 * Retains draft wrappers whose native disposal failed until a later disposal attempt
 * succeeds. Entries are compared by identity so a distinct replacement wrapper cannot
 * release the wrong native owner.
 */
internal class RetainedDraftFailures<T : Any> {
    private val entries = mutableListOf<T>()

    @Synchronized
    fun retain(draft: T) {
        if (entries.none { it === draft }) entries.add(draft)
    }

    @Synchronized
    fun markDisposed(draft: T) {
        entries.removeAll { it === draft }
    }

    @Synchronized
    fun snapshot(): List<T> = entries.toList()

    @Synchronized
    fun hasFailures(): Boolean = entries.isNotEmpty()
}
