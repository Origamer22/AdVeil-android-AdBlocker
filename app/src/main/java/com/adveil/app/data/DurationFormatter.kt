package com.adveil.app.data

import java.util.Locale

object DurationFormatter {
    fun format(totalSeconds: Long): String {
        val safeSeconds = totalSeconds.coerceAtLeast(0L)
        return when {
            safeSeconds < 60L -> "${safeSeconds}s"
            safeSeconds < 3600L -> {
                val minutes = safeSeconds / 60L
                val seconds = safeSeconds % 60L
                String.format(Locale.ROOT, "%dm %02ds", minutes, seconds)
            }
            else -> {
                val hours = safeSeconds / 3600L
                val minutes = (safeSeconds % 3600L) / 60L
                String.format(Locale.ROOT, "%dh %02dm", hours, minutes)
            }
        }
    }
}
