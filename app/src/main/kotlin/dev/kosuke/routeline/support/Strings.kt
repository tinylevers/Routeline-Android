package dev.kosuke.routeline.support

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import dev.kosuke.routeline.R
import kotlin.math.roundToInt

/** A string resource lookup, so notification and share text can be built and tested without an Android context. */
fun interface Strings {
    fun get(@StringRes id: Int, vararg args: Any): String
}

/** Resources in the language chosen for the app, also in background work and before Android 13. */
fun Context.localizedStrings(): Strings {
    val localized = ContextCompat.getContextForLanguage(applicationContext)
    return Strings { id, args -> localized.getString(id, *args) }
}

/** `12 min` or `1h 5m`, matching the durations shown on screen. */
fun Strings.duration(seconds: Double): String {
    if (!seconds.isFinite() || seconds <= 0.0) return get(R.string.arrival_min_short, 1)
    val totalMinutes = maxOf(1, (seconds / 60.0).roundToInt())
    if (totalMinutes < 60) return get(R.string.arrival_min_short, totalMinutes)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (minutes == 0) {
        get(R.string.duration_hours_short, hours)
    } else {
        get(R.string.duration_hours_minutes_short, hours, minutes)
    }
}

/** Translates the feed's four compass direction names; other labels stay as the agency wrote them. */
fun Strings.directionName(raw: String): String = when (raw.trim().lowercase()) {
    "northbound" -> get(R.string.compass_northbound)
    "eastbound" -> get(R.string.compass_eastbound)
    "southbound" -> get(R.string.compass_southbound)
    "westbound" -> get(R.string.compass_westbound)
    else -> raw.trim()
}
