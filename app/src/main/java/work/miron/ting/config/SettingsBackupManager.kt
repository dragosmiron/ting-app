package work.miron.ting.config

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import work.miron.ting.data.MutedSourceEntity

data class SettingsBackup(
    val version: Int = CURRENT_VERSION,
    val preferences: TingPreferences = TingPreferences(),
    val retention: RetentionPreferences = RetentionPreferences(),
    val quietHours: QuietHoursConfig = QuietHoursConfig(),
    val mutedSources: List<MutedSourceEntity> = emptyList(),
    val firebaseConfig: FirebaseConfig? = null,
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}

/**
 * Serializes, validates, and parses portable Ting settings backups.
 * Sensitive Firebase Config is excluded unless explicitly requested.
 */
object SettingsBackupManager {
    private const val MINUTES_PER_HOUR = 60
    private const val HOURS_PER_DAY = 24
    private const val DEFAULT_QUIET_START_MINUTE = 22 * MINUTES_PER_HOUR
    private const val DEFAULT_QUIET_END_MINUTE = 7 * MINUTES_PER_HOUR
    private const val MAX_MINUTE_OF_DAY = HOURS_PER_DAY * MINUTES_PER_HOUR - 1

    fun toJson(
        backup: SettingsBackup,
        includeFirebaseConfig: Boolean = false,
    ): String {
        val root =
            JSONObject().apply {
                put("version", SettingsBackup.CURRENT_VERSION)
                put("topicName", backup.preferences.topicName)
                put("subscribedTopics", JSONArray(backup.preferences.subscribedTopics))
                put("redactLockScreen", backup.preferences.redactLockScreen)
                put("insistentUrgent", backup.preferences.insistentUrgent)
                put("retention", retentionJson(backup.retention))
                put("quietHours", quietHoursJson(backup.quietHours))
                put("mutedSources", mutedSourcesJson(backup.mutedSources))
                if (includeFirebaseConfig && backup.firebaseConfig != null) {
                    put("firebaseConfig", firebaseConfigJson(backup.firebaseConfig))
                }
            }
        return root.toString(2)
    }

    fun parse(rawJson: String): Result<SettingsBackup> =
        if (rawJson.isBlank()) {
            Result.failure(IllegalArgumentException("Backup file is empty."))
        } else {
            try {
                parseRoot(JSONObject(rawJson))
            } catch (e: JSONException) {
                Result.failure(IllegalArgumentException("Invalid JSON in backup file: ${e.message}", e))
            }
        }

    private fun parseRoot(root: JSONObject): Result<SettingsBackup> =
        try {
            val version = root.opt("version")
            require(version is Int && version == SettingsBackup.CURRENT_VERSION) {
                "Unsupported or missing backup version (expected ${SettingsBackup.CURRENT_VERSION})."
            }
            Result.success(
                SettingsBackup(
                    version = version,
                    preferences = parsePreferences(root),
                    retention = parseRetention(root),
                    quietHours = parseQuietHours(root),
                    mutedSources = parseMutedSources(root),
                    firebaseConfig = parseFirebaseConfig(root),
                ),
            )
        } catch (e: IllegalArgumentException) {
            Result.failure(e)
        }

    private fun parsePreferences(root: JSONObject): TingPreferences {
        val subscribedTopics =
            if (root.has("subscribedTopics") && !root.isNull("subscribedTopics")) {
                val array =
                    root.optJSONArray("subscribedTopics")
                        ?: throw IllegalArgumentException("Invalid subscribedTopics list in backup.")
                (0 until array.length()).map { index ->
                    (array.opt(index) as? String)
                        ?: throw IllegalArgumentException("Invalid topic at index $index in backup.")
                }
            } else {
                listOf(root.optString("topicName", TingPreferences.DEFAULT_TOPIC))
            }
        require(subscribedTopics.isNotEmpty() && subscribedTopics.all { isValidFcmTopic(it) }) {
            "Invalid topic name in backup."
        }
        return TingPreferences(
            subscribedTopics = subscribedTopics,
            redactLockScreen = optionalBoolean(root, "redactLockScreen", "redactLockScreen", false),
            insistentUrgent = optionalBoolean(root, "insistentUrgent", "insistentUrgent", false),
        )
    }

    private fun parseRetention(root: JSONObject): RetentionPreferences =
        if (!root.has("retention") || root.isNull("retention")) {
            RetentionPreferences()
        } else {
            val obj =
                requireNotNull(root.optJSONObject("retention")) {
                    "Invalid retention section in backup."
                }
            RetentionPreferences(
                enabled = optionalBoolean(obj, "enabled", "retention.enabled", false),
                maxAgeDays = parsePositiveOptionalInt(obj, "maxAgeDays", "retention.maxAgeDays"),
                maxCount = parsePositiveOptionalInt(obj, "maxCount", "retention.maxCount"),
                archiveMaxAgeDays = parseArchiveMaxAgeDays(obj),
            )
        }

    private fun parseQuietHours(root: JSONObject): QuietHoursConfig {
        if (!root.has("quietHours") || root.isNull("quietHours")) {
            return QuietHoursConfig()
        }
        val obj =
            root.optJSONObject("quietHours")
                ?: throw IllegalArgumentException("Invalid Quiet Hours section in backup.")
        val start = optionalInt(obj, "startMinuteOfDay", "Quiet Hours start time", DEFAULT_QUIET_START_MINUTE)
        val end = optionalInt(obj, "endMinuteOfDay", "Quiet Hours end time", DEFAULT_QUIET_END_MINUTE)
        require(start in 0..MAX_MINUTE_OF_DAY && end in 0..MAX_MINUTE_OF_DAY) {
            "Quiet Hours times in backup must be between 0 and $MAX_MINUTE_OF_DAY."
        }
        return QuietHoursConfig(
            enabled = optionalBoolean(obj, "enabled", "Quiet Hours enabled", false),
            startMinuteOfDay = start,
            endMinuteOfDay = end,
            allowUrgentBypass = optionalBoolean(obj, "allowUrgentBypass", "Quiet Hours bypass", true),
        )
    }

    private fun parseMutedSources(root: JSONObject): List<MutedSourceEntity> {
        if (!root.has("mutedSources") || root.isNull("mutedSources")) {
            return emptyList()
        }
        val array =
            requireNotNull(root.optJSONArray("mutedSources")) {
                "Invalid mutedSources list in backup."
            }
        return (0 until array.length()).map { index ->
            val item =
                requireNotNull(array.optJSONObject(index)) {
                    "Invalid muted source entry at index $index."
                }
            val source = (item.opt("source") as? String)?.trim().orEmpty()
            require(source.isNotEmpty()) { "Muted source at index $index cannot be blank." }
            val mutedUntil =
                if (item.has("mutedUntilEpochMs") && !item.isNull("mutedUntilEpochMs")) {
                    requireNotNull((item.opt("mutedUntilEpochMs") as? Number)?.toLong()) {
                        "Invalid mutedUntilEpochMs for muted source '$source'."
                    }
                } else {
                    null
                }
            MutedSourceEntity(source = source, mutedUntilEpochMs = mutedUntil)
        }
    }

    private fun parseFirebaseConfig(root: JSONObject): FirebaseConfig? {
        if (!root.has("firebaseConfig") || root.isNull("firebaseConfig")) {
            return null
        }
        val obj =
            root.optJSONObject("firebaseConfig")
                ?: throw IllegalArgumentException("Invalid Firebase Config section in backup.")
        val config =
            FirebaseConfig(
                projectId = (obj.opt("projectId") as? String)?.trim().orEmpty(),
                applicationId = (obj.opt("applicationId") as? String)?.trim().orEmpty(),
                apiKey = (obj.opt("apiKey") as? String)?.trim().orEmpty(),
                gcmSenderId = (obj.opt("gcmSenderId") as? String)?.trim().orEmpty(),
            )
        require(
            listOf(config.projectId, config.applicationId, config.apiKey, config.gcmSenderId).none { it.isEmpty() },
        ) {
            "Firebase Config in backup is missing required fields."
        }
        return config
    }
}

private fun retentionJson(retention: RetentionPreferences): JSONObject =
    JSONObject().apply {
        put("enabled", retention.enabled)
        put("maxAgeDays", retention.maxAgeDays ?: JSONObject.NULL)
        put("maxCount", retention.maxCount ?: JSONObject.NULL)
        put("archiveMaxAgeDays", retention.archiveMaxAgeDays ?: JSONObject.NULL)
    }

private fun quietHoursJson(quietHours: QuietHoursConfig): JSONObject =
    JSONObject().apply {
        put("enabled", quietHours.enabled)
        put("startMinuteOfDay", quietHours.startMinuteOfDay)
        put("endMinuteOfDay", quietHours.endMinuteOfDay)
        put("allowUrgentBypass", quietHours.allowUrgentBypass)
    }

private fun mutedSourcesJson(mutedSources: List<MutedSourceEntity>): JSONArray =
    JSONArray().apply {
        mutedSources.forEach { muted ->
            put(
                JSONObject().apply {
                    put("source", muted.source)
                    put("mutedUntilEpochMs", muted.mutedUntilEpochMs ?: JSONObject.NULL)
                },
            )
        }
    }

private fun firebaseConfigJson(config: FirebaseConfig): JSONObject =
    JSONObject().apply {
        put("projectId", config.projectId)
        put("applicationId", config.applicationId)
        put("apiKey", config.apiKey)
        put("gcmSenderId", config.gcmSenderId)
    }

private fun optionalBoolean(
    obj: JSONObject,
    key: String,
    label: String,
    default: Boolean,
): Boolean =
    if (obj.has(key) && !obj.isNull(key)) {
        obj.opt(key) as? Boolean ?: throw IllegalArgumentException("Invalid $label flag in backup.")
    } else {
        default
    }

private fun optionalInt(
    obj: JSONObject,
    key: String,
    label: String,
    default: Int,
): Int =
    if (obj.has(key) && !obj.isNull(key)) {
        (obj.opt(key) as? Number)?.toInt()
            ?: throw IllegalArgumentException("Invalid $label in backup.")
    } else {
        default
    }

private fun parsePositiveOptionalInt(
    obj: JSONObject,
    key: String,
    label: String,
): Int? {
    if (!obj.has(key) || obj.isNull(key)) return null
    val raw = obj.opt(key)
    val value =
        (raw as? Number)?.toInt()?.takeIf { raw is Int || raw is Long }
            ?: throw IllegalArgumentException("Invalid $label value in backup.")
    require(value > 0) { "$label in backup must be positive." }
    return value
}

private fun parseArchiveMaxAgeDays(obj: JSONObject): Int? {
    if (!obj.has("archiveMaxAgeDays") || obj.isNull("archiveMaxAgeDays")) {
        return RetentionPreferences.DEFAULT_ARCHIVE_MAX_AGE_DAYS
    }
    val raw = obj.opt("archiveMaxAgeDays")
    val value =
        (raw as? Number)?.toInt()
            ?: throw IllegalArgumentException("Invalid archiveMaxAgeDays value in backup.")
    require(value >= 0) { "archiveMaxAgeDays in backup must not be negative." }
    return value
}
