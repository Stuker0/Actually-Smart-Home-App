package com.actuallysmarthome.lights.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.actuallysmarthome.lights.core.DeviceConfig
import com.actuallysmarthome.lights.core.LightsHub
import com.actuallysmarthome.lights.ir.RoombaIr

/** A robot vacuum controlled by infrared: point the phone at it and press. */
@Composable
fun VacuumCard(vacuum: DeviceConfig, onRemove: () -> Unit) {
    val context = LocalContext.current
    var expanded by rememberSaveable(vacuum.id) { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    @Composable
    fun RowScope.Press(command: RoombaIr.Command, primary: Boolean = false) {
        val pad = PaddingValues(horizontal = 4.dp, vertical = 10.dp)
        val label: @Composable RowScope.() -> Unit = { Text(command.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
        if (primary) {
            Button(onClick = { RoombaIr.send(context, command) }, modifier = Modifier.weight(1f), contentPadding = pad, content = label)
        } else {
            FilledTonalButton(onClick = { RoombaIr.send(context, command) }, modifier = Modifier.weight(1f), contentPadding = pad, content = label)
        }
    }

    Card(onClick = { expanded = !expanded }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                Text(vacuum.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "Infrared · point the top of the phone at the robot",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Press(RoombaIr.Command.CLEAN, primary = true)
                Press(RoombaIr.Command.PAUSE)
                Press(RoombaIr.Command.DOCK)
            }
            if (expanded) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Press(RoombaIr.Command.SPOT)
                    Press(RoombaIr.Command.POWER)
                }
                Text("Steer (each press is a short nudge)", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(Modifier.weight(1f)); Press(RoombaIr.Command.FORWARD); Spacer(Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Press(RoombaIr.Command.LEFT); Spacer(Modifier.weight(1f)); Press(RoombaIr.Command.RIGHT)
                }
                TextButton(onClick = { confirmRemove = true }, modifier = Modifier.align(Alignment.End)) { Text("Remove") }
            }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${vacuum.name}?") },
            confirmButton = { TextButton(onClick = { confirmRemove = false; onRemove() }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

/** The robot-vacuum part of Add devices. Shown only on phones with an infrared blaster. */
@Composable
fun AddVacuumSection(hub: LightsHub) {
    val context = LocalContext.current
    if (!RoombaIr.available(context)) return
    var name by remember { mutableStateOf("") }
    var added by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Robot vacuums", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            "For Roombas without Wi-Fi (like the 600 series). This phone's infrared blaster works as their remote: " +
                "nothing to pair, nothing online. Point the phone at the robot, a few metres away at most.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(40) },
            label = { Text("Name, e.g. Roomba 621") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { RoombaIr.send(context, RoombaIr.Command.CLEAN) },
                modifier = Modifier.weight(1f),
            ) { Text("Test: Clean") }
            Button(
                onClick = {
                    val n = name.trim().ifEmpty { "Roomba" }
                    hub.addVacuum(n)
                    added = n
                    name = ""
                },
                modifier = Modifier.weight(1f),
            ) { Text("Add") }
        }
        added?.let { Text("Added $it. It's on the Home screen.", style = MaterialTheme.typography.bodySmall) }
    }
}
