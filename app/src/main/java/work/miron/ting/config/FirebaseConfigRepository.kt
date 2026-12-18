package work.miron.ting.config

import android.content.Context
import android.content.SharedPreferences

interface FirebaseConfigRepository {
    fun load(): FirebaseConfig?

    fun save(config: FirebaseConfig)

    fun clear()
}

/**
 * Synchronous SharedPreferences-backed repository so Application.onCreate() can read
 * FirebaseConfig before FirebaseMessagingService runs on a cold-start FCM wakeup.
 */
class SharedPreferencesFirebaseConfigRepository(
    private val prefs: SharedPreferences,
) : FirebaseConfigRepository {
    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    override fun load(): FirebaseConfig? {
        val projectId = prefs.getString(KEY_PROJECT_ID, null)?.trim().orEmpty()
        val applicationId = prefs.getString(KEY_APPLICATION_ID, null)?.trim().orEmpty()
        val apiKey = prefs.getString(KEY_API_KEY, null)?.trim().orEmpty()
        val gcmSenderId = prefs.getString(KEY_GCM_SENDER_ID, null)?.trim().orEmpty()
        val config =
            FirebaseConfig(
                projectId = projectId,
                applicationId = applicationId,
                apiKey = apiKey,
                gcmSenderId = gcmSenderId,
            )
        return if (config.isValid()) config else null
    }

    override fun save(config: FirebaseConfig) {
        require(config.isValid()) { "FirebaseConfig fields must not be blank" }
        prefs
            .edit()
            .putString(KEY_PROJECT_ID, config.projectId.trim())
            .putString(KEY_APPLICATION_ID, config.applicationId.trim())
            .putString(KEY_API_KEY, config.apiKey.trim())
            .putString(KEY_GCM_SENDER_ID, config.gcmSenderId.trim())
            .commit()
    }

    override fun clear() {
        prefs.edit().clear().commit()
    }

    companion object {
        private const val PREFS_NAME = "ting_firebase_config"
        private const val KEY_PROJECT_ID = "project_id"
        private const val KEY_APPLICATION_ID = "application_id"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_GCM_SENDER_ID = "gcm_sender_id"
    }
}
