package com.mystify.android.ui.util

import java.util.Locale

fun formatDurationMs(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L)) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

fun formatSignedDb(db: Float): String {
    val rounded = if (kotlin.math.abs(db) < 0.05f) 0f else db
    return if (rounded > 0f) {
        String.format(Locale.US, "+%.1f dB", rounded)
    } else {
        String.format(Locale.US, "%.1f dB", rounded)
    }
}
