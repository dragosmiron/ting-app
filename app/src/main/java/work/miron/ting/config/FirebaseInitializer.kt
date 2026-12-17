package work.miron.ting.config

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging

interface FirebaseInitializer {
    fun initialize(config: FirebaseConfig)
    fun reinitialize(config: FirebaseConfig)
}

/**
 * Initializes FirebaseApp synchronously at process startup or swaps it at runtime,
 * then subscribes to the single canonical FCM topic.
 */
class AndroidFirebaseInitializer(
    private val context: Context
) : FirebaseInitializer {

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
        subscribeToAlertsTopic()
    }

    override fun reinitialize(config: FirebaseConfig) {
        FirebaseApp.getApps(context).forEach { app ->
            app.delete()
        }
        initialize(config)
    }

    private fun subscribeToAlertsTopic() {
        runCatching {
            FirebaseMessaging.getInstance().subscribeToTopic(ALERTS_TOPIC)
                .addOnFailureListener { e ->
                    Log.w(TAG, "Failed to subscribe to topic '$ALERTS_TOPIC'", e)
                }
        }.onFailure { e ->
            Log.w(TAG, "Unable to access FirebaseMessaging for topic subscription", e)
        }
    }

    companion object {
        const val ALERTS_TOPIC = "alerts"
        private const val TAG = "TingFirebaseInit"
    }
}
