package com.actuallysmarthome.lights.core

import com.actuallysmarthome.lights.tuya.Discovery
import com.actuallysmarthome.lights.tuya.TuyaCloud
import com.actuallysmarthome.lights.tv.Tv
import com.actuallysmarthome.lights.tv.TvBrand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** Owns every light, the saved atmospheres and network discovery. One instance per app. */
class LightsHub {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Set by the app so the hub keeps lights connected while theatre mode runs. */
    @Volatile var theatreRunning: () -> Boolean = { false }

    private val saved = DeviceStore.load()
    /** Saved devices of kinds this version can't control yet: kept as they are so nothing is lost. */
    private val otherDevices = saved.filter { it.kind !in setOf(DeviceKind.LIGHT, DeviceKind.TV, DeviceKind.VACUUM) }
    private val _bulbs = MutableStateFlow(saved.filter { it.kind == DeviceKind.LIGHT }.map { Bulb(it, scope) })
    val bulbs: StateFlow<List<Bulb>> = _bulbs.asStateFlow()

    private val _tvs = MutableStateFlow(saved.filter { it.kind == DeviceKind.TV }.map { Tv(it) { persist() } })
    val tvs: StateFlow<List<Tv>> = _tvs.asStateFlow()

    /** Robot vacuums driven by infrared: just a name each, there is no connection to keep. */
    private val _vacuums = MutableStateFlow(saved.filter { it.kind == DeviceKind.VACUUM })
    val vacuums: StateFlow<List<DeviceConfig>> = _vacuums.asStateFlow()

    private val prefs = Env.platform.settings("lights")
    private val _favourites = MutableStateFlow(loadFavourites())
    val favourites: StateFlow<List<Look>> = _favourites.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    /** Tuya devices heard on the network that the app has no key for (and that weren't dismissed). */
    private val _newDevices = MutableStateFlow<List<Discovery.Found>>(emptyList())
    val newDevices: StateFlow<List<Discovery.Found>> = _newDevices.asStateFlow()
    private val lastSeen = java.util.concurrent.ConcurrentHashMap<String, Discovery.Found>()

    @Volatile private var foreground = false

    // ---- lifecycle --------------------------------------------------------------------

    fun onForeground() {
        foreground = true
        bulbs.value.forEach { it.connect() }
        tvs.value.forEach { it.connect() }
        rescan()
    }

    fun onBackground() {
        foreground = false
        if (!theatreRunning()) bulbs.value.forEach { it.disconnect() }
        tvs.value.forEach { it.disconnect() }
    }

    // ---- TVs ---------------------------------------------------------------------------

    /**
     * Saves a freshly paired TV. A TV of the same brand and name replaces the old entry, so
     * re-adding one after its address changed simply updates it.
     */
    fun addTv(brand: TvBrand, name: String, ip: String, key: String = "", mac: String = "", port: String = "") {
        val existing = tvs.value.firstOrNull { it.brand == brand && (it.config.name == name || it.config.ip == ip) }
        val config = DeviceConfig(
            id = existing?.id ?: "tv-${java.util.UUID.randomUUID()}",
            name = name, key = key, ip = ip, version = port,
            kind = DeviceKind.TV, driver = brand.driver,
            mac = mac.ifEmpty { existing?.config?.mac.orEmpty() },
        )
        existing?.disconnect()
        val tv = Tv(config) { persist() }
        _tvs.value = tvs.value.filter { it.id != config.id } + tv
        persist()
        tv.connect()
    }

    fun removeTv(tv: Tv) {
        tv.disconnect()
        _tvs.value = tvs.value - tv
        persist()
    }

    // ---- robot vacuums -------------------------------------------------------------------

    fun addVacuum(name: String) {
        val config = DeviceConfig(
            id = "vac-${java.util.UUID.randomUUID()}", name = name, key = "", ip = "", version = "",
            kind = DeviceKind.VACUUM, driver = "roomba-ir",
        )
        _vacuums.value = vacuums.value + config
        persist()
    }

    fun removeVacuum(config: DeviceConfig) {
        _vacuums.value = vacuums.value - config
        persist()
    }

    @Synchronized
    private fun persist() {
        DeviceStore.save(bulbs.value.map { it.config } + tvs.value.map { it.config } + vacuums.value + otherDevices,
        )
    }

    fun onTheatreStopped() {
        if (!foreground) {
            scope.launch {
                delay(1500) // let the restore commands go out first
                if (!foreground) bulbs.value.forEach { it.disconnect() }
            }
        }
    }

    fun bulb(id: String): Bulb? = bulbs.value.firstOrNull { it.id == id }

    /** After a schedule ran in the background, let go of the lights again. */
    fun releaseIfBackground() {
        if (!foreground && !theatreRunning()) bulbs.value.forEach { it.disconnect() }
    }

    // ---- adding lights ------------------------------------------------------------------

    /** Imports tinytuya's devices.json. Returns how many lights were found. */
    fun importDevices(text: String): Int {
        val configs = runCatching { DeviceStore.parse(text) }.getOrDefault(emptyList())
        if (configs.isEmpty()) return 0
        merge(configs)
        return configs.size
    }

    data class CloudResult(val added: Int, val updated: Int, val skipped: Int)

    /**
     * Fetches local keys from the Tuya developer project and adds every light it finds.
     * The credentials are used for this one request and kept only if [remember] is set.
     */
    suspend fun addFromCloud(accessId: String, secret: String, region: String, remember: Boolean): CloudResult =
        withContext(Dispatchers.IO) {
            val devices = TuyaCloud.fetchDevices(accessId.trim(), secret.trim(), region)
            if (remember) {
                prefs.edit(mapOf("cloud_id" to accessId.trim(), "cloud_secret" to secret.trim(), "cloud_region" to region))
            } else {
                prefs.edit(mapOf("cloud_id" to null, "cloud_secret" to null, "cloud_region" to region))
            }
            val lights = devices.filter { it.category in LIGHT_CATEGORIES }
            val known = bulbs.value.associateBy { it.id }
            val configs = lights.map { d ->
                val seen = lastSeen[d.id]
                val old = known[d.id]?.config
                DeviceConfig(
                    id = d.id,
                    name = d.name,
                    key = d.key,
                    ip = seen?.ip?.takeIf { it.isNotEmpty() } ?: old?.ip.orEmpty(),
                    version = seen?.version?.takeIf { it.isNotEmpty() } ?: old?.version.orEmpty(),
                )
            }
            val added = configs.count { it.id !in known }
            merge(configs)
            CloudResult(added = added, updated = configs.size - added, skipped = devices.size - lights.size)
        }

    fun savedCloudLogin(): Triple<String, String, String> = Triple(
        prefs.get("cloud_id").orEmpty(),
        prefs.get("cloud_secret").orEmpty(),
        prefs.get("cloud_region") ?: "us",
    )

    fun dismissNewDevices() {
        val ignored = ignoredIds() + _newDevices.value.map { it.id }
        prefs.putSet("ignored", ignored)
        _newDevices.value = emptyList()
    }

    private fun ignoredIds(): Set<String> = prefs.getSet("ignored")

    /** Adds new lights and updates known ones (keeps names you might rely on, refreshes keys). */
    @Synchronized
    private fun merge(configs: List<DeviceConfig>) {
        val current = _bulbs.value.toMutableList()
        for (c in configs) {
            val existing = current.firstOrNull { it.id == c.id }
            if (existing == null) {
                current += Bulb(c, scope).also { if (foreground) it.connect() }
            } else {
                existing.updateConfig(
                    c.copy(
                        ip = c.ip.ifEmpty { existing.config.ip },
                        version = c.version.ifEmpty { existing.config.version },
                    ),
                )
                if (foreground) existing.connect()
            }
        }
        _bulbs.value = current
        persist()
        _newDevices.value = _newDevices.value.filter { f -> current.none { it.id == f.id } }
        rescan()
    }

    /** Listens for the lights' broadcasts: follows IP changes and notices lights the app doesn't know. */
    fun rescan() {
        if (_scanning.value) return
        _scanning.value = true
        scope.launch(Dispatchers.IO) {
            try {
                val wanted = bulbs.value.map { it.id }.toSet()
                // Listen a little longer than needed so unknown devices get a chance to be heard.
                val started = System.currentTimeMillis()
                val found = Discovery.scan(8000) {
                    it.keys.containsAll(wanted) && System.currentTimeMillis() - started > 4000
                }
                lastSeen.putAll(found)
                var changed = false
                bulbs.value.forEach { bulb ->
                    val f = found[bulb.id] ?: return@forEach
                    val c = bulb.config
                    val ip = f.ip.ifEmpty { c.ip }
                    val version = f.version.ifEmpty { c.version }
                    if (ip != c.ip || version != c.version) {
                        bulb.disconnect()
                        bulb.updateConfig(c.copy(ip = ip, version = version))
                        if (foreground) bulb.connect()
                        changed = true
                    }
                }
                if (changed) persist()
                val ignored = ignoredIds()
                _newDevices.value = found.values.filter { f -> f.id !in wanted && f.id !in ignored }
            } finally {
                _scanning.value = false
            }
        }
    }

    // ---- group control -------------------------------------------------------------------

    fun allPower(on: Boolean) = bulbs.value.forEach { it.power(on) }

    fun allLevel(level: Int) = bulbs.value.forEach { it.level(level) }

    /** Same colour everywhere, keeping each light's own brightness. */
    fun allColour(h: Int, s: Int) = bulbs.value.forEach { b ->
        b.colour(h, s, b.state.value.level.coerceAtLeast(100))
    }

    fun allWhite(temp: Int) = bulbs.value.forEach { b -> b.white(temp, b.state.value.level) }

    fun applyLook(look: Look) = bulbs.value.forEach { it.applyLook(look) }

    /** "Turn off in X" for every light that is on (0 cancels). */
    fun allCountdown(seconds: Int) = bulbs.value.forEach { b ->
        if (b.state.value.on || seconds == 0) b.countdown(seconds)
    }

    fun live(h: Int, s: Int, v: Int, smooth: Boolean, compat: Boolean) =
        bulbs.value.forEach { it.live(h, s, v, smooth, compat) }

    // ---- saved atmospheres ----------------------------------------------------------------

    /** Saves what the first light that is on looks like right now. False if all are off. */
    fun saveFavourite(): Boolean {
        val source = bulbs.value.map { it.state.value }.firstOrNull { it.on } ?: return false
        val name = "Mine ${_favourites.value.size + 1}"
        _favourites.value = listOf(Look.of(source, name)) + _favourites.value
        storeFavourites()
        return true
    }

    fun removeFavourite(look: Look) {
        _favourites.value = _favourites.value - look
        storeFavourites()
    }

    /** Built-in and saved atmospheres, by name (used by schedules). */
    fun look(name: String): Look? = (_favourites.value + Look.builtIn).firstOrNull { it.name == name }

    private fun loadFavourites(): List<Look> = runCatching {
        val array = JSONArray(prefs.get("favourites") ?: "[]")
        (0 until array.length()).map { Look.fromJson(array.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun storeFavourites() {
        val array = JSONArray()
        _favourites.value.forEach { array.put(it.toJson()) }
        prefs.put("favourites", array.toString())
    }

    private companion object {
        /** Tuya product categories that are lights: bulbs, strips, ceiling, ambient, string lights. */
        val LIGHT_CATEGORIES = setOf("dj", "dd", "xdd", "fwd", "dc", "tyndj", "gyd", "sxd")
    }
}
