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

    override fun load(): RetentionPreferences =
        RetentionPreferences(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            maxAgeDays = positiveInt(KEY_MAX_AGE_DAYS),
            maxCount = positiveInt(KEY_MAX_COUNT),
            archiveMaxAgeDays =
                if (prefs.contains(KEY_ARCHIVE_MAX_AGE_DAYS)) {
                    prefs.getInt(KEY_ARCHIVE_MAX_AGE_DAYS, RetentionPreferences.DEFAULT_ARCHIVE_MAX_AGE_DAYS)
                } else {
                    RetentionPreferences.DEFAULT_ARCHIVE_MAX_AGE_DAYS
                },
        )

    override fun save(preferences: RetentionPreferences) {
        prefs.edit().apply {
            putBoolean(KEY_ENABLED, preferences.enabled)
            putPositiveIntOrRemove(KEY_MAX_AGE_DAYS, preferences.maxAgeDays)
            putPositiveIntOrRemove(KEY_MAX_COUNT, preferences.maxCount)
            putInt(
                KEY_ARCHIVE_MAX_AGE_DAYS,
                preferences.archiveMaxAgeDays ?: RetentionPreferences.DEFAULT_ARCHIVE_MAX_AGE_DAYS,
            )
            commit()
        }
    }

    private fun positiveInt(k: String): Int? = if (prefs.contains(k)) prefs.getInt(k, 0).takeIf { it > 0 } else null

    private fun SharedPreferences.Editor.putPositiveIntOrRemove(
        key: String,
        value: Int?,
    ) {
        val positive = value?.takeIf { it > 0 }
        if (positive != null) putInt(key, positive) else remove(key)
    }

    companion object {
        private const val PREFS_NAME = "ting_retention_prefs"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_MAX_AGE_DAYS = "max_age_days"
        private const val KEY_MAX_COUNT = "max_count"
        private const val KEY_ARCHIVE_MAX_AGE_DAYS = "archive_max_age_days"
    }
}
