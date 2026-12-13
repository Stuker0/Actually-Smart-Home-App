@file:OptIn(ExperimentalMaterial3Api::class)

package com.actuallysmarthome.lights.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.actuallysmarthome.lights.R
import com.actuallysmarthome.lights.core.LightsHub
import com.actuallysmarthome.lights.tuya.TuyaCloud
import kotlinx.coroutines.launch

/**
 * Adding devices, grouped by where they come from. Smart Life (Tuya) devices encrypt their local
 * traffic with a key that only Tuya's servers hand out, so that section fetches the keys once
 * from your developer project. Other brands (TVs, robot vacuums…) get their own section here.
 */
@Composable
fun AddDevicesScreen(hub: LightsHub, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val newDevices by hub.newDevices.collectAsState()
    val saved = remember { hub.savedCloudLogin() }
    var accessId by remember { mutableStateOf(saved.first) }
    var secret by remember { mutableStateOf(saved.second) }
    var region by remember { mutableStateOf(saved.third.ifEmpty { "us" }) }
    var keepLogin by remember { mutableStateOf(saved.first.isNotEmpty()) }
    var regionMenu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }
        }.getOrNull()
        val count = text?.let(hub::importDevices) ?: 0
        message = if (count > 0) "Imported $count device(s). You can now delete that file from your phone."
        else "No devices with keys found in that file"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add devices") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(horizontal = 20.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (newDevices.isNotEmpty()) {
                Text(
                    "${newDevices.size} device(s) found on your Wi-Fi that need a key.",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text("Smart Life / Tuya", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(
                "For lights paired with the Smart Life app. Pair new ones there as usual, then fetch their keys here. " +
                    "After that the app talks to them directly and never needs Tuya again for them.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Use the Access ID and Access Secret from your project on iot.tuya.com (Overview tab). " +
                    "They are sent only to Tuya, for this one request.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = accessId,
                onValueChange = { accessId = it },
                label = { Text("Access ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = secret,
                onValueChange = { secret = it },
                label = { Text("Access Secret") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Box {
                OutlinedButton(onClick = { regionMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Data centre: ${TuyaCloud.regions[region] ?: region}")
                }
                DropdownMenu(expanded = regionMenu, onDismissRequest = { regionMenu = false }) {
                    TuyaCloud.regions.forEach { (code, name) ->
                        DropdownMenuItem(text = { Text(name) }, onClick = { region = code; regionMenu = false })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = keepLogin, onCheckedChange = { keepLogin = it })
                Text("Remember on this phone for next time", style = MaterialTheme.typography.bodyMedium)
            }
            Button(
                onClick = {
                    busy = true
                    message = null
                    scope.launch {
                        message = try {
                            val r = hub.addFromCloud(accessId, secret, region, keepLogin)
                            buildString {
                                append(
                                    when {
                                        r.added > 0 -> "Added ${r.added} new light(s)."
                                        r.updated > 0 -> "Your ${r.updated} light(s) are up to date."
                                        else -> "No supported devices found in that Tuya project."
                                    },
                                )
                                if (r.added > 0 && r.updated > 0) append(" Updated ${r.updated}.")
                                if (r.skipped > 0) append(" ${r.skipped} other device(s) aren't supported yet.")
                            }
                        } catch (e: Exception) {
                            e.message ?: "Couldn't reach Tuya"
                        }
                        busy = false
                    }
                },
                enabled = !busy && accessId.isNotBlank() && secret.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Get my devices")
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Or import a devices.json file made by the tinytuya wizard on a PC.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { importer.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text("Import devices.json")
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            AddTvSection(hub)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            AddVacuumSection(hub)
            Spacer(Modifier.size(24.dp))
        }
    }
}
