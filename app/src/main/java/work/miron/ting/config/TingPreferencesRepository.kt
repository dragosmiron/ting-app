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
    val insistentUrgent: Boolean = false,
    val urgentBypassesDnd: Boolean = true,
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

    fun setRedactLockScreen(redact: Boolean)

    fun setInsistentUrgent(enabled: Boolean)

    fun setUrgentBypassesDnd(enabled: Boolean)
}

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
        prefs.edit().putString(KEY_SUBSCRIBED_TOPICS, JSONArray(topics).toString()).commit()
        _preferences.value = readFromPrefs()
    }

    override fun addTopic(topicName: String) {
        val current = readFromPrefs().subscribedTopics
        if (topicName !in current) {
            setSubscribedTopics(current + topicName)
        }
    }

    override fun removeTopic(topicName: String) {
        val current = readFromPrefs().subscribedTopics
        if (topicName in current) {
            setSubscribedTopics(current.filterNot { it == topicName })
        }
    }

    override fun setRedactLockScreen(redact: Boolean) {
        prefs.edit().putBoolean(KEY_REDACT_LOCK_SCREEN, redact).commit()
        _preferences.value = readFromPrefs()
    }

    override fun setInsistentUrgent(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_INSISTENT_URGENT, enabled).commit()
        _preferences.value = readFromPrefs()
    }

    override fun setUrgentBypassesDnd(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_URGENT_BYPASSES_DND, enabled).commit()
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
        val insistent = prefs.getBoolean(KEY_INSISTENT_URGENT, false)
        val urgentDnd = prefs.getBoolean(KEY_URGENT_BYPASSES_DND, true)
        return TingPreferences(
            subscribedTopics = topics,
            redactLockScreen = redact,
            insistentUrgent = insistent,
            urgentBypassesDnd = urgentDnd,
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
        private const val KEY_INSISTENT_URGENT = "insistent_urgent"
        private const val KEY_URGENT_BYPASSES_DND = "urgent_bypasses_dnd"
    }
}
