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

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import dev.uhden.AnonConfig
import dev.uhden.model.WalletManager
import dev.uhden.model.node.NodeFields
import dev.uhden.network.TransportConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import timber.log.Timber
import java.io.File

/** Wallet file identities: MAIN (`anon`) and DECOY (`anon-alt`). */
enum class WalletProfile(
    val walletName: String,
) {
    MAIN("anon"),
    DECOY("anon-alt"),
    ;

    val isDecoy: Boolean get() = this == DECOY
}

/**
 * Which wallet file the current process has open.
 *
 * The profile is deliberately not persisted: every process start begins on MAIN and the
 * PIN entered on the lock screen decides which wallet is opened. A duress PIN therefore
 * opens the decoy for that session only; a later cold start with the duress PIN opens it
 * again. Nothing in the UI or in the persisted preferences says which profile was last
 * used.
 *
 * LIMITATION: this is separation of two wallet files with separate Keystore-bound
 * secrets, not plausible deniability. The decoy file, its Keystore alias, and its PIN
 * hash are all discoverable by an adversary with root/forensic access to the device.
 */
object WalletSession {
    @Volatile
    var profile: WalletProfile = WalletProfile.MAIN
        private set

    val isDecoy: Boolean get() = profile.isDecoy

    fun select(profile: WalletProfile) {
        this.profile = profile
    }

    fun reset() {
        profile = WalletProfile.MAIN
    }
}

/**
 * File, Keystore-alias, and preference-key layout for both profiles.
 *
 * The two wallets live in the same app-private directory but have different file names,
 * different Keystore-wrapped wallet secrets, different PIN hashes, and different seed
 * passphrase hashes. No wallet credential or wrapped secret is shared between the profiles.
 */
object WalletProfileStore {
    // Both credential gates participate in PIN collision checks, so mutations share one process-wide lock.
    internal val provisioning = Mutex()

    internal inline fun <T> tryProfileMutation(
        onBusy: () -> T,
        mutate: () -> T,
    ): T {
        if (!provisioning.tryLock()) return onBusy()
        return try {
            mutate()
        } finally {
            provisioning.unlock()
        }
    }

    internal suspend fun <T> tryProfileMutationSuspend(
        onBusy: () -> T,
        mutate: suspend () -> T,
    ): T {
        if (!provisioning.tryLock()) return onBusy()
        try {
            return mutate()
        } finally {
            provisioning.unlock()
        }
    }

    private const val TAG = "WalletProfileStore"
    private const val DECOY_RESTORE_HEIGHT = "decoyRestoreHeight"

    fun walletFile(
        context: Context,
        profile: WalletProfile,
    ): File = File(AnonConfig.getDefaultWalletDir(context), profile.walletName)

    fun activeWalletFile(context: Context): File = walletFile(context, WalletSession.profile)

    fun activeWalletName(context: Context): String = activeWalletFile(context).name

    fun pinHashKey(profile: WalletProfile): String = if (profile.isDecoy) PREFS_DURESS_PIN_HASH else PREFS_PIN_HASH

    /** Called under [provisioning] after this PIN authenticated the specified profile. */
    internal fun upgradeVerifiedPin(
        prefs: SharedPreferences,
        profile: WalletProfile,
        pin: String,
    ): Boolean {
        val key = pinHashKey(profile)
        val hash = prefs.safeString(key, null)
        if (hash.isNullOrEmpty()) return false
        return !PinHash.isLegacy(hash) || prefs.commitEdit { putString(key, PinHash.hash(pin)) }
    }

    fun passphraseHashKey(profile: WalletProfile): String = if (profile.isDecoy) PREFS_DECOY_PASSPHRASE_HASH else PREFS_PASSPHRASE_HASH

    fun activePassphraseHashKey(): String = passphraseHashKey(WalletSession.profile)

    fun restoreHeightKey(profile: WalletProfile): String = if (profile.isDecoy) DECOY_RESTORE_HEIGHT else RESTORE_HEIGHT

    /**
     * Call under [provisioning] after proving the target has no wallet files or keys.
     * Consent belongs to a wallet, not to the next occupant of its filename. Only
     * interactive MAIN onboarding has already presented and saved an RPC choice.
     */
    internal fun resetEndpointConsent(
        prefs: SharedPreferences,
        profile: WalletProfile,
        keepOnboardingNode: Boolean,
    ) {
        require(!profile.isDecoy || !keepOnboardingNode)
        check(
            !prefs.contains(pinHashKey(profile)) && !prefs.contains(passphraseHashKey(profile)) &&
                !prefs.contains(restoreHeightKey(profile)) && (!profile.isDecoy || !prefs.contains(PREFS_DECOY_CONFIGURED)),
        ) { "Wallet credentials already exist" }
        val keysToClear =
            buildList {
                addAll(LwsConfig.preferenceKeys(profile))
                add(LwsConfig.repairPreferenceKey(profile))
                if (!keepOnboardingNode) {
                    // Explicit MAIN onboarding retains its chosen route and node; targets
                    // provisioned without that choice must not inherit stale transport keys.
                    addAll(TransportConfig.preferenceKeys(profile))
                    NodeFields.entries.forEach { add(nodePreferenceKey(it, profile)) }
                }
            }.distinct()
        val previous = prefs.all
        val previousValues = keysToClear.filter(previous::containsKey).associateWith { previous[it] }
        val cleared =
            try {
                prefs.commitEdit { keysToClear.forEach { remove(it) } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                false
            }
        if (cleared) return
        val restored =
            try {
                prefs.commitEdit {
                    keysToClear.forEach { key ->
                        val value = previousValues[key]
                        when (value) {
                            null -> remove(key)
                            is Boolean -> putBoolean(key, value)
                            is Int -> putInt(key, value)
                            is Long -> putLong(key, value)
                            is Float -> putFloat(key, value)
                            is String -> putString(key, value)
                            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                            else -> remove(key)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                false
            }
        check(restored) { "Cannot reset wallet endpoint consent; endpoint rollback failed" }
        error("Cannot reset wallet endpoint consent")
    }

    /** Complete durable decoy credentials required before reporting a usable decoy. */
    internal fun hasCompleteDecoyCredentials(prefs: SharedPreferences): Boolean =
        prefs.safeBoolean(PREFS_DECOY_CONFIGURED, false) &&
            !prefs.safeString(PREFS_DURESS_PIN_HASH, "").isNullOrEmpty() &&
            !prefs.safeString(PREFS_DECOY_PASSPHRASE_HASH, "").isNullOrEmpty()

    /**
     * Checks setup markers, including the duress PIN hash, passphrase verifier, wallet
     * file and stored ciphertext. Opening the wallet separately checks that its secret
     * can be unwrapped.
     */
    fun isDecoyConfigured(
        context: Context,
        prefs: SharedPreferences,
    ): Boolean {
        if (!hasCompleteDecoyCredentials(prefs)) return false
        val file = walletFile(context, WalletProfile.DECOY)
        return file.exists() && WalletKey.exists(context, file.name)
    }

    internal fun isDecoyTargetEmpty(
        context: Context,
        prefs: SharedPreferences,
    ): Boolean =
        try {
            RestoreTarget.requireEmpty(
                directory = AnonConfig.getDefaultWalletDir(context),
                walletName = WalletProfile.DECOY.walletName,
                hasWrappedSecret = WalletKey.exists(context, WalletProfile.DECOY.walletName),
                hasCredentials =
                    prefs.contains(PREFS_DURESS_PIN_HASH) || prefs.contains(PREFS_DECOY_PASSPHRASE_HASH) ||
                        prefs.contains(PREFS_DECOY_CONFIGURED) || prefs.contains(DECOY_RESTORE_HEIGHT),
            )
            true
        } catch (_: RestoreTargetNotEmptyException) {
            false
        }

    // Files belonging to one wallet file: base cache, .keys, .address.txt, snapshots.
    fun walletFiles(
        context: Context,
        profile: WalletProfile,
    ): List<File> = listProfileEntries(AnonConfig.getDefaultWalletDir(context), profile).orEmpty().filter { it.isFile }

    private fun listProfileEntries(
        directory: File,
        profile: WalletProfile,
    ): List<File>? {
        val name = profile.walletName
        return directory
            .listFiles()
            ?.filter { it.name == name || it.name.startsWith("$name.") }
    }

    // True if the legitimate wallet, a usable decoy, or both exist.
    fun anyWalletExists(
        context: Context,
        prefs: SharedPreferences,
    ): Boolean =
        walletFile(context, WalletProfile.MAIN).exists() ||
            isDecoyConfigured(context, prefs)

    /*
     * Removes exactly one profile. It never deletes the other wallet's files, which is
     * what makes a wipe performed from the decoy profile non-destructive to the real
     * wallet.
     */
    fun removeProfile(
        context: Context,
        prefs: SharedPreferences,
        profile: WalletProfile,
    ): Boolean {
        val manager = WalletManager.instance ?: return false
        return removeProfile(context, prefs, profile, manager)
    }

    internal fun removeProfile(
        context: Context,
        prefs: SharedPreferences,
        profile: WalletProfile,
        manager: WalletManager,
    ): Boolean =
        manager.withWalletPathClosed(walletFile(context, profile).path) {
            removeClosedProfile(context, prefs, profile)
        }

    internal fun attemptCleanupStep(
        action: () -> Unit,
        onFailure: () -> Unit,
    ): Boolean =
        try {
            action()
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            onFailure()
            false
        }

    // Synchronous commit is required so profile deletion reports failure before any
    // replacement wallet can reuse the same preferences.
    @SuppressLint("ApplySharedPref", "UseKtx")
    private fun removeClosedProfile(
        context: Context,
        prefs: SharedPreferences,
        profile: WalletProfile,
    ): Boolean {
        val directory = AnonConfig.getDefaultWalletDir(context)
        val files = listProfileEntries(directory, profile) ?: return false
        if (files.any { !it.isFile }) {
            Timber.tag(TAG).w("Wallet profile files could not be removed")
            return false
        }
        var filesRemoved = true
        files.forEach { file ->
            try {
                if (file.exists() && !file.delete() && file.exists()) filesRemoved = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                filesRemoved = false
            }
        }
        // Preserve the remaining wallet files and their credentials for recovery if
        // deletion was not complete. Retrying this operation can remove the rest.
        if (!filesRemoved || listProfileEntries(directory, profile)?.isEmpty() != true) {
            Timber.tag(TAG).w("Wallet profile files could not be removed")
            return false
        }
        var cleanupSucceeded = true
        val credentialFailure = { Timber.tag(TAG).e("Wallet profile secret could not be removed") }
        if (!attemptCleanupStep({ WalletKey.remove(context, profile.walletName) }, credentialFailure)) {
            cleanupSucceeded = false
        }
        if (
            !attemptCleanupStep(
                { KeyStoreHelper.removeWalletUserPass(context, profile.walletName) },
                credentialFailure,
            )
        ) {
            cleanupSucceeded = false
        }
        val preferencesRemoved =
            try {
                val editor = prefs.edit()
                LwsConfig.preferenceKeys(profile).forEach { editor.remove(it) }
                editor.remove(LwsConfig.repairPreferenceKey(profile))
                TransportConfig.preferenceKeys(profile).forEach { editor.remove(it) }
                NodeFields.entries.forEach { editor.remove(nodePreferenceKey(it, profile)) }
                if (profile.isDecoy) {
                    editor.remove(PREFS_DURESS_PIN_HASH)
                    editor.remove(PREFS_DECOY_PASSPHRASE_HASH)
                    editor.remove(PREFS_DECOY_CONFIGURED)
                    editor.remove(DECOY_RESTORE_HEIGHT)
                } else {
                    editor.remove(PREFS_PIN_HASH)
                    editor.remove(PREFS_PASSPHRASE_HASH)
                    editor.remove(RESTORE_HEIGHT)
                }
                editor.commit()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        if (!preferencesRemoved) {
            Timber.tag(TAG).e("Wallet profile preferences could not be removed")
            cleanupSucceeded = false
        }
        return cleanupSucceeded
    }

    /*
     * Resolves the profile for a PIN, checking both gates with the same PBKDF2 work factor.
     * Returns null when neither matches. Callers must not reveal which check failed.
     *
     * PinHash.matchesOrDummy is used for the duress gate even when no decoy exists, so
     * unlock timing does not disclose whether a second credential is configured.
     */
    fun resolvePin(
        context: Context,
        prefs: SharedPreferences,
        pin: String,
    ): WalletProfile? {
        val mainHash = prefs.safeString(PREFS_PIN_HASH, "").orEmpty()
        val decoyHash = prefs.safeString(PREFS_DURESS_PIN_HASH, "").orEmpty()
        val decoyUsable = isDecoyConfigured(context, prefs)

        // Always perform both derivations. Short-circuiting on the main match would make
        // a correct main PIN noticeably faster than a correct duress PIN.
        val mainMatches = PinHash.matches(pin, mainHash)
        val decoyMatches =
            if (decoyUsable) {
                PinHash.matches(pin, decoyHash)
            } else {
                PinHash.matchesOrDummy(pin, decoyHash)
                false
            }

        return when {
            mainMatches -> WalletProfile.MAIN
            decoyMatches -> WalletProfile.DECOY
            else -> null
        }
    }
}
