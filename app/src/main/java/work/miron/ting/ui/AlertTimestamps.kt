package work.miron.ting.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val MS_PER_MINUTE = 60_000L
private const val MS_PER_HOUR = 3_600_000L
private const val MS_PER_DAY = 86_400_000L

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
        diffMs < MS_PER_MINUTE -> "just now"
        diffMs < MS_PER_HOUR -> "${diffMs / MS_PER_MINUTE}m ago"
        diffMs < MS_PER_DAY -> "${diffMs / MS_PER_HOUR}h ago"
        else -> "${diffMs / MS_PER_DAY}d ago"
    }
}

fun formatSentLag(
    sentAtEpochMs: Long,
    receivedAtEpochMs: Long,
): String? {
    val diffMs = (receivedAtEpochMs - sentAtEpochMs).coerceAtLeast(0L)
    if (diffMs < MS_PER_MINUTE) return null
    val lag =
        when {
            diffMs < MS_PER_HOUR -> "${diffMs / MS_PER_MINUTE}m"
            diffMs < MS_PER_DAY -> "${diffMs / MS_PER_HOUR}h"
            else -> "${diffMs / MS_PER_DAY}d"
        }
    return "sent ${formatTimestamp(sentAtEpochMs)} · $lag earlier"
}
