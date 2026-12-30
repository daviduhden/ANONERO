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

package dev.uhden.util.backup

import android.content.Context
import android.content.SharedPreferences
import androidx.core.net.toUri
import dev.uhden.AnonConfig
import dev.uhden.di.provideWalletSharedPrefs
import dev.uhden.model.Backup
import dev.uhden.model.BackupMeta
import dev.uhden.model.BackupPayload
import dev.uhden.model.NeroKeyPayload
import dev.uhden.model.NetworkType
import dev.uhden.model.NodeBackup
import dev.uhden.model.Wallet
import dev.uhden.model.WalletBackup
import dev.uhden.model.WalletManager
import dev.uhden.model.node.Node
import dev.uhden.network.NodeNetwork
import dev.uhden.network.ProxyEndpoint
import dev.uhden.network.TransportController
import dev.uhden.services.WalletState
import dev.uhden.store.NodesRepository
import dev.uhden.util.KeyStoreHelper
import dev.uhden.util.MAX_RESTORE_HEIGHT
import dev.uhden.util.PREFS_PASSPHRASE_HASH
import dev.uhden.util.PREFS_PIN_HASH
import dev.uhden.util.PinHash
import dev.uhden.util.RESTORE_HEIGHT
import dev.uhden.util.RestoreTarget
import dev.uhden.util.RestoreTargetNotEmptyException
import dev.uhden.util.WALLET_PREFERENCES
import dev.uhden.util.WalletKey
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletProfileStore
import dev.uhden.util.WalletSession
import dev.uhden.util.WrappedSecretState
import dev.uhden.util.safeString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.koin.core.qualifier.named
import org.koin.java.KoinJavaComponent.inject
import timber.log.Timber
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NetworkMismatchException : Exception()

/**
 * Restored nodes are optional suggestions. Rebuild only the public endpoint from
 * validated fields, without reusing credentials, trust, name or other metadata.
 * A serialized per-record network, when present, must match [network].
 */
internal fun restoredNodeCandidate(
    rawHost: String?,
    rawPort: Int,
    tls: Boolean,
    network: NetworkType,
    recordNetwork: NetworkType? = null,
): Node? {
    if (recordNetwork != null && recordNetwork != network) return null
    val host = BackupNodePolicy.normalizeHost(rawHost) ?: return null
    val port = BackupNodePolicy.normalizePort(rawPort) ?: return null
    val hostNetwork = NodeNetwork.fromHost(host)
    return Node().apply {
        this.host = host
        rpcPort = port
        useTls = tls || (hostNetwork == NodeNetwork.CLEARNET && !ProxyEndpoint.isLoopback(host))
        username = ""
        password = ""
        trusted = false
        networkType = network
    }
}

/**
 * Legacy NodeBackup records carry network metadata as strings plus an onion flag.
 * Skip them when that metadata is malformed or does not match the build network.
 */
internal fun restoredLegacyNodeCandidate(
    legacy: NodeBackup,
    network: NetworkType,
): Node? {
    if (BackupNodePolicy.parseNetworkType(legacy.networkType) != network) return null
    val host = BackupNodePolicy.normalizeHost(legacy.host) ?: return null
    val hostIsOnion = NodeNetwork.fromHost(host) == NodeNetwork.ONION
    if (legacy.isOnion != hostIsOnion) return null
    return restoredNodeCandidate(
        rawHost = host,
        rawPort = legacy.rpcPort,
        tls = false,
        network = network,
        recordNetwork = network,
    )
}

/**
 * Encrypted backup export and restore.
 *
 * Export writes the wallet files and `anon.json` inside an `ANONBAK2` envelope. The payload
 * version describes the credential needed to reopen the copied wallet files. A copy of a
 * Keystore-bound wallet is re-keyed to the seed passphrase. A copy of a legacy
 * PIN-keyed wallet keeps its original PIN. Restore also accepts the older
 * `Salted__` CBC envelope.
 *
 * The decoy profile is intentionally excluded from export: a backup restores into MAIN, and
 * exporting the decoy would either overwrite the legitimate wallet or leak decoy history.
 */
object BackupHelper {
    private val backupMutex = Mutex()

    // The preview keeps the payload alive. The process-wide helper needs only its identity.
    private var activePreview: Pair<Job, WeakReference<BackupPayload>>? = null
    private var pendingExtractionCleanup: File? = null

    private const val BACKUP_VERSION = 4
    private const val TAG = "BackUpHelper"
    internal const val MAX_ENCRYPTED_BACKUP_BYTES = BackupArchive.MAX_TOTAL_BYTES + 64L * 1024L
    private const val MAX_DECRYPTED_BACKUP_BYTES = BackupArchive.MAX_TOTAL_BYTES + 1024L * 1024L
    val walletPrefs: SharedPreferences by inject(
        SharedPreferences::class.java,
        named(WALLET_PREFERENCES),
    )
    val nodeRepository: NodesRepository by inject(NodesRepository::class.java)
    private val walletState: WalletState by inject(WalletState::class.java)
    private val transportController: TransportController by inject(TransportController::class.java)

    /**
     * Exports the managed MAIN wallet in the full-wallet build.
     *
     * Pauses refresh and stores the wallet before copying profile files. A Keystore-bound
     * copy is re-keyed to [seedPassphrase] and must close successfully before the archive
     * is published. Only [archivePassword] encrypts the archive. The returned path is in
     * `cache/backup/`.
     */
    suspend fun createBackUp(
        seedPassphrase: String,
        archivePassword: String,
        context: Context,
        wallet: Wallet,
    ): String =
        WalletProfileStore.provisioning.withLock {
            backupMutex.withLock {
                walletState.walletNetworkMutex.withLock {
                    createBackupLocked(seedPassphrase, archivePassword, context, wallet)
                }
            }
        }

    private suspend fun createBackupLocked(
        seedPassphrase: String,
        archivePassword: String,
        context: Context,
        wallet: Wallet,
    ): String {
        require(BackupPassword.accepts(seedPassphrase, archivePassword))
        check(!AnonConfig.viewOnly) { "Encrypted backup export is unavailable in the view-only build" }
        if (WalletSession.isDecoy) {
            // A backup restores into the MAIN wallet path; exporting the decoy here
            // would produce a file that either replaces the legitimate wallet or leaks
            // decoy history into it. The decoy is recovered from its seed instead.
            throw Exception("Encrypted backup is not available for the decoy wallet; use its seed")
        }
        val manager = checkNotNull(WalletManager.instance) { "Wallet manager unavailable" }
        val profile = WalletProfile.MAIN
        val walletFile = WalletProfileStore.walletFile(context, profile)
        val walletName = profile.walletName
        val operation = currentCoroutineContext()

        // Bind every decision to the same managed object and MAIN backing path.
        // Session selection can change while hashing, storing, or encrypting.
        fun checkOwner() {
            operation.ensureActive()
            check(WalletSession.profile == profile && !walletState.backgroundSync && !walletState.backgroundSyncRunning)
            check(manager.wallet === wallet && manager.managedWalletAt(walletFile) === wallet)
        }

        checkOwner()
        val expected = walletPrefs.safeString(WalletProfileStore.passphraseHashKey(profile), null)
        require(!expected.isNullOrEmpty() && expected == KeyStoreHelper.getCrazyPass(context, seedPassphrase))
        checkOwner()
        val scratch = File(context.cacheDir, "tmp_backup")
        check(manager.retryUnmanagedClose(File(scratch, WalletProfile.MAIN.walletName).path)) {
            "Previous backup wallet could not be closed"
        }
        checkOwner()

        val recoverySeed = wallet.getSeed(seedPassphrase)
        check(!recoverySeed.isNullOrBlank()) { "Wallet recovery seed unavailable" }
        val walletPayload =
            WalletBackup(
                address = wallet.getAddress(0),
                seed = recoverySeed,
                restoreHeight = wallet.getRestoreHeight(),
                balanceAll = wallet.getBalanceAll(),
                numSubaddresses = wallet.getNumSubaddressesFor(0),
                numAccounts = wallet.getNumAccounts(),
                primaryAddress = wallet.getAddress(0),
                isWatchOnly = wallet.isWatchOnly(),
                isSynchronized = wallet.isSynchronized,
                // View-only key metadata is meaningful only for a watch-only wallet.
                neroPayload = if (wallet.isWatchOnly()) NeroKeyPayload.fromWallet(wallet) else null,
            )

        // Node/transport settings are shared device state. Keep new backups wallet-only so a
        // MAIN backup cannot expose or later overwrite another profile's node configuration.
        val nodeBackup =
            NodeBackup(
                host = "",
                password = "",
                username = "",
                rpcPort = Node.defaultRpcPort,
                networkType = AnonConfig.getNetworkType().toString(),
                isOnion = false,
            )
        val backup =
            Backup(
                meta =
                    BackupMeta(
                        // New backups omit creation time; legacy backups with a nonzero value
                        // remain readable and previewable.
                        timestamp = 0L,
                        network = AnonConfig.getNetworkType().toStringForBackUp(),
                    ),
                node = nodeBackup,
                wallet = walletPayload,
                nodes = emptyList(),
            )

        // A PIN-keyed copy cannot validate the original seed phrase by opening
        // the wallet. Only a genuinely absent wrapped secret needs a salted verifier
        // inside the archive; corrupt or unreadable references fail closed instead.
        checkOwner()
        val w =
            when (WalletKey.state(context, walletName)) {
                WrappedSecretState.ABSENT -> null
                WrappedSecretState.PRESENT -> WalletKey.load(context, walletName)
                WrappedSecretState.CORRUPT -> throw IllegalStateException("Wrapped wallet secret is corrupt")
            }
        val backUpPayload =
            BackupPayload(
                version = BACKUP_VERSION,
                pinKeyedCopy = w == null,
                legacySeedVerifier = if (w == null) PinHash.hash(seedPassphrase) else null,
                backup = backup,
            )
        val json = Json.encodeToString(backUpPayload)
        checkOwner()

        // Clear only transient backup/airgapped artifacts. Deleting the whole cache would
        // also remove the live Tor cache and the cache log file while Tor may be running.
        AnonConfig.clearSpendCacheFiles(context)
        activePreview = null
        check(!manager.hasUnmanagedWalletIn(scratch)) { "Previous backup wallet remains open" }
        listOf("tmp_backup", "backup.zip", "backup.anon", "tmp_extract").forEach { name ->
            BackupArchive.removeExtractionDirectory(File(context.cacheDir, name))
        }

        val tmpBackupDir = scratch
        // Keep the unencrypted ZIP inside the transient tmp_backup directory so a crash
        // between zip() and encryptFile() is cleaned by the startup purge. Never leave the
        // seed-bearing archive in the cache root.
        val backupFile = File(tmpBackupDir, "backup.zip")
        check(tmpBackupDir.mkdir()) { "Could not create fresh backup staging" }
        try {
            val tmpBackupFile = File(tmpBackupDir, "anon.json")
            tmpBackupFile.writeText(json)
            val walletDir = File(context.filesDir, "wallets")
            // Pause refresh before storing the latest sync state to disk. Keep refresh
            // paused while the copy is made and any auxiliary wallet holds it open.
            checkOwner()
            wallet.pauseRefresh()
            try {
                if (!wallet.store()) throw java.io.IOException("Could not store the wallet")
                // Copy only the active wallet's files. Copying the whole directory would
                // put the decoy wallet (if configured) inside a backup of the legitimate
                // wallet, which destroys the separation between the two profiles.
                val walletFiles =
                    walletDir.listFiles()
                        ?: throw java.io.IOException("Could not list wallet files")
                walletFiles
                    .filter {
                        it.isFile && (
                            it.name == walletName ||
                                it.name == "$walletName.keys" ||
                                it.name == "$walletName.address.txt"
                        )
                    }.forEach {
                        checkOwner()
                        BackupArchive.copyEntry(it, File(tmpBackupDir, it.name), ::checkOwner)
                    }
                checkOwner()
                // The live wallet is keyed to the device secret W, which exists only in this
                // phone's Keystore, so a raw copy opens nowhere else. Re-key the COPY to the seed
                // passphrase, independent of the archive password, so the backup restores on
                // any device, with its full cache (history, sync state). The live wallet is never
                // touched: nothing here can leave it in a state the Keystore cannot open. A legacy
                // wallet that never migrated has no W and is still PIN-keyed; it is left as is.
                if (w != null) {
                    val copy = manager.openWalletUnmanaged(File(tmpBackupDir, walletName).path, w)
                    var copyFailure: Throwable? = null
                    try {
                        if (!copy.status.isOk) {
                            throw Exception("backup copy did not open")
                        }
                        if (!copy.setPassword(seedPassphrase)) {
                            throw Exception("backup copy could not be re-keyed")
                        }
                        if (!copy.store()) {
                            throw Exception("backup copy could not be stored")
                        }
                    } catch (failure: Throwable) {
                        copyFailure = failure
                        throw failure
                    } finally {
                        try {
                            check(manager.closeUnmanaged(copy)) { "Backup wallet could not be closed" }
                        } catch (cleanup: Exception) {
                            val failure = copyFailure
                            if (failure == null) throw cleanup
                            failure.addSuppressed(cleanup)
                        }
                    }
                }
            } finally {
                if (manager.wallet === wallet && manager.managedWalletAt(walletFile) === wallet &&
                    WalletSession.profile == profile && !walletState.offline &&
                    !walletState.backgroundSync && !walletState.backgroundSyncRunning &&
                    walletState.isTransportApplied(wallet) && wallet.isInitialized
                ) {
                    wallet.startRefresh()
                }
            }
            val files = BackupArchive.requireExportable(tmpBackupDir, walletName)
            checkOwner()
            zip(files, backupFile, ::checkOwner)
            requireBackupSize(backupFile, MAX_DECRYPTED_BACKUP_BYTES)
            checkOwner()
            val staged = File(tmpBackupDir, "encrypted.anon")
            // Separate in-flight grants without exposing a unique name to the document provider.
            val root = File(context.cacheDir, "backup").toPath()
            check(!Files.isSymbolicLink(root))
            Files.createDirectories(root)
            val backupCacheDir = Files.createTempDirectory(root, "export-").toFile()
            val backupFileEncrypted = File(backupCacheDir, "backup.anon")
            var published = false
            try {
                EncryptUtil.encryptFile(archivePassword, backupFile, staged)
                requireBackupSize(staged, MAX_ENCRYPTED_BACKUP_BYTES)
                checkOwner()
                check(staged.renameTo(backupFileEncrypted)) { "Could not publish backup" }
                published = true
                return backupFileEncrypted.absolutePath
            } finally {
                if (!published) backupCacheDir.delete()
            }
        } finally {
            // wallet2 may still write this copy after a failed close. Preserve its
            // files inside tmp_backup until an explicit close retry or process restart.
            // The seed-bearing manifest/archive are not native backing files.
            File(tmpBackupDir, "anon.json").delete()
            backupFile.delete()
            if (!manager.hasUnmanagedWalletIn(tmpBackupDir)) {
                tmpBackupDir.deleteRecursively()
            }
        }
    }

    fun testBackUp(destinationDir: File): Boolean = BackupArchive.isValidDirectory(destinationDir, WalletProfile.MAIN.walletName)

    private fun zip(
        files: List<File>,
        destination: File,
        checkCurrent: () -> Unit,
    ) {
        var total = 0L
        ZipOutputStream(BufferedOutputStream(FileOutputStream(destination))).use { output ->
            files.forEach { file ->
                checkCurrent()
                val size = requireBackupSize(file, BackupArchive.MAX_ENTRY_BYTES)
                Files.newInputStream(file.toPath(), LinkOption.NOFOLLOW_LINKS).use { input ->
                    output.putNextEntry(ZipEntry(file.name))
                    total += copyBackupBytes(input, output, BackupArchive.MAX_TOTAL_BYTES - total, size, checkCurrent)
                    output.closeEntry()
                }
            }
        }
    }

    fun unZip(
        toUnzip: File,
        destinationDir: File,
    ) {
        BackupArchive.extract(toUnzip, destinationDir, WalletProfile.MAIN.walletName)
    }

    /*
     * V4 selects exactly one wallet credential. A wrong seed passphrase must never
     * trigger a PIN retry or be persisted as the restored profile credential.
     * The full snapshot (tx history, sync state) is preserved -- no re-scan.
     */
    private fun bindRestoredWallet(
        manager: WalletManager,
        passPhrase: String,
        pin: String,
        restoreHeight: Long,
        pinKeyedCopy: Boolean?,
    ): Wallet? {
        val context = AnonConfig.context!!
        val walletFile = AnonConfig.getDefaultWalletFile(context)
        val walletName = walletFile.name
        val prefs = provideWalletSharedPrefs(context)
        val duress = prefs.safeString(dev.uhden.util.PREFS_DURESS_PIN_HASH, "").orEmpty()
        if (duress.isNotEmpty() && PinHash.matches(pin, duress)) {
            Timber.tag(TAG).e("restore: PIN collides with the configured duress PIN")
            return null
        }
        val decoyPass =
            prefs
                .safeString(
                    dev.uhden.util.PREFS_DECOY_PASSPHRASE_HASH,
                    "",
                ).orEmpty()
        if (!decoyPass.isNullOrEmpty() &&
            KeyStoreHelper.getCrazyPass(context, passPhrase) == decoyPass
        ) {
            Timber.tag(TAG).e("restore: passphrase collides with the decoy wallet")
            return null
        }
        // An unrecognized credential may leave a non-OK wallet under management.
        // Confirm its close before trying a legacy PIN.
        var openedWithPin = pinKeyedCopy == true
        var opened = openRestoredWallet(manager, walletFile, if (openedWithPin) pin else passPhrase)
        if (opened?.status?.isOk != true) {
            if (opened != null && !closeRestoredWallet(manager, opened)) return null
            if (pinKeyedCopy != null) return null
            openedWithPin = true
            opened = openRestoredWallet(manager, walletFile, pin)
        }
        if (opened?.status?.isOk != true) {
            Timber.tag(TAG).e("restore: neither passphrase nor PIN opened the restored wallet")
            if (opened != null) closeRestoredWallet(manager, opened)
            return null
        }
        val wallet = opened
        var bound = false
        return try {
            val w = WalletKey.newSecret()
            if (!wallet.setPassword(w)) {
                throw Exception("setPassword failed")
            }
            if (!wallet.store()) {
                throw Exception("store failed after re-key")
            }
            WalletKey.store(context, walletName, w)
            val committed =
                prefs
                    .edit()
                    .putString(PREFS_PIN_HASH, PinHash.hash(pin))
                    .putString(PREFS_PASSPHRASE_HASH, KeyStoreHelper.getCrazyPass(context, passPhrase))
                    .putLong(RESTORE_HEIGHT, restoreHeight)
                    .commit()
            if (!committed) throw Exception("could not persist the restored PIN hash")
            bound = true
            wallet
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Timber.tag(TAG).e("restore: failed to bind wallet to device")
            // Best effort: put the in-memory wallet back on the credential that opened it
            // so a later store cannot leave the file keyed to an unrecorded secret.
            val original = if (openedWithPin) pin else passPhrase
            val restored = runCatching { wallet.setPassword(original) && wallet.store() }.getOrDefault(false)
            if (!restored) {
                Timber.tag(TAG).e("Restore credential rollback failed")
            } else {
                runCatching { WalletKey.remove(context, walletName) }
                    .onFailure { Timber.tag(TAG).e("Restore wrapped-secret cleanup failed") }
            }
            null
        } finally {
            if (!bound) closeRestoredWallet(manager, wallet)
        }
    }

    private fun openRestoredWallet(
        manager: WalletManager,
        walletFile: File,
        credential: String,
    ): Wallet? {
        check(manager.isManagedWalletIdle()) { "Another wallet is already managed" }
        return try {
            manager.openWallet(walletFile.path, credential)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            if (manager.wallet != null) throw e
            // WalletManager reports a missing native handle with IllegalStateException.
            null
        }
    }

    private fun closeRestoredWallet(
        manager: WalletManager,
        wallet: Wallet,
    ): Boolean {
        val closed =
            try {
                manager.close(wallet)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        if (!closed) Timber.tag(TAG).e("Restore wallet close failed")
        return closed
    }

    suspend fun extractBackUp(
        previewOwner: Job,
        backupPath: String,
        passPhrase: String,
    ): BackupPayload =
        backupMutex.withLock {
            previewOwner.ensureActive()
            val context = requireNotNull(AnonConfig.context)
            val extractDestination = File(context.cacheDir, "tmp_extract")
            val operation = currentCoroutineContext()
            activePreview = null
            pendingExtractionCleanup = extractDestination
            try {
                // A retry must not combine files from different backups.
                BackupArchive.removeExtractionDirectory(extractDestination)
                val authenticated =
                    BackupArchive.withTemporaryRestoreArchive(context.cacheDir) { scratch ->
                        val destFile = File(scratch, "backup.anon")
                        val decryptedDestFile = File(scratch, "backup.zip")
                        val input =
                            context.contentResolver.openInputStream(backupPath.toUri())
                                ?: throw java.io.IOException("Could not open backup")
                        input.use { source ->
                            destFile.outputStream().use { out ->
                                copyBackupBytes(source, out, MAX_ENCRYPTED_BACKUP_BYTES) {
                                    previewOwner.ensureActive()
                                    operation.ensureActive()
                                }
                            }
                        }
                        val authenticatedEnvelope =
                            EncryptUtil.decryptFile(
                                passPhrase,
                                destFile,
                                decryptedDestFile,
                                MAX_DECRYPTED_BACKUP_BYTES,
                            )
                        unZip(decryptedDestFile, extractDestination)
                        authenticatedEnvelope
                    }
                val json = File(extractDestination, "anon.json").readText()
                val backup = Json.decodeFromString<BackupPayload>(json)
                backup.validateCredentials(authenticated)
                require(backup.backup.wallet.balanceAll >= 0L) { "Invalid backup wallet balance" }
                if (backup.backup.meta.network != AnonConfig.getNetworkType().toStringForBackUp()) {
                    throw NetworkMismatchException()
                }
                currentCoroutineContext().ensureActive()
                previewOwner.ensureActive()
                activePreview = previewOwner to WeakReference(backup)
                pendingExtractionCleanup = null
                backup
            } catch (failure: Throwable) {
                try {
                    BackupArchive.removeExtractionDirectory(extractDestination)
                    pendingExtractionCleanup = null
                } catch (cleanup: Exception) {
                    failure.addSuppressed(cleanup)
                }
                // Parse errors can contain decrypted metadata.
                if (failure !is CancellationException) Timber.tag(TAG).e("Backup extraction failed")
                throw failure
            }
        }

    suspend fun discardRestorePreview(previewOwner: Job) {
        backupMutex.withLock {
            val ownsPreview = activePreview?.first === previewOwner
            if (!ownsPreview && pendingExtractionCleanup == null) return
            val context = requireNotNull(AnonConfig.context)
            BackupArchive.removeExtractionDirectory(File(context.cacheDir, "tmp_extract"))
            pendingExtractionCleanup = null
            if (ownsPreview) activePreview = null
        }
    }

    /**
     * Restores an already-decrypted backup payload into MAIN.
     *
     * Requires an empty MAIN target. Rollback touches only MAIN and keeps its files
     * and credentials while the failed restore wallet is still under management.
     * The restored wallet is re-keyed to a fresh device secret and bound to [pin].
     */
    suspend fun restoreBackUp(
        backupPayload: BackupPayload,
        passPhrase: String,
        pin: String,
    ): Boolean =
        WalletProfileStore.provisioning.withLock {
            backupMutex.withLock {
                // A newer preview can replace the staged files between preview and restore.
                val preview = activePreview ?: return false
                if (preview.second.get() !== backupPayload) return false
                preview.first.ensureActive()
                backupPayload.legacySeedVerifier?.let {
                    if (PinHash.isLegacy(it) || !PinHash.matches(passPhrase, it)) return false
                }
                preview.first.ensureActive()
                restoreBackupLocked(backupPayload, passPhrase, pin)
            }
        }

    private suspend fun restoreBackupLocked(
        backupPayload: BackupPayload,
        passPhrase: String,
        pin: String,
    ): Boolean {
        try {
            val context = requireNotNull(AnonConfig.context)
            val manager = checkNotNull(WalletManager.instance) { "Wallet manager unavailable" }
            if (!manager.isManagedWalletIdle()) return false
            RestoreTarget.requireEmpty(
                directory = File(context.filesDir, "wallets"),
                walletName = WalletProfile.MAIN.walletName,
                hasWrappedSecret = WalletKey.state(context, WalletProfile.MAIN.walletName) != WrappedSecretState.ABSENT,
                hasCredentials =
                    walletPrefs.contains(PREFS_PIN_HASH) ||
                        walletPrefs.contains(PREFS_PASSPHRASE_HASH) || walletPrefs.contains(RESTORE_HEIGHT),
            )

            val extractDestination = File(context.cacheDir, "tmp_extract")
            if (!testBackUp(extractDestination)) {
                return false
            }

            val anonDir = AnonConfig.getDefaultWalletDir(context)

            val wallet = backupPayload.backup.wallet
            val restoreHeight = wallet.restoreHeight ?: 0L
            require(restoreHeight in 0..MAX_RESTORE_HEIGHT) { "Invalid restore height" }
            // No archive can authorize a connection, including authenticated legacy
            // backups. The onboarding screen asks the user to select a route and node.
            currentCoroutineContext().ensureActive()
            val main = WalletProfile.MAIN.walletName
            val installed =
                manager.withWalletPathClosed(File(anonDir, main).path) {
                    WalletProfileStore.resetEndpointConsent(walletPrefs, WalletProfile.MAIN, keepOnboardingNode = false)
                    transportController.reloadProfile(WalletProfile.MAIN)
                    BackupArchive.installWalletFiles(extractDestination, anonDir, main)
                    true
                }
            if (!installed) return false
            val restored =
                try {
                    bindRestoredWallet(manager, passPhrase, pin, restoreHeight, backupPayload.pinKeyedCopy)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    Timber.tag(TAG).e("restore: failed to bind restored wallet")
                    null
                }
            if (restored != null) {
                if (manager.wallet !== restored) return false
                val expectedAddress = wallet.primaryAddress.ifEmpty { wallet.address }
                val identityMatches =
                    (expectedAddress.isEmpty() || restored.address == expectedAddress) &&
                        restored.isWatchOnly() == AnonConfig.viewOnly
                if (!identityMatches) {
                    Timber.tag(TAG).e("restore: restored wallet identity does not match backup")
                    if (closeRestoredWallet(manager, restored) && manager.isManagedWalletIdle()) {
                        WalletProfileStore.removeProfile(context, walletPrefs, WalletProfile.MAIN)
                    }
                    return false
                }
                // The shared catalog is optional. Skip it on ambiguous ownership or
                // any decoy state, and never roll back a bound wallet on catalog failure.
                try {
                    if (WalletProfileStore.isDecoyTargetEmpty(context, walletPrefs)) {
                        val network = AnonConfig.getNetworkType()
                        val legacy = backupPayload.backup.node
                        val candidates =
                            buildSet {
                                restoredLegacyNodeCandidate(legacy, network)?.let { add(it) }
                                for (node in backupPayload.backup.nodes) {
                                    restoredNodeCandidate(
                                        rawHost = node.host,
                                        rawPort = node.rpcPort,
                                        tls = node.useTls,
                                        network = network,
                                        recordNetwork = node.networkType,
                                    )?.let { add(it) }
                                }
                            }
                        for (candidate in candidates) {
                            if (!nodeRepository.addItem(candidate)) {
                                Timber.tag(TAG).w("Could not save optional backup nodes")
                                break
                            }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Timber.tag(TAG).w("Could not save optional backup nodes")
                }
                return true
            }
            // A failed close leaves the native wallet owned. Keep its backing files
            // and any recorded credentials so a later close can complete.
            if (manager.isManagedWalletIdle()) {
                WalletProfileStore.removeProfile(context, walletPrefs, WalletProfile.MAIN)
            }
            return false
        } catch (e: CancellationException) {
            throw e
        } catch (e: RestoreTargetNotEmptyException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).e("Backup restore failed")
            return false
        }
    }

    fun cleanCacheDir(preserveTransport: Boolean = false) {
        check(backupMutex.tryLock()) { "Backup operation is active" }
        try {
            val cache = checkNotNull(AnonConfig.context) { "Application context unavailable" }.cacheDir
            check(WalletManager.instance?.hasUnmanagedWalletIn(cache) != true) {
                "Auxiliary wallet must be closed before clearing cache"
            }
            val targets =
                if (preserveTransport) {
                    cache.listFiles()?.filter { it.name != "tor" }
                        ?: throw java.io.IOException("Could not list cache files")
                } else {
                    listOf(cache)
                }
            activePreview = null
            var removed = true
            targets.forEach { if (!it.deleteRecursively()) removed = false }
            check(removed) { "Could not clear temporary files" }
        } finally {
            backupMutex.unlock()
        }
    }
}
