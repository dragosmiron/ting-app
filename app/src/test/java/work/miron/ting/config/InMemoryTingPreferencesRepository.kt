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
        val normalized =
            buildList {
                topics.forEach { raw ->
                    val trimmed = raw.trim()
                    require(isValidFcmTopic(trimmed)) {
                        "Topic name must be 1-900 characters matching [a-zA-Z0-9-_.~%]"
                    }
                    if (trimmed !in this) {
                        add(trimmed)
                    }
                }
            }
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

    override fun setInsistentUrgent(enabled: Boolean) {
        _preferences.value = _preferences.value.copy(insistentUrgent = enabled)
    }
}
