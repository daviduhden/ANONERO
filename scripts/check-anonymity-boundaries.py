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

"""Check selected source policy boundaries; no application or test execution.

Covers clipboard, logging, notifications, VPN, Keystore, LWS, backups, lock/decoy,
and UI flag boundaries as textual guards only. It is not a runtime or security proof.
"""

import re
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/dev/uhden"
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
if service.count(".setSilent(stealth)") != 2:
    failures.append("Stealth notifications must suppress sound and vibration alerts")
if (
    service.count("StealthMode.notificationTitle(this, stealth)") != 2
    or "StealthMode.notificationBody(this, stealth, content)" not in service
    or "StealthMode.incomingBody(this, stealth)" not in service
    or "manager.cancel(NOTIFICATION_ID + 1)" not in service
):
    failures.append("Stealth must cover startup, progress and previous activity notifications")
if (
    "tor_daemon_suffix" in service
    or "socks.port" in service
    or "getBlockChainHeight" in service
    or "synced_height," in service
    or "wallet_locked_synced," in service
):
    failures.append("Notifications must not expose Tor port, exact height or block progress")
if (
    application.count("lockscreenVisibility = Notification.VISIBILITY_SECRET") != 2
    or application.count("setShowBadge(false)") != 2
    or application.count("enableVibration(false)") != 2
):
    failures.append("Notification channels must be secret, silent and badge-free")

controller = (JAVA / "network/TransportController.kt").read_text(encoding="utf-8")
vpn = controller.split("private fun currentVpnNetwork(): Network?", 1)[-1].split(
    "private fun refreshVpnState", 1
)[0]
if (
    "if (!monitoringVpn) return null" not in vpn
    or "NetworkCapabilities.TRANSPORT_VPN" not in vpn
    or "connectivity.registerDefaultNetworkCallback(networkCallback)" not in controller
    or "connectivity::bindProcessToNetwork" not in controller
    or "connectivity.boundNetworkForProcess" not in controller
    or "!vpnBinding.pin(vpnNetwork)" not in controller
    or "vpnBinding.isCurrent(authorization.vpnNetwork)" not in controller
    or controller.count("vpnBinding.clearForProxy()") != 1
):
    failures.append("System VPN requires loss monitoring and a verified process network binding")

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
    if source.name != "Wallet.kt" and ".signAndExportJ(" in content:
        failures.append(f"Unreviewed file signing is disabled: {source.relative_to(ROOT)}")
    if "PREFS_LWS_" in content:
        failures.append(
            f"Raw MAIN LWS preference access outside profile boundary: {source.relative_to(ROOT)}"
        )

wallet_kt_source = (JAVA / "model/Wallet.kt").read_text(encoding="utf-8")
if "private external fun signAndExportJ(" not in wallet_kt_source:
    failures.append("Wallet.signAndExportJ must stay private; sign the reviewed object")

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
    or "checkOwner() BackupArchive.copyEntry(it, File(tmpBackupDir, it.name), ::checkOwner)"
    not in export
    or "EncryptUtil.encryptFile(archivePassword, backupFile, staged) "
    "requireBackupSize(staged, MAX_ENCRYPTED_BACKUP_BYTES) "
    "checkOwner() check(staged.renameTo("
    not in export
):
    failures.append("Backup export must keep its MAIN owner through publication")
if (
    "WalletKey.state(context, walletName)" not in export
    or "WrappedSecretState.CORRUPT -> throw IllegalStateException(" not in export
):
    failures.append("Backup export must classify corrupt wrapped secrets without PIN fallback")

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


def clears_secure_field(screen: str, state: str) -> bool:
    if screen.count(f"{state}.clearText()") > 0 and screen.count(
        f"{state}.undoState.clearHistory()"
    ) >= screen.count(f"{state}.clearText()"):
        return True
    for match in re.finditer(
        r"for\s*\((\w+)\s+in\s+listOf\(([^)]*)\)\)\s*\{([^}]*)\}", screen, re.DOTALL
    ):
        loop_var, items, body = match.groups()
        if (
            re.search(rf"\b{re.escape(state)}\b", items)
            and f"{loop_var}.clearText()" in body
            and f"{loop_var}.undoState.clearHistory()" in body
        ):
            return True
    return False


# The default secure-field mode may briefly reveal the most recent character.
# rememberTextFieldState also saves its contents across activity recreation.
for path in (JAVA / "ui").rglob("*.kt"):
    screen = path.read_text(encoding="utf-8")
    field_exprs = re.findall(r"OutlinedSecureTextField\(\s*state\s*=\s*([^,\n]+),", screen)
    states = []
    for expression in field_exprs:
        for identifier in re.findall(r"\b[A-Za-z_]\w*\b", expression):
            if (
                identifier not in {"if", "else", "true", "false", "null"}
                and f"val {identifier} = remember {{ TextFieldState() }}" in screen
                and identifier not in states
            ):
                states.append(identifier)

    for state in states:
        if not clears_secure_field(screen, state):
            failures.append(
                f"{path.name}: clear secure field and discard undo history on dismissal/exit"
            )
    if "PasswordVisualTransformation(" in screen or (
        field_exprs
        and (
            screen.count("textObfuscationMode = TextObfuscationMode.Hidden") < len(field_exprs)
            or any(
                f"val {state} = remember {{ TextFieldState() }}" not in screen for state in states
            )
            or len(states) == 0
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
    or "cleanupFailedStart(" not in startup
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
        "consent.baseline != previous",
        "consent.approved != effective",
        "!consent.transport.sameRoute(transport)",
        "appliedTransport = null",
        "walletState.revokeNetwork(wallet)",
        "LwsConfig.save(prefs, effective, profile)",
        "if (LwsConfig.load(prefs, profile) != previous || LwsConfig.loadForSession(prefs, profile) != previousSession)",
    )
):
    failures.append("Serialize LWS consent with wallet changes and pause the previous session")
required_lws_order = (
    "manager.managedWalletAt(WalletProfileStore.walletFile(context, profile)) !== wallet",
    "check(wallet.isLightWallet)",
    "val lws = checkNotNull(LwsConfig.loadForSession(prefs, profile))",
    "applyProxy(wallet, profile)",
    "updateDaemon(wallet, node, lightWallet = true)",
    "requireLwsSession(wallet)",
    "wallet.setOffline(false)",
    "wallet.loginToUntrustedLws()",
    "activateAppliedTransport(wallet)",
    "wallet.startRefresh()",
)
lws_positions = [reapply.find(marker) for marker in required_lws_order]
if (
    -1 in lws_positions
    or lws_positions != sorted(lws_positions)
    or "walletHandler.reapplyLightWallet(wallet, profile)" not in network_settings
    or "val wallet = manager.wallet" in reapply
):
    failures.append("LWS reapply must keep the initiating wallet and profile through login")

login_sites = wallet_handler.split("wallet.loginToUntrustedLws()")
if len(login_sites) != 4 or "wallet.setOffline(lwsActive)" not in wallet_handler:
    failures.append("Review all LWS login paths and keep the connector offline during setup")
for before, after in zip(login_sites[:-1], login_sites[1:], strict=True):
    setup = before.rsplit("wallet.init(", 1)[-1]
    guards = setup.split("wallet.setOffline(false)")
    if (
        len(guards) != 2
        or any("requireLwsSession(wallet)" not in guard for guard in guards)
        or "requireLwsSession(wallet)" not in after.split("wallet.startRefresh()", 1)[0]
    ):
        failures.append(
            "Validate the LWS session before enabling HTTP, before login and after login"
        )

wipe = wallet_handler[wallet_handler.index("internal suspend fun wipe(") :]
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
    "viewModel.prepare(currentOwner, destinations)" not in payment
    or "requiresKeyImages(currentOwner, clickTotal)" not in payment
    or "wallet.hasUnknownKeyImages()" not in payment
    or "submit(checkKeyImages = AnonConfig.viewOnly)" not in payment
    or "VIEW_ONLY" in payment
    or "account = owner.index" not in payment
    or "check(account == accountIndex)"
    not in wallet_model.split("fun createTransactionMultDest(", 1)[1].split(
        "disposePendingTransaction()", 1
    )[0]
    or "wallet.getPendingTx() === pending" not in payment
    or "form.recipients.toList().matchesPayment(request)" not in payment
):
    failures.append("Bind multi-recipient construction and export to the displayed owner and draft")
if (
    "acceptPending(created)" not in wallet_model
    or "pendingTransaction = PendingTransaction(" in wallet_model
):
    failures.append("Reject failed pending transactions before publishing the wallet draft")
if "SimpleDateFormat" in wallet_model or "getNewSubaddress" in wallet_model:
    failures.append("New subaddress labels must not persist creation timestamps")

if (
    "acceptsUnsignedTransaction(loaded.status, loaded.txCount)" not in wallet_model
    or "importMutex.tryLock()" not in ur_scanner
    or "persistImportedData(wallet.importOutputs(" not in ur_scanner
    or "approval = target," not in ur_scanner
    or "approval.importOnce(" not in wallet_model
    or "approve(target.endpoint)" not in ur_scanner
    or "persistImportedData(status, { current() && target.isCurrent() }" not in ur_scanner
    or "handler.keyImageTarget(wallet)" not in ur_scanner
    or "walletState.isTransportApplied(wallet)" not in ur_scanner
    or "wallet.refreshHistory()" not in ur_scanner
    or "wallet.refreshCoinsAfterImport()" not in ur_scanner
    or ur_scanner.count("walletState.update()") < 2
):
    failures.append(
        "QR imports must serialize, refresh state, verify the session and persist before success"
    )

send = (JAVA / "ui/home/Send.kt").read_text(encoding="utf-8")
prepare_send = send[
    send.index("internal suspend fun prepareTransaction(") : send.index("fun handleScan(")
]
if (
    "owner: WalletAccount" not in prepare_send
    or "walletState.isCurrentAccount(owner)" not in prepare_send
    or "sendViewModel.prepareTransaction(" not in send
    or "selectedPaymentId" not in send
    or "currentOwner.wallet.getPendingTx() === pendingTx" not in send
    or "input.atomicAmount()" not in prepare_send
    or "sweepAll = input.sweep" not in prepare_send
    or "wallet.getPendingTx() !== pendingTx" not in prepare_send
    or "wallet.hasUnknownKeyImages()" not in send
):
    failures.append(
        "Bind single-recipient construction and unsigned export to the displayed owner and draft"
    )

secure_wipe = (JAVA / "ui/home/settings/SecureWipe.kt").read_text(encoding="utf-8")
if (
    "transportController.resetForWipe()" not in secure_wipe
    or "notifications?.cancel(NOTIFICATION_ID + 1)" not in secure_wipe
    or "torService.stopAndWait()" not in secure_wipe
    or 'deleteTorDirectory(File(context.filesDir, "tor"))' not in secure_wipe
    or 'deleteTorDirectory(File(context.cacheDir, "tor"))' not in secure_wipe
    or "NodeFields.RPC_HOST.value" in secure_wipe
    or "WALLET_USE_TOR" in secure_wipe
):
    failures.append(
        "Secure wipe must keep profile-scoped network keys, stop and remove embedded Tor, and cancel stale notifications"
    )

keystore = (JAVA / "util/KeyStoreHelper.kt").read_text(encoding="utf-8")
if ".getString(" in keystore or keystore.count(".safeString(") < 3:
    failures.append("Wrapped and legacy wallet secret reads must use type-safe preferences")
pin_throttle = (JAVA / "util/PinThrottle.kt").read_text(encoding="utf-8")
if "catch (_: ClassCastException)" not in pin_throttle or pin_throttle.count("CORRUPT_WAIT_MS") < 4:
    failures.append("Corrupt PIN throttle state must fail closed without throwing")

lws_config = (JAVA / "util/PrivacySettings.kt").read_text(encoding="utf-8")
if (
    "private fun readSettings(" not in lws_config
    or "val fields = prefs.all" not in lws_config
    or 'LwsConfig(enabled = false, host = "", port = DEFAULT_PORT, useTls = false)'
    not in lws_config
    or "if ((enabled != null && enabled !is Boolean) || (host != null && host !is String) ||"
    not in lws_config
    or "return StoredSettings(defaults, usable = false)" not in lws_config
    or "val complete = enabled is Boolean && host is String && port is Int && tls is Boolean"
    not in lws_config
    or "return StoredSettings(if (usable) loaded else loaded.copy(enabled = false), usable)"
    not in lws_config
):
    failures.append(
        "Corrupt or invalid LWS preferences must disable the endpoint instead of crashing or authorizing"
    )
if (
    "data class LwsConsentApproval" not in lws_config
    or "TRANSPORT_INVALID" not in lws_config
    or "REMOTE_PROXY_REQUIRES_TLS" not in lws_config
    or "transport.validationError() != null" not in lws_config
    or "raw != raw.trim()" not in lws_config
):
    failures.append(
        "LWS validation must reject invalid transports, whitespace and remote custom-proxy cleartext"
    )
# These files are also loaded with their canonical names below; load them here
# for the early LWS/Tor policy assertions.
handler = (JAVA / "services/AnonWalletHandler.kt").read_text(encoding="utf-8")
lws_settings = (JAVA / "ui/home/settings/LwsSettings.kt").read_text(encoding="utf-8")
node_model = (JAVA / "model/node/Node.kt").read_text(encoding="utf-8")
tor_service = (JAVA / "services/TorService.kt").read_text(encoding="utf-8")
if (
    "previous.copy(enabled = false)" not in handler
    or "if (effective.enabled)" not in handler
    or "LwsConfig.validateTransport(effective, transport)" not in handler
):
    failures.append(
        "Disabling LWS must preserve the saved endpoint and enabled config must be revalidated"
    )
if (
    "walletState.revokeNetwork(wallet)" not in handler
    or "setTrustedDaemon(true)" in handler
    or "setTrustedDaemon(!" in handler
    or "appliedTransport === applied && hasAppliedTransport(wallet)" not in handler
    or "manager.getDaemonAddress() == url" not in handler
    or "applied.transport.matchesAppliedProxy(" not in handler
):
    failures.append("LWS/full-node cleanup must check daemon trust clearing and fault on failure")
if (
    "previous.copy(enabled = false)" not in lws_settings
    or "LwsConsentApproval" not in lws_settings
    or "stateKey" not in lws_settings
    or "backgroundSyncFaulted" not in lws_settings
):
    failures.append("LWS editor must bind consent/profile state and preserve endpoint on disable")
if (
    "clearTorLogs()" not in tor_service
    or 'appendTorLog("Tor error event")' not in tor_service
    or 'appendTorLog("Tor runtime event")' not in tor_service
    or "actions.trySend(TorCommand.Stop())" not in tor_service
    or tor_service.count("clearTorLogs()") < 5
):
    failures.append(
        "Tor lifecycle must fail closed on partial start and clear in-memory event logs"
    )
if (
    "NonCancellable + Dispatchers.IO" not in repository
    or "withContext(NonCancellable)" not in repository
):
    failures.append("Diagnostic export and clear must finish cleanup across cancellation")
if (
    'intent?.action == "start" && WalletManager.instance?.wallet != null' not in service
    or "if (!job.isActive)" not in service
):
    failures.append("Foreground service must reject headless starts and recreate a cancelled scope")
if (
    "NodeFields.RPC_PASSWORD.value, password" not in node_model
    or 'jsonObject.has("password")' not in node_model
):
    failures.append(
        "Node JSON serialization must use the shared credential key and read legacy password"
    )
if (
    "has_https_prefix"
    not in (
        ROOT / "external-libs/patches/0008-enforce-tls-for-https-daemon-address.patch"
    ).read_text(encoding="utf-8")
    or 'daemon.startsWith("https://", ignoreCase = true)' not in wallet_model
    or "useTls," not in wallet_model
):
    failures.append("HTTPS enforcement must be case-insensitive and pass explicit TLS to JNI")
if (
    "previous.copy(enabled = false)" not in lws_settings
    or "walletHandler.saveTransportConfig(config, profile, wallet, reapply = true)"
    not in network_settings
    or "withContext(Dispatchers.IO)" not in network_settings
    or "withContext(NonCancellable + Dispatchers.IO)" in network_settings
):
    failures.append(
        "Network settings must use cancellable owner-bound transport saves with cleanup"
    )
if "restoreUri = null" not in (JAVA / "ui/home/graph/routes/HomeRoutes.kt").read_text(
    encoding="utf-8"
):
    failures.append("Wallet-scoped route payloads must clear restore URI on lock/profile changes")
node_policy = (JAVA / "network/NodeSelectionPolicy.kt").read_text(encoding="utf-8")
wallet_state_kt = (JAVA / "services/WalletState.kt").read_text(encoding="utf-8")
for marker in (
    "suspend fun selectAccount",
    "suspend fun addAccount",
    "suspend fun updateAccountLabel",
    "internal suspend fun setOutputFrozen",
    "internal suspend fun latestReceiveAddress",
    "internal suspend fun issueReceiveAddress",
    "internal suspend fun setTransactionNote",
    "suspend fun updateAddressLabel",
):
    if marker not in wallet_state_kt:
        failures.append(f"WalletState mutation must be suspend and lock-serialized: {marker}")
if (
    "walletNetworkMutex.withLock" not in wallet_state_kt
    or "revokeNetworkAccess({ wallet.setOffline(true) }, wallet::pauseRefresh)"
    not in wallet_state_kt
    or "wallet.setTrustedDaemon(false)" not in wallet_state_kt
    or "if (!stopped) {" not in wallet_state_kt
    or "Subaddress.normalizeLabel(label)" not in wallet_state_kt
    or "Output freeze rollback failed" not in wallet_state_kt
    or "manager.close(wallet) { WalletSession.reset() }" not in wallet_state_kt
    or "freshWalletUnlockRequired = true" not in wallet_state_kt
):
    failures.append(
        "Wallet mutation locking, rollback and light-wallet close/reopen guards must remain wired"
    )
accounts_screen = (JAVA / "ui/home/accounts/AccountsScreen.kt").read_text(encoding="utf-8")
coins_screen = (JAVA / "ui/home/CoinsScreen.kt").read_text(encoding="utf-8")
accounts_normalized = re.sub(r"\s+", " ", accounts_screen)
coins_normalized = re.sub(r"\s+", " ", coins_screen)
if (
    "hideAmounts || offline" not in accounts_normalized
    or "hideAmounts || offline" not in coins_normalized
    or "offlineFlow.collectAsState" not in accounts_screen
    or "offlineFlow.collectAsState" not in coins_screen
):
    failures.append("Account and coin screens must mask amounts in offline mode")
subaddress_label = (JAVA / "ui/components/SubAddressLabelDialog.kt").read_text(encoding="utf-8")
if "Subaddress.normalizeLabel(labelString.text)" not in subaddress_label:
    failures.append("Subaddress labels must use the shared nonblank/trimmed validation")
main_activity_source = (JAVA / "ui/MainActivity.kt").read_text(encoding="utf-8")
if (
    "walletState.requestBackgroundSync(walletHandler.scope)" not in main_activity_source
    or "return scope.launch { finishBackgroundSyncRequest(latch) }" not in wallet_state_kt
    or "picker.remainingMillis(SystemClock.elapsedRealtime())" not in main_activity_source
    or "super.onActivityResult(requestCode, RESULT_CANCELED, null)" not in main_activity_source
    or "isSystemInDarkTheme()" not in main_activity_source
    or "walletState.walletNetworkMutex.withLock" not in main_activity_source
):
    failures.append(
        "Activity lock transitions, theme bars and teardown must use lifecycle-safe APIs"
    )
node_setup_text = (JAVA / "ui/onboard/NodeSetup.kt").read_text(encoding="utf-8")
if (
    "var saving by remember" not in node_setup_text
    or "enabled = !saving" not in node_setup_text
    or node_setup_text.index("prefs.commitEdit")
    > node_setup_text.index("nodesRepository.addItem(node)")
):
    failures.append(
        "Node onboarding must serialize submissions and commit preferences before catalog add"
    )
node_setup = (JAVA / "ui/onboard/NodeSetup.kt").read_text(encoding="utf-8")
node_settings = (JAVA / "ui/home/settings/NodeSettings.kt").read_text(encoding="utf-8")
if (
    "fun accepts(\n        config: TransportConfig,\n        node: Node?,\n        walletNetwork: NetworkType,\n    ): Boolean"
    not in node_policy
    or 'if (host.endsWith(".")) return false' not in node_policy
    or "labels.lastOrNull()?.all { it in '0'..'9' } == true" not in node_policy
):
    failures.append(
        "Node selection must require the wallet chain and reject trailing-dot/lookalike hosts"
    )
node_store = (JAVA / "store/NodeDataStore.kt").read_text(encoding="utf-8")
if (
    "currentItems.find { it == item } == null" not in node_store
    or "suspend fun removeItem(item: Node): Boolean" not in node_store
):
    failures.append("Node catalog dedupe/removal must compare complete node records")
if (
    "nodePreferenceKey(NodeFields.RPC_HOST, profile)" not in node_setup
    or "nodePreferenceKey(NodeFields.NODE_TLS, profile)" not in node_setup
    or "https" not in node_setup
    or "error?.let { OnboardingError(stringResource(it)) }" not in node_setup
):
    failures.append("Onboarding node setup must use profile keys, preserve TLS and show errors")
onboarding = (JAVA / "ui/onboard/graph/OnboardingGraph.kt").read_text(encoding="utf-8")
if (
    "nodePreferenceKey(NodeFields.RPC_HOST, profile)" not in onboarding
    or onboarding.count("finishRestore") < 2
    or "onSuccess" in onboarding
):
    failures.append("Onboarding restore must configure a missing node before starting the service")
if (
    "nodeSettingsVM.addAndConnect" not in node_settings
    or "nodeSettingsVM.clearError()" not in node_settings
    or "SharedPreferences.OnSharedPreferenceChangeListener" not in node_settings
    or "connectionError?.let" not in node_settings
):
    failures.append(
        "Node settings must serialize add/connect, clear and surface errors, and refresh active node state"
    )
if (
    "SharedPreferences.OnSharedPreferenceChangeListener" not in network_settings
    or "LWS_ENABLE_RESTART_REQUIRED" not in network_settings
    or "LWS_DISABLE_RESTART_REQUIRED" not in network_settings
    or "LWS_INVALID" not in network_settings
    or "selectedNodeFor" not in network_settings
    or "NO_COMPATIBLE_NODE" not in network_settings
    or "failClosedRoute()" not in network_settings
):
    failures.append(
        "Network settings must refresh saved state, validate LWS/node state and keep an offline fallback when no compatible node exists"
    )

if "SimpleDateFormat" in backup or 'File(backupCacheDir, "backup.anon")' not in backup:
    failures.append("Backup artifacts must use a neutral filename without product/time metadata")
ur_types = (JAVA / "model/AnonUrRegistryTypes.kt").read_text(encoding="utf-8")
ur_patch = (ROOT / "external-libs/patches/0002-UR-functions.patch").read_text(encoding="utf-8")
for ur_type in ("xmr-output", "xmr-keyimage", "xmr-txunsigned", "xmr-txsigned"):
    if f'"{ur_type}"' not in ur_types or f'"{ur_type}"' not in ur_patch:
        failures.append(f"UR exchange type must match native and Kotlin: {ur_type}")
qr_scanner_source = (JAVA / "ui/home/spend/qr/QRScanner.kt").read_text(encoding="utf-8")
if (
    "isValidQrImportSize(bytes.size)" not in qr_scanner_source
    or "AnonUrRegistryTypes.XMR_TX_SIGNED ->" not in qr_scanner_source
    or "wallet.loadUnsignedTransaction" not in qr_scanner_source
):
    failures.append(
        "QR import must bound payloads, block signed broadcast and validate unsigned loads"
    )
key_payload = (JAVA / "model/NeroKeyPayload.kt").read_text(encoding="utf-8")
key_codec_users = (
    (JAVA / "ui/onboard/viewonly/RestoreFromKeys.kt").read_text(encoding="utf-8")
    + (JAVA / "ui/onboard/OnboardViewModel.kt").read_text(encoding="utf-8")
    + (JAVA / "ui/home/settings/SeedSettings.kt").read_text(encoding="utf-8")
)
if (
    "object NeroKeyPayloadCodec" not in key_payload
    or "payload.version == expectedVersion" not in key_payload
    or "NeroKeyPayloadCodec.decode(" not in key_codec_users
    or "NeroKeyPayloadCodec.validate(" not in key_codec_users
    or "NeroKeyPayloadCodec.encode(" not in key_codec_users
):
    failures.append("ANON/NERO key payloads must use one versioned validating codec")
wallet_source = (JAVA / "model/Wallet.kt").read_text(encoding="utf-8")
key_image_approval = (JAVA / "services/KeyImageApproval.kt").read_text(encoding="utf-8")
if (
    "!approve(target.endpoint)" not in qr_scanner_source
    or "wallet.importApprovedKeyImages(" not in qr_scanner_source
    or "approval = target" not in qr_scanner_source
    or "approval.importOnce(" not in wallet_source
    or "private external fun importApprovedKeyImagesJ(" not in wallet_source
    or "importApprovedKeyImagesJ(filename, endpoint)" not in wallet_source
    or "used.compareAndSet(false, true)" not in key_image_approval
    or "ensureUntrusted() && current()" not in key_image_approval
    or "return read(endpoint)" not in key_image_approval
    or "onResetFailure()" not in key_image_approval
):
    failures.append("Key image import requires one decision bound to the displayed RPC endpoint")
import_index = wallet_source.find("val unsignedTx: Long = loadUnsignedTx(inputFile)")
saved_index = wallet_source.find("val previous = pendingTransaction to unsignedTransaction")
publish_index = wallet_source.find("unsignedTransaction = loaded")
if (
    -1 in (import_index, saved_index, publish_index)
    or not import_index < saved_index < publish_index
    or "val account = accountIndex" not in wallet_source
    or "if (accountIndex != account) return null" not in wallet_source
):
    failures.append(
        "Failed unsigned transaction import must not erase the existing reviewed draft or change account"
    )
spend_qr = (JAVA / "ui/home/spend/qr/SpendQRExchange.kt").read_text(encoding="utf-8")
if "SimpleDateFormat" in spend_qr or "saveExport.launch(it.name)" not in spend_qr:
    failures.append("QR export filenames must not add activity timestamps")
if (
    "walletState.walletNetworkMutex.withLock" not in spend_qr
    or "encodeQrExport(registryType, it)" not in spend_qr
    or "onEncodingFailed = { qrEncodingFailed = true }" not in spend_qr
    or "artifact != null" not in spend_qr
    or "ur != null" not in spend_qr
    or "params.exportType == ExportType.SIGNED_TX" not in spend_qr
    or "params.exportType == ExportType.UN_SIGNED_TX" not in spend_qr
):
    failures.append(
        "Spend QR preparation must serialize, preflight encoding and keep file-only fallback"
    )
spend_export_file = (JAVA / "ui/home/spend/SpendExportFile.kt").read_text(encoding="utf-8")
if (
    "LinkOption.NOFOLLOW_LINKS" not in spend_export_file
    or "if (!isRegularNonEmptyExport() || length() > MAX_QR_EXPORT_BYTES) return null"
    not in spend_export_file
    or "UREncoder(ur, QR_MAX_FRAGMENT_LENGTH, QR_MIN_FRAGMENT_LENGTH, 0).nextPart()"
    not in spend_export_file
):
    failures.append("QR export reads must be bounded, reject symlinks and preflight fragmentation")
if (
    "acceptUr: Boolean = true" not in qr_scanner_source
    or "if (!acceptUr)" not in qr_scanner_source
    or "acceptUr = scanningRecipient == null" not in payment
    or "walletState.walletNetworkMutex.withLock" not in qr_scanner_source
):
    failures.append("UR imports must be serialized and disabled for per-recipient form scans")
review_source = (JAVA / "ui/home/spend/ReviewTransaction.kt").read_text(encoding="utf-8")
draft = (JAVA / "ui/home/PaymentDraft.kt").read_text(encoding="utf-8")
if (
    any(
        marker in send + payment
        for marker in ("rememberSaveable", "prepareUnsignedExport", ".commit(")
    )
    or "0L.takeIf { amount.isEmpty() }" not in draft
    or "if (request.amount > 0L)" not in draft
    or "wallet.getPendingTx() === tx" not in review_source
    or "tx.commit(it.absolutePath, true) && isReviewedExportCurrent()" not in review_source
    or "if (!visible)" not in review_source
    or "!reviewVisible(walletState.hideAmountsFlow.value" not in review_source
):
    failures.append("Keep drafts in memory and require a visible owner-bound review before export")
if (
    "walletState.walletNetworkMutex.withLock" not in review_source
    or "activeOwner?.wallet === wallet" not in review_source
    or "if (unsigned != null) unsignedReviewedValid = true else pendingReviewedValid = true"
    not in review_source
    or "checkNotNull(importedReviewModel(message, unsigned.paymentId))" not in review_source
):
    failures.append(
        "Review must lock, bind the active account owner and validate before publishing flags"
    )
route_source = (JAVA / "ui/home/graph/routes/SendScreenRoute.kt").read_text(encoding="utf-8")
if (
    'setOf("tx_amount", "tx_payment_id", "payment_id", "recipient_name", "tx_description")'
    not in route_source
    or "paymentId.length == 64 && Wallet.isPaymentIdValid(paymentId)" not in route_source
    or 'parameters.containsKey("tx_payment_id") && parameters.containsKey("payment_id")'
    not in route_source
):
    failures.append("Payment URIs must accept one long payment ID form and reject ambiguity")
restore_keys = (JAVA / "ui/onboard/viewonly/RestoreFromKeys.kt").read_text(encoding="utf-8")
if "onDispose { clearKeyInputs() }" not in restore_keys:
    failures.append("Restore-from-keys inputs must be cleared when the screen leaves composition")

backup_model = (JAVA / "model/Backup.kt").read_text(encoding="utf-8")
if (
    "1 -> {" not in backup_model
    or "in 2..3 -> {" not in backup_model
    or "require(!authenticated && pinKeyedCopy == null && legacySeedVerifier == null)"
    not in backup_model
    or "require(authenticated && pinKeyedCopy == null && legacySeedVerifier == null)"
    not in backup_model
):
    failures.append("Backup credential validation must distinguish legacy CBC v1 from AEAD v2-v4")

for name in (
    "services/AnonWalletHandler.kt",
    "util/backup/BackupHelper.kt",
    "util/KeyStoreHelper.kt",
):
    if re.search(r"\.get(?:String|Boolean|Int|Long)\(", (JAVA / name).read_text(encoding="utf-8")):
        failures.append(f"{name}: security-sensitive preferences must use type-safe reads")

wallet_profiles = (JAVA / "util/WalletProfiles.kt").read_text(encoding="utf-8")
if (
    "removeWalletUserPass(context, profile.walletName)" not in wallet_profiles
    or "TransportConfig.preferenceKeys(profile).forEach { editor.remove(it) }"
    not in wallet_profiles
    or "NodeFields.entries.forEach { editor.remove(nodePreferenceKey(it, profile)) }"
    not in wallet_profiles
):
    failures.append(
        "Profile removal must clear legacy walletKey and only the active profile's transport/node keys"
    )

handler = (JAVA / "services/AnonWalletHandler.kt").read_text(encoding="utf-8")
if (
    "internal suspend fun saveTransportConfig" not in handler
    or "walletHandler.saveTransportConfig(config, profile, wallet, reapply = true)"
    not in network_settings
    or "transportController.config.value.sameRoute(transport)" not in handler
):
    failures.append("Transport and LWS preference writes must be serialized and revalidated")

node_setup = (JAVA / "ui/onboard/NodeSetup.kt").read_text(encoding="utf-8")
node_settings = (JAVA / "ui/home/settings/NodeSettings.kt").read_text(encoding="utf-8")
if (
    "NodeAddressParser.parse(enteredHost)" not in node_setup
    or "NodeAddressParser.parse(rpcUrl)" not in node_settings
    or "editor.apply()" in node_setup
    or "prefs.commitEdit" not in node_setup
    or "withContext(Dispatchers.IO)" not in node_setup
    or "nodesRepository.addItem(node)" not in node_setup
):
    failures.append(
        "Node setup and settings must share strict address/port parsing and durable commits"
    )
if (
    "NodeSelectionPolicy.compatibleNodes(" not in network_settings
    or "NodeSelectionPolicy.compatibleNodes(" not in node_settings
    or "network_proxy_external_hint" not in network_settings
    or "requestDraftReset()" not in network_settings
    or "policyError(node)" not in node_settings
):
    failures.append(
        "Network and node editors must share compatible-node filtering, explicit external-provider guidance and prevalidation"
    )
lws_settings = (JAVA / "ui/home/settings/LwsSettings.kt").read_text(encoding="utf-8")
if (
    "transportController.config" not in lws_settings
    or "TransportConfig.load(prefs)" in lws_settings
    or "NonCancellable" not in lws_settings
):
    failures.append(
        "LWS editor must use the controller transport state and non-cancelled persistence"
    )
main_activity = (JAVA / "ui/MainActivity.kt").read_text(encoding="utf-8")
if any(token in main_activity for token in ("enableTor", "TransportConfig", "torService.start")):
    failures.append("Pre-unlock UI must not derive or start transport behavior")
node_policy = (JAVA / "network/NodeSelectionPolicy.kt").read_text(encoding="utf-8")
node_model = (JAVA / "model/node/Node.kt").read_text(encoding="utf-8")
transport_models = (JAVA / "network/TransportModels.kt").read_text(encoding="utf-8")
if (
    "fun clearnetTlsRequired(" not in node_policy
    or "val autoSelectNode: Boolean = false" not in transport_models
    or "val preferTrustedNode: Boolean = false" not in transport_models
    or "var trusted = false" not in node_model
    or "fun sameRoute(other: TransportConfig): Boolean" not in transport_models
    or "PREFS_DECOY_TRANSPORT_MODE" not in transport_models
    or "isValidLoopbackSocksEndpoint(" not in transport_models
):
    failures.append(
        "Clearnet TLS, route identity, profile transport isolation and conservative node defaults must remain enforced"
    )
tor_service = (JAVA / "services/TorService.kt").read_text(encoding="utf-8")
if (
    "isValidLoopbackSocksEndpoint(it.address.value, it.port.value)" not in tor_service
    or "STOP_CONFIRM_TIMEOUT_MS" not in tor_service
    or "stopWaiters" not in tor_service
    or "fun restart()" in tor_service
    or "restartDaemonAsync" in tor_service
):
    failures.append("Embedded Tor must validate loopback endpoints and confirm stop before cleanup")
transport_controller = (JAVA / "network/TransportController.kt").read_text(encoding="utf-8")
if (
    "fun selectProfile(profile: WalletProfile)" not in transport_controller
    or "ensureVpnMonitoring()" not in transport_controller
    or "releaseFailedProvider(" not in transport_controller
    or "TransportFailure.I2P_APP_MISSING" not in transport_controller
):
    failures.append(
        "Transport profile selection, VPN retry and failed-provider cleanup must remain wired"
    )
wallet_state_source = (JAVA / "services/WalletState.kt").read_text(encoding="utf-8")
if "offline || !isTransportApplied(wallet)" not in wallet_state_source:
    failures.append("Background sync must fail closed when no transport is applied")
backup_policy = (JAVA / "util/backup/BackupNodePolicy.kt").read_text(encoding="utf-8")
backup_helper_source = (JAVA / "util/backup/BackupHelper.kt").read_text(encoding="utf-8")
if (
    "NodeSelectionPolicy.validHost(unbracketed)" not in backup_policy
    or "if (recordNetwork != null && recordNetwork != network) return null"
    not in backup_helper_source
    or "recordNetwork = node.networkType" not in backup_helper_source
    or "trusted = false" not in backup_helper_source
    or "restoredLegacyNodeCandidate(" not in backup_helper_source
    or "WalletProfileStore.resetEndpointConsent(walletPrefs, WalletProfile.MAIN, keepOnboardingNode = false)"
    not in backup_helper_source
    or "NodeSelectionPolicy.accepts(transportController.config.value, it, expectedNetworkType)"
    in backup_helper_source
    or "nodePreferenceKey(NodeFields.RPC_HOST, WalletProfile.MAIN)" in backup_helper_source
):
    failures.append(
        "Restored nodes must stay optional untrusted candidates without network mismatch or active endpoints"
    )
if (
    "nodePreferenceKey(NodeFields.RPC_HOST, profile)" not in handler
    or "nodePreferenceKey(NodeFields.NODE_TLS, profile)" not in network_settings
    or "nodePreferenceKey(NodeFields.NODE_TLS, profile)" not in node_settings
):
    failures.append("Active node preferences must be profile-scoped in handler and editors")


def strip_kotlin_comments(source: str) -> str:
    """Remove comments while preserving strings so marker checks cannot be forged."""
    out = []
    index = 0
    length = len(source)
    while index < length:
        if source.startswith("//", index):
            end = source.find("\n", index)
            index = length if end == -1 else end
        elif source.startswith("/*", index):
            end = source.find("*/", index + 2)
            block = source[index : length if end == -1 else end + 2]
            out.append("\n" * block.count("\n"))
            index = length if end == -1 else end + 2
        elif source.startswith('"""', index):
            end = source.find('"""', index + 3)
            stop = length if end == -1 else end + 3
            out.append(source[index:stop])
            index = stop
        elif source[index] in "\"'":
            quote = source[index]
            out.append(source[index])
            index += 1
            while index < length:
                char = source[index]
                out.append(char)
                index += 1
                if char == "\\" and index < length:
                    out.append(source[index])
                    index += 1
                elif char == quote:
                    break
        else:
            out.append(source[index])
            index += 1
    return "".join(out)


manifest = ET.parse(ROOT / "app/src/main/AndroidManifest.xml").getroot()
android = "{http://schemas.android.com/apk/res/android}"
app = manifest.find("application")
queries = manifest.find("queries")
expected_i2p_packages = {
    "net.i2p.android",
    "net.i2p.android.donate",
    "net.i2p.android.router",
}
actual_queries = (
    {element.get(android + "name") for element in queries.findall("package")}
    if queries is not None
    else set()
)
if (
    actual_queries != expected_i2p_packages
    or len(list(queries)) != len(expected_i2p_packages)
    or any(
        f'"{package}"' not in (JAVA / "network/TransportController.kt").read_text(encoding="utf-8")
        for package in expected_i2p_packages
    )
):
    failures.append(
        "Manifest package visibility must match the reviewed I2P Java package allowlist"
    )
expected_permissions = {
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.HIDE_OVERLAY_WINDOWS",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
    "android.permission.CAMERA",
}
permission_elements = manifest.findall("uses-permission")
actual_permissions = {element.get(android + "name") for element in permission_elements}
if (
    actual_permissions != expected_permissions
    or len(permission_elements) != len(expected_permissions)
    or manifest.findall("uses-permission-sdk-23")
):
    failures.append("Android manifest permission allowlist changed")
features = manifest.findall("uses-feature")
if (
    len(features) != 1
    or features[0].get(android + "name") != "android.hardware.camera"
    or features[0].get(android + "required") != "false"
):
    failures.append("Camera hardware must remain optional")
if app is None or app.get(android + "allowBackup") != "false":
    failures.append("Android automatic backup must remain disabled")
if app is None or app.get(android + "usesCleartextTraffic") != "false":
    failures.append("Android framework cleartext traffic must stay denied")
if app is not None and (
    app.get(android + "fullBackupContent") != "@xml/backup_rules"
    or app.get(android + "dataExtractionRules") != "@xml/data_extraction_rules"
):
    failures.append("Android backup exclusion files must stay wired to the application")
main_activity = ".ui.MainActivity"
for tag in ("activity", "activity-alias", "service", "provider", "receiver"):
    for component in app.findall(tag) if app is not None else []:
        name = component.get(android + "name")
        exported = component.get(android + "exported")
        if tag == "activity" and name == main_activity:
            filters = component.findall("intent-filter")
            actions = [
                action.get(android + "name")
                for intent_filter in filters
                for action in intent_filter.findall("action")
            ]
            categories = [
                category.get(android + "name")
                for intent_filter in filters
                for category in intent_filter.findall("category")
            ]
            data = [
                element for intent_filter in filters for element in intent_filter.findall("data")
            ]
            if (
                exported != "true"
                or len(filters) != 1
                or actions != ["android.intent.action.MAIN"]
                or categories != ["android.intent.category.LAUNCHER"]
                or data
            ):
                failures.append("MainActivity must be the only launcher entry with no deep links")
            continue
        if exported != "false":
            failures.append(f"Android component must not be exported: {tag} {name}")
        if component.findall("intent-filter") or component.findall("data"):
            failures.append(f"Non-launcher component must have no intent filters: {tag} {name}")

backup_root = ET.parse(ROOT / "app/src/main/res/xml/backup_rules.xml").getroot()
backup_domains = {"root", "file", "database", "sharedpref", "external"}
backup_excludes = {
    (element.get("domain"), element.get("path")) for element in backup_root.findall("exclude")
}
if (
    backup_root.tag != "full-backup-content"
    or backup_root.findall("include")
    or backup_excludes != {(domain, ".") for domain in backup_domains}
    or len(backup_root.findall("exclude")) != len(backup_domains)
):
    failures.append("Legacy full-backup-content must exclude every app data domain")

data_rules_root = ET.parse(ROOT / "app/src/main/res/xml/data_extraction_rules.xml").getroot()
for section_name in ("cloud-backup", "device-transfer"):
    section = data_rules_root.find(section_name)
    if section is None:
        failures.append(f"Android data extraction rules missing {section_name}")
        continue
    excludes = {
        (element.get("domain"), element.get("path")) for element in section.findall("exclude")
    }
    if (
        section.findall("include")
        or excludes != {(domain, ".") for domain in backup_domains}
        or len(section.findall("exclude")) != len(backup_domains)
    ):
        failures.append(f"Android {section_name} must exclude every app data domain")

file_paths_root = ET.parse(ROOT / "app/src/main/res/xml/file_paths.xml").getroot()
expected_file_paths = {
    ("cache-path", "logs", "logs/"),
}
actual_file_paths = {
    (element.tag.split("}", 1)[-1], element.get("name"), element.get("path"))
    for element in file_paths_root
}
if actual_file_paths != expected_file_paths or len(list(file_paths_root)) != len(
    expected_file_paths
):
    failures.append("FileProvider must expose only the diagnostic logs cache directory")

main_activity_source = strip_kotlin_comments(
    (JAVA / "ui/MainActivity.kt").read_text(encoding="utf-8")
)
secure_flag = r"(?:android\.view\.)?WindowManager\.LayoutParams\.FLAG_SECURE"
if not re.search(
    rf"window\.setFlags\(\s*{secure_flag}\s*,\s*{secure_flag}\s*,?\s*\)",
    main_activity_source,
) or re.search(r"clearFlags\([^)]*FLAG_SECURE", main_activity_source):
    failures.append("MainActivity must keep FLAG_SECURE set for every window")
if (
    "window.setHideOverlayWindows(true)" not in main_activity_source
    or "touchGuard.onEvent(event.actionMasked, event.flags)" not in main_activity_source
    or "cancel.action = MotionEvent.ACTION_CANCEL" not in main_activity_source
):
    failures.append("MainActivity must hide overlays where supported and cancel obscured touches")
if (
    "clearAndSetSemantics" not in main_activity_source
    or "PointerEventPass.Final" not in main_activity_source
):
    failures.append("The lock overlay must block pointer and accessibility traversal")
lock_screen = strip_kotlin_comments((JAVA / "ui/home/LockScreen.kt").read_text(encoding="utf-8"))
if "BackHandler(enabled = mode == LockScreenMode.LOCK_SCREEN)" not in lock_screen:
    failures.append("The full-screen lock overlay must consume system Back")
restore_preview = (JAVA / "ui/onboard/restore/RestorePreview.kt").read_text(encoding="utf-8")
if (
    "dismissOnClickOutside = false" not in restore_preview
    or "if (busy) return" not in restore_preview
):
    failures.append("Restore extraction must block duplicate and outside-dismiss submissions")

# Additional stability invariants from the lifecycle and recovery audit.
onboard_vm = (JAVA / "ui/onboard/OnboardViewModel.kt").read_text(encoding="utf-8")
if (
    "Wallet.isAddressValid(payload.primaryAddress, AnonConfig.getNetworkType().value)"
    in onboard_vm.split("withContext(Dispatchers.IO)", 1)[0]
):
    failures.append("View-only key validation must run off the main thread inside IO dispatch")
decoy_source = (JAVA / "ui/home/settings/DecoySettings.kt").read_text(encoding="utf-8")
if (
    "onBackPressed = {\n                seed = null" in decoy_source
    or "onBackPressed = {\n                configured = true" in decoy_source
):
    failures.append("Decoy seed Back must not act as seed confirmation")
if "val manager = WalletManager.instance ?: return@launch" in decoy_source:
    failures.append("Decoy creation must complete its callback when WalletManager is unavailable")
backup_source = (JAVA / "util/backup/BackupHelper.kt").read_text(encoding="utf-8")
if "Restore wrapped-secret cleanup failed" not in backup_source:
    failures.append(
        "Restore rollback must remove the newly wrapped secret after restoring the file"
    )
keystore_source = (JAVA / "util/KeyStoreHelper.kt").read_text(encoding="utf-8")
if "ciphertext.fill(0)" not in keystore_source:
    failures.append("Wrapped wallet secret ciphertext must be wiped after write")
export_backup = (JAVA / "ui/home/settings/ExportBackUp.kt").read_text(encoding="utf-8")
save_pos = export_backup.find(
    "Files.newInputStream(backup.file.toPath(), LinkOption.NOFOLLOW_LINKS).use"
)
output_pos = export_backup.find("openOutputStream(uri)")
if (
    save_pos == -1
    or output_pos == -1
    or save_pos > output_pos
    or "providerOpened = true" not in export_backup
    or "R.string.backup_partial_save" not in export_backup
):
    failures.append(
        "Backup export must open the validated source before truncating the destination"
    )
# Performance guard: composition bodies must not allocate a new LiveData on each
# recomposition; ViewModel-owned LiveData or collectAsState on flows is required.
for source in (JAVA / "ui").rglob("*.kt"):
    content = source.read_text(encoding="utf-8")
    if ".asLiveData().observeAsState(" in content:
        failures.append(
            f"Composable-created LiveData on every recomposition: {source.relative_to(ROOT)}"
        )

# Lifecycle and crash-consistency boundaries introduced for stability.
wallet_state_stability = (JAVA / "services/WalletState.kt").read_text(encoding="utf-8")
if (
    "suspend fun refresh()" not in wallet_state_stability
    or "suspend fun resyncBlockchain()" not in wallet_state_stability
    or "walletNetworkMutex.withLock" not in wallet_state_stability
    or "synchronized(this)" not in wallet_state_stability
    or "runCatching {\n                            wallet.pauseRefresh()" in wallet_state_stability
):
    failures.append("WalletState refresh/lock transitions must share serialization and fail closed")
home_source = (JAVA / "ui/home/Home.kt").read_text(encoding="utf-8")
home_dispose = re.search(
    r"DisposableEffect\s*\([^)]*\)\s*\{(.*?)\n\s*\}",
    home_source,
    re.DOTALL,
)
if (
    "onDispose { ProcessRoutePayloads.clearWalletPayloads() }" in home_source
    or (home_dispose is not None and "ProcessRoutePayloads." in home_dispose.group(1))
    or "ProcessRoutePayloads.removeSend(token)" not in home_source
    or "ProcessRoutePayloads.removeReview(token)" not in home_source
    or "ProcessRoutePayloads.removeTransactionDetail(token)" not in home_source
    or "ProcessRoutePayloads.removeSubaddress(token)" not in home_source
):
    failures.append(
        "Home navigation must discard route drafts on explicit exit, not composition disposal"
    )
secure_wipe = (JAVA / "ui/home/settings/SecureWipe.kt").read_text(encoding="utf-8")
handler_source = (JAVA / "services/AnonWalletHandler.kt").read_text(encoding="utf-8")
if (
    "activity: MainActivity" in secure_wipe
    or "private var activeWipe: Deferred<WipeResult>?" not in secure_wipe
    or "walletState.resetSession(WalletProfile.MAIN)" not in handler_source
    or "Intent(context, AnonNeroService::class.java)" not in secure_wipe
):
    failures.append(
        "Wipe must not retain an Activity and must reset session state after profile removal"
    )
clipboard_source = (JAVA / "util/PrivacySettings.kt").read_text(encoding="utf-8")
if "if (!manager.hasPrimaryClip()) return" not in clipboard_source:
    failures.append("SecureClipboard must not discard its marker on denied clipboard access")
restore_preview = (JAVA / "ui/onboard/restore/RestorePreview.kt").read_text(encoding="utf-8")
if "BackHandler(enabled = busy || loading) { }" not in restore_preview:
    failures.append("Restore preview must consume Back while extraction or restore is active")
key_store_helper = (JAVA / "util/KeyStoreHelper.kt").read_text(encoding="utf-8")
remove_start = key_store_helper.index("private fun removeSecretReferenceAndKey(")
remove_body = key_store_helper[remove_start:]
if remove_body.index("if (!referenceRemoved)") > remove_body.index(
    "keyStore.deleteEntry(alias)"
) or (
    "throw GeneralSecurityException(referenceError)"
    not in remove_body[: remove_body.index("keyStore.deleteEntry(alias)")]
):
    failures.append(
        "Keystore secret reference cleanup must not delete the key after reference failure"
    )
main_activity_source = (JAVA / "ui/MainActivity.kt").read_text(encoding="utf-8")
if (
    "setKeepOnScreenCondition { walletExist == null }" not in main_activity_source
    or "savedInstanceState.takeIf { lastNonConfigurationInstance != null }"
    not in main_activity_source
    or "val hasWallet = walletExist ?: return@setContent" not in main_activity_source
    or main_activity_source.index("val hasWallet =") > main_activity_source.index("NavHost(")
    or "Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&" not in main_activity_source
    or "walletHandler.scope.launch(Dispatchers.IO) {" not in main_activity_source
):
    failures.append(
        "MainActivity startup, notification permission gate and unlock scope must be lifecycle-safe"
    )
send_source = (JAVA / "ui/home/Send.kt").read_text(encoding="utf-8")
pay_many = (JAVA / "ui/home/PayToMany.kt").read_text(encoding="utf-8")
if (
    "pendingForCleanup = pendingTx" not in send_source
    or "disposePending()" not in send_source
    or "SendInput.from(request)" not in send_source
    or "pendingForCleanup = pending" not in pay_many
    or "disposePending()" not in pay_many
    or pay_many.index("try {\n                walletState.walletNetworkMutex.withLock")
    > pay_many.index("walletState.walletNetworkMutex.withLock")
):
    failures.append(
        "Send/PayToMany construction must dispose failed drafts, clear stale amounts and reset busy state"
    )
node_settings_source = (JAVA / "ui/home/settings/NodeSettings.kt").read_text(encoding="utf-8")
if "expanded = menu && !locked" not in node_settings_source:
    failures.append("Node list menus must close on lock")

# UI/UX, accessibility and navigation stabilization checks.
theme_source = (JAVA / "ui/theme/Theme.kt").read_text(encoding="utf-8")
if "surfaceContainerHigh" not in theme_source or "onSurfaceVariant" not in theme_source:
    failures.append("Theme must define neutral Material surface/outline tokens for light and dark")
onboarding_graph = (JAVA / "ui/onboard/graph/OnboardingGraph.kt").read_text(encoding="utf-8")
if (
    "navController.navigate(HomeScreenRoute())" not in onboarding_graph
    or "navigate(Home)" in onboarding_graph
):
    failures.append("Onboarding completion must navigate directly to HomeScreenRoute")
error_dialog_call = onboarding_graph.split("OnboardErrorDialog(", 1)[1].split("PinSetup(", 1)[0]
if "popBackStack()" in error_dialog_call:
    failures.append("Onboarding error dialog close/logs must not pop the PIN screen")
transactions_source = (JAVA / "ui/home/Transactions.kt").read_text(encoding="utf-8")
if "modifier.nestedScroll(scrollBehavior.nestedScrollConnection)" not in transactions_source:
    failures.append("Transactions screen must apply the shared scaffold modifier/padding")
bottom_nav = (JAVA / "ui/components/BottomNavigation.kt").read_text(encoding="utf-8")
if "label = {" not in bottom_nav or "TextOverflow.Ellipsis" not in bottom_nav:
    failures.append("Bottom navigation must show localized, ellipsized labels")
dialog_source = (JAVA / "ui/components/CenteredAlertDialog.kt").read_text(encoding="utf-8")
if "imePadding()" not in dialog_source or "verticalScroll" not in dialog_source:
    failures.append("Centered dialogs must handle IME and bounded scrolling")
pin_setup_source = (JAVA / "ui/onboard/PinSetup.kt").read_text(encoding="utf-8")
lock_source = (JAVA / "ui/home/LockScreen.kt").read_text(encoding="utf-8")
pin_pad_source = (JAVA / "ui/onboard/PinPad.kt").read_text(encoding="utf-8")
if (
    "PinPad(" not in pin_setup_source
    or "PinPad(" not in lock_source
    or "R.string.a11y_clear_pin" not in pin_pad_source
    or "R.string.a11y_backspace" not in pin_pad_source
    or "liveRegion = LiveRegionMode.Assertive" not in pin_pad_source
    or "R.string.pins_do_not_match" not in pin_setup_source
    or "R.string.incorrect_pin" not in lock_source
):
    failures.append(
        "PIN screens must announce errors and distinguish backspace from long-press clear"
    )
wipe_source = (JAVA / "ui/home/settings/SecureWipe.kt").read_text(encoding="utf-8")
if "dialogSuspendedByLock" not in wipe_source or "R.string.back" not in wipe_source:
    failures.append("Secure wipe must restore its prompt after lock or offer a failure exit")
send_source = (JAVA / "ui/home/Send.kt").read_text(encoding="utf-8")
if (
    "amountErrorRes" not in send_source
    or "FilterChip(" not in send_source
    or "enabled = !preparingTx" not in send_source
):
    failures.append(
        "Send must expose amount errors, an explicit sweep control and a guarded back action"
    )
receive_source = (JAVA / "ui/home/Receive.kt").read_text(encoding="utf-8")
detail_source = (JAVA / "ui/home/TransactionDetail.kt").read_text(encoding="utf-8")
if (
    "loadFailed" not in receive_source
    or "R.string.retry" not in receive_source
    or "R.string.no_transactions" not in transactions_source
    or ("dd/MM/yyyy" not in detail_source and "formatTransactionDateTime" not in detail_source)
    or "R.string.transaction_details" not in detail_source
):
    failures.append("Screens must expose loading/error/empty states with corrected dates")
# Sensitive modal sheets must opt into FLAG_SECURE explicitly.
for sheet_file in (
    "ui/home/spend/qr/SpendQRExchange.kt",
    "ui/home/spend/qr/QRScanner.kt",
    "ui/home/addresses/SubAddressDetailsScreen.kt",
    "ui/home/settings/SeedSettings.kt",
    "ui/home/Send.kt",
):
    content = (JAVA / sheet_file).read_text(encoding="utf-8")
    if "ModalBottomSheet(" in content and "securePolicy = SecureFlagPolicy.SecureOn" not in content:
        failures.append(f"Sensitive bottom sheet must set SecureOn: {sheet_file}")

# The LWS index cannot prove that a reservation has been confirmed by hash alone.
lws_patch = (ROOT / "external-libs/patches/0012-lws-outputs.patch").read_text(encoding="utf-8")
lws_reader = (ROOT / "external-libs/lws/lws_client.h").read_text(encoding="utf-8")
confirmation = lws_patch.partition("+      if (local != pending.end())")[2].partition(
    "+        pending.erase(local);"
)
if (
    not confirmation[1]
    or "inputs.size() != verified_inputs.size()" not in confirmation[0]
    or "verified_inputs.erase(key_input->k_image) != 1" not in confirmation[0]
    or "td.m_spent_height && td.m_spent_height != tx.height" not in lws_patch
    or "t.mempool ? !t.height" not in lws_reader
):
    failures.append("Bind LWS confirmations to the pending inputs and preserve confirmed spends")

qr_scanner_source = (JAVA / "ui/home/spend/qr/QRScanner.kt").read_text(encoding="utf-8")
if (
    "internal fun importAllowed(" not in qr_scanner_source
    or "if (!importAllowed(type, AnonConfig.viewOnly))" not in qr_scanner_source
    or "R.string.qr_role_mismatch" not in qr_scanner_source
):
    failures.append("QR imports must enforce the ANON/NERO exchange direction")
wallet_manager_source = (JAVA / "model/WalletManager.kt").read_text(encoding="utf-8")
native_source = (ROOT / "app/src/main/cpp/anonero.cpp").read_text(encoding="utf-8")
if (
    "internal fun allowsManagerRpc(" not in wallet_manager_source
    or "setDaemonAddressJ(address, allowsManagerRpc(node, lightWallet))"
    not in wallet_manager_source
    or "internal fun clearManagerRpcAuthorization()" not in wallet_manager_source
    or "jboolean authorize_manager_rpc" not in native_source
    or "authorize_manager_rpc == JNI_TRUE && plaintextHttp" not in native_source
    or 'addressValue.rfind("http://", 0) == 0' not in native_source
    or "WalletManager.instance?.clearManagerRpcAuthorization()" not in wallet_state_source
):
    failures.append("Manager RPC/DNS authorization must stay restricted and revocable")
if (
    "newerLockRequest()" not in wallet_state_source
    or "Concurrent lock request closed unlocked session" not in wallet_state_source
    or "WalletProfileStore.anyWalletExists(context.applicationContext, anonPrefs)"
    not in main_activity_source
    or "!persistedWallet && walletState.backgroundSync" not in main_activity_source
):
    failures.append("Lock transitions must preserve newer lock requests and configured wallets")
wallet_profiles_source = (JAVA / "util/WalletProfiles.kt").read_text(encoding="utf-8")
if (
    "val previousValues = keysToClear.filter(previous::containsKey).associateWith { previous[it] }"
    not in wallet_profiles_source
    or "if (cleared) return" not in wallet_profiles_source
    or 'check(restored) { "Cannot reset wallet endpoint consent; endpoint rollback failed" }'
    not in wallet_profiles_source
):
    failures.append("Endpoint consent reset must restore previous values after a failed write")
restore_preview_source = (JAVA / "ui/onboard/restore/RestorePreview.kt").read_text(encoding="utf-8")
if (
    "internal fun pinBackClearsCredential(" not in restore_preview_source
    or "if (pinBackClearsCredential(payload.version))" not in restore_preview_source
):
    failures.append("Legacy backup passphrase must survive Back from PIN setup")
home_source = (JAVA / "ui/home/Home.kt").read_text(encoding="utf-8")
pay_to_many_nav = home_source.split("onPayToMany = {", 1)[-1].split("},", 1)[0]
if "ProcessRoutePayloads.removeSend(token)" not in pay_to_many_nav:
    failures.append("Leaving Send for Pay to Many must drop the Send route payload")

if failures:
    raise SystemExit("\n".join(failures))
print("Selected anonymity source boundaries passed (not dynamic or security proof)")
