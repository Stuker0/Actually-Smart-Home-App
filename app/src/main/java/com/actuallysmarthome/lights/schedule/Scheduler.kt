package com.actuallysmarthome.lights.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import com.actuallysmarthome.lights.hub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Runs schedules with exact alarms on the phone: at the set time Android wakes the app,
 * which talks to the lights over Wi-Fi and then arms the next occurrence.
 */
object Scheduler {

    /** Next time [s] should fire after [now], or null if it never will. */
    fun nextTime(s: Schedule, now: Long = System.currentTimeMillis()): Long? = Schedules.nextTime(s, now)

    fun armAll(context: Context) = ScheduleStore.all().value.forEach { arm(context, it) }

    fun arm(context: Context, s: Schedule) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = pendingIntent(context, s.id)
        val at = nextTime(s)
        if (at == null) {
            alarms.cancel(intent)
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }
    }

    fun cancel(context: Context, id: Int) {
        context.getSystemService(AlarmManager::class.java).cancel(pendingIntent(context, id))
    }

    /** True if Android lets the app use the network while the phone sleeps (needed on many phones). */
    fun unrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    private fun pendingIntent(context: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(
        context, id,
        Intent(context, ScheduleReceiver::class.java).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Carries out schedule [id] now, then arms its next occurrence. */
    suspend fun run(context: Context, id: Int) {
        val s = ScheduleStore.get(id) ?: return
        val hub = context.hub
        try {
            Schedules.execute(hub, s)
            hub.releaseIfBackground()
        } finally {
            ScheduleStore.get(id)?.let { arm(context, it) }
        }
    }

    const val EXTRA_ID = "schedule"
}

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(Scheduler.EXTRA_ID, -1)
        if (id < 0) return
        val done = goAsync()
        context.hub.scope.launch(Dispatchers.IO) {
            try {
                Scheduler.run(context.applicationContext, id)
            } finally {
                done.finish()
            }
        }
    }
}

/** Alarms are forgotten on reboot and must follow clock or time-zone changes. */
class RearmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Scheduler.armAll(context.applicationContext)
}
