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

package dev.uhden.util

import android.icu.text.CompactDecimalFormat
import dev.uhden.AnonConfig
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

object Formats {
    fun convertNumber(
        number: Number,
        locale: Locale,
    ): String? {
        val compactDecimalFormat =
            CompactDecimalFormat.getInstance(locale, CompactDecimalFormat.CompactStyle.SHORT)
        return compactDecimalFormat.format(number)
    }

    fun maskAmount(amount: Long): String {
        val plain = getDisplayAmount(amount)
        return "#".repeat(plain.length)
    }

    fun getDisplayAmount(amount: Long): String {
        if (amount == 0L) return "0.00000000"
        var d =
            BigDecimal(amount)
                .scaleByPowerOfTen(-AnonConfig.XMR_DECIMALS)
                .setScale(8, RoundingMode.HALF_UP)
        if (d.scale() < 2) d = d.setScale(2, RoundingMode.UNNECESSARY)
        return d.toPlainString()
    }

    /**
     * Exact 12-decimal rendering for payment, fee, and review values. Unlike the compact
     * balance formatter, this never rounds: format(parse(x)) must preserve every atomic unit.
     */
    fun getExactDisplayAmount(amount: Long): String {
        if (amount == 0L) return "0"
        return BigDecimal(amount)
            .scaleByPowerOfTen(-AnonConfig.XMR_DECIMALS)
            .stripTrailingZeros()
            .toPlainString()
    }

    fun formatTransactionTime(
        timestamp: Long,
        pattern: String? = null,
    ): String {
        val dateTime =
            try {
                LocalDateTime.ofInstant(Instant.ofEpochSecond(timestamp), ZoneId.systemDefault())
            } catch (_: DateTimeException) {
                // A wallet history timestamp can exceed the calendar range on 64-bit devices.
                return "—"
            }
        val locale = Locale.getDefault()
        if (pattern != null) {
            return dateTime.format(DateTimeFormatter.ofPattern(pattern, locale))
        }
        val time = dateTime.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
        val date = dateTime.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale))
        return "$time\n$date"
    }

    fun formatTransactionDateTime(timestamp: Long): String {
        val dateTime =
            try {
                LocalDateTime.ofInstant(Instant.ofEpochSecond(timestamp), ZoneId.systemDefault())
            } catch (_: DateTimeException) {
                return "—"
            }
        return dateTime.format(
            DateTimeFormatter
                .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                .withLocale(Locale.getDefault()),
        )
    }

    fun formatBackupTime(timestampMillis: Long): String {
        val dateTime =
            try {
                LocalDateTime.ofInstant(Instant.ofEpochMilli(timestampMillis), ZoneId.systemDefault())
            } catch (_: DateTimeException) {
                return "—"
            }
        return dateTime.format(
            DateTimeFormatter
                .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                .withLocale(Locale.getDefault()),
        )
    }

    fun formatLogTime(timestamp: Long): String {
        val instant =
            Instant.ofEpochMilli(timestamp)
        val dateTime = LocalDateTime.ofInstant(instant, ZoneId.systemDefault())
        val formatter = DateTimeFormatter.ofPattern("MMM dd HH:mm")
        return dateTime.format(formatter)
    }

    fun formatFileSize(sizeInBytes: Long): String {
        if (sizeInBytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB", "EB")
        val digitGroups = (log10(sizeInBytes.toDouble()) / log10(1024.0)).toInt()
        return String.format(
            Locale.getDefault(),
            "%.2f %s",
            sizeInBytes / 1024.0.pow(digitGroups.toDouble()),
            units[digitGroups],
        )
    }
}
