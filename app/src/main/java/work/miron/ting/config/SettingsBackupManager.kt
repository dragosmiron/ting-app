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
    private const val MAX_MINUTE_OF_DAY = 24 * 60 - 1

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
                put("insistentHighPriority", backup.preferences.insistentHighPriority)
                put(
                    "retention",
                    JSONObject().apply {
                        put("enabled", backup.retention.enabled)
                        if (backup.retention.maxAgeDays != null) {
                            put("maxAgeDays", backup.retention.maxAgeDays)
                        } else {
                            put("maxAgeDays", JSONObject.NULL)
                        }
                        if (backup.retention.maxCount != null) {
                            put("maxCount", backup.retention.maxCount)
                        } else {
                            put("maxCount", JSONObject.NULL)
                        }
                    },
                )
                put(
                    "quietHours",
                    JSONObject().apply {
                        put("enabled", backup.quietHours.enabled)
                        put("startMinuteOfDay", backup.quietHours.startMinuteOfDay)
                        put("endMinuteOfDay", backup.quietHours.endMinuteOfDay)
                        put("allowHighPriorityBypass", backup.quietHours.allowHighPriorityBypass)
                    },
                )
                put(
                    "mutedSources",
                    JSONArray().apply {
                        backup.mutedSources.forEach { muted ->
                            put(
                                JSONObject().apply {
                                    put("source", muted.source)
                                    if (muted.mutedUntilEpochMs != null) {
                                        put("mutedUntilEpochMs", muted.mutedUntilEpochMs)
                                    } else {
                                        put("mutedUntilEpochMs", JSONObject.NULL)
                                    }
                                },
                            )
                        }
                    },
                )
                if (includeFirebaseConfig && backup.firebaseConfig != null) {
                    put(
                        "firebaseConfig",
                        JSONObject().apply {
                            put("projectId", backup.firebaseConfig.projectId)
                            put("applicationId", backup.firebaseConfig.applicationId)
                            put("apiKey", backup.firebaseConfig.apiKey)
                            put("gcmSenderId", backup.firebaseConfig.gcmSenderId)
                        },
                    )
                }
            }
        return root.toString(2)
    }

    fun parse(rawJson: String): Result<SettingsBackup> {
        if (rawJson.isBlank()) {
            return Result.failure(IllegalArgumentException("Backup file is empty."))
        }

        val root =
            try {
                JSONObject(rawJson)
            } catch (e: JSONException) {
                return Result.failure(IllegalArgumentException("Invalid JSON in backup file: ${e.message}", e))
            }

        val versionVal = root.opt("version")
        if (versionVal !is Int || versionVal != SettingsBackup.CURRENT_VERSION) {
            return Result.failure(
                IllegalArgumentException(
                    "Unsupported or missing backup version (expected ${SettingsBackup.CURRENT_VERSION}).",
                ),
            )
        }

        val preferences = parsePreferences(root).getOrElse { return Result.failure(it) }
        val retention = parseRetention(root).getOrElse { return Result.failure(it) }
        val quietHours = parseQuietHours(root).getOrElse { return Result.failure(it) }
        val mutedSources = parseMutedSources(root).getOrElse { return Result.failure(it) }
        val firebaseConfig = parseFirebaseConfig(root).getOrElse { return Result.failure(it) }

        return Result.success(
            SettingsBackup(
                version = versionVal,
                preferences = preferences,
                retention = retention,
                quietHours = quietHours,
                mutedSources = mutedSources,
                firebaseConfig = firebaseConfig,
            ),
        )
    }

    private fun parsePreferences(root: JSONObject): Result<TingPreferences> {
        val subscribedTopics =
            if (root.has("subscribedTopics") && !root.isNull("subscribedTopics")) {
                val array =
                    root.optJSONArray("subscribedTopics")
                        ?: return Result.failure(IllegalArgumentException("Invalid subscribedTopics list in backup."))
                val topics = ArrayList<String>(array.length())
                for (i in 0 until array.length()) {
                    val raw =
                        array.opt(i) as? String
                            ?: return Result.failure(IllegalArgumentException("Invalid topic entry at index $i in backup."))
                    val trimmed = raw.trim()
                    if (!isValidFcmTopic(trimmed)) {
                        return Result.failure(
                            IllegalArgumentException("Invalid FCM topic name '$trimmed' in backup."),
                        )
                    }
                    if (trimmed !in topics) {
                        topics.add(trimmed)
                    }
                }
                topics
            } else if (root.has("topicName") && !root.isNull("topicName")) {
                val raw =
                    root.opt("topicName") as? String
                        ?: return Result.failure(IllegalArgumentException("Invalid topicName in backup."))
                val trimmed = raw.trim()
                if (!isValidFcmTopic(trimmed)) {
                    return Result.failure(
                        IllegalArgumentException("Invalid FCM topic name '$trimmed' in backup."),
                    )
                }
                listOf(trimmed)
            } else {
                listOf(TingPreferences.DEFAULT_TOPIC)
            }

        val redactLockScreen =
            if (root.has("redactLockScreen") && !root.isNull("redactLockScreen")) {
                root.opt("redactLockScreen") as? Boolean
                    ?: return Result.failure(IllegalArgumentException("Invalid redactLockScreen flag in backup."))
            } else {
                false
            }

        val insistentHighPriority =
            if (root.has("insistentHighPriority") && !root.isNull("insistentHighPriority")) {
                root.opt("insistentHighPriority") as? Boolean
                    ?: return Result.failure(IllegalArgumentException("Invalid insistentHighPriority flag in backup."))
            } else {
                false
            }

        return Result.success(
            TingPreferences(
                subscribedTopics = subscribedTopics,
                redactLockScreen = redactLockScreen,
                insistentHighPriority = insistentHighPriority,
            ),
        )
    }

    private fun parseRetention(root: JSONObject): Result<RetentionPreferences> {
        if (!root.has("retention") || root.isNull("retention")) {
            return Result.success(RetentionPreferences())
        }
        val obj =
            root.optJSONObject("retention")
                ?: return Result.failure(IllegalArgumentException("Invalid retention section in backup."))

        val enabled =
            if (obj.has("enabled") && !obj.isNull("enabled")) {
                obj.opt("enabled") as? Boolean
                    ?: return Result.failure(IllegalArgumentException("Invalid retention.enabled flag in backup."))
            } else {
                false
            }

        val maxAgeDays =
            parsePositiveOptionalInt(obj, "maxAgeDays", "retention.maxAgeDays")
                .getOrElse { return Result.failure(it) }
        val maxCount =
            parsePositiveOptionalInt(obj, "maxCount", "retention.maxCount")
                .getOrElse { return Result.failure(it) }

        return Result.success(
            RetentionPreferences(
                enabled = enabled,
                maxAgeDays = maxAgeDays,
                maxCount = maxCount,
            ),
        )
    }

    private fun parsePositiveOptionalInt(
        obj: JSONObject,
        key: String,
        label: String,
    ): Result<Int?> {
        if (!obj.has(key) || obj.isNull(key)) return Result.success(null)
        val raw = obj.opt(key)
        val value =
            (raw as? Number)?.toInt()?.takeIf { raw is Int || raw is Long }
                ?: return Result.failure(IllegalArgumentException("Invalid $label value in backup."))
        if (value <= 0) {
            return Result.failure(IllegalArgumentException("$label in backup must be positive."))
        }
        return Result.success(value)
    }

    private fun parseQuietHours(root: JSONObject): Result<QuietHoursConfig> {
        if (!root.has("quietHours") || root.isNull("quietHours")) {
            return Result.success(QuietHoursConfig())
        }
        val obj =
            root.optJSONObject("quietHours")
                ?: return Result.failure(IllegalArgumentException("Invalid Quiet Hours section in backup."))

        val enabled =
            if (obj.has("enabled") && !obj.isNull("enabled")) {
                obj.opt("enabled") as? Boolean
                    ?: return Result.failure(IllegalArgumentException("Invalid Quiet Hours enabled flag in backup."))
            } else {
                false
            }

        val start =
            if (obj.has("startMinuteOfDay") && !obj.isNull("startMinuteOfDay")) {
                (obj.opt("startMinuteOfDay") as? Number)?.toInt()
                    ?: return Result.failure(IllegalArgumentException("Invalid Quiet Hours start time in backup."))
            } else {
                22 * 60
            }
        val end =
            if (obj.has("endMinuteOfDay") && !obj.isNull("endMinuteOfDay")) {
                (obj.opt("endMinuteOfDay") as? Number)?.toInt()
                    ?: return Result.failure(IllegalArgumentException("Invalid Quiet Hours end time in backup."))
            } else {
                7 * 60
            }
        if (start !in 0..MAX_MINUTE_OF_DAY || end !in 0..MAX_MINUTE_OF_DAY) {
            return Result.failure(
                IllegalArgumentException("Quiet Hours times in backup must be between 0 and $MAX_MINUTE_OF_DAY."),
            )
        }

        val bypass =
            if (obj.has("allowHighPriorityBypass") && !obj.isNull("allowHighPriorityBypass")) {
                obj.opt("allowHighPriorityBypass") as? Boolean
                    ?: return Result.failure(IllegalArgumentException("Invalid Quiet Hours bypass flag in backup."))
            } else {
                true
            }

        return Result.success(
            QuietHoursConfig(
                enabled = enabled,
                startMinuteOfDay = start,
                endMinuteOfDay = end,
                allowHighPriorityBypass = bypass,
            ),
        )
    }

    private fun parseMutedSources(root: JSONObject): Result<List<MutedSourceEntity>> {
        if (!root.has("mutedSources") || root.isNull("mutedSources")) {
            return Result.success(emptyList())
        }
        val array =
            root.optJSONArray("mutedSources")
                ?: return Result.failure(IllegalArgumentException("Invalid mutedSources list in backup."))

        val result = ArrayList<MutedSourceEntity>(array.length())
        for (i in 0 until array.length()) {
            val item =
                array.optJSONObject(i)
                    ?: return Result.failure(IllegalArgumentException("Invalid muted source entry at index $i."))
            val source = (item.opt("source") as? String)?.trim().orEmpty()
            if (source.isEmpty()) {
                return Result.failure(IllegalArgumentException("Muted source at index $i cannot be blank."))
            }
            val mutedUntil =
                if (item.has("mutedUntilEpochMs") && !item.isNull("mutedUntilEpochMs")) {
                    (item.opt("mutedUntilEpochMs") as? Number)?.toLong()
                        ?: return Result.failure(
                            IllegalArgumentException("Invalid mutedUntilEpochMs for muted source '$source'."),
                        )
                } else {
                    null
                }
            result.add(MutedSourceEntity(source = source, mutedUntilEpochMs = mutedUntil))
        }
        return Result.success(result)
    }

    private fun parseFirebaseConfig(root: JSONObject): Result<FirebaseConfig?> {
        if (!root.has("firebaseConfig") || root.isNull("firebaseConfig")) {
            return Result.success(null)
        }
        val obj =
            root.optJSONObject("firebaseConfig")
                ?: return Result.failure(IllegalArgumentException("Invalid Firebase Config section in backup."))

        val projectId = (obj.opt("projectId") as? String)?.trim().orEmpty()
        val applicationId = (obj.opt("applicationId") as? String)?.trim().orEmpty()
        val apiKey = (obj.opt("apiKey") as? String)?.trim().orEmpty()
        val gcmSenderId = (obj.opt("gcmSenderId") as? String)?.trim().orEmpty()

        if (projectId.isEmpty() || applicationId.isEmpty() || apiKey.isEmpty() || gcmSenderId.isEmpty()) {
            return Result.failure(
                IllegalArgumentException("Firebase Config in backup is missing required fields."),
            )
        }

        return Result.success(
            FirebaseConfig(
                projectId = projectId,
                applicationId = applicationId,
                apiKey = apiKey,
                gcmSenderId = gcmSenderId,
            ),
        )
    }
}
