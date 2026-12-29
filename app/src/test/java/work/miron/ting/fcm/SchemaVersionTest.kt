package work.miron.ting.fcm

import org.junit.Assert.assertEquals
import org.junit.Test

class SchemaVersionTest {
    @Test
    fun `classifies missing blank and invalid schema versions as update server`() {
        val expected = SchemaEvaluation.Mismatch(SchemaMismatch.UPDATE_SERVER, "missing")
        assertEquals(expected, evaluateSchemaVersion(null))
        assertEquals(expected, evaluateSchemaVersion(""))
        assertEquals(expected, evaluateSchemaVersion("   "))

        val invalid = SchemaEvaluation.Mismatch(SchemaMismatch.UPDATE_SERVER, "invalid")
        assertEquals(invalid, evaluateSchemaVersion("abc"))
        assertEquals(invalid, evaluateSchemaVersion("1.5"))
        assertEquals(invalid, evaluateSchemaVersion("0"))
        assertEquals(invalid, evaluateSchemaVersion("-2"))
        assertEquals(invalid, evaluateSchemaVersion("+2"))
    }

    @Test
    fun `classifies versions within supported range as compatible`() {
        assertEquals(SchemaEvaluation.Compatible, evaluateSchemaVersion("1"))
        assertEquals(SchemaEvaluation.Compatible, evaluateSchemaVersion(" 1 "))
        assertEquals(
            SchemaEvaluation.Compatible,
            evaluateSchemaVersion("2", minSupported = 1, current = 3),
        )
    }

    @Test
    fun `classifies versions above current as update app with parsed key`() {
        assertEquals(
            SchemaEvaluation.Mismatch(SchemaMismatch.UPDATE_APP, "2"),
            evaluateSchemaVersion("2"),
        )
        assertEquals(
            SchemaEvaluation.Mismatch(SchemaMismatch.UPDATE_APP, "5"),
            evaluateSchemaVersion(" 5 "),
        )
    }

    @Test
    fun `classifies positive version below minimum as update server with parsed key`() {
        assertEquals(
            SchemaEvaluation.Mismatch(SchemaMismatch.UPDATE_SERVER, "1"),
            evaluateSchemaVersion("1", minSupported = 2, current = 3),
        )
    }

    @Test
    fun `classifies positive versions wider than Int as update app with parsed key`() {
        assertEquals(
            SchemaEvaluation.Mismatch(SchemaMismatch.UPDATE_APP, "2147483648"),
            evaluateSchemaVersion("2147483648"),
        )
        assertEquals(
            SchemaEvaluation.Mismatch(SchemaMismatch.UPDATE_APP, "9223372036854775807"),
            evaluateSchemaVersion(" 9223372036854775807 "),
        )
    }

    @Test
    fun `resolves server id from trimmed payload falling back to default`() {
        assertEquals("neo2", resolveServerId("  neo2  "))
        assertEquals(HeartbeatWatchdog.DEFAULT_SERVER_ID, resolveServerId(null))
        assertEquals(HeartbeatWatchdog.DEFAULT_SERVER_ID, resolveServerId(""))
        assertEquals(HeartbeatWatchdog.DEFAULT_SERVER_ID, resolveServerId("   "))
    }

    @Test
    fun `cooldown warns when missing changed or 24 hours elapsed`() {
        val start = 1_700_000_000_000L
        val hourMs = 3_600_000L
        assertEquals(true, shouldWarnSchemaMismatch(null, "missing", start))
        assertEquals(
            false,
            shouldWarnSchemaMismatch(SchemaWarningCooldown("missing", start), "missing", start + 23 * hourMs),
        )
        assertEquals(
            true,
            shouldWarnSchemaMismatch(SchemaWarningCooldown("missing", start), "missing", start + 24 * hourMs),
        )
        assertEquals(
            true,
            shouldWarnSchemaMismatch(SchemaWarningCooldown("missing", start), "2", start + 1_000L),
        )
    }
}
