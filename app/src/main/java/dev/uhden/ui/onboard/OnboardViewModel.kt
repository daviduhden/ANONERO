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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.uhden.AnonConfig
import dev.uhden.model.NeroKeyPayload
import dev.uhden.model.NeroKeyPayloadCodec
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.services.WalletState
import dev.uhden.util.KeyStoreHelper
import dev.uhden.util.PREFS_PASSPHRASE_HASH
import dev.uhden.util.PREFS_PIN_HASH
import dev.uhden.util.PinHash
import dev.uhden.util.RESTORE_HEIGHT
import dev.uhden.util.RestoreTarget
import dev.uhden.util.RestoreTargetNotEmptyException
import dev.uhden.util.WalletKey
import dev.uhden.util.WalletProfile
import dev.uhden.util.WalletProfileStore
import dev.uhden.util.WalletSession
import dev.uhden.util.commitEdit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

enum class Mode {
    RESTORE,
    CREATE,
}

internal enum class ProvisionStatus {
    IDLE,
    RUNNING,
    COMPLETE,
    FAILED,
    TARGET_NOT_EMPTY,
}

/** Retained only until the initial seed has been acknowledged. Never put this in a navigation route. */
private class ProvisionedMain(
    val wallet: Wallet,
    val address: String,
    val credential: String,
)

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
    private var provisioned: ProvisionedMain? = null

    internal var status by mutableStateOf(ProvisionStatus.IDLE)
        private set

    @Volatile
    private var neroKeyPayload: NeroKeyPayload? = null

    @Volatile
    private var restorePayload: RestorePayload? = null

    @Volatile
    private var clearAfterProvision = false

    fun setMode(mode: Mode) {
        if (status != ProvisionStatus.IDLE) return
        clearSensitiveState()
        this.mode = mode
    }

    // A new main PIN must never collide with a configured duress PIN.
    private fun requirePinNotDuress(pin: String) {
        require(pin.length in NEW_PIN_MIN..PIN_MAX && pin.all { it in '0'..'9' })
        val duress = prefs.getString(dev.uhden.util.PREFS_DURESS_PIN_HASH, "").orEmpty()
        if (duress.isNotEmpty() && PinHash.matches(pin, duress)) {
            throw IllegalArgumentException("PIN collides with the configured duress PIN")
        }
    }

    // The legitimate and decoy wallets must not share a seed passphrase.
    private fun requirePassphraseNotDecoy(candidateHash: String) {
        val decoy = prefs.getString(dev.uhden.util.PREFS_DECOY_PASSPHRASE_HASH, "").orEmpty()
        if (decoy.isEmpty()) return
        if (candidateHash == decoy) {
            throw IllegalArgumentException("Passphrase collides with the decoy wallet")
        }
    }

    private fun requireEmptyMainTarget(context: Context) {
        check(WalletSession.profile == WalletProfile.MAIN)
        check(WalletManager.instance?.isManagedWalletIdle() == true) { "Managed wallet slot unavailable" }
        RestoreTarget.requireEmpty(
            directory = File(context.filesDir, "wallets"),
            walletName = WalletProfile.MAIN.walletName,
            hasWrappedSecret = WalletKey.exists(context, WalletProfile.MAIN.walletName),
            hasCredentials =
                prefs.contains(PREFS_PIN_HASH) ||
                    prefs.contains(PREFS_PASSPHRASE_HASH) || prefs.contains(RESTORE_HEIGHT),
        )
        WalletProfileStore.resetEndpointConsent(prefs, WalletProfile.MAIN, keepOnboardingNode = true)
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

    fun getMode() = mode

    fun setPassPhrase(value: String) {
        if (status == ProvisionStatus.IDLE) passPhrase = value
    }

    fun setNeroPayload(payload: NeroKeyPayload) {
        if (status == ProvisionStatus.IDLE) neroKeyPayload = payload
    }

    fun setRestorePayload(payload: RestorePayload) {
        if (status == ProvisionStatus.IDLE) restorePayload = payload
    }

    fun getRestorePayload(): RestorePayload? = restorePayload

    fun clearSensitiveState() {
        if (status != ProvisionStatus.RUNNING) status = ProvisionStatus.IDLE
        passPhrase = ""
        provisioned = null
        neroKeyPayload = null
        restorePayload = null
        clearAfterProvision = false
    }

    internal fun clearSensitiveStateOnLock() {
        if (status != ProvisionStatus.RUNNING) {
            clearSensitiveState()
            return
        }
        // The running job already captured its inputs. Keep only the CREATE
        // passphrase needed to display the newly created seed after completion;
        // failed or restored flows clear it without retaining it.
        clearAfterProvision = true
        neroKeyPayload = null
        restorePayload = null
        if (mode == Mode.RESTORE) passPhrase = ""
    }

    override fun onCleared() {
        clearSensitiveState()
    }

    internal fun dismissFailure() {
        if (status == ProvisionStatus.FAILED || status == ProvisionStatus.TARGET_NOT_EMPTY) {
            status = ProvisionStatus.IDLE
        }
    }

    /** Latch the submission before dispatch. Neither Activity nor navigation survives in this job. */
    internal fun submitPin(
        pin: String,
        walletState: WalletState,
    ) {
        if (status != ProvisionStatus.IDLE) return
        status = ProvisionStatus.RUNNING
        val requestedMode = mode
        val passphrase = passPhrase
        val viewKeys = neroKeyPayload
        val recovery = restorePayload
        viewModelScope.launch {
            try {
                provisioned =
                    withContext(Dispatchers.IO) {
                        walletState.walletNetworkMutex.withLock {
                            check(!walletState.backgroundSync && !walletState.backgroundSyncRunning)
                            WalletProfileStore.tryProfileMutation(onBusy = { throw IllegalStateException("Profile busy") }) {
                                provision(requestedMode, pin, passphrase, viewKeys, recovery)
                            }
                        }
                    }
                neroKeyPayload = null
                restorePayload = null
                if (requestedMode == Mode.RESTORE) passPhrase = ""
                clearAfterProvision = false
                status = ProvisionStatus.COMPLETE
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RestoreTargetNotEmptyException) {
                if (clearAfterProvision) passPhrase = ""
                clearAfterProvision = false
                status = ProvisionStatus.TARGET_NOT_EMPTY
            } catch (_: Exception) {
                if (clearAfterProvision) passPhrase = ""
                clearAfterProvision = false
                status = ProvisionStatus.FAILED
            }
        }
    }

    internal fun ownsInitialSession(): Boolean {
        val created = provisioned ?: return false
        return WalletSession.profile == WalletProfile.MAIN && WalletManager.instance?.wallet === created.wallet
    }

    /**
     * A lock can replace the native handle. Rebind only to the same provisioned MAIN
     * account after a fresh unlock, with its backing file and credential still intact.
     */
    internal suspend fun seedWords(
        walletState: WalletState,
        wallet: Wallet,
    ): List<String> =
        withContext(Dispatchers.IO) {
            walletState.walletNetworkMutex.withLock {
                val created = checkNotNull(provisioned)
                val context = checkNotNull(AnonConfig.context)
                val file = WalletProfileStore.walletFile(context, WalletProfile.MAIN)
                val passphrase = passPhrase

                fun current(): Boolean =
                    !AnonConfig.viewOnly && mode == Mode.CREATE && provisioned === created &&
                        !walletState.backgroundSync && !walletState.backgroundSyncRunning &&
                        WalletSession.profile == WalletProfile.MAIN &&
                        WalletManager.instance?.managedWalletAt(file) === wallet &&
                        prefs.getString(PREFS_PIN_HASH, null) == created.credential

                check(current() && wallet.getAddress(0) == created.address && !wallet.isWatchOnly())
                check(KeyStoreHelper.getCrazyPass(context, passphrase) == prefs.getString(PREFS_PASSPHRASE_HASH, null))
                check(current())
                val words = SeedRestoreInput.words(checkNotNull(wallet.getSeed(passphrase)))
                check(SeedRestoreInput.hasSupportedCount(words) && current())
                words
            }
        }

    /** The caller holds the network and profile guards throughout the native operation. */
    private fun provision(
        requestedMode: Mode,
        pin: String,
        passphrase: String,
        viewKeys: NeroKeyPayload?,
        recovery: RestorePayload?,
    ): ProvisionedMain {
        val context = checkNotNull(AnonConfig.context?.applicationContext)
        val manager = checkNotNull(WalletManager.instance)
        val restoring = requestedMode == Mode.RESTORE
        val payload = if (AnonConfig.viewOnly) checkNotNull(viewKeys) else null
        val seed = if (restoring && payload == null) checkNotNull(recovery) else null
        if (payload != null) {
            require(restoring && passphrase.isEmpty())
            require(NeroKeyPayloadCodec.validate(payload))
            require(Wallet.isAddressValid(payload.primaryAddress, AnonConfig.getNetworkType().value))
        } else {
            require(passphrase.length >= MIN_SEED_PASSPHRASE)
        }
        // wallet2 validates language and checksum after structural validation.
        val words = seed?.let { SeedRestoreInput.requireValid(it.seed, it.restoreHeight) }
        val height = payload?.restoreHeight ?: seed?.restoreHeight
        requirePinNotDuress(pin)
        val passphraseHash = KeyStoreHelper.getCrazyPass(context, passphrase)
        requirePassphraseNotDecoy(passphraseHash)
        val credential = PinHash.hash(pin)
        requireEmptyMainTarget(context)
        val file = AnonConfig.getDefaultWalletFile(context)
        AnonConfig.getDefaultWalletDir(context).mkdirs()
        val walletKey = WalletKey.newSecret()
        try {
            // Commit the wrapped wallet2 password and both gates before creating files.
            WalletKey.store(context, file.name, walletKey)
            check(
                prefs.commitEdit {
                    putString(PREFS_PASSPHRASE_HASH, passphraseHash)
                    putString(PREFS_PIN_HASH, credential)
                    if (height != null) putLong(RESTORE_HEIGHT, height)
                },
            ) { "Credential commit failed" }
            val wallet =
                when {
                    payload != null -> {
                        manager.createWalletWithKeys(
                            file,
                            walletKey,
                            language = "English",
                            restoreHeight = payload.restoreHeight,
                            viewKeyString = payload.privateViewKey,
                            addressString = payload.primaryAddress,
                            spendKeyString = "",
                        )
                    }

                    words == null -> {
                        manager.createWallet(file, walletKey, passphrase, "English", 0)
                    }

                    words.size == 25 -> {
                        manager.recoveryWallet(file, walletKey, words.joinToString(" "), passphrase, checkNotNull(height))
                    }

                    else -> {
                        manager.recoveryWalletPolyseed(file, walletKey, words.joinToString(" "), passphrase)
                    }
                }
            check(manager.managedWalletAt(file) === wallet && wallet.status.isOk && wallet.isWatchOnly() == AnonConfig.viewOnly)
            val address = wallet.getAddress(0)
            check(address.isNotEmpty() && (payload == null || address == payload.primaryAddress))
            if (seed != null && height != null) wallet.setRestoreHeight(height)
            check(wallet.store())
            if (seed != null) check(wallet.store(file.path))
            check(wallet.status.isOk)
            return ProvisionedMain(wallet, address, credential)
        } catch (cancelled: CancellationException) {
            cleanupFailedMain(context)
            throw cancelled
        } catch (failure: Exception) {
            cleanupFailedMain(context)
            throw failure
        }
    }
}
