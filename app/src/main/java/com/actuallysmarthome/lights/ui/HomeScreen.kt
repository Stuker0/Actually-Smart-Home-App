@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.actuallysmarthome.lights.ui

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.actuallysmarthome.lights.R
import com.actuallysmarthome.lights.core.Bulb
import com.actuallysmarthome.lights.core.DeviceKind
import com.actuallysmarthome.lights.core.LightState
import com.actuallysmarthome.lights.core.LightsHub
import com.actuallysmarthome.lights.core.Look
import com.actuallysmarthome.lights.theatre.Profile
import com.actuallysmarthome.lights.theatre.SoundSource
import com.actuallysmarthome.lights.theatre.Theatre
import com.actuallysmarthome.lights.theatre.TheatreService
import kotlinx.coroutines.launch

private enum class Screen { HOME, SCHEDULES, ADD_DEVICES }
private enum class Sheet { ALL_COLOUR, TIMER, THEATRE }

/** App root: a few screens switched in place, no navigation library needed. */
@Composable
fun HomeScreen(hub: LightsHub) {
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }
    when (screen) {
        Screen.HOME -> Home(hub, onSchedules = { screen = Screen.SCHEDULES }, onAdd = { screen = Screen.ADD_DEVICES })
        Screen.SCHEDULES -> SchedulesScreen(hub, onBack = { screen = Screen.HOME })
        Screen.ADD_DEVICES -> AddDevicesScreen(hub, onBack = { screen = Screen.HOME })
    }
}

@Composable
private fun Home(hub: LightsHub, onSchedules: () -> Unit, onAdd: () -> Unit) {
    val bulbs by hub.bulbs.collectAsState()
    val tvs by hub.tvs.collectAsState()
    val vacuums by hub.vacuums.collectAsState()
    val favourites by hub.favourites.collectAsState()
    val scanning by hub.scanning.collectAsState()
    val newDevices by hub.newDevices.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    fun toast(text: String) = scope.launch { snackbar.showSnackbar(text) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Home") },
                actions = {
                    if (scanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    IconButton(onClick = hub::rescan) { Icon(painterResource(R.drawable.ic_refresh), "Look for devices on the network") }
                    IconButton(onClick = onSchedules) { Icon(painterResource(R.drawable.ic_schedule), "Schedules") }
                    IconButton(onClick = onAdd) { Icon(painterResource(R.drawable.ic_add), "Add devices") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (bulbs.isEmpty() && tvs.isEmpty() && vacuums.isEmpty()) {
            EmptyState(Modifier.padding(padding), onAdd = onAdd)
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = padding.calculateTopPadding() + 4.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (newDevices.isNotEmpty()) {
                    item { NewDevicesBanner(newDevices.size, onAdd = onAdd, onIgnore = hub::dismissNewDevices) }
                }
                // One section per category of device; new categories get their own section here.
                if (bulbs.isNotEmpty()) {
                    item { SectionHeader(DeviceKind.LIGHT.plural) }
                    item {
                        AllLightsCard(
                            hub = hub,
                            bulbs = bulbs,
                            favourites = favourites,
                            onSheet = { sheet = it },
                            onSaved = { saved ->
                                toast(if (saved) "Saved. Long-press a saved atmosphere to remove it." else "Turn a light on first")
                            },
                        )
                    }
                    items(bulbs, key = { it.id }) { BulbCard(it) }
                }
                if (tvs.isNotEmpty()) {
                    item { SectionHeader(DeviceKind.TV.plural) }
                    items(tvs, key = { it.id }) { tv -> TvCard(tv, onRemove = { hub.removeTv(tv) }) }
                }
                if (vacuums.isNotEmpty()) {
                    item { SectionHeader(DeviceKind.VACUUM.plural) }
                    items(vacuums, key = { it.id }) { v -> VacuumCard(v, onRemove = { hub.removeVacuum(v) }) }
                }
            }
        }
    }

    when (sheet) {
        Sheet.ALL_COLOUR -> AllColourSheet(hub, bulbs.first()) { sheet = null }
        Sheet.TIMER -> TimerSheet(hub, bulbs) { sheet = null }
        Sheet.THEATRE -> TheatreSheet { sheet = null }
        null -> Unit
    }
}

@Composable
private fun EmptyState(modifier: Modifier, onAdd: () -> Unit) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("No devices yet", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.size(8.dp))
        Text(
            "Add your devices once and the app talks to them directly over your Wi-Fi from then on.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(24.dp))
        Button(onClick = onAdd) { Text("Add devices") }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    )
}

@Composable
private fun NewDevicesBanner(count: Int, onAdd: () -> Unit, onIgnore: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp)) {
            Text(
                if (count == 1) "A new device is on your Wi-Fi" else "$count new devices are on your Wi-Fi",
                style = MaterialTheme.typography.titleMedium,
            )
            Text("Add it to control it from here.", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onIgnore) { Text("Ignore") }
                TextButton(onClick = onAdd) { Text("Add") }
            }
        }
    }
}

// ---- All lights -------------------------------------------------------------------------------

@Composable
private fun AllLightsCard(
    hub: LightsHub,
    bulbs: List<Bulb>,
    favourites: List<Look>,
    onSheet: (Sheet) -> Unit,
    onSaved: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val states = bulbs.map { it.state.collectAsState().value }
    val theatreOn by Theatre.running.collectAsState()
    val now = rememberNow()
    val onCount = states.count { it.on }
    val shownLevel = states.filter { it.on }.map { it.level }.average().takeIf { !it.isNaN() }?.toFloat() ?: 500f
    val timerEnd = states.filter { it.on }.maxOfOrNull { it.countdownEnd } ?: 0L

    var level by remember { mutableFloatStateOf(shownLevel) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(shownLevel) { if (!dragging) level = shownLevel }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("All lights", style = MaterialTheme.typography.titleLarge)
                    val timer = remainingLabel(timerEnd, now)?.let { " · off in $it" }.orEmpty()
                    Text(
                        "$onCount of ${states.size} on$timer",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = onCount > 0, onCheckedChange = hub::allPower)
            }
            Slider(
                value = level,
                onValueChange = { dragging = true; level = it; hub.allLevel(it.toInt()) },
                onValueChangeFinished = { dragging = false },
                valueRange = 10f..1000f,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(favourites) { look -> LookChip(look, onClick = { hub.applyLook(look) }, onLongClick = { hub.removeFavourite(look) }) }
                items(Look.builtIn) { look -> LookChip(look, onClick = { hub.applyLook(look) }, onLongClick = null) }
                item {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
                            .clickable { onSaved(hub.saveFavourite()) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ic_add), null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save current", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val pad = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                FilledTonalButton(onClick = { onSheet(Sheet.ALL_COLOUR) }, modifier = Modifier.weight(1f), contentPadding = pad) { OneLine("Colours") }
                FilledTonalButton(onClick = { onSheet(Sheet.TIMER) }, modifier = Modifier.weight(1f), contentPadding = pad) { OneLine("Timer") }
                if (theatreOn) {
                    Button(onClick = { TheatreService.stop(context) }, modifier = Modifier.weight(1f), contentPadding = pad) { OneLine("Stop") }
                } else {
                    OutlinedButton(onClick = { onSheet(Sheet.THEATRE) }, modifier = Modifier.weight(1f), contentPadding = pad) { OneLine("Theatre") }
                }
            }
            if (theatreOn) {
                val sound by Theatre.level.collectAsState()
                val active by Theatre.activeProfile.collectAsState()
                LinearProgressIndicator(progress = { sound }, modifier = Modifier.fillMaxWidth())
                active?.let {
                    val auto = if (Theatre.profile == Profile.AUTO) "Auto · sounds like " else ""
                    Text("$auto${it.label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val blocked by Theatre.blocked.collectAsState()
                if (blocked) {
                    Text(
                        "The app playing music doesn't share its sound. Stop and switch Theatre to Microphone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

/** Button label that stays on one line instead of breaking mid-word on large font sizes. */
@Composable
private fun OneLine(text: String) = Text(text, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)

@Composable
private fun LookChip(look: Look, onClick: () -> Unit, onLongClick: (() -> Unit)?) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(16.dp).clip(CircleShape).background(look.swatch()))
        Spacer(Modifier.width(8.dp))
        Text(look.name, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun AllColourSheet(hub: LightsHub, reference: Bulb, onDismiss: () -> Unit) {
    val st by reference.state.collectAsState()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            Text("All lights", style = MaterialTheme.typography.titleLarge)
            LightEditor(st, onWhite = hub::allWhite, onColour = hub::allColour)
        }
    }
}

@Composable
private fun TimerSheet(hub: LightsHub, bulbs: List<Bulb>, onDismiss: () -> Unit) {
    val states = bulbs.map { it.state.collectAsState().value }
    val running = states.any { it.on && it.countdownEnd > System.currentTimeMillis() }
    var custom by remember { mutableFloatStateOf(45f) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Turn everything off in…", style = MaterialTheme.typography.titleLarge)
            Text(
                "The timer runs inside each bulb, so it works even if your phone leaves or switches off.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                countdownPresets.forEach { m ->
                    FilledTonalButton(onClick = { hub.allCountdown(m * 60); onDismiss() }) { Text(minutesLabel(m)) }
                }
            }
            Text("Or pick: ${minutesLabel(custom.toInt())}", style = MaterialTheme.typography.labelLarge)
            Slider(value = custom, onValueChange = { custom = (it / 5).toInt() * 5f }, valueRange = 5f..240f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { hub.allCountdown(custom.toInt() * 60); onDismiss() }) { Text("Start") }
                if (running) OutlinedButton(onClick = { hub.allCountdown(0); onDismiss() }) { Text("Cancel timer") }
            }
        }
    }
}

// ---- One light --------------------------------------------------------------------------------

@Composable
private fun BulbCard(bulb: Bulb) {
    val st by bulb.state.collectAsState()
    val now = rememberNow()
    var expanded by rememberSaveable(bulb.id) { mutableStateOf(false) }
    var level by remember(bulb.id) { mutableFloatStateOf(st.level.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(st.level) { if (!dragging) level = st.level.toFloat() }

    Card(onClick = { expanded = !expanded }) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(28.dp).clip(CircleShape)
                        .background(if (st.on && st.online != false) st.swatch() else Color(0xFF3A3D45)),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(bulb.config.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(statusText(st, now), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = st.on, onCheckedChange = bulb::power)
            }
            Slider(
                value = level,
                onValueChange = { dragging = true; level = it; bulb.level(it.toInt()) },
                onValueChangeFinished = { dragging = false },
                valueRange = 10f..1000f,
            )
            AnimatedVisibility(expanded) {
                Column {
                    LightEditor(st, onWhite = { bulb.white(it) }, onColour = { h, s -> bulb.colour(h, s) })
                    Text(
                        if (st.on) "Turn off in" else "Turn on in",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(countdownPresets) { m ->
                            FilterChip(selected = false, onClick = { bulb.countdown(m * 60) }, label = { Text(minutesLabel(m)) })
                        }
                        if (st.countdownEnd > now) {
                            item { FilterChip(selected = true, onClick = { bulb.countdown(0) }, label = { Text("Cancel") }) }
                        }
                    }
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

// ---- Theatre mode -----------------------------------------------------------------------------

@Composable
private fun TheatreSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var profile by remember { mutableStateOf(Theatre.profile) }
    var sensitivity by remember { mutableFloatStateOf(Theatre.sensitivity) }
    var compat by remember { mutableStateOf(Theatre.compat) }
    var hue by remember { mutableIntStateOf(Theatre.hue) }
    var source by remember { mutableStateOf(if (TheatreService.phoneAudioSupported) Theatre.source else SoundSource.MIC) }
    var problem by remember { mutableStateOf<String?>(null) }

    // Step 2: Android's own "share audio" consent. Asked every time, and only lasts this session.
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            TheatreService.startPhoneAudio(context, data)
            onDismiss()
        } else {
            problem = "Theatre mode needs you to allow sharing the phone's audio."
        }
    }
    // Step 1: the audio permission. Android files phone-audio capture under it too.
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        when {
            result[Manifest.permission.RECORD_AUDIO] != true -> problem =
                if (source == SoundSource.PHONE) {
                    "Android lists this as the \"microphone\" permission even though only the phone's own " +
                        "audio is used. You can allow it in the app's settings."
                } else {
                    "Theatre mode needs the microphone for this. You can allow it in the app's settings."
                }
            source == SoundSource.PHONE -> consent.launch(TheatreService.consentIntent(context))
            else -> {
                TheatreService.startMic(context)
                onDismiss()
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Theatre mode", style = MaterialTheme.typography.titleLarge)
            Text(
                "Your lights follow the sound. Only loudness and beats are read: nothing is recorded or sent anywhere.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("Listen to", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoundSource.entries.forEach { s ->
                    FilterChip(
                        selected = source == s,
                        enabled = s == SoundSource.MIC || TheatreService.phoneAudioSupported,
                        onClick = { source = s; problem = null; Theatre.setSource(context, s) },
                        label = { Text(s.label) },
                    )
                }
            }
            Text(
                if (source == SoundSource.PHONE) {
                    "Music, films and games playing on this phone. The microphone stays off, so conversations " +
                        "and room noise can't affect it. Android shows this as screen sharing, but only the sound " +
                        "is used. Some apps, like Spotify, block sharing their audio: use the microphone for those."
                } else {
                    "Whatever plays in the room, from any app or speaker. Voices and background noise can " +
                        "also move the lights."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("Style", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Profile.entries) { p ->
                    FilterChip(
                        selected = profile == p,
                        onClick = { profile = p; Theatre.profile = p },
                        label = { Text(p.label) },
                    )
                }
            }
            Text(profile.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (profile == Profile.SINGLE) {
                Text("Colour", style = MaterialTheme.typography.labelLarge)
                ColourDots(selectedHue = hue, fullSaturation = true) { h, _ -> hue = h; Theatre.hue = h }
            }

            Text("Sensitivity", style = MaterialTheme.typography.labelLarge)
            Slider(value = sensitivity, onValueChange = { sensitivity = it; Theatre.sensitivity = it })

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Compatibility mode")
                    Text(
                        "Turn on if the lights don't react",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = compat, onCheckedChange = { compat = it; Theatre.compat = it })
            }

            problem?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = {
                    val needed = buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    permissions.launch(needed.toTypedArray())
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Start") }
        }
    }
}
