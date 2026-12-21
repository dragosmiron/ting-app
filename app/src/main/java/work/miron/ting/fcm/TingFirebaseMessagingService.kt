package work.miron.ting.fcm

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import work.miron.ting.TingApplication

/**
 * Handles inbound data-only FCM pushes synchronously inside Play Services' temporary Doze window.
 * Never defers notification display to WorkManager.
 */
class TingFirebaseMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        val data = remoteMessage.data
        if (data.isEmpty()) {
            Log.d(TAG, "Ignoring empty FCM message")
            return
        }

        val app = application as TingApplication
        val sentTime = remoteMessage.sentTime.takeIf { it > 0L }
        runBlocking(Dispatchers.IO) {
            app.ingestionCoordinator.ingest(data, remoteMessage.from, sentTime)
        }
    }

    override fun onNewToken(token: String) {
        Log.d(TAG, "FCM registration token refreshed")
    }

    companion object {
        private const val TAG = "TingMessagingService"
    }
}
