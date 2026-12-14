package tv.shree.nexus.engine

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Centralized formatting helpers shared across players, downloaders, EPG guides, and file browsers.
 * Eliminates duplicated byte/time/clock/codec formatters and avoids per-frame SimpleDateFormat allocations.
 */
object NexusFormatters {

    // Thread-safe reusable HH:mm formatter to avoid allocating SimpleDateFormat inside Compose items
    private val clockHmFormatter: ThreadLocal<SimpleDateFormat> = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    }

    // Format a byte count into human-readable B / KB / MB / GB string
    fun formatBytes(bytes: Long, emptyOnNonPositive: Boolean = false): String {
        if (bytes <= 0L) return if (emptyOnNonPositive) "" else "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    // Format millisecond media duration into MM:SS or HH:MM:SS display string
    fun formatDurationMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hrs = totalSec / 3600L
        val min = (totalSec % 3600L) / 60L
        val sec = totalSec % 60L
        return if (hrs > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", hrs, min, sec)
        } else {
            String.format(Locale.US, "%02d:%02d", min, sec)
        }
    }

    // Format an epoch timestamp in milliseconds as 24-hour HH:mm using a ThreadLocal formatter
    fun formatClockHm(epochMs: Long): String {
        return runCatching {
            clockHmFormatter.get()?.format(Date(epochMs)).orEmpty()
        }.getOrDefault("")
    }

    // Refine a detected stream format badge with HEVC/H.265 codec hint when filename or URL indicates it
    fun refineFormatWithHevcHint(baseFormat: String, hintText: String): String {
        val upper = baseFormat.uppercase(Locale.US)
        if (upper.contains("HEVC") || upper.contains("H265")) return upper
        val lowHint = hintText.lowercase(Locale.US)
        val isHevc = lowHint.contains("hevc") ||
            lowHint.contains("x265") ||
            lowHint.contains("h265") ||
            lowHint.contains("h.265") ||
            lowHint.contains("10bit")
        return if (isHevc) "$upper HEVC" else upper
    }
}
