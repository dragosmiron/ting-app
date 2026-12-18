package work.miron.ting.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timestampFormatter: DateTimeFormatter =
    DateTimeFormatter
        .ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ZoneId.systemDefault())
private val snoozeTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val snoozeDateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, HH:mm")

fun formatSnoozedUntil(
    snoozedUntilEpochMs: Long,
    nowEpochMs: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val target = Instant.ofEpochMilli(snoozedUntilEpochMs).atZone(zoneId)
    val nowDate = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
    val formatted =
        if (target.toLocalDate() == nowDate) {
            snoozeTimeFormatter.format(target)
        } else {
            snoozeDateTimeFormatter.format(target)
        }
    return "Snoozed until $formatted"
}

fun formatTimestamp(epochMs: Long): String = timestampFormatter.format(Instant.ofEpochMilli(epochMs))

fun formatRelativeTimestamp(
    epochMs: Long,
    nowEpochMs: Long = System.currentTimeMillis(),
): String {
    val diffMs = (nowEpochMs - epochMs).coerceAtLeast(0L)
    return when {
        diffMs < 60_000L -> "just now"
        diffMs < 3_600_000L -> "${diffMs / 60_000L}m ago"
        diffMs < 86_400_000L -> "${diffMs / 3_600_000L}h ago"
        else -> "${diffMs / 86_400_000L}d ago"
    }
}
