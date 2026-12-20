package work.miron.ting.config

import android.content.Context
import android.content.SharedPreferences

data class RetentionPreferences(
    val enabled: Boolean = false,
    val maxAgeDays: Int? = null,
    val maxCount: Int? = null,
    val archiveMaxAgeDays: Int? = RetentionPreferences.DEFAULT_ARCHIVE_MAX_AGE_DAYS,
) {
    companion object {
        const val DEFAULT_ARCHIVE_MAX_AGE_DAYS = 30
    }
}

interface RetentionPreferencesRepository {
    fun load(): RetentionPreferences

    fun save(preferences: RetentionPreferences)
}

class SharedPreferencesRetentionPreferencesRepository(
    private val prefs: SharedPreferences,
) : RetentionPreferencesRepository {
    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    override fun load(): RetentionPreferences {
        val enabled = prefs.getBoolean(KEY_ENABLED, false)
        val maxAgeDays =
            if (prefs.contains(KEY_MAX_AGE_DAYS)) {
                prefs.getInt(KEY_MAX_AGE_DAYS, 0).takeIf { it > 0 }
            } else {
                null
            }
        val maxCount =
            if (prefs.contains(KEY_MAX_COUNT)) {
                prefs.getInt(KEY_MAX_COUNT, 0).takeIf { it > 0 }
            } else {
                null
            }
        val archiveMaxAgeDays =
            if (prefs.contains(KEY_ARCHIVE_MAX_AGE_DAYS)) {
                prefs.getInt(KEY_ARCHIVE_MAX_AGE_DAYS, RetentionPreferences.DEFAULT_ARCHIVE_MAX_AGE_DAYS)
            } else {
                RetentionPreferences.DEFAULT_ARCHIVE_MAX_AGE_DAYS
            }
        return RetentionPreferences(
            enabled = enabled,
            maxAgeDays = maxAgeDays,
            maxCount = maxCount,
            archiveMaxAgeDays = archiveMaxAgeDays,
        )
    }

    override fun save(preferences: RetentionPreferences) {
        prefs.edit().apply {
            putBoolean(KEY_ENABLED, preferences.enabled)
            val age = preferences.maxAgeDays?.takeIf { it > 0 }
            if (age != null) {
                putInt(KEY_MAX_AGE_DAYS, age)
            } else {
                remove(KEY_MAX_AGE_DAYS)
            }
            val count = preferences.maxCount?.takeIf { it > 0 }
            if (count != null) {
                putInt(KEY_MAX_COUNT, count)
            } else {
                remove(KEY_MAX_COUNT)
            }
            putInt(
                KEY_ARCHIVE_MAX_AGE_DAYS,
                preferences.archiveMaxAgeDays ?: RetentionPreferences.DEFAULT_ARCHIVE_MAX_AGE_DAYS,
            )
            commit()
        }
    }

    companion object {
        private const val PREFS_NAME = "ting_retention_prefs"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_MAX_AGE_DAYS = "max_age_days"
        private const val KEY_MAX_COUNT = "max_count"
        private const val KEY_ARCHIVE_MAX_AGE_DAYS = "archive_max_age_days"
    }
}
