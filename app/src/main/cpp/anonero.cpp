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
 * Derived from Monerujo (https://github.com/m2049r/xmrwallet) and
 * modified for ANONERO. See NOTICE.
 */

#include <inttypes.h>
#include <algorithm>
#include <cstring>
#include <mutex>
#include <set>
#include <string>
#include <utility>
#include <vector>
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
 * Java_dev_uhden_* export. The static contract checker verifies export names and
 * four model constructors. Full signature and linkage checks require CI.
 *
 * - `jlong` handles encode native pointers. The wallet manager closes wallets;
 *   `getHistoryJ`/`getCoinsJ` return non-owning pointers valid only while that wallet is
 *   open. `PendingTransaction` is released through `wallet->disposeTransaction`;
 *   `loadUnsignedTx` transfers ownership to `disposeUnsignedTransaction` (direct delete).
 *   `listenerHandle` is the adapter owned and deleted by `closeJ` after confirmed close.
 *   Keep handles in process memory; never expose them to UI code.
 * - JNI_OnLoad caches global class and method IDs once for use from native callback
 *   threads. Callback targets are also global references. Each callback takes a local
 *   reference under the process-wide listener mutex, releases it, then calls Kotlin.
 * - Wallet2 calls may block on disk, network, or refresh work. A callback can arrive
 *   on a wallet2 thread and must use the JNIEnv for that thread.
 * - Errors are returned as status values, null/zero handles, or fixed wallet2 error
 *   strings. No C++ exception may cross the boundary; catch at the export and fail closed.
 * - Seeds, private keys, passwords, addresses, amounts, transaction IDs, key images,
 *   output public keys, node credentials, proxy strings, and wallet2 error strings are
 *   sensitive. Keep them out of native diagnostics; return them only through their
 *   reviewed Kotlin flow.
 */
// These helpers throw std::overflow_error. Call them only inside an export try/catch
// boundary that converts exceptions to the documented failure value.
static constexpr uint64_t maxAndroidAmount =
    static_cast<uint64_t>(std::numeric_limits<jlong>::max());

static constexpr bool fitsAndroidAmount(uint64_t amount) {
    return amount <= maxAndroidAmount;
}

static_assert(fitsAndroidAmount(maxAndroidAmount) && !fitsAndroidAmount(maxAndroidAmount + 1),
              "Wallet amounts must fit Kotlin Long");

static bool isTransactionHash(const char *value) noexcept {
    if (value == nullptr || strlen(value) != 64)
        return false;
    for (size_t i = 0; i < 64; ++i) {
        const char c = value[i];
        if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')))
            return false;
    }
    return true;
}

static jlong checkedAtomicAmount(uint64_t amount) {
    if (!fitsAndroidAmount(amount))
        throw std::overflow_error("Wallet amount exceeds Android range");
    return static_cast<jlong>(amount);
}

static jlong checkedNativeLong(uint64_t value) {
    if (!fitsAndroidAmount(value))
        throw std::overflow_error("Native wallet value exceeds Android range");
    return static_cast<jlong>(value);
}

static jint checkedNativeInt(uint32_t value) {
    if (value > static_cast<uint32_t>(std::numeric_limits<jint>::max()))
        throw std::overflow_error("Native wallet index exceeds Android range");
    return static_cast<jint>(value);
}

static jint checkedCollectionSize(size_t size) {
    if (size > static_cast<size_t>(std::numeric_limits<jint>::max()))
        throw std::overflow_error("Native wallet list exceeds Android range");
    return static_cast<jint>(size);
}

// Best-effort zeroization of temporary sensitive buffers. This does not guarantee
// erasure of copies held by wallet2, Kotlin, the JVM heap, or swap.
static void wipeMemory(void *data, size_t size) noexcept {
    volatile unsigned char *bytes = static_cast<volatile unsigned char *>(data);
    while (size-- > 0)
        *bytes++ = 0;
}

// Best-effort RAII wrappers for temporary sensitive native buffers. Copying a
// WipedString or moving raw secret data out of it is intentionally disabled.
class ScopedMemoryWipe {
  public:
    ScopedMemoryWipe(void *data, size_t size) noexcept : data_(data), size_(size) {}
    ~ScopedMemoryWipe() noexcept { wipeMemory(data_, size_); }

    ScopedMemoryWipe(const ScopedMemoryWipe &) = delete;
    ScopedMemoryWipe &operator=(const ScopedMemoryWipe &) = delete;

  private:
    void *data_;
    size_t size_;
};

class WipedString {
  public:
    WipedString() = default;
    explicit WipedString(const char *value) : value_(value == nullptr ? "" : value) {}
    ~WipedString() noexcept { wipeMemory(value_.data(), value_.size()); }

    WipedString(const WipedString &) = delete;
    WipedString &operator=(const WipedString &) = delete;

    const std::string &get() const noexcept { return value_; }
    std::string &mutableValue() noexcept { return value_; }

  private:
    std::string value_;
};

// Class/method IDs are initialized once in JNI_OnLoad. _listenerMutex is process-wide
// for listener-target swaps and local callback-reference acquisition.
static JavaVM *cachedJVM;
static jclass class_ArrayList;
static jclass class_WalletListener;
static jclass class_TransactionInfo;
static jclass class_Transfer;
static jclass class_WalletStatus;
static jclass class_CoinsInfo;
static jmethodID method_WalletListener_updated;
static jmethodID method_WalletListener_refreshed;
static jmethodID method_WalletListener_newBlock;
static jmethodID method_WalletListener_unconfirmedMoneyReceived;
std::mutex _listenerMutex;
// Set only after a successful nonempty manager daemon update and cleared by the
// nonblocking revocation export. Manager-level RPC/DNS exports fail closed while false.
static std::atomic<bool> managerDaemonAuthorized{false};

// Consumes the local reference, clears lookup exceptions, and returns null on failure so
// JNI_OnLoad can clean up every cached reference and fail closed.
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
    if (jvm == nullptr)
        return JNI_ERR;
    if (cachedJVM != nullptr)
        return JNI_VERSION_1_6;
    // Native wallet2 logging is independent of Kotlin's logging and stealth policy.
    // Never rely on an upstream default before the first wallet operation.
    try {
        Monero::WalletManagerFactory::setLogLevel(-1);
    } catch (...) {
        return JNI_ERR;
    }
    JNIEnv *jenv = nullptr;
    if (jvm->GetEnv(reinterpret_cast<void **>(&jenv), JNI_VERSION_1_6) != JNI_OK ||
        jenv == nullptr) {
        return JNI_ERR;
    }
    cachedJVM = jvm;

    class_ArrayList = cacheGlobalClass(jenv, "java/util/ArrayList");
    class_TransactionInfo = cacheGlobalClass(jenv, "dev/uhden/model/TransactionInfo");
    class_Transfer = cacheGlobalClass(jenv, "dev/uhden/model/Transfer");
    class_WalletListener = cacheGlobalClass(jenv, "dev/uhden/model/WalletListener");
    class_WalletStatus = cacheGlobalClass(jenv, "dev/uhden/model/Wallet$Status");
    class_CoinsInfo = cacheGlobalClass(jenv, "dev/uhden/model/CoinsInfo");

    if (class_ArrayList == nullptr || class_TransactionInfo == nullptr ||
        class_Transfer == nullptr || class_WalletListener == nullptr ||
        class_WalletStatus == nullptr || class_CoinsInfo == nullptr) {
        LOGE("JNI_OnLoad: required Kotlin class is missing");
    } else {
        method_WalletListener_updated = jenv->GetMethodID(class_WalletListener, "updated", "()V");
        if (method_WalletListener_updated == nullptr || jenv->ExceptionCheck()) {
            if (jenv->ExceptionCheck())
                jenv->ExceptionClear();
            method_WalletListener_updated = nullptr;
        } else {
            method_WalletListener_refreshed =
                jenv->GetMethodID(class_WalletListener, "refreshed", "()V");
            if (method_WalletListener_refreshed == nullptr || jenv->ExceptionCheck()) {
                if (jenv->ExceptionCheck())
                    jenv->ExceptionClear();
                method_WalletListener_refreshed = nullptr;
            } else {
                method_WalletListener_newBlock =
                    jenv->GetMethodID(class_WalletListener, "newBlock", "(J)V");
                if (method_WalletListener_newBlock == nullptr || jenv->ExceptionCheck()) {
                    if (jenv->ExceptionCheck())
                        jenv->ExceptionClear();
                    method_WalletListener_newBlock = nullptr;
                } else {
                    method_WalletListener_unconfirmedMoneyReceived = jenv->GetMethodID(
                        class_WalletListener, "unconfirmedMoneyReceived", "(Ljava/lang/String;J)V");
                    if (method_WalletListener_unconfirmedMoneyReceived == nullptr ||
                        jenv->ExceptionCheck()) {
                        if (jenv->ExceptionCheck())
                            jenv->ExceptionClear();
                        method_WalletListener_unconfirmedMoneyReceived = nullptr;
                    }
                }
            }
        }
    }
    // A partial initialization releases every cached global reference, clears cachedJVM,
    // and returns JNI_ERR. A successful load returns the version on later calls without
    // reloading.
    if (class_ArrayList == nullptr || class_TransactionInfo == nullptr ||
        class_Transfer == nullptr || class_WalletListener == nullptr ||
        class_WalletStatus == nullptr || class_CoinsInfo == nullptr ||
        method_WalletListener_updated == nullptr || method_WalletListener_refreshed == nullptr ||
        method_WalletListener_newBlock == nullptr ||
        method_WalletListener_unconfirmedMoneyReceived == nullptr) {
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
        method_WalletListener_updated = nullptr;
        method_WalletListener_refreshed = nullptr;
        method_WalletListener_newBlock = nullptr;
        method_WalletListener_unconfirmedMoneyReceived = nullptr;
        cachedJVM = nullptr;
        return -1;
    }
    return JNI_VERSION_1_6;
}
#ifdef __cplusplus
}
#endif

int attachJVM(JNIEnv **jenv) {
    if (cachedJVM == nullptr) {
        LOGE("JVM unavailable");
        return JNI_ERR;
    }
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

// Returns the original GetEnv status. JNI_EDETACHED means this scope attached the
// current wallet2 thread; detachJVM clears and logs callback exceptions and detaches only
// when this scope attached.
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

    // Transfers ownership of the local reference to the caller.
    jobject release() noexcept {
        jobject ref = ref_;
        ref_ = nullptr;
        return ref;
    }

  private:
    JNIEnv *env_;
    jobject ref_;
};

// Use JNI_ABORT for borrowed read-only input arrays so the Java buffer is not modified.
class ScopedByteArrayElements {
  public:
    ScopedByteArrayElements(JNIEnv *env, jbyteArray array, jbyte *data, jint mode) noexcept
        : env_(env), array_(array), data_(data), mode_(mode) {}
    ~ScopedByteArrayElements() noexcept {
        if (data_ != nullptr)
            env_->ReleaseByteArrayElements(array_, data_, mode_);
    }

    ScopedByteArrayElements(const ScopedByteArrayElements &) = delete;
    ScopedByteArrayElements &operator=(const ScopedByteArrayElements &) = delete;

  private:
    JNIEnv *env_;
    jbyteArray array_;
    jbyte *data_;
    jint mode_;
};

/*
 * Keep the adapter installed for the lifetime of the native wallet. wallet2
 * does not synchronize listener pointer replacement with its refresh callbacks.
 * Only the Java target is replaceable. Callbacks run on wallet2 threads, acquire
 * only a local Java reference under _listenerMutex, release the mutex, then call
 * Kotlin. A callback may finish against a previous Java target after replacement;
 * pending callback exceptions are dropped at the boundary.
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
        std::lock_guard<std::mutex> lock(_listenerMutex);
        if (jlistener != nullptr) {
            env->DeleteGlobalRef(jlistener);
            jlistener = nullptr;
        }
    }

    // @brief updated - generic callback for any event (sent/received/block received/etc).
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

        if (method_WalletListener_updated == nullptr || jenv->ExceptionCheck())
            return;
        jenv->CallVoidMethod(listener, method_WalletListener_updated);
    }

    /*
     * @brief moneySpent - called when money spent
     * @param txId       - transaction id
     * @param amount     - amount
     */
    // Intentionally not delivered to Kotlin and never logged: transaction IDs and
    // amounts are sensitive and must not cross more boundaries than required.
    void moneySpent(const std::string &txId, uint64_t amount) {
        (void)txId;
        (void)amount;
    }

    /*
     * @brief moneyReceived - called when money received
     * @param txId          - transaction id
     * @param amount        - amount
     */
    // Intentionally not delivered to Kotlin and never logged: transaction IDs and
    // amounts are sensitive and must not cross more boundaries than required.
    void moneyReceived(const std::string &txId, uint64_t amount) {
        (void)txId;
        (void)amount;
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

        if (method_WalletListener_unconfirmedMoneyReceived == nullptr || jenv->ExceptionCheck())
            return;
        jenv->CallVoidMethod(listener, method_WalletListener_unconfirmedMoneyReceived, jstring1,
                             amountLong);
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

        if (!fitsAndroidAmount(height))
            return;
        jlong h = static_cast<jlong>(height);
        if (method_WalletListener_newBlock == nullptr || jenv->ExceptionCheck())
            return;
        jenv->CallVoidMethod(listener, method_WalletListener_newBlock, h);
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

        if (method_WalletListener_refreshed == nullptr || jenv->ExceptionCheck())
            return;
        jenv->CallVoidMethod(listener, method_WalletListener_refreshed);
    }
};

// Borrowed UTF-8 released on scope exit. Callers must check get() for null; construction
// skips JNI calls when an exception is already pending.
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

// Rejects non-positive amounts and cumulative overflow; any failure returns an empty
// vector, which callers must treat as a failed conversion.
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

// Copies input without modifying the Java array and preserves any pending JVM exception.
// Rejects null, non-string, or unreadable elements as a whole batch.
std::vector<std::string> java2cpp_string_array(JNIEnv *env, jobjectArray array) {
    std::vector<std::string> result;
    if (array == nullptr || env->ExceptionCheck())
        return result;
    jsize len = env->GetArrayLength(array);
    if (env->ExceptionCheck())
        return result;
    ScopedLocalRef stringClass(env, env->FindClass("java/lang/String"));
    if (env->ExceptionCheck() || stringClass.get() == nullptr)
        return {};
    result.reserve(len);
    for (jsize i = 0; i < len; i++) {
        ScopedLocalRef element_ref(env, env->GetObjectArrayElement(array, i));
        if (env->ExceptionCheck() || element_ref.get() == nullptr ||
            !env->IsInstanceOf(element_ref.get(), static_cast<jclass>(stringClass.get())))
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

// Never overwrites a pending JVM exception and uses only fixed, non-secret caller text.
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
JNIEXPORT jlong JNICALL Java_dev_uhden_model_WalletManager_createWalletJ(
    JNIEnv *env, jobject, jstring path, jstring password, jstring passpharse, jstring language,
    jint networkType) {
    if (!supportedNetwork(networkType))
        return 0;
    if (path == nullptr || password == nullptr || passpharse == nullptr || language == nullptr)
        return 0;
    ScopedUtfChars pathChars(env, path);
    ScopedUtfChars passwordChars(env, password);
    ScopedUtfChars passphraseChars(env, passpharse);
    ScopedUtfChars languageChars(env, language);
    if (pathChars.get() == nullptr || passwordChars.get() == nullptr ||
        passphraseChars.get() == nullptr || languageChars.get() == nullptr) {
        return 0;
    }

    try {
        WipedString seedWords;
        std::string err;
        bool _polyseedCreate = Monero::Wallet::createPolyseed(seedWords.mutableValue(), err,
                                                              std::string(languageChars.get()));
        if (!_polyseedCreate) {
            LOGE("createWalletJ(): polyseed generation failed");
            return 0;
        }
        WipedString password(passwordChars.get());
        WipedString passphrase(passphraseChars.get());

        Monero::NetworkType _networkType = static_cast<Monero::NetworkType>(networkType);
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGW("createWalletJ(): wallet manager unavailable");
            return 0;
        }
        Monero::Wallet *wallet = manager->createWalletFromPolyseed(
            std::string(pathChars.get()), password.get(), _networkType, seedWords.get(),
            passphrase.get(), true);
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
JNIEXPORT jlong JNICALL Java_dev_uhden_model_WalletManager_openWalletJ(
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
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("openWalletJ(): wallet manager unavailable");
            return 0;
        }
        WipedString password(passwordChars.get());
        Monero::Wallet *wallet =
            manager->openWallet(std::string(pathChars.get()), password.get(), _networkType);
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_WalletManager_recoveryWalletJ(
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
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("recoveryWalletJ(): wallet manager unavailable");
            return 0;
        }
        WipedString password(passwordChars.get());
        WipedString mnemonic(mnemonicChars.get());
        WipedString offset(offsetChars.get());
        Monero::Wallet *wallet = manager->recoveryWallet(
            std::string(pathChars.get()), password.get(), mnemonic.get(), _networkType,
            static_cast<uint64_t>(restoreHeight), 1, // kdf_rounds
            offset.get());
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

// Polyseed recovery takes no explicit height and uses the embedded Polyseed birthday
// (restoreHeight == 0). Negative legacy restore heights are rejected before unsigned casts.
JNIEXPORT jlong JNICALL Java_dev_uhden_model_WalletManager_recoveryWalletPolyseedJ(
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
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("recoveryWalletPolyseedJ(): wallet manager unavailable");
            return 0;
        }
        WipedString password(passwordChars.get());
        WipedString mnemonic(mnemonicChars.get());
        WipedString offset(offsetChars.get());
        Monero::Wallet *wallet =
            manager->createWalletFromPolyseed(std::string(pathChars.get()), password.get(),
                                              _networkType, mnemonic.get(), offset.get(), false);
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_WalletManager_createWalletFromKeysJ(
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
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("createWalletFromKeysJ(): wallet manager unavailable");
            return 0;
        }
        WipedString password(passwordChars.get());
        WipedString address(addressChars.get());
        WipedString viewKey(viewKeyChars.get());
        WipedString spendKey(spendKeyChars.get());
        Monero::Wallet *wallet = manager->createWalletFromKeys(
            std::string(pathChars.get()), password.get(), std::string(languageChars.get()),
            _networkType, static_cast<uint64_t>(restoreHeight), address.get(), viewKey.get(),
            spendKey.get());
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_WalletManager_createWalletFromDeviceJ(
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
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("createWalletFromDeviceJ(): wallet manager unavailable");
            return 0;
        }
        WipedString password(passwordChars.get());
        Monero::Wallet *wallet = manager->createWalletFromDevice(
            std::string(pathChars.get()), password.get(), _networkType,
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
JNIEXPORT jboolean JNICALL Java_dev_uhden_model_WalletManager_configureSessionJ(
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
        WipedString passwordValue(passwordChars.get());
        return static_cast<jboolean>(
            wallet->setupBackgroundSync(Monero::Wallet::BackgroundSync_ReusePassword,
                                        passwordValue.get(), {}) &&
            wallet->status() == Monero::Wallet::Status_Ok);
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_WalletManager_walletExists(JNIEnv *env, jobject,
                                                                           jstring path) {
    if (path == nullptr)
        return JNI_FALSE;
    try {
        ScopedUtfChars pathChars(env, path);
        if (pathChars.get() == nullptr)
            return JNI_FALSE;
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("WalletManager.walletExists: wallet manager unavailable");
            return JNI_FALSE;
        }
        bool exists = manager->walletExists(std::string(pathChars.get()));
        return static_cast<jboolean>(exists);
    } catch (...) {
        LOGE("WalletManager.walletExists failed");
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_WalletManager_verifyWalletPassword(
    JNIEnv *env, jobject, jstring keys_file_name, jstring password, jboolean watch_only) {
    if (keys_file_name == nullptr || password == nullptr)
        return JNI_FALSE;
    try {
        ScopedUtfChars keysChars(env, keys_file_name);
        ScopedUtfChars passwordChars(env, password);
        if (keysChars.get() == nullptr || passwordChars.get() == nullptr)
            return JNI_FALSE;
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("WalletManager.verifyWalletPassword: wallet manager unavailable");
            return JNI_FALSE;
        }
        WipedString password(passwordChars.get());
        bool passwordOk =
            manager->verifyWalletPassword(std::string(keysChars.get()), password.get(), watch_only);
        return static_cast<jboolean>(passwordOk);
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT jint JNICALL Java_dev_uhden_model_WalletManager_queryWalletDeviceJ(JNIEnv *env, jobject,
                                                                             jstring keys_file_name,
                                                                             jstring password) {
    if (keys_file_name == nullptr || password == nullptr)
        return -1;
    try {
        ScopedUtfChars keysChars(env, keys_file_name);
        ScopedUtfChars passwordChars(env, password);
        if (keysChars.get() == nullptr || passwordChars.get() == nullptr)
            return -1;
        Monero::Wallet::Device device_type = Monero::Wallet::Device_Software;
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("WalletManager.queryWalletDeviceJ: wallet manager unavailable");
            return -1;
        }
        WipedString password(passwordChars.get());
        bool ok =
            manager->queryWalletDevice(device_type, std::string(keysChars.get()), password.get());
        if (ok) {
            const int device = static_cast<int>(device_type);
            if (device < 0)
                return -1;
            return checkedNativeInt(static_cast<uint32_t>(device));
        }
        return -1;
    } catch (...) {
        return -1;
    }
}

JNIEXPORT void JNICALL Java_dev_uhden_model_WalletManager_setDaemonAddressJ(
    JNIEnv *env, jobject, jstring address, jboolean authorize_manager_rpc) {
    // Fail closed before reconfiguration. Manager-level RPC/DNS authorization is
    // restored only after wallet2 accepts a nonempty plaintext HTTP endpoint.
    managerDaemonAuthorized.store(false, std::memory_order_release);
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
        const std::string addressValue(addressChars.get());
        const bool plaintextHttp = addressValue.rfind("http://", 0) == 0;
        manager->setDaemonAddress(addressValue);
        managerDaemonAuthorized.store(authorize_manager_rpc == JNI_TRUE && plaintextHttp,
                                      std::memory_order_release);
    } catch (...) {
        managerDaemonAuthorized.store(false, std::memory_order_release);
        throwWalletOperationFailure(env, "Daemon configuration failed");
    }
}

// Nonblocking offline isolation: revoke manager-level daemon authorization without
// changing wallet2's configured address, proxies or any wallet route. Callers must
// still prevent manager-level RPC/DNS use after revocation.
JNIEXPORT jboolean JNICALL Java_dev_uhden_model_WalletManager_clearDaemonAuthorizationJ(JNIEnv *env,
                                                                                        jobject) {
    managerDaemonAuthorized.store(false, std::memory_order_release);
    try {
        if (env->ExceptionCheck())
            return JNI_FALSE;
        return managerDaemonAuthorized.load(std::memory_order_acquire) ? JNI_FALSE : JNI_TRUE;
    } catch (...) {
        LOGE("WalletManager.clearDaemonAuthorization failed");
        return JNI_FALSE;
    }
}

// Manager-level RPC/DNS helpers remain disabled until setDaemonAddressJ succeeds with a
// nonempty address. They use wallet2's own autodetect HTTP client, so keep them off HTTPS
// and LWS paths pending native changes and device verification.
// Returns the daemon version, or 0 when unauthorized, unreachable or failed.
JNIEXPORT jint JNICALL Java_dev_uhden_model_WalletManager_getDaemonVersion(JNIEnv *, jobject) {
    try {
        if (!managerDaemonAuthorized.load(std::memory_order_acquire))
            return 0;
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("WalletManager.getDaemonVersion failed");
            return 0;
        }
        uint32_t version = 0;
        bool isConnected = manager->connected(&version);
        if (!isConnected)
            version = 0;
        return checkedNativeInt(version);
    } catch (...) {
        LOGE("WalletManager.getDaemonVersion failed");
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_dev_uhden_model_WalletManager_getBlockchainHeight(JNIEnv *, jobject) {
    try {
        if (!managerDaemonAuthorized.load(std::memory_order_acquire))
            return 0;
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("WalletManager.getBlockchainHeight failed");
            return 0;
        }
        return checkedNativeLong(manager->blockchainHeight());
    } catch (...) {
        LOGE("WalletManager.getBlockchainHeight failed");
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_dev_uhden_model_WalletManager_getBlockchainTargetHeight(JNIEnv *,
                                                                                     jobject) {
    try {
        if (!managerDaemonAuthorized.load(std::memory_order_acquire))
            return 0;
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("WalletManager.getBlockchainTargetHeight failed");
            return 0;
        }
        return checkedNativeLong(manager->blockchainTargetHeight());
    } catch (...) {
        LOGE("WalletManager.getBlockchainTargetHeight failed");
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_dev_uhden_model_WalletManager_getNetworkDifficulty(JNIEnv *, jobject) {
    try {
        if (!managerDaemonAuthorized.load(std::memory_order_acquire))
            return 0;
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("WalletManager.getNetworkDifficulty failed");
            return 0;
        }
        return checkedNativeLong(manager->networkDifficulty());
    } catch (...) {
        LOGE("WalletManager.getNetworkDifficulty failed");
        return 0;
    }
}

JNIEXPORT jdouble JNICALL Java_dev_uhden_model_WalletManager_getMiningHashRate(JNIEnv *, jobject) {
    try {
        if (!managerDaemonAuthorized.load(std::memory_order_acquire))
            return 0.0;
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("WalletManager.getMiningHashRate failed");
            return 0.0;
        }
        return static_cast<jdouble>(manager->miningHashRate());
    } catch (...) {
        LOGE("WalletManager.getMiningHashRate failed");
        return 0.0;
    }
}

JNIEXPORT jlong JNICALL Java_dev_uhden_model_WalletManager_getBlockTarget(JNIEnv *, jobject) {
    try {
        if (!managerDaemonAuthorized.load(std::memory_order_acquire))
            return 0;
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("WalletManager.getBlockTarget failed");
            return 0;
        }
        return checkedNativeLong(manager->blockTarget());
    } catch (...) {
        LOGE("WalletManager.getBlockTarget failed");
        return 0;
    }
}

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_WalletManager_isMining(JNIEnv *, jobject) {
    try {
        if (!managerDaemonAuthorized.load(std::memory_order_acquire))
            return JNI_FALSE;
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("WalletManager.isMining failed");
            return JNI_FALSE;
        }
        return static_cast<jboolean>(manager->isMining());
    } catch (...) {
        LOGE("WalletManager.isMining failed");
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_WalletManager_startMining(
    JNIEnv *env, jobject, jstring address, jboolean background_mining, jboolean ignore_battery) {
    if (address == nullptr)
        return JNI_FALSE;
    ScopedUtfChars addressChars(env, address);
    if (addressChars.get() == nullptr)
        return JNI_FALSE;
    try {
        if (!managerDaemonAuthorized.load(std::memory_order_acquire))
            return JNI_FALSE;
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("WalletManager.startMining failed");
            return JNI_FALSE;
        }
        bool success =
            manager->startMining(std::string(addressChars.get()), 1, background_mining == JNI_TRUE,
                                 ignore_battery == JNI_TRUE);
        return static_cast<jboolean>(success);
    } catch (...) {
        LOGE("WalletManager.startMining failed");
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_WalletManager_stopMining(JNIEnv *, jobject) {
    try {
        if (!managerDaemonAuthorized.load(std::memory_order_acquire))
            return JNI_FALSE;
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("WalletManager.stopMining failed");
            return JNI_FALSE;
        }
        return static_cast<jboolean>(manager->stopMining());
    } catch (...) {
        LOGE("WalletManager.stopMining failed");
        return JNI_FALSE;
    }
}

JNIEXPORT jstring JNICALL Java_dev_uhden_model_WalletManager_resolveOpenAlias(
    JNIEnv *env, jobject, jstring address, jboolean dnssec_valid) {
    if (address == nullptr)
        return nullptr;
    ScopedUtfChars addressChars(env, address);
    if (addressChars.get() == nullptr)
        return nullptr;
    try {
        if (!managerDaemonAuthorized.load(std::memory_order_acquire))
            return env->NewStringUTF("");
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("WalletManager.resolveOpenAlias failed");
            return env->NewStringUTF("");
        }
        bool _dnssec_valid = (bool)dnssec_valid;
        std::string resolvedAlias =
            manager->resolveOpenAlias(std::string(addressChars.get()), _dnssec_valid);
        return env->NewStringUTF(resolvedAlias.c_str());
    } catch (...) {
        LOGE("WalletManager.resolveOpenAlias failed");
        return env->NewStringUTF("");
    }
}

// Empty proxy clears the configured proxy for system-VPN mode; otherwise pass an explicit
// SOCKS URI. Return false on rejection; never fall back to a direct connection.
JNIEXPORT jboolean JNICALL Java_dev_uhden_model_WalletManager_setProxyJ(JNIEnv *env, jobject,
                                                                        jstring address) {
    if (address == nullptr)
        return JNI_FALSE;
    ScopedUtfChars addressChars(env, address);
    if (addressChars.get() == nullptr)
        return JNI_FALSE;
    try {
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("WalletManager.setProxy failed");
            return JNI_FALSE;
        }
        return static_cast<jboolean>(manager->setProxy(addressChars.get()));
    } catch (...) {
        LOGE("WalletManager.setProxy failed");
        return JNI_FALSE;
    }
}

// store=false does not implicitly write the wallet; callers must store first. A false
// close preserves both native handles and the Java callback target. Only a successful
// close releases the adapter and clears the Kotlin handles.
JNIEXPORT jboolean JNICALL Java_dev_uhden_model_WalletManager_closeJ(JNIEnv *env, jobject,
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
        auto *manager = Monero::WalletManagerFactory::getWalletManager();
        if (manager == nullptr) {
            LOGE("wallet close failed");
            return JNI_FALSE;
        }
        if (!manager->closeWallet(wallet, false)) {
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

// Prefer the wallet's Polyseed. Only when getPolyseed returns false normally, fall back
// to the legacy mnemonic so wallets created in the older format can still show a seed;
// exceptions raise a fixed error. The result is secret material; wipe temporaries best-effort.
JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_getSeed(JNIEnv *env, jobject instance,
                                                              jstring seedOffset) {
    if (env->ExceptionCheck())
        return nullptr;
    try {
        WipedString offset;
        if (seedOffset != nullptr) {
            ScopedUtfChars offsetChars(env, seedOffset);
            if (offsetChars.get() == nullptr)
                return nullptr;
            offset.mutableValue() = offsetChars.get();
        }
        Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
        if (wallet == nullptr)
            return nullptr;

        WipedString seed;
        WipedString passphrase;
        if (!wallet->getPolyseed(seed.mutableValue(), passphrase.mutableValue())) {
            wipeMemory(seed.mutableValue().data(), seed.mutableValue().size());
            seed.mutableValue().clear();
            seed.mutableValue() = wallet->seed(offset.get());
        }
        return env->NewStringUTF(seed.get().c_str());
    } catch (...) {
        throwWalletSeedFailure(env);
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_getLegacySeed(JNIEnv *env, jobject instance,
                                                                    jstring seedOffset) {
    if (env->ExceptionCheck())
        return nullptr;
    try {
        WipedString offset;
        if (seedOffset != nullptr) {
            ScopedUtfChars offsetChars(env, seedOffset);
            if (offsetChars.get() == nullptr)
                return nullptr;
            offset.mutableValue() = offsetChars.get();
        }
        Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
        if (wallet == nullptr)
            return nullptr;
        WipedString seed;
        seed.mutableValue() = wallet->seed(offset.get());
        return env->NewStringUTF(seed.get().c_str());
    } catch (...) {
        throwWalletSeedFailure(env);
        return nullptr;
    }
}

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_isPolyseedSupported(JNIEnv *env,
                                                                           jobject instance,
                                                                           jstring seedOffset) {
    if (env->ExceptionCheck())
        return JNI_FALSE;
    try {
        WipedString offset;
        if (seedOffset != nullptr) {
            ScopedUtfChars offsetChars(env, seedOffset);
            if (offsetChars.get() == nullptr)
                return JNI_FALSE;
            offset.mutableValue() = offsetChars.get();
        }
        Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
        if (wallet == nullptr)
            return JNI_FALSE;
        WipedString seed;
        WipedString passphrase;
        const bool supported = wallet->getPolyseed(seed.mutableValue(), passphrase.mutableValue());
        return static_cast<jboolean>(supported);
    } catch (...) {
        throwWalletSeedFailure(env);
        return JNI_FALSE;
    }
}

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_getSeedLanguage(JNIEnv *env,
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

JNIEXPORT void JNICALL Java_dev_uhden_model_Wallet_setSeedLanguage(JNIEnv *env, jobject instance,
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

JNIEXPORT jint JNICALL Java_dev_uhden_model_Wallet_getStatusJ(JNIEnv *env, jobject instance) {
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

// wallet2 errorString may contain wallet paths or node endpoints. Return it only through
// the structured Kotlin status result; never log it.
JNIEXPORT jobject JNICALL Java_dev_uhden_model_Wallet_statusWithErrorString(JNIEnv *env,
                                                                            jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        return newWalletStatusInstance(env, Monero::Wallet::Status_Critical, "wallet unavailable");
    }

    try {
        int status = Monero::Wallet::Status_Critical;
        std::string errorString;
        wallet->statusWithErrorString(status, errorString);

        return newWalletStatusInstance(env, status, errorString.c_str());
    } catch (...) {
        return newWalletStatusInstance(env, Monero::Wallet::Status_Critical,
                                       "wallet status unavailable");
    }
}

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_setPassword(JNIEnv *env, jobject instance,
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
        WipedString passwordValue(passwordChars.get());
        return static_cast<jboolean>(wallet->setPassword(passwordValue.get()));
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_getAddressJ(JNIEnv *env, jobject instance,
                                                                  jint accountIndex,
                                                                  jint addressIndex) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || accountIndex < 0 || addressIndex < 0) {
        throwWalletOperationFailure(env, "Wallet address operation unavailable");
        return nullptr;
    }
    try {
        WipedString address;
        address.mutableValue() = wallet->address(static_cast<uint32_t>(accountIndex),
                                                 static_cast<uint32_t>(addressIndex));
        if (address.get().empty()) {
            throwWalletOperationFailure(env, "Wallet address unavailable");
            return nullptr;
        }
        return env->NewStringUTF(address.get().c_str());
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet address operation failed");
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_getPath(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return env->NewStringUTF("");
    try {
        return env->NewStringUTF(wallet->path().c_str());
    } catch (...) {
        LOGE("Wallet.getPath failed");
        return nullptr;
    }
}

JNIEXPORT jint JNICALL Java_dev_uhden_model_Wallet_nettype(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return -1;
    try {
        return wallet->nettype();
    } catch (...) {
        LOGE("Wallet.nettype failed");
        return -1;
    }
}

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_getIntegratedAddress(JNIEnv *env,
                                                                           jobject instance,
                                                                           jstring payment_id) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || payment_id == nullptr)
        return env->NewStringUTF("");
    ScopedUtfChars paymentChars(env, payment_id);
    if (paymentChars.get() == nullptr)
        return env->ExceptionCheck() ? nullptr : env->NewStringUTF("");
    try {
        WipedString address;
        address.mutableValue() = wallet->integratedAddress(paymentChars.get());
        return env->NewStringUTF(address.get().c_str());
    } catch (...) {
        return nullptr;
    }
}

// Secret key material: return only to the reviewed Kotlin flow, wipe temporaries
// best-effort, and never log. The same rule applies to secretSpendKey and getTxKey.
JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_getSecretViewKey(JNIEnv *env,
                                                                       jobject instance) {
    if (env->ExceptionCheck())
        return nullptr;
    try {
        Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
        if (wallet == nullptr) {
            throwWalletSeedFailure(env);
            return nullptr;
        }
        WipedString secret;
        secret.mutableValue() = wallet->secretViewKey();
        return env->NewStringUTF(secret.get().c_str());
    } catch (...) {
        throwWalletSeedFailure(env);
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_getSecretSpendKey(JNIEnv *env,
                                                                        jobject instance) {
    if (env->ExceptionCheck())
        return nullptr;
    try {
        Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
        if (wallet == nullptr) {
            throwWalletSeedFailure(env);
            return nullptr;
        }
        WipedString secret;
        secret.mutableValue() = wallet->secretSpendKey();
        return env->NewStringUTF(secret.get().c_str());
    } catch (...) {
        throwWalletSeedFailure(env);
        return nullptr;
    }
}

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_store(JNIEnv *env, jobject instance,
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

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_getFilename(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return env->NewStringUTF("");
    try {
        return env->NewStringUTF(wallet->filename().c_str());
    } catch (...) {
        LOGE("Wallet.getFilename failed");
        return env->NewStringUTF("");
    }
}

// Best-effort fail-closed reset of wallet-wide trust and connectivity. Every step is
// attempted and read back; callers must still return failure when this returns false.
static bool resetWalletUntrustedOffline(Monero::Wallet *wallet) noexcept {
    if (wallet == nullptr)
        return false;
    bool trustCleared = false;
    try {
        wallet->setTrustedDaemon(false);
        trustCleared = !wallet->trustedDaemon();
    } catch (...) {
        LOGE("Wallet trust reset failed");
    }
    bool offlineSet = false;
    try {
        wallet->setOffline(true);
        offlineSet = wallet->isOffline();
    } catch (...) {
        LOGE("Wallet offline transition failed");
    }
    return trustCleared && offlineSet;
}

// Forwards the explicit TLS flag and light-wallet mode to wallet2. The pinned TLS patch
// forces TLS for https:// addresses; never log daemon credentials or proxy strings.
// Every failure clears daemon trust and takes the wallet offline; success requires
// an untrusted readback.
JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_initJ(
    JNIEnv *env, jobject instance, jstring daemon_address, jlong upper_transaction_size_limit,
    jstring daemon_username, jstring daemon_password, jstring proxy_address, jboolean use_tls,
    jboolean light_wallet) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    if (upper_transaction_size_limit < 0 || daemon_address == nullptr ||
        daemon_username == nullptr || daemon_password == nullptr || proxy_address == nullptr) {
        resetWalletUntrustedOffline(wallet);
        return JNI_FALSE;
    }
    ScopedUtfChars daemonChars(env, daemon_address);
    ScopedUtfChars usernameChars(env, daemon_username);
    ScopedUtfChars passwordChars(env, daemon_password);
    ScopedUtfChars proxyChars(env, proxy_address);
    if (daemonChars.get() == nullptr || usernameChars.get() == nullptr ||
        passwordChars.get() == nullptr || proxyChars.get() == nullptr) {
        resetWalletUntrustedOffline(wallet);
        return JNI_FALSE;
    }
    try {
        WipedString usernameValue(usernameChars.get());
        WipedString passwordValue(passwordChars.get());
        WipedString proxyValue(proxyChars.get());
        const bool light = light_wallet == JNI_TRUE;
        if (light) {
            const char *scheme = use_tls ? "https://" : "http://";
            const auto &proxy = proxyValue.get();
            if (!usernameValue.get().empty() || !passwordValue.get().empty() ||
                std::strncmp(daemonChars.get(), scheme, std::strlen(scheme)) != 0 ||
                (!proxy.empty() && proxy.compare(0, 9, "socks5://") != 0) ||
                wallet->trustedDaemon()) {
                resetWalletUntrustedOffline(wallet);
                return JNI_FALSE;
            }
        }
        if (!wallet->init(daemonChars.get(), static_cast<uint64_t>(upper_transaction_size_limit),
                          usernameValue.get(), passwordValue.get(), static_cast<bool>(use_tls),
                          light, proxyValue.get())) {
            resetWalletUntrustedOffline(wallet);
            return JNI_FALSE;
        }
        if (wallet->trustedDaemon()) {
            resetWalletUntrustedOffline(wallet);
            return JNI_FALSE;
        }
        return JNI_TRUE;
    } catch (...) {
        resetWalletUntrustedOffline(wallet);
        LOGE("Wallet.init failed");
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_lightWalletLogin(JNIEnv *env,
                                                                        jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    bool loggedIn = false;
    try {
        bool isNewWallet = false;
        if (!wallet->trustedDaemon() && !wallet->isOffline() &&
            wallet->lightWalletLogin(isNewWallet) && !wallet->trustedDaemon() &&
            !wallet->isOffline()) {
            loggedIn = true;
        }
    } catch (...) {
        // The failure path below resets trust and offline state before reporting false.
    }
    if (loggedIn)
        return JNI_TRUE;
    if (!resetWalletUntrustedOffline(wallet))
        LOGE("lightWalletLogin reset incomplete");
    LOGE("lightWalletLogin failed");
    return JNI_FALSE;
}

JNIEXPORT void JNICALL Java_dev_uhden_model_Wallet_setRestoreHeight(JNIEnv *env, jobject instance,
                                                                    jlong height) {
    if (height < 0) {
        throwWalletOperationFailure(env, "Restore height update failed");
        return;
    }
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        throwWalletOperationFailure(env, "Wallet restore height unavailable");
        return;
    }
    try {
        wallet->setRefreshFromBlockHeight(static_cast<uint64_t>(height));
        if (wallet->status() != Monero::Wallet::Status_Ok ||
            static_cast<uint64_t>(wallet->getRefreshFromBlockHeight()) !=
                static_cast<uint64_t>(height)) {
            throwWalletOperationFailure(env, "Restore height update failed");
        }
    } catch (...) {
        throwWalletOperationFailure(env, "Restore height update failed");
    }
}

JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_getRestoreHeight(JNIEnv *env,
                                                                     jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        throwWalletOperationFailure(env, "Wallet restore height unavailable");
        return 0;
    }
    try {
        return checkedNativeLong(wallet->getRefreshFromBlockHeight());
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet restore height unavailable");
        return 0;
    }
}

JNIEXPORT jint JNICALL Java_dev_uhden_model_Wallet_getConnectionStatusJ(JNIEnv *env,
                                                                        jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    try {
        if (wallet == nullptr)
            return 0;
        const int status = static_cast<int>(wallet->connected());
        if (status < 0)
            return 0;
        return checkedNativeInt(static_cast<uint32_t>(status));
    } catch (...) {
        return 0;
    }
}
JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_setTrustedDaemon(JNIEnv *env,
                                                                        jobject instance,
                                                                        jboolean arg) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || arg != JNI_FALSE)
        return JNI_FALSE;
    try {
        wallet->setTrustedDaemon(false);
        return wallet->trustedDaemon() ? JNI_FALSE : JNI_TRUE;
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT void JNICALL Java_dev_uhden_model_Wallet_setOffline(JNIEnv *env, jobject instance,
                                                              jboolean offline) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        throwWalletOperationFailure(env, "Wallet network control unavailable");
        return;
    }
    try {
        wallet->setOffline(offline);
    } catch (...) {
        LOGE("Wallet.setOffline failed");
        throwWalletOperationFailure(env, "Wallet network control failed");
    }
}

// Empty proxy clears the live wallet proxy for system-VPN mode; otherwise pass the
// validated socks5:// endpoint. Return false on rejection; never change routes implicitly.
JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_setProxyJ(JNIEnv *env, jobject instance,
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_getBalance(JNIEnv *env, jobject instance,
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_getBalanceAll(JNIEnv *env, jobject instance) {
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_getUnlockedBalance(JNIEnv *env,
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_getUnlockedBalanceAll(JNIEnv *env,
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

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_isWatchOnly(JNIEnv *env, jobject instance) {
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_getBlockChainHeight(JNIEnv *env,
                                                                        jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    try {
        return checkedNativeLong(wallet->blockChainHeight());
    } catch (...) {
        LOGE("Wallet.getBlockChainHeight failed");
        return 0;
    }
}

JNIEXPORT jlong JNICALL
Java_dev_uhden_model_Wallet_getApproximateBlockChainHeight(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    try {
        return checkedNativeLong(wallet->approximateBlockChainHeight());
    } catch (...) {
        LOGE("Wallet.getApproximateBlockChainHeight failed");
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_getDaemonBlockChainHeight(JNIEnv *env,
                                                                              jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    try {
        return checkedNativeLong(wallet->daemonBlockChainHeight());
    } catch (...) {
        LOGE("Wallet.getDaemonBlockChainHeight failed");
        return 0;
    }
}

JNIEXPORT jlong JNICALL
Java_dev_uhden_model_Wallet_getDaemonBlockChainTargetHeight(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    try {
        return checkedNativeLong(wallet->daemonBlockChainTargetHeight());
    } catch (...) {
        LOGE("Wallet.getDaemonBlockChainTargetHeight failed");
        return 0;
    }
}

// Checked height readbacks preserve the public getters' zero sentinel while giving
// internal callers an unambiguous -1 failure result. Valid zero heights remain zero.
JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_getBlockChainHeightCheckedJ(JNIEnv *env,
                                                                                jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return -1;
    try {
        return checkedNativeLong(wallet->blockChainHeight());
    } catch (...) {
        LOGE("Wallet.getBlockChainHeightCheckedJ failed");
        return -1;
    }
}

JNIEXPORT jlong JNICALL
Java_dev_uhden_model_Wallet_getApproximateBlockChainHeightCheckedJ(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return -1;
    try {
        return checkedNativeLong(wallet->approximateBlockChainHeight());
    } catch (...) {
        LOGE("Wallet.getApproximateBlockChainHeightCheckedJ failed");
        return -1;
    }
}

JNIEXPORT jlong JNICALL
Java_dev_uhden_model_Wallet_getDaemonBlockChainHeightCheckedJ(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return -1;
    try {
        return checkedNativeLong(wallet->daemonBlockChainHeight());
    } catch (...) {
        LOGE("Wallet.getDaemonBlockChainHeightCheckedJ failed");
        return -1;
    }
}

JNIEXPORT jlong JNICALL
Java_dev_uhden_model_Wallet_getDaemonBlockChainTargetHeightCheckedJ(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return -1;
    try {
        return checkedNativeLong(wallet->daemonBlockChainTargetHeight());
    } catch (...) {
        LOGE("Wallet.getDaemonBlockChainTargetHeightCheckedJ failed");
        return -1;
    }
}

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_isSynchronizedJ(JNIEnv *env,
                                                                       jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    try {
        return static_cast<jboolean>(wallet->synchronized());
    } catch (...) {
        LOGE("Wallet.isSynchronized failed");
        return JNI_FALSE;
    }
}

JNIEXPORT jint JNICALL Java_dev_uhden_model_Wallet_getDeviceTypeJ(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return -1;
    try {
        Monero::Wallet::Device device_type = wallet->getDeviceType();
        const int value = static_cast<int>(device_type);
        return value >= 0 && value <= 2 ? value : -1;
    } catch (...) {
        LOGE("Wallet.getDeviceType failed");
        return -1;
    }
}

// The two legacy modes treat the input as a prehashed state. Check for the
// full state before borrowing the array, and leave the Java input unchanged.
JNIEXPORT jbyteArray JNICALL Java_dev_uhden_util_KeyStoreHelper_slowHash(JNIEnv *env, jobject,
                                                                         jbyteArray data,
                                                                         jint brokenVariant) {
    if (data == nullptr || env->ExceptionCheck())
        return nullptr;
    if (brokenVariant < 0 || brokenVariant > 2)
        return nullptr;
    jsize size = 0;
    try {
        size = env->GetArrayLength(data);
        if (env->ExceptionCheck())
            return nullptr;
        if (brokenVariant > 0 && size < 200 /*sizeof(union hash_state)*/)
            return nullptr;

        jbyte *buffer = env->GetByteArrayElements(data, nullptr);
        if (buffer == nullptr)
            return nullptr;
        ScopedByteArrayElements input(env, data, buffer, JNI_ABORT);
        char hash[HASH_SIZE];
        ScopedMemoryWipe hashWipe(hash, sizeof(hash));
        switch (brokenVariant) {
        case 1:
            slow_hash_broken(buffer, hash, 1);
            break;
        case 2:
            slow_hash_broken(buffer, hash, 0);
            break;
        default: // not broken
            slow_hash(buffer, static_cast<size_t>(size), hash);
        }
        jbyteArray result = env->NewByteArray(HASH_SIZE);
        if (result == nullptr || env->ExceptionCheck())
            return nullptr;
        env->SetByteArrayRegion(result, 0, HASH_SIZE, (jbyte *)hash);
        if (env->ExceptionCheck()) {
            env->DeleteLocalRef(result);
            return nullptr;
        }
        return result;
    } catch (...) {
        LOGE("KeyStoreHelper.slowHash failed");
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_getDisplayAmount(JNIEnv *env, jclass,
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

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_generatePaymentId(JNIEnv *env, jclass) {
    try {
        return env->NewStringUTF(Monero::Wallet::genPaymentId().c_str());
    } catch (...) {
        throwWalletOperationFailure(env, "Payment ID generation failed");
        return nullptr;
    }
}

// Validation helpers return false/null on native parse failure. Never log the supplied
// address or payment ID; doing so can link payment attempts.
JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_isPaymentIdValid(JNIEnv *env, jclass,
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

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_isAddressValid(JNIEnv *env, jclass,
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

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_getPaymentIdFromAddress(JNIEnv *env, jclass,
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_getMaximumAllowedAmount(JNIEnv *env, jclass) {
    try {
        const uint64_t maximum = Monero::Wallet::maximumAllowedAmount();
        // The pinned wallet2 limit is UINT64_MAX; Kotlin amounts are signed jlong.
        return static_cast<jlong>(maximum > maxAndroidAmount ? maxAndroidAmount : maximum);
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet amount limit unavailable");
        return 0;
    }
}

JNIEXPORT void JNICALL Java_dev_uhden_model_Wallet_startRefresh(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        throwWalletOperationFailure(env, "Wallet network control unavailable");
        return;
    }
    try {
        wallet->startRefresh();
    } catch (...) {
        LOGE("Wallet.startRefresh failed");
        throwWalletOperationFailure(env, "Wallet network control failed");
    }
}

JNIEXPORT void JNICALL Java_dev_uhden_model_Wallet_pauseRefresh(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        throwWalletOperationFailure(env, "Wallet network control unavailable");
        return;
    }
    try {
        wallet->pauseRefresh();
    } catch (...) {
        LOGE("Wallet.pauseRefresh failed");
        throwWalletOperationFailure(env, "Wallet network control failed");
    }
}

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_startBackgroundSync(JNIEnv *env,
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

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_stopBackgroundSync(JNIEnv *env,
                                                                          jobject instance,
                                                                          jstring password) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr || password == nullptr)
        return JNI_FALSE;
    ScopedUtfChars passwordChars(env, password);
    if (passwordChars.get() == nullptr)
        return JNI_FALSE;
    try {
        WipedString passwordValue(passwordChars.get());
        return static_cast<jboolean>(wallet->stopBackgroundSync(passwordValue.get()));
    } catch (...) {
        LOGE("stopBackgroundSync failed");
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_refresh(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    try {
        return static_cast<jboolean>(wallet->refresh());
    } catch (...) {
        LOGE("Wallet.refresh failed");
        return JNI_FALSE;
    }
}

JNIEXPORT void JNICALL Java_dev_uhden_model_Wallet_refreshAsync(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        throwWalletOperationFailure(env, "Wallet network control unavailable");
        return;
    }
    try {
        wallet->refreshAsync();
    } catch (...) {
        LOGE("Wallet.refreshAsync failed");
        throwWalletOperationFailure(env, "Wallet network control failed");
    }
}

JNIEXPORT void JNICALL Java_dev_uhden_model_Wallet_rescanBlockchainAsyncJ(JNIEnv *env,
                                                                          jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        throwWalletOperationFailure(env, "Wallet network control unavailable");
        return;
    }
    try {
        wallet->rescanBlockchainAsync();
    } catch (...) {
        LOGE("Wallet.rescanBlockchainAsync failed");
        throwWalletOperationFailure(env, "Wallet network control failed");
    }
}

JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_createTransactionJ(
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
JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_createTransactionMultDestJ(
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_estimateTransactionFeeJ(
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_createSweepTransaction(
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
        Monero::PendingTransaction *tx = wallet->createTransaction(
            dstChars.get(), paymentChars.get(), Monero::optional<uint64_t>(),
            static_cast<uint32_t>(mixin_count), _priority, static_cast<uint32_t>(accountIndex), {},
            _key_images);
        return reinterpret_cast<jlong>(tx);
    } catch (...) {
        LOGE("createSweepTransaction failed");
        return 0;
    }
}

JNIEXPORT jlong JNICALL
Java_dev_uhden_model_Wallet_createSweepUnmixableTransactionJ(JNIEnv *env, jobject instance) {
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

// PendingTransaction is owned by wallet2 and disposed through wallet->disposeTransaction.
// Return true only after native disposal succeeded; Kotlin clears its wrapper only then.
JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_disposeTransaction(
    JNIEnv *env, jobject instance, jobject pendingTransaction) {
    if (pendingTransaction == nullptr)
        return JNI_TRUE;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return JNI_FALSE;
    Monero::PendingTransaction *_pendingTransaction =
        getHandle<Monero::PendingTransaction>(env, pendingTransaction);
    if (_pendingTransaction == nullptr)
        return JNI_TRUE;
    try {
        wallet->disposeTransaction(_pendingTransaction);
        if (!setHandleFromLong(env, pendingTransaction, 0))
            LOGE("Wallet.disposeTransaction handle invalidation failed");
        return JNI_TRUE;
    } catch (...) {
        LOGE("Wallet.disposeTransaction failed");
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_exportKeyImages(JNIEnv *env,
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

// Reject concurrent key-image imports so wallet2 is never re-entered; the atomic guard
// is reset on every exit path. Status strings are matched as fixed tokens by Kotlin.
static jstring importKeyImagesFromFile(JNIEnv *env, jobject instance, jstring filename,
                                       jstring approvedDaemon) {
    static std::atomic<bool> isImportKeyImagesLocked{false};
    bool expected = false;
    if (!isImportKeyImagesLocked.compare_exchange_strong(expected, true)) {
        return env->NewStringUTF("A key image import is already running.");
    }
    ScopedAtomicFlagReset resetImportLock(isImportKeyImagesLocked);
    if (filename == nullptr) {
        return env->NewStringUTF("Import file is missing");
    }
    ScopedUtfChars inputFile(env, filename);
    if (inputFile.get() == nullptr) {
        return env->ExceptionCheck() ? nullptr : env->NewStringUTF("Import file is unavailable");
    }
    ScopedUtfChars endpoint(env, approvedDaemon);
    if (approvedDaemon != nullptr && endpoint.get() == nullptr) {
        return env->ExceptionCheck() ? nullptr : env->NewStringUTF("Key image import failed");
    }
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return env->NewStringUTF("Wallet is unavailable");
    if (wallet->trustedDaemon())
        return env->NewStringUTF("Key image import failed");
    const bool success = approvedDaemon == nullptr
                             ? wallet->importKeyImages(inputFile.get())
                             : wallet->importApprovedKeyImages(inputFile.get(), endpoint.get());
    return env->NewStringUTF(success ? "Imported" : "Key image import failed");
}

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_importKeyImages(JNIEnv *env, jobject instance,
                                                                      jstring filename) {
    try {
        return importKeyImagesFromFile(env, instance, filename, nullptr);
    } catch (...) {
        return env->ExceptionCheck() ? nullptr : env->NewStringUTF("Key image import failed");
    }
}

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_importApprovedKeyImagesJ(
    JNIEnv *env, jobject instance, jstring filename, jstring approvedDaemon) {
    try {
        if (approvedDaemon == nullptr)
            return env->NewStringUTF("Key image import failed");
        return importKeyImagesFromFile(env, instance, filename, approvedDaemon);
    } catch (...) {
        return env->ExceptionCheck() ? nullptr : env->NewStringUTF("Key image import failed");
    }
}

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_submitTransaction(JNIEnv *env,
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

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_exportOutputs(JNIEnv *env, jobject instance,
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

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_hasUnknownKeyImagesJ(JNIEnv *env,
                                                                            jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr) {
        throwWalletOperationFailure(env, "Wallet key images unavailable");
        return JNI_FALSE;
    }
    try {
        return static_cast<jboolean>(wallet->hasUnknownKeyImages());
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet key images unavailable");
        return JNI_FALSE;
    }
}

JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_viewOnlyBalance(JNIEnv *env, jobject instance) {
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_viewOnlyBalanceFor(JNIEnv *env,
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

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_importOutputs(JNIEnv *env, jobject instance,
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

// Reloads the unsigned file from disk and signs whatever is there now. The JNI
// reviewed-object path is UnsignedTransaction.signJ, which signs the object the user
// actually saw. This export remains private and unreferenced outside Wallet.kt.
JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_signAndExportJ(JNIEnv *env, jobject instance,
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
// Transfers ownership of the loaded UnsignedTransaction to Kotlin. Release it only
// through disposeUnsignedTransaction and never retain it across wallet close.
JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_loadUnsignedTx(JNIEnv *env, jobject instance,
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

// History and coins are borrowed non-owning pointers from the live wallet; never delete
// them. Kotlin materializes snapshots through the refresh exports while that wallet is open.
JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_getHistoryJ(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    try {
        return reinterpret_cast<jlong>(wallet->history());
    } catch (...) {
        LOGE("Wallet.getHistoryJ failed");
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_getCoinsJ(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    try {
        return reinterpret_cast<jlong>(wallet->coins());
    } catch (...) {
        LOGE("Wallet.getCoinsJ failed");
        return 0;
    }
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
    // Keep this signature in sync with dev.uhden.model.CoinsInfo's primary constructor.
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
        class_CoinsInfo, c, checkedNativeLong(info->globalOutputIndex()), info->spent(), _key_image,
        checkedAtomicAmount(info->amount()), _hash, _pub_key, info->frozen(),
        checkedNativeLong(info->internalOutputIndex()), info->unlocked(),
        checkedNativeInt(info->subaddrAccount()), checkedNativeInt(info->subaddrIndex()),
        checkedNativeLong(info->blockHeight()), _address, _address_label, info->keyImageKnown());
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

    ScopedLocalRef arrayList(env, env->NewObject(class_ArrayList, java_util_ArrayList_,
                                                 checkedCollectionSize(vector.size())));
    if (arrayList.get() == nullptr || env->ExceptionCheck())
        return nullptr;
    for (Monero::CoinsInfo *s : vector) {
        ScopedLocalRef info(env, newCoinsInfo(env, s));
        if (info.get() == nullptr || env->ExceptionCheck())
            return nullptr;
        env->CallBooleanMethod(arrayList.get(), java_util_ArrayList_add, info.get());
        if (env->ExceptionCheck())
            return nullptr;
    }
    return arrayList.release();
}

JNIEXPORT jint JNICALL Java_dev_uhden_model_Coins_getCount(JNIEnv *env, jobject instance) {
    Monero::Coins *coins = getHandle<Monero::Coins>(env, instance);
    if (coins == nullptr)
        return 0;
    try {
        return coins->count();
    } catch (...) {
        LOGE("Coins.getCount failed");
        return 0;
    }
}

JNIEXPORT jobject JNICALL Java_dev_uhden_model_Coins_refreshJ(JNIEnv *env, jobject instance) {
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

// Freeze/thaw identify outputs by public key and return no result; Kotlin must refresh
// and confirm the flag. Fixed log text avoids recording key/image details.
JNIEXPORT void JNICALL Java_dev_uhden_model_Coins_setFrozenJ(JNIEnv *env, jobject instance,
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

JNIEXPORT void JNICALL Java_dev_uhden_model_Coins_thawJ(JNIEnv *env, jobject instance,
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

// First call installs the adapter before refresh starts because the pinned wallet2 setter
// only stores the pointer. Later calls replace only the global Java target under
// _listenerMutex. Returns the existing adapter pointer on replacement, or 0 on failure;
// closeJ owns deletion after confirmed wallet close.
JNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_setListenerJ(JNIEnv *env, jobject instance,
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

JNIEXPORT jint JNICALL Java_dev_uhden_model_Wallet_getDefaultMixin(JNIEnv *env, jobject instance) {
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return 0;
    try {
        return wallet->defaultMixin();
    } catch (...) {
        LOGE("Wallet.getDefaultMixin failed");
        return 0;
    }
}

JNIEXPORT void JNICALL Java_dev_uhden_model_Wallet_setDefaultMixin(JNIEnv *env, jobject instance,
                                                                   jint mixin) {
    if (mixin < 0)
        return;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return;
    try {
        wallet->setDefaultMixin(mixin);
    } catch (...) {
        LOGE("Wallet.setDefaultMixin failed");
    }
}

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_setUserNote(JNIEnv *env, jobject instance,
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

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_getUserNote(JNIEnv *env, jobject instance,
                                                                  jstring txid) {
    if (txid == nullptr)
        return nullptr;
    ScopedUtfChars txidChars(env, txid);
    if (txidChars.get() == nullptr || !isTransactionHash(txidChars.get()))
        return nullptr;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return nullptr;
    try {
        const std::string note = wallet->getUserNote(txidChars.get());
        if (wallet->status() != Monero::Wallet::Status_Ok) {
            throwWalletOperationFailure(env, "Transaction note unavailable");
            return nullptr;
        }
        return env->NewStringUTF(note.c_str());
    } catch (...) {
        throwWalletOperationFailure(env, "Transaction note unavailable");
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_getTxKey(JNIEnv *env, jobject instance,
                                                               jstring txid) {
    if (txid == nullptr)
        return nullptr;
    ScopedUtfChars txidChars(env, txid);
    if (txidChars.get() == nullptr || !isTransactionHash(txidChars.get()))
        return nullptr;
    Monero::Wallet *wallet = getHandle<Monero::Wallet>(env, instance);
    if (wallet == nullptr)
        return nullptr;
    try {
        WipedString txKey;
        txKey.mutableValue() = wallet->getTxKey(txidChars.get());
        if (wallet->status() != Monero::Wallet::Status_Ok) {
            throwWalletOperationFailure(env, "Transaction key unavailable");
            return nullptr;
        }
        return env->NewStringUTF(txKey.get().c_str());
    } catch (...) {
        throwWalletOperationFailure(env, "Transaction key unavailable");
        return nullptr;
    }
}

JNIEXPORT void JNICALL Java_dev_uhden_model_Wallet_addAccount(JNIEnv *env, jobject instance,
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

JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_getSubaddressLabel(JNIEnv *env,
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

JNIEXPORT void JNICALL Java_dev_uhden_model_Wallet_setSubaddressLabel(JNIEnv *env, jobject instance,
                                                                      jint accountIndex,
                                                                      jint addressIndex,
                                                                      jstring label) {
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

JNIEXPORT jint JNICALL Java_dev_uhden_model_Wallet_getNumAccounts(JNIEnv *env, jobject instance) {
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

JNIEXPORT jint JNICALL Java_dev_uhden_model_Wallet_getNumSubaddresses(JNIEnv *env, jobject instance,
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

JNIEXPORT void JNICALL Java_dev_uhden_model_Wallet_addSubaddress(JNIEnv *env, jobject instance,
                                                                 jint accountIndex, jstring label) {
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
        const auto major = static_cast<uint32_t>(accountIndex);
        const auto before = wallet->numSubaddresses(major);
        if (before >= static_cast<size_t>(std::numeric_limits<jint>::max())) {
            throwWalletOperationFailure(env, "Wallet subaddress count exceeds Android range");
            return;
        }
        wallet->addSubaddress(major, text);
        if (wallet->status() != Monero::Wallet::Status_Ok ||
            wallet->numSubaddresses(major) != before + 1)
            throwWalletOperationFailure(env, "Wallet subaddress creation failed");
    } catch (...) {
        throwWalletOperationFailure(env, "Wallet address operation failed");
    }
}

// Signing rejects watch-only wallets and an empty address (wallet2 would default to
// account zero). Never log message bytes, addresses, or signatures.
JNIEXPORT jstring JNICALL Java_dev_uhden_model_Wallet_signMessageJ(JNIEnv *env, jobject instance,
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

JNIEXPORT jboolean JNICALL Java_dev_uhden_model_Wallet_verifySignedMessageJ(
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
        if (messageBytes.empty() || addressBytes.empty() || signatureBytes.empty())
            return JNI_FALSE;
        return static_cast<jboolean>(
            wallet->verifySignedMessage(messageBytes, addressBytes, signatureBytes));
    } catch (...) {
        LOGE("verifySignedMessage failed");
        return JNI_FALSE;
    }
}

JNIEXPORT jint JNICALL Java_dev_uhden_model_TransactionHistory_getCount(JNIEnv *env,
                                                                        jobject instance) {
    Monero::TransactionHistory *history = getHandle<Monero::TransactionHistory>(env, instance);
    if (history == nullptr)
        return 0;
    try {
        return history->count();
    } catch (...) {
        LOGE("TransactionHistory.getCount failed");
        return 0;
    }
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
    ScopedLocalRef result(env, env->NewObject(class_ArrayList, java_util_ArrayList_,
                                              checkedCollectionSize(transfers.size())));
    if (result.get() == nullptr || env->ExceptionCheck())
        return nullptr;
    // create Transfer objects and stick them in the List
    for (const Monero::TransactionInfo::Transfer &s : transfers) {
        ScopedLocalRef element(env, newTransferInstance(env, s.amount, s.address));
        if (element.get() == nullptr || env->ExceptionCheck())
            return nullptr;
        env->CallBooleanMethod(result.get(), java_util_ArrayList_add, element.get());
        if (env->ExceptionCheck())
            return nullptr;
    }
    return result.release();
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
        checkedNativeLong(info->blockHeight()), _hash, checkedNativeLong(info->timestamp()),
        _paymentId, checkedNativeInt(info->subaddrAccount()), checkedNativeInt(subaddrIndex),
        checkedNativeLong(info->confirmations()), _label, transfers);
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

    ScopedLocalRef arrayList(env, env->NewObject(class_ArrayList, java_util_ArrayList_,
                                                 checkedCollectionSize(vector.size())));
    if (arrayList.get() == nullptr || env->ExceptionCheck())
        return nullptr;
    for (Monero::TransactionInfo *s : vector) {
        ScopedLocalRef info(env, newTransactionInfo(env, s));
        if (info.get() == nullptr || env->ExceptionCheck())
            return nullptr;
        env->CallBooleanMethod(arrayList.get(), java_util_ArrayList_add, info.get());
        if (env->ExceptionCheck())
            return nullptr;
    }
    return arrayList.release();
}

JNIEXPORT jobject JNICALL Java_dev_uhden_model_TransactionHistory_refreshJ(JNIEnv *env,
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

JNIEXPORT jint JNICALL Java_dev_uhden_model_PendingTransaction_getStatusJ(JNIEnv *env,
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

JNIEXPORT jstring JNICALL Java_dev_uhden_model_PendingTransaction_getErrorString(JNIEnv *env,
                                                                                 jobject instance) {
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
JNIEXPORT jboolean JNICALL Java_dev_uhden_model_PendingTransaction_commit(JNIEnv *env,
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_PendingTransaction_getAmount(JNIEnv *env,
                                                                          jobject instance) {
    Monero::PendingTransaction *tx = getHandle<Monero::PendingTransaction>(env, instance);
    if (tx == nullptr) {
        throwTransactionReviewFailure(env);
        return 0;
    }
    try {
        return checkedAtomicAmount(tx->amount());
    } catch (...) {
        throwTransactionReviewFailure(env);
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_dev_uhden_model_PendingTransaction_getDust(JNIEnv *env,
                                                                        jobject instance) {
    Monero::PendingTransaction *tx = getHandle<Monero::PendingTransaction>(env, instance);
    if (tx == nullptr) {
        throwTransactionReviewFailure(env);
        return 0;
    }
    try {
        return checkedAtomicAmount(tx->dust());
    } catch (...) {
        throwTransactionReviewFailure(env);
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_dev_uhden_model_PendingTransaction_getFee(JNIEnv *env,
                                                                       jobject instance) {
    Monero::PendingTransaction *tx = getHandle<Monero::PendingTransaction>(env, instance);
    if (tx == nullptr) {
        throwTransactionReviewFailure(env);
        return 0;
    }
    try {
        return checkedAtomicAmount(tx->fee());
    } catch (...) {
        throwTransactionReviewFailure(env);
        return 0;
    }
}

// Unsigned transaction objects are loaded for review and released through
// Wallet.disposeUnsignedTransaction after signing or abandoning the review.

JNIEXPORT jint JNICALL Java_dev_uhden_model_UnsignedTransaction_getStatusJ(JNIEnv *env,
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
Java_dev_uhden_model_UnsignedTransaction_getErrorString(JNIEnv *env, jobject instance) {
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

JNIEXPORT jstring JNICALL Java_dev_uhden_model_UnsignedTransaction_getAddress(JNIEnv *env,
                                                                              jobject instance) {
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, instance);
    if (tx == nullptr) {
        throwTransactionReviewFailure(env);
        return nullptr;
    }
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_UnsignedTransaction_getAmount(JNIEnv *env,
                                                                           jobject instance) {
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, instance);
    if (tx == nullptr) {
        throwTransactionReviewFailure(env);
        return 0;
    }
    try {
        std::vector<uint64_t> arr = tx->amount();
        if (arr.empty()) {
            throwTransactionReviewFailure(env);
            return 0;
        }
        return checkedAtomicAmount(arr[0]);
    } catch (...) {
        throwTransactionReviewFailure(env);
        return 0;
    }
}

JNIEXPORT jlong JNICALL Java_dev_uhden_model_UnsignedTransaction_getFee(JNIEnv *env,
                                                                        jobject instance) {
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, instance);
    if (tx == nullptr) {
        throwTransactionReviewFailure(env);
        return 0;
    }
    try {
        std::vector<uint64_t> arr = tx->fee();
        if (arr.empty()) {
            throwTransactionReviewFailure(env);
            return 0;
        }
        return checkedAtomicAmount(arr[0]);
    } catch (...) {
        throwTransactionReviewFailure(env);
        return 0;
    }
}

// Despite the historical JNI name, this accessor returns the first payment ID.
JNIEXPORT jstring JNICALL Java_dev_uhden_model_UnsignedTransaction_getFirstTxIdJ(JNIEnv *env,
                                                                                 jobject instance) {
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, instance);
    if (tx == nullptr) {
        throwTransactionReviewFailure(env);
        return nullptr;
    }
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_UnsignedTransaction_getTxCount(JNIEnv *env,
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
Java_dev_uhden_model_UnsignedTransaction_confirmationMessageJ(JNIEnv *env, jobject instance) {
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, instance);
    if (tx == nullptr) {
        throwTransactionReviewFailure(env);
        return nullptr;
    }
    try {
        return env->NewStringUTF(tx->confirmationMessage().c_str());
    } catch (...) {
        throwTransactionReviewFailure(env);
        return nullptr;
    }
}

// Sign the object retained for review. Reloading the path at confirmation
// time could sign a different file from the one shown to the user.
JNIEXPORT jboolean JNICALL Java_dev_uhden_model_UnsignedTransaction_signJ(JNIEnv *env,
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

// UnsignedTransaction ownership transfers from loadUnsignedTx to this direct delete path.
// Return true only after deletion succeeded; Kotlin clears its wrapper only then.
JNIEXPORT jboolean JNICALL
Java_dev_uhden_model_Wallet_disposeUnsignedTransaction(JNIEnv *env, jobject, jobject unsignedTx) {
    if (unsignedTx == nullptr)
        return JNI_TRUE;
    Monero::UnsignedTransaction *tx = getHandle<Monero::UnsignedTransaction>(env, unsignedTx);
    if (tx == nullptr)
        return JNI_TRUE;
    try {
        delete tx;
        if (!setHandleFromLong(env, unsignedTx, 0))
            LOGE("Wallet.disposeUnsignedTransaction handle invalidation failed");
        return JNI_TRUE;
    } catch (...) {
        LOGE("Wallet.disposeUnsignedTransaction failed");
        return JNI_FALSE;
    }
}

// This accessor exposes a single ID. Use getTxCount to identify a split transaction.
JNIEXPORT jstring JNICALL Java_dev_uhden_model_PendingTransaction_getFirstTxIdJ(JNIEnv *env,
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

JNIEXPORT jlong JNICALL Java_dev_uhden_model_PendingTransaction_getTxCount(JNIEnv *env,
                                                                           jobject instance) {
    Monero::PendingTransaction *tx = getHandle<Monero::PendingTransaction>(env, instance);
    try {
        return tx == nullptr ? 0 : static_cast<jlong>(tx->txCount());
    } catch (...) {
        throwTransactionReviewFailure(env);
        return 0;
    }
}

JNIEXPORT jstring JNICALL Java_dev_uhden_model_WalletManager_moneroVersion(JNIEnv *env, jclass) {
    try {
        return env->NewStringUTF(MONERO_VERSION);
    } catch (...) {
        LOGE("WalletManager.moneroVersion failed");
        return nullptr;
    }
}

#ifdef __cplusplus
}
#endif
