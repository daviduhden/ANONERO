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

import dev.uhden.AnonConfig
import dev.uhden.model.node.Node
import dev.uhden.network.NodeNetwork
import timber.log.Timber
import java.io.File
import java.util.Locale

private const val TAG = "WalletManager"

/**
 * Manager-level RPC/DNS helpers use wallet2's unpatched autodetect client. Authorize
 * them only for an explicitly configured plain clearnet RPC endpoint, never for TLS,
 * LWS, onion or I2P destinations.
 */
internal fun allowsManagerRpc(
    node: Node,
    lightWallet: Boolean = false,
): Boolean {
    val host = node.host.orEmpty()
    return !lightWallet && host.isNotBlank() && !node.useTls &&
        NodeNetwork.fromHost(host) == NodeNetwork.CLEARNET
}

// Backup restore may retry an old credential after a rejected open. Configuration
// failures must abort that path, even if the acquired wallet closed successfully.
internal class WalletConfigurationFailure : Exception("Wallet session configuration failed")

internal fun <T : Any> ManagedWalletSlot<T>.openConfigured(
    file: File,
    acquire: () -> T,
    valid: (T) -> Boolean,
    configure: (T) -> Boolean,
    release: (T) -> Boolean,
): T {
    var acquired: T? = null
    try {
        return open(
            file,
            acquire = acquire,
            initialize = { wallet ->
                acquired = wallet
                // wallet2 clears its previous status during background sync setup.
                check(valid(wallet)) { "Wallet acquisition failed" }
                if (!configure(wallet)) throw WalletConfigurationFailure()
            },
        )
    } catch (failure: Throwable) {
        acquired?.let { wallet ->
            try {
                if (!close(wallet) { release(wallet) }) {
                    failure.addSuppressed(IllegalStateException("Wallet close failed"))
                }
            } catch (cleanup: Throwable) {
                if (cleanup !== failure) failure.addSuppressed(cleanup)
            }
        }
        throw failure
    }
}

/**
 * Process-wide owner of the currently open wallet.
 *
 * A [WalletManager] creates and opens wallet2 objects through JNI and keeps at most one
 * *managed* wallet in [wallet]. The managed wallet is the one the UI observes through
 * `WalletState`. Explicitly unmanaged wallets are used for work that
 * must not replace the live wallet: creating the decoy and re-keying a backup copy.
 *
 * Native wallet calls can block on disk or network I/O. Call this class off the Android
 * main thread. The singleton is created lazily by [instance] and [AnonConfig] supplies
 * the build's Monero network. Managed creation and open reject a reserved slot
 * until the previous wallet has closed.
 */
class WalletManager {
    var networkType = NetworkType.NetworkType_Mainnet

    private val managedWallet = ManagedWalletSlot<Wallet>()
    val wallet: Wallet?
        get() = managedWallet.visible
    private val unmanagedWallets = RetainedWallets<Wallet>(::closeUnmanagedNative)
    private var daemonAddress: String? = null
    var daemonUsername = ""
        private set
    var daemonPassword = ""
        private set
    var proxy = ""
        private set

    fun init() {
        this.networkType = AnonConfig.getNetworkType()
    }

    private fun acquireManaged(
        file: File,
        password: String,
        finish: (Wallet) -> Boolean = { true },
        acquire: () -> Wallet,
    ): Wallet =
        managedWallet.openConfigured(
            file,
            acquire = acquire,
            valid = { it.status.isOk },
            configure = { wallet ->
                configureSessionJ(wallet, password, AnonConfig.viewOnly) && finish(wallet)
            },
            release = ::closeNativeWallet,
        )

    private external fun configureSessionJ(
        wallet: Wallet,
        password: String,
        viewOnly: Boolean,
    ): Boolean

    fun createWallet(
        aFile: File,
        password: String,
        passphrase: String,
        language: String,
        height: Long,
    ): Wallet {
        require(height >= 0L) { "Invalid restore height" }
        return acquireManaged(
            aFile,
            password,
            acquire = {
                val handle = createWalletJ(aFile.absolutePath, password, passphrase, language, networkType.value)
                check(handle != 0L) { "Wallet creation failed" }
                Wallet(handle)
            },
            // New wallets keep wallet2's generated restore height when height is zero.
            // A positive explicit height is applied before setPassword rewrites the keys file.
            finish = { wallet ->
                val heightApplied =
                    if (height > 0L) {
                        wallet.setRestoreHeight(height)
                        wallet.getRestoreHeight() == height
                    } else {
                        wallet.getRestoreHeight() > 0L
                    }
                heightApplied && wallet.setPassword(password)
            },
        )
    }

    /*
     * Creates a wallet without making it the managed live one. Used to provision the
     * decoy wallet while the legitimate wallet stays open and untouched.
     */
    fun createWalletUnmanaged(
        aFile: File,
        password: String,
        passphrase: String,
        language: String,
        height: Long,
    ): Wallet {
        require(height >= 0L) { "Invalid restore height" }
        val wallet =
            unmanagedWallets.open(aFile.path) {
                val handle =
                    createWalletJ(
                        aFile.absolutePath,
                        password,
                        passphrase,
                        language,
                        networkType.value,
                    )
                if (handle == 0L) throw IllegalStateException("Wallet creation failed")
                Wallet(handle)
            }
        val heightApplied =
            try {
                val applied =
                    if (height > 0L) {
                        wallet.setRestoreHeight(height)
                        wallet.getRestoreHeight() == height
                    } else {
                        wallet.getRestoreHeight() > 0L
                    }
                applied && wallet.setPassword(password)
            } catch (_: Exception) {
                false
            }
        if (!heightApplied) {
            val closed =
                try {
                    unmanagedWallets.close(wallet)
                } catch (_: Exception) {
                    false
                }
            if (!closed) {
                Timber.tag(TAG).w("Unmanaged wallet close failed after height error; ownership retained")
                throw IllegalStateException("Wallet restore height failed; close retry required")
            }
            throw IllegalStateException("Wallet restore height failed")
        }
        return wallet
    }

    private external fun createWalletJ(
        path: String,
        password: String,
        passphrase: String,
        language: String,
        networkType: Int,
    ): Long

    fun openWallet(
        path: String,
        password: String,
    ): Wallet =
        acquireManaged(File(path), password) {
            val walletHandle = openWalletJ(path, password, networkType.value, AnonConfig.viewOnly)
            if (walletHandle == 0L) throw IllegalStateException("Wallet open failed")
            Wallet(walletHandle)
        }

    /*
     * Opens a second wallet without making it the managed live one -- for working on a
     * copy while the real wallet stays open. Close it with [closeUnmanaged].
     */
    fun openWalletUnmanaged(
        path: String,
        password: String,
    ): Wallet =
        unmanagedWallets.open(path) {
            val handle = openWalletJ(path, password, networkType.value, AnonConfig.viewOnly)
            if (handle == 0L) throw IllegalStateException("Wallet open failed")
            Wallet(handle)
        }

    fun closeUnmanaged(wallet: Wallet): Boolean = unmanagedWallets.close(wallet)

    fun retryUnmanagedClose(path: String): Boolean = unmanagedWallets.closeAt(path)

    fun hasUnmanagedWalletAt(path: String): Boolean = unmanagedWallets.contains(path)

    fun withUnmanagedPathClosed(
        path: String,
        action: () -> Boolean,
    ): Boolean = unmanagedWallets.withPathClosed(path, action)

    fun hasUnmanagedWalletIn(directory: File): Boolean = unmanagedWallets.containsIn(directory)

    private external fun openWalletJ(
        path: String,
        password: String,
        networkType: Int,
        isViewOnly: Boolean,
    ): Long

    fun recoveryWallet(
        aFile: File,
        password: String,
        mnemonic: String,
        offset: String,
        restoreHeight: Long,
    ): Wallet =
        acquireManaged(aFile, password) {
            val walletHandle =
                recoveryWalletJ(
                    aFile.absolutePath,
                    password,
                    mnemonic,
                    offset,
                    networkType.value,
                    restoreHeight,
                )
            if (walletHandle == 0L) throw IllegalStateException("Wallet recovery failed")
            Wallet(walletHandle)
        }

    private external fun recoveryWalletJ(
        path: String,
        password: String,
        mnemonic: String,
        offset: String,
        networkType: Int,
        restoreHeight: Long,
    ): Long

    fun recoveryWalletPolyseed(
        aFile: File,
        password: String,
        mnemonic: String,
        offset: String,
    ): Wallet =
        acquireManaged(aFile, password) {
            val walletHandle =
                recoveryWalletPolyseedJ(
                    aFile.absolutePath,
                    password,
                    mnemonic,
                    offset,
                    networkType.value,
                )
            if (walletHandle == 0L) throw IllegalStateException("Wallet recovery failed")
            Wallet(walletHandle)
        }

    private external fun recoveryWalletPolyseedJ(
        path: String,
        password: String,
        mnemonic: String,
        offset: String,
        networkType: Int,
    ): Long

    fun createWalletWithKeys(
        aFile: File,
        password: String,
        language: String,
        restoreHeight: Long,
        addressString: String,
        viewKeyString: String,
        spendKeyString: String,
    ): Wallet =
        acquireManaged(aFile, password) {
            val walletHandle =
                createWalletFromKeysJ(
                    aFile.absolutePath,
                    password,
                    language,
                    networkType.value,
                    restoreHeight,
                    addressString,
                    viewKeyString,
                    spendKeyString,
                )
            if (walletHandle == 0L) throw IllegalStateException("Wallet creation failed")
            Wallet(walletHandle)
        }

    /** Test-only unmanaged counterpart for synthetic/disposable view-only fixtures and recovery checks. */
    internal fun createWalletWithKeysUnmanaged(
        aFile: File,
        password: String,
        language: String,
        restoreHeight: Long,
        addressString: String,
        viewKeyString: String,
        spendKeyString: String,
    ): Wallet =
        unmanagedWallets.open(aFile.path) {
            val walletHandle =
                createWalletFromKeysJ(
                    aFile.absolutePath,
                    password,
                    language,
                    networkType.value,
                    restoreHeight,
                    addressString,
                    viewKeyString,
                    spendKeyString,
                )
            if (walletHandle == 0L) throw IllegalStateException("Wallet creation failed")
            Wallet(walletHandle)
        }

    private external fun createWalletFromKeysJ(
        path: String,
        password: String,
        language: String,
        networkType: Int,
        restoreHeight: Long,
        addressString: String,
        viewKeyString: String,
        spendKeyString: String,
    ): Long

    fun createWalletFromDevice(
        aFile: File,
        password: String,
        restoreHeight: Long,
        deviceName: String,
    ): Wallet =
        acquireManaged(aFile, password) {
            val walletHandle =
                createWalletFromDeviceJ(
                    aFile.absolutePath,
                    password,
                    networkType.value,
                    deviceName,
                    restoreHeight,
                    "5:20",
                )
            if (walletHandle == 0L) throw IllegalStateException("Wallet creation failed")
            Wallet(walletHandle)
        }

    private external fun createWalletFromDeviceJ(
        path: String,
        password: String,
        networkType: Int,
        deviceName: String,
        restoreHeight: Long,
        subaddressLookahead: String,
    ): Long

    private external fun closeJ(wallet: Wallet?): Boolean

    private fun closeNativeWallet(wallet: Wallet): Boolean {
        if (wallet.hasRetainedDraftDisposals()) {
            Timber.tag(TAG).w("Wallet close refused: draft disposal failed")
            return false
        }
        val closed = wallet.withListenerLifecycle { closeJ(wallet) }
        if (closed) wallet.invalidateBorrowedHandles()
        return closed
    }

    private fun clearManagerRpcAuthorizationAfterClose() {
        if (!clearManagerRpcAuthorization()) {
            Timber.tag(TAG).e("Manager RPC authorization clear failed after close")
        }
    }

    private fun closeUnmanagedNative(wallet: Wallet): Boolean {
        wallet.disposePendingTransaction()
        val closed = closeNativeWallet(wallet)
        if (closed) clearManagerRpcAuthorizationAfterClose()
        return closed
    }

    fun close(wallet: Wallet): Boolean = close(wallet) {}

    internal fun close(
        wallet: Wallet,
        afterClose: () -> Unit,
    ): Boolean {
        val closed =
            managedWallet.close(wallet, afterClose) {
                wallet.disposePendingTransaction()
                closeNativeWallet(wallet)
            }
        if (closed) clearManagerRpcAuthorizationAfterClose()
        return closed
    }

    fun isManagedWalletIdle(): Boolean = managedWallet.isIdle()

    fun managedWalletAt(file: File): Wallet? = managedWallet.visibleAt(file)

    fun withWalletPathClosed(
        path: String,
        action: () -> Boolean,
    ): Boolean = managedWallet.withPathClosed(File(path)) { withUnmanagedPathClosed(path, action) }

    fun walletExists(aFile: File): Boolean = walletExists(aFile.absolutePath)

    private external fun walletExists(path: String?): Boolean

    external fun verifyWalletPassword(
        keysFileName: String?,
        password: String?,
        watchOnly: Boolean,
    ): Boolean

    fun verifyWalletPasswordOnly(
        keysFileName: String,
        password: String,
    ): Boolean = queryWalletDeviceJ(keysFileName, password) >= 0

    private external fun queryWalletDeviceJ(
        keysFileName: String,
        password: String,
    ): Int

    // Call off the main thread: updates native wallet-manager daemon configuration and may
    // block in wallet2.
    fun setDaemon(
        node: Node?,
        lightWallet: Boolean = false,
    ) {
        if (node != null) {
            require(networkType === node.networkType) { "network type does not match" }
            val address = node.rpcUrl
            try {
                setDaemonAddressJ(address, allowsManagerRpc(node, lightWallet))
            } catch (failure: Throwable) {
                clearManagerRpcAuthorization()
                daemonAddress = null
                daemonUsername = ""
                daemonPassword = ""
                throw failure
            }
            daemonAddress = address
            daemonUsername = node.username
            daemonPassword = node.password
            // The node address can identify the user's chosen server; do not persist it in logs.
            Timber.tag(TAG).i("setDaemon: configured")
        } else {
            val cleared = clearManagerRpcAuthorization()
            // Keep the Kotlin view consistent with the native authorization state even
            // when the clear report fails; callers must still abort the offline route.
            daemonAddress = null
            daemonUsername = ""
            daemonPassword = ""
            if (!cleared) {
                throw IllegalStateException("Daemon authorization clear failed")
            }
        }
    }

    /** Revoke manager-level RPC/DNS authorization without changing stored Kotlin fields. */
    internal fun clearManagerRpcAuthorization(): Boolean =
        try {
            clearDaemonAuthorizationJ()
        } catch (_: Throwable) {
            false
        }

    fun getDaemonAddress(): String? = daemonAddress

    private external fun setDaemonAddressJ(
        address: String,
        authorizeManagerRpc: Boolean,
    )

    // Nonblocking revocation: leaves the native manager address and wallet routes alone
    // while gating manager-level RPC and DNS exports.
    private external fun clearDaemonAuthorizationJ(): Boolean

    external fun getDaemonVersion(): Int

    external fun getBlockchainHeight(): Long

    external fun getBlockchainTargetHeight(): Long

    external fun getNetworkDifficulty(): Long

    external fun getMiningHashRate(): Double

    external fun getBlockTarget(): Long

    external fun isMining(): Boolean

    external fun startMining(
        address: String?,
        backgroundMining: Boolean,
        ignoreBattery: Boolean,
    ): Boolean

    external fun stopMining(): Boolean

    external fun resolveOpenAlias(
        address: String?,
        dnssec_valid: Boolean,
    ): String?

    fun setProxy(address: String): Boolean {
        val accepted = setProxyJ(address)
        if (accepted) proxy = address
        return accepted
    }

    /**
     * Disables the wallet manager proxy. wallet2 treats an empty proxy address as
     * "direct"; the JNI boundary still receives a non-null string.
     */
    fun clearProxy(): Boolean {
        val accepted = setProxyJ("")
        if (accepted) proxy = ""
        return accepted
    }

    private external fun setProxyJ(address: String?): Boolean

    inner class WalletInfo(
        wallet: File,
    ) : Comparable<WalletInfo> {
        private val path: File? = wallet.parentFile
        private val name: String = wallet.name

        override fun compareTo(other: WalletInfo): Int =
            name
                .lowercase(Locale.getDefault())
                .compareTo(other.name.lowercase(Locale.getDefault()))
    }

    companion object {
        const val LOGLEVEL_SILENT = -1
        const val LOGLEVEL_WARN = 0
        const val LOGLEVEL_INFO = 1
        const val LOGLEVEL_DEBUG = 2
        const val LOGLEVEL_TRACE = 3
        const val LOGLEVEL_MAX = 4

        // Lazily created process singleton; callers resolve it through instance.
        @get:Synchronized
        var instance: WalletManager? = null
            get() {
                if (field == null) {
                    field = WalletManager()
                }
                return field
            }
            private set

        init {
            System.loadLibrary("anonero")
        }

        fun addressPrefix(networkType: NetworkType): String =
            when (networkType) {
                NetworkType.NetworkType_Testnet -> "9A-"
                NetworkType.NetworkType_Mainnet -> "4-"
                NetworkType.NetworkType_Stagenet -> "5-"
            }

        @Synchronized
        fun resetInstance() {
            val manager = instance
            check(manager?.isManagedWalletIdle() != false && manager?.unmanagedWallets?.isEmpty() != false) {
                "Wallets must be closed before resetting their owner"
            }
            check(manager?.clearManagerRpcAuthorization() != false) {
                "Daemon authorization clear failed"
            }
            instance = null
        }

        @JvmStatic
        external fun moneroVersion(): String?
    }
}
