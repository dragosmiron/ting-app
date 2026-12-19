package work.miron.ting.config

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val MINUTES_PER_HOUR = 60
private const val HOURS_PER_DAY = 24
private const val DEFAULT_START_MINUTE = 22 * MINUTES_PER_HOUR
private const val DEFAULT_END_MINUTE = 7 * MINUTES_PER_HOUR

data class QuietHoursConfig(
    val enabled: Boolean = false,
    val startMinuteOfDay: Int = DEFAULT_START_MINUTE,
    val endMinuteOfDay: Int = DEFAULT_END_MINUTE,
    val allowHighPriorityBypass: Boolean = true,
) {
    fun isQuietAt(minuteOfDay: Int): Boolean {
        if (!enabled) return false
        return if (startMinuteOfDay == endMinuteOfDay) {
            false
        } else if (startMinuteOfDay < endMinuteOfDay) {
            minuteOfDay in startMinuteOfDay until endMinuteOfDay
        } else {
            minuteOfDay >= startMinuteOfDay || minuteOfDay < endMinuteOfDay
        }
    }
}

interface QuietHoursRepository {
    val config: StateFlow<QuietHoursConfig>

    fun load(): QuietHoursConfig

    fun save(config: QuietHoursConfig)
}

class SharedPreferencesQuietHoursRepository(
    private val prefs: SharedPreferences,
) : QuietHoursRepository {
    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    private val _config = MutableStateFlow(readFromPrefs())
    override val config: StateFlow<QuietHoursConfig> = _config.asStateFlow()

    override fun load(): QuietHoursConfig = readFromPrefs().also { _config.value = it }

    override fun save(config: QuietHoursConfig) {
        val normalized =
            config.copy(
                startMinuteOfDay = config.startMinuteOfDay.coerceIn(0, MAX_MINUTE_OF_DAY),
                endMinuteOfDay = config.endMinuteOfDay.coerceIn(0, MAX_MINUTE_OF_DAY),
            )
        prefs
            .edit()
            .putBoolean(KEY_ENABLED, normalized.enabled)
            .putInt(KEY_START_MINUTE, normalized.startMinuteOfDay)
            .putInt(KEY_END_MINUTE, normalized.endMinuteOfDay)
            .putBoolean(KEY_HIGH_BYPASS, normalized.allowHighPriorityBypass)
            .commit()
        _config.value = normalized
    }

    private fun readFromPrefs(): QuietHoursConfig =
        QuietHoursConfig(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            startMinuteOfDay = prefs.getInt(KEY_START_MINUTE, DEFAULT_START_MINUTE).coerceIn(0, MAX_MINUTE_OF_DAY),
            endMinuteOfDay = prefs.getInt(KEY_END_MINUTE, DEFAULT_END_MINUTE).coerceIn(0, MAX_MINUTE_OF_DAY),
            allowHighPriorityBypass = prefs.getBoolean(KEY_HIGH_BYPASS, true),
        )

    companion object {
        private const val PREFS_NAME = "ting_quiet_hours"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_START_MINUTE = "start_minute_of_day"
        private const val KEY_END_MINUTE = "end_minute_of_day"
        private const val KEY_HIGH_BYPASS = "allow_high_priority_bypass"
        private const val MAX_MINUTE_OF_DAY = HOURS_PER_DAY * MINUTES_PER_HOUR - 1
    }
}
