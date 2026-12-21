package work.miron.ting.config

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import work.miron.ting.fcm.HeartbeatWatchdog

enum class TopicSubscriptionState {
    PENDING,
    SUBSCRIBED,
    FAILED,
    ;

    fun statusLabel(): String =
        when (this) {
            SUBSCRIBED -> "Subscribed"
            PENDING -> "Pending"
            FAILED -> "Failed"
        }
}

interface FirebaseInitializer {
    val subscriptionState: StateFlow<TopicSubscriptionState>
    val topicSubscriptionStates: StateFlow<Map<String, TopicSubscriptionState>>

    fun initialize(config: FirebaseConfig)

    fun reinitialize(config: FirebaseConfig)

    fun retryTopicSubscription()

    fun subscribeTopic(topic: String)

    fun unsubscribeTopic(topic: String)

    fun syncTopics(topics: List<String>)
}

fun FirebaseInitializer.retryFailedTopicSubscription() {
    if (subscriptionState.value == TopicSubscriptionState.FAILED) {
        retryTopicSubscription()
    }
}

interface TopicSubscriptionClient {
    fun isFirebaseInitialized(): Boolean

    fun initializeApp(config: FirebaseConfig)

    fun deleteApps()

    fun subscribeToTopic(
        topic: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit,
    )

    fun unsubscribeFromTopic(
        topic: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit,
    )
}

class AndroidTopicSubscriptionClient(
    private val context: Context,
) : TopicSubscriptionClient {
    override fun isFirebaseInitialized(): Boolean = FirebaseApp.getApps(context).isNotEmpty()

    override fun initializeApp(config: FirebaseConfig) {
        val options =
            FirebaseOptions
                .Builder()
                .setProjectId(config.projectId)
                .setApplicationId(config.applicationId)
                .setApiKey(config.apiKey)
                .setGcmSenderId(config.gcmSenderId)
                .build()

        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context, options)
        }
    }

    override fun deleteApps() {
        FirebaseApp.getApps(context).forEach { app ->
            app.delete()
        }
    }

    override fun subscribeToTopic(
        topic: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit,
    ) {
        runCatching {
            FirebaseMessaging
                .getInstance()
                .subscribeToTopic(topic)
                .addOnSuccessListener { onSuccess() }
                .addOnFailureListener { e -> onFailure(e) }
        }.onFailure { e ->
            onFailure(e as? Exception ?: RuntimeException(e))
        }
    }

    override fun unsubscribeFromTopic(
        topic: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit,
    ) {
        runCatching {
            FirebaseMessaging
                .getInstance()
                .unsubscribeFromTopic(topic)
                .addOnSuccessListener { onSuccess() }
                .addOnFailureListener { e -> onFailure(e) }
        }.onFailure { e ->
            onFailure(e as? Exception ?: RuntimeException(e))
        }
    }
}

/**
 * Initializes FirebaseApp synchronously at process startup or swaps it at runtime,
 * then subscribes to all persisted FCM topics.
 */
class AndroidFirebaseInitializer(
    private val context: Context,
    private val topicsProvider: () -> List<String> = { listOf(TingPreferences.DEFAULT_TOPIC) },
    private val client: TopicSubscriptionClient = AndroidTopicSubscriptionClient(context),
    private val onResubscribeTopics: ((reset: Boolean) -> Unit)? = null,
) : FirebaseInitializer {
    private val stateLock = Any()
    private var generation = 0L
    private var heartbeatSubscribed = false

    private val _topicSubscriptionStates = MutableStateFlow<Map<String, TopicSubscriptionState>>(emptyMap())
    override val topicSubscriptionStates: StateFlow<Map<String, TopicSubscriptionState>> =
        _topicSubscriptionStates.asStateFlow()

    private val _subscriptionState = MutableStateFlow(TopicSubscriptionState.PENDING)
    override val subscriptionState: StateFlow<TopicSubscriptionState> = _subscriptionState.asStateFlow()

    override fun initialize(config: FirebaseConfig) {
        client.initializeApp(config)
        val resubscribe = onResubscribeTopics
        if (resubscribe != null) {
            synchronized(stateLock) {
                generation += 1L
                heartbeatSubscribed = false
                _topicSubscriptionStates.value = emptyMap()
            }
            resubscribe(true)
            subscribeToHeartbeatTopic()
            return
        }
        val topics = normalizedTopics(topicsProvider())
        synchronized(stateLock) {
            generation += 1L
            heartbeatSubscribed = false
            _topicSubscriptionStates.value = emptyMap()
            if (topics.isEmpty()) {
                updateOverallStateLocked()
            }
        }
        topics.forEach { subscribeToTopicInternal(it) }
        subscribeToHeartbeatTopic()
    }

    override fun reinitialize(config: FirebaseConfig) {
        client.deleteApps()
        synchronized(stateLock) {
            generation += 1L
            heartbeatSubscribed = false
            _topicSubscriptionStates.value = emptyMap()
        }
        initialize(config)
    }

    override fun retryTopicSubscription() {
        if (!client.isFirebaseInitialized()) return
        val resubscribe = onResubscribeTopics
        if (resubscribe != null) {
            val needsHeartbeat =
                synchronized(stateLock) {
                    !heartbeatSubscribed
                }
            resubscribe(false)
            if (needsHeartbeat) {
                subscribeToHeartbeatTopic()
            }
            return
        }
        val topics = normalizedTopics(topicsProvider())
        val toRetry =
            synchronized(stateLock) {
                val current = _topicSubscriptionStates.value
                topics.filter { current[it] != TopicSubscriptionState.SUBSCRIBED }
            }
        val needsHeartbeat =
            synchronized(stateLock) {
                !heartbeatSubscribed
            }
        toRetry.forEach { subscribeToTopicInternal(it) }
        if (needsHeartbeat) {
            subscribeToHeartbeatTopic()
        }
    }

    override fun subscribeTopic(topic: String) {
        val trimmed = topic.trim()
        if (!isValidFcmTopic(trimmed)) return
        if (!client.isFirebaseInitialized()) return
        subscribeToTopicInternal(trimmed)
    }

    override fun unsubscribeTopic(topic: String) {
        val trimmed = topic.trim()
        synchronized(stateLock) {
            _topicSubscriptionStates.value = _topicSubscriptionStates.value - trimmed
            updateOverallStateLocked()
        }
        if (client.isFirebaseInitialized()) {
            client.unsubscribeFromTopic(
                topic = trimmed,
                onSuccess = {},
                onFailure = { e ->
                    Log.w(TAG, "Failed to unsubscribe from topic '$trimmed'", e)
                },
            )
        }
    }

    override fun syncTopics(topics: List<String>) {
        val target = normalizedTopics(topics)
        val targetSet = target.toSet()
        val toRemove =
            synchronized(stateLock) {
                _topicSubscriptionStates.value.keys - targetSet
            }
        toRemove.forEach { unsubscribeTopic(it) }
        if (!client.isFirebaseInitialized()) return
        val toSubscribe =
            synchronized(stateLock) {
                val current = _topicSubscriptionStates.value
                target.filter { current[it] != TopicSubscriptionState.SUBSCRIBED }
            }
        toSubscribe.forEach { subscribeToTopicInternal(it) }
    }

    private fun subscribeToTopicInternal(topic: String) {
        val callGeneration =
            synchronized(stateLock) {
                _topicSubscriptionStates.value =
                    _topicSubscriptionStates.value + (topic to TopicSubscriptionState.PENDING)
                updateOverallStateLocked()
                generation
            }
        client.subscribeToTopic(
            topic = topic,
            onSuccess = {
                synchronized(stateLock) {
                    if (callGeneration == generation && topic in _topicSubscriptionStates.value) {
                        _topicSubscriptionStates.value =
                            _topicSubscriptionStates.value + (topic to TopicSubscriptionState.SUBSCRIBED)
                        updateOverallStateLocked()
                    }
                }
            },
            onFailure = { e ->
                Log.w(TAG, "Failed to subscribe to topic '$topic'", e)
                synchronized(stateLock) {
                    if (callGeneration == generation && topic in _topicSubscriptionStates.value) {
                        _topicSubscriptionStates.value =
                            _topicSubscriptionStates.value + (topic to TopicSubscriptionState.FAILED)
                        updateOverallStateLocked()
                    }
                }
            },
        )
    }

    private fun subscribeToHeartbeatTopic() {
        val callGeneration = synchronized(stateLock) { generation }
        client.subscribeToTopic(
            topic = HeartbeatWatchdog.HEARTBEAT_TOPIC,
            onSuccess = {
                synchronized(stateLock) {
                    if (callGeneration == generation) {
                        heartbeatSubscribed = true
                    }
                }
            },
            onFailure = { e ->
                Log.w(TAG, "Failed to subscribe to heartbeat topic '${HeartbeatWatchdog.HEARTBEAT_TOPIC}'", e)
            },
        )
    }

    private fun updateOverallStateLocked() {
        val states = _topicSubscriptionStates.value.values
        _subscriptionState.value =
            when {
                states.any { it == TopicSubscriptionState.FAILED } -> TopicSubscriptionState.FAILED
                states.any { it == TopicSubscriptionState.PENDING } -> TopicSubscriptionState.PENDING
                else -> TopicSubscriptionState.SUBSCRIBED
            }
    }

    private fun normalizedTopics(raw: List<String>): List<String> =
        raw
            .map { it.trim() }
            .filter { isValidFcmTopic(it) }
            .distinct()

    companion object {
        private const val TAG = "TingFirebaseInit"
    }
}
