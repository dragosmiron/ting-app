package work.miron.ting.config

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException

data class TingPreferences(
    val subscribedTopics: List<String> = listOf(DEFAULT_TOPIC),
    val redactLockScreen: Boolean = false,
    val insistentHighPriority: Boolean = false,
) {
    val topicName: String
        get() = subscribedTopics.firstOrNull() ?: DEFAULT_TOPIC

    companion object {
        const val DEFAULT_TOPIC = "alerts"
    }
}

interface TingPreferencesRepository {
    val preferences: StateFlow<TingPreferences>

    fun load(): TingPreferences

    fun setSubscribedTopics(topics: List<String>)

    fun addTopic(topicName: String)

    fun removeTopic(topicName: String)

    fun setTopicName(topicName: String)

    fun setRedactLockScreen(redact: Boolean)

    fun setInsistentHighPriority(enabled: Boolean)
}

private val FCM_TOPIC_REGEX = Regex("""^[a-zA-Z0-9\-_.~%]{1,900}$""")

fun isValidFcmTopic(topic: String): Boolean = FCM_TOPIC_REGEX.matches(topic.trim())

/**
 * Synchronous SharedPreferences-backed preferences store so TingApplication and
 * AndroidNotificationPresenter can read Topic and privacy settings without async races.
 */
class SharedPreferencesTingPreferencesRepository(
    private val prefs: SharedPreferences,
) : TingPreferencesRepository {
    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    private val _preferences = MutableStateFlow(readFromPrefs())
    override val preferences: StateFlow<TingPreferences> = _preferences.asStateFlow()

    override fun load(): TingPreferences = readFromPrefs()

    override fun setSubscribedTopics(topics: List<String>) {
        val normalized = normalizeAndValidateTopics(topics)
        prefs.edit().putString(KEY_SUBSCRIBED_TOPICS, JSONArray(normalized).toString()).commit()
        _preferences.value = readFromPrefs()
    }

    override fun addTopic(topicName: String) {
        val trimmed = topicName.trim()
        require(isValidFcmTopic(trimmed)) {
            "Topic name must be 1-900 characters matching [a-zA-Z0-9-_.~%]"
        }
        val current = readFromPrefs().subscribedTopics
        if (trimmed !in current) {
            setSubscribedTopics(current + trimmed)
        }
    }

    override fun removeTopic(topicName: String) {
        val trimmed = topicName.trim()
        val current = readFromPrefs().subscribedTopics
        if (trimmed in current) {
            setSubscribedTopics(current.filterNot { it == trimmed })
        }
    }

    override fun setTopicName(topicName: String) {
        val trimmed = topicName.trim()
        require(isValidFcmTopic(trimmed)) {
            "Topic name must be 1-900 characters matching [a-zA-Z0-9-_.~%]"
        }
        setSubscribedTopics(listOf(trimmed))
    }

    override fun setRedactLockScreen(redact: Boolean) {
        prefs.edit().putBoolean(KEY_REDACT_LOCK_SCREEN, redact).commit()
        _preferences.value = readFromPrefs()
    }

    override fun setInsistentHighPriority(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_INSISTENT_HIGH_PRIORITY, enabled).commit()
        _preferences.value = readFromPrefs()
    }

    private fun readFromPrefs(): TingPreferences {
        val topics =
            if (prefs.contains(KEY_SUBSCRIBED_TOPICS)) {
                parseTopicsJson(prefs.getString(KEY_SUBSCRIBED_TOPICS, null))
            } else {
                val storedTopic = prefs.getString(KEY_TOPIC_NAME, null)?.trim()
                if (storedTopic != null && isValidFcmTopic(storedTopic)) {
                    listOf(storedTopic)
                } else {
                    listOf(TingPreferences.DEFAULT_TOPIC)
                }
            }
        val redact = prefs.getBoolean(KEY_REDACT_LOCK_SCREEN, false)
        val insistent = prefs.getBoolean(KEY_INSISTENT_HIGH_PRIORITY, false)
        return TingPreferences(
            subscribedTopics = topics,
            redactLockScreen = redact,
            insistentHighPriority = insistent,
        )
    }

    private fun parseTopicsJson(raw: String?): List<String> {
        if (raw == null) return listOf(TingPreferences.DEFAULT_TOPIC)
        return try {
            val array = JSONArray(raw)
            val result = ArrayList<String>(array.length())
            for (i in 0 until array.length()) {
                val item = (array.opt(i) as? String)?.trim()
                if (item != null && isValidFcmTopic(item) && item !in result) {
                    result.add(item)
                }
            }
            result
        } catch (_: JSONException) {
            listOf(TingPreferences.DEFAULT_TOPIC)
        }
    }

    companion object {
        private const val PREFS_NAME = "ting_preferences"
        private const val KEY_TOPIC_NAME = "topic_name"
        private const val KEY_SUBSCRIBED_TOPICS = "subscribed_topics"
        private const val KEY_REDACT_LOCK_SCREEN = "redact_lock_screen"
        private const val KEY_INSISTENT_HIGH_PRIORITY = "insistent_high_priority"
    }
}

private fun normalizeAndValidateTopics(topics: List<String>): List<String> {
    val result = ArrayList<String>(topics.size)
    for (raw in topics) {
        val trimmed = raw.trim()
        require(isValidFcmTopic(trimmed)) {
            "Topic name must be 1-900 characters matching [a-zA-Z0-9-_.~%]"
        }
        if (trimmed !in result) {
            result.add(trimmed)
        }
    }
    return result
}

class InMemoryTingPreferencesRepository(
    initial: TingPreferences = TingPreferences(),
) : TingPreferencesRepository {
    private val _preferences = MutableStateFlow(initial)
    override val preferences: StateFlow<TingPreferences> = _preferences.asStateFlow()

    override fun load(): TingPreferences = _preferences.value

    override fun setSubscribedTopics(topics: List<String>) {
        val normalized = normalizeAndValidateTopics(topics)
        _preferences.value = _preferences.value.copy(subscribedTopics = normalized)
    }

    override fun addTopic(topicName: String) {
        val trimmed = topicName.trim()
        require(isValidFcmTopic(trimmed)) {
            "Topic name must be 1-900 characters matching [a-zA-Z0-9-_.~%]"
        }
        val current = _preferences.value.subscribedTopics
        if (trimmed !in current) {
            _preferences.value = _preferences.value.copy(subscribedTopics = current + trimmed)
        }
    }

    override fun removeTopic(topicName: String) {
        val trimmed = topicName.trim()
        val current = _preferences.value.subscribedTopics
        if (trimmed in current) {
            _preferences.value =
                _preferences.value.copy(
                    subscribedTopics = current.filterNot { it == trimmed },
                )
        }
    }

    override fun setTopicName(topicName: String) {
        val trimmed = topicName.trim()
        require(isValidFcmTopic(trimmed)) {
            "Topic name must be 1-900 characters matching [a-zA-Z0-9-_.~%]"
        }
        setSubscribedTopics(listOf(trimmed))
    }

    override fun setRedactLockScreen(redact: Boolean) {
        _preferences.value = _preferences.value.copy(redactLockScreen = redact)
    }

    override fun setInsistentHighPriority(enabled: Boolean) {
        _preferences.value = _preferences.value.copy(insistentHighPriority = enabled)
    }
}
