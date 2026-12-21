package work.miron.ting.config

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TopicsState(
    val subscribedTopics: List<String> = emptyList(),
    val overallState: TopicSubscriptionState = TopicSubscriptionState.SUBSCRIBED,
    val topicStates: Map<String, TopicSubscriptionState> = emptyMap(),
) {
    val failedTopics: List<String>
        get() = subscribedTopics.filter { topicStates[it] == TopicSubscriptionState.FAILED }
}

interface TopicsManager {
    val state: StateFlow<TopicsState>

    fun add(topic: String)

    fun remove(topic: String)

    fun replaceAll(topics: List<String>)
}

/**
 * Single module owning Topic validation/normalization, persistence, FCM subscription sync
 * via [TopicSubscriptionClient], and combined subscription state including derived `failedTopics`.
 */
class DefaultTopicsManager(
    private val preferencesRepository: TingPreferencesRepository,
    private val client: TopicSubscriptionClient,
    private val onError: (String, Throwable) -> Unit = { _, _ -> },
) : TopicsManager {
    private val stateLock = Any()

    private val _state =
        MutableStateFlow(
            buildState(
                subscribedTopics = preferencesRepository.load().subscribedTopics,
                topicStates = emptyMap(),
            ),
        )
    override val state: StateFlow<TopicsState> = _state.asStateFlow()

    override fun add(topic: String) {
        val trimmed = normalizeAndValidateTopic(topic)
        val alreadyPresent =
            synchronized(stateLock) {
                trimmed in _state.value.subscribedTopics
            }
        if (alreadyPresent) return
        preferencesRepository.addTopic(trimmed)
        val updatedTopics = preferencesRepository.load().subscribedTopics
        synchronized(stateLock) {
            _state.value = buildState(updatedTopics, _state.value.topicStates)
        }
        if (client.isFirebaseInitialized()) {
            subscribeToTopicInternal(trimmed)
        }
    }

    override fun remove(topic: String) {
        val trimmed = topic.trim()
        preferencesRepository.removeTopic(trimmed)
        val updatedTopics = preferencesRepository.load().subscribedTopics
        synchronized(stateLock) {
            val nextStates = _state.value.topicStates - trimmed
            _state.value = buildState(updatedTopics, nextStates)
        }
        if (client.isFirebaseInitialized()) {
            client.unsubscribeFromTopic(
                topic = trimmed,
                onSuccess = {},
                onFailure = { e ->
                    onError("Failed to unsubscribe from topic '$trimmed'", e)
                },
            )
        }
    }

    override fun replaceAll(topics: List<String>) {
        val normalized = normalizeAndValidateTopics(topics)
        val targetSet = normalized.toSet()
        val previousTopics: Set<String>
        val toSubscribe: List<String>
        synchronized(stateLock) {
            previousTopics = _state.value.subscribedTopics.toSet() + _state.value.topicStates.keys
            val retainedStates = _state.value.topicStates.filterKeys { it in targetSet }
            preferencesRepository.setSubscribedTopics(normalized)
            _state.value = buildState(normalized, retainedStates)
            toSubscribe = normalized.filter { retainedStates[it] != TopicSubscriptionState.SUBSCRIBED }
        }
        val toRemove = previousTopics - targetSet
        if (client.isFirebaseInitialized()) {
            toRemove.forEach { removed ->
                client.unsubscribeFromTopic(
                    topic = removed,
                    onSuccess = {},
                    onFailure = { e ->
                        onError("Failed to unsubscribe from topic '$removed'", e)
                    },
                )
            }
            toSubscribe.forEach { subscribeToTopicInternal(it) }
        }
    }

    private fun subscribeToTopicInternal(topic: String) {
        synchronized(stateLock) {
            if (topic !in _state.value.subscribedTopics) return
            val nextStates = _state.value.topicStates + (topic to TopicSubscriptionState.PENDING)
            _state.value = buildState(_state.value.subscribedTopics, nextStates)
        }
        client.subscribeToTopic(
            topic = topic,
            onSuccess = {
                updateTopicStateIfTracked(topic, TopicSubscriptionState.SUBSCRIBED)
            },
            onFailure = { e ->
                onError("Failed to subscribe to topic '$topic'", e)
                updateTopicStateIfTracked(topic, TopicSubscriptionState.FAILED)
            },
        )
    }

    private fun updateTopicStateIfTracked(
        topic: String,
        newState: TopicSubscriptionState,
    ) {
        synchronized(stateLock) {
            val current = _state.value
            if (topic in current.subscribedTopics && topic in current.topicStates) {
                _state.value =
                    buildState(
                        subscribedTopics = current.subscribedTopics,
                        topicStates = current.topicStates + (topic to newState),
                    )
            }
        }
    }

    private fun buildState(
        subscribedTopics: List<String>,
        topicStates: Map<String, TopicSubscriptionState>,
    ): TopicsState {
        val values = topicStates.values
        val overall =
            when {
                values.any { it == TopicSubscriptionState.FAILED } -> TopicSubscriptionState.FAILED
                values.any { it == TopicSubscriptionState.PENDING } -> TopicSubscriptionState.PENDING
                else -> TopicSubscriptionState.SUBSCRIBED
            }
        return TopicsState(
            subscribedTopics = subscribedTopics,
            overallState = overall,
            topicStates = topicStates,
        )
    }

    private fun normalizeAndValidateTopic(topic: String): String {
        val trimmed = topic.trim()
        require(isValidFcmTopic(trimmed)) {
            "Topic name must be 1-900 characters matching [a-zA-Z0-9-_.~%]"
        }
        return trimmed
    }

    private fun normalizeAndValidateTopics(topics: List<String>): List<String> {
        val result = ArrayList<String>(topics.size)
        for (raw in topics) {
            val trimmed = normalizeAndValidateTopic(raw)
            if (trimmed !in result) {
                result.add(trimmed)
            }
        }
        return result
    }
}
