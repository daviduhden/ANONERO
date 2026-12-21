#!/usr/bin/env python3
#
# Copyright (c) 2026, David Uhden Collado
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
# http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

"""Check selected source policy boundaries; no application or test execution."""

import re
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/io/anonero"
failures = []
clipboard = (
    (JAVA / "util/PrivacySettings.kt")
    .read_text()
    .split("object SecureClipboard {", 1)[1]
    .split("\n}", 1)[0]
)
if re.search(r"\.primaryClip\b|\.getPrimaryClip\(", clipboard):
    failures.append("Clipboard expiry must not read the user's next clipboard payload")
if (
    "if (current == marker) manager.clearPrimaryClip()" not in clipboard
    or "ClipDescription.EXTRA_IS_SENSITIVE" not in clipboard
):
    failures.append("Clipboard expiry needs a matching marker and sensitive content hint")

application = (JAVA / "AnonApplication.kt").read_text(encoding="utf-8")
logs = (JAVA / "ui/home/settings/Logs.kt").read_text(encoding="utf-8")
repository = (JAVA / "store/LogsDataStore.kt").read_text(encoding="utf-8")
service = (JAVA / "services/AnonNeroService.kt").read_text(encoding="utf-8")

if "Timber.plant(DebugTree())" in application:
    failures.append("An independent logcat tree bypasses persistent diagnostic policy")
if "defaultHandler?.uncaughtException(t, e)" in application:
    failures.append("Original uncaught exceptions must not reach the system log handler")
for field in (
    "VERSION.SDK_INT",
    "MODEL",
    "MANUFACTURER",
    "BRAND",
    "DEVICE",
    "PRODUCT",
    "HARDWARE",
    "BOARD",
    "HOST",
    "FINGERPRINT",
):
    if f"Build.{field}" in logs:
        failures.append(f"Log export must not fingerprint hardware via Build.{field}")
if (
    "DiagnosticPolicy.sanitize" not in repository
    or "expectedGeneration != generation" not in repository
):
    failures.append("Diagnostic persistence requires sanitization and stale-session rejection")
if (
    "File.createTempFile(" not in repository
    or "check(canShare(expected))" not in repository
    or "viewModel.canShare(generation)" not in logs
    or "getLogFile(" in logs
):
    failures.append("Diagnostic grants must use separate files and recheck the session")
if service.count(".setVisibility(NotificationCompat.VISIBILITY_SECRET)") != 2:
    failures.append("Both wallet notification builders require secret lock-screen visibility")
if (
    service.count("StealthMode.notificationTitle(this, stealth)") != 2
    or "StealthMode.notificationBody(this, stealth, content)" not in service
    or "StealthMode.incomingBody(this, stealth)" not in service
    or "if (!stealth && progress != null" not in service
    or "manager.cancel(NOTIFICATION_ID + 1)" not in service
):
    failures.append("Stealth must cover startup, progress and previous activity notifications")

controller = (JAVA / "network/TransportController.kt").read_text(encoding="utf-8")
vpn = controller.split("private fun currentVpnNetwork(): Network?", 1)[-1].split(
    "private fun refreshVpnState", 1
)[0]
if (
    "if (!monitoringVpn) return null" not in vpn
    or "NetworkCapabilities.TRANSPORT_VPN" not in vpn
    or "connectivity.registerDefaultNetworkCallback(networkCallback)" not in controller
):
    failures.append("System VPN authorization requires loss monitoring and a current VPN network")

keystore = (JAVA / "util/KeyStoreHelper.kt").read_text(encoding="utf-8")
creation = keystore.split("private fun getOrCreateWalletSecretKey", 1)[-1].split(
    "private fun generateWalletSecretKey", 1
)[0]
if (
    "catch (_: StrongBoxUnavailableException)" not in creation
    or "if (ks.containsAlias(alias)) throw GeneralSecurityException" not in creation
    or "runCatching { ks.deleteEntry" in creation
    or "Timber.tag(TAG).e(e)" in keystore
):
    failures.append(
        "Require explicit StrongBox unavailability, verified cleanup and redacted errors"
    )

# New consumers must use profile-aware LwsConfig rather than legacy MAIN keys.
for source in JAVA.rglob("*.kt"):
    if source.name in {"Prefs.kt", "PrivacySettings.kt"}:
        continue
    content = source.read_text(encoding="utf-8")
    if ".submitTransaction(" in content:
        failures.append(
            f"Unverified signed-file submission is disabled: {source.relative_to(ROOT)}"
        )
    if "PREFS_LWS_" in content:
        failures.append(
            f"Raw MAIN LWS preference access outside profile boundary: {source.relative_to(ROOT)}"
        )

# Void JNI freeze/thaw calls cannot establish success on their own. The Kotlin
# wrapper must verify the refreshed native snapshot before reporting the mutation.
coins = (JAVA / "model/Coins.kt").read_text(encoding="utf-8")
history = (JAVA / "model/TransactionHistory.kt").read_text(encoding="utf-8")
if "@Synchronized\n    fun refreshWithNotes(" not in history or (
    "@Synchronized\n    fun refresh()" not in coins
    or "@Synchronized\n    internal fun changeFrozen(" not in coins
):
    failures.append("Serialize native row replacement through snapshot conversion")
body = coins.split("fun changeFrozen(", 1)[1].split("\n    }", 1)[0]
before, mutation, after = body.partition(
    "if (output.frozen) thawJ(output.pub_key) else setFrozenJ(output.pub_key)"
)
if (
    not mutation
    or "singleOrNull" not in coins
    or "all.matchesOutput(output, account, output.frozen)" not in before.partition("refresh()")[2]
    or "all.matchesOutput(output, account, !output.frozen)" not in after.partition("refresh()")[2]
):
    failures.append("Freeze and thaw require a unique refreshed output before and after mutation")

backup = (JAVA / "util/backup/BackupHelper.kt").read_text(encoding="utf-8")
start = backup.index("private suspend fun createBackupLocked(")
end = backup.index("val manager =", start)
if (
    "check(!AnonConfig.viewOnly)" not in backup[start:end]
    or "if (WalletSession.isDecoy)" not in backup[start:end]
):
    failures.append(
        "Backup export must reject view-only/decoy contexts before auxiliary wallet access"
    )

# Reject dynamic profile lookups between validation and copying, even if a
# decoy check remains at the entry point. Keep staged output private until
# the captured owner is checked again after encryption.
export = " ".join(backup[start : backup.index("fun testBackUp(", start)].split())
if (
    "WalletProfileStore.active" in export
    or "val profile = WalletProfile.MAIN" not in export
    or "manager.managedWalletAt(walletFile) === wallet" not in export
    or "checkOwner() it.copyTo(" not in export
    or "EncryptUtil.encryptFile(archivePassword, backupFile, staged) "
    "checkOwner() check(staged.renameTo("
    not in export
):
    failures.append("Backup export must keep its MAIN owner through publication")

export_ui = (JAVA / "ui/home/settings/ExportBackUp.kt").read_text(encoding="utf-8")
submit = export_ui[export_ui.index("fun createBackUp(") : export_ui.index("viewModelScope.launch")]
if "submitting.value == true" not in submit or "submitting.value = true" not in submit:
    failures.append("Claim a single backup submission before launching background work")

# A non-OK restore handle must close before the next credential attempt.
start = backup.index("private fun bindRestoredWallet(")
retry = backup.index("opened = openRestoredWallet(manager, walletFile, pin)", start)
if (
    "if (opened != null && !closeRestoredWallet(manager, opened)) return null"
    not in backup[start:retry]
):
    failures.append("Legacy backup retry must confirm that the previous wallet closed")

if "wallet.setPassword(original) && wallet.store()" not in backup:
    failures.append("Backup rollback must confirm the credential change before storing")

seed_display = (JAVA / "ui/home/settings/SeedSettings.kt").read_text(encoding="utf-8")
if (
    "WalletProfileStore.passphraseHashKey(owner.profile)" not in seed_display
    or "WalletManager.instance?.managedWalletAt(walletFile) === wallet" not in seed_display
    or "owner.wallet.getSeed(enteredPassphrase)" not in seed_display
    or "activePassphraseHashKey()" in seed_display
):
    failures.append("Seed display must authenticate and read the same wallet/profile")

# The default secure-field mode may briefly reveal the most recent character.
# rememberTextFieldState also saves its contents across activity recreation.
for path in (JAVA / "ui").rglob("*.kt"):
    screen = path.read_text(encoding="utf-8")
    fields = re.findall(r"OutlinedSecureTextField\(\s*state\s*=\s*(\w+),", screen)
    for state in fields:
        if screen.count(f"{state}.undoState.clearHistory()") < screen.count(f"{state}.clearText()"):
            failures.append(f"{path.name}: discard passphrase undo history when clearing the field")
    if "PasswordVisualTransformation(" in screen or (
        fields
        and (
            screen.count("textObfuscationMode = TextObfuscationMode.Hidden") < len(fields)
            or any(
                f"val {state} = remember {{ TextFieldState() }}" not in screen for state in fields
            )
        )
    ):
        failures.append(f"{path.name}: keep password inputs masked and out of saved state")

wallet_handler = (JAVA / "services/AnonWalletHandler.kt").read_text(encoding="utf-8")
network_settings = (JAVA / "ui/home/settings/NetworkSettings.kt").read_text(encoding="utf-8")
reapply = wallet_handler.split("private suspend fun reapplyCurrentLightWallet(", 1)[-1].split(
    "internal suspend fun connectRpcNode(", 1
)[0]
startup = wallet_handler.split("suspend fun startService()", 1)[-1].split(
    "private suspend fun applyProxy(", 1
)[0]
if (
    "manager.setDaemon(null)" not in startup
    or "wallet.setListener(MoneroHandlerThread(" not in startup
    or "if (!started && current())" not in startup
    or "appliedTransport = null" not in startup
    or "handler?.start()" in startup
):
    failures.append("Guard listener setup and clear stale offline signer credentials")
consent = wallet_handler.split("internal suspend fun saveLwsSettings(", 1)[-1].split(
    "suspend fun startService()", 1
)[0]
if not all(
    marker in consent
    for marker in (
        "walletNetworkMutex.withLock",
        "WalletProfileStore.tryProfileMutation",
        "WalletManager.instance?.wallet === wallet",
        "!walletState.backgroundSync && !walletState.backgroundSyncRunning",
        "confirmed || !LwsConfig.requiresConsent(previous, config)",
        "appliedTransport = null",
        "wallet.pauseRefresh()",
        "LwsConfig.save(prefs, config, profile)",
    )
):
    failures.append("Serialize LWS consent with wallet changes and pause the previous session")
required_lws_order = (
    "manager.managedWalletAt(WalletProfileStore.walletFile(context, profile)) !== wallet",
    "check(wallet.isLightWallet)",
    "LwsConfig.load(prefs, profile)",
    "applyProxy(wallet, profile)",
    "updateDaemon(wallet, node, lightWallet = true)",
    "wallet.loginToUntrustedLws()",
)
lws_positions = [reapply.find(marker) for marker in required_lws_order]
if (
    -1 in lws_positions
    or lws_positions != sorted(lws_positions)
    or "walletHandler.reapplyLightWallet(wallet, profile)" not in network_settings
    or "val wallet = manager.wallet" in reapply
):
    failures.append("LWS reapply must keep the initiating wallet and profile through login")

wipe = wallet_handler[wallet_handler.index("internal fun wipe(") :]
if (
    "WalletProfileStore.passphraseHashKey(profile)" not in wipe
    or "manager.managedWalletAt(walletFile) === wallet" not in wipe
    or "manager.close(wallet) {" not in wipe
    or "WalletProfileStore.removeProfile(context, prefs, profile, manager)" not in wipe
    or "WalletProfileStore.removeProfile(context, prefs, WalletSession.profile)" in wipe
):
    failures.append("Wipe must authenticate and delete the captured wallet/profile")

decoy = (JAVA / "ui/home/settings/DecoySettings.kt").read_text(encoding="utf-8")
create_decoy = decoy[decoy.index("private fun createDecoy(") :]
required_order = (
    "tryProfileMutation(",
    "isDecoyTargetEmpty(context, prefs)",
    "WalletKey.store(",
    "manager.createWalletUnmanaged(",
    "manager.closeUnmanaged(wallet)",
    "if (!committed",
    "creationComplete = true",
)
positions = [create_decoy.find(step) for step in required_order]
if -1 in positions or positions != sorted(positions):
    failures.append(
        "Decoy provisioning must guard its empty target through close and durable credential publication"
    )

lock_screen = (JAVA / "ui/home/LockScreen.kt").read_text(encoding="utf-8")
settings = (JAVA / "ui/home/settings/Settings.kt").read_text(encoding="utf-8")
if (
    "WalletPinSession.verify(it, profile, prefs, pin)" not in lock_screen
    or "onVerified(verified, pin, shortCut)" not in lock_screen
    or "owner.current()" not in settings
    or "pinHashKey(owner.profile)" not in settings
    or "setPassword(" in settings
    or "activePinHashKey(" in lock_screen + settings
):
    failures.append(
        "PIN actions must retain the authenticated wallet/profile through credential changes"
    )

scanner = (JAVA / "ui/components/scanner/QrCamera.kt").read_text(encoding="utf-8")
if (
    "unbindAll()" in scanner
    or "provider?.unbind(preview, analysis)" not in scanner
    or "main.execute { if (active) deliverUr(result) }" not in scanner
    or "main.execute { if (active) deliverText(text) }" not in scanner
):
    failures.append("Camera callbacks and teardown must be scoped to the active preview")

ur_scanner = (JAVA / "ui/home/spend/qr/QRScanner.kt").read_text(encoding="utf-8")
if "it.ur.type" in ur_scanner:
    failures.append("The scanner must handle a terminal UR decode failure without a payload")

wallet_model = (JAVA / "model/Wallet.kt").read_text(encoding="utf-8")
payment = (JAVA / "ui/home/PayToMany.kt").read_text(encoding="utf-8")
if (
    "viewModel.prepare(owner, destinations)" not in payment
    or "account = owner.index" not in payment
    or "check(account == accountIndex)"
    not in wallet_model.split("fun createTransactionMultDest(", 1)[1].split(
        "disposePendingTransaction()", 1
    )[0]
    or "ownsDraft() && pending.commit(it.path, true) && ownsDraft()" not in payment
):
    failures.append("Bind multi-recipient construction and export to the displayed owner and draft")

if (
    "loaded.txCount != 1L" not in wallet_model
    or "importMutex.tryLock()" not in ur_scanner
    or "persistImportedData(wallet.importOutputs(" not in ur_scanner
    or "persistImportedData(wallet.importKeyImages(" not in ur_scanner
    or "walletState.isTransportApplied(wallet)" not in ur_scanner
):
    failures.append("QR imports must serialize, verify the session and persist before success")

manifest = ET.parse(ROOT / "app/src/main/AndroidManifest.xml").getroot()
android = "{http://schemas.android.com/apk/res/android}"
app = manifest.find("application")
if app is None or app.get(android + "allowBackup") != "false":
    failures.append("Android automatic backup must remain disabled")
for component in manifest.findall("application/service") + manifest.findall("application/provider"):
    if component.get(android + "exported") != "false":
        failures.append("Wallet services and file providers must not be exported")
if failures:
    raise SystemExit("\n".join(failures))
print("Selected anonymity source boundaries passed (not dynamic or security proof)")
