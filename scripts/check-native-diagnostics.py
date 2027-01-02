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

"""Static guard against uncontrolled JNI diagnostics; does not execute wallet code.

This is a textual policy check, not a runtime logging or security proof.
"""

import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "app/src/main/cpp/anonero.cpp"
text = SOURCE.read_text(encoding="utf-8")
failures = []

# Inspect every applied patch addition even when the submodule is uninitialized.
# The allowlists contain only reviewed existing diagnostics; adding or editing a
# logged line requires an explicit security review.
patches = ROOT / "external-libs/patches"
patch_allowlists = {
    "0003-add-dummy-device-for-ledger.patch": {
        """MERROR("Device not found in registry: '" << device_descriptor << "'. Known devices: \\n");""",
        'MERROR("MONERO compiled with #if !(defined(HIDAPI_DUMMY) && !defined(HAVE_HIDAPI))");',
    },
    "0005-coin-control.patch": {
        'LOG_ERROR("Invalid output public key");',
        'LOG_ERROR("Output update failed");',
    },
}
for path in sorted(patches.glob("*.patch")):
    allowed = patch_allowlists.get(path.name, set())
    for number, line in enumerate(path.read_text().splitlines(), 1):
        if not line.startswith("+"):
            continue
        addition = line[1:].strip()
        if addition.startswith(("//", "/*")):
            continue
        if (
            re.search(
                r"\b(?:LOG_\w+|MERROR|MWARNING|__android_log_(?:print|vprint))\b"
                r"|\bfprintf\s*\(\s*stderr\b|\bstd::cerr\b|\bstd::cout\b",
                addition,
            )
            and addition not in allowed
        ):
            failures.append(f"{path.name}:{number}: unreviewed wallet diagnostic")

# Patch additions must not copy arbitrary native exception text into errors or logs.
for path in sorted(patches.glob("*.patch")):
    for number, line in enumerate(path.read_text().splitlines(), 1):
        if line.startswith("+") and ".what()" in line:
            failures.append(f"{path.name}:{number}: dynamic exception text in patch addition")

# Adapter diagnostics must be fixed literals. Upstream exception text can contain
# addresses, amounts, paths or key fragments; it is not a redaction boundary.
# Ignore comments and macro definitions when inspecting call sites. Scan across
# lines too, so formatting a dynamic call over multiple lines does not evade it.
code = re.sub(r"/\*.*?\*/|//[^\n]*", "", text, flags=re.DOTALL)
code = re.sub(r"^#define(?:[^\n]*\\\n)*[^\n]*", "", code, flags=re.MULTILINE)
for call in re.finditer(r"\bLOG([VDIWE])\s*\((.*?)\)\s*;", code, flags=re.DOTALL):
    if call[1] in "VDI":
        failures.append("Routine native lifecycle diagnostics are forbidden")
    if not re.fullmatch(r'\s*"(?:[^"\\]|\\.)*"\s*', call[2]):
        failures.append("Dynamic native diagnostic is forbidden")
if re.search(
    r"\b__android_log_(?:print|vprint)\b|\bfprintf\s*\(\s*stderr\b|\bstd::cerr\b|\bstd::cout\b",
    code,
):
    failures.append("Native diagnostics must use the reviewed logging macros")
if re.search(r"^#define\s+LOG[VDI]\b", text, flags=re.MULTILINE):
    failures.append("Native diagnostics must expose warning/error macros only")
for boundary in ("JNI_OnLoad(",):
    start = code.index(boundary)
    end = code.index("\n}\n", start)
    if "Monero::WalletManagerFactory::setLogLevel(-1);" not in code[start:end]:
        failures.append(f"{boundary}: native logging must initialize silently")
if re.search(
    r"Java_dev_uhden_model_WalletManager_(?:initLogger|setLogLevel|logDebug|logInfo|logWarning|logError)\b",
    code,
):
    failures.append("Native logging controls must not be exposed through JNI")

if re.search(r"\b\w+\s*\.\s*what\s*\(", code):
    failures.append("JNI adapter must not disclose uncontrolled exception text")

for operation in (
    "importKeyImages",
    "importApprovedKeyImagesJ",
    "importOutputs",
    "submitTransaction",
    "signAndExportJ",
):
    start = code.index(f"Java_dev_uhden_model_Wallet_{operation}(")
    end = code.index("\n}\n", start)
    if "errorString()" in code[start:end]:
        failures.append(f"{operation}: raw wallet2 error crosses the operation result boundary")

start = code.index("static jstring importKeyImagesFromFile(")
import_body = code[start : code.index("\n}\n", start)]
start = code.index("Java_dev_uhden_model_Wallet_setTrustedDaemon(")
trust_setter = code[start : code.index("\n}\n", start)]
trust_writes = re.findall(r"->setTrustedDaemon\s*\(([^)]*)\)", code)
if (
    "errorString()" in import_body
    or "isImportKeyImagesLocked.compare_exchange_strong" not in import_body
    or "ScopedAtomicFlagReset resetImportLock" not in import_body
    or "wallet->trustedDaemon()" not in import_body
    or "wallet->importApprovedKeyImages(inputFile.get(), endpoint.get())" not in import_body
    or "return importKeyImagesFromFile(env, instance, filename, nullptr);" not in code
    or "return importKeyImagesFromFile(env, instance, filename, approvedDaemon);" not in code
    or "arg != JNI_FALSE" not in trust_setter
    or "wallet->setTrustedDaemon(false)" not in trust_setter
    or any(argument.strip() != "false" for argument in trust_writes)
):
    failures.append("Key image import must preserve untrusted state and atomic failure handling")

# Snapshot conversion must fail atomically. Clearing a JVM error or skipping a
# failed record makes a partial output/history list look successful to Kotlin.
for function in (
    "newWalletStatusInstance",
    "newCoinsInfo",
    "coins_cpp2java",
    "newTransferInstance",
    "newTransferList",
    "newTransactionInfo",
    "cpp2java",
):
    start = code.index(f"jobject {function}(")
    end = code.index("\n}\n", start)
    body = code[start:end]
    if "ExceptionClear" in body or re.search(r"\bcontinue\s*;", body):
        failures.append(f"{function}: snapshot conversion must preserve errors and all records")
for model in ("Coins", "TransactionHistory"):
    start = code.index(f"Java_dev_uhden_model_{model}_refreshJ(")
    end = code.index("\n}\n", start)
    body = code[start:end]
    if "catch (...)" not in body or "throwSnapshotFailure(env)" not in body:
        failures.append(
            f"{model}: refresh must contain native exceptions and reject null snapshots"
        )

# Collections can allocate before wallet2 itself is reached. Review the
# complete export boundary, not just the wallet2 call.
for operation in (
    "createTransactionJ",
    "createTransactionMultDestJ",
    "estimateTransactionFeeJ",
    "createSweepTransaction",
    "signMessageJ",
    "verifySignedMessageJ",
):
    start = code.index(f"Java_dev_uhden_model_Wallet_{operation}(")
    end = code.index("\n}\n", start)
    body = code[start:end]
    preamble, _, implementation = body.partition("try {")
    if "java2cpp_" in preamble or "catch (...)" not in implementation:
        failures.append(f"{operation}: JNI input conversion must stay inside the native catch")

for converter in ("java2cpp_long", "java2cpp_bytes", "java2cpp_string_array", "java2cpp_set"):
    start = code.index(f"{converter}(")
    end = code.index("\n}\n", start)
    body = code[start:end]
    if "ExceptionClear" in body:
        failures.append(f"{converter}: preserve pending JNI input errors")
    if converter == "java2cpp_set" and "IsInstanceOf(element.get()," not in body:
        failures.append("java2cpp_set: check runtime element type before casting to jstring")
    if converter == "java2cpp_string_array" and (
        "java/lang/String" not in body or "IsInstanceOf(element_ref.get()," not in body
    ):
        failures.append(
            "java2cpp_string_array: check runtime element type before casting to jstring"
        )

# A failed Java string acquisition can leave a pending OOM. Further string
# acquisitions and fallback allocations are invalid until the JVM handles it.
utf_helper = code.split("class ScopedUtfChars", 1)[1].split("};", 1)[0]
if not re.search(
    r"env->ExceptionCheck\(\)\s*\?\s*nullptr\s*:\s*env->GetStringUTFChars\(",
    utf_helper,
):
    failures.append("ScopedUtfChars: guard chained acquisitions against pending JVM errors")
if len(re.findall(r"->GetStringUTFChars\s*\(", code)) != 1:
    failures.append("GetStringUTFChars: use ScopedUtfChars for string acquisition")
if re.search(
    r"if\s*\([^;{}]*\.get\(\)\s*==\s*nullptr[^;{}]*?\)\s*\{?\s*"
    r"return\s+env->NewStringUTF\(",
    code,
):
    failures.append("UTF acquisition failure must preserve the JVM error before returning text")

# These Boolean exports gate transport setup and the lock screen. Both argument
# conversion and wallet2 failures must stay inside the export's catch boundary.
for owner, operation, call in (
    ("WalletManager", "verifyWalletPassword", "->verifyWalletPassword("),
    ("WalletManager", "configureSessionJ", "->setupBackgroundSync("),
    ("Wallet", "setUserNote", "->setUserNote("),
    ("Wallet", "setPassword", "->setPassword("),
    ("Wallet", "store", "->store("),
    ("WalletManager", "setProxyJ", "->setProxy("),
    ("Wallet", "setProxyJ", "->setProxy("),
    ("Wallet", "initJ", "->init("),
    ("Wallet", "setTrustedDaemon", "->setTrustedDaemon("),
    ("Wallet", "lightWalletLogin", "->lightWalletLogin("),
    ("Wallet", "hasUnknownKeyImagesJ", "wallet->hasUnknownKeyImages("),
    ("Wallet", "startBackgroundSync", "->startBackgroundSync("),
    ("Wallet", "stopBackgroundSync", "->stopBackgroundSync("),
):
    start = code.index(f"Java_dev_uhden_model_{owner}_{operation}(")
    end = code.index("\n}\n", start)
    before_try, _, implementation = code[start:end].partition("try {")
    native_call, _, fallback = implementation.partition("catch (...)")
    if (
        call in before_try
        or "std::string(" in before_try
        or call not in native_call
        or "return JNI_FALSE;" not in fallback
    ):
        failures.append(f"{owner}.{operation}: native call must fail closed inside a catch")
    if operation == "initJ" and "upper_transaction_size_limit < 0" not in before_try:
        failures.append("Wallet.initJ: check size limit before converting to unsigned")

# Refresh controls, status reads and OpenAlias resolution call wallet2 through
# a wallet handle or the process manager. Preserve handle/argument guards,
# contain native exceptions and return a fail-closed sentinel.
for owner, operation, call, sentinel in (
    ("Wallet", "setOffline", "wallet->setOffline(", None),
    ("Wallet", "startRefresh", "wallet->startRefresh(", None),
    ("Wallet", "pauseRefresh", "wallet->pauseRefresh(", None),
    ("Wallet", "refresh", "wallet->refresh(", "return JNI_FALSE;"),
    ("Wallet", "refreshAsync", "wallet->refreshAsync(", None),
    ("Wallet", "rescanBlockchainAsyncJ", "wallet->rescanBlockchainAsync(", None),
    ("Wallet", "getBlockChainHeight", "wallet->blockChainHeight(", "return 0;"),
    (
        "Wallet",
        "getApproximateBlockChainHeight",
        "wallet->approximateBlockChainHeight(",
        "return 0;",
    ),
    (
        "Wallet",
        "getDaemonBlockChainHeight",
        "wallet->daemonBlockChainHeight(",
        "return 0;",
    ),
    (
        "Wallet",
        "getDaemonBlockChainTargetHeight",
        "wallet->daemonBlockChainTargetHeight(",
        "return 0;",
    ),
    ("WalletManager", "getDaemonVersion", "manager->connected(", "return 0;"),
    ("WalletManager", "getBlockchainHeight", "manager->blockchainHeight(", "return 0;"),
    (
        "WalletManager",
        "getBlockchainTargetHeight",
        "manager->blockchainTargetHeight(",
        "return 0;",
    ),
    ("WalletManager", "getNetworkDifficulty", "manager->networkDifficulty(", "return 0;"),
    ("WalletManager", "getMiningHashRate", "manager->miningHashRate(", "return 0.0;"),
    ("WalletManager", "getBlockTarget", "manager->blockTarget(", "return 0;"),
    ("WalletManager", "isMining", "manager->isMining(", "return JNI_FALSE;"),
    ("WalletManager", "startMining", "manager->startMining(", "return JNI_FALSE;"),
    ("WalletManager", "stopMining", "manager->stopMining(", "return JNI_FALSE;"),
    (
        "WalletManager",
        "resolveOpenAlias",
        "manager->resolveOpenAlias(",
        'return env->NewStringUTF("");',
    ),
    ("WalletManager", "setProxyJ", "manager->setProxy(", "return JNI_FALSE;"),
):
    start = code.index(f"Java_dev_uhden_model_{owner}_{operation}(")
    body = code[start : code.index("\n}\n", start)]
    before_try, try_sep, after_try = body.partition("try {")
    implementation, catch_sep, failure = after_try.partition("catch (...)")
    fixed_log = re.search(r'LOGE\s*\(\s*"(?:[^"\\]|\\.)*"\s*\)\s*;', failure)
    if (
        not try_sep
        or not catch_sep
        or call in before_try
        or call not in implementation
        or call in failure
    ):
        failures.append(f"{owner}.{operation}: native call must stay inside a catch")
    elif not fixed_log:
        failures.append(f"{owner}.{operation}: native catch must emit a fixed diagnostic")
    elif sentinel is None and (
        "throwWalletOperationFailure(env," not in before_try
        or "throwWalletOperationFailure(env," not in failure
    ):
        failures.append(f"{owner}.{operation}: unavailable controls must raise a fixed error")
    elif sentinel is None and re.search(r"\breturn\s+[^;]+;", failure):
        failures.append(f"{owner}.{operation}: void catch must not return a value")
    elif sentinel is not None and sentinel not in failure:
        failures.append(f"{owner}.{operation}: native catch must fail closed")

    if owner == "Wallet":
        handle_return = (
            r"if\s*\(\s*wallet\s*==\s*nullptr\s*\)\s*\{\s*"
            r'throwWalletOperationFailure\(env, "[^"]+"\);\s*return\s*;'
            if sentinel is None
            else r"if\s*\(\s*wallet\s*==\s*nullptr\s*\)\s*(?:\{\s*)?"
            + re.escape(sentinel).replace(r"\ ", r"\s+")
        )
        if not re.search(handle_return, before_try):
            failures.append(f"{owner}.{operation}: missing wallet handle null check")
    else:
        manager_guard = re.search(
            r"if\s*\(\s*manager\s*==\s*nullptr\s*\)\s*\{(?P<body>.*?)\}",
            implementation,
            flags=re.DOTALL,
        )
        if manager_guard is None:
            failures.append(f"{owner}.{operation}: missing manager null check")
        else:
            guard_body = manager_guard.group("body")
            if "LOGE(" not in guard_body or (sentinel is not None and sentinel not in guard_body):
                failures.append(f"{owner}.{operation}: manager null check must fail closed")
            if implementation.find(call) < manager_guard.end():
                failures.append(f"{owner}.{operation}: native call must follow manager null check")

# String-taking manager controls must validate Java input before borrowing it.
for operation, argument_sentinel in (
    ("startMining", "JNI_FALSE"),
    ("resolveOpenAlias", "nullptr"),
    ("setProxyJ", "JNI_FALSE"),
):
    start = code.index(f"Java_dev_uhden_model_WalletManager_{operation}(")
    body = code[start : code.index("\n}\n", start)]
    before_try = body.partition("try {")[0]
    if not re.search(
        rf"if\s*\(\s*address\s*==\s*nullptr\s*\)\s*return\s+{argument_sentinel}\s*;",
        before_try,
    ):
        failures.append(f"WalletManager.{operation}: validate null Java string")
    if "ScopedUtfChars addressChars(env, address);" not in before_try:
        failures.append(f"WalletManager.{operation}: acquire Java string with ScopedUtfChars")
    if not re.search(
        rf"if\s*\(\s*addressChars\.get\(\)\s*==\s*nullptr\s*\)\s*"
        rf"return\s+{argument_sentinel}\s*;",
        before_try,
    ):
        failures.append(f"WalletManager.{operation}: preserve UTF acquisition sentinel")

# Errors on these paths cannot be represented by an empty address or a full wallet.
for owner, operation, call in (
    ("WalletManager", "setDaemonAddressJ", "->setDaemonAddress("),
    ("Wallet", "isWatchOnly", "->watchOnly("),
):
    start = code.index(f"Java_dev_uhden_model_{owner}_{operation}(")
    body = code[start : code.index("\n}\n", start)]
    guarded, _, failure = body.partition("catch (...)")
    if call not in guarded.partition("try {")[2] or "throwWalletOperationFailure(" not in failure:
        failures.append(f"{owner}.{operation}: preserve native failure as a JVM exception")
if code.count("->setupBackgroundSync(") != 1:
    failures.append("Only the managed configuration step may set up background sync")

# Scalar status reads and the status/error snapshot may be consulted during
# recovery. A failed read must never grant access or report a ready wallet.
for owner, operation, call, fallback in (
    ("Wallet", "getStatusJ", "->status(", "Monero::Wallet::Status_Critical"),
    ("Wallet", "getConnectionStatusJ", "->connected(", "return 0;"),
    (
        "Wallet",
        "statusWithErrorString",
        "->statusWithErrorString(",
        "Monero::Wallet::Status_Critical",
    ),
    (
        "PendingTransaction",
        "getStatusJ",
        "->status(",
        "Monero::PendingTransaction::Status_Critical",
    ),
    (
        "UnsignedTransaction",
        "getStatusJ",
        "->status(",
        "Monero::UnsignedTransaction::Status_Critical",
    ),
    ("WalletManager", "queryWalletDeviceJ", "->queryWalletDevice(", "return -1;"),
):
    start = code.index(f"Java_dev_uhden_model_{owner}_{operation}(")
    end = code.index("\n}\n", start)
    before_try, _, implementation = code[start:end].partition("try {")
    native, _, failure = implementation.partition("catch (...)")
    if (
        call in before_try
        or "std::string" in before_try
        or call not in native
        or fallback not in failure
    ):
        failures.append(f"{owner}.{operation}: preserve a failing status on native exception")

# Seed and key exports also allocate before or during the wallet2 call. A
# native failure must become a fixed JVM error, not a mnemonic fallback.
for operation, calls in (
    ("getSeed", ("->getPolyseed(", "->seed(")),
    ("getLegacySeed", ("->seed(",)),
    ("isPolyseedSupported", ("->getPolyseed(",)),
    ("getSeedLanguage", ("->getSeedLanguage(",)),
    ("setSeedLanguage", ("->setSeedLanguage(",)),
    ("getSecretViewKey", ("->secretViewKey(",)),
    ("getSecretSpendKey", ("->secretSpendKey(",)),
):
    start = code.index(f"Java_dev_uhden_model_Wallet_{operation}(")
    end = code.index("\n}\n", start)
    preamble, _, implementation = code[start:end].partition("try {")
    native_calls, _, failure = implementation.partition("catch (...)")
    if (
        "std::string" in preamble
        or "ScopedUtfChars" in preamble
        or any(call not in native_calls or call in preamble or call in failure for call in calls)
        or "throwWalletSeedFailure(env);" not in failure
    ):
        failures.append(f"Wallet.{operation}: seed and key work must remain in the native catch")
    if operation == "getSeed" and not (
        "wallet->getPolyseed(seed.mutableValue(), passphrase.mutableValue())" in native_calls
        and "seed.mutableValue() = wallet->seed(offset.get());" in native_calls
        and re.search(
            r"if\s*\(\s*!wallet->getPolyseed\(seed\.mutableValue\(\), passphrase\.mutableValue\(\)\)\s*\)\s*\{",
            native_calls,
        )
    ):
        failures.append("Wallet.getSeed: legacy fallback requires a normal false Polyseed result")

# Transaction review reads wallet2 summaries and totals before publishing a
# signable or broadcastable model. Allocation failures must propagate as Java errors.
for owner, operations in (
    (
        "PendingTransaction",
        {
            "getErrorString": "errorString",
            "getAmount": "amount",
            "getDust": "dust",
            "getFee": "fee",
            "getFirstTxIdJ": "txid",
            "getTxCount": "txCount",
        },
    ),
    (
        "UnsignedTransaction",
        {
            "getErrorString": "errorString",
            "getAddress": "recipientAddress",
            "getAmount": "amount",
            "getFee": "fee",
            "getFirstTxIdJ": "paymentId",
            "getTxCount": "txCount",
            "confirmationMessageJ": "confirmationMessage",
        },
    ),
):
    for operation, method in operations.items():
        start = code.index(f"Java_dev_uhden_model_{owner}_{operation}(")
        end = code.index("\n}\n", start)
        preamble, _, implementation = code[start:end].partition("try {")
        native, _, failure = implementation.partition("catch (...)")
        call = f"->{method}("
        if (
            operation not in {"getErrorString", "getTxCount"}
            and not (owner == "PendingTransaction" and operation == "getFirstTxIdJ")
            and not re.search(
                r"if \(tx == nullptr\) \{\s*throwTransactionReviewFailure\(env\);", preamble
            )
        ):
            failures.append(f"{owner}.{operation}: missing handle cannot yield a review value")
        if (
            call in preamble
            or call not in native
            or "throwTransactionReviewFailure(env);" not in failure
        ):
            failures.append(
                f"{owner}.{operation}: review read must fail through the Java error path"
            )

# Signed jlong amounts must not wrap on the way out of wallet2. Count model
# constructor fields separately because a transaction snapshot includes its fee.
for signature, expected in (
    ("jobject newCoinsInfo(", 1),
    ("jobject newTransferInstance(", 1),
    ("jobject newTransactionInfo(", 2),
    *(
        (f"Java_dev_uhden_model_Wallet_{name}(", 1)
        for name in (
            "getBalance",
            "getBalanceAll",
            "getUnlockedBalance",
            "getUnlockedBalanceAll",
            "viewOnlyBalance",
            "viewOnlyBalanceFor",
            "estimateTransactionFeeJ",
        )
    ),
    *(
        (f"Java_dev_uhden_model_PendingTransaction_{name}(", 1)
        for name in ("getAmount", "getFee", "getDust")
    ),
    *((f"Java_dev_uhden_model_UnsignedTransaction_{name}(", 1) for name in ("getAmount", "getFee")),
):
    start = code.index(signature)
    if code[start : code.index("\n}\n", start)].count("checkedAtomicAmount(") != expected:
        failures.append(f"{signature}: check all monetary conversions to Kotlin Long")

# Invalid handles and native failures must not look like an empty wallet or a
# successful address edit. Counts also cross a size_t to signed Int boundary.
for name in (
    "getAddressJ",
    "getNumAccounts",
    "getNumSubaddresses",
    "getSubaddressLabel",
    "setSubaddressLabel",
    "addAccount",
    "addSubaddress",
):
    start = code.index(f"Java_dev_uhden_model_Wallet_{name}(")
    body = code[start : code.index("\n}\n", start)]
    if body.count("throwWalletOperationFailure(") < 2 or "catch (...)" not in body:
        failures.append(f"Wallet.{name}: require a Java failure for unavailable address operations")
    if name.startswith("getNum") and "std::numeric_limits<jint>::max()" not in body:
        failures.append(f"Wallet.{name}: native counts must fit Kotlin Int")
    if name == "addAccount" and "wallet->numSubaddressAccounts() != before + 1" not in body:
        failures.append("Wallet.addAccount: verify native account creation before storing")

sign_start = code.index("Java_dev_uhden_model_Wallet_signMessageJ(")
sign_body = code[sign_start : code.index("\n}\n", sign_start)]
if (
    "wallet->watchOnly()" not in sign_body
    or "addressBytes.empty()" not in sign_body
    or "wallet->signMessage(messageBytes, addressBytes)" not in sign_body
    or sign_body.count("wallet->signMessage(") != 1
):
    failures.append("Wallet.signMessageJ: require the reviewed account without a default fallback")

# Notes and transaction keys are nullable on failure in the Kotlin API.
for reader in ("getUserNote", "getTxKey"):
    start = code.index(f"Java_dev_uhden_model_Wallet_{reader}(")
    body = code[start : code.index("\n}\n", start)]
    guarded, _, failure = body.partition("catch (...)")
    if (
        f"wallet->{reader}(" not in guarded.partition("try {")[2]
        or "return nullptr;" not in failure
    ):
        failures.append(f"Wallet.{reader}: contain wallet2 exceptions and report unavailable data")

# wallet2 does not serialize listener pointer swaps against callback delivery.
listener_start = code.index("Java_dev_uhden_model_Wallet_setListenerJ(")
listener_end = code.index("\n}\n", listener_start)
listener_setup = code[listener_start:listener_end]
if (
    listener_setup.count("wallet->setListener(") != 1
    or "wallet->setListener(listener.get());" not in listener_setup
    or "delete installed" in listener_setup
    or "installed->replaceJavaListener(env, javaListener)" not in listener_setup
):
    failures.append("Wallet.setListenerJ: replace only the installed adapter's Java target")

close_start = code.index("Java_dev_uhden_model_WalletManager_closeJ(")
close_end = code.index("\n}\n", close_start)
lookups, _, close_result = code[close_start:close_end].partition("->closeWallet(")
if (
    'getHandleField(env, walletInstance, "listenerHandle")' not in lookups
    or "delete listener;" in lookups
    or close_result.count("return JNI_FALSE;") != 2
    or close_result.count("env->SetLongField(") != 2
    or "catch (...)" not in close_result
    or close_result.find("env->SetLongField(") < close_result.find("catch (...)")
    or close_result.find("delete listener;") < close_result.find("env->SetLongField(")
):
    failures.append(
        "WalletManager.closeJ: clear fields and free the listener after successful close"
    )

# Verification rejects empty message/address/signature arrays before wallet2.
verify_start = code.index("Java_dev_uhden_model_Wallet_verifySignedMessageJ(")
verify_body = code[verify_start : code.index("\n}\n", verify_start)]
if (
    "messageBytes.empty() || addressBytes.empty() || signatureBytes.empty()" not in verify_body
    or verify_body.index("messageBytes.empty()") > verify_body.index("->verifySignedMessage(")
):
    failures.append("Wallet.verifySignedMessageJ must reject empty inputs before wallet2")
# The native payment-ID maximum exceeds jlong; clamp instead of throwing on every call.
max_start = code.index("Java_dev_uhden_model_Wallet_getMaximumAllowedAmount(")
max_body = code[max_start : code.index("\n}\n", max_start)]
if "maximum > maxAndroidAmount ? maxAndroidAmount : maximum" not in max_body:
    failures.append("Wallet.getMaximumAllowedAmount must clamp the native uint64 limit")

if "getWalletManager()->" in code:
    failures.append(
        "WalletManager exports must null-check the factory manager before dereferencing"
    )
net_start = code.index("Java_dev_uhden_model_Wallet_nettype(")
net_body = code[net_start : code.index("\n}\n", net_start)]
if net_body.count("return -1;") < 2 or "return 0;" in net_body:
    failures.append("Wallet.nettype must return -1 on invalid handle or native failure")

# Every JNI export must contain a native exception boundary. Parsing the
# function body with brace matching prevents a catch in a neighboring function
# from satisfying the check.
for match in re.finditer(r"JNIEXPORT\s+\w+\s+JNICALL\s+(Java_dev_uhden_\w+)\s*\(", code):
    symbol = match.group(1)
    open_brace = code.find("{", match.end())
    if open_brace < 0:
        failures.append(f"{symbol}: missing native function body")
        continue
    depth = 0
    index = open_brace
    while index < len(code):
        if code[index] == "{":
            depth += 1
        elif code[index] == "}":
            depth -= 1
            if depth == 0:
                break
        index += 1
    body = code[open_brace : index + 1]
    if "catch (...)" not in body:
        failures.append(f"{symbol}: JNI export must contain a catch-all native exception boundary")

# Patch hunk headers must match their actual old/new line counts. A line edit in
# a patch addition that leaves a stale @@ count makes git apply reject the series.
for patch in sorted(patches.glob("*.patch")):
    lines = patch.read_text(encoding="utf-8").splitlines()
    index = 0
    while index < len(lines):
        header = re.match(r"^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@", lines[index])
        if not header:
            index += 1
            continue
        declared = re.match(r"^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@", lines[index])
        declared_old = int(declared.group(2) or "1")
        declared_new = int(declared.group(4) or "1")
        old_count = 0
        new_count = 0
        cursor = index + 1
        while cursor < len(lines) and not lines[cursor].startswith(("@@ ", "diff --git ")):
            line = lines[cursor]
            if line == "-- ":
                break
            if line.startswith("\\ No newline"):
                cursor += 1
                continue
            if line.startswith(" "):
                old_count += 1
                new_count += 1
            elif line.startswith("-"):
                old_count += 1
            elif line.startswith("+"):
                new_count += 1
            else:
                break
            cursor += 1
        if (declared_old, declared_new) != (old_count, new_count):
            failures.append(
                f"{patch.name}:{index + 1}: stale patch hunk counts "
                f"(declared {declared_old}/{declared_new}, actual {old_count}/{new_count})"
            )
        index = cursor

# Wallet2 call semantics and sensitive-argument handling that JNI signature
# checks cannot see. Keep these regressions textual and fail closed.
start = code.index("Java_dev_uhden_model_WalletManager_startMining(")
body = code[start : code.index("\n}\n", start)]
if not re.search(
    r"manager->startMining\(\s*std::string\(addressChars\.get\(\)\),\s*1,\s*"
    r"background_mining\s*==\s*JNI_TRUE,\s*ignore_battery\s*==\s*JNI_TRUE\s*\)",
    body,
    flags=re.DOTALL,
):
    failures.append("WalletManager.startMining must pass explicit threads and ordered booleans")

start = code.index("Java_dev_uhden_model_Wallet_createSweepTransaction(")
body = code[start : code.index("\n}\n", start)]
if "Monero::optional<uint64_t> empty" in body or "Monero::optional<uint64_t>()" not in body:
    failures.append("createSweepTransaction must pass a default optional prvalue")

for operation, message in (
    ("initJ", "node credentials and proxy must use WipedString"),
    ("stopBackgroundSync", "background sync password must use WipedString"),
):
    start = code.index(f"Java_dev_uhden_model_Wallet_{operation}(")
    body = code[start : code.index("\n}\n", start)]
    if "WipedString" not in body or "passwordValue" not in body:
        failures.append(f"Wallet.{operation}: {message}")
start = code.index("Java_dev_uhden_model_WalletManager_configureSessionJ(")
body = code[start : code.index("\n}\n", start)]
if "WipedString" not in body or "passwordValue" not in body:
    failures.append("WalletManager.configureSessionJ: session password must use WipedString")

for operation, label in (("getUserNote", "note"), ("getTxKey", "key")):
    start = code.index(f"Java_dev_uhden_model_Wallet_{operation}(")
    body = code[start : code.index("\n}\n", start)]
    if (
        "isTransactionHash(" not in body
        or "wallet->status()" not in body
        or "throwWalletOperationFailure(" not in body
    ):
        failures.append(f"Wallet.{operation}: preserve transaction {label} failure")

polyseed = (patches / "0004-polyseed.patch").read_text(encoding="utf-8")
polyseed_start = polyseed.index("+bool WalletImpl::getPolyseed(")
polyseed_end = polyseed.index(
    "+std::vector<std::pair<std::string, std::string>> Wallet::getPolyseedLanguages()"
)
if 'checkBackgroundSync("cannot get seed")' not in polyseed[polyseed_start:polyseed_end]:
    failures.append("Polyseed seed read must keep the background-sync guard")

if failures:
    raise SystemExit("\n".join(failures))
print("Native diagnostic static policy passed (not runtime or security proof)")
