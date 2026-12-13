package com.actuallysmarthome.lights.core

import com.actuallysmarthome.lights.tuya.TuyaConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * One light. The UI changes [state] immediately (optimistic) and the change is queued;
 * a worker sends only the newest values, so dragging a slider never builds up a backlog.
 */
class Bulb(config: DeviceConfig, private val scope: CoroutineScope) {
    @Volatile var config = config
        private set
    val id: String get() = config.id

    private val _state = MutableStateFlow(LightState())
    val state: StateFlow<LightState> = _state.asStateFlow()

    private val pending = LinkedHashMap<String, Any>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var lastLocalChange = 0L

    @Volatile private var connection = newConnection(config)
    private var heartbeat: Job? = null
    private val worker = scope.launch(Dispatchers.IO) {
        for (signal in wake) flush()
    }

    private fun newConnection(c: DeviceConfig) = TuyaConnection(
        deviceId = c.id,
        localKey = c.key,
        host = c.ip,
        version = c.version,
        onDps = { applyDps(it, fromDevice = true) },
        onOnline = { online -> _state.update { it.copy(online = online) } },
    )

    // ---- connection lifecycle ----------------------------------------------------------

    fun connect() {
        scope.launch(Dispatchers.IO) {
            try {
                connection.open()
                connection.query()
            } catch (_: Exception) {
                _state.update { it.copy(online = false) }
            }
            startHeartbeat()
        }
    }

    @Synchronized
    fun disconnect() {
        heartbeat?.cancel()
        heartbeat = null
        connection.close()
    }

    fun close() {
        worker.cancel()
        disconnect()
    }

    /** Follows a light to a new IP address, or a newly learned protocol version or key. */
    @Synchronized
    fun updateConfig(newConfig: DeviceConfig) {
        val old = config
        config = newConfig
        if (old.version != newConfig.version || old.key != newConfig.key) {
            connection.close()
            connection = newConnection(newConfig)
        } else {
            connection.host = newConfig.ip
        }
    }

    @Synchronized
    private fun startHeartbeat() {
        if (heartbeat?.isActive == true) return
        heartbeat = scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(HEARTBEAT_MS)
                try {
                    if (connection.isOpen) {
                        connection.heartbeat()
                    } else {
                        connection.open() // quietly retry lights that were unreachable
                        connection.query()
                    }
                } catch (_: Exception) {
                    _state.update { it.copy(online = false) }
                }
            }
        }
    }

    // ---- commands -------------------------------------------------------------------------

    fun power(on: Boolean) = send(mapOf("20" to on)) { it.copy(on = on, countdownEnd = 0L) }

    /** Brightness in whichever mode the light is in. Turns it on if needed. */
    fun level(value: Int) {
        val v = value.coerceIn(10, 1000)
        val st = state.value
        if (st.colour) {
            send(withPower(st, "24" to hsvHex(st.h, st.s, v))) { it.copy(on = true, v = v) }
        } else {
            send(withPower(st, "22" to v)) { it.copy(on = true, bright = v) }
        }
    }

    fun white(temp: Int, bright: Int = state.value.bright) {
        val st = state.value
        val dps = withPower(st, "22" to bright.coerceIn(10, 1000), "23" to temp.coerceIn(0, 1000))
        if (st.colour) dps["21"] = "white"
        send(dps) { it.copy(on = true, colour = false, temp = temp, bright = bright) }
    }

    fun colour(h: Int, s: Int, v: Int = state.value.v) {
        val st = state.value
        val dps = withPower(st, "24" to hsvHex(h, s, v))
        if (!st.colour) dps["21"] = "colour"
        send(dps) { it.copy(on = true, colour = true, h = h, s = s, v = v) }
    }

    fun applyLook(look: Look) = if (look.colour) colour(look.h, look.s, look.v) else white(look.temp, look.bright)

    /**
     * Uses the bulb's own countdown timer: after [seconds] it switches itself the other way
     * (off if it is on, on if it is off). Runs inside the bulb, so the phone can go away.
     * 0 cancels it.
     */
    fun countdown(seconds: Int) {
        val s = seconds.coerceIn(0, 86_400)
        val end = if (s > 0) System.currentTimeMillis() + s * 1000L else 0L
        send(mapOf("26" to s)) { it.copy(countdownEnd = end) }
    }

    /** Puts the light back exactly as it was (used when theatre mode ends). */
    fun restore(st: LightState) {
        synchronized(pending) { pending.remove("28") }
        send(
            mapOf(
                "21" to if (st.colour) "colour" else "white",
                "22" to st.bright,
                "23" to st.temp,
                "24" to hsvHex(st.h, st.s, st.v),
                "20" to st.on,
            ),
        ) { st.copy(online = it.online) }
    }

    /**
     * Fast colour for theatre mode. By default uses the bulb's live-control data point (28),
     * which the bulb shows instantly without saving it; [smooth] lets the bulb glide to it.
     * [compat] falls back to colour_data (24) for bulbs that ignore 28.
     */
    fun live(h: Int, s: Int, v: Int, smooth: Boolean, compat: Boolean) {
        val dps = if (compat) {
            mapOf("24" to hsvHex(h, s, v))
        } else {
            mapOf("28" to (if (smooth) "1" else "0") + hsvHex(h, s, v) + "00000000")
        }
        lastLocalChange = uptimeMillis()
        enqueue(dps)
    }

    /**
     * For schedules: sends [dps] straight away, retrying until [timeoutMs] runs out.
     * Returns whether it reached the bulb.
     */
    suspend fun sendNow(dps: Map<String, Any>, timeoutMs: Long): Boolean {
        val deadline = uptimeMillis() + timeoutMs
        val json = toJson(dps)
        while (true) {
            try {
                val c = connection
                c.open()
                c.setDps(json)
                applyDps(json, fromDevice = false)
                return true
            } catch (_: Exception) {
                connection.close()
            }
            if (uptimeMillis() + RETRY_MS > deadline) return false
            delay(RETRY_MS)
        }
    }

    private fun withPower(st: LightState, vararg dps: Pair<String, Any>): MutableMap<String, Any> =
        linkedMapOf(*dps).also { if (!st.on) it["20"] = true }

    private fun send(dps: Map<String, Any>, optimistic: (LightState) -> LightState) {
        lastLocalChange = uptimeMillis()
        _state.update(optimistic)
        enqueue(dps)
    }

    private fun enqueue(dps: Map<String, Any>) {
        synchronized(pending) { pending.putAll(dps) }
        wake.trySend(Unit)
    }

    private suspend fun flush() {
        val batch = synchronized(pending) {
            if (pending.isEmpty()) return
            LinkedHashMap(pending).also { pending.clear() }
        }
        val json = toJson(batch)
        for (attempt in 0..1) {
            try {
                val c = connection
                c.open()
                c.setDps(json)
                break
            } catch (_: Exception) {
                connection.close()
                if (attempt == 1) _state.update { it.copy(online = false) }
            }
        }
        delay(MIN_GAP_MS) // gives the bulb room to breathe; newer values keep merging meanwhile
    }

    private fun toJson(dps: Map<String, Any>) = JSONObject().apply { dps.forEach { (k, v) -> put(k, v) } }

    // ---- incoming status ------------------------------------------------------------------

    private fun applyDps(dps: JSONObject, fromDevice: Boolean) {
        // Ignore echoes for a moment after a local change so sliders don't jump back.
        if (fromDevice && uptimeMillis() - lastLocalChange < ECHO_GUARD_MS) {
            _state.update { it.copy(online = true) }
            return
        }
        _state.update { old ->
            var st = if (fromDevice) old.copy(online = true) else old
            if (dps.has("20")) st = st.copy(on = dps.optBoolean("20"))
            if (dps.has("21")) st = st.copy(colour = dps.optString("21") == "colour")
            if (dps.has("22")) st = st.copy(bright = dps.optInt("22", st.bright))
            if (dps.has("23")) st = st.copy(temp = dps.optInt("23", st.temp))
            if (dps.has("26")) {
                val left = dps.optInt("26", 0)
                st = st.copy(countdownEnd = if (left > 0) System.currentTimeMillis() + left * 1000L else 0L)
            }
            val hex = dps.optString("24")
            if (hex.length == 12) {
                runCatching {
                    st = st.copy(
                        h = hex.substring(0, 4).toInt(16),
                        s = hex.substring(4, 8).toInt(16),
                        v = hex.substring(8, 12).toInt(16),
                    )
                }
            }
            st
        }
    }

    companion object {
        private const val MIN_GAP_MS = 40L
        private const val HEARTBEAT_MS = 10_000L
        private const val ECHO_GUARD_MS = 1500L
        private const val RETRY_MS = 1000L

        /** The data points that make a light look like [look] (and switch it on). */
        fun lookDps(look: Look): Map<String, Any> =
            if (look.colour) {
                mapOf("20" to true, "21" to "colour", "24" to hsvHex(look.h, look.s, look.v))
            } else {
                mapOf("20" to true, "21" to "white", "22" to look.bright.coerceIn(10, 1000), "23" to look.temp.coerceIn(0, 1000))
            }
    }
}
