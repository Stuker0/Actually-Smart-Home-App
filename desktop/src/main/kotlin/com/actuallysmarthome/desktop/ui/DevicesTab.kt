package com.actuallysmarthome.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.actuallysmarthome.lights.core.LightsHub
import com.actuallysmarthome.lights.tuya.TuyaCloud
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import kotlinx.coroutines.launch

/**
 * Adding devices, grouped by where they come from. Smart Life (Tuya) devices encrypt their local
 * traffic with a key that only Tuya's servers hand out, so that part fetches the keys once from
 * your developer project; TVs pair directly.
 */
@Composable
fun DevicesTab(hub: LightsHub) {
    val scope = rememberCoroutineScope()
    val newDevices by hub.newDevices.collectAsState()
    val saved = remember { hub.savedCloudLogin() }
    var accessId by remember { mutableStateOf(saved.first) }
    var secret by remember { mutableStateOf(saved.second) }
    var region by remember { mutableStateOf(saved.third.ifEmpty { "us" }) }
    var keepLogin by remember { mutableStateOf(saved.first.isNotEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun import() {
        val dialog = FileDialog(null as Frame?, "Import devices.json", FileDialog.LOAD).apply {
            file = "*.json"
            isVisible = true
        }
        val name = dialog.file ?: return
        val text = runCatching { File(dialog.directory, name).readText() }.getOrNull()
        val count = text?.let(hub::importDevices) ?: 0
        message = if (count > 0) "Imported $count device(s). Their keys are now stored encrypted by the app; you can delete that file."
        else "No devices with keys found in that file"
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Section("Smart Life / Tuya")
        Panel {
            if (newDevices.isNotEmpty()) Label("${newDevices.size} device(s) on your network need a key.", color = Ui.accent, size = 12.sp)
            Hint(
                "For lights paired with the Smart Life app. Pair new ones there as usual, then fetch their keys here " +
                    "with the Access ID and Secret from your project on iot.tuya.com (Overview tab). They are sent " +
                    "only to Tuya, for this one request; after that the lights are controlled directly.",
            )
            LabeledField("Access ID") { Field(accessId, { accessId = it }, "Access ID", Modifier.fillMaxWidth()) }
            LabeledField("Secret") { Field(secret, { secret = it }, "Access Secret", Modifier.fillMaxWidth(), secret = true) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Data centre", Modifier.width(78.dp), color = Ui.muted, size = 12.sp)
                Picker(TuyaCloud.regions[region] ?: region, TuyaCloud.regions.entries.toList(), { it.value }, { region = it.key })
            }
            ToggleRow("Remember on this PC", keepLogin, { keepLogin = it }, hint = "Stored encrypted with your Windows account.")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FlatButton(
                    if (busy) "Fetching…" else "Get my devices",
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
                    primary = true,
                )
                if (busy) CircularProgressIndicator(Modifier.size(14.dp), color = Ui.muted, strokeWidth = 1.5.dp)
                Spacer(Modifier.weight(1f))
                FlatButton("Import devices.json…", ::import)
            }
            message?.let { Label(it, size = 12.sp, maxLines = 3) }
        }

        Section("TVs")
        AddTvSection(hub)
        Spacer(Modifier.size(4.dp))
    }
}

@Composable
private fun LabeledField(name: String, field: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(name, Modifier.width(78.dp), color = Ui.muted, size = 12.sp)
        Column(Modifier.weight(1f)) { field() }
    }
}
