package com.actuallysmarthome.lights.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.actuallysmarthome.lights.R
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

// ---- Home: one remote per TV ------------------------------------------------------------------

/** A TV on the home screen: power and volume always visible, tap for the full remote. */
@Composable
fun TvCard(tv: Tv, onRemove: () -> Unit) {
    val status by tv.status.collectAsState()
    var expanded by rememberSaveable(tv.id) { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    Card(onClick = { expanded = !expanded }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tv.config.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${tv.brand?.label ?: "TV"} · ${statusText(status, tv.config.mac.isNotEmpty())}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status == Tv.Status.NOT_PAIRED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalIconButton(onClick = { tv.press(TvKey.POWER) }) {
                    Icon(painterResource(R.drawable.ic_power), "Power")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Key(tv, TvKey.VOL_DOWN, "Vol −")
                Key(tv, TvKey.MUTE, "Mute")
                Key(tv, TvKey.VOL_UP, "Vol +")
            }
            AnimatedVisibility(expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Arrow pad with OK in the middle.
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Spacer(Modifier.weight(1f)); Key(tv, TvKey.UP, "▲"); Spacer(Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Key(tv, TvKey.LEFT, "◀"); Key(tv, TvKey.OK, "OK", primary = true); Key(tv, TvKey.RIGHT, "▶")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Spacer(Modifier.weight(1f)); Key(tv, TvKey.DOWN, "▼"); Spacer(Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Key(tv, TvKey.BACK, "Back")
                        Key(tv, TvKey.HOME, "Home")
                        Key(tv, TvKey.PLAY_PAUSE, "Play/Pause")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Key(tv, TvKey.CH_DOWN, "Ch −")
                        Key(tv, TvKey.CH_UP, "Ch +")
                    }
                    TextButton(onClick = { confirmRemove = true }, modifier = Modifier.align(Alignment.End)) {
                        Text("Remove TV")
                    }
                }
            }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${tv.config.name}?") },
            text = { Text("You can add it again from Add devices; the TV will ask to allow the phone again.") },
            confirmButton = { TextButton(onClick = { confirmRemove = false; onRemove() }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RowScope.Key(tv: Tv, key: TvKey, label: String, primary: Boolean = false) {
    val pad = PaddingValues(horizontal = 4.dp, vertical = 10.dp)
    val content: @Composable RowScope.() -> Unit = {
        Text(label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
    if (primary) {
        Button(onClick = { tv.press(key) }, modifier = Modifier.weight(1f), contentPadding = pad, content = content)
    } else {
        FilledTonalButton(onClick = { tv.press(key) }, modifier = Modifier.weight(1f), contentPadding = pad, content = content)
    }
}

private fun statusText(status: Tv.Status, canWake: Boolean) = when (status) {
    Tv.Status.IDLE -> "Not connected"
    Tv.Status.CONNECTING -> "Connecting…"
    Tv.Status.READY -> "Ready"
    Tv.Status.WAKING -> "Switching on…"
    Tv.Status.UNREACHABLE -> if (canWake) "Off or out of reach · power switches it on" else "Off or out of reach"
    Tv.Status.NOT_PAIRED -> "The TV no longer allows this phone: remove it and add it again"
}

// ---- Add devices: find and pair TVs ----------------------------------------------------------

/** The TV part of Add devices: search the network, or type an address, then pair. */
@Composable
fun AddTvSection(hub: LightsHub) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<TvDiscovery.Found>?>(null) }
    var pairing by remember { mutableStateOf<TvDiscovery.Found?>(null) }
    var manualBrand by remember { mutableStateOf(TvBrand.GOOGLE) }
    var manualIp by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("TVs", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            "Google TV, Android TV, Samsung Smart TVs and LG webOS TVs on your Wi-Fi. " +
                "You confirm once on the TV; after that the phone controls it directly, with no cloud.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = {
                searching = true
                scope.launch {
                    found = withContext(Dispatchers.IO) { TvDiscovery.scan() }
                    searching = false
                }
            },
            enabled = !searching,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (searching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Find TVs")
        }

        found?.let { list ->
            if (list.isEmpty()) {
                Text(
                    "No TVs found. Check the TV is on and on the same Wi-Fi, or add it by its address below.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            list.forEach { f ->
                val added = hub.tvs.value.any { it.config.ip == f.ip }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${f.brand.label} · ${f.ip}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { pairing = f }) { Text(if (added) "Pair again" else "Add") }
                }
            }
        }

        Text("Or add one by address", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvBrand.entries.forEach { b ->
                FilterChip(
                    selected = manualBrand == b,
                    onClick = { manualBrand = b },
                    label = { Text(if (b == TvBrand.GOOGLE) "Google / Android" else b.label, maxLines = 1) },
                )
            }
        }
        OutlinedTextField(
            value = manualIp,
            onValueChange = { manualIp = it.trim() },
            label = { Text("TV's IP address, e.g. 192.168.1.20") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
            onClick = {
                val name = when (manualBrand) {
                    TvBrand.GOOGLE -> "Google TV"
                    TvBrand.SAMSUNG -> "Samsung TV"
                    TvBrand.LG -> "LG TV"
                }
                pairing = TvDiscovery.Found(manualBrand, name, manualIp)
            },
            enabled = Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(manualIp),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Add by address") }
    }

    pairing?.let { PairDialog(hub, it) { pairing = null } }
}

/** Walks through the one-time confirmation on the TV, which differs per brand. */
@Composable
private fun PairDialog(hub: LightsHub, tv: TvDiscovery.Found, onClose: () -> Unit) {
    val context = LocalContext.current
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
            message = "The TV didn't allow the phone. Try again and confirm on the TV."
        } catch (_: Exception) {
            step = "failed"
            message = "Couldn't reach the TV. Make sure it's on and on the same Wi-Fi as this phone."
        }
    }

    fun close() {
        session?.close()
        onClose()
    }

    AlertDialog(
        onDismissRequest = ::close,
        title = { Text(tv.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (step) {
                    "connecting" -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("  Contacting the TV…")
                    }
                    "code" -> {
                        Text("Type the code shown on the TV.")
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        )
                        if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    "waiting" -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("  $message")
                    }
                    "done" -> Text("Added. It's on the Home screen under TVs.")
                    "failed" -> Text(message)
                }
            }
        },
        confirmButton = {
            when (step) {
                "code" -> TextButton(
                    enabled = code.length == 6,
                    onClick = {
                        val pairing = session ?: return@TextButton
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
                ) { Text("Pair") }
                "failed" -> TextButton(onClick = { message = ""; attempt++ }) { Text("Try again") }
                "done" -> TextButton(onClick = ::close) { Text("Done") }
                else -> Unit
            }
        },
        dismissButton = {
            if (step != "done") TextButton(onClick = ::close) { Text("Cancel") }
        },
    )
}
