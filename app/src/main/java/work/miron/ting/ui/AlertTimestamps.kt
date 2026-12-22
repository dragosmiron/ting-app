package work.miron.ting.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

private val MS_PER_MINUTE = TimeUnit.MINUTES.toMillis(1)
private val MS_PER_HOUR = TimeUnit.HOURS.toMillis(1)
private val MS_PER_DAY = TimeUnit.DAYS.toMillis(1)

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
    if (diffMs < MS_PER_MINUTE) return "just now"
    return "${formatCompactDuration(diffMs)} ago"
}

fun formatSentLag(
    sentAtEpochMs: Long,
    receivedAtEpochMs: Long,
): String? {
    val diffMs = receivedAtEpochMs - sentAtEpochMs
    if (diffMs < MS_PER_MINUTE) return null
    return "sent ${formatTimestamp(sentAtEpochMs)} · ${formatCompactDuration(diffMs)} earlier"
}

private fun formatCompactDuration(diffMs: Long): String =
    when {
        diffMs < MS_PER_HOUR -> "${diffMs / MS_PER_MINUTE}m"
        diffMs < MS_PER_DAY -> "${diffMs / MS_PER_HOUR}h"
        else -> "${diffMs / MS_PER_DAY}d"
    }
