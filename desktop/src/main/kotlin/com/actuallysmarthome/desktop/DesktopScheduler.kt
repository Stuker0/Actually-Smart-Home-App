package com.actuallysmarthome.desktop

import com.actuallysmarthome.lights.core.LightsHub
import com.actuallysmarthome.lights.schedule.Schedule
import com.actuallysmarthome.lights.schedule.ScheduleStore
import com.actuallysmarthome.lights.schedule.Schedules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Runs schedules on the PC while the app is open or sitting in the tray. Same schedules and
 * sunset maths as the phone; the PC just checks the clock instead of using Android alarms.
 * If the PC was asleep through a schedule, it still runs on waking if it's less than 10 minutes late.
 */
class DesktopScheduler(private val hub: LightsHub, private val scope: CoroutineScope) {
    /** Planned time per schedule version: editing a schedule makes it a new key, so it is re-planned. */
    private val planned = HashMap<Schedule, Long?>()

    fun start() = scope.launch(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        while (true) {
            val now = System.currentTimeMillis()
            val all = ScheduleStore.all().value
            planned.keys.retainAll(all.toSet())
            for (s in all) {
                val at = planned.getOrPut(s) { Schedules.nextTime(s, maxOf(startedAt, now) - 1000) } ?: continue
                if (now < at) continue
                val late = now - at
                planned[s] = null
                if (late < LATE_LIMIT_MS) launch { Schedules.execute(hub, s) }
                // Plan the next one (for one-off schedules execute() switches them off, which re-keys them).
                ScheduleStore.get(s.id)?.let { current -> planned[current] = Schedules.nextTime(current, now) }
            }
            delay(TICK_MS)
        }
    }

    private companion object {
        const val TICK_MS = 15_000L
        const val LATE_LIMIT_MS = 10 * 60_000L
    }
}
