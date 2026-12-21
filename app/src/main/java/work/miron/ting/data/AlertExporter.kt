package work.miron.ting.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Formats Alert history for portable JSON and RFC 4180 CSV export.
 */
object AlertExporter {
    private const val EXPORT_VERSION = 1
    private const val CSV_QUOTE_PADDING = 4
    private const val CSV_HEADER =
        "id,title,body,priority,source,url,image_url,received_at_epoch_ms,is_read,label,archived,sent_at_epoch_ms," +
            "topic,dedupe_key,update_count,updated_at_epoch_ms,is_resolved,archived_at_epoch_ms"

    fun toJson(alerts: List<AlertEntity>): String {
        val alertArray = JSONArray()
        alerts.forEach { alert ->
            alertArray.put(
                JSONObject().apply {
                    put("id", alert.id)
                    put("title", alert.title)
                    put("body", alert.body)
                    put("priority", alert.priority)
                    put("source", alert.source)
                    put("label", alert.label)
                    put("url", alert.url)
                    put("imageUrl", alert.imageUrl)
                    put("receivedAtEpochMs", alert.receivedAtEpochMs)
                    put("isRead", alert.isRead)
                    put("archived", alert.archived)
                    put("sentAtEpochMs", alert.sentAtEpochMs ?: JSONObject.NULL)
                    put("topic", alert.topic)
                    put("dedupeKey", alert.dedupeKey ?: JSONObject.NULL)
                    put("updateCount", alert.updateCount)
                    put("updatedAtEpochMs", alert.updatedAtEpochMs ?: JSONObject.NULL)
                    put("isResolved", alert.isResolved)
                    put("archivedAtEpochMs", alert.archivedAtEpochMs ?: JSONObject.NULL)
                },
            )
        }
        return JSONObject()
            .put("version", EXPORT_VERSION)
            .put("alerts", alertArray)
            .toString(2)
    }

    fun toCsv(alerts: List<AlertEntity>): String =
        buildString {
            append(CSV_HEADER)
            append('\n')
            alerts.forEach { alert ->
                val fields =
                    listOf(
                        alert.id.toString(),
                        alert.title,
                        alert.body,
                        alert.priority,
                        alert.source,
                        alert.url,
                        alert.imageUrl,
                        alert.receivedAtEpochMs.toString(),
                        alert.isRead.toString(),
                        alert.label,
                        alert.archived.toString(),
                        alert.sentAtEpochMs?.toString().orEmpty(),
                        alert.topic,
                        alert.dedupeKey.orEmpty(),
                        alert.updateCount.toString(),
                        alert.updatedAtEpochMs?.toString().orEmpty(),
                        alert.isResolved.toString(),
                        alert.archivedAtEpochMs?.toString().orEmpty(),
                    )
                append(fields.joinToString(",") { escapeCsvField(it) })
                append('\n')
            }
        }

    private fun escapeCsvField(value: String): String {
        val needsQuoting = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuoting) return value
        return buildString(value.length + CSV_QUOTE_PADDING) {
            append('"')
            value.forEach { ch ->
                if (ch == '"') append("\"\"") else append(ch)
            }
            append('"')
        }
    }
}
