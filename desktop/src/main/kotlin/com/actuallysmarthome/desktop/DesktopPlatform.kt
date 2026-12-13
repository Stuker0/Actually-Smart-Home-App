package com.actuallysmarthome.desktop

import com.actuallysmarthome.lights.core.Platform
import com.actuallysmarthome.lights.core.Settings
import com.actuallysmarthome.lights.tv.TvDiscovery
import com.sun.jna.platform.win32.Crypt32Util
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * The PC side of the shared logic. Everything lives in %APPDATA%\ActuallySmart, and every file is
 * encrypted with Windows DPAPI, so light keys and TV tokens are only readable by your Windows
 * account on this PC.
 */
/** `-Dactuallysmart.profile=dev` keeps a test copy's data (and instance) apart from the real one. */
val devSuffix: String = System.getProperty("actuallysmart.profile")?.let { "-$it" }.orEmpty()

class DesktopPlatform : Platform {
    val folder: File = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "ActuallySmart" + devSuffix).apply { mkdirs() }
    private val cache = ConcurrentHashMap<String, FileSettings>()

    override fun settings(name: String): Settings = cache.getOrPut(name) { FileSettings(this, "settings-$name.json") }

    override fun readFile(name: String): String? {
        val file = File(folder, name)
        if (!file.exists()) return null
        val text = file.readText()
        if (!text.startsWith(MARK)) return text // written before encryption, or by hand
        return runCatching {
            String(Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(text.removePrefix(MARK))), Charsets.UTF_8)
        }.getOrNull()
    }

    @Synchronized
    override fun writeFile(name: String, text: String) {
        val sealed = MARK + Base64.getEncoder().encodeToString(Crypt32Util.cryptProtectData(text.toByteArray(Charsets.UTF_8)))
        val target = File(folder, name)
        val tmp = File(folder, "$name.tmp")
        tmp.writeText(sealed)
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    override fun findAndroidTvs(millis: Long): List<TvDiscovery.Found> = Mdns.findAndroidTvs(millis)

    override fun openCities(): InputStream =
        DesktopPlatform::class.java.getResourceAsStream("/cities.tsv") ?: error("cities.tsv missing")

    private companion object {
        const val MARK = "dpapi:"
    }
}

/** Settings kept as one small JSON object per group, cached in memory. */
private class FileSettings(private val platform: DesktopPlatform, private val file: String) : Settings {
    private val data: JSONObject = runCatching { JSONObject(platform.readFile(file) ?: "{}") }.getOrDefault(JSONObject())

    @Synchronized
    override fun get(key: String): String? = if (data.has(key) && data.get(key) !is JSONArray) data.optString(key) else null

    @Synchronized
    override fun edit(changes: Map<String, String?>) {
        changes.forEach { (k, v) -> if (v == null) data.remove(k) else data.put(k, v) }
        platform.writeFile(file, data.toString())
    }

    @Synchronized
    override fun getSet(key: String): Set<String> =
        data.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty()

    @Synchronized
    override fun putSet(key: String, value: Set<String>) {
        data.put(key, JSONArray(value.toList()))
        platform.writeFile(file, data.toString())
    }
}
