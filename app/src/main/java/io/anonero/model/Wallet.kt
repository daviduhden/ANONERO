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

package io.anonero.model

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    var isSynchronized = false
    var isInitialized = false

    // True while wallet2 is talking to a MyMonero/LWS server instead of a monerod.
    var isLightWallet = false
        private set

    @Volatile
    private var accountIndex = 0
    private var handle: Long = 0
    private var listenerHandle: Long = 0
    private val listenerLifecycle = Any()
    private var pendingTransaction: PendingTransaction? = null
    private var unsignedTransaction: UnsignedTransaction? = null
    var history: TransactionHistory? = null
        get() {
            if (field == null) {
                field = TransactionHistory(getHistoryJ(), accountIndex)
            }
            return field
        }
    public var coins: Coins? = null
        get() {
            if (field == null) {
                field = Coins(getCoinsJ())
            }
            return field
        }

    internal constructor(handle: Long) {
        this.handle = handle
    }

    fun getPendingTx(): PendingTransaction? = pendingTransaction

    fun getUnsginedTx(): UnsignedTransaction? = unsignedTransaction

    internal constructor(handle: Long, accountIndex: Int) {
        this.handle = handle
        this.accountIndex = accountIndex
    }

    fun getAccountIndex(): Int = accountIndex

    fun setAccountIndex(accountIndex: Int) {
        this.accountIndex = accountIndex
        history?.setAccountFor(this)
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

    // TODO virtual void hardForkInfo(uint8_t &version, uint64_t &earliest_height) const = 0;
    // TODO virtual bool useForkRules(uint8_t version, int64_t early_blocks) const = 0;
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

    private fun buildSubaddressObject(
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

    // Public account label; the wallet's own "Untitled account" fallback is abbreviated.
    fun getAccountLabelFor(accountIndex: Int): String = getAccountLabel(accountIndex)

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

    //    virtual bool createWatchOnly(const std::string &path, const std::string &password, const std::string &language) const = 0;
    //    virtual void setRefreshFromBlockHeight(uint64_t refresh_from_block_height) = 0;
    external fun getIntegratedAddress(paymentId: String?): String?

    /** Returns the private view key. Only use for explicit key export/backup flows. */
    external fun getSecretViewKey(): String

    /** Returns the private spend key. Only use for explicit key export/backup flows. */
    external fun getSecretSpendKey(): String

    fun store(): Boolean = store("")

    // TODO virtual void setTrustedDaemon(bool arg) = 0;
    // TODO virtual bool trustedDaemon() const = 0;
    @Synchronized
    external fun store(path: String?): Boolean

    fun close(): Boolean = WalletManager.instance?.close(this) == true

    external fun getFilename(): String

    //    virtual std::string keysFilename() const = 0;
    fun init(
        upperTransactionSizeLimit: Long,
        lightWallet: Boolean = false,
    ): Boolean {
        isInitialized = false
        val manager = WalletManager.instance ?: return false
        if (manager.wallet !== this) return false
        val daemon = manager.getDaemonAddress().orEmpty()
        if (lightWallet && daemon.isEmpty()) return false
        isLightWallet = lightWallet
        isInitialized =
            initJ(
                daemon,
                upperTransactionSizeLimit,
                manager.daemonUsername,
                manager.daemonPassword,
                manager.proxy,
                lightWallet,
            )
        return isInitialized
    }

    private external fun initJ(
        daemonAddress: String,
        upperTransactionSizeLimit: Long,
        daemonUsername: String,
        daemonPassword: String,
        proxyAddress: String,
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

    external fun setTrustedDaemon(trusted: Boolean): Boolean

    external fun setOffline(offline: Boolean)

    fun setProxy(address: String?): Boolean = setProxyJ(address)

    fun clearProxy(): Boolean = setProxyJ("")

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

    external fun getApproximateBlockChainHeight(): Long

    external fun getDaemonBlockChainHeight(): Long

    external fun getDaemonBlockChainTargetHeight(): Long

    fun setSynchronized() {
        isSynchronized = true
    }

    external fun startRefresh()

    external fun pauseRefresh()

    external fun refresh(): Boolean

    external fun refreshAsync()

    private external fun rescanBlockchainAsyncJ()

    fun rescanBlockchainAsync() {
        isSynchronized = false
        rescanBlockchainAsyncJ()
    }

    // TODO virtual void setAutoRefreshInterval(int millis) = 0;
    // TODO virtual int autoRefreshInterval() const = 0;
    // Both transaction wrappers share a review slot. Replacing a draft invalidates
    // any previously loaded unsigned set as well.
    internal fun disposePendingTransaction() {
        pendingTransaction?.let {
            disposeTransaction(it)
            it.invalidate()
        }
        pendingTransaction = null
        unsignedTransaction?.let {
            disposeUnsignedTransaction(it)
            it.invalidate()
        }
        unsignedTransaction = null
    }

    fun createSweepTransaction(
        dstAddr: String,
        priority: PendingTransaction.Priority,
        keyImages: ArrayList<String>,
    ): PendingTransaction? {
        val account = accountIndex
        val preferredInputs = ArrayList(keyImages)
        checkExplicitSelection(preferredInputs, account, null)
        disposePendingTransaction()
        val txHandle = createSweepTransaction(dstAddr, "", 0, priority.ordinal, account, preferredInputs)
        if (txHandle == 0L) return null
        pendingTransaction = PendingTransaction(txHandle, PendingPayment(account, listOf(dstAddr), null))
        unsignedTransaction = null
        return pendingTransaction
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

    external fun signAndExportJ(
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
                    "",
                    mixin_count,
                    priority,
                    account,
                    preferredInputs,
                )
            } else {
                createTransactionJ(
                    destination,
                    "",
                    amount,
                    mixin_count,
                    priority,
                    account,
                    preferredInputs,
                )
            }
        if (txHandle == 0L) throw Exception("transaction construction returned no transaction")
        val request = PendingPayment(account, listOf(destination), if (sweepAll) null else listOf(amount))
        pendingTransaction = PendingTransaction(txHandle, request)
        unsignedTransaction = null
        return pendingTransaction!!
    }

    /*
     * Native multi-destination transaction. wallet2 builds one transaction set with all
     * outputs at once; this is not several independent sends. Amounts are in atomic
     * units and must have been parsed without floating point.
     */
    @Throws(Exception::class)
    fun createTransactionMultDest(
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
        val account = accountIndex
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
        pendingTransaction = PendingTransaction(txHandle, PendingPayment(account, addressesSnapshot, amountsSnapshot))
        unsignedTransaction = null
        return pendingTransaction!!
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
        disposePendingTransaction()
        val txHandle = createSweepUnmixableTransactionJ()
        if (txHandle == 0L) return null
        pendingTransaction = PendingTransaction(txHandle)
        return pendingTransaction
    }

    private external fun createSweepUnmixableTransactionJ(): Long

    private external fun disposeTransaction(pendingTransaction: PendingTransaction?)

    private external fun disposeUnsignedTransaction(unsignedTransaction: UnsignedTransaction?)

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

    external fun hasUnknownKeyImages(): Boolean

    // JNI returns "Imported" on success or a fixed status message for failure.
    external fun importKeyImages(filename: String?): String?

    fun loadUnsignedTransaction(inputFile: String?): UnsignedTransaction? {
        disposePendingTransaction()
        val unsignedTx: Long = loadUnsignedTx(inputFile)
        if (unsignedTx == 0L) return null
        val loaded = UnsignedTransaction(unsignedTx)
        var accepted = false
        try {
            if (loaded.status != UnsignedTransaction.Status.Status_Ok || loaded.txCount != 1L) return null
            unsignedTransaction = loaded
            accepted = true
            return loaded
        } finally {
            if (!accepted) {
                disposeUnsignedTransaction(loaded)
                loaded.invalidate()
            }
        }
    }

    private external fun submitTransaction(filename: String?): String?

    private external fun loadUnsignedTx(inputFile: String?): Long

    // virtual TransactionHistory * history() const = 0;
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

    @JvmOverloads
    external fun addAccount(label: String? = NEW_ACCOUNT_NAME)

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

    private fun getNewSubaddress(accountIndex: Int): String {
        val timeStamp = SimpleDateFormat("yyyy-MM-dd-HH:mm:ss", Locale.US).format(Date())
        addSubaddress(accountIndex, timeStamp)
        val subaddress = getLastSubaddress(accountIndex)
        // Do not log the subaddress itself; it is a wallet identifier.
        return subaddress
    }

    external fun addSubaddress(
        accountIndex: Int,
        label: String?,
    )

    private fun getLastSubaddress(accountIndex: Int): String = getSubaddress(accountIndex, getNumSubaddresses(accountIndex) - 1)

    val deviceType: Device
        get() {
            val device = getDeviceTypeJ()
            return Device.values()[device + 1] // mapping is monero+1=android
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
        private const val NEW_ACCOUNT_NAME = "Untitled account" // src/wallet/wallet2.cpp:941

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
