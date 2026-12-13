package com.actuallysmarthome.lights.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Categories of device the home screen groups by. Each one gets its own section and controls;
 * only lights are supported so far.
 */
enum class DeviceKind(val single: String, val plural: String) {
    LIGHT("Light", "Lights"),
    PLUG("Plug", "Plugs & switches"),
    TV("TV", "TVs"),
    VACUUM("Robot vacuum", "Robot vacuums"),
    OTHER("Device", "Other devices"),
    ;

    companion object {
        fun from(name: String?): DeviceKind = entries.firstOrNull { it.name == name } ?: LIGHT
    }
}

/**
 * One saved device. [driver] says how the app talks to it ("tuya" for Smart Life devices over
 * the local network); new kinds of device add their own driver rather than a new storage format.
 */
data class DeviceConfig(
    val id: String,
    val name: String,
    val key: String,
    val ip: String,
    val version: String,
    val kind: DeviceKind = DeviceKind.LIGHT,
    val driver: String = "tuya",
    /** Network card address, for waking devices that switch their network off (TVs). */
    val mac: String = "",
)

/** Keeps the device list (including local keys) in the app's private storage. */
object DeviceStore {
    private const val FILE = "devices.json"

    fun load(): List<DeviceConfig> =
        runCatching { parse(Env.platform.readFile(FILE) ?: "[]") }.getOrDefault(emptyList())

    fun save(devices: List<DeviceConfig>) {
        val array = JSONArray()
        devices.forEach {
            array.put(
                JSONObject().put("id", it.id).put("name", it.name).put("key", it.key)
                    .put("ip", it.ip).put("version", it.version)
                    .put("kind", it.kind.name).put("driver", it.driver).put("mac", it.mac),
            )
        }
        Env.platform.writeFile(FILE, array.toString())
    }

    /** Accepts tinytuya's devices.json (a list of objects with id, key, name, ip, version). */
    fun parse(text: String): List<DeviceConfig> {
        val trimmed = text.trim()
        val array = if (trimmed.startsWith("{")) JSONObject(trimmed).optJSONArray("devices") ?: JSONArray() else JSONArray(trimmed)
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id")
            val key = o.optString("key")
            val driver = o.optString("driver").ifBlank { "tuya" }
            // Tuya devices can't be reached without their 16-character local key; others pair differently.
            if (id.isEmpty() || (driver == "tuya" && key.length != 16)) return@mapNotNull null
            DeviceConfig(
                id = id,
                name = o.optString("name").ifBlank { id },
                key = key,
                ip = o.optString("ip"),
                version = o.optString("version").ifBlank { "3.3" },
                kind = DeviceKind.from(o.optString("kind").ifBlank { null }),
                driver = driver,
                mac = o.optString("mac"),
            )
        }
    }
}
