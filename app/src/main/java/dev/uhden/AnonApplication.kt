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

package dev.uhden

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.datastore.dataStoreFile
import dev.uhden.di.appModule
import dev.uhden.model.WalletManager
import dev.uhden.network.TransportController
import dev.uhden.services.TorService
import dev.uhden.store.LOG_STORE
import dev.uhden.store.LogRepository
import dev.uhden.store.NodesRepository
import dev.uhden.ui.util.AnonLogTree
import dev.uhden.util.LocaleController
import dev.uhden.util.SecureClipboard
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext.startKoin
import timber.log.Timber
import java.io.File

const val FOREGROUND_CHANNEL = "anon_foreground"
const val TX_CHANNEL = "anon_transactions"
private const val TAG = "AnonApplication"

/**
 * Process entry point. Initializes the application context, locale, wallet state, Koin,
 * logging, notification channels and crash-time cleanup before any UI is created. Network
 * transports start only after wallet/profile authentication.
 *
 * Ordering matters: [AnonConfig.context] and [AnonConfig.initWalletState] must run before
 * Koin or wallet code; [LocaleController.applySaved] must run before resource-bearing UI.
 * Startup cleanup removes transient backup/export files and historical diagnostics; an
 * interrupted Keystore migration is recovered when MAIN is opened.
 */
class AnonApplication :
    Application(),
    Thread.UncaughtExceptionHandler {
    private lateinit var anonLogTree: AnonLogTree
    private val defaultHandler =
        Thread.getDefaultUncaughtExceptionHandler()

    override fun onCreate() {
        super.onCreate()
        AnonConfig.context = this
        // This runs before any DataStore consumer exists. Diagnostics are session data,
        // never wallet recovery data; discard historical raw logs and exported copies.
        val diagnosticCleanupFailed =
            runCatching {
                val store = dataStoreFile(LOG_STORE)
                val storeRemoved = !store.exists() || store.delete()
                val exports = File(cacheDir, "logs")
                val exportsRemoved = !exports.exists() || exports.deleteRecursively()
                !storeRemoved || !exportsRemoved
            }.getOrDefault(true)
        // Must run before Koin or any resource-bearing UI is created. On API 33+ this
        // reconciles the saved preference with the platform per-app locale.
        LocaleController.applySaved(this)
        AnonConfig.initWalletState()
        startKoin {
            androidContext(this@AnonApplication)
            modules(appModule)
        }
        initConfigs()
        plantLog()
        if (diagnosticCleanupFailed) Timber.tag(TAG).w("Could not clear historical diagnostics")
        Thread.setDefaultUncaughtExceptionHandler(this)
        // Never bootstrap Tor before PIN/profile authentication. The authenticated
        // wallet startup path acquires the transport after verifying the session.
        AnonConfig.clearSpendCacheFiles(this)
        // Recover an app-owned clipboard copy whose process-local expiry was lost.
        // Foreground recovery retries if background clipboard access is unavailable.
        SecureClipboard.recoverPending(this)
        // A crash during backup creation/restore can leave a clear seed or an extracted
        // wallet cache in app cache. These are never needed across process starts.
        listOf("tmp_extract", "tmp_backup", "backup", "backup.zip", "backup.anon").forEach { name ->
            val removed = runCatching { File(cacheDir, name).deleteRecursively() }.getOrDefault(false)
            if (!removed) Timber.tag(TAG).w("Could not clear temporary backup data")
        }
        // Older builds wrote the unencrypted ZIP directly in cache. Remove any leftovers.
        cacheDir
            .listFiles()
            ?.filter { it.isFile && it.name.contains("_backup_") && it.name.endsWith(".zip") }
            ?.forEach { stale ->
                if (!stale.delete()) Timber.tag(TAG).w("Could not clear stale backup archive")
            }
    }

    private fun plantLog() {
        anonLogTree = AnonLogTree(get<LogRepository>())
        Timber.plant(anonLogTree)
        Timber.tag(TAG).i("BUILD_TYPE: %s", BuildConfig.BUILD_TYPE)
        Timber.tag(TAG).i("FLAVOR: %s", BuildConfig.FLAVOR)
        Timber.tag(TAG).i("APPLICATION_ID: %s", BuildConfig.APPLICATION_ID)
        Timber.tag(TAG).i("MONERO_NETWORK: %s", AnonConfig.getNetworkType())
        Timber
            .tag(TAG)
            .i("VERSION: ${BuildConfig.VERSION_NAME} ${BuildConfig.VERSION_CODE}\n\n")
    }

    private fun initConfigs() {
        // initialize wallet manager
        WalletManager.instance?.init()
        initNotificationChannels()
    }

    fun initNotificationChannels() {
        val foregroundChannel =
            NotificationChannel(
                FOREGROUND_CHANNEL,
                getString(R.string.notification_channel_wallet),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                lockscreenVisibility = Notification.VISIBILITY_SECRET
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.createNotificationChannel(foregroundChannel)
        notificationManager.createNotificationChannel(
            NotificationChannel(
                TX_CHANNEL,
                getString(R.string.notification_channel_wallet_activity),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                lockscreenVisibility = Notification.VISIBILITY_SECRET
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    override fun onTerminate() {
        val transportController: TransportController = get()
        transportController.dispose()
        val torService: TorService = get()
        torService.dispose()
        anonLogTree.cleanup()
        super.onTerminate()
    }

    /*
     * Best-effort removal of cache-only scratch, export, backup and log-export artifacts.
     * Never touches wallet files, migration snapshots, Keystore material, preferences or
     * DataStore; safe to call from teardown and the crash handler without native calls.
     */
    internal fun purgeTransientCacheArtifacts() {
        val cache = cacheDir ?: return
        try {
            AnonConfig.clearSpendCacheFiles(this)
        } catch (_: Exception) {
            // Best effort: continue with the directory cleanup below.
        }
        listOf(
            "tmp_extract",
            "tmp_backup",
            "backup",
            "backup.zip",
            "backup.anon",
            "exports",
            "logs",
        ).forEach { name ->
            try {
                File(cache, name).deleteRecursively()
            } catch (_: Exception) {
                // Best effort: process teardown or crash must not be interrupted.
            }
        }
        try {
            cache
                .listFiles()
                ?.filter { it.isFile && it.name.contains("_backup_") && it.name.endsWith(".zip") }
                ?.forEach { stale ->
                    try {
                        stale.delete()
                    } catch (_: Exception) {
                        // Best effort.
                    }
                }
        } catch (_: Exception) {
            // Best effort.
        }
    }

    override fun uncaughtException(
        t: Thread,
        e: Throwable,
    ) {
        Timber.tag(TAG).e("Uncaught application failure")
        // Purge known transient scratch/export artifacts without native or Keystore calls.
        purgeTransientCacheArtifacts()
        // Android's handler writes the throwable independently of Timber. Keep its
        // termination behavior without publishing original messages, causes or payloads.
        defaultHandler?.uncaughtException(t, IllegalStateException("Application failure; details withheld"))
    }
}
