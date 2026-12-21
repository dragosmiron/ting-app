package work.miron.ting.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertExporterTest {
    @Test
    fun `toJson exports valid JSON with version and all alert fields`() {
        val alerts =
            listOf(
                AlertEntity(
                    id = 1L,
                    title = "Gatus Down",
                    body = "Service \"api\" unreachable\nCheck logs",
                    priority = "high",
                    source = "gatus",
                    url = "https://gatus.miron.work",
                    receivedAtEpochMs = 1_700_000_000_000L,
                    isRead = false,
                    imageUrl = "https://example.com/graph.png",
                    label = "neo2",
                    topic = "alerts",
                    dedupeKey = "gatus-api",
                    updateCount = 3,
                    updatedAtEpochMs = 1_700_000_010_000L,
                    isResolved = true,
                    archived = true,
                    archivedAtEpochMs = 1_700_000_020_000L,
                    sentAtEpochMs = 1_699_999_900_000L,
                ),
                AlertEntity(
                    id = 2L,
                    title = "Cron OK",
                    body = "Sync done",
                    priority = "low",
                    source = "",
                    url = "",
                    receivedAtEpochMs = 1_699_999_000_000L,
                    isRead = true,
                    imageUrl = "",
                ),
            )

        val jsonText = AlertExporter.toJson(alerts)
        val root = JSONObject(jsonText)

        assertEquals(1, root.getInt("version"))
        val array = root.getJSONArray("alerts")
        assertEquals(2, array.length())

        val first = array.getJSONObject(0)
        assertEquals(1L, first.getLong("id"))
        assertEquals("Gatus Down", first.getString("title"))
        assertEquals("Service \"api\" unreachable\nCheck logs", first.getString("body"))
        assertEquals("high", first.getString("priority"))
        assertEquals("gatus", first.getString("source"))
        assertEquals("neo2", first.getString("label"))
        assertEquals("https://gatus.miron.work", first.getString("url"))
        assertEquals("https://example.com/graph.png", first.getString("imageUrl"))
        assertEquals(1_700_000_000_000L, first.getLong("receivedAtEpochMs"))
        assertEquals(false, first.getBoolean("isRead"))
        assertEquals(true, first.getBoolean("archived"))
        assertEquals(1_699_999_900_000L, first.getLong("sentAtEpochMs"))
        assertEquals("alerts", first.getString("topic"))
        assertEquals("gatus-api", first.getString("dedupeKey"))
        assertEquals(3, first.getInt("updateCount"))
        assertEquals(1_700_000_010_000L, first.getLong("updatedAtEpochMs"))
        assertEquals(true, first.getBoolean("isResolved"))
        assertEquals(1_700_000_020_000L, first.getLong("archivedAtEpochMs"))

        val second = array.getJSONObject(1)
        assertEquals(2L, second.getLong("id"))
        assertEquals(true, second.getBoolean("isRead"))
        assertEquals("", second.getString("label"))
        assertTrue(second.has("label"))
        assertTrue(second.has("sentAtEpochMs"))
        assertTrue(second.isNull("sentAtEpochMs"))
        assertEquals("", second.getString("topic"))
        assertTrue(second.isNull("dedupeKey"))
        assertEquals(0, second.getInt("updateCount"))
        assertTrue(second.isNull("updatedAtEpochMs"))
        assertEquals(false, second.getBoolean("isResolved"))
        assertTrue(second.isNull("archivedAtEpochMs"))
    }

    @Test
    fun `toJson exports empty alerts array when list is empty`() {
        val root = JSONObject(AlertExporter.toJson(emptyList()))
        assertEquals(1, root.getInt("version"))
        assertEquals(0, root.getJSONArray("alerts").length())
    }

    @Test
    fun `toCsv exports RFC 4180 header and properly escapes commas quotes and newlines`() {
        val alerts =
            listOf(
                AlertEntity(
                    id = 42L,
                    title = "Disk, Full",
                    body = "Line 1\nLine \"2\"",
                    priority = "high",
                    source = "smartd",
                    url = "https://nas.local",
                    receivedAtEpochMs = 123456789L,
                    isRead = false,
                    imageUrl = "",
                    label = "backup",
                    topic = "storage",
                    dedupeKey = "disk-sda",
                    updateCount = 2,
                    updatedAtEpochMs = 123456999L,
                    isResolved = true,
                    archived = true,
                    archivedAtEpochMs = 123457000L,
                    sentAtEpochMs = 123450000L,
                ),
                AlertEntity(
                    id = 43L,
                    title = "Plain",
                    body = "No label",
                    priority = "low",
                    source = "cron",
                    url = "",
                    receivedAtEpochMs = 2L,
                    isRead = true,
                    imageUrl = "",
                ),
            )

        val csv = AlertExporter.toCsv(alerts)
        val expected =
            buildString {
                append(
                    "id,title,body,priority,source,url,image_url," +
                        "received_at_epoch_ms,is_read,label,archived,sent_at_epoch_ms," +
                        "topic,dedupe_key,update_count,updated_at_epoch_ms,is_resolved,archived_at_epoch_ms\n",
                )
                append(
                    "42,\"Disk, Full\",\"Line 1\nLine \"\"2\"\"\",high,smartd," +
                        "https://nas.local,,123456789,false,backup,true,123450000," +
                        "storage,disk-sda,2,123456999,true,123457000\n",
                )
                append("43,Plain,No label,low,cron,,,2,true,,false,,,,0,,false,\n")
            }
        assertEquals(expected, csv)
    }

    @Test
    fun `toCsv exports header only when list is empty`() {
        val csv = AlertExporter.toCsv(emptyList())
        assertTrue(
            csv.startsWith(
                "id,title,body,priority,source,url,image_url," +
                    "received_at_epoch_ms,is_read,label,archived,sent_at_epoch_ms," +
                    "topic,dedupe_key,update_count,updated_at_epoch_ms,is_resolved,archived_at_epoch_ms\n",
            ),
        )
        assertEquals(1, csv.trimEnd('\n').lines().size)
    }
}
