package work.miron.ting.config

import android.content.Context
import android.content.SharedPreferences

data class RetentionPreferences(
    val enabled: Boolean = false,
    val maxAgeDays: Int? = null,
    val maxCount: Int? = null,
)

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
        return RetentionPreferences(
            enabled = enabled,
            maxAgeDays = maxAgeDays,
            maxCount = maxCount,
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
            commit()
        }
    }

    companion object {
        private const val PREFS_NAME = "ting_retention_prefs"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_MAX_AGE_DAYS = "max_age_days"
        private const val KEY_MAX_COUNT = "max_count"
    }
}
