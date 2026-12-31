package com.betsuni.proj20mb.util

import java.util.Locale

object Formatters {
    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "Unknown"
        return when {
            bytes >= 1_000_000L -> String.format(Locale.US, "%.2f MB", bytes / 1_000_000.0)
            bytes >= 1_000L -> String.format(Locale.US, "%.0f KB", bytes / 1_000.0)
            else -> "$bytes B"
        }
    }

    fun formatBitrate(bps: Int): String {
        if (bps <= 0) return "—"
        return if (bps >= 1_000_000) {
            String.format(Locale.US, "%.2f Mbps", bps / 1_000_000.0)
        } else {
            "${bps / 1_000} kbps"
        }
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun formatElapsed(elapsedMs: Long): String {
        val secs = (elapsedMs / 1000.0)
        return if (secs >= 60.0) {
            formatDuration(elapsedMs)
        } else {
            String.format(Locale.US, "%.1fs", secs)
        }
    }
}
