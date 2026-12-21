package com.example.util

import java.text.NumberFormat
import java.util.Locale

object CurrencyFormatter {
    private val indiaLocale = Locale("en", "IN")

    fun formatInr(amount: Double): String {
        val formatter = NumberFormat.getCurrencyInstance(indiaLocale)
        formatter.minimumFractionDigits = 2
        formatter.maximumFractionDigits = 2
        return formatter.format(amount)
    }

    fun formatDateShort(iso: String): String {
        if (iso.isBlank()) return "—"
        return iso.take(10)
    }
}
