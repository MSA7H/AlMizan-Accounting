package com.almizan.accounting.util

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object Formatters {
    private val usSymbols = DecimalFormatSymbols(Locale.US)
    private val intFormat = DecimalFormat("#,##0", usSymbols)
    private val decFormat = DecimalFormat("#,##0.00", usSymbols)
    private val qtyFormat = DecimalFormat("#,##0.##", usSymbols)
    private val dateFormat = SimpleDateFormat("yyyy/MM/dd", Locale.US)
    private val dateTimeFormat = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)
    private val fileTimestampFormat = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US)

    val supportedCurrencies = listOf("IQD", "USD", "SAR", "AED", "EGP", "JOD", "EUR")

    fun currencySymbol(code: String): String = when (code.uppercase(Locale.US)) {
        "IQD" -> "د.ع"
        "USD" -> "$"
        "SAR" -> "ر.س"
        "AED" -> "د.إ"
        "EGP" -> "ج.م"
        "JOD" -> "د.أ"
        "EUR" -> "€"
        else -> code
    }

    fun currencyLabelAr(code: String): String = when (code.uppercase(Locale.US)) {
        "IQD" -> "دينار عراقي (د.ع)"
        "USD" -> "دولار أمريكي ($)"
        "SAR" -> "ريال سعودي (ر.س)"
        "AED" -> "درهم إماراتي (د.إ)"
        "EGP" -> "جنيه مصري (ج.م)"
        "JOD" -> "دينار أردني (د.أ)"
        "EUR" -> "يورو (€)"
        else -> code
    }

    fun formatMoney(amount: Double, currency: String = "IQD"): String {
        val sym = currencySymbol(currency)
        val isWholeIqd = currency.equals("IQD", ignoreCase = true) && abs(amount - amount.toLong().toDouble()) < 0.005
        val numStr = if (isWholeIqd) intFormat.format(amount) else decFormat.format(amount)
        return if (currency.equals("USD", ignoreCase = true) || currency.equals("EUR", ignoreCase = true)) {
            "$sym$numStr"
        } else {
            "$numStr $sym"
        }
    }

    fun formatCompactMoney(amount: Double, currency: String = "IQD"): String {
        val absVal = abs(amount)
        val sign = if (amount < 0) "-" else ""
        val sym = currencySymbol(currency)
        val formatted = when {
            absVal >= 1_000_000_000.0 -> "${qtyFormat.format(absVal / 1_000_000_000.0)}B"
            absVal >= 1_000_000.0 -> "${qtyFormat.format(absVal / 1_000_000.0)}M"
            absVal >= 10_000.0 -> "${qtyFormat.format(absVal / 1_000.0)}K"
            else -> formatNumber(absVal)
        }
        return if (currency.equals("USD", ignoreCase = true) || currency.equals("EUR", ignoreCase = true)) {
            "$sign$sym$formatted"
        } else {
            "$sign$formatted $sym"
        }
    }

    fun formatNumber(value: Double): String = qtyFormat.format(value)

    fun formatDate(millis: Long): String = dateFormat.format(Date(millis))

    fun formatDateTime(millis: Long): String = dateTimeFormat.format(Date(millis))

    fun fileTimestamp(): String = fileTimestampFormat.format(Date())
}
