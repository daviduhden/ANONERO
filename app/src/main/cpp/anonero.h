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

#ifndef XMRWALLET_WALLET_LIB_H
#define XMRWALLET_WALLET_LIB_H

#include <jni.h>
#include <cstddef>
#include <cstdint>

/*
#include <android/log.h>

#define  LOG_TAG    "[NDK]"
#define  LOGI(...)  __android_log_print(ANDROID_LOG_INFO,LOG_TAG,__VA_ARGS__)
#define  LOGW(...)  __android_log_print(ANDROID_LOG_WARN,LOG_TAG,__VA_ARGS__)
#define  LOGE(...)  __android_log_print(ANDROID_LOG_ERROR,LOG_TAG,__VA_ARGS__)
*/

// The Kotlin wrapper stores an opaque pointer in a JVM long field. Treat a
// failed field lookup as an unavailable handle at this boundary.
inline jfieldID getHandleField(JNIEnv *env, jobject obj, const char *fieldName = "handle") {
    if (obj == nullptr)
        return nullptr;
    jclass c = env->GetObjectClass(obj);
    if (c == nullptr) {
        if (env->ExceptionCheck())
            env->ExceptionClear();
        return nullptr;
    }
    jfieldID field = env->GetFieldID(c, fieldName, "J"); // of type long
    env->DeleteLocalRef(c);
    if (env->ExceptionCheck())
        env->ExceptionClear();
    return field;
}

// Reinterprets the opaque `jlong` stored in a Kotlin wrapper. The caller must know that
// the pointer is still owned by a live native object; this helper deliberately does not
// validate lifetime.
template <typename T> T *getHandle(JNIEnv *env, jobject obj, const char *fieldName = "handle") {
    jfieldID field = getHandleField(env, obj, fieldName);
    if (field == nullptr)
        return nullptr;
    jlong handle = env->GetLongField(obj, field);
    return reinterpret_cast<T *>(handle);
}

inline bool setHandleFromLong(JNIEnv *env, jobject obj, jlong handle) {
    jfieldID field = getHandleField(env, obj);
    if (field == nullptr)
        return false;
    env->SetLongField(obj, field, handle);
    return !env->ExceptionCheck();
}

template <typename T> void setHandle(JNIEnv *env, jobject obj, T *t) {
    jlong handle = reinterpret_cast<jlong>(t);
    (void)setHandleFromLong(env, obj, handle);
}

#ifdef __cplusplus
extern "C" {
#endif

extern const char *const MONERO_VERSION; // Monero core version

// from Monero crypto/hash-ops.h - avoid #including Monero code here
enum { HASH_SIZE = 32, HASH_DATA_AREA = 136 };

void cn_slow_hash(const void *data, size_t length, char *hash, int variant, int prehashed,
                  uint64_t height);

inline void slow_hash(const void *data, const size_t length, char *hash) {
    cn_slow_hash(data, length, hash, 0 /*variant*/, 0 /*prehashed*/, 0 /*height*/);
}

// Compatibility path for older CrazyPass credentials. The prehashed flag
// makes Monero read a complete hash state from the supplied buffer.
inline void slow_hash_broken(const void *data, char *hash, int variant) {
    cn_slow_hash(data, 200 /*sizeof(union hash_state)*/, hash, variant, 1 /*prehashed*/,
                 0 /*height*/);
}

#ifdef __cplusplus
}
#endif

#endif //XMRWALLET_WALLET_LIB_H
