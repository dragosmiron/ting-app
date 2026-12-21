package work.miron.ting.fcm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import work.miron.ting.TingApplication

/**
 * Re-schedules pending Alert Snooze alarms after device reboot (AlarmManager clears alarms on boot).
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as? TingApplication ?: return
        launchAsync {
            app.alertTransitions.rescheduleAllPendingSnoozes()
        }
    }
}
