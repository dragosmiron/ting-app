package work.miron.ting.fcm

import java.util.concurrent.TimeUnit

const val CURRENT_SCHEMA_VERSION = 1
const val MIN_SUPPORTED_SCHEMA_VERSION = 1
val SCHEMA_WARNING_COOLDOWN_MS: Long = TimeUnit.HOURS.toMillis(24L)

enum class SchemaMismatch {
    UPDATE_APP,
    UPDATE_SERVER,
}

fun SchemaMismatch.updateInstruction(): String =
    when (this) {
        SchemaMismatch.UPDATE_APP -> "Update ting-app"
        SchemaMismatch.UPDATE_SERVER -> "Update ting-server"
    }

data class SchemaWarningCooldown(
    val versionKey: String,
    val lastWarnedMs: Long,
)

sealed interface SchemaEvaluation {
    data object Compatible : SchemaEvaluation

    data class Mismatch(
        val mismatch: SchemaMismatch,
        val versionKey: String,
    ) : SchemaEvaluation
}

fun evaluateSchemaVersion(
    raw: String?,
    minSupported: Int = MIN_SUPPORTED_SCHEMA_VERSION,
    current: Int = CURRENT_SCHEMA_VERSION,
): SchemaEvaluation {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return SchemaEvaluation.Mismatch(SchemaMismatch.UPDATE_SERVER, "missing")
    if (!trimmed.all { it in '0'..'9' }) {
        return SchemaEvaluation.Mismatch(SchemaMismatch.UPDATE_SERVER, "invalid")
    }
    val version =
        trimmed.toLongOrNull()?.takeIf { it > 0L }
            ?: return SchemaEvaluation.Mismatch(SchemaMismatch.UPDATE_SERVER, "invalid")
    return when {
        version > current.toLong() -> SchemaEvaluation.Mismatch(SchemaMismatch.UPDATE_APP, version.toString())
        version < minSupported.toLong() -> SchemaEvaluation.Mismatch(SchemaMismatch.UPDATE_SERVER, version.toString())
        else -> SchemaEvaluation.Compatible
    }
}

fun resolveServerId(raw: String?): String {
    val trimmed = raw?.trim().orEmpty()
    return trimmed.ifEmpty { HeartbeatWatchdog.DEFAULT_SERVER_ID }
}

internal fun shouldWarnSchemaMismatch(
    existing: SchemaWarningCooldown?,
    versionKey: String,
    nowEpochMs: Long,
): Boolean =
    existing == null ||
        existing.versionKey != versionKey ||
        nowEpochMs - existing.lastWarnedMs >= SCHEMA_WARNING_COOLDOWN_MS
