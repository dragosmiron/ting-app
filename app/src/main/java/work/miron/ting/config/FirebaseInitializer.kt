package work.miron.ting.config

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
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
    fun initialize(config: FirebaseConfig)

    fun reinitialize(config: FirebaseConfig)

    fun retryTopicSubscription()

    fun retryFailedTopicSubscription()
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
 * delegating Topic subscriptions to [onResubscribeTopics] and keeping the hidden
 * heartbeat Topic subscribed.
 */
class AndroidFirebaseInitializer(
    private val context: Context,
    private val client: TopicSubscriptionClient = AndroidTopicSubscriptionClient(context),
    private val onResubscribeTopics: (reset: Boolean) -> Unit,
    private val hasFailedTopics: () -> Boolean,
) : FirebaseInitializer {
    private val stateLock = Any()
    private var generation = 0L
    private var heartbeatSubscribed = false

    override fun initialize(config: FirebaseConfig) {
        client.initializeApp(config)
        synchronized(stateLock) {
            generation += 1L
            heartbeatSubscribed = false
        }
        onResubscribeTopics(true)
        subscribeToHeartbeatTopic()
    }

    override fun reinitialize(config: FirebaseConfig) {
        client.deleteApps()
        initialize(config)
    }

    override fun retryFailedTopicSubscription() {
        if (hasFailedTopics()) {
            retryTopicSubscription()
        }
    }

    override fun retryTopicSubscription() {
        if (!client.isFirebaseInitialized()) return
        val needsHeartbeat =
            synchronized(stateLock) {
                !heartbeatSubscribed
            }
        onResubscribeTopics(false)
        if (needsHeartbeat) {
            subscribeToHeartbeatTopic()
        }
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

    companion object {
        private const val TAG = "TingFirebaseInit"
    }
}
