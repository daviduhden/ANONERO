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

package dev.uhden.ui.onboard

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import dev.uhden.AnonConfig
import dev.uhden.model.NeroKeyPayload
import dev.uhden.model.NeroKeyPayloadCodec
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.util.KeyStoreHelper
import dev.uhden.util.PREFS_PASSPHRASE_HASH
import dev.uhden.util.PREFS_PIN_HASH
import dev.uhden.util.PinHash
import dev.uhden.util.RESTORE_HEIGHT
import dev.uhden.util.RestoreTarget
import dev.uhden.util.WalletKey
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletProfileStore
import dev.uhden.util.safeString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

enum class Mode {
    RESTORE,
    CREATE,
}

private const val TAG = "OnboardViewModel"

/**
 * Onboarding state and wallet provisioning.
 *
 * Carries setup state in memory between screens. Provisioning writes the wrapped wallet
 * password and gate credentials before asking wallet2 to create files, so the password
 * needed to reopen the wallet has already been saved. On failure it attempts to remove
 * partial MAIN state through [cleanupFailedMain].
 */
class OnboardViewModel(
    private val prefs: SharedPreferences,
) : ViewModel() {
    private var mode = Mode.CREATE

    @Volatile
    private var passPhrase = ""

    @Volatile
    private var walllet: Wallet? = null

    @Volatile
    private var neroKeyPayload: NeroKeyPayload? = null

    @Volatile
    private var restorePayload: RestorePayload? = null

    fun setMode(mode: Mode) = run { this.mode = mode }

    // A new main PIN must never collide with a configured duress PIN.
    private fun requirePinNotDuress(pin: String) {
        val duress = prefs.safeString(dev.uhden.util.PREFS_DURESS_PIN_HASH, "").orEmpty()
        if (duress.isNotEmpty() && PinHash.matches(pin, duress)) {
            throw IllegalArgumentException("PIN collides with the configured duress PIN")
        }
    }

    // The legitimate and decoy wallets must not share a seed passphrase.
    private fun requirePassphraseNotDecoy(passphrase: String) {
        val decoy = prefs.safeString(dev.uhden.util.PREFS_DECOY_PASSPHRASE_HASH, "").orEmpty()
        if (decoy.isEmpty()) return
        val context = AnonConfig.context ?: return
        val candidate = KeyStoreHelper.getCrazyPass(context, passphrase)
        if (candidate == decoy) {
            throw IllegalArgumentException("Passphrase collides with the decoy wallet")
        }
    }

    private fun requireEmptyMainTarget(context: Context) {
        check(WalletManager.instance?.isManagedWalletIdle() == true) { "Managed wallet slot unavailable" }
        RestoreTarget.requireEmpty(
            directory = File(context.filesDir, "wallets"),
            walletName = WalletProfile.MAIN.walletName,
            hasWrappedSecret = WalletKey.exists(context, WalletProfile.MAIN.walletName),
            hasCredentials =
                prefs.contains(PREFS_PIN_HASH) ||
                    prefs.contains(PREFS_PASSPHRASE_HASH) || prefs.contains(RESTORE_HEIGHT),
        )
    }

    /*
     * Attempts to close the partial wallet before removing MAIN files and credentials.
     * A leftover wrapped secret or credential causes the empty-target check to refuse
     * another provisioning attempt.
     */
    private fun cleanupFailedMain(context: Context) {
        val manager = WalletManager.instance ?: return
        val wallet = manager.managedWalletAt(AnonConfig.getDefaultWalletFile(context))
        if (wallet != null) {
            try {
                if (!wallet.close()) return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Timber.tag(TAG).w("Unable to close partial wallet")
                return
            }
        }
        if (!WalletProfileStore.removeProfile(context, prefs, WalletProfile.MAIN)) {
            Timber.tag(TAG).w("Unable to remove partial MAIN profile")
        }
    }

    private fun commitCredentials(action: android.content.SharedPreferences.Editor.() -> Unit) {
        val editor = prefs.edit()
        editor.action()
        if (!editor.commit()) throw IllegalStateException("credential commit failed")
    }

    fun getMode() = mode

    fun getSeed() = walllet?.getSeed(passPhrase) ?: ""

    suspend fun create(pin: String) {
        WalletProfileStore.provisioning.withLock {
            withContext(Dispatchers.IO) {
                requirePinNotDuress(pin)
                requirePassphraseNotDecoy(passPhrase)
                val context =
                    AnonConfig.context?.applicationContext
                        ?: throw IllegalStateException("Application context unavailable")
                requireEmptyMainTarget(context)
                val walletFile = AnonConfig.getDefaultWalletFile(context)
                AnonConfig.getDefaultWalletDir(context).mkdirs()
                // The wallet2 password is a random Keystore-wrapped secret, not the PIN.
                // The PIN gates access to it (PinHash) but never encrypts the wallet.
                val walletKey = WalletKey.newSecret()
                // store the key and the hashes before the wallet is written
                try {
                    WalletKey.store(context, walletFile.name, walletKey)
                    val crazyPass: String = KeyStoreHelper.getCrazyPass(context, passPhrase)
                    commitCredentials {
                        putString(PREFS_PASSPHRASE_HASH, crazyPass)
                        putString(PREFS_PIN_HASH, PinHash.hash(pin))
                    }
                } catch (e: Exception) {
                    cleanupFailedMain(context)
                    throw e
                }
                val anonWallet =
                    try {
                        WalletManager.instance
                            ?.createWallet(
                                walletFile,
                                walletKey,
                                passPhrase,
                                "English",
                                0,
                            )?.also {
                                if (!it.store()) throw IllegalStateException("wallet store failed")
                            }
                    } catch (e: Exception) {
                        cleanupFailedMain(context)
                        throw e
                    }
                if (anonWallet?.status?.isOk != true) {
                    cleanupFailedMain(context)
                    throw IllegalStateException("Wallet creation failed")
                }
                walllet = anonWallet
            }
        }
    }

    suspend fun createViewOnly(pin: String) {
        WalletProfileStore.provisioning.withLock {
            val payload =
                neroKeyPayload
                    ?: throw IllegalStateException("view-only key payload missing")
            if (!NeroKeyPayloadCodec.validate(payload)) {
                throw IllegalArgumentException("invalid view-only key payload")
            }
            withContext(Dispatchers.IO) {
                if (!Wallet.isAddressValid(payload.primaryAddress, AnonConfig.getNetworkType().value)) {
                    throw IllegalArgumentException("invalid view-only key payload")
                }
                requirePinNotDuress(pin)
                requirePassphraseNotDecoy(passPhrase)
                val context =
                    AnonConfig.context?.applicationContext
                        ?: throw IllegalStateException("Application context unavailable")
                requireEmptyMainTarget(context)
                val walletFile = AnonConfig.getDefaultWalletFile(context)
                AnonConfig.getDefaultWalletDir(context).mkdirs()
                val walletKey = WalletKey.newSecret()
                // store the key and the hashes before the wallet is written
                try {
                    WalletKey.store(context, walletFile.name, walletKey)
                    val crazyPass: String = KeyStoreHelper.getCrazyPass(context, passPhrase)
                    commitCredentials {
                        putString(PREFS_PASSPHRASE_HASH, crazyPass)
                        putString(PREFS_PIN_HASH, PinHash.hash(pin))
                        putLong(RESTORE_HEIGHT, payload.restoreHeight)
                    }
                } catch (e: Exception) {
                    cleanupFailedMain(context)
                    throw e
                }
                val anonWallet =
                    try {
                        WalletManager.instance
                            ?.createWalletWithKeys(
                                walletFile,
                                walletKey,
                                language = "English",
                                restoreHeight = payload.restoreHeight,
                                viewKeyString = payload.privateViewKey,
                                addressString = payload.primaryAddress,
                                spendKeyString = "",
                            )?.also {
                                check(it.status.isOk && it.isWatchOnly()) { "View-only wallet creation failed" }
                                if (!it.store()) throw IllegalStateException("wallet store failed")
                            }
                    } catch (e: Exception) {
                        cleanupFailedMain(context)
                        throw e
                    }
                if (anonWallet?.status?.isOk != true) {
                    cleanupFailedMain(context)
                    throw IllegalStateException("Wallet creation failed")
                }
                walllet = anonWallet
            }
        }
    }

    fun setPassPhrase(it: String) {
        this.passPhrase = it
    }

    fun setNeroPayload(it: NeroKeyPayload) {
        neroKeyPayload = it
    }

    fun setRestorePayload(it: RestorePayload) {
        restorePayload = it
    }

    fun getRestorePayload(): RestorePayload? = restorePayload

    /**
     * Drop setup secrets after onboarding completes or the owner is cleared. The seed
     * display screen clears this only after the user explicitly leaves that screen.
     */
    fun clearSensitiveState() {
        passPhrase = ""
        walllet = null
        neroKeyPayload = null
        restorePayload = null
    }

    override fun onCleared() {
        clearSensitiveState()
    }

    suspend fun restoreFromSeed(pin: String) {
        WalletProfileStore.provisioning.withLock {
            withContext(Dispatchers.IO) {
                val payload =
                    restorePayload
                        ?: throw IllegalStateException("restore payload missing")
                // Reject structural input errors before replacing MAIN files or credentials.
                // wallet2 remains responsible for mnemonic language and checksum validation.
                val seedWords = SeedRestoreInput.requireValid(payload.seed, payload.restoreHeight)

                requirePinNotDuress(pin)
                requirePassphraseNotDecoy(passPhrase)
                val context =
                    AnonConfig.context?.applicationContext
                        ?: throw IllegalStateException("Application context unavailable")
                requireEmptyMainTarget(context)
                val walletFile = AnonConfig.getDefaultWalletFile(context)
                AnonConfig.getDefaultWalletDir(context).mkdirs()
                // wallet2 password is a Keystore-wrapped random secret, not the PIN
                val walletKey = WalletKey.newSecret()
                // store the key and the hashes before the wallet is written
                try {
                    WalletKey.store(context, walletFile.name, walletKey)
                    val crazyPass: String = KeyStoreHelper.getCrazyPass(context, passPhrase)
                    commitCredentials {
                        putString(PREFS_PASSPHRASE_HASH, crazyPass)
                        putString(PREFS_PIN_HASH, PinHash.hash(pin))
                        payload.restoreHeight?.let {
                            putLong(RESTORE_HEIGHT, it)
                        }
                    }
                } catch (e: Exception) {
                    cleanupFailedMain(context)
                    throw e
                }
                val anonWallet =
                    try {
                        if (seedWords.size == 25) {
                            WalletManager.instance?.recoveryWallet(
                                walletFile,
                                walletKey,
                                seedWords.joinToString(" "),
                                passPhrase,
                                payload.restoreHeight ?: 0,
                            )
                        } else if (seedWords.size == 16) {
                            WalletManager.instance?.recoveryWalletPolyseed(
                                walletFile,
                                walletKey,
                                seedWords.joinToString(" "),
                                passPhrase,
                            )
                        } else {
                            null
                        }
                    } catch (e: Exception) {
                        cleanupFailedMain(context)
                        throw e
                    }
                if (anonWallet == null) {
                    cleanupFailedMain(context)
                    throw Exception("unable to create wallet from seed, invalid seed length ${seedWords.size}")
                }
                try {
                    check(anonWallet.status.isOk) { "Wallet recovery failed" }
                    payload.restoreHeight?.let {
                        anonWallet.setRestoreHeight(it)
                    }
                    if (!anonWallet.store()) throw IllegalStateException("wallet store failed")
                    if (!anonWallet.store(walletFile.path)) throw IllegalStateException("wallet store failed")
                    if (anonWallet.status.isOk != true) {
                        cleanupFailedMain(context)
                        throw IllegalStateException("Wallet recovery failed")
                    }
                } catch (e: Exception) {
                    cleanupFailedMain(context)
                    throw e
                }
                // Keep the restored wallet managed; the onboarding flow starts the sync service
                // immediately after this returns. Closing it here left Home without a wallet.
                walllet = anonWallet
            }
        }
    }
}
