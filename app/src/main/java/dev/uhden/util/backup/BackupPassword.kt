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

package dev.uhden.util.backup

/**
 * V4 archive password policy: independent of the seed passphrase, at least 12 Unicode
 * code points after trimming, not equal to the trimmed seed phrase, and no embedded NUL.
 */
internal object BackupPassword {
    fun accepts(
        seed: CharSequence,
        password: CharSequence,
    ): Boolean =
        password.trim().let { Character.codePointCount(it, 0, it.length) >= 12 } &&
            !password.trim().contentEquals(seed.trim()) &&
            '\u0000' !in password
}
