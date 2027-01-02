/*
 * Copyright (c) 2026, David Uhden Collado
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

package dev.uhden.services

import java.util.concurrent.atomic.AtomicBoolean

/**
 * One in-memory decision for the displayed RPC endpoint. The caller holds
 * the wallet network lock. Provider revocation remains possible throughout.
 */
internal class KeyImageApproval(
    val endpoint: String,
    private val current: () -> Boolean,
) {
    private val used = AtomicBoolean()

    fun importOnce(
        ensureUntrusted: () -> Boolean,
        onResetFailure: () -> Unit,
        read: (String) -> String?,
    ): String? {
        check(used.compareAndSet(false, true) && endpoint.isNotBlank() && current())
        try {
            check(ensureUntrusted() && current())
            return read(endpoint)
        } finally {
            if (!runCatching { ensureUntrusted() }.getOrDefault(false)) {
                onResetFailure()
                error("Could not restore daemon trust policy")
            }
        }
    }

    fun isCurrent(): Boolean = current()
}
