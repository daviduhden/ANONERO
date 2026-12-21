/*
 * Copyright (c) 2026, David Uhden Collado
 * Copyright (c) 2022-2026, r4v3r23
 * Copyright (c) 2017-2022, m2049r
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
 * Derived from Monerujo (https://github.com/m2049r/xmrwallet) and modified
 * for ANONERO. See NOTICE.
 */

#include <inttypes.h>
#include <cstring>
#include <mutex>
#include <atomic>
#include <memory>
#include <new>
#include <limits>
#include <stdexcept>
#include "anonero.h"
#include "wallet2_api.h"

#ifdef __cplusplus
extern "C" {
#endif

#define LOG_TAG "WalletNDK"
#ifdef __ANDROID__
#include <android/log.h>
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#else
// Desktop has no logcat; warning/error diagnostics use stderr.
#include <stdio.h>
#define ANON_LOG(lvl, ...)                                                                         \
    do {                                                                                           \
        fprintf(stderr, "%s/" LOG_TAG ": ", lvl);                                                  \
        fprintf(stderr, __VA_ARGS__);                                                              \
        fputc('\n', stderr);                                                                       \
    } while (0)
#define LOGW(...) ANON_LOG("W", __VA_ARGS__)
#define LOGE(...) ANON_LOG("E", __VA_ARGS__)
#endif

// Android's jni.h declares AttachCurrentThread(JNIEnv**); the desktop JDK's takes void**.
#ifdef __ANDROID__
#define ANON_ATTACH_ARG(e) (e)
#else
#define ANON_ATTACH_ARG(e) reinterpret_cast<void **>(e)
#endif

/*
 * JNI boundary overview
 * ---------------------
 * Kotlin declares the ABI as `external` methods; every declaration must have a matching
 * Java_io_anonero_* export. The static contract checker verifies export names and
 * four model constructors. Full signature and linkage checks require CI.
 *
 * - `jlong` handles encode native pointers. The wallet manager closes wallets, while
 *   history and coin handles borrow objects from the live wallet. Transaction wrappers
 *   use their respective disposal entry points. Keep handles in process memory.
 * - JNI_OnLoad caches global class references for use from native callback threads.
 *   Callback targets are also global references. Each callback takes a local reference
 *   under the listener mutex, then calls Kotlin after releasing the mutex.
 * - Wallet2 calls may block on disk, network, or refresh work. A callback can arrive
 *   on a wallet2 thread and must use the JNIEnv for that thread.
 * - Errors are returned as status values, null/zero handles, or wallet2 error strings. No
 *   C++ exception may cross the boundary; catch at the export and fail closed.
 * - The seed and private-key accessors return sensitive values to Kotlin. Keep those
 *   values, passwords, and proxy credentials out of native diagnostics.
 */
static constexpr uint64_t maxAndroidAmount =
    static_cast<uint64_t>(std::numeric_limits<jlong>::max());

static constexpr bool fitsAndroidAmount(uint64_t amount) {
    return amount <= maxAndroidAmount;
}

static_assert(fitsAndroidAmount(maxAndroidAmount) && !fitsAndroidAmount(maxAndroidAmount + 1),
              "Wallet amounts must fit Kotlin Long");

static jlong checkedAtomicAmount(uint64_t amount) {
    if (!fitsAndroidAmount(amount))
        throw std::overflow_error("Wallet amount exceeds Android range");
    return static_cast<jlong>(amount);
}

static JavaVM *cachedJVM;
static jclass class_ArrayList;
static jclass class_WalletListener;
static jclass class_TransactionInfo;
static jclass class_Transfer;
static jclass class_WalletStatus;
static jclass class_CoinsInfo;
std::mutex _listenerMutex;

static jclass cacheGlobalClass(JNIEnv *env, const char *name) {
    jclass local = env->FindClass(name);
    if (local == nullptr) {
        if (env->ExceptionCheck())
            env->ExceptionClear();
        return nullptr;
    }
    jclass global = static_cast<jclass>(env->NewGlobalRef(local));
    env->DeleteLocalRef(local);
    if (global == nullptr && env->ExceptionCheck())
        env->ExceptionClear();
    return global;
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *jvm, void *reserved) {
    (void)reserved;
    cachedJVM = jvm;
    // Native wallet2 logging is independent of Kotlin's logging and stealth policy.
    // Never rely on an upstream default before the first wallet operation.
    try {
        Monero::WalletManagerFactory::setLogLevel(-1);
    } catch (...) {
        return JNI_ERR;
    }
    JNIEnv *jenv;
    if (jvm->GetEnv(reinterpret_cast<void **>(&jenv), JNI_VERSION_1_6) != JNI_OK) {
        return -1;
    }

    class_ArrayList = cacheGlobalClass(jenv, "java/util/ArrayList");
    class_TransactionInfo = cacheGlobalClass(jenv, "io/anonero/model/TransactionInfo");
    class_Transfer = cacheGlobalClass(jenv, "io/anonero/model/Transfer");
    class_WalletListener = cacheGlobalClass(jenv, "io/anonero/model/WalletListener");
    class_WalletStatus = cacheGlobalClass(jenv, "io/anonero/model/Wallet$Status");
    class_CoinsInfo = cacheGlobalClass(jenv, "io/anonero/model/CoinsInfo");

    if (class_ArrayList == nullptr || class_TransactionInfo == nullptr ||
        class_Transfer == nullptr || class_WalletListener == nullptr ||
        class_WalletStatus == nullptr || class_CoinsInfo == nullptr) {
        LOGE("JNI_OnLoad: required Kotlin class is missing");
        auto release = [jenv](jclass &c) {
            if (c != nullptr) {
                jenv->DeleteGlobalRef(c);
                c = nullptr;
            }
        };
        release(class_ArrayList);
        release(class_TransactionInfo);
        release(class_Transfer);
        release(class_WalletListener);
        release(class_WalletStatus);
        release(class_CoinsInfo);
        return -1;
    }
    return JNI_VERSION_1_6;
}
#ifdef __cplusplus
}
#endif

int attachJVM(JNIEnv **jenv) {
    int envStat = cachedJVM->GetEnv((void **)jenv, JNI_VERSION_1_6);
    if (envStat == JNI_EDETACHED) {
        if (cachedJVM->AttachCurrentThread(ANON_ATTACH_ARG(jenv), nullptr) != 0) {
            LOGE("Failed to attach");
            return JNI_ERR;
        }
    } else if (envStat == JNI_EVERSION) {
        LOGE("GetEnv: version not supported");
        return JNI_ERR;
    }

    return envStat;
}

void detachJVM(JNIEnv *jenv, int envStat) {
    if (jenv->ExceptionCheck()) {
        LOGE("Wallet callback JNI operation failed");
        jenv->ExceptionClear();
    }

    if (envStat == JNI_EDETACHED) {
        cachedJVM->DetachCurrentThread();
    }
}

class ScopedCallbackEnv {
  public:
    ScopedCallbackEnv() : env_(nullptr), status_(attachJVM(&env_)) {}
    ~ScopedCallbackEnv() noexcept {
        if (status_ != JNI_ERR && env_ != nullptr)
            detachJVM(env_, status_);
    }

    ScopedCallbackEnv(const ScopedCallbackEnv &) = delete;
    ScopedCallbackEnv &operator=(const ScopedCallbackEnv &) = delete;

    JNIEnv *get() const noexcept { return status_ == JNI_ERR ? nullptr : env_; }

  private:
    JNIEnv *env_;
    int status_;
};

class ScopedLocalRef {
  public:
    ScopedLocalRef(JNIEnv *env, jobject ref) noexcept : env_(env), ref_(ref) {}
    ~ScopedLocalRef() noexcept {
        if (ref_ != nullptr)
            env_->DeleteLocalRef(ref_);
    }

    ScopedLocalRef(const ScopedLocalRef &) = delete;
    ScopedLocalRef &operator=(const ScopedLocalRef &) = delete;

    jobject get() const noexcept { return ref_; }

  private:
    JNIEnv *env_;
    jobject ref_;
};

/*
 * Keep the adapter installed for the lifetime of the native wallet. wallet2
 * does not synchronize listener pointer replacement with its refresh callbacks.
 * Only the Java target is replaceable. Callbacks hold a local reference and
 * release the mutex before calling Kotlin.
 */
struct MyWalletListener : Monero::WalletListener {
    jobject jlistener = nullptr;

    bool replaceJavaListener(JNIEnv *env, jobject listener) {
        std::lock_guard<std::mutex> lock(_listenerMutex);
        if (env->ExceptionCheck())
            return false;
        jobject replacement = listener == nullptr ? nullptr : env->NewGlobalRef(listener);
        if (listener != nullptr && replacement == nullptr)
            return false;
        if (jlistener != nullptr)
            env->DeleteGlobalRef(jlistener);
        jlistener = replacement;
        return true;
    }

    // Only use before publication or after wallet2 has joined the refresh thread.
    void releaseJavaListener(JNIEnv *env) noexcept {
        if (jlistener != nullptr)
            env->DeleteGlobalRef(jlistener);
    }

    /*
     * @brief updated  - generic callback, called when any event (sent/received/block reveived/etc) happened with the wallet;
     */
    void updated() {
        ScopedCallbackEnv callbackEnv;
        JNIEnv *jenv = callbackEnv.get();
        if (jenv == nullptr || class_WalletListener == nullptr || jenv->ExceptionCheck())
            return;

        jobject listener = nullptr;
        {
            std::lock_guard<std::mutex> lock(_listenerMutex);
            if (jlistener == nullptr)
                return;
            listener = jenv->NewLocalRef(jlistener);
        }
        if (listener == nullptr) {
            if (jenv->ExceptionCheck())
                jenv->ExceptionClear();
            return;
        }
        ScopedLocalRef listenerRef(jenv, listener);

        jmethodID listenerClass_updated = jenv->GetMethodID(class_WalletListener, "updated", "()V");
        if (listenerClass_updated == nullptr || jenv->ExceptionCheck())
            return;
        jenv->CallVoidMethod(listener, listenerClass_updated);
    }

    /*
     * @brief moneySpent - called when money spent
     * @param txId       - transaction id
     * @param amount     - amount
     */
    void moneySpent(const std::string &txId, uint64_t amount) {
        (void)txId;
        (void)amount;
        // Sensitive amounts and transaction ids are not logged.
    }

    /*
     * @brief moneyReceived - called when money received
     * @param txId          - transaction id
     * @param amount        - amount
     */
    void moneyReceived(const std::string &txId, uint64_t amount) {
        (void)txId;
        (void)amount;
        // Sensitive amounts and transaction ids are not logged.
    }

    /*
     * @brief unconfirmedMoneyReceived - called when payment arrived in tx pool
     * @param txId          - transaction id
     * @param amount        - amount
     */
    void unconfirmedMoneyReceived(const std::string &txId, uint64_t amount) {
        ScopedCallbackEnv callbackEnv;
        JNIEnv *jenv = callbackEnv.get();
        if (jenv == nullptr || class_WalletListener == nullptr || jenv->ExceptionCheck())
            return;

        jobject listener = nullptr;
        {
            std::lock_guard<std::mutex> lock(_listenerMutex);
            if (jlistener == nullptr)
                return;
            listener = jenv->NewLocalRef(jlistener);
        }
        if (listener == nullptr) {
            if (jenv->ExceptionCheck())
                jenv->ExceptionClear();
            return;
        }
        ScopedLocalRef listenerRef(jenv, listener);

        if (!fitsAndroidAmount(amount))
            return; // This notification cannot represent the amount.
        jlong amountLong = static_cast<jlong>(amount);
        jstring jstring1 = jenv->NewStringUTF(txId.c_str());
        ScopedLocalRef txIdRef(jenv, jstring1);
        if (jstring1 == nullptr || jenv->ExceptionCheck())
            return;

        jmethodID listenerClass_newBlock = jenv->GetMethodID(
            class_WalletListener, "unconfirmedMoneyReceived", "(Ljava/lang/String;J)V");
        if (listenerClass_newBlock == nullptr || jenv->ExceptionCheck())
            return;
        jenv->CallVoidMethod(listener, listenerClass_newBlock, jstring1, amountLong);
    }

    /*
     * @brief newBlock      - called when new block received
     * @param height        - block height
     */
    void newBlock(uint64_t height) {
        ScopedCallbackEnv callbackEnv;
        JNIEnv *jenv = callbackEnv.get();
        if (jenv == nullptr || class_WalletListener == nullptr || jenv->ExceptionCheck())
            return;

        jobject listener = nullptr;
        {
            std::lock_guard<std::mutex> lock(_listenerMutex);
            if (jlistener == nullptr)
                return;
            listener = jenv->NewLocalRef(jlistener);
        }
        if (listener == nullptr) {
            if (jenv->ExceptionCheck())
                jenv->ExceptionClear();
            return;
        }
        ScopedLocalRef listenerRef(jenv, listener);

        jlong h = static_cast<jlong>(height);
        jmethodID listenerClass_newBlock =
            jenv->GetMethodID(class_WalletListener, "newBlock", "(J)V");
        if (listenerClass_newBlock == nullptr || jenv->ExceptionCheck())
            return;
        jenv->CallVoidMethod(listener, listenerClass_newBlock, h);
    }

    /*
     * @brief refreshed - called when wallet refreshed by background thread or explicitly refreshed by calling "refresh" synchronously
     */
    void refreshed() {
        ScopedCallbackEnv callbackEnv;
        JNIEnv *jenv = callbackEnv.get();
        if (jenv == nullptr || class_WalletListener == nullptr || jenv->ExceptionCheck())
            return;

        jobject listener = nullptr;
        {
            std::lock_guard<std::mutex> lock(_listenerMutex);
            if (jlistener == nullptr)
                return;
            listener = jenv->NewLocalRef(jlistener);
        }
        if (listener == nullptr) {
            if (jenv->ExceptionCheck())
                jenv->ExceptionClear();
            return;
        }
        ScopedLocalRef listenerRef(jenv, listener);

        jmethodID listenerClass_refreshed =
            jenv->GetMethodID(class_WalletListener, "refreshed", "()V");
        if (listenerClass_refreshed == nullptr || jenv->ExceptionCheck())
            return;
        jenv->CallVoidMethod(listener, listenerClass_refreshed);
    }
};

class ScopedUtfChars {
  public:
    ScopedUtfChars(JNIEnv *env, jstring value)
        : env_(env), value_(value), chars_(value == nullptr || env->ExceptionCheck()
                                               ? nullptr
                                               : env->GetStringUTFChars(value, nullptr)) {}

    ~ScopedUtfChars() noexcept {
        if (chars_ != nullptr)
            env_->ReleaseStringUTFChars(value_, chars_);
    }

    ScopedUtfChars(const ScopedUtfChars &) = delete;
    ScopedUtfChars &operator=(const ScopedUtfChars &) = delete;

    const char *get() const noexcept { return chars_; }

  private:
    JNIEnv *env_;
    jstring value_;
    const char *chars_;
};

// Construct only after successfully acquiring the flag; a rejected caller must not reset it.
class ScopedAtomicFlagReset {
  public:
    explicit ScopedAtomicFlagReset(std::atomic<bool> &flag) noexcept : flag_(flag) {}
    ~ScopedAtomicFlagReset() noexcept { flag_.store(false); }

    ScopedAtomicFlagReset(const ScopedAtomicFlagReset &) = delete;
    ScopedAtomicFlagReset &operator=(const ScopedAtomicFlagReset &) = delete;

  private:
    std::atomic<bool> &flag_;
};

std::vector<std::uint64_t> java2cpp_long(JNIEnv *env, jlongArray longArray) {
    std::vector<std::uint64_t> result;
    if (longArray == nullptr || env->ExceptionCheck())
        return result;
    const jsize len = env->GetArrayLength(longArray);
    if (env->ExceptionCheck())
        return result;
    result.reserve(len);
    jlong total = 0;
    for (jsize i = 0; i < len; i++) {
        jlong amount = 0;
        env->GetLongArrayRegion(longArray, i, 1, &amount);
        if (env->ExceptionCheck() || amount <= 0 ||
            amount > std::numeric_limits<jlong>::max() - total)
            return {};
        total += amount;
        result.emplace_back(static_cast<std::uint64_t>(amount));
    }
    return result;
}

// Empty input is valid for message signing. A missing or unreadable array is not.
bool java2cpp_bytes(JNIEnv *env, jbyteArray array, std::string &result) {
    if (array == nullptr || env->ExceptionCheck())
        return false;
    const jsize len = env->GetArrayLength(array);
    if (env->ExceptionCheck())
        return false;
    result.resize(len);
    if (len > 0)
        env->GetByteArrayRegion(array, 0, len, reinterpret_cast<jbyte *>(&result[0]));
    return !env->ExceptionCheck();
}

std::vector<std::string> java2cpp_string_array(JNIEnv *env, jobjectArray array) {
    std::vector<std::string> result;
    if (array == nullptr || env->ExceptionCheck())
        return result;
    jsize len = env->GetArrayLength(array);
    if (env->ExceptionCheck())
        return result;
    result.reserve(len);
    for (jsize i = 0; i < len; i++) {
        ScopedLocalRef element_ref(env, env->GetObjectArrayElement(array, i));
        if (env->ExceptionCheck() || element_ref.get() == nullptr)
            return {};
        jstring element = static_cast<jstring>(element_ref.get());
        ScopedUtfChars chars(env, element);
        if (chars.get() == nullptr)
            return {};
        result.emplace_back(chars.get());
    }
    return result;
}

// Patch 0005 interprets an empty set as automatic input selection. Only a
// successfully read empty ArrayList may request that behavior.
bool java2cpp_set(JNIEnv *env, jobject arrayList, std::set<std::string> &result) {
    if (env->ExceptionCheck() || arrayList == nullptr || class_ArrayList == nullptr ||
        !env->IsInstanceOf(arrayList, class_ArrayList))
        return false;

    jmethodID size = env->GetMethodID(class_ArrayList, "size", "()I");
    if (env->ExceptionCheck() || size == nullptr)
        return false;
    jmethodID get = env->GetMethodID(class_ArrayList, "get", "(I)Ljava/lang/Object;");
    if (env->ExceptionCheck() || get == nullptr)
        return false;

    const jint len = env->CallIntMethod(arrayList, size);
    if (env->ExceptionCheck() || len < 0)
        return false;
    ScopedLocalRef stringClass(env, env->FindClass("java/lang/String"));
    if (env->ExceptionCheck() || stringClass.get() == nullptr)
        return false;
    std::set<std::string> selected;
    constexpr jsize hexLength = 64;
    for (jint i = 0; i < len; i++) {
        ScopedLocalRef element(env, env->CallObjectMethod(arrayList, get, i));
        if (env->ExceptionCheck() || element.get() == nullptr ||
            !env->IsInstanceOf(element.get(), static_cast<jclass>(stringClass.get())))
            return false;
        const auto image = static_cast<jstring>(element.get());
        if (env->GetStringLength(image) != hexLength || env->ExceptionCheck())
            return false;
        jchar text[hexLength];
        env->GetStringRegion(image, 0, hexLength, text);
        if (env->ExceptionCheck())
            return false;
        // Compare identities, including duplicate hex strings with different case.
        char canonical[hexLength];
        for (jsize j = 0; j < hexLength; ++j) {
            const jchar c = text[j];
            if (c >= 'A' && c <= 'F')
                canonical[j] = static_cast<char>(c - 'A' + 'a');
            else if ((c >= 'a' && c <= 'f') || (c >= '0' && c <= '9'))
                canonical[j] = static_cast<char>(c);
            else
                return false;
        }
        if (!selected.emplace(canonical, hexLength).second)
            return false;
    }
    if (env->CallIntMethod(arrayList, size) != len || env->ExceptionCheck())
        return false;
    result.swap(selected);
    return true;
}

#ifdef __cplusplus
extern "C" {
#endif

static void throwWalletOperationFailure(JNIEnv *env, const char *message) {
    if (env->ExceptionCheck())
        return;
    jclass failure = env->FindClass("java/lang/IllegalStateException");
    if (failure == nullptr)
        return;
    ScopedLocalRef failureRef(env, failure);
    env->ThrowNew(failure, message);
}

// Keep the JNI allowlist aligned with model/NetworkType.kt.
static constexpr bool supportedNetwork(jint networkType) {
    return networkType >= 0 && networkType <= 2;
}

static_assert(!supportedNetwork(-1) && supportedNetwork(0) && supportedNetwork(1) &&
                  supportedNetwork(2) && !supportedNetwork(3),
              "Only mainnet, testnet and stagenet are supported");

/* WalletManager */
// The wallet file password protects local storage. The seed passphrase is used
// by wallet2 to derive the wallet from its Polyseed.
JNIEXPORT jlong JNICALL Java_io_anonero_model_WalletManager_createWalletJ(
    JNIEnv *env, jobject, jstring path, jstring password, jstring passpharse, jstring language,
    jint networkType) {
    if (!supportedNetwork(networkType))
        return 0;
    (void)language; // wallet2 API no longer takes a language for Polyseed creation
    if (path == nullptr || password == nullptr || passpharse == nullptr)
        return 0;
    ScopedUtfChars pathChars(env, path);
    ScopedUtfChars passwordChars(env, password);
    ScopedUtfChars passphraseChars(env, passpharse);
    if (pathChars.get() == nullptr || passwordChars.get() == nullptr ||
        passphraseChars.get() == nullptr) {
        return 0;
    }

    try {
        std::string seed_words;
        std::string err;
        bool _polyseedCreate = Monero::Wallet::createPolyseed(seed_words, err);
        if (!_polyseedCreate) {
            LOGE("createWalletJ(): polyseed generation failed");
            return 0;
        }

        Monero::NetworkType _networkType = static_cast<Monero::NetworkType>(networkType);
        Monero::Wallet *wallet =
            Monero::WalletManagerFactory::getWalletManager()->createWalletFromPolyseed(
                std::string(pathChars.get()), std::string(passwordChars.get()), _networkType,
                seed_words, std::string(passphraseChars.get()), true);
        if (wallet == nullptr) {
            LOGE("createWalletJ(): wallet creation failed");
            return 0;
        }
        return reinterpret_cast<jlong>(wallet);
    } catch (...) {
        LOGE("Wallet acquisition failed");
        return 0;
    }
}

// Opening only acquires ownership. The managed session checks its flavor before use.
JNIEXPORT jlong JNICALL Java_io_anonero_model_WalletManager_openWalletJ(
    JNIEnv *env, jobject, jstring path, jstring password, jint networkType, jboolean viewOnly) {
    if (!supportedNetwork(networkType))
        return 0;
    if (path == nullptr || password == nullptr)
        return 0;
    ScopedUtfChars pathChars(env, path);
    ScopedUtfChars passwordChars(env, password);
    if (pathChars.get() == nullptr || passwordChars.get() == nullptr)
        return 0;

    (void)viewOnly; // Retain the JNI signature. configureSessionJ verifies the actual wallet.
    try {
        Monero::NetworkType _networkType = static_cast<Monero::NetworkType>(networkType);
        Monero::Wallet *wallet = Monero::WalletManagerFactory::getWalletManager()->openWallet(
            std::string(pathChars.get()), std::string(passwordChars.get()), _networkType);
        if (wallet == nullptr) {
            LOGE("openWalletJ(): wallet open failed");
            return 0;
        }
        return reinterpret_cast<jlong>(wallet);
    } catch (...) {
        LOGE("Wallet acquisition failed");
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_WalletManager_recoveryWalletJ(
    JNIEnv *env, jobject, jstring path, jstring password, jstring mnemonic, jstring offset,
    jint networkType, jlong restoreHeight) {
    if (!supportedNetwork(networkType) || restoreHeight < 0)
        return 0;
    if (path == nullptr || password == nullptr || mnemonic == nullptr || offset == nullptr)
        return 0;
    ScopedUtfChars pathChars(env, path);
    ScopedUtfChars passwordChars(env, password);
    ScopedUtfChars mnemonicChars(env, mnemonic);
    ScopedUtfChars offsetChars(env, offset);
    if (pathChars.get() == nullptr || passwordChars.get() == nullptr ||
        mnemonicChars.get() == nullptr || offsetChars.get() == nullptr) {
        return 0;
    }

    try {
        Monero::NetworkType _networkType = static_cast<Monero::NetworkType>(networkType);
        Monero::Wallet *wallet = Monero::WalletManagerFactory::getWalletManager()->recoveryWallet(
            std::string(pathChars.get()), std::string(passwordChars.get()),
            std::string(mnemonicChars.get()), _networkType, static_cast<uint64_t>(restoreHeight),
            1, // kdf_rounds
            std::string(offsetChars.get()));
        if (wallet == nullptr) {
            LOGE("recoveryWalletJ(): wallet recovery failed");
            return 0;
        }
        return reinterpret_cast<jlong>(wallet);
    } catch (...) {
        LOGE("Wallet acquisition failed");
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_WalletManager_recoveryWalletPolyseedJ(
    JNIEnv *env, jobject, jstring path, jstring password, jstring mnemonic, jstring offset,
    jint networkType) {
    if (!supportedNetwork(networkType))
        return 0;
    if (path == nullptr || password == nullptr || mnemonic == nullptr || offset == nullptr)
        return 0;
    ScopedUtfChars pathChars(env, path);
    ScopedUtfChars passwordChars(env, password);
    ScopedUtfChars mnemonicChars(env, mnemonic);
    ScopedUtfChars offsetChars(env, offset);
    if (pathChars.get() == nullptr || passwordChars.get() == nullptr ||
        mnemonicChars.get() == nullptr || offsetChars.get() == nullptr) {
        return 0;
    }

    try {
        Monero::NetworkType _networkType = static_cast<Monero::NetworkType>(networkType);
        Monero::Wallet *wallet =
            Monero::WalletManagerFactory::getWalletManager()->createWalletFromPolyseed(
                std::string(pathChars.get()), std::string(passwordChars.get()), _networkType,
                std::string(mnemonicChars.get()), std::string(offsetChars.get()), false);
        if (wallet == nullptr) {
            LOGE("recoveryWalletPolyseedJ(): wallet recovery failed");
            return 0;
        }
        return reinterpret_cast<jlong>(wallet);
    } catch (...) {
        LOGE("Wallet acquisition failed");
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_WalletManager_createWalletFromKeysJ(
    JNIEnv *env, jobject, jstring path, jstring password, jstring language, jint networkType,
    jlong restoreHeight, jstring addressString, jstring viewKeyString, jstring spendKeyString) {
    if (!supportedNetwork(networkType) || restoreHeight < 0)
        return 0;
    if (path == nullptr || password == nullptr || language == nullptr || addressString == nullptr ||
        viewKeyString == nullptr || spendKeyString == nullptr) {
        return 0;
    }
    ScopedUtfChars pathChars(env, path);
    ScopedUtfChars passwordChars(env, password);
    ScopedUtfChars languageChars(env, language);
    ScopedUtfChars addressChars(env, addressString);
    ScopedUtfChars viewKeyChars(env, viewKeyString);
    ScopedUtfChars spendKeyChars(env, spendKeyString);
    if (pathChars.get() == nullptr || passwordChars.get() == nullptr ||
        languageChars.get() == nullptr || addressChars.get() == nullptr ||
        viewKeyChars.get() == nullptr || spendKeyChars.get() == nullptr) {
        return 0;
    }

    try {
        Monero::NetworkType _networkType = static_cast<Monero::NetworkType>(networkType);
        Monero::Wallet *wallet =
            Monero::WalletManagerFactory::getWalletManager()->createWalletFromKeys(
                std::string(pathChars.get()), std::string(passwordChars.get()),
                std::string(languageChars.get()), _networkType,
                static_cast<uint64_t>(restoreHeight), std::string(addressChars.get()),
                std::string(viewKeyChars.get()), std::string(spendKeyChars.get()));
        if (wallet == nullptr) {
            LOGE("createWalletFromKeysJ(): wallet creation failed");
            return 0;
        }
        return reinterpret_cast<jlong>(wallet);
    } catch (...) {
        LOGE("Wallet acquisition failed");
        return 0;
    }
}

// virtual void setSubaddressLookahead(uint32_t major, uint32_t minor) = 0;

JNIEXPORT jlong JNICALL Java_io_anonero_model_WalletManager_createWalletFromDeviceJ(
    JNIEnv *env, jobject, jstring path, jstring password, jint networkType, jstring deviceName,
    jlong restoreHeight, jstring subaddressLookahead) {
    if (!supportedNetwork(networkType) || restoreHeight < 0)
        return 0;
    if (path == nullptr || password == nullptr || deviceName == nullptr ||
        subaddressLookahead == nullptr) {
        return 0;
    }
    ScopedUtfChars pathChars(env, path);
    ScopedUtfChars passwordChars(env, password);
    ScopedUtfChars deviceChars(env, deviceName);
    ScopedUtfChars lookaheadChars(env, subaddressLookahead);
    if (pathChars.get() == nullptr || passwordChars.get() == nullptr ||
        deviceChars.get() == nullptr || lookaheadChars.get() == nullptr) {
        return 0;
    }

    try {
        Monero::NetworkType _networkType = static_cast<Monero::NetworkType>(networkType);
        Monero::Wallet *wallet =
            Monero::WalletManagerFactory::getWalletManager()->createWalletFromDevice(
                std::string(pathChars.get()), std::string(passwordChars.get()), _networkType,
                std::string(deviceChars.get()), static_cast<uint64_t>(restoreHeight),
                std::string(lookaheadChars.get()));
        if (wallet == nullptr) {
            LOGE("createWalletFromDeviceJ(): wallet creation failed");
            return 0;
        }
        return reinterpret_cast<jlong>(wallet);
    } catch (...) {
        LOGE("Wallet acquisition failed");
        return 0;
    }
}

// Called only after Kotlin owns the handle. PRE_VALIDATE_BACKGROUND_SYNC in
// wallet2 clears status, so never call it on an unsuccessful acquisition.
JNIEXPORT jboolean JNICALL Java_io_anonero_model_WalletManager_configureSessionJ(
    JNIEnv *env, jobject, jobject instance, jstring password, jboolean viewOnly) {
    auto *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || password == nullptr)
        return JNI_FALSE;
    try {
        if (wallet->status() != Monero::Wallet::Status_Ok ||
            wallet->watchOnly() != (viewOnly == JNI_TRUE))
            return JNI_FALSE;
        if (viewOnly)
            return JNI_TRUE;
        ScopedUtfChars passwordChars(env, password);
        if (passwordChars.get() == nullptr)
            return JNI_FALSE;
        return static_cast<jboolean>(
            wallet->setupBackgroundSync(Monero::Wallet::BackgroundSync_ReusePassword,
                                        passwordChars.get(), {}) &&
            wallet->status() == Monero::Wallet::Status_Ok);
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_WalletManager_walletExists(JNIEnv *env, jobject,
                                                                            jstring path) {
    if (path == nullptr)
        return JNI_FALSE;
    ScopedUtfChars pathChars(env, path);
    if (pathChars.get() == nullptr)
        return JNI_FALSE;
    bool exists = Monero::WalletManagerFactory::getWalletManager()->walletExists(
        std::string(pathChars.get()));
    return static_cast<jboolean>(exists);
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_WalletManager_verifyWalletPassword(
    JNIEnv *env, jobject, jstring keys_file_name, jstring password, jboolean watch_only) {
    if (keys_file_name == nullptr || password == nullptr)
        return JNI_FALSE;
    try {
        ScopedUtfChars keysChars(env, keys_file_name);
        ScopedUtfChars passwordChars(env, password);
        if (keysChars.get() == nullptr || passwordChars.get() == nullptr)
            return JNI_FALSE;
        bool passwordOk = Monero::WalletManagerFactory::getWalletManager()->verifyWalletPassword(
            std::string(keysChars.get()), std::string(passwordChars.get()), watch_only);
        return static_cast<jboolean>(passwordOk);
    } catch (...) {
        return JNI_FALSE;
    }
}

//virtual int queryWalletHardware(const std::string &keys_file_name, const std::string &password) const = 0;
JNIEXPORT jint JNICALL Java_io_anonero_model_WalletManager_queryWalletDeviceJ(
    JNIEnv *env, jobject, jstring keys_file_name, jstring password) {
    if (keys_file_name == nullptr || password == nullptr)
        return -1;
    try {
        ScopedUtfChars keysChars(env, keys_file_name);
        ScopedUtfChars passwordChars(env, password);
        if (keysChars.get() == nullptr || passwordChars.get() == nullptr)
            return -1;
        Monero::Wallet::Device device_type;
        bool ok = Monero::WalletManagerFactory::getWalletManager()->queryWalletDevice(
            device_type, std::string(keysChars.get()), std::string(passwordChars.get()));
        if (ok)
            return static_cast<jint>(device_type);
        else
            return -1;
    } catch (...) {
        return -1;
    }
}

//TODO virtual bool checkPayment(const std::string &address, const std::string &txid, const std::string &txkey, const std::string &daemon_address, uint64_t &received, uint64_t &height, std::string &error) const = 0;

JNIEXPORT void JNICALL Java_io_anonero_model_WalletManager_setDaemonAddressJ(JNIEnv *env, jobject,
                                                                             jstring address) {
    ScopedUtfChars addressChars(env, address);
    if (addressChars.get() == nullptr || addressChars.get()[0] == '\0') {
        throwWalletOperationFailure(env, "Daemon address unavailable");
        return;
    }
    try {
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            throwWalletOperationFailure(env, "Wallet manager unavailable");
            return;
        }
        manager->setDaemonAddress(std::string(addressChars.get()));
    } catch (...) {
        throwWalletOperationFailure(env, "Daemon configuration failed");
    }
}

// returns whether the daemon can be reached, and its version number
JNIEXPORT jint JNICALL Java_io_anonero_model_WalletManager_getDaemonVersion(JNIEnv *, jobject) {
    uint32_t version;
    bool isConnected = Monero::WalletManagerFactory::getWalletManager()->connected(&version);
    if (!isConnected)
        version = 0;
    return version;
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_WalletManager_getBlockchainHeight(JNIEnv *, jobject) {
    return Monero::WalletManagerFactory::getWalletManager()->blockchainHeight();
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_WalletManager_getBlockchainTargetHeight(JNIEnv *,
                                                                                      jobject) {
    return Monero::WalletManagerFactory::getWalletManager()->blockchainTargetHeight();
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_WalletManager_getNetworkDifficulty(JNIEnv *,
                                                                                 jobject) {
    return Monero::WalletManagerFactory::getWalletManager()->networkDifficulty();
}

JNIEXPORT jdouble JNICALL Java_io_anonero_model_WalletManager_getMiningHashRate(JNIEnv *, jobject) {
    return Monero::WalletManagerFactory::getWalletManager()->miningHashRate();
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_WalletManager_getBlockTarget(JNIEnv *, jobject) {
    return Monero::WalletManagerFactory::getWalletManager()->blockTarget();
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_WalletManager_isMining(JNIEnv *, jobject) {
    return static_cast<jboolean>(Monero::WalletManagerFactory::getWalletManager()->isMining());
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_WalletManager_startMining(
    JNIEnv *env, jobject, jstring address, jboolean background_mining, jboolean ignore_battery) {
    if (address == nullptr)
        return JNI_FALSE;
    ScopedUtfChars addressChars(env, address);
    if (addressChars.get() == nullptr)
        return JNI_FALSE;
    bool success = Monero::WalletManagerFactory::getWalletManager()->startMining(
        std::string(addressChars.get()), background_mining, ignore_battery);
    return static_cast<jboolean>(success);
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_WalletManager_stopMining(JNIEnv *, jobject) {
    return static_cast<jboolean>(Monero::WalletManagerFactory::getWalletManager()->stopMining());
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_WalletManager_resolveOpenAlias(
    JNIEnv *env, jobject, jstring address, jboolean dnssec_valid) {
    if (address == nullptr)
        return nullptr;
    ScopedUtfChars addressChars(env, address);
    if (addressChars.get() == nullptr)
        return nullptr;
    bool _dnssec_valid = (bool)dnssec_valid;
    std::string resolvedAlias = Monero::WalletManagerFactory::getWalletManager()->resolveOpenAlias(
        std::string(addressChars.get()), _dnssec_valid);
    return env->NewStringUTF(resolvedAlias.c_str());
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_WalletManager_setProxyJ(JNIEnv *env, jobject,
                                                                         jstring address) {
    if (address == nullptr)
        return JNI_FALSE;
    ScopedUtfChars addressChars(env, address);
    if (addressChars.get() == nullptr)
        return JNI_FALSE;
    try {
        return static_cast<jboolean>(
            Monero::WalletManagerFactory::getWalletManager()->setProxy(addressChars.get()));
    } catch (...) {
        LOGE("WalletManager.setProxy failed");
        return JNI_FALSE;
    }
}

//TODO static std::tuple<bool, std::string, std::string, std::string, std::string> checkUpdates(const std::string &software, const std::string &subdir);

JNIEXPORT jboolean JNICALL Java_io_anonero_model_WalletManager_closeJ(JNIEnv *env, jobject,
                                                                      jobject walletInstance) {
    if (walletInstance == nullptr)
        return JNI_FALSE;
    const auto walletField = getHandleField(env, walletInstance);
    const auto listenerField = getHandleField(env, walletInstance, "listenerHandle");
    if (walletField == nullptr || listenerField == nullptr)
        return JNI_FALSE;
    auto *wallet =
        reinterpret_cast<Monero::Wallet *>(env->GetLongField(walletInstance, walletField));
    if (wallet == nullptr)
        return JNI_FALSE;
    auto *listener =
        reinterpret_cast<MyWalletListener *>(env->GetLongField(walletInstance, listenerField));

    try {
        if (!Monero::WalletManagerFactory::getWalletManager()->closeWallet(wallet, false)) {
            LOGE("wallet close failed");
            return JNI_FALSE;
        }
    } catch (...) {
        // The owner retains both handles until wallet2 confirms a successful close.
        LOGE("wallet close failed");
        return JNI_FALSE;
    }

    // Successful close joins wallet2 refresh work. Only then can the callback
    // target and adapter be released and the wrapper handles invalidated.
    env->SetLongField(walletInstance, walletField, 0);
    env->SetLongField(walletInstance, listenerField, 0);
    if (listener != nullptr) {
        listener->releaseJavaListener(env);
        delete listener;
    }
    return JNI_TRUE;
}

/* Wallet */

static void throwWalletSeedFailure(JNIEnv *env) {
    throwWalletOperationFailure(env, "Native wallet seed or key operation failed");
}

// Prefer the wallet's Polyseed. When wallet2 cannot provide one, return its
// legacy mnemonic so wallets created in the older format can still show a seed.
JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_getSeed(JNIEnv *env, jobject instance,
                                                               jstring seedOffset) {
    if (env->ExceptionCheck())
        return nullptr;
    try {
        std::string offset;
        if (seedOffset != nullptr) {
            ScopedUtfChars offsetChars(env, seedOffset);
            if (offsetChars.get() == nullptr)
                return nullptr;
            offset = offsetChars.get();
        }
        Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
        if (wallet == nullptr)
            return nullptr;

        std::string seed;
        if (!wallet->getPolyseed(seed, offset)) {
            seed = wallet->seed(offset);
        }
        return env->NewStringUTF(seed.c_str());
    } catch (...) {
        throwWalletSeedFailure(env);
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_getLegacySeed(JNIEnv *env, jobject instance,
                                                                     jstring seedOffset) {
    if (env->ExceptionCheck())
        return nullptr;
    try {
        std::string offset;
        if (seedOffset != nullptr) {
            ScopedUtfChars offsetChars(env, seedOffset);
            if (offsetChars.get() == nullptr)
                return nullptr;
            offset = offsetChars.get();
        }
        Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
        if (wallet == nullptr)
            return nullptr;
        std::string seed = wallet->seed(offset);
        return env->NewStringUTF(seed.c_str());
    } catch (...) {
        throwWalletSeedFailure(env);
        return nullptr;
    }
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_isPolyseedSupported(JNIEnv *env,
                                                                            jobject instance,
                                                                            jstring seedOffset) {
    if (env->ExceptionCheck())
        return JNI_FALSE;
    try {
        std::string offset;
        if (seedOffset != nullptr) {
            ScopedUtfChars offsetChars(env, seedOffset);
            if (offsetChars.get() == nullptr)
                return JNI_FALSE;
            offset = offsetChars.get();
        }
        Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
        if (wallet == nullptr)
            return JNI_FALSE;
        std::string seed;
        return static_cast<jboolean>(wallet->getPolyseed(seed, offset));
    } catch (...) {
        throwWalletSeedFailure(env);
        return JNI_FALSE;
    }
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_getSeedLanguage(JNIEnv *env,
                                                                       jobject instance) {
    if (env->ExceptionCheck())
        return nullptr;
    try {
        Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
        if (wallet == nullptr)
            return env->NewStringUTF("");
        return env->NewStringUTF(wallet->getSeedLanguage().c_str());
    } catch (...) {
        throwWalletSeedFailure(env);
        return nullptr;
    }
}

JNIEXPORT void JNICALL Java_io_anonero_model_Wallet_setSeedLanguage(JNIEnv *env, jobject instance,
                                                                    jstring language) {
    if (env->ExceptionCheck())
        return;
    try {
        if (language == nullptr)
            return;
        ScopedUtfChars languageChars(env, language);
        if (languageChars.get() == nullptr)
            return;
        Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
        if (wallet == nullptr)
            return;
        wallet->setSeedLanguage(std::string(languageChars.get()));
    } catch (...) {
        throwWalletSeedFailure(env);
    }
}

JNIEXPORT jint JNICALL Java_io_anonero_model_Wallet_getStatusJ(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return static_cast<jint>(Monero::Wallet::Status_Critical);
    try {
        return wallet->status();
    } catch (...) {
        return static_cast<jint>(Monero::Wallet::Status_Critical);
    }
}

jobject newWalletStatusInstance(JNIEnv *env, int status, const char *errorString) {
    if (env->ExceptionCheck())
        return nullptr;
    jmethodID init = env->GetMethodID(class_WalletStatus, "<init>", "(ILjava/lang/String;)V");
    if (init == nullptr || env->ExceptionCheck())
        return nullptr;
    jstring _errorString = env->NewStringUTF(errorString);
    ScopedLocalRef _errorStringRef(env, _errorString);
    if (_errorString == nullptr || env->ExceptionCheck())
        return nullptr;
    jobject instance = env->NewObject(class_WalletStatus, init, status, _errorString);
    if (env->ExceptionCheck())
        return nullptr;
    return instance;
}

JNIEXPORT jobject JNICALL Java_io_anonero_model_Wallet_statusWithErrorString(JNIEnv *env,
                                                                             jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        return newWalletStatusInstance(env, Monero::Wallet::Status_Critical, "wallet unavailable");
    }

    try {
        int status;
        std::string errorString;
        wallet->statusWithErrorString(status, errorString);

        return newWalletStatusInstance(env, status, errorString.c_str());
    } catch (...) {
        return newWalletStatusInstance(env, Monero::Wallet::Status_Critical,
                                       "wallet status unavailable");
    }
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_setPassword(JNIEnv *env, jobject instance,
                                                                    jstring password) {
    if (password == nullptr)
        return JNI_FALSE;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    try {
        ScopedUtfChars passwordChars(env, password);
        if (passwordChars.get() == nullptr)
            return JNI_FALSE;
        return static_cast<jboolean>(wallet->setPassword(std::string(passwordChars.get())));
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_getAddressJ(JNIEnv *env, jobject instance,
                                                                   jint accountIndex,
                                                                   jint addressIndex) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || accountIndex < 0 || addressIndex < 0) {
        throwWalletOperationFailure(env, "Wallet address operation unavailable");
        return nullptr;
    }
    try {
        const auto address = wallet->address(static_cast<uint32_t>(accountIndex),
                                             static_cast<uint32_t>(addressIndex));
        if (address.empty()) {
            throwWalletOperationFailure(env, "Wallet address unavailable");
            return nullptr;
        }
        return env->NewStringUTF(address.c_str());
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet address operation failed");
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_getPath(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return env->NewStringUTF("");
    return env->NewStringUTF(wallet->path().c_str());
}

JNIEXPORT jint JNICALL Java_io_anonero_model_Wallet_nettype(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    return wallet->nettype();
}

//TODO virtual void hardForkInfo(uint8_t &version, uint64_t &earliest_height) const = 0;
//TODO virtual bool useForkRules(uint8_t version, int64_t early_blocks) const = 0;

JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_getIntegratedAddress(JNIEnv *env,
                                                                            jobject instance,
                                                                            jstring payment_id) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || payment_id == nullptr)
        return env->NewStringUTF("");
    ScopedUtfChars paymentChars(env, payment_id);
    if (paymentChars.get() == nullptr)
        return env->ExceptionCheck() ? nullptr : env->NewStringUTF("");
    try {
        std::string address = wallet->integratedAddress(paymentChars.get());
        return env->NewStringUTF(address.c_str());
    } catch (...) {
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_getSecretViewKey(JNIEnv *env,
                                                                        jobject instance) {
    if (env->ExceptionCheck())
        return nullptr;
    try {
        Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
        if (wallet == nullptr)
            return nullptr;
        return env->NewStringUTF(wallet->secretViewKey().c_str());
    } catch (...) {
        throwWalletSeedFailure(env);
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_getSecretSpendKey(JNIEnv *env,
                                                                         jobject instance) {
    if (env->ExceptionCheck())
        return nullptr;
    try {
        Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
        if (wallet == nullptr)
            return nullptr;
        return env->NewStringUTF(wallet->secretSpendKey().c_str());
    } catch (...) {
        throwWalletSeedFailure(env);
        return nullptr;
    }
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_store(JNIEnv *env, jobject instance,
                                                              jstring path) {
    if (path == nullptr)
        return JNI_FALSE;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    try {
        ScopedUtfChars pathChars(env, path);
        if (pathChars.get() == nullptr)
            return JNI_FALSE;
        bool success = wallet->store(std::string(pathChars.get()));
        if (!success) {
            LOGE("store() failed");
        }
        return static_cast<jboolean>(success);
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_getFilename(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return env->NewStringUTF("");
    return env->NewStringUTF(wallet->filename().c_str());
}

//    virtual std::string keysFilename() const = 0;

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_initJ(
    JNIEnv *env, jobject instance, jstring daemon_address, jlong upper_transaction_size_limit,
    jstring daemon_username, jstring daemon_password, jstring proxy_address,
    jboolean light_wallet) {
    if (upper_transaction_size_limit < 0 || daemon_address == nullptr ||
        daemon_username == nullptr || daemon_password == nullptr || proxy_address == nullptr) {
        return JNI_FALSE;
    }
    ScopedUtfChars daemonChars(env, daemon_address);
    ScopedUtfChars usernameChars(env, daemon_username);
    ScopedUtfChars passwordChars(env, daemon_password);
    ScopedUtfChars proxyChars(env, proxy_address);
    if (daemonChars.get() == nullptr || usernameChars.get() == nullptr ||
        passwordChars.get() == nullptr || proxyChars.get() == nullptr) {
        return JNI_FALSE;
    }
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    try {
        return static_cast<jboolean>(
            wallet->init(daemonChars.get(), static_cast<uint64_t>(upper_transaction_size_limit),
                         usernameChars.get(), passwordChars.get(), false,
                         static_cast<bool>(light_wallet), proxyChars.get()));
    } catch (...) {
        LOGE("Wallet.init failed");
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_lightWalletLogin(JNIEnv *env,
                                                                         jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    try {
        bool isNewWallet = false;
        if (wallet->lightWalletLogin(isNewWallet))
            return JNI_TRUE;
    } catch (...) {
        LOGE("lightWalletLogin threw");
        return JNI_FALSE;
    }
    LOGE("lightWalletLogin failed");
    return JNI_FALSE;
}

//    virtual bool createWatchOnly(const std::string &path, const std::string &password, const std::string &language) const = 0;

JNIEXPORT void JNICALL Java_io_anonero_model_Wallet_setRestoreHeight(JNIEnv *env, jobject instance,
                                                                     jlong height) {
    if (height < 0)
        return;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return;
    wallet->setRefreshFromBlockHeight(static_cast<uint64_t>(height));
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_getRestoreHeight(JNIEnv *env,
                                                                      jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    return wallet == nullptr ? 0 : static_cast<jlong>(wallet->getRefreshFromBlockHeight());
}

//    virtual void setRecoveringFromSeed(bool recoveringFromSeed) = 0;
//    virtual bool connectToDaemon() = 0;

JNIEXPORT jint JNICALL Java_io_anonero_model_Wallet_getConnectionStatusJ(JNIEnv *env,
                                                                         jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    try {
        return wallet == nullptr ? 0 : static_cast<jint>(wallet->connected());
    } catch (...) {
        return 0;
    }
}
//TODO virtual void setTrustedDaemon(bool arg) = 0;
JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_setTrustedDaemon(JNIEnv *env,
                                                                         jobject instance,
                                                                         jboolean arg) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    try {
        const bool trusted = arg == JNI_TRUE;
        wallet->setTrustedDaemon(trusted);
        return wallet->trustedDaemon() == trusted ? JNI_TRUE : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

//virtual void setOffline(bool offline) = 0;
JNIEXPORT void JNICALL Java_io_anonero_model_Wallet_setOffline(JNIEnv *env, jobject instance,
                                                               jboolean offline) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet != nullptr)
        wallet->setOffline(offline);
}

// TODO virtual bool trustedDaemon() const = 0;

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_setProxyJ(JNIEnv *env, jobject instance,
                                                                  jstring address) {
    if (address == nullptr)
        return JNI_FALSE;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    ScopedUtfChars addressChars(env, address);
    if (addressChars.get() == nullptr)
        return JNI_FALSE;
    try {
        return static_cast<jboolean>(wallet->setProxy(addressChars.get()));
    } catch (...) {
        LOGE("Wallet.setProxy failed");
        return JNI_FALSE;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_getBalance(JNIEnv *env, jobject instance,
                                                                jint accountIndex) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || accountIndex < 0) {
        throwWalletOperationFailure(env, "Wallet balance unavailable");
        return 0;
    }
    try {
        return checkedAtomicAmount(wallet->balance(static_cast<uint32_t>(accountIndex)));
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet balance unavailable");
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_getBalanceAll(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        throwWalletOperationFailure(env, "Wallet balance unavailable");
        return 0;
    }
    try {
        return checkedAtomicAmount(wallet->balanceAll());
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet balance unavailable");
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_getUnlockedBalance(JNIEnv *env,
                                                                        jobject instance,
                                                                        jint accountIndex) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || accountIndex < 0) {
        throwWalletOperationFailure(env, "Wallet balance unavailable");
        return 0;
    }
    try {
        return checkedAtomicAmount(wallet->unlockedBalance(static_cast<uint32_t>(accountIndex)));
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet balance unavailable");
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_getUnlockedBalanceAll(JNIEnv *env,
                                                                           jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        throwWalletOperationFailure(env, "Wallet balance unavailable");
        return 0;
    }
    try {
        return checkedAtomicAmount(wallet->unlockedBalanceAll());
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet balance unavailable");
        return 0;
    }
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_isWatchOnly(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    try {
        if (wallet != nullptr)
            return static_cast<jboolean>(wallet->watchOnly());
    } catch (...) {
        // A failed read must not be interpreted as a full wallet.
    }
    throwWalletOperationFailure(env, "Wallet type unavailable");
    return JNI_FALSE;
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_getBlockChainHeight(JNIEnv *env,
                                                                         jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    return wallet == nullptr ? 0 : static_cast<jlong>(wallet->blockChainHeight());
}

JNIEXPORT jlong JNICALL
Java_io_anonero_model_Wallet_getApproximateBlockChainHeight(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    return wallet == nullptr ? 0 : static_cast<jlong>(wallet->approximateBlockChainHeight());
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_getDaemonBlockChainHeight(JNIEnv *env,
                                                                               jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    return wallet == nullptr ? 0 : static_cast<jlong>(wallet->daemonBlockChainHeight());
}

JNIEXPORT jlong JNICALL
Java_io_anonero_model_Wallet_getDaemonBlockChainTargetHeight(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    return wallet == nullptr ? 0 : static_cast<jlong>(wallet->daemonBlockChainTargetHeight());
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_isSynchronizedJ(JNIEnv *env,
                                                                        jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    return static_cast<jboolean>(wallet != nullptr && wallet->synchronized());
}

JNIEXPORT jint JNICALL Java_io_anonero_model_Wallet_getDeviceTypeJ(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    Monero::Wallet::Device device_type = wallet->getDeviceType();
    return static_cast<jint>(device_type);
}

// The two legacy modes treat the input as a prehashed state. Check for the
// full state before borrowing the array, and leave the Java input unchanged.
JNIEXPORT jbyteArray JNICALL Java_io_anonero_util_KeyStoreHelper_slowHash(JNIEnv *env, jobject,
                                                                          jbyteArray data,
                                                                          jint brokenVariant) {
    if (data == nullptr)
        return nullptr;
    char hash[HASH_SIZE];
    jsize size = env->GetArrayLength(data);
    if ((brokenVariant > 0) && (size < 200 /*sizeof(union hash_state)*/)) {
        return nullptr;
    }

    jbyte *buffer = env->GetByteArrayElements(data, nullptr);
    if (buffer == nullptr)
        return nullptr;
    switch (brokenVariant) {
    case 1:
        slow_hash_broken(buffer, hash, 1);
        break;
    case 2:
        slow_hash_broken(buffer, hash, 0);
        break;
    default: // not broken
        slow_hash(buffer, (size_t)size, hash);
    }
    env->ReleaseByteArrayElements(data, buffer, JNI_ABORT); // do not update java byte[]
    jbyteArray result = env->NewByteArray(HASH_SIZE);
    if (result == nullptr)
        return nullptr;
    env->SetByteArrayRegion(result, 0, HASH_SIZE, (jbyte *)hash);
    return result;
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_getDisplayAmount(JNIEnv *env, jclass,
                                                                        jlong amount) {
    if (amount < 0) {
        throwWalletOperationFailure(env, "Negative wallet amount");
        return nullptr;
    }
    try {
        return env->NewStringUTF(
            Monero::Wallet::displayAmount(static_cast<uint64_t>(amount)).c_str());
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet amount formatting failed");
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_generatePaymentId(JNIEnv *env, jclass) {
    try {
        return env->NewStringUTF(Monero::Wallet::genPaymentId().c_str());
    } catch (...) {
        throwWalletOperationFailure(env, "Payment ID generation failed");
        return nullptr;
    }
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_isPaymentIdValid(JNIEnv *env, jclass,
                                                                         jstring payment_id) {
    if (payment_id == nullptr)
        return JNI_FALSE;
    ScopedUtfChars paymentChars(env, payment_id);
    if (paymentChars.get() == nullptr)
        return JNI_FALSE;
    try {
        return static_cast<jboolean>(Monero::Wallet::paymentIdValid(paymentChars.get()));
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_isAddressValid(JNIEnv *env, jclass,
                                                                       jstring address,
                                                                       jint networkType) {
    if (address == nullptr || !supportedNetwork(networkType))
        return JNI_FALSE;
    ScopedUtfChars addressChars(env, address);
    if (addressChars.get() == nullptr)
        return JNI_FALSE;
    try {
        return static_cast<jboolean>(Monero::Wallet::addressValid(
            addressChars.get(), static_cast<Monero::NetworkType>(networkType)));
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_getPaymentIdFromAddress(JNIEnv *env, jclass,
                                                                               jstring address,
                                                                               jint networkType) {
    if (address == nullptr || !supportedNetwork(networkType))
        return nullptr;
    ScopedUtfChars addressChars(env, address);
    if (addressChars.get() == nullptr)
        return nullptr;
    try {
        std::string payment_id = Monero::Wallet::paymentIdFromAddress(
            addressChars.get(), static_cast<Monero::NetworkType>(networkType));
        return env->NewStringUTF(payment_id.c_str());
    } catch (...) {
        return nullptr;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_getMaximumAllowedAmount(JNIEnv *env, jclass) {
    (void)env;
    return Monero::Wallet::maximumAllowedAmount();
}

JNIEXPORT void JNICALL Java_io_anonero_model_Wallet_startRefresh(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet != nullptr)
        wallet->startRefresh();
}

JNIEXPORT void JNICALL Java_io_anonero_model_Wallet_pauseRefresh(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet != nullptr)
        wallet->pauseRefresh();
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_startBackgroundSync(JNIEnv *env,
                                                                            jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;

    try {
        return static_cast<jboolean>(wallet->startBackgroundSync());
    } catch (...) {
        LOGE("startBackgroundSync failed");
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_stopBackgroundSync(JNIEnv *env,
                                                                           jobject instance,
                                                                           jstring password) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || password == nullptr)
        return JNI_FALSE;
    ScopedUtfChars passwordChars(env, password);
    if (passwordChars.get() == nullptr)
        return JNI_FALSE;
    try {
        return static_cast<jboolean>(wallet->stopBackgroundSync(passwordChars.get()));
    } catch (...) {
        LOGE("stopBackgroundSync failed");
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_refresh(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    return static_cast<jboolean>(wallet->refresh());
}

JNIEXPORT void JNICALL Java_io_anonero_model_Wallet_refreshAsync(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet != nullptr)
        wallet->refreshAsync();
}

//TODO virtual bool rescanBlockchain() = 0;

//virtual void rescanBlockchainAsync() = 0;
JNIEXPORT void JNICALL Java_io_anonero_model_Wallet_rescanBlockchainAsyncJ(JNIEnv *env,
                                                                           jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet != nullptr)
        wallet->rescanBlockchainAsync();
}

//TODO virtual void setAutoRefreshInterval(int millis) = 0;
//TODO virtual int autoRefreshInterval() const = 0;

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_createTransactionJ(
    JNIEnv *env, jobject instance, jstring dst_addr, jstring payment_id, jlong amount,
    jint mixin_count, jint priority, jint accountIndex, jobject key_images) {
    if (dst_addr == nullptr || payment_id == nullptr)
        return 0;
    if (amount <= 0 || mixin_count < 0 || accountIndex < 0 || priority < 0 || priority > 3) {
        return 0;
    }
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;

    ScopedUtfChars dstChars(env, dst_addr);
    ScopedUtfChars paymentChars(env, payment_id);
    if (dstChars.get() == nullptr || paymentChars.get() == nullptr)
        return 0;

    try {
        std::set<std::string> _key_images;
        if (!java2cpp_set(env, key_images, _key_images)) {
            LOGE("createTransactionJ: key images unavailable");
            return 0;
        }
        Monero::PendingTransaction::Priority _priority =
            static_cast<Monero::PendingTransaction::Priority>(priority);
        Monero::PendingTransaction *tx = wallet->createTransaction(
            dstChars.get(), paymentChars.get(), static_cast<uint64_t>(amount),
            static_cast<uint32_t>(mixin_count), _priority, static_cast<uint32_t>(accountIndex), {},
            _key_images);
        return reinterpret_cast<jlong>(tx);
    } catch (...) {
        // Do not log wallet2's text: it can contain address or amount fragments.
        LOGE("createTransactionJ failed");
        return 0;
    }
}

// Destination and atomic-unit amount arrays are paired by index. Both must
// convert completely before wallet2 receives the batch.
JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_createTransactionMultDestJ(
    JNIEnv *env, jobject instance, jobjectArray dst_addr, jlongArray amounts, jint mixin_count,
    jint priority, jint accountIndex, jobject key_images) {
    if (mixin_count < 0 || accountIndex < 0 || priority < 0 || priority > 3)
        return 0;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    try {
        std::vector<std::string> destinations = java2cpp_string_array(env, dst_addr);
        std::vector<uint64_t> amount_vector = java2cpp_long(env, amounts);
        if (destinations.empty() || destinations.size() != amount_vector.size()) {
            LOGE("createTransactionMultDestJ: destination/amount count mismatch");
            return 0;
        }
        for (const auto &destination : destinations) {
            if (destination.empty())
                return 0;
        }
        std::set<std::string> _key_images;
        if (!java2cpp_set(env, key_images, _key_images)) {
            LOGE("createTransactionMultDestJ: key images unavailable");
            return 0;
        }
        Monero::PendingTransaction::Priority _priority =
            static_cast<Monero::PendingTransaction::Priority>(priority);
        Monero::optional<std::vector<uint64_t>> amount_opt(amount_vector);
        Monero::PendingTransaction *tx = wallet->createTransactionMultDest(
            destinations, "", amount_opt, static_cast<uint32_t>(mixin_count), _priority,
            static_cast<uint32_t>(accountIndex), {}, _key_images);
        return reinterpret_cast<jlong>(tx);
    } catch (...) {
        LOGE("createTransactionMultDestJ failed");
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_estimateTransactionFeeJ(
    JNIEnv *env, jobject instance, jobjectArray destinations, jlongArray amounts, jint priority) {
    if (priority < 0 || priority > 3)
        return 0;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    try {
        std::vector<std::string> addresses = java2cpp_string_array(env, destinations);
        std::vector<uint64_t> amount_vector = java2cpp_long(env, amounts);
        if (addresses.empty() || addresses.size() != amount_vector.size()) {
            LOGE("estimateTransactionFeeJ: destination/amount count mismatch");
            return 0;
        }
        std::vector<std::pair<std::string, uint64_t>> dest_vector;
        dest_vector.reserve(addresses.size());
        for (size_t i = 0; i < addresses.size(); ++i) {
            if (addresses[i].empty())
                return 0;
            dest_vector.emplace_back(addresses[i], amount_vector[i]);
        }
        Monero::PendingTransaction::Priority _priority =
            static_cast<Monero::PendingTransaction::Priority>(priority);
        return checkedAtomicAmount(wallet->estimateTransactionFee(dest_vector, _priority));
    } catch (...) {
        LOGE("estimateTransactionFeeJ failed");
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_createSweepTransaction(
    JNIEnv *env, jobject instance, jstring dst_addr, jstring payment_id, jint mixin_count,
    jint priority, jint accountIndex, jobject key_images) {
    if (dst_addr == nullptr || payment_id == nullptr)
        return 0;
    if (mixin_count < 0 || accountIndex < 0 || priority < 0 || priority > 3)
        return 0;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;

    ScopedUtfChars dstChars(env, dst_addr);
    ScopedUtfChars paymentChars(env, payment_id);
    if (dstChars.get() == nullptr || paymentChars.get() == nullptr)
        return 0;

    try {
        std::set<std::string> _key_images;
        if (!java2cpp_set(env, key_images, _key_images)) {
            LOGE("createSweepTransaction: key images unavailable");
            return 0;
        }
        Monero::PendingTransaction::Priority _priority =
            static_cast<Monero::PendingTransaction::Priority>(priority);
        // An absent amount selects wallet2's sweep path. The key-image set
        // still scopes the sweep when the caller provides selected outputs.
        Monero::optional<uint64_t> empty;
        Monero::PendingTransaction *tx = wallet->createTransaction(
            dstChars.get(), paymentChars.get(), empty, static_cast<uint32_t>(mixin_count),
            _priority, static_cast<uint32_t>(accountIndex), {}, _key_images);
        return reinterpret_cast<jlong>(tx);
    } catch (...) {
        LOGE("createSweepTransaction failed");
        return 0;
    }
}

JNIEXPORT jlong JNICALL
Java_io_anonero_model_Wallet_createSweepUnmixableTransactionJ(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    try {
        Monero::PendingTransaction *tx = wallet->createSweepUnmixableTransaction();
        return reinterpret_cast<jlong>(tx);
    } catch (...) {
        LOGE("createSweepUnmixableTransactionJ failed");
        return 0;
    }
}

//virtual UnsignedTransaction * loadUnsignedTx(const std::string &unsigned_filename) = 0;
//virtual bool submitTransaction(const std::string &fileName) = 0;

JNIEXPORT void JNICALL Java_io_anonero_model_Wallet_disposeTransaction(JNIEnv *env,
                                                                       jobject instance,
                                                                       jobject pendingTransaction) {
    if (pendingTransaction == nullptr)
        return;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return;
    Monero::PendingTransaction *_pendingTransaction =
        getHandle<Monero::PendingTransaction>(env, pendingTransaction);
    if (_pendingTransaction != nullptr)
        wallet->disposeTransaction(_pendingTransaction);
}

//virtual bool exportKeyIexportKeyImagesmages(const std::string &filename, bool all = false) = 0;
JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_exportKeyImages(JNIEnv *env,
                                                                        jobject instance,
                                                                        jstring filename,
                                                                        jboolean all) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || filename == nullptr)
        return JNI_FALSE;
    ScopedUtfChars filenameChars(env, filename);
    if (filenameChars.get() == nullptr)
        return JNI_FALSE;
    bool result = false;
    try {
        result = wallet->exportKeyImages(filenameChars.get(), all);
    } catch (...) {
        LOGE("exportKeyImages failed");
    }
    return static_cast<jboolean>(result);
}

//virtual bool importKeyImages(const std::string &filename) = 0;
JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_importKeyImages(JNIEnv *env,
                                                                       jobject instance,
                                                                       jstring filename) {
    static std::atomic<bool> isImportKeyImagesLocked{false};
    bool expected = false;
    if (!isImportKeyImagesLocked.compare_exchange_strong(expected, true)) {
        return env->NewStringUTF("Import request ignored. This is a Bug. Please report it.");
    }
    ScopedAtomicFlagReset resetImportLock(isImportKeyImagesLocked);
    if (filename == nullptr) {
        return env->NewStringUTF("Import file is missing");
    }
    ScopedUtfChars inputFile(env, filename);
    if (inputFile.get() == nullptr) {
        return env->ExceptionCheck() ? nullptr : env->NewStringUTF("Import file is unavailable");
    }
    try {
        Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
        if (wallet == nullptr)
            return env->NewStringUTF("Wallet is unavailable");
        const bool success = wallet->importKeyImages(inputFile.get());
        return env->NewStringUTF(success ? "Imported" : "Key image import failed");
    } catch (...) {
        return env->NewStringUTF("Import file is unavailable");
    }
}

// virtual bool submitTransaction(const std::string &fileName) = 0;
JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_submitTransaction(JNIEnv *env,
                                                                         jobject instance,
                                                                         jstring filename) {
    if (filename == nullptr)
        return env->NewStringUTF("Transaction file is missing");
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return env->NewStringUTF("Wallet is unavailable");
    ScopedUtfChars filenameChars(env, filename);
    if (filenameChars.get() == nullptr) {
        return env->ExceptionCheck() ? nullptr
                                     : env->NewStringUTF("Transaction file is unavailable");
    }
    bool success = false;
    try {
        success = wallet->submitTransaction(filenameChars.get());
    } catch (...) {
        success = false;
    }
    return env->NewStringUTF(success ? "Transaction submitted!" : "Transaction submission failed");
}

//virtual bool exportOutputs(const std::string &filename, bool all = false) = 0;
JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_exportOutputs(JNIEnv *env, jobject instance,
                                                                      jstring filename,
                                                                      jboolean all) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || filename == nullptr)
        return JNI_FALSE;
    ScopedUtfChars filenameChars(env, filename);
    if (filenameChars.get() == nullptr)
        return JNI_FALSE;
    bool result = false;
    try {
        result = wallet->exportOutputs(filenameChars.get(), all);
    } catch (...) {
        LOGE("exportOutputs failed");
    }
    return static_cast<jboolean>(result);
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_hasUnknownKeyImages(JNIEnv *env,
                                                                            jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    return static_cast<jboolean>(wallet->hasUnknownKeyImages());
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_viewOnlyBalance(JNIEnv *env,
                                                                     jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        throwWalletOperationFailure(env, "Wallet balance unavailable");
        return 0;
    }
    try {
        return checkedAtomicAmount(wallet->viewOnlyBalance(0));
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet balance unavailable");
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_viewOnlyBalanceFor(JNIEnv *env,
                                                                        jobject instance,
                                                                        jint accountIndex) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || accountIndex < 0) {
        throwWalletOperationFailure(env, "Wallet balance unavailable");
        return 0;
    }
    try {
        return checkedAtomicAmount(wallet->viewOnlyBalance(static_cast<uint32_t>(accountIndex)));
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet balance unavailable");
        return 0;
    }
}

//virtual bool importOutputs(const std::string &filename) = 0;
JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_importOutputs(JNIEnv *env, jobject instance,
                                                                     jstring filename) {
    if (filename == nullptr)
        return env->NewStringUTF("Outputs file is missing");
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return env->NewStringUTF("Wallet is unavailable");
    ScopedUtfChars filenameChars(env, filename);
    if (filenameChars.get() == nullptr) {
        return env->ExceptionCheck() ? nullptr : env->NewStringUTF("Outputs file is unavailable");
    }
    bool success = false;
    try {
        success = wallet->importOutputs(filenameChars.get());
    } catch (...) {
        success = false;
    }
    return env->NewStringUTF(success ? "Imported" : "Outputs import failed");
}

// Reloads the unsigned file from disk and signs whatever is there now. The reviewed-object
// path is UnsignedTransaction.signJ, which signs the object the user actually saw.
JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_signAndExportJ(JNIEnv *env, jobject instance,
                                                                      jstring input_file,
                                                                      jstring output_file) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        return env->NewStringUTF("Wallet is unavailable");
    }
    if (input_file == nullptr || output_file == nullptr) {
        return env->NewStringUTF("Unsigned/signed transaction path is missing");
    }
    ScopedUtfChars inputChars(env, input_file);
    ScopedUtfChars outputChars(env, output_file);
    if (inputChars.get() == nullptr || outputChars.get() == nullptr) {
        return env->ExceptionCheck() ? nullptr
                                     : env->NewStringUTF("Transaction path is unavailable");
    }
    bool success = false;
    const char *error = "Transaction signing failed";
    try {
        std::unique_ptr<Monero::UnsignedTransaction> tx(wallet->loadUnsignedTx(inputChars.get()));
        if (!tx) {
            error = "Could not load unsigned transaction";
        } else {
            success = tx->sign(outputChars.get());
            if (!success)
                error = "Transaction signing failed";
        }
    } catch (...) {
        error = "Transaction signing failed";
    }
    return env->NewStringUTF(success ? "Signed" : error);
}
JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_loadUnsignedTx(JNIEnv *env, jobject instance,
                                                                    jstring input_file) {
    if (input_file == nullptr)
        return 0;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    ScopedUtfChars inputChars(env, input_file);
    if (inputChars.get() == nullptr)
        return 0;
    Monero::UnsignedTransaction *tx = nullptr;
    try {
        tx = wallet->loadUnsignedTx(inputChars.get());
    } catch (...) {
        LOGE("loadUnsignedTx: native load failed");
    }
    return reinterpret_cast<jlong>(tx);
}

// History and coins are borrowed from the live wallet. Kotlin materializes
// snapshots through the refresh exports while the owning wallet is still open.
JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_getHistoryJ(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    return reinterpret_cast<jlong>(wallet->history());
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_getCoinsJ(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    return reinterpret_cast<jlong>(wallet->coins());
}

// Snapshot conversion is atomic: never publish an apparently complete partial list.
static void throwSnapshotFailure(JNIEnv *env) {
    if (env->ExceptionCheck())
        return;
    jclass failure = env->FindClass("java/lang/IllegalStateException");
    if (failure == nullptr)
        return;
    env->ThrowNew(failure, "Native wallet snapshot unavailable");
    env->DeleteLocalRef(failure);
}

jobject newCoinsInfo(JNIEnv *env, Monero::CoinsInfo *info) {
    if (info == nullptr)
        return nullptr;
    // Keep this signature in sync with io.anonero.model.CoinsInfo's primary constructor.
    // clang-format off
    jmethodID c = env->GetMethodID(class_CoinsInfo, "<init>", "(JZLjava/lang/String;JLjava/lang/String;Ljava/lang/String;ZJZIIJLjava/lang/String;Ljava/lang/String;Z)V");
    // clang-format on
    if (c == nullptr || env->ExceptionCheck())
        return nullptr;
    jstring _key_image = env->NewStringUTF(info->keyImage().c_str());
    ScopedLocalRef _key_imageRef(env, _key_image);
    if (_key_image == nullptr || env->ExceptionCheck())
        return nullptr;
    jstring _pub_key = env->NewStringUTF(info->pubKey().c_str());
    ScopedLocalRef _pub_keyRef(env, _pub_key);
    if (_pub_key == nullptr || env->ExceptionCheck())
        return nullptr;
    jstring _hash = env->NewStringUTF(info->hash().c_str());
    ScopedLocalRef _hashRef(env, _hash);
    if (_hash == nullptr || env->ExceptionCheck())
        return nullptr;
    jstring _address = env->NewStringUTF(info->address().c_str());
    ScopedLocalRef _addressRef(env, _address);
    if (_address == nullptr || env->ExceptionCheck())
        return nullptr;
    jstring _address_label = env->NewStringUTF(info->addressLabel().c_str());
    ScopedLocalRef _address_labelRef(env, _address_label);
    if (_address_label == nullptr || env->ExceptionCheck())
        return nullptr;
    jobject result = env->NewObject(
        class_CoinsInfo, c, static_cast<jlong>(info->globalOutputIndex()), info->spent(),
        _key_image, checkedAtomicAmount(info->amount()), _hash, _pub_key, info->frozen(),
        static_cast<jlong>(info->internalOutputIndex()), info->unlocked(),
        static_cast<jint>(info->subaddrAccount()), static_cast<jint>(info->subaddrIndex()),
        static_cast<jlong>(info->blockHeight()), _address, _address_label, info->keyImageKnown());
    if (env->ExceptionCheck())
        return nullptr;
    return result;
}

jobject coins_cpp2java(JNIEnv *env, const std::vector<Monero::CoinsInfo *> &vector) {

    jmethodID java_util_ArrayList_ = env->GetMethodID(class_ArrayList, "<init>", "(I)V");
    if (java_util_ArrayList_ == nullptr || env->ExceptionCheck())
        return nullptr;
    jmethodID java_util_ArrayList_add =
        env->GetMethodID(class_ArrayList, "add", "(Ljava/lang/Object;)Z");
    if (java_util_ArrayList_ == nullptr || java_util_ArrayList_add == nullptr ||
        env->ExceptionCheck())
        return nullptr;

    jobject arrayList =
        env->NewObject(class_ArrayList, java_util_ArrayList_, static_cast<jint>(vector.size()));
    if (arrayList == nullptr || env->ExceptionCheck())
        return nullptr;
    for (Monero::CoinsInfo *s : vector) {
        jobject info = newCoinsInfo(env, s);
        if (info == nullptr || env->ExceptionCheck()) {
            env->DeleteLocalRef(arrayList);
            return nullptr;
        }
        env->CallBooleanMethod(arrayList, java_util_ArrayList_add, info);
        env->DeleteLocalRef(info);
        if (env->ExceptionCheck()) {
            env->DeleteLocalRef(arrayList);
            return nullptr;
        }
    }
    return arrayList;
}

JNIEXPORT jint JNICALL Java_io_anonero_model_Coins_getCount(JNIEnv *env, jobject instance) {
    Monero::Coins *coins = getHandle<Monero::Coins>(env, instance);
    return coins == nullptr ? 0 : coins->count();
}

JNIEXPORT jobject JNICALL Java_io_anonero_model_Coins_refreshJ(JNIEnv *env, jobject instance) {
    Monero::Coins *coins = getHandle<Monero::Coins>(env, instance);
    if (coins == nullptr) {
        throwSnapshotFailure(env);
        return nullptr;
    }
    try {
        coins->refresh();
        jobject snapshot = coins_cpp2java(env, coins->getAll());
        if (snapshot == nullptr)
            throwSnapshotFailure(env);
        return snapshot;
    } catch (...) {
        throwSnapshotFailure(env);
        return nullptr;
    }
}

JNIEXPORT void JNICALL Java_io_anonero_model_Coins_setFrozenJ(JNIEnv *env, jobject instance,
                                                              jstring public_key) {
    if (public_key == nullptr)
        return;
    Monero::Coins *coins = getHandle<Monero::Coins>(env, instance);
    if (coins == nullptr)
        return;
    ScopedUtfChars keyChars(env, public_key);
    if (keyChars.get() == nullptr)
        return;
    try {
        coins->setFrozen(std::string(keyChars.get()));
    } catch (...) {
        LOGE("Coins.setFrozen failed");
    }
}

JNIEXPORT void JNICALL Java_io_anonero_model_Coins_thawJ(JNIEnv *env, jobject instance,
                                                         jstring public_key) {
    if (public_key == nullptr)
        return;
    Monero::Coins *coins = getHandle<Monero::Coins>(env, instance);
    if (coins == nullptr)
        return;
    ScopedUtfChars keyChars(env, public_key);
    if (keyChars.get() == nullptr)
        return;
    try {
        coins->thaw(std::string(keyChars.get()));
    } catch (...) {
        LOGE("Coins.thaw failed");
    }
}

//virtual AddressBook * addressBook() const = 0;

JNIEXPORT jlong JNICALL Java_io_anonero_model_Wallet_setListenerJ(JNIEnv *env, jobject instance,
                                                                  jobject javaListener) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;

    auto *installed = getHandle<MyWalletListener>(env, instance, "listenerHandle");
    try {
        if (installed != nullptr) {
            return installed->replaceJavaListener(env, javaListener)
                       ? reinterpret_cast<jlong>(installed)
                       : 0;
        }
        if (javaListener == nullptr)
            return 0;

        auto listener = std::unique_ptr<MyWalletListener>(new (std::nothrow) MyWalletListener);
        if (!listener || !listener->replaceJavaListener(env, javaListener))
            return 0;
        // First installation occurs during wallet startup, before enabling refresh.
        // The pinned wallet2 setter only assigns the listener pointer.
        try {
            wallet->setListener(listener.get());
        } catch (...) {
            listener->releaseJavaListener(env);
            throw;
        }
        return reinterpret_cast<jlong>(listener.release());
    } catch (...) {
        LOGE("Wallet listener setup failed");
        return 0;
    }
}

JNIEXPORT jint JNICALL Java_io_anonero_model_Wallet_getDefaultMixin(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    return wallet == nullptr ? 0 : wallet->defaultMixin();
}

JNIEXPORT void JNICALL Java_io_anonero_model_Wallet_setDefaultMixin(JNIEnv *env, jobject instance,
                                                                    jint mixin) {
    if (mixin < 0)
        return;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return;
    wallet->setDefaultMixin(mixin);
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_setUserNote(JNIEnv *env, jobject instance,
                                                                    jstring txid, jstring note) {
    if (txid == nullptr || note == nullptr)
        return JNI_FALSE;
    ScopedUtfChars txidChars(env, txid);
    ScopedUtfChars noteChars(env, note);
    if (txidChars.get() == nullptr || noteChars.get() == nullptr)
        return JNI_FALSE;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    try {
        return static_cast<jboolean>(wallet->setUserNote(txidChars.get(), noteChars.get()));
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_getUserNote(JNIEnv *env, jobject instance,
                                                                   jstring txid) {
    if (txid == nullptr)
        return nullptr;
    ScopedUtfChars txidChars(env, txid);
    if (txidChars.get() == nullptr)
        return nullptr;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return nullptr;
    try {
        return env->NewStringUTF(wallet->getUserNote(txidChars.get()).c_str());
    } catch (...) {
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_getTxKey(JNIEnv *env, jobject instance,
                                                                jstring txid) {
    if (txid == nullptr)
        return nullptr;
    ScopedUtfChars txidChars(env, txid);
    if (txidChars.get() == nullptr)
        return nullptr;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return nullptr;
    try {
        return env->NewStringUTF(wallet->getTxKey(txidChars.get()).c_str());
    } catch (...) {
        return nullptr;
    }
}

//virtual void addSubaddressAccount(const std::string& label) = 0;
JNIEXPORT void JNICALL Java_io_anonero_model_Wallet_addAccount(JNIEnv *env, jobject instance,
                                                               jstring label) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        throwWalletOperationFailure(env, "Wallet address operation unavailable");
        return;
    }
    ScopedUtfChars labelChars(env, label);
    if (label != nullptr && labelChars.get() == nullptr) {
        throwWalletOperationFailure(env, "Wallet address label unavailable");
        return;
    }
    try {
        const std::string text(label == nullptr ? "" : labelChars.get());
        const auto before = wallet->numSubaddressAccounts();
        if (before >= static_cast<size_t>(std::numeric_limits<jint>::max())) {
            throwWalletOperationFailure(env, "Wallet account count exceeds Android range");
            return;
        }
        wallet->addSubaddressAccount(text);
        if (wallet->numSubaddressAccounts() != before + 1)
            throwWalletOperationFailure(env, "Wallet account creation failed");
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet address operation failed");
    }
}

//virtual std::string getSubaddressLabel(uint32_t accountIndex, uint32_t addressIndex) const = 0;
JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_getSubaddressLabel(JNIEnv *env,
                                                                          jobject instance,
                                                                          jint accountIndex,
                                                                          jint addressIndex) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || accountIndex < 0 || addressIndex < 0) {
        throwWalletOperationFailure(env, "Wallet address operation unavailable");
        return nullptr;
    }
    try {
        const auto label = wallet->getSubaddressLabel(static_cast<uint32_t>(accountIndex),
                                                      static_cast<uint32_t>(addressIndex));
        if (wallet->status() != Monero::Wallet::Status_Ok) {
            throwWalletOperationFailure(env, "Wallet address label unavailable");
            return nullptr;
        }
        return env->NewStringUTF(label.c_str());
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet address operation failed");
        return nullptr;
    }
}

//virtual void setSubaddressLabel(uint32_t accountIndex, uint32_t addressIndex, const std::string &label) = 0;
JNIEXPORT void JNICALL Java_io_anonero_model_Wallet_setSubaddressLabel(
    JNIEnv *env, jobject instance, jint accountIndex, jint addressIndex, jstring label) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || accountIndex < 0 || addressIndex < 0) {
        throwWalletOperationFailure(env, "Wallet address operation unavailable");
        return;
    }
    ScopedUtfChars labelChars(env, label);
    if (label != nullptr && labelChars.get() == nullptr) {
        throwWalletOperationFailure(env, "Wallet address label unavailable");
        return;
    }
    try {
        const std::string text(label == nullptr ? "" : labelChars.get());
        const auto major = static_cast<uint32_t>(accountIndex);
        const auto minor = static_cast<uint32_t>(addressIndex);
        wallet->setSubaddressLabel(major, minor, text);
        // The label getter clears the previous wallet2 status before reading.
        if (wallet->status() != Monero::Wallet::Status_Ok ||
            wallet->getSubaddressLabel(major, minor) != text ||
            wallet->status() != Monero::Wallet::Status_Ok)
            throwWalletOperationFailure(env, "Wallet address label change failed");
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet address operation failed");
    }
}

// virtual size_t numSubaddressAccounts() const = 0;
JNIEXPORT jint JNICALL Java_io_anonero_model_Wallet_getNumAccounts(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        throwWalletOperationFailure(env, "Wallet address operation unavailable");
        return 0;
    }
    try {
        const auto count = wallet->numSubaddressAccounts();
        if (count > static_cast<size_t>(std::numeric_limits<jint>::max())) {
            throwWalletOperationFailure(env, "Wallet address count exceeds Android range");
            return 0;
        }
        return static_cast<jint>(count);
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet address operation failed");
        return 0;
    }
}

//virtual size_t numSubaddresses(uint32_t accountIndex) const = 0;
JNIEXPORT jint JNICALL Java_io_anonero_model_Wallet_getNumSubaddresses(JNIEnv *env,
                                                                       jobject instance,
                                                                       jint accountIndex) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || accountIndex < 0) {
        throwWalletOperationFailure(env, "Wallet address operation unavailable");
        return 0;
    }
    try {
        const auto count = wallet->numSubaddresses(static_cast<uint32_t>(accountIndex));
        if (count > static_cast<size_t>(std::numeric_limits<jint>::max())) {
            throwWalletOperationFailure(env, "Wallet address count exceeds Android range");
            return 0;
        }
        return static_cast<jint>(count);
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet address operation failed");
        return 0;
    }
}

//virtual void addSubaddress(uint32_t accountIndex, const std::string &label) = 0;
JNIEXPORT void JNICALL Java_io_anonero_model_Wallet_addSubaddress(JNIEnv *env, jobject instance,
                                                                  jint accountIndex,
                                                                  jstring label) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || accountIndex < 0) {
        throwWalletOperationFailure(env, "Wallet address operation unavailable");
        return;
    }
    ScopedUtfChars labelChars(env, label);
    if (label != nullptr && labelChars.get() == nullptr) {
        throwWalletOperationFailure(env, "Wallet address label unavailable");
        return;
    }
    try {
        const std::string text(label == nullptr ? "" : labelChars.get());
        wallet->addSubaddress(static_cast<uint32_t>(accountIndex), text);
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet address operation failed");
    }
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_Wallet_signMessageJ(JNIEnv *env, jobject instance,
                                                                    jbyteArray message,
                                                                    jbyteArray address) {
    auto *wallet = getHandle<Monero::Wallet>(env, instance);
    if (env->ExceptionCheck())
        return nullptr;
    try {
        std::string addressBytes;
        std::string messageBytes;
        // wallet2 treats an empty address as an instruction to use account zero.
        if (wallet == nullptr || wallet->watchOnly() ||
            !java2cpp_bytes(env, address, addressBytes) || addressBytes.empty() ||
            !java2cpp_bytes(env, message, messageBytes) || messageBytes.empty())
            return env->ExceptionCheck() ? nullptr : env->NewStringUTF("");
        return env->NewStringUTF(wallet->signMessage(messageBytes, addressBytes).c_str());
    } catch (...) {
        LOGE("signMessage failed");
        return env->ExceptionCheck() ? nullptr : env->NewStringUTF("");
    }
}

JNIEXPORT jboolean JNICALL Java_io_anonero_model_Wallet_verifySignedMessageJ(
    JNIEnv *env, jobject instance, jbyteArray message, jbyteArray address, jbyteArray signature) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    try {
        std::string messageBytes;
        std::string addressBytes;
        std::string signatureBytes;
        if (!java2cpp_bytes(env, message, messageBytes) ||
            !java2cpp_bytes(env, address, addressBytes) ||
            !java2cpp_bytes(env, signature, signatureBytes))
            return JNI_FALSE;
        return static_cast<jboolean>(
            wallet->verifySignedMessage(messageBytes, addressBytes, signatureBytes));
    } catch (...) {
        LOGE("verifySignedMessage failed");
        return JNI_FALSE;
    }
}

//virtual bool parse_uri(const std::string &uri, std::string &address, std::string &payment_id, uint64_t &tvAmount, std::string &tx_description, std::string &recipient_name, std::vector<std::string> &unknown_parameters, std::string &error) = 0;
//virtual bool rescanSpent() = 0;

JNIEXPORT jint JNICALL Java_io_anonero_model_TransactionHistory_getCount(JNIEnv *env,
                                                                         jobject instance) {
    Monero::TransactionHistory *history = getHandle<Monero::TransactionHistory>(env, instance);
    return history == nullptr ? 0 : history->count();
}

// Keep in sync with Transfer(Long amount, String? address).
jobject newTransferInstance(JNIEnv *env, uint64_t amount, const std::string &address) {
    jmethodID c = env->GetMethodID(class_Transfer, "<init>", "(JLjava/lang/String;)V");
    if (c == nullptr || env->ExceptionCheck())
        return nullptr;
    jstring _address = env->NewStringUTF(address.c_str());
    ScopedLocalRef _addressRef(env, _address);
    if (_address == nullptr || env->ExceptionCheck())
        return nullptr;
    jobject transfer = env->NewObject(class_Transfer, c, checkedAtomicAmount(amount), _address);
    if (env->ExceptionCheck())
        return nullptr;
    return transfer;
}

jobject newTransferList(JNIEnv *env, Monero::TransactionInfo *info) {
    if (info == nullptr)
        return nullptr;
    const std::vector<Monero::TransactionInfo::Transfer> &transfers = info->transfers();
    if (transfers.empty()) { // don't create empty Lists
        return nullptr;
    }
    // make new ArrayList
    jmethodID java_util_ArrayList_ = env->GetMethodID(class_ArrayList, "<init>", "(I)V");
    if (java_util_ArrayList_ == nullptr || env->ExceptionCheck())
        return nullptr;
    jmethodID java_util_ArrayList_add =
        env->GetMethodID(class_ArrayList, "add", "(Ljava/lang/Object;)Z");
    if (java_util_ArrayList_ == nullptr || java_util_ArrayList_add == nullptr ||
        env->ExceptionCheck())
        return nullptr;
    jobject result =
        env->NewObject(class_ArrayList, java_util_ArrayList_, static_cast<jint>(transfers.size()));
    if (result == nullptr || env->ExceptionCheck())
        return nullptr;
    // create Transfer objects and stick them in the List
    for (const Monero::TransactionInfo::Transfer &s : transfers) {
        jobject element = newTransferInstance(env, s.amount, s.address);
        if (element == nullptr || env->ExceptionCheck()) {
            env->DeleteLocalRef(result);
            return nullptr;
        }
        env->CallBooleanMethod(result, java_util_ArrayList_add, element);
        env->DeleteLocalRef(element);
        if (env->ExceptionCheck()) {
            env->DeleteLocalRef(result);
            return nullptr;
        }
    }
    return result;
}

// Keep this signature and argument order in sync with TransactionInfo's primary constructor.
jobject newTransactionInfo(JNIEnv *env, Monero::TransactionInfo *info) {
    if (info == nullptr)
        return nullptr;
    jmethodID c = env->GetMethodID(
        class_TransactionInfo, "<init>",
        "(IZZJJJLjava/lang/String;JLjava/lang/String;IIJLjava/lang/String;Ljava/util/List;)V");
    if (c == nullptr || env->ExceptionCheck())
        return nullptr;
    jobject transfers = newTransferList(env, info);
    ScopedLocalRef transfersRef(env, transfers);
    if (env->ExceptionCheck() || (transfers == nullptr && !info->transfers().empty()))
        return nullptr;
    jstring _hash = env->NewStringUTF(info->hash().c_str());
    ScopedLocalRef _hashRef(env, _hash);
    if (_hash == nullptr || env->ExceptionCheck())
        return nullptr;
    jstring _paymentId = env->NewStringUTF(info->paymentId().c_str());
    ScopedLocalRef _paymentIdRef(env, _paymentId);
    if (_paymentId == nullptr || env->ExceptionCheck())
        return nullptr;
    jstring _label = env->NewStringUTF(info->label().c_str());
    ScopedLocalRef _labelRef(env, _label);
    if (_label == nullptr || env->ExceptionCheck())
        return nullptr;
    uint32_t subaddrIndex = 0;
    if (info->direction() == Monero::TransactionInfo::Direction_In) {
        const std::set<uint32_t> indices = info->subaddrIndex();
        if (!indices.empty())
            subaddrIndex = *indices.begin();
    }
    jobject result = env->NewObject(
        class_TransactionInfo, c, info->direction(), info->isPending(), info->isFailed(),
        checkedAtomicAmount(info->amount()), checkedAtomicAmount(info->fee()),
        static_cast<jlong>(info->blockHeight()), _hash, static_cast<jlong>(info->timestamp()),
        _paymentId, static_cast<jint>(info->subaddrAccount()), static_cast<jint>(subaddrIndex),
        static_cast<jlong>(info->confirmations()), _label, transfers);
    if (env->ExceptionCheck())
        return nullptr;
    return result;
}

jobject cpp2java(JNIEnv *env, const std::vector<Monero::TransactionInfo *> &vector) {

    jmethodID java_util_ArrayList_ = env->GetMethodID(class_ArrayList, "<init>", "(I)V");
    if (java_util_ArrayList_ == nullptr || env->ExceptionCheck())
        return nullptr;
    jmethodID java_util_ArrayList_add =
        env->GetMethodID(class_ArrayList, "add", "(Ljava/lang/Object;)Z");
    if (java_util_ArrayList_ == nullptr || java_util_ArrayList_add == nullptr ||
        env->ExceptionCheck())
        return nullptr;

    jobject arrayList =
        env->NewObject(class_ArrayList, java_util_ArrayList_, static_cast<jint>(vector.size()));
    if (arrayList == nullptr || env->ExceptionCheck())
        return nullptr;
    for (Monero::TransactionInfo *s : vector) {
        jobject info = newTransactionInfo(env, s);
        if (info == nullptr || env->ExceptionCheck()) {
            env->DeleteLocalRef(arrayList);
            return nullptr;
        }
        env->CallBooleanMethod(arrayList, java_util_ArrayList_add, info);
        env->DeleteLocalRef(info);
        if (env->ExceptionCheck()) {
            env->DeleteLocalRef(arrayList);
            return nullptr;
        }
    }
    return arrayList;
}

JNIEXPORT jobject JNICALL Java_io_anonero_model_TransactionHistory_refreshJ(JNIEnv *env,
                                                                            jobject instance) {
    Monero::TransactionHistory *history = getHandle<Monero::TransactionHistory>(env, instance);
    if (history == nullptr) {
        throwSnapshotFailure(env);
        return nullptr;
    }
    try {
        history->refresh();
        jobject snapshot = cpp2java(env, history->getAll());
        if (snapshot == nullptr)
            throwSnapshotFailure(env);
        return snapshot;
    } catch (...) {
        throwSnapshotFailure(env);
        return nullptr;
    }
}

static void throwTransactionReviewFailure(JNIEnv *env) {
    throwWalletOperationFailure(env, "Native transaction review failed");
}

JNIEXPORT jint JNICALL Java_io_anonero_model_PendingTransaction_getStatusJ(JNIEnv *env,
                                                                           jobject instance) {
    Monero::PendingTransaction *tx = getHandle<Monero::PendingTransaction>(env, instance);
    if (tx == nullptr)
        return static_cast<jint>(Monero::PendingTransaction::Status_Error);
    try {
        return tx->status();
    } catch (...) {
        return static_cast<jint>(Monero::PendingTransaction::Status_Critical);
    }
}

JNIEXPORT jstring JNICALL
Java_io_anonero_model_PendingTransaction_getErrorString(JNIEnv *env, jobject instance) {
    Monero::PendingTransaction *tx = getHandle<Monero::PendingTransaction>(env, instance);
    if (tx == nullptr)
        return nullptr;
    try {
        return env->NewStringUTF(tx->errorString().c_str());
    } catch (...) {
        throwTransactionReviewFailure(env);
        return nullptr;
    }
}

// commit transaction or save to file if filename is provided.
JNIEXPORT jboolean JNICALL Java_io_anonero_model_PendingTransaction_commit(JNIEnv *env,
                                                                           jobject instance,
                                                                           jstring filename,
                                                                           jboolean overwrite) {
    Monero::PendingTransaction *tx = getHandle<Monero::PendingTransaction>(env, instance);
    if (tx == nullptr || filename == nullptr)
        return JNI_FALSE;
    ScopedUtfChars filenameChars(env, filename);
    if (filenameChars.get() == nullptr)
        return JNI_FALSE;
    try {
        return static_cast<jboolean>(tx->commit(filenameChars.get(), overwrite));
    } catch (...) {
        LOGE("PendingTransaction.commit failed");
        return JNI_FALSE;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_PendingTransaction_getAmount(JNIEnv *env,
                                                                           jobject instance) {
    Monero::PendingTransaction *tx = getHandle<Monero::PendingTransaction>(env, instance);
    try {
        return tx == nullptr ? 0 : checkedAtomicAmount(tx->amount());
    } catch (...) {
        throwTransactionReviewFailure(env);
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_PendingTransaction_getDust(JNIEnv *env,
                                                                         jobject instance) {
    Monero::PendingTransaction *tx = getHandle<Monero::PendingTransaction>(env, instance);
    try {
        return tx == nullptr ? 0 : checkedAtomicAmount(tx->dust());
    } catch (...) {
        throwTransactionReviewFailure(env);
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_PendingTransaction_getFee(JNIEnv *env,
                                                                        jobject instance) {
    Monero::PendingTransaction *tx = getHandle<Monero::PendingTransaction>(env, instance);
    try {
        return tx == nullptr ? 0 : checkedAtomicAmount(tx->fee());
    } catch (...) {
        throwTransactionReviewFailure(env);
        return 0;
    }
}

// Unsigned transaction objects are loaded for review and released through
// Wallet.disposeUnsignedTransaction after signing or abandoning the review.

JNIEXPORT jint JNICALL Java_io_anonero_model_UnsignedTransaction_getStatusJ(JNIEnv *env,
                                                                            jobject instance) {
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, instance);
    if (tx == nullptr)
        return static_cast<jint>(Monero::UnsignedTransaction::Status_Critical);
    try {
        return tx->status();
    } catch (...) {
        return static_cast<jint>(Monero::UnsignedTransaction::Status_Critical);
    }
}

JNIEXPORT jstring JNICALL
Java_io_anonero_model_UnsignedTransaction_getErrorString(JNIEnv *env, jobject instance) {
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, instance);
    if (tx == nullptr)
        return nullptr;
    try {
        return env->NewStringUTF(tx->errorString().c_str());
    } catch (...) {
        throwTransactionReviewFailure(env);
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_UnsignedTransaction_getAddress(JNIEnv *env,
                                                                               jobject instance) {
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, instance);
    if (tx == nullptr)
        return env->NewStringUTF("");

    try {
        std::vector<std::string> arr = tx->recipientAddress();
        if (arr.empty()) // size_t: "0 > size() - 1" underflowed on empty input and never fired
            return env->NewStringUTF("");

        return env->NewStringUTF(arr[0].c_str());
    } catch (...) {
        throwTransactionReviewFailure(env);
        return nullptr;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_UnsignedTransaction_getAmount(JNIEnv *env,
                                                                            jobject instance) {
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, instance);
    if (tx == nullptr)
        return 0;
    try {
        std::vector<uint64_t> arr = tx->amount();
        if (arr.empty()) // size_t: "0 > size() - 1" underflowed on empty input and never fired
            return 0;
        return checkedAtomicAmount(arr[0]);
    } catch (...) {
        throwTransactionReviewFailure(env);
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_UnsignedTransaction_getFee(JNIEnv *env,
                                                                         jobject instance) {
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, instance);
    if (tx == nullptr)
        return 0;
    try {
        std::vector<uint64_t> arr = tx->fee();
        if (arr.empty()) // size_t: "0 > size() - 1" underflowed on empty input and never fired
            return 0;
        return checkedAtomicAmount(arr[0]);
    } catch (...) {
        throwTransactionReviewFailure(env);
        return 0;
    }
}

// Despite the historical JNI name, this accessor returns the first payment ID.
JNIEXPORT jstring JNICALL
Java_io_anonero_model_UnsignedTransaction_getFirstTxIdJ(JNIEnv *env, jobject instance) {
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, instance);
    if (tx == nullptr)
        return nullptr;
    try {
        std::vector<std::string> txids = tx->paymentId();
        if (!txids.empty())
            return env->NewStringUTF(txids.front().c_str());
        else
            return nullptr;
    } catch (...) {
        throwTransactionReviewFailure(env);
        return nullptr;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_UnsignedTransaction_getTxCount(JNIEnv *env,
                                                                             jobject instance) {
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, instance);
    try {
        return tx == nullptr ? 0 : static_cast<jlong>(tx->txCount());
    } catch (...) {
        throwTransactionReviewFailure(env);
        return 0;
    }
}

// wallet2 builds this summary at load time from splitted_dsts, the outputs
// used by sign(). The review screen uses this summary for the full loaded set.
JNIEXPORT jstring JNICALL
Java_io_anonero_model_UnsignedTransaction_confirmationMessageJ(JNIEnv *env, jobject instance) {
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, instance);
    if (tx == nullptr)
        return env->NewStringUTF("");
    try {
        return env->NewStringUTF(tx->confirmationMessage().c_str());
    } catch (...) {
        throwTransactionReviewFailure(env);
        return nullptr;
    }
}

// Sign the object retained for review. Reloading the path at confirmation
// time could sign a different file from the one shown to the user.
JNIEXPORT jboolean JNICALL Java_io_anonero_model_UnsignedTransaction_signJ(JNIEnv *env,
                                                                           jobject instance,
                                                                           jstring output_file) {
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, instance);
    if (tx == nullptr || output_file == nullptr)
        return JNI_FALSE;
    ScopedUtfChars outputChars(env, output_file);
    if (outputChars.get() == nullptr)
        return JNI_FALSE;
    try {
        return static_cast<jboolean>(tx->sign(outputChars.get()));
    } catch (...) {
        LOGE("UnsignedTransaction.sign failed");
        return JNI_FALSE;
    }
}

JNIEXPORT void JNICALL Java_io_anonero_model_Wallet_disposeUnsignedTransaction(JNIEnv *env, jobject,
                                                                               jobject unsignedTx) {
    if (unsignedTx == nullptr)
        return;
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, unsignedTx);
    if (tx != nullptr)
        delete tx;
}

// This accessor exposes a single ID. Use getTxCount to identify a split transaction.
JNIEXPORT jstring JNICALL Java_io_anonero_model_PendingTransaction_getFirstTxIdJ(JNIEnv *env,
                                                                                 jobject instance) {
    Monero::PendingTransaction *tx = getHandle<Monero::PendingTransaction>(env, instance);
    if (tx == nullptr)
        return nullptr;
    try {
        std::vector<std::string> txids = tx->txid();
        if (!txids.empty())
            return env->NewStringUTF(txids.front().c_str());
        else
            return nullptr;
    } catch (...) {
        throwTransactionReviewFailure(env);
        return nullptr;
    }
}

JNIEXPORT jlong JNICALL Java_io_anonero_model_PendingTransaction_getTxCount(JNIEnv *env,
                                                                            jobject instance) {
    Monero::PendingTransaction *tx = getHandle<Monero::PendingTransaction>(env, instance);
    try {
        return tx == nullptr ? 0 : static_cast<jlong>(tx->txCount());
    } catch (...) {
        throwTransactionReviewFailure(env);
        return 0;
    }
}

// Kotlin groups process-wide wallet2 logging controls under WalletManager.
JNIEXPORT void JNICALL Java_io_anonero_model_WalletManager_initLogger(
    JNIEnv *env, jclass, jstring argv0, jstring default_log_base_name) {
    if (argv0 == nullptr || default_log_base_name == nullptr)
        return;
    ScopedUtfChars argv0Chars(env, argv0);
    ScopedUtfChars baseChars(env, default_log_base_name);
    if (argv0Chars.get() == nullptr || baseChars.get() == nullptr)
        return;
    try {
        Monero::Wallet::init(argv0Chars.get(), baseChars.get());
        Monero::WalletManagerFactory::setLogLevel(-1);
    } catch (...) {
        LOGE("Native logger initialization failed");
    }
}

JNIEXPORT void JNICALL Java_io_anonero_model_WalletManager_logDebug(JNIEnv *env, jclass,
                                                                    jstring category,
                                                                    jstring message) {
    if (category == nullptr || message == nullptr)
        return;
    ScopedUtfChars categoryChars(env, category);
    ScopedUtfChars messageChars(env, message);
    if (categoryChars.get() == nullptr || messageChars.get() == nullptr)
        return;
    Monero::Wallet::debug(categoryChars.get(), messageChars.get());
}

JNIEXPORT void JNICALL Java_io_anonero_model_WalletManager_logInfo(JNIEnv *env, jclass,
                                                                   jstring category,
                                                                   jstring message) {
    if (category == nullptr || message == nullptr)
        return;
    ScopedUtfChars categoryChars(env, category);
    ScopedUtfChars messageChars(env, message);
    if (categoryChars.get() == nullptr || messageChars.get() == nullptr)
        return;
    Monero::Wallet::info(categoryChars.get(), messageChars.get());
}

JNIEXPORT void JNICALL Java_io_anonero_model_WalletManager_logWarning(JNIEnv *env, jclass,
                                                                      jstring category,
                                                                      jstring message) {
    if (category == nullptr || message == nullptr)
        return;
    ScopedUtfChars categoryChars(env, category);
    ScopedUtfChars messageChars(env, message);
    if (categoryChars.get() == nullptr || messageChars.get() == nullptr)
        return;
    Monero::Wallet::warning(categoryChars.get(), messageChars.get());
}

JNIEXPORT void JNICALL Java_io_anonero_model_WalletManager_logError(JNIEnv *env, jclass,
                                                                    jstring category,
                                                                    jstring message) {
    if (category == nullptr || message == nullptr)
        return;
    ScopedUtfChars categoryChars(env, category);
    ScopedUtfChars messageChars(env, message);
    if (categoryChars.get() == nullptr || messageChars.get() == nullptr)
        return;
    Monero::Wallet::error(categoryChars.get(), messageChars.get());
}

JNIEXPORT void JNICALL Java_io_anonero_model_WalletManager_setLogLevel(JNIEnv *env, jclass,
                                                                       jint level) {
    (void)env;
    Monero::WalletManagerFactory::setLogLevel(level);
}

JNIEXPORT jstring JNICALL Java_io_anonero_model_WalletManager_moneroVersion(JNIEnv *env, jclass) {
    return env->NewStringUTF(MONERO_VERSION);
}

#ifdef __cplusplus
}
#endif
