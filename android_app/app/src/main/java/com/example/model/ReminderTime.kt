package com.example.model

import android.text.format.DateFormat
import com.example.i18n.AppStrings
import com.example.i18n.locale
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** a reminder that fired (its advance notice, or its date): a window in the middle of the screen until confirmed */
data class ReminderAlert(val key: String, val title: String, val text: String, val date: String, val due: Boolean, val left: String, val calendar: Boolean = false)

/** The REMINDER widget's times, as the web dashboard works them out (widgets-extra.js remAt, remState, remLeft). */
object ReminderTime {
    /** a reminder's moment (ms) from its local date and time ("2026-12-05T14:00"), or null */
    fun parse(at: String): Long? {
        if (at.isBlank()) return null
        for (p in listOf("yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm")) {
            try {
                val f = SimpleDateFormat(p, Locale.US).apply { isLenient = false }
                return f.parse(at.take(p.replace("'", "").length))?.time
            } catch (_: Exception) {
            }
        }
        return null
    }

    /** "soon" from the advance notice until it is due, "due" for the hour after, "past" then, else "" */
    fun state(r: ReminderConfig, now: Long): String {
        val at = parse(r.at) ?: return ""
        if (now >= at) return if (now - at < 3_600_000L) "due" else "past"
        return if (r.before > 0 && now >= at - r.before * 60_000L) "soon" else ""
    }

    /** "in 3 d 4 h", "in 25 min", "now", "2 h ago" (the web's words) */
    fun left(ms: Long, s: AppStrings): String {
        val m = Math.round(Math.abs(ms) / 60_000.0)
        if (m < 1) return s.remNow
        val d = m / 1440; val hh = (m % 1440) / 60; val mm = m % 60
        val t = when {
            d > 0 -> "$d ${s.remD}" + (if (hh > 0) " $hh h" else "")
            hh > 0 -> "$hh h" + (if (mm > 0 && hh < 10) " $mm min" else "")
            else -> "$mm min"
        }
        return (if (ms >= 0) s.remIn else s.remAgo).replace("{t}", t)
    }

    /** the date as the web writes it: short weekday, day, short month, hours and minutes, in the app's language */
    fun date(at: Long, s: AppStrings): String {
        val loc = s.locale()
        val pattern = DateFormat.getBestDateTimePattern(loc, "EEEdMMMHHmm")
        return SimpleDateFormat(pattern, loc).format(Date(at))
    }
}
