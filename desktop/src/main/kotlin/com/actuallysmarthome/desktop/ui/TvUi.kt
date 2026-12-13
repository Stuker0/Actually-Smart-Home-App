package com.actuallysmarthome.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.actuallysmarthome.lights.core.LightsHub
import com.actuallysmarthome.lights.tv.AndroidTvPairing
import com.actuallysmarthome.lights.tv.Lg
import com.actuallysmarthome.lights.tv.NotPairedException
import com.actuallysmarthome.lights.tv.Samsung
import com.actuallysmarthome.lights.tv.Tv
import com.actuallysmarthome.lights.tv.TvBrand
import com.actuallysmarthome.lights.tv.TvDiscovery
import com.actuallysmarthome.lights.tv.TvKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---- Lights tab: one remote per TV ------------------------------------------------------------

/** A TV as one row: status, power and volume; click for the full remote. */
@Composable
fun TvRow(tv: Tv, onRemove: () -> Unit) {
    val status by tv.status.collectAsState()
    var open by remember(tv.id) { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().clip(Ui.corner).background(Ui.panel).border(1.dp, if (open) Ui.hover else Ui.line, Ui.corner)) {
        Row(
            Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand).clickable { open = !open }.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(
                when (status) {
                    Tv.Status.READY -> Ui.led
                    Tv.Status.NOT_PAIRED -> Ui.danger
                    Tv.Status.CONNECTING, Tv.Status.WAKING -> Ui.accent
                    else -> Ui.hover
                },
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Label(tv.config.name)
                Hint(
                    "${tv.brand?.label ?: "TV"} · ${statusText(status, tv.config.mac.isNotEmpty())}",
                    color = if (status == Tv.Status.NOT_PAIRED) Ui.danger else Ui.muted,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Key(tv, TvKey.VOL_DOWN, "−")
                Key(tv, TvKey.MUTE, "Mute")
                Key(tv, TvKey.VOL_UP, "+")
            }
            Spacer(Modifier.width(6.dp))
            IconBtn(Icons.power, "Power", { tv.press(TvKey.POWER) })
            Icon(if (open) Icons.less else Icons.more, null, Modifier.size(16.dp), tint = Ui.muted)
        }
        if (open) {
            Row(
                Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                // Arrow pad with OK in the middle.
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Key(tv, TvKey.UP, "▲", Modifier.width(44.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Key(tv, TvKey.LEFT, "◀", Modifier.width(44.dp))
                        Key(tv, TvKey.OK, "OK", Modifier.width(44.dp), primary = true)
                        Key(tv, TvKey.RIGHT, "▶", Modifier.width(44.dp))
                    }
                    Key(tv, TvKey.DOWN, "▼", Modifier.width(44.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Key(tv, TvKey.BACK, "Back"); Key(tv, TvKey.HOME, "Home")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Key(tv, TvKey.CH_DOWN, "Ch −"); Key(tv, TvKey.CH_UP, "Ch +")
                    }
                    Key(tv, TvKey.PLAY_PAUSE, "Play / Pause")
                    FlatButton("Remove TV", { confirmRemove = true }, danger = true)
                }
            }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            containerColor = Ui.raised,
            title = { Label("Remove ${tv.config.name}?", weight = FontWeight.SemiBold) },
            text = { Hint("You can add it again from Devices; the TV will ask to allow this PC again.") },
            confirmButton = { FlatButton("Remove", { confirmRemove = false; onRemove() }, danger = true) },
            dismissButton = { FlatButton("Cancel", { confirmRemove = false }) },
        )
    }
}

@Composable
private fun Key(tv: Tv, key: TvKey, label: String, modifier: Modifier = Modifier, primary: Boolean = false) =
    FlatButton(label, { tv.press(key) }, modifier, primary = primary)

private fun statusText(status: Tv.Status, canWake: Boolean) = when (status) {
    Tv.Status.IDLE -> "Not connected"
    Tv.Status.CONNECTING -> "Connecting…"
    Tv.Status.READY -> "Ready"
    Tv.Status.WAKING -> "Switching on…"
    Tv.Status.UNREACHABLE -> if (canWake) "Off or out of reach · power switches it on" else "Off or out of reach"
    Tv.Status.NOT_PAIRED -> "The TV no longer allows this PC: remove it and add it again"
}

// ---- Add devices: find and pair TVs ----------------------------------------------------------

/** The TV part of Devices: search the network, or type an address, then pair. */
@Composable
fun AddTvSection(hub: LightsHub) {
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<TvDiscovery.Found>?>(null) }
    var pairing by remember { mutableStateOf<TvDiscovery.Found?>(null) }
    var manualBrand by remember { mutableStateOf(TvBrand.GOOGLE) }
    var manualIp by remember { mutableStateOf("") }

    Panel {
        Hint(
            "Google TV, Android TV, Samsung and LG webOS TVs on your network. You confirm once on the TV; " +
                "after that this PC controls it directly, with no cloud.",
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            FlatButton(
                if (searching) "Searching…" else "Find TVs",
                onClick = {
                    searching = true
                    scope.launch {
                        found = withContext(Dispatchers.IO) { TvDiscovery.scan() }
                        searching = false
                    }
                },
                enabled = !searching,
                primary = true,
            )
            if (searching) {
                Spacer(Modifier.width(8.dp))
                CircularProgressIndicator(Modifier.size(14.dp), color = Ui.muted, strokeWidth = 1.5.dp)
            }
        }
        found?.let { list ->
            if (list.isEmpty()) Hint("No TVs found. Check the TV is on and on the same network, or add it by address below.")
            list.forEach { f ->
                val added = hub.tvs.value.any { it.config.ip == f.ip }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Label(f.name)
                        Hint("${f.brand.label} · ${f.ip}")
                    }
                    FlatButton(if (added) "Pair again" else "Add", { pairing = f })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Picker(
                if (manualBrand == TvBrand.GOOGLE) "Google / Android" else manualBrand.label,
                TvBrand.entries,
                { if (it == TvBrand.GOOGLE) "Google / Android" else it.label },
                { manualBrand = it },
            )
            Field(manualIp, { manualIp = it.trim() }, "IP address, e.g. 192.168.1.20", Modifier.weight(1f))
            FlatButton(
                "Add",
                onClick = {
                    val name = when (manualBrand) {
                        TvBrand.GOOGLE -> "Google TV"
                        TvBrand.SAMSUNG -> "Samsung TV"
                        TvBrand.LG -> "LG TV"
                    }
                    pairing = TvDiscovery.Found(manualBrand, name, manualIp)
                },
                enabled = Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(manualIp),
            )
        }
    }

    pairing?.let { PairDialog(hub, it) { pairing = null } }
}

/** Walks through the one-time confirmation on the TV, which differs per brand. */
@Composable
private fun PairDialog(hub: LightsHub, tv: TvDiscovery.Found, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var attempt by remember { mutableIntStateOf(0) }
    var step by remember { mutableStateOf("connecting") } // connecting, code, waiting, done, failed
    var message by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var session by remember { mutableStateOf<AndroidTvPairing?>(null) }

    LaunchedEffect(attempt) {
        step = "connecting"
        code = ""
        try {
            when (tv.brand) {
                TvBrand.GOOGLE -> {
                    val pairing = AndroidTvPairing(tv.ip)
                    withContext(Dispatchers.IO) { pairing.start() }
                    session = pairing
                    step = "code"
                }
                TvBrand.SAMSUNG -> {
                    step = "waiting"
                    message = "On the TV, choose Allow."
                    val info = withContext(Dispatchers.IO) { Samsung.info(tv.ip) }
                    val link = withContext(Dispatchers.IO) { Samsung.pair(tv.ip) }
                    val name = info?.name?.takeIf { it.isNotBlank() } ?: tv.name
                    hub.addTv(TvBrand.SAMSUNG, name, tv.ip, key = link.token, mac = info?.mac ?: tv.mac, port = link.port.toString())
                    step = "done"
                }
                TvBrand.LG -> {
                    step = "waiting"
                    message = "On the TV, choose Accept."
                    val key = withContext(Dispatchers.IO) { Lg.pair(tv.ip) }
                    hub.addTv(TvBrand.LG, tv.name, tv.ip, key = key)
                    step = "done"
                }
            }
        } catch (_: NotPairedException) {
            step = "failed"
            message = "The TV didn't allow this PC. Try again and confirm on the TV."
        } catch (_: Exception) {
            step = "failed"
            message = "Couldn't reach the TV. Make sure it's on and on the same network as this PC."
        }
    }

    fun close() {
        session?.close()
        onClose()
    }

    AlertDialog(
        onDismissRequest = ::close,
        containerColor = Ui.raised,
        title = { Label(tv.name, weight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (step) {
                    "connecting" -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = Ui.accent, strokeWidth = 1.5.dp)
                        Text("  Contacting the TV…", color = Ui.text)
                    }
                    "code" -> {
                        Text("Type the code shown on the TV.", color = Ui.text)
                        Field(code, { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6) }, "6-character code", Modifier.width(160.dp))
                        if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    "waiting" -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = Ui.accent, strokeWidth = 1.5.dp)
                        Text("  $message", color = Ui.text)
                    }
                    "done" -> Text("Added. It's on the Lights tab under TVs.", color = Ui.text)
                    "failed" -> Text(message, color = Ui.text)
                }
            }
        },
        confirmButton = {
            when (step) {
                "code" -> FlatButton(
                    "Pair",
                    enabled = code.length == 6,
                    primary = true,
                    onClick = {
                        val pairing = session ?: return@FlatButton
                        scope.launch {
                            step = "connecting"
                            val ok = withContext(Dispatchers.IO) { pairing.finish(code) }
                            session = null
                            if (ok) {
                                hub.addTv(TvBrand.GOOGLE, tv.name, tv.ip)
                                message = ""
                                step = "done"
                            } else {
                                // The TV drops the session on a wrong code; start over for a fresh one.
                                attempt++
                                message = "That code didn't match. The TV now shows a new one."
                            }
                        }
                    },
                )
                "failed" -> FlatButton("Try again", { message = ""; attempt++ }, primary = true)
                "done" -> FlatButton("Done", ::close, primary = true)
                else -> Unit
            }
        },
        dismissButton = {
            if (step != "done") FlatButton("Cancel", ::close)
        },
    )
}
