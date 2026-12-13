@file:OptIn(ExperimentalLayoutApi::class)

package com.actuallysmarthome.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.actuallysmarthome.desktop.Autostart
import com.actuallysmarthome.lights.core.LightsHub
import com.actuallysmarthome.lights.core.Look
import com.actuallysmarthome.lights.schedule.City
import com.actuallysmarthome.lights.schedule.Places
import com.actuallysmarthome.lights.schedule.Schedule
import com.actuallysmarthome.lights.schedule.ScheduleStore
import com.actuallysmarthome.lights.schedule.Schedules
import com.actuallysmarthome.lights.schedule.Trigger
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

/** Schedules: a compact list; the editor and the city search open in place of it. */
@Composable
fun SchedulesTab(hub: LightsHub) {
    val schedules by ScheduleStore.all().collectAsState()
    val now = rememberNow()
    var place by remember { mutableStateOf(Places.saved()) }
    var editing by remember { mutableStateOf<Schedule?>(null) }
    var pickingCity by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            pickingCity -> CityPanel(onPick = { Places.save(it); place = it; pickingCity = false }, onCancel = { pickingCity = false })
            editing != null -> Editor(hub, editing!!, place, onCity = { pickingCity = true }, onClose = { editing = null })
            else -> {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Hint("Sunrise & sunset for")
                            Label(place?.label ?: "No city chosen")
                        }
                        FlatButton(if (place == null) "Choose" else "Change", { pickingCity = true })
                    }
                    Hint("Picked by you from a list stored in the app. Your location is never used.")
                    if (Autostart.available) {
                        var on by remember { mutableStateOf(Autostart.enabled()) }
                        ToggleRow(
                            "Start with Windows", on, { Autostart.set(it); on = Autostart.enabled() },
                            hint = "Schedules run while the app is open or in the tray.",
                        )
                    }
                }
                Section("Schedules") { FlatButton("+ New", { editing = Schedule(id = 0) }) }
                if (schedules.isEmpty()) Hint("No schedules yet. Switch lights on or off at a time, at sunset or at sunrise.", Modifier.padding(4.dp))
                schedules.forEach { s ->
                    ScheduleRow(s, hub, place, Schedules.nextTime(s, now), onClick = { editing = s }) { on ->
                        ScheduleStore.put(s.copy(enabled = on))
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleRow(s: Schedule, hub: LightsHub, place: City?, nextAt: Long?, onClick: () -> Unit, onToggle: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(Ui.corner).background(Ui.panel).border(1.dp, Ui.line, Ui.corner)
            .pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(whenText(s), Modifier.width(118.dp), weight = FontWeight.SemiBold, color = if (s.enabled) Ui.text else Ui.muted)
        Column(Modifier.weight(1f)) {
            Label("${actionText(s)} · ${lightsText(s, hub)}", size = 12.sp, color = if (s.enabled) Ui.text else Ui.muted)
            val next = when {
                !s.enabled -> "Off"
                s.trigger != Trigger.TIME && place == null -> "Choose your city for sunset and sunrise"
                nextAt == null -> "Not scheduled"
                else -> "${daysText(s.days)} · next ${dayLabel(nextAt)} ${clockLabel(nextAt)}"
            }
            Hint(next)
        }
        LedToggle(s.enabled, onToggle)
    }
}

@Composable
private fun Editor(hub: LightsHub, initial: Schedule, place: City?, onCity: () -> Unit, onClose: () -> Unit) {
    val bulbs by hub.bulbs.collectAsState()
    val favourites by hub.favourites.collectAsState()
    var s by remember(initial) { mutableStateOf(initial) }
    var timeText by remember(initial) { mutableStateOf(timeOfDay(initial.minutes)) }
    val parsed = parseTime(timeText)
    val isNew = initial.id == 0

    Section(if (isNew) "New schedule" else "Edit schedule")
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("Action", Modifier.width(78.dp), color = Ui.muted, size = 12.sp)
            Segmented(listOf("Turn on", "Turn off"), if (s.turnOn) 0 else 1, { s = s.copy(turnOn = it == 0) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("When", Modifier.width(78.dp), color = Ui.muted, size = 12.sp)
            Segmented(
                listOf("Time", "Sunset", "Sunrise"),
                s.trigger.ordinalIn(),
                { i ->
                    val t = listOf(Trigger.TIME, Trigger.SUNSET, Trigger.SUNRISE)[i]
                    s = when {
                        t == s.trigger -> s
                        t == Trigger.TIME -> s.copy(trigger = t, minutes = parsed ?: 21 * 60).also { timeText = timeOfDay(it.minutes) }
                        else -> s.copy(trigger = t, minutes = if (s.trigger == Trigger.TIME) 0 else s.minutes)
                    }
                },
            )
        }
        if (s.trigger == Trigger.TIME) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Time", Modifier.width(78.dp), color = Ui.muted, size = 12.sp)
                Field(timeText, { timeText = it; parseTime(it)?.let { m -> s = s.copy(minutes = m) } }, "21:00", Modifier.width(96.dp))
                Spacer(Modifier.width(8.dp))
                Hint(if (parsed == null) "Type a time like 21:30 or 9:30 pm" else "", color = Ui.danger)
            }
        } else if (place == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Hint("Choose your city so the app can work out sunset and sunrise.", Modifier.weight(1f))
                FlatButton("Choose city", onCity)
            }
        } else {
            FaderRow(
                "Offset", s.minutes.toFloat(), { s = s.copy(minutes = it.toInt()) }, -120f..120f, step = 5f,
                readout = if (s.minutes == 0) "0" else "${if (s.minutes > 0) "+" else "−"}${abs(s.minutes)}m",
            )
            Hint(offsetText(s))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("Repeat", Modifier.width(78.dp), color = Ui.muted, size = 12.sp)
            Row(Modifier.clip(Ui.corner).border(1.dp, Ui.line, Ui.corner)) {
                DayOfWeek.entries.forEachIndexed { i, day ->
                    val bit = 1 shl i
                    val on = (s.days and bit) != 0
                    Box(
                        Modifier.size(width = 30.dp, height = 24.dp).background(if (on) Ui.hover else Ui.raised)
                            .pointerHoverIcon(PointerIcon.Hand).clickable { s = s.copy(days = s.days xor bit) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Label(day.getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(2), color = if (on) Ui.accent else Ui.muted, size = 11.sp)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Hint(if (s.days == 0) "Once" else daysText(s.days))
        }
        if (s.turnOn) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Look", Modifier.width(78.dp), color = Ui.muted, size = 12.sp)
                val looks: List<Look?> = listOf(null) + favourites + Look.builtIn
                Picker(s.look ?: "As they were", looks, { it?.name ?: "As they were" }, { s = s.copy(look = it?.name) })
            }
        }
        Row(verticalAlignment = Alignment.Top) {
            Label("Lights", Modifier.width(78.dp).padding(top = 4.dp), color = Ui.muted, size = 12.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlatButton("All", { s = s.copy(lights = emptyList()) }, selected = s.lights.isEmpty())
                bulbs.forEach { b ->
                    val chosen = b.id in s.lights
                    FlatButton(b.config.name, { s = s.copy(lights = if (chosen) s.lights - b.id else s.lights + b.id) }, selected = chosen)
                }
            }
        }
        Schedules.nextTime(s.copy(enabled = true))?.let { Hint("Next: ${dayLabel(it)} ${clockLabel(it)}") }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!isNew) FlatButton("Delete", { ScheduleStore.remove(s.id); onClose() }, danger = true)
            Spacer(Modifier.weight(1f))
            FlatButton("Cancel", onClose)
            FlatButton(
                "Save",
                { ScheduleStore.put(s.copy(enabled = true)); onClose() },
                primary = true,
                enabled = (s.trigger == Trigger.TIME && parsed != null) || (s.trigger != Trigger.TIME && place != null),
            )
        }
    }
}

private fun Trigger.ordinalIn() = when (this) {
    Trigger.TIME -> 0
    Trigger.SUNSET -> 1
    Trigger.SUNRISE -> 2
}

/** Search over the offline city list. */
@Composable
private fun CityPanel(onPick: (City) -> Unit, onCancel: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val results = remember(query) { Places.search(query) }
    Section("Your city") { FlatButton("Cancel", onCancel) }
    Panel {
        Field(query, { query = it }, "Search city", Modifier.fillMaxWidth())
        LazyColumn(Modifier.heightIn(max = 300.dp)) {
            items(results) { city ->
                Label(
                    city.label,
                    Modifier.fillMaxWidth().clip(Ui.corner).pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onPick(city) }.padding(horizontal = 6.dp, vertical = 6.dp),
                    size = 12.sp,
                )
            }
        }
        Hint("City data © GeoNames (CC BY 4.0)")
    }
}

// ---- wording ------------------------------------------------------------------------------------

private val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val dayFormat = DateTimeFormatter.ofPattern("EEE")

private fun timeOfDay(minutes: Int): String = LocalTime.of(minutes / 60, minutes % 60).format(timeFormat)

/** "21:30", "2130", "9:30 pm", "9pm" → minutes after midnight. */
private fun parseTime(text: String): Int? {
    val t = text.trim().lowercase().replace(".", ":").replace(" ", "")
    val m = Regex("""^(\d{1,2})(?::?(\d{2}))?(am|pm|a|p)?$""").matchEntire(t) ?: return null
    var hour = m.groupValues[1].toInt()
    val minute = m.groupValues[2].ifEmpty { "0" }.toInt()
    val suffix = m.groupValues[3]
    if (minute > 59) return null
    if (suffix.isNotEmpty()) {
        if (hour !in 1..12) return null
        hour = (hour % 12) + if (suffix.startsWith("p")) 12 else 0
    }
    if (hour > 23) return null
    return hour * 60 + minute
}

private fun dayLabel(ms: Long): String {
    val date = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = java.time.LocalDate.now()
    return when (date) {
        today -> "today"
        today.plusDays(1) -> "tomorrow"
        else -> date.format(dayFormat)
    }
}

private fun offsetText(s: Schedule): String {
    val what = if (s.trigger == Trigger.SUNSET) "sunset" else "sunrise"
    return when {
        s.minutes == 0 -> "At $what"
        s.minutes < 0 -> "${minutesLabel(abs(s.minutes))} before $what"
        else -> "${minutesLabel(s.minutes)} after $what"
    }
}

private fun whenText(s: Schedule): String = when (s.trigger) {
    Trigger.TIME -> timeOfDay(s.minutes)
    Trigger.SUNSET -> if (s.minutes == 0) "Sunset" else "Sunset ${sign(s.minutes)}"
    Trigger.SUNRISE -> if (s.minutes == 0) "Sunrise" else "Sunrise ${sign(s.minutes)}"
}

private fun sign(m: Int) = "${if (m > 0) "+" else "−"}${abs(m)}m"

private fun actionText(s: Schedule): String =
    if (!s.turnOn) "Turn off" else s.look?.let { "Turn on · $it" } ?: "Turn on"

private fun lightsText(s: Schedule, hub: LightsHub): String =
    if (s.lights.isEmpty()) "All lights" else s.lights.mapNotNull { hub.bulb(it)?.config?.name }.joinToString(", ").ifEmpty { "No lights" }

private fun daysText(days: Int): String = when (days) {
    Schedule.EVERY_DAY -> "Every day"
    0b0011111 -> "Weekdays"
    0b1100000 -> "Weekends"
    0 -> "Once"
    else -> DayOfWeek.entries.filterIndexed { i, _ -> (days and (1 shl i)) != 0 }
        .joinToString(" ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
}
