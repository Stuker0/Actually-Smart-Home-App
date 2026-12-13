package com.actuallysmarthome.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import com.actuallysmarthome.lights.core.put
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.actuallysmarthome.desktop.theatre.DesktopTheatre
import com.actuallysmarthome.desktop.ui.AppTheme
import com.actuallysmarthome.desktop.ui.DesktopApp
import com.actuallysmarthome.desktop.ui.Icons
import com.actuallysmarthome.lights.core.Env
import com.actuallysmarthome.lights.core.LightsHub
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.system.exitProcess

private val INSTANCE_PORT = if (devSuffix.isEmpty()) 47_321 else 47_322
private val COMPACT = DpSize(460.dp, 640.dp)
private val LARGE = DpSize(860.dp, 820.dp)

fun main(args: Array<String>) {
    if ("--selftest" in args) {
        com.actuallysmarthome.desktop.theatre.SelfTest.run()
        exitProcess(0)
    }
    // One copy at a time: a second launch just brings the first window forward.
    val instance = runCatching { ServerSocket(INSTANCE_PORT, 1, InetAddress.getLoopbackAddress()) }.getOrNull()
    if (instance == null) {
        runCatching { Socket(InetAddress.getLoopbackAddress(), INSTANCE_PORT).use { it.getOutputStream().write(1) } }
        exitProcess(0)
    }

    Env.init(DesktopPlatform())
    val hub = LightsHub()
    hub.theatreRunning = { DesktopTheatre.running.value }
    DesktopTheatre.load()
    DesktopScheduler(hub, hub.scope).start()

    val showRequests = mutableStateOf(0)
    thread(isDaemon = true, name = "instance") {
        while (true) runCatching { instance.accept().close(); showRequests.value++ }
    }

    val windowPrefs = Env.platform.settings("window")
    application {
        var visible by remember { mutableStateOf("--tray" !in args) }
        var large by remember { mutableStateOf(windowPrefs.get("large") == "true") }
        var onTop by remember { mutableStateOf(windowPrefs.get("onTop") == "true") }
        val windowState = rememberWindowState(size = if (large) LARGE else COMPACT, position = WindowPosition(Alignment.Center))
        val icon = rememberVectorPainter(Icons.app)
        LaunchedEffect(showRequests.value) { if (showRequests.value > 0) visible = true }
        // While the window is hidden the app lets go of the lights (schedules reconnect as needed).
        LaunchedEffect(visible) { if (visible) hub.onForeground() else hub.onBackground() }

        Tray(
            icon = icon,
            tooltip = "Actually Smart",
            onAction = { visible = true },
            menu = {
                Item("Open", onClick = { visible = true })
                Item("All lights on", onClick = { hub.allPower(true) })
                Item("All lights off", onClick = { hub.allPower(false) })
                Separator()
                Item("Quit", onClick = {
                    DesktopTheatre.stop(hub)
                    hub.onBackground()
                    exitApplication()
                })
            },
        )

        Window(
            onCloseRequest = { visible = false }, // closing keeps it in the tray so schedules still run
            visible = visible,
            title = "Actually Smart",
            icon = icon,
            state = windowState,
            alwaysOnTop = onTop,
        ) {
            LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(420, 440) }
            AppTheme {
                DesktopApp(
                    hub,
                    large = large,
                    onLarge = {
                        large = it
                        windowState.placement = WindowPlacement.Floating
                        windowState.size = if (it) LARGE else COMPACT
                        windowPrefs.put("large", it.toString())
                    },
                    onTop = onTop,
                    onOnTop = { onTop = it; windowPrefs.put("onTop", it.toString()) },
                )
            }
        }
    }
    exitProcess(0)
}
