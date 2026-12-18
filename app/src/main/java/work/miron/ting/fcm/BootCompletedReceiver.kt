package work.miron.ting.fcm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.snoozeCoordinator.rescheduleAllPendingSnoozes()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
