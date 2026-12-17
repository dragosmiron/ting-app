package work.miron.ting.config

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TingPreferences(
    val topicName: String = DEFAULT_TOPIC,
    val redactLockScreen: Boolean = false
) {
    companion object {
        const val DEFAULT_TOPIC = "alerts"
    }
}

interface TingPreferencesRepository {
    val preferences: StateFlow<TingPreferences>
    fun load(): TingPreferences
    fun setTopicName(topicName: String)
    fun setRedactLockScreen(redact: Boolean)
}

private val FCM_TOPIC_REGEX = Regex("""^[a-zA-Z0-9\-_.~%]{1,900}$""")

fun isValidFcmTopic(topic: String): Boolean = FCM_TOPIC_REGEX.matches(topic.trim())

/**
 * Synchronous SharedPreferences-backed preferences store so TingApplication and
 * AndroidNotificationPresenter can read Topic and privacy settings without async races.
 */
class SharedPreferencesTingPreferencesRepository(
    private val prefs: SharedPreferences
) : TingPreferencesRepository {

    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    private val _preferences = MutableStateFlow(readFromPrefs())
    override val preferences: StateFlow<TingPreferences> = _preferences.asStateFlow()

    override fun load(): TingPreferences = readFromPrefs()

    override fun setTopicName(topicName: String) {
        val trimmed = topicName.trim()
        require(isValidFcmTopic(trimmed)) {
            "Topic name must be 1-900 characters matching [a-zA-Z0-9-_.~%]"
        }
        prefs.edit().putString(KEY_TOPIC_NAME, trimmed).commit()
        _preferences.value = readFromPrefs()
    }

    override fun setRedactLockScreen(redact: Boolean) {
        prefs.edit().putBoolean(KEY_REDACT_LOCK_SCREEN, redact).commit()
        _preferences.value = readFromPrefs()
    }

    private fun readFromPrefs(): TingPreferences {
        val storedTopic = prefs.getString(KEY_TOPIC_NAME, null)?.trim()
        val topic = if (storedTopic != null && isValidFcmTopic(storedTopic)) {
            storedTopic
        } else {
            TingPreferences.DEFAULT_TOPIC
        }
        val redact = prefs.getBoolean(KEY_REDACT_LOCK_SCREEN, false)
        return TingPreferences(
            topicName = topic,
            redactLockScreen = redact
        )
    }

    companion object {
        private const val PREFS_NAME = "ting_preferences"
        private const val KEY_TOPIC_NAME = "topic_name"
        private const val KEY_REDACT_LOCK_SCREEN = "redact_lock_screen"
    }
}

class InMemoryTingPreferencesRepository(
    initial: TingPreferences = TingPreferences()
) : TingPreferencesRepository {
    private val _preferences = MutableStateFlow(initial)
    override val preferences: StateFlow<TingPreferences> = _preferences.asStateFlow()

    override fun load(): TingPreferences = _preferences.value

    override fun setTopicName(topicName: String) {
        val trimmed = topicName.trim()
        require(isValidFcmTopic(trimmed)) {
            "Topic name must be 1-900 characters matching [a-zA-Z0-9-_.~%]"
        }
        _preferences.value = _preferences.value.copy(topicName = trimmed)
    }

    override fun setRedactLockScreen(redact: Boolean) {
        _preferences.value = _preferences.value.copy(redactLockScreen = redact)
    }
}
