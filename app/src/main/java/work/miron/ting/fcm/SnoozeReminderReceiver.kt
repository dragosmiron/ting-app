package work.miron.ting.fcm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import work.miron.ting.TingApplication

class SnoozeReminderReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ACTION_SNOOZE_REMINDER) return
        val alertId = intent.getLongExtra(EXTRA_ALERT_ID, -1L)
        val app = context.applicationContext as? TingApplication
        if (alertId <= 0L || app == null) return
        launchAsync {
            app.alertTransitions.fireReminder(alertId)
        }
    }

    companion object {
        const val ACTION_SNOOZE_REMINDER = "work.miron.ting.ACTION_SNOOZE_REMINDER"
        const val EXTRA_ALERT_ID = "extra_alert_id"
    }
}
