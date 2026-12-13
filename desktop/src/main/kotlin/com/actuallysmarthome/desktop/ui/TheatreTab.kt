package com.actuallysmarthome.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.actuallysmarthome.desktop.theatre.DesktopTheatre
import com.actuallysmarthome.lights.core.LightsHub
import com.actuallysmarthome.lights.theatre.Profile

/**
 * Theatre mode on the PC: the screen sets the colour, what the PC plays sets the intensity.
 * Either input can be used on its own.
 */
@Composable
fun TheatreTab(hub: LightsHub) {
    val running by DesktopTheatre.running.collectAsState()
    val bulbs by hub.bulbs.collectAsState()
    var useScreen by remember { mutableStateOf(DesktopTheatre.useScreen) }
    var useSound by remember { mutableStateOf(DesktopTheatre.useSound) }
    var spread by remember { mutableStateOf(DesktopTheatre.spread) }
    var profile by remember { mutableStateOf(DesktopTheatre.profile) }
    var sensitivity by remember { mutableFloatStateOf(DesktopTheatre.sensitivity) }
    var hue by remember { mutableIntStateOf(DesktopTheatre.hue) }
    var compat by remember { mutableStateOf(DesktopTheatre.compat) }

    // Inputs are opened when theatre starts, so switching one restarts it.
    fun restart() {
        DesktopTheatre.save()
        if (running) {
            DesktopTheatre.stop(hub)
            if (DesktopTheatre.useScreen || DesktopTheatre.useSound) DesktopTheatre.start(hub)
        }
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Transport: start/stop with the live picture right under it.
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(if (running) Ui.led else Ui.hover)
                Label(
                    if (running) "  Running" else "  Stopped",
                    Modifier.weight(1f), color = if (running) Ui.text else Ui.muted,
                )
                if (running) {
                    FlatButton("Stop", { DesktopTheatre.stop(hub) }, primary = true, modifier = Modifier.width(96.dp))
                } else {
                    FlatButton(
                        "Start", { DesktopTheatre.start(hub) },
                        enabled = bulbs.isNotEmpty() && (useScreen || useSound),
                        primary = true, modifier = Modifier.width(96.dp),
                    )
                }
            }
            Live(running, bulbs.size)
            Hint(
                if (bulbs.isEmpty()) "Add some lights first."
                else "Screen and sound are only analysed as they happen: nothing is recorded, stored or sent anywhere. " +
                    "The microphone is never used. When you stop, the lights go back to how they were.",
                color = if (bulbs.isEmpty()) Ui.danger else Ui.muted,
            )
        }

        Section("Inputs")
        Panel {
            ToggleRow(
                "Screen colour", useScreen, { useScreen = it; DesktopTheatre.useScreen = it; restart() },
                hint = "Colour from the main colour on screen; dark scenes dim the room.",
            )
            if (useScreen && bulbs.size > 1) {
                ToggleRow(
                    "Spread across the screen", spread, { spread = it; DesktopTheatre.spread = it; restart() },
                    hint = "Each light follows its own part of the screen, left to right.",
                )
            }
            ToggleRow(
                "Sound intensity", useSound, { useSound = it; DesktopTheatre.useSound = it; restart() },
                hint = "Brightness and beats from whatever the PC plays, Spotify included.",
            )
            if (!useScreen && !useSound) Hint("Turn on at least one input.", color = Ui.danger)
        }

        if (useSound) {
            Section("Sound")
            Panel {
                val styles = if (useScreen) Profile.entries.filter { it != Profile.SINGLE } else Profile.entries
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("Style", Modifier.width(78.dp), color = Ui.muted, size = 12.sp)
                    Picker(profile.label, styles, { it.label }, { profile = it; DesktopTheatre.profile = it; DesktopTheatre.save() })
                }
                Hint(if (useScreen) "With screen colour on, the style only shapes the beat; the screen picks the colour." else profile.blurb)
                FaderRow(
                    "Sensitivity", sensitivity, { sensitivity = it; DesktopTheatre.sensitivity = it },
                    readout = "${(sensitivity * 100).toInt()}%", onDone = { DesktopTheatre.save() },
                )
                if (!useScreen && profile == Profile.SINGLE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Label("Colour", Modifier.width(78.dp), color = Ui.muted, size = 12.sp)
                        quickColours.dropLast(1).forEach { (h, _) ->
                            Swatch(Color.hsv(h.toFloat(), 1f, 1f), "Hue $h°", { hue = h; DesktopTheatre.hue = h; DesktopTheatre.save() }, selected = hue == h)
                        }
                    }
                }
            }
        }

        Section("Options")
        Panel {
            ToggleRow(
                "Compatibility mode", compat, { compat = it; DesktopTheatre.compat = it; DesktopTheatre.save() },
                hint = "Turn on if the lights don't react.",
            )
        }
    }
}

/** What each light shows right now, and the level meter. */
@Composable
private fun Live(running: Boolean, lights: Int) {
    val shown by DesktopTheatre.preview.collectAsState()
    val level by DesktopTheatre.level.collectAsState()
    val active by DesktopTheatre.activeProfile.collectAsState()
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val blocks = if (running && shown.isNotEmpty()) shown else List(lights.coerceAtLeast(1)) { null }
        blocks.forEach { c ->
            Box(
                Modifier.weight(1f).height(26.dp).clip(Ui.corner)
                    .background(c?.let { (h, s, v) -> Color.hsv((h % 360).toFloat(), (s / 1000f).coerceIn(0f, 1f), (0.08f + 0.92f * v / 1000f).coerceIn(0f, 1f)) } ?: Ui.groove)
                    .border(1.dp, Ui.line, Ui.corner),
            )
        }
    }
    Meter(if (running) level else 0f)
    active?.let {
        val auto = if (DesktopTheatre.profile == Profile.AUTO) "Auto · sounds like " else ""
        Hint("$auto${it.label}")
    }
}
