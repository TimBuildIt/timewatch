package com.timewatch.shared.money

import kotlin.math.abs

/** "$1,234.50". Amounts are integer cents everywhere; this is display only. */
fun formatMoney(cents: Long, currency: String): String {
    val sign = if (cents < 0) "-" else ""
    val value = abs(cents)
    val whole = (value / 100).toString().reversed().chunked(3).joinToString(",").reversed()
    return "$sign$currency$whole.${(value % 100).toString().padStart(2, '0')}"
}

/** Parses "75", "75.5", "$75.50", "1,200" into cents. Returns null if it isn't a non-negative amount. */
fun parseMoneyToCents(text: String): Long? {
    val cleaned = text.trim().trimStart('$', '€', '£').replace(",", "").removeSuffix("/h").removeSuffix("/hr").trim()
    if (cleaned.isEmpty() || cleaned.count { it == '.' } > 1 || cleaned.any { !it.isDigit() && it != '.' }) return null
    val parts = cleaned.split('.')
    val whole = parts[0].ifEmpty { "0" }.toLongOrNull() ?: return null
    val fraction = parts.getOrNull(1).orEmpty()
    if (fraction.length > 2) return null
    return whole * 100 + fraction.padEnd(2, '0').ifEmpty { "0" }.toLong()
}

/** A rate typed into the picker, e.g. "Overtime 110" → ("Overtime", 11000) or "85" → ("", 8500). */
data class RateInput(val name: String, val hourlyCents: Long) {
    companion object {
        fun parse(text: String): RateInput? {
            val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return null
            val cents = parseMoneyToCents(words.last()) ?: return null
            return RateInput(words.dropLast(1).joinToString(" "), cents)
        }
    }
}

/** Parses "0.725" or "$0.67" into mills (tenths of a cent): "0.725" → 725. Null if invalid. */
fun parseMoneyToMills(text: String): Long? {
    val cleaned = text.trim().trimStart('$', '€', '£').replace(",", "").removeSuffix("/mi").trim()
    if (cleaned.isEmpty() || cleaned.count { it == '.' } > 1 || cleaned.any { !it.isDigit() && it != '.' }) return null
    val parts = cleaned.split('.')
    val whole = parts[0].ifEmpty { "0" }.toLongOrNull() ?: return null
    val fraction = parts.getOrNull(1).orEmpty()
    if (fraction.length > 3) return null
    return whole * 1000 + fraction.padEnd(3, '0').toLong()
}

/** A mileage rate typed into the picker, e.g. "IRS 0.725" → ("IRS", 725). */
data class MileageInput(val name: String, val millsPerMile: Long) {
    companion object {
        fun parse(text: String): MileageInput? {
            val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return null
            val mills = parseMoneyToMills(words.last()) ?: return null
            return MileageInput(words.dropLast(1).joinToString(" "), mills)
        }
    }
}

/** Parses miles like "12", "12.5" or "12.53" (rounded) into tenths of a mile. Blank is 0. Null if invalid. */
fun parseMilesToTenths(text: String): Int? {
    val cleaned = text.trim()
    if (cleaned.isEmpty()) return 0
    val value = cleaned.toDoubleOrNull() ?: return null
    if (value < 0 || value > 100_000) return null
    return kotlin.math.round(value * 10).toInt()
}
