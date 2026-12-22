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

package dev.uhden.model

import kotlinx.serialization.Serializable
import java.util.regex.Pattern

@Serializable
class Subaddress(
    val accountIndex: Int,
    val addressIndex: Int,
    val address: String,
    var label: String,
) : Comparable<Subaddress> {
    var amount: Long = 0

    override fun compareTo(other: Subaddress): Int { // newer is <
        val compareAccountIndex = Integer.compare(other.accountIndex, accountIndex)
        return if (compareAccountIndex == 0) Integer.compare(other.addressIndex, addressIndex) else compareAccountIndex
    }

    val squashedAddress: String
        get() = if (address.length <= 16) address else address.take(8) + "…" + address.takeLast(8)

    val isDefaultLabel: Boolean
        get() =
            label.isEmpty() ||
                DEFAULT_LABEL_FORMATTER
                    .matcher(label)
                    .matches() ||
                label == "SubAddress #$addressIndex" ||
                label == "Subaddress #$addressIndex" ||
                label == "Subdirección n.º $addressIndex" ||
                label == "Подадрес №$addressIndex" ||
                label == "子地址 #$addressIndex"

    companion object {
        const val MAX_LABEL_LENGTH = 24

        /** Trimmed nonblank labels within the UI limit, or null when the label must be rejected. */
        fun normalizeLabel(raw: String): String? = raw.trim().takeIf { it.isNotEmpty() && it.length <= MAX_LABEL_LENGTH }

        val DEFAULT_LABEL_FORMATTER: Pattern =
            Pattern.compile("^[0-9]{4}-[0-9]{2}-[0-9]{2}-[0-9]{2}:[0-9]{2}:[0-9]{2}$")
    }

    val totalAmount: Long
        get() = amount
}
