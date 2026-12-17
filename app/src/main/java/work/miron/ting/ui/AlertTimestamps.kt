package work.miron.ting.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timestampFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    .withZone(ZoneId.systemDefault())

fun formatTimestamp(epochMs: Long): String {
    return timestampFormatter.format(Instant.ofEpochMilli(epochMs))
}

fun formatRelativeTimestamp(
    epochMs: Long,
    nowEpochMs: Long = System.currentTimeMillis()
): String {
    val diffMs = (nowEpochMs - epochMs).coerceAtLeast(0L)
    return when {
        diffMs < 60_000L -> "just now"
        diffMs < 3_600_000L -> "${diffMs / 60_000L}m ago"
        diffMs < 86_400_000L -> "${diffMs / 3_600_000L}h ago"
        else -> "${diffMs / 86_400_000L}d ago"
    }
}
