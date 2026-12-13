package com.actuallysmarthome.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.actuallysmarthome.desktop.theatre.DesktopTheatre
import com.actuallysmarthome.lights.core.LightsHub

private enum class Tab(val label: String) { LIGHTS("Lights"), THEATRE("Theatre"), SCHEDULES("Schedules"), DEVICES("Devices") }

/**
 * The window: a slim header with text tabs and window buttons, the tab's content, and a one-line
 * status bar.
 */
@Composable
fun DesktopApp(hub: LightsHub, large: Boolean, onLarge: (Boolean) -> Unit, onTop: Boolean, onOnTop: (Boolean) -> Unit) {
    // `-Dactuallysmart.tab=THEATRE` opens on another tab (for checking the pages).
    var tab by rememberSaveable {
        mutableStateOf(Tab.entries.firstOrNull { it.name == System.getProperty("actuallysmart.tab") } ?: Tab.LIGHTS)
    }
    Column(Modifier.fillMaxSize().background(Ui.bg)) {
        Row(
            Modifier.fillMaxWidth().background(Ui.panel).padding(start = 10.dp, end = 6.dp).height(36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.bulb, null, Modifier.size(16.dp), tint = Ui.accent)
            Spacer(Modifier.width(8.dp))
            Tab.entries.forEach { t -> TabLabel(t.label, tab == t) { tab = t } }
            Spacer(Modifier.weight(1f))
            IconBtn(Icons.pin, if (onTop) "Stop keeping on top" else "Keep on top of other windows", { onOnTop(!onTop) }, active = onTop)
            IconBtn(if (large) Icons.shrink else Icons.expand, if (large) "Compact window" else "Large window", { onLarge(!large) })
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ui.line))
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                when (tab) {
                    Tab.LIGHTS -> LightsTab(hub, onDevices = { tab = Tab.DEVICES })
                    Tab.THEATRE -> TheatreTab(hub)
                    Tab.SCHEDULES -> SchedulesTab(hub)
                    Tab.DEVICES -> DevicesTab(hub)
                }
            }
        }
        StatusBar(hub)
    }
}

@Composable
private fun TabLabel(text: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.height(36.dp).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick).padding(horizontal = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Text(
            text, fontSize = 12.sp, color = if (selected) Ui.text else Ui.muted,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
        Spacer(Modifier.weight(1f))
        Box(Modifier.width(18.dp).height(2.dp).background(if (selected) Ui.accent else Ui.panel))
    }
}

@Composable
private fun StatusBar(hub: LightsHub) {
    val bulbs by hub.bulbs.collectAsState()
    val tvs by hub.tvs.collectAsState()
    val theatre by DesktopTheatre.running.collectAsState()
    val on = bulbs.count { it.state.collectAsState().value.on }
    Row(
        Modifier.fillMaxWidth().background(Ui.panel).padding(horizontal = 10.dp).height(22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(if (on > 0) Ui.accent else Ui.hover, 6)
        Text("  $on/${bulbs.size} lights on", fontSize = 11.sp, color = Ui.muted)
        if (tvs.isNotEmpty()) Text("  ·  ${tvs.size} TV${if (tvs.size > 1) "s" else ""}", fontSize = 11.sp, color = Ui.muted)
        Spacer(Modifier.weight(1f))
        if (theatre) {
            StatusDot(Ui.led, 6)
            Text("  Theatre", fontSize = 11.sp, color = Ui.muted)
        }
    }
}
