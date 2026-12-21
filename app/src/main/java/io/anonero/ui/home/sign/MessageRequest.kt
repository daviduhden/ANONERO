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

package io.anonero.ui.home.sign

/** Use the exact pre-PIN input. Never interpolate this request into diagnostics. */
internal class MessageRequest(
    private val message: String,
    private val address: String,
) {
    fun matches(
        text: String,
        displayedAddress: String,
    ): Boolean = text == message && displayedAddress == address

    private fun valid() =
        message.isNotEmpty() && address.isNotBlank() &&
            Charsets.UTF_8.newEncoder().canEncode(message) && Charsets.UTF_8.newEncoder().canEncode(address)

    fun verify(
        signature: String,
        verify: (String, String, String) -> Boolean,
    ): Boolean =
        valid() && signature.isNotBlank() && Charsets.UTF_8.newEncoder().canEncode(signature) &&
            verify(message, address, signature)

    /** Null withholds any unconfirmed result, including one produced for a different address. */
    fun sign(
        viewOnly: Boolean,
        current: () -> Boolean,
        sign: (String, String) -> String,
        verify: (String, String, String) -> Boolean,
    ): String? {
        if (viewOnly || !valid() || !current()) return null
        val signature = sign(message, address)
        if (signature.isBlank() || !Charsets.UTF_8.newEncoder().canEncode(signature) || !current()) return null
        if (!verify(message, address, signature) || !current()) return null
        return signature
    }
}
