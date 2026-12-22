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

package dev.uhden.ui.home.graph.routes

import dev.uhden.AnonConfig
import dev.uhden.model.Wallet
import dev.uhden.util.MoneroAmount
import kotlinx.serialization.Serializable
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder

/** Navigation destination for the send form; never carries payment data itself. */
@Serializable
data class SendRoute(
    val token: String? = null,
)

/**
 * Parsed payment request held in process memory by [ProcessRoutePayloads].
 * Intentionally not serializable: it must not enter navigation or saved state.
 */
data class SendScreenRoute(
    val address: String,
    // Atomic units. Kept as Long so no payment amount ever passes through Double.
    val amount: Long = 0L,
    val paymentId: String? = null,
    val recipientName: String = "",
    val txDescription: String = "",
    val coins: List<String> = emptyList(),
) {
    companion object {
        private val ZERO_AMOUNT = Regex("^0(?:\\.0{1,12})?$")

        /**
         * Parses an optional Monero URI `tx_amount` in XMR. `null` means malformed or
         * over-precise; an omitted or explicit zero amount means "no amount prefilled".
         * The conversion is exact and never uses Double.
         */
        internal fun parseAmountParameter(raw: String?): Long? {
            if (raw == null) return 0L
            val text = raw.trim()
            if (text.isEmpty()) return 0L
            MoneroAmount.parseExact(text)?.let { return it }
            return if (ZERO_AMOUNT.matches(text)) 0L else null
        }

        fun parse(uri: String): SendScreenRoute? =
            parse(
                uri,
                validateAddress = { address -> Wallet.isAddressValid(address, AnonConfig.getNetworkType().value) },
                validatePaymentId = { paymentId ->
                    paymentId.length == 64 && Wallet.isPaymentIdValid(paymentId)
                },
            )

        internal fun parse(
            uri: String,
            validateAddress: (String) -> Boolean,
            validatePaymentId: (String) -> Boolean = { it.isNotEmpty() },
        ): SendScreenRoute? =
            try {
                if (uri.startsWith("monero:", ignoreCase = true)) {
                    parsePaymentUri(uri.substringAfter(':'), validateAddress, validatePaymentId)
                } else {
                    uri.takeIf(validateAddress)?.let { SendScreenRoute(address = it) }
                }
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: URISyntaxException) {
                null
            }

        private fun parsePaymentUri(
            body: String,
            validateAddress: (String) -> Boolean,
            validatePaymentId: (String) -> Boolean,
        ): SendScreenRoute? {
            val parsed = URI("monero://${body.removePrefix("//")}")
            val address = parsed.rawAuthority ?: return null
            if (!address.all { it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' } ||
                !parsed.rawPath.isNullOrEmpty() ||
                parsed.rawFragment != null ||
                !validateAddress(address)
            ) {
                return null
            }

            val recognized = setOf("tx_amount", "tx_payment_id", "payment_id", "recipient_name", "tx_description")
            val parameters = mutableMapOf<String, String>()
            parsed.rawQuery?.split('&')?.forEach { pair ->
                val name = decodeQueryComponent(pair.substringBefore('='))
                if (name in recognized) {
                    val encodedValue = pair.substringAfter('=', "")
                    val value = decodeQueryComponent(if (name == "tx_amount") encodedValue.replace("+", "%2B") else encodedValue)
                    if (parameters.put(name, value) != null) return null
                }
            }
            if (parameters.containsKey("tx_payment_id") && parameters.containsKey("payment_id")) {
                return null
            }
            val rawPaymentId = parameters["tx_payment_id"] ?: parameters["payment_id"]
            val paymentId =
                rawPaymentId?.takeIf { value ->
                    value.length == 64 && validatePaymentId(value)
                }
                    ?: if (rawPaymentId != null) return null else null
            return SendScreenRoute(
                address = address,
                amount = parseAmountParameter(parameters["tx_amount"]) ?: return null,
                paymentId = paymentId,
                recipientName = parameters["recipient_name"].orEmpty(),
                txDescription = parameters["tx_description"].orEmpty(),
            )
        }

        private fun decodeQueryComponent(value: String): String = URLDecoder.decode(value, Charsets.UTF_8.name())
    }
}
