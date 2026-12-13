package com.actuallysmarthome.lights.schedule

import com.actuallysmarthome.lights.core.Bulb
import com.actuallysmarthome.lights.core.Env
import com.actuallysmarthome.lights.core.LightsHub
import com.actuallysmarthome.lights.core.put
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class Trigger { TIME, SUNSET, SUNRISE }

data class Schedule(
    val id: Int,
    val enabled: Boolean = true,
    /** Bit 0 = Monday … bit 6 = Sunday. 0 means "once". */
    val days: Int = EVERY_DAY,
    val trigger: Trigger = Trigger.TIME,
    /** TIME: minutes after midnight. SUNSET/SUNRISE: offset in minutes (negative = before). */
    val minutes: Int = 21 * 60,
    val turnOn: Boolean = true,
    /** Atmosphere to switch on with; null keeps each light's last look. */
    val look: String? = null,
    /** Light ids; empty means every light. */
    val lights: List<String> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("enabled", enabled).put("days", days).put("trigger", trigger.name)
        .put("minutes", minutes).put("turnOn", turnOn).put("look", look ?: JSONObject.NULL)
        .put("lights", JSONArray(lights))

    companion object {
        const val EVERY_DAY = 0b1111111

        fun fromJson(o: JSONObject) = Schedule(
            id = o.getInt("id"),
            enabled = o.optBoolean("enabled", true),
            days = o.optInt("days", EVERY_DAY),
            trigger = runCatching { Trigger.valueOf(o.getString("trigger")) }.getOrDefault(Trigger.TIME),
            minutes = o.optInt("minutes", 21 * 60),
            turnOn = o.optBoolean("turnOn", true),
            look = if (o.isNull("look")) null else o.optString("look"),
            lights = o.optJSONArray("lights")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
        )
    }
}

/** Schedules, kept in the app's private settings. */
object ScheduleStore {
    private val _all = MutableStateFlow<List<Schedule>?>(null)

    fun all(): StateFlow<List<Schedule>> {
        if (_all.value == null) _all.value = load()
        @Suppress("UNCHECKED_CAST")
        return (_all as MutableStateFlow<List<Schedule>>).asStateFlow()
    }

    fun get(id: Int): Schedule? = all().value.firstOrNull { it.id == id }

    @Synchronized
    fun put(schedule: Schedule): Schedule {
        val list = all().value
        val s = if (schedule.id == 0) schedule.copy(id = (list.maxOfOrNull { it.id } ?: 0) + 1) else schedule
        val updated = list.filter { it.id != s.id } + s
        store(updated.sortedBy { it.id })
        return s
    }

    @Synchronized
    fun remove(id: Int) = store(all().value.filter { it.id != id })

    private fun store(list: List<Schedule>) {
        _all.value = list
        val array = JSONArray()
        list.forEach { array.put(it.toJson()) }
        prefs().put("schedules", array.toString())
    }

    private fun load(): List<Schedule> = runCatching {
        val array = JSONArray(prefs().get("schedules") ?: "[]")
        (0 until array.length()).map { Schedule.fromJson(array.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun prefs() = Env.platform.settings("schedules")
}

/** When schedules fire and what they do; shared by the phone's alarms and the PC's timer. */
object Schedules {
    /** Next time [s] should fire after [now], or null if it never will. */
    fun nextTime(s: Schedule, now: Long = System.currentTimeMillis()): Long? {
        if (!s.enabled) return null
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val place = Places.saved()
        for (offset in 0..8) {
            val date = today.plusDays(offset.toLong())
            val dayBit = 1 shl (date.dayOfWeek.value - 1)
            if (s.days != 0 && (s.days and dayBit) == 0) continue
            val at = timeOn(date, s, place, zone) ?: continue
            if (at > now + 1000) return at
        }
        return null
    }

    private fun timeOn(date: LocalDate, s: Schedule, place: City?, zone: ZoneId): Long? = when (s.trigger) {
        Trigger.TIME -> date.atStartOfDay(zone).plusMinutes(s.minutes.toLong()).toInstant().toEpochMilli()
        Trigger.SUNSET, Trigger.SUNRISE -> place?.let {
            Sun.time(date, it.lat, it.lon, sunset = s.trigger == Trigger.SUNSET, zone = zone)
        }?.plus(s.minutes * 60_000L)
    }

    /** Sends [s] to its lights (retrying for a few seconds), then marks one-off schedules done. */
    suspend fun execute(hub: LightsHub, s: Schedule) {
        try {
            if (!s.enabled) return
            val targets = if (s.lights.isEmpty()) hub.bulbs.value else s.lights.mapNotNull { hub.bulb(it) }
            val dps: Map<String, Any> = when {
                !s.turnOn -> mapOf("20" to false)
                s.look != null -> hub.look(s.look)?.let { Bulb.lookDps(it) } ?: mapOf("20" to true)
                else -> mapOf("20" to true)
            }
            coroutineScope {
                targets.map { b -> async { b.sendNow(dps, timeoutMs = 8_000) } }.awaitAll()
            }
        } finally {
            if (s.days == 0 && s.enabled) ScheduleStore.put(s.copy(enabled = false)) // one-off: done
        }
    }
}
