package com.arunprakashg.pitwall.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Times of day as a rider reads them: 12-hour ("4:29 PM") unless they turn on 24-hour time ("16:29").
 * Durations, the bike's own clock and files meant for other software (CSV, logs) don't go through here.
 */
object Clock {
    var twentyFour by mutableStateOf(false)
        private set

    fun load(context: Context) { twentyFour = Settings(context).clock24 }
    fun set(value: Boolean) { twentyFour = value }

    /** Hours and minutes, for building a pattern: "d MMM, ${Clock.hm}". */
    val hm get() = if (twentyFour) "HH:mm" else "h:mm a"
    /** With seconds, for the replay and charts. */
    /** Hours and minutes with no AM/PM, for inner labels on a time axis. */
    val hmBare get() = if (twentyFour) "HH:mm" else "h:mm"
    val hms get() = if (twentyFour) "HH:mm:ss" else "h:mm:ss a"

    /** A formatter for [pattern] that writes AM and PM the same way on every phone. */
    fun formatter(pattern: String, zone: TimeZone? = null): SimpleDateFormat =
        SimpleDateFormat(pattern, Locale.UK).apply {
            dateFormatSymbols = DateFormatSymbols(Locale.UK).apply { amPmStrings = arrayOf("AM", "PM") }
            if (zone != null) timeZone = zone
        }

    fun format(pattern: String, ms: Long): String = formatter(pattern).format(Date(ms))

    /** "4:29 PM" or "16:29". */
    fun time(ms: Long): String = format(hm, ms)

    /** For code that may run before the app's screen has loaded the setting: a widget, a notification. */
    fun time(context: Context, ms: Long): String { load(context); return time(ms) }

    /** A minute of the day, on the hour shortened: "7 PM", "7:30 PM", or "19:00". */
    fun minuteOfDay(m: Int): String {
        val h = m / 60 % 24; val mm = m % 60
        if (twentyFour) return String.format(Locale.US, "%02d:%02d", h, mm)
        val hh = if (h % 12 == 0) 12 else h % 12
        val half = if (h < 12) "AM" else "PM"
        return if (mm == 0) "$hh $half" else String.format(Locale.US, "%d:%02d %s", hh, mm, half)
    }
}
