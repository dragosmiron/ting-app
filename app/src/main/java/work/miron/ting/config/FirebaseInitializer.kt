package work.miron.ting.config

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TopicSubscriptionState {
    PENDING,
    SUBSCRIBED,
    FAILED
}

interface FirebaseInitializer {
    val subscriptionState: StateFlow<TopicSubscriptionState>
    fun initialize(config: FirebaseConfig)
    fun reinitialize(config: FirebaseConfig)
    fun retryTopicSubscription()
    fun updateTopic(newTopic: String) {}
}

/**
 * Initializes FirebaseApp synchronously at process startup or swaps it at runtime,
 * then subscribes to the single canonical FCM topic.
 */
class AndroidFirebaseInitializer(
    private val context: Context,
    private val topicProvider: () -> String = { TingPreferences.DEFAULT_TOPIC }
) : FirebaseInitializer {

    private val _subscriptionState = MutableStateFlow(TopicSubscriptionState.PENDING)
    override val subscriptionState: StateFlow<TopicSubscriptionState> = _subscriptionState.asStateFlow()
    private var activeTopic: String? = null

    override fun initialize(config: FirebaseConfig) {
        val options = FirebaseOptions.Builder()
            .setProjectId(config.projectId)
            .setApplicationId(config.applicationId)
            .setApiKey(config.apiKey)
            .setGcmSenderId(config.gcmSenderId)
            .build()

        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context, options)
        }
        subscribeToTopic(topicProvider())
    }

    override fun reinitialize(config: FirebaseConfig) {
        FirebaseApp.getApps(context).forEach { app ->
            app.delete()
        }
        activeTopic = null
        initialize(config)
    }

    override fun retryTopicSubscription() {
        if (FirebaseApp.getApps(context).isNotEmpty()) {
            subscribeToTopic(topicProvider())
        }
    }

    override fun updateTopic(newTopic: String) {
        val trimmed = newTopic.trim()
        if (!isValidFcmTopic(trimmed)) return
        val previous = activeTopic
        if (FirebaseApp.getApps(context).isNotEmpty()) {
            if (previous != null && previous != trimmed) {
                runCatching {
                    FirebaseMessaging.getInstance().unsubscribeFromTopic(previous)
                }
            }
            subscribeToTopic(trimmed)
        }
    }

    private fun subscribeToTopic(topic: String) {
        _subscriptionState.value = TopicSubscriptionState.PENDING
        runCatching {
            FirebaseMessaging.getInstance().subscribeToTopic(topic)
                .addOnSuccessListener {
                    activeTopic = topic
                    _subscriptionState.value = TopicSubscriptionState.SUBSCRIBED
                }
                .addOnFailureListener { e ->
                    Log.w(TAG, "Failed to subscribe to topic '$topic'", e)
                    _subscriptionState.value = TopicSubscriptionState.FAILED
                }
        }.onFailure { e ->
            Log.w(TAG, "Unable to access FirebaseMessaging for topic subscription", e)
            _subscriptionState.value = TopicSubscriptionState.FAILED
        }
    }

    companion object {
        const val ALERTS_TOPIC = TingPreferences.DEFAULT_TOPIC
        private const val TAG = "TingFirebaseInit"
    }
}
