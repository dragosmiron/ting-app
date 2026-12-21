package work.miron.ting.fcm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.S], shadows = [AlarmManagerSnoozeSchedulerTest.ThrowingExactAlarmManager::class])
class AlarmManagerSnoozeSchedulerTest {
    @Test
    fun `falls back to inexact alarm when setExactAndAllowWhileIdle throws SecurityException`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val shadow = Shadows.shadowOf(alarmManager)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)

        val scheduler = AlarmManagerSnoozeScheduler(context)
        val triggerAt = System.currentTimeMillis() + 60_000L

        scheduler.schedule(alertId = 7L, triggerAtEpochMs = triggerAt)

        val scheduled = shadow.nextScheduledAlarm
        assertNotNull(scheduled)
        assertEquals(triggerAt, scheduled!!.triggerAtTime)
    }

    @Implements(AlarmManager::class)
    class ThrowingExactAlarmManager : ShadowAlarmManager() {
        @Implementation
        override fun setExactAndAllowWhileIdle(
            type: Int,
            triggerAtMillis: Long,
            operation: PendingIntent,
        ): Unit = throw SecurityException("exact alarm permission revoked concurrently")
    }
}
