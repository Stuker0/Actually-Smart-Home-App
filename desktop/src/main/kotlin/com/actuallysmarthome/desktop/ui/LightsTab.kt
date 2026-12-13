package com.actuallysmarthome.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.actuallysmarthome.desktop.theatre.DesktopTheatre
import com.actuallysmarthome.lights.core.Bulb
import com.actuallysmarthome.lights.core.LightState
import com.actuallysmarthome.lights.core.LightsHub
import com.actuallysmarthome.lights.core.Look

/** Lights and TVs: one dense row per device, details open in place. */
@Composable
fun LightsTab(hub: LightsHub, onDevices: () -> Unit) {
    val bulbs by hub.bulbs.collectAsState()
    val tvs by hub.tvs.collectAsState()
    val scanning by hub.scanning.collectAsState()
    val newDevices by hub.newDevices.collectAsState()

    LazyColumn(
        Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (newDevices.isNotEmpty()) {
            item {
                Row(
                    Modifier.fillMaxWidth().clip(Ui.corner).background(Ui.accent.copy(alpha = 0.12f))
                        .border(1.dp, Ui.accent.copy(alpha = 0.4f), Ui.corner).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Label(
                        if (newDevices.size == 1) "A new device is on your network" else "${newDevices.size} new devices are on your network",
                        Modifier.weight(1f), size = 12.sp,
                    )
                    FlatButton("Ignore", hub::dismissNewDevices)
                    Spacer(Modifier.width(6.dp))
                    FlatButton("Add", onDevices, primary = true)
                }
            }
        }
        if (bulbs.isEmpty() && tvs.isEmpty()) {
            item {
                Panel {
                    Label("No devices yet", weight = FontWeight.SemiBold)
                    Hint("Add your devices once and this PC talks to them directly over your network from then on.")
                    Row { FlatButton("Add devices", onDevices, primary = true) }
                }
            }
        }
        if (bulbs.isNotEmpty()) {
            item {
                Section("Lights") {
                    if (scanning) CircularProgressIndicator(Modifier.size(12.dp), color = Ui.muted, strokeWidth = 1.5.dp)
                    IconBtn(Icons.refresh, "Look for devices on the network", hub::rescan)
                }
            }
            item { MasterPanel(hub, bulbs) }
            items(bulbs, key = { it.id }) { BulbRow(it) }
        }
        if (tvs.isNotEmpty()) {
            item { Section("TVs") }
            items(tvs, key = { it.id }) { tv -> TvRow(tv, onRemove = { hub.removeTv(tv) }) }
        }
    }
}

/** All lights at once: power, brightness, looks, colour, timer and theatre. */
@Composable
private fun MasterPanel(hub: LightsHub, bulbs: List<Bulb>) {
    val states = bulbs.map { it.state.collectAsState().value }
    val favourites by hub.favourites.collectAsState()
    val theatreOn by DesktopTheatre.running.collectAsState()
    val now = rememberNow()
    val onCount = states.count { it.on }
    val level = states.filter { it.on }.map { it.level }.average().takeIf { !it.isNaN() }?.toFloat() ?: 500f
    val timerEnd = states.filter { it.on }.maxOfOrNull { it.countdownEnd } ?: 0L
    var open by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("All lights", weight = FontWeight.SemiBold)
                val timer = remainingLabel(timerEnd, now)?.let { " · off in $it" }.orEmpty()
                Hint("$onCount of ${states.size} on$timer")
            }
            LedToggle(onCount > 0, hub::allPower)
        }
        FaderRow("Brightness", level, { hub.allLevel(it.toInt()) }, 10f..1000f, readout = "${(level / 10).toInt()}%")
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label("Looks", Modifier.width(78.dp), color = Ui.muted, size = 12.sp)
            favourites.forEach { look ->
                Swatch(look.swatch(), "${look.name} · right-click to remove", { hub.applyLook(look) }, onSecondary = { hub.removeFavourite(look) })
            }
            Look.builtIn.forEach { look -> Swatch(look.swatch(), look.name, { hub.applyLook(look) }) }
            IconBtn(Icons.add, "Save the current look", {
                note = if (hub.saveFavourite()) "Saved. Right-click a saved look to remove it." else "Turn a light on first"
            })
        }
        note?.let { Hint(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            FlatButton(if (open) "Colour ▴" else "Colour ▾", { open = !open }, selected = open)
            TimerPicker(running = timerEnd > now, onPick = hub::allCountdown)
            Spacer(Modifier.weight(1f))
            if (theatreOn) FlatButton("Stop theatre", { DesktopTheatre.stop(hub) }, primary = true)
            else FlatButton("Theatre", { DesktopTheatre.start(hub) })
        }
        if (open) LightControls(states.first(), onWhite = hub::allWhite, onColour = hub::allColour)
    }
}

/** "Off in…" menu; [onPick] gets seconds, 0 cancels. */
@Composable
fun TimerPicker(running: Boolean, onPick: (Int) -> Unit, label: String = "Timer") {
    val options = (listOf(15, 30, 60, 120, 180, 240).map { it to "Off in ${minutesLabel(it)}" }) +
        (if (running) listOf(0 to "Cancel timer") else emptyList())
    Picker(label, options, { it.second }, { onPick(it.first * 60) })
}

/** White warmth or colour, as faders. Used for one light and for all of them. */
@Composable
fun LightControls(st: LightState, onWhite: (Int) -> Unit, onColour: (Int, Int) -> Unit) {
    var mode by remember { mutableStateOf(if (st.colour) 1 else 0) }
    Column(Modifier.padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("Mode", Modifier.width(78.dp), color = Ui.muted, size = 12.sp)
            Segmented(listOf("White", "Colour"), mode, { mode = it; if (it == 0) onWhite(st.temp) else onColour(st.h, st.s) })
        }
        if (mode == 0) {
            FaderRow("Warmth", st.temp.toFloat(), { onWhite(it.toInt()) }, 0f..1000f, track = warmth, readout = warmthName(st.temp))
        } else {
            FaderRow("Hue", st.h.toFloat(), { onColour(it.toInt() % 360, st.s) }, 0f..359f, track = rainbow, readout = "${st.h}°")
            val hueColour = Color.hsv((st.h % 360).toFloat(), 1f, 1f)
            FaderRow(
                "Saturation", st.s.toFloat(), { onColour(st.h, it.toInt()) }, 0f..1000f,
                track = Brush.horizontalGradient(listOf(Color.White, hueColour)), readout = "${st.s / 10}%",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Quick", Modifier.width(78.dp), color = Ui.muted, size = 12.sp)
                quickColours.forEach { (h, s) ->
                    Swatch(Color.hsv(h.toFloat(), s / 1000f, 1f), "Hue $h°", { onColour(h, s) }, selected = st.colour && st.h == h && st.s == s)
                }
            }
        }
    }
}

private fun warmthName(temp: Int) = when {
    temp < 150 -> "Candle"
    temp < 400 -> "Warm"
    temp < 700 -> "Neutral"
    else -> "Daylight"
}

/** One light: chip, name, status, power and brightness on a single line; click for more. */
@Composable
private fun BulbRow(bulb: Bulb) {
    val st by bulb.state.collectAsState()
    val now = rememberNow()
    var open by remember(bulb.id) { mutableStateOf(false) }
    val reachable = st.online != false

    Column(
        Modifier.fillMaxWidth().clip(Ui.corner).background(Ui.panel).border(1.dp, if (open) Ui.hover else Ui.line, Ui.corner),
    ) {
        Row(
            Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand).clickable { open = !open }.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(14.dp).clip(RoundedCornerShape(3.dp))
                    .background(if (st.on && reachable) st.swatch() else Color(0xFF30343C)),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Label(bulb.config.name)
                Hint(statusText(st, now), color = if (st.online == false) Ui.danger else Ui.muted)
            }
            Fader(
                st.level.toFloat(), { bulb.level(it.toInt()) }, Modifier.width(120.dp), 10f..1000f,
                enabled = reachable,
            )
            Spacer(Modifier.width(10.dp))
            LedToggle(st.on, bulb::power, enabled = reachable)
            Spacer(Modifier.width(4.dp))
            androidx.compose.material3.Icon(if (open) Icons.less else Icons.more, null, Modifier.size(16.dp), tint = Ui.muted)
        }
        if (open) {
            Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().size(1.dp).background(Ui.line))
                LightControls(st, onWhite = { bulb.white(it) }, onColour = { h, s -> bulb.colour(h, s) })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("Timer", Modifier.width(78.dp), color = Ui.muted, size = 12.sp)
                    TimerPicker(
                        running = st.countdownEnd > now,
                        onPick = bulb::countdown,
                        label = remainingLabel(st.countdownEnd, now)?.let { (if (st.on) "Off in " else "On in ") + it } ?: "Set",
                    )
                }
            }
        }
    }
}

private fun statusText(st: LightState, now: Long): String {
    val base = when {
        st.online == null -> "Connecting…"
        st.online == false -> "Not reachable"
        !st.on -> "Off"
        st.colour -> "Colour · ${st.v / 10}%"
        else -> "White · ${st.bright / 10}%"
    }
    val timer = remainingLabel(st.countdownEnd, now)?.let { if (st.on) " · off in $it" else " · on in $it" }.orEmpty()
    return base + timer
}
