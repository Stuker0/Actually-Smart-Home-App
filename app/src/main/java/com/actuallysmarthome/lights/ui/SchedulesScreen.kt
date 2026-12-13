@file:OptIn(ExperimentalMaterial3Api::class)

package com.actuallysmarthome.lights.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.actuallysmarthome.lights.R
import com.actuallysmarthome.lights.core.LightsHub
import com.actuallysmarthome.lights.core.Look
import com.actuallysmarthome.lights.schedule.City
import com.actuallysmarthome.lights.schedule.Places
import com.actuallysmarthome.lights.schedule.Schedule
import com.actuallysmarthome.lights.schedule.ScheduleStore
import com.actuallysmarthome.lights.schedule.Scheduler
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

@Composable
fun SchedulesScreen(hub: LightsHub, onBack: () -> Unit) {
    val context = LocalContext.current
    val schedules by ScheduleStore.all().collectAsState()
    val now = rememberNow()
    var place by remember { mutableStateOf(Places.saved()) }
    var editing by remember { mutableStateOf<Schedule?>(null) }
    var pickingCity by remember { mutableStateOf(false) }
    val unrestricted = remember(now) { Scheduler.unrestricted(context) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Schedules") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), "Back") } },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = Schedule(id = 0) }) {
                Icon(painterResource(R.drawable.ic_add), "New schedule")
            }
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!unrestricted) item { ReliabilityCard(context) }
            item { PlaceCard(place, onChange = { pickingCity = true }) }
            if (schedules.isEmpty()) {
                item {
                    Text(
                        "No schedules yet. Tap + to switch lights on or off at a time, at sunset or at sunrise.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                    )
                }
            }
            items(schedules, key = { it.id }) { s ->
                ScheduleCard(
                    s = s,
                    hub = hub,
                    place = place,
                    nextAt = remember(s, now, place) { Scheduler.nextTime(s) },
                    onClick = { editing = s },
                    onToggle = { on ->
                        val updated = ScheduleStore.put(s.copy(enabled = on))
                        Scheduler.arm(context, updated)
                    },
                )
            }
        }
    }

    editing?.let { s ->
        ScheduleEditor(
            hub = hub,
            initial = s,
            place = place,
            onPlace = { city ->
                Places.save(city)
                place = city
                Scheduler.armAll(context)
            },
            onDismiss = { editing = null },
        )
    }
    if (pickingCity) {
        ModalBottomSheet(onDismissRequest = { pickingCity = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
                Text("Your city", style = MaterialTheme.typography.titleLarge)
                CitySearch { city ->
                    Places.save(city)
                    place = city
                    Scheduler.armAll(context)
                    pickingCity = false
                }
            }
        }
    }
}

@SuppressLint("BatteryLife") // sideloaded personal app: asking directly is the clearest way
@Composable
private fun ReliabilityCard(context: Context) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Make schedules reliable", style = MaterialTheme.typography.titleMedium)
            Text(
                "Allow the app to run in the background so it can reach your lights while the phone sleeps. " +
                    "On Xiaomi phones also turn on Autostart (Settings → Apps → Actually Smart).",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
                )
            }) { Text("Allow") }
        }
    }
}

@Composable
private fun PlaceCard(place: City?, onChange: () -> Unit) {
    Card {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Sunrise & sunset for", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(place?.label ?: "No city chosen", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Picked by you from a list stored in the app. Your location is never used.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onChange) { Text(if (place == null) "Choose" else "Change") }
        }
    }
}

@Composable
private fun ScheduleCard(
    s: Schedule,
    hub: LightsHub,
    place: City?,
    nextAt: Long?,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    Card(onClick = onClick) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(whenText(s), style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${actionText(s)} · ${lightsText(s, hub)} · ${daysText(s.days)}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                val next = when {
                    !s.enabled -> "Off"
                    s.trigger != Trigger.TIME && place == null -> "Choose your city to use sunset and sunrise"
                    nextAt == null -> "Not scheduled"
                    else -> "Next: ${dayLabel(nextAt)} ${clockLabel(nextAt)}"
                }
                Text(next, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = s.enabled, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun ScheduleEditor(
    hub: LightsHub,
    initial: Schedule,
    place: City?,
    onPlace: (City) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val bulbs by hub.bulbs.collectAsState()
    val favourites by hub.favourites.collectAsState()
    var s by remember { mutableStateOf(initial) }
    var pickTime by remember { mutableStateOf(false) }
    val isNew = initial.id == 0

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(if (isNew) "New schedule" else "Edit schedule", style = MaterialTheme.typography.titleLarge)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = s.turnOn, onClick = { s = s.copy(turnOn = true) }, label = { Text("Turn on") })
                FilterChip(selected = !s.turnOn, onClick = { s = s.copy(turnOn = false) }, label = { Text("Turn off") })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = s.trigger == Trigger.TIME,
                    onClick = { if (s.trigger != Trigger.TIME) s = s.copy(trigger = Trigger.TIME, minutes = 21 * 60) },
                    label = { Text("At a time") },
                )
                FilterChip(
                    selected = s.trigger == Trigger.SUNSET,
                    onClick = { s = s.copy(trigger = Trigger.SUNSET, minutes = if (s.trigger == Trigger.TIME) 0 else s.minutes) },
                    label = { Text("Sunset") },
                )
                FilterChip(
                    selected = s.trigger == Trigger.SUNRISE,
                    onClick = { s = s.copy(trigger = Trigger.SUNRISE, minutes = if (s.trigger == Trigger.TIME) 0 else s.minutes) },
                    label = { Text("Sunrise") },
                )
            }

            if (s.trigger == Trigger.TIME) {
                OutlinedButton(onClick = { pickTime = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(timeOfDay(s.minutes), style = MaterialTheme.typography.headlineMedium)
                }
            } else if (place == null) {
                Text("Choose your city so the app can work out sunset and sunrise:", style = MaterialTheme.typography.bodyMedium)
                CitySearch(onPick = onPlace)
            } else {
                Text(offsetText(s), style = MaterialTheme.typography.titleMedium)
                Slider(
                    value = s.minutes.toFloat(),
                    onValueChange = { s = s.copy(minutes = (it / 5).toInt() * 5) },
                    valueRange = -120f..120f,
                    steps = 47,
                )
            }

            Text("Repeat", style = MaterialTheme.typography.labelLarge)
            DayPicker(s.days) { s = s.copy(days = it) }
            Text(
                if (s.days == 0) "No days selected: runs once." else daysText(s.days),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (s.turnOn) {
                Text("Atmosphere", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(selected = s.look == null, onClick = { s = s.copy(look = null) }, label = { Text("As they were") }) }
                    items(favourites + Look.builtIn) { look ->
                        FilterChip(
                            selected = s.look == look.name,
                            onClick = { s = s.copy(look = look.name) },
                            label = { Text(look.name) },
                            leadingIcon = { Box(Modifier.size(12.dp).clip(CircleShape).background(look.swatch())) },
                        )
                    }
                }
            }

            Text("Lights", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = s.lights.isEmpty(), onClick = { s = s.copy(lights = emptyList()) }, label = { Text("All") }) }
                items(bulbs) { b ->
                    val chosen = b.id in s.lights
                    FilterChip(
                        selected = chosen,
                        onClick = { s = s.copy(lights = if (chosen) s.lights - b.id else s.lights + b.id) },
                        label = { Text(b.config.name) },
                    )
                }
            }

            val next = Scheduler.nextTime(s.copy(enabled = true))
            if (next != null) {
                Text(
                    "Next: ${dayLabel(next)} ${clockLabel(next)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!isNew) {
                    TextButton(onClick = {
                        Scheduler.cancel(context, s.id)
                        ScheduleStore.remove(s.id)
                        onDismiss()
                    }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = {
                        val saved = ScheduleStore.put(s.copy(enabled = true))
                        Scheduler.arm(context, saved)
                        onDismiss()
                    },
                    enabled = s.trigger == Trigger.TIME || place != null,
                ) { Text("Save") }
            }
        }
    }

    if (pickTime) {
        val state = rememberTimePickerState(
            initialHour = s.minutes / 60,
            initialMinute = s.minutes % 60,
            is24Hour = DateFormat.is24HourFormat(context),
        )
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton(onClick = { s = s.copy(minutes = state.hour * 60 + state.minute); pickTime = false }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } },
            text = { TimePicker(state = state) },
        )
    }
}

@Composable
private fun DayPicker(days: Int, onChange: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DayOfWeek.entries.forEachIndexed { i, day ->
            val bit = 1 shl i
            val on = (days and bit) != 0
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)
                    .clickable { onChange(days xor bit) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    day.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** Search box over the offline city list. */
@Composable
private fun CitySearch(onPick: (City) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val results = remember(query) { Places.search(query) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search city") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn(Modifier.heightIn(max = 320.dp)) {
            items(results) { city ->
                Text(
                    city.label,
                    modifier = Modifier.fillMaxWidth().clickable { onPick(city) }.padding(vertical = 12.dp),
                )
            }
        }
        Text(
            "City data © GeoNames (CC BY 4.0)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---- wording ------------------------------------------------------------------------------------

private val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val dayFormat = DateTimeFormatter.ofPattern("EEE")

private fun timeOfDay(minutes: Int): String = LocalTime.of(minutes / 60, minutes % 60).format(timeFormat)

private fun dayLabel(ms: Long): String {
    val date = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = java.time.LocalDate.now()
    return when (date) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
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
    else -> offsetText(s).replaceFirstChar { it.uppercase() }
}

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
