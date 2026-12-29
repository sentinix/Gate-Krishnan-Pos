package com.gatekrishnan.pos

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/** Money is whole paise, weight is whole grams (milli-kg) — the same units the backend uses. */
fun parseMilli(s: String): Long? {
    val t = s.trim()
    if (t.isEmpty() || !Regex("^\\d*\\.?\\d{0,3}$").matches(t) || t == ".") return null
    return BigDecimal(t).movePointRight(3).toLong()
}

fun parsePaise(s: String): Long? {
    val t = s.trim()
    if (t.isEmpty() || !Regex("^\\d*\\.?\\d{0,2}$").matches(t) || t == ".") return null
    return BigDecimal(t).movePointRight(2).toLong()
}

/** qty(milli-kg) x rate(paise per kg) / 1000, half-up — identical to the server's lineAmount. */
fun lineAmount(qtyMilli: Long, ratePaise: Long): Long =
    BigDecimal(qtyMilli).multiply(BigDecimal(ratePaise)).divide(BigDecimal(1000), 0, RoundingMode.HALF_UP).toLong()

private val inr = NumberFormat.getNumberInstance(Locale("en", "IN")).apply { minimumFractionDigits = 2; maximumFractionDigits = 2 }
fun rupees(paise: Long): String = inr.format(paise / 100.0)
fun rupeesSign(paise: Long): String = "₹" + rupees(paise)

fun kgText(milli: Long): String {
    // a negative figure (a load sold past what came) prints as "-1.5", not "-1.-5"
    if (milli < 0) return "-" + kgText(-milli)
    val w = milli / 1000; val f = milli % 1000
    return if (f == 0L) "$w" else "$w." + f.toString().padStart(3, '0').trimEnd('0')
}

fun rateField(paise: Long): String = if (paise % 100 == 0L) "${paise / 100}" else "%.2f".format(Locale.US, paise / 100.0)
