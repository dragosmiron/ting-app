package work.miron.ting.config

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class InMemoryTingPreferencesRepository(
    initial: TingPreferences = TingPreferences(),
) : TingPreferencesRepository {
    private val _preferences = MutableStateFlow(initial)
    override val preferences: StateFlow<TingPreferences> = _preferences.asStateFlow()

    override fun load(): TingPreferences = _preferences.value

    override fun setSubscribedTopics(topics: List<String>) {
        _preferences.value = _preferences.value.copy(subscribedTopics = topics)
    }

    override fun addTopic(topicName: String) {
        val current = _preferences.value.subscribedTopics
        if (topicName !in current) {
            _preferences.value = _preferences.value.copy(subscribedTopics = current + topicName)
        }
    }

    override fun removeTopic(topicName: String) {
        val current = _preferences.value.subscribedTopics
        if (topicName in current) {
            _preferences.value =
                _preferences.value.copy(
                    subscribedTopics = current.filterNot { it == topicName },
                )
        }
    }

    override fun setRedactLockScreen(redact: Boolean) {
        _preferences.value = _preferences.value.copy(redactLockScreen = redact)
    }

    override fun setInsistentUrgent(enabled: Boolean) {
        _preferences.value = _preferences.value.copy(insistentUrgent = enabled)
    }

    override fun setUrgentBypassesDnd(enabled: Boolean) {
        _preferences.value = _preferences.value.copy(urgentBypassesDnd = enabled)
    }
}
