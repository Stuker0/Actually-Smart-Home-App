package com.actuallysmarthome.lights.tv

import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject

/*
 * LG webOS TVs: JSON requests over a WebSocket (port 3001 with TLS on current models, 3000 on older
 * ones). The first time, the TV asks to allow the app and returns a client key that the app reuses.
 * Arrow keys, OK, Back and Home go through a second "pointer" socket the TV hands out on request.
 */

internal class LgRemote(private val tv: Tv) : TvRemote {
    private var socket: WebSocket? = null
    private var pointer: WebSocket? = null
    private val pending = ConcurrentHashMap<String, CompletableFuture<JSONObject>>()
    private val ids = AtomicInteger()
    private var playing = false
    override val isOpen get() = socket?.open == true

    override fun connect() {
        val c = tv.config
        val (ws, key) = Lg.handshake(c.ip, c.key, waitMs = 6000)
        socket = ws
        if (key != c.key) tv.update { it.copy(key = key) }
        Thread(::readLoop, "lg-tv").apply { isDaemon = true }.start()
        if (c.mac.isEmpty()) {
            Thread({
                val info = runCatching { request("ssap://com.webos.service.connectionmanager/getinfo").get(3, TimeUnit.SECONDS) }.getOrNull()
                val mac = info?.optJSONObject("wifiInfo")?.optString("macAddress")?.takeIf { it.isNotBlank() }
                    ?: info?.optJSONObject("wiredInfo")?.optString("macAddress")?.takeIf { it.isNotBlank() }
                if (mac != null) tv.update { it.copy(mac = mac) }
            }, "lg-info").start()
        }
    }

    private fun readLoop() {
        val ws = socket ?: return
        while (true) {
            val text = ws.receive() ?: break
            val message = runCatching { JSONObject(text) }.getOrNull() ?: continue
            pending.remove(message.optString("id"))?.complete(message.optJSONObject("payload") ?: JSONObject())
        }
        pending.values.forEach { it.completeExceptionally(IOException("Connection closed")) }
        pending.clear()
    }

    private fun request(uri: String, payload: JSONObject? = null): CompletableFuture<JSONObject> {
        val ws = socket?.takeIf { it.open } ?: throw IOException("Not connected")
        val id = "req_${ids.incrementAndGet()}"
        val future = CompletableFuture<JSONObject>()
        pending[id] = future
        val message = JSONObject().put("id", id).put("type", "request").put("uri", uri)
        if (payload != null) message.put("payload", payload)
        ws.send(message.toString())
        return future
    }

    /** Arrow keys and the like go through the pointer socket, opened on first use. */
    private fun button(name: String) {
        val open = pointer?.takeIf { it.open } ?: run {
            val path = request("ssap://com.webos.service.networkinput/getPointerInputSocket")
                .get(3, TimeUnit.SECONDS).optString("socketPath")
            if (path.isEmpty()) throw IOException("TV gave no input socket")
            WebSocket.connect(path).also { ws ->
                pointer = ws
                Thread({ while (ws.receive() != null) Unit }, "lg-pointer").apply { isDaemon = true }.start()
            }
        }
        open.send("type:button\nname:$name\n\n")
    }

    override fun press(key: TvKey) {
        when (key) {
            TvKey.POWER -> request("ssap://system/turnOff") // switching on is done by Wake-on-LAN
            TvKey.VOL_UP -> request("ssap://audio/volumeUp")
            TvKey.VOL_DOWN -> request("ssap://audio/volumeDown")
            TvKey.CH_UP -> request("ssap://tv/channelUp")
            TvKey.CH_DOWN -> request("ssap://tv/channelDown")
            TvKey.PLAY_PAUSE -> {
                playing = !playing
                request(if (playing) "ssap://media.controls/play" else "ssap://media.controls/pause")
            }
            TvKey.MUTE -> button("MUTE")
            TvKey.UP -> button("UP")
            TvKey.DOWN -> button("DOWN")
            TvKey.LEFT -> button("LEFT")
            TvKey.RIGHT -> button("RIGHT")
            TvKey.OK -> button("ENTER")
            TvKey.BACK -> button("BACK")
            TvKey.HOME -> button("HOME")
        }
    }

    override fun close() {
        pointer?.close()
        pointer = null
        socket?.close()
        socket = null
    }
}

object Lg {
    /**
     * Connects and registers. With no key (pairing), waits for the user to accept on the TV; with a
     * saved key, a prompt on the TV means the key is no longer valid.
     */
    internal fun handshake(host: String, key: String, waitMs: Int): Pair<WebSocket, String> {
        val ws = try {
            WebSocket.connect("wss://$host:3001", waitMs)
        } catch (_: Exception) {
            WebSocket.connect("ws://$host:3000", waitMs)
        }
        try {
            val payload = JSONObject(REGISTRATION)
            if (key.isNotEmpty()) payload.put("client-key", key)
            ws.send(JSONObject().put("type", "register").put("id", "register_0").put("payload", payload).toString())
            while (true) {
                val text = ws.receive() ?: throw IOException("The TV didn't answer in time")
                val message = JSONObject(text)
                when (message.optString("type")) {
                    "registered" -> {
                        ws.timeout(0)
                        val newKey = message.optJSONObject("payload")?.optString("client-key").orEmpty()
                        return ws to newKey.ifEmpty { key }
                    }
                    "response" -> if (key.isNotEmpty() &&
                        message.optJSONObject("payload")?.optString("pairingType") == "PROMPT"
                    ) {
                        throw NotPairedException("The TV no longer recognises this phone")
                    }
                    "error" -> throw NotPairedException(message.optString("error").ifEmpty { "The TV refused" })
                }
            }
        } catch (e: Exception) {
            ws.close()
            throw e
        }
    }

    /** Pairs with a TV: returns the client key to save. Blocks until the user answers the TV's prompt. */
    fun pair(host: String): String {
        val (ws, key) = handshake(host, "", waitMs = 60_000)
        ws.close()
        return key
    }

    /** The registration LG's own remote apps use; the TV checks this signed manifest. */
    private val REGISTRATION: String = JSONObject()
        .put("forcePairing", false)
        .put("pairingType", "PROMPT")
        .put(
            "manifest",
            JSONObject()
                .put("appVersion", "1.1")
                .put("manifestVersion", 1)
                .put(
                    "permissions",
                    JSONArray(
                        listOf(
                            "LAUNCH", "LAUNCH_WEBAPP", "APP_TO_APP", "CLOSE", "TEST_OPEN", "TEST_PROTECTED",
                            "CONTROL_AUDIO", "CONTROL_DISPLAY", "CONTROL_INPUT_JOYSTICK",
                            "CONTROL_INPUT_MEDIA_RECORDING", "CONTROL_INPUT_MEDIA_PLAYBACK", "CONTROL_INPUT_TV",
                            "CONTROL_POWER", "CONTROL_TV_SCREEN", "READ_APP_STATUS", "READ_CURRENT_CHANNEL",
                            "READ_INPUT_DEVICE_LIST", "READ_NETWORK_STATE", "READ_RUNNING_APPS",
                            "READ_TV_CHANNEL_LIST", "WRITE_NOTIFICATION_TOAST", "READ_POWER_STATE",
                            "READ_COUNTRY_INFO", "CONTROL_INPUT_TEXT", "CONTROL_MOUSE_AND_KEYBOARD",
                            "READ_INSTALLED_APPS", "READ_SETTINGS",
                        ),
                    ),
                )
                .put(
                    "signatures",
                    JSONArray().put(JSONObject().put("signature", SIGNATURE).put("signatureVersion", 1)),
                )
                .put(
                    "signed",
                    JSONObject()
                        .put("appId", "com.lge.test")
                        .put("created", "20140509")
                        .put(
                            "localizedAppNames",
                            JSONObject().put("", "LG Remote App").put("ko-KR", "리모컨 앱").put("zxx-XX", "ЛГ Rэмotэ AПП"),
                        )
                        .put("localizedVendorNames", JSONObject().put("", "LG Electronics"))
                        .put(
                            "permissions",
                            JSONArray(
                                listOf(
                                    "TEST_SECURE", "CONTROL_INPUT_TEXT", "CONTROL_MOUSE_AND_KEYBOARD",
                                    "READ_INSTALLED_APPS", "READ_LGE_SDX", "READ_NOTIFICATIONS", "SEARCH",
                                    "WRITE_SETTINGS", "WRITE_NOTIFICATION_ALERT", "CONTROL_POWER",
                                    "READ_CURRENT_CHANNEL", "READ_RUNNING_APPS", "READ_UPDATE_INFO",
                                    "UPDATE_FROM_REMOTE_APP", "READ_LGE_TV_INPUT_EVENTS", "READ_TV_CURRENT_TIME",
                                ),
                            ),
                        )
                        .put("serial", "2f930e2d2cfe083771f68e4fe7bb07")
                        .put("vendorId", "com.lge"),
                ),
        )
        .toString()

    private const val SIGNATURE =
        "eyJhbGdvcml0aG0iOiJSU0EtU0hBMjU2Iiwia2V5SWQiOiJ0ZXN0LXNpZ25pbmctY2VydCIsInNpZ25hdHVyZVZlcnNpb24iOjF9." +
            "hrVRgjCwXVvE2OOSpDZ58hR+59aFNwYDyjQgKk3auukd7pcegmE2CzPCa0bJ0ZsRAcKkCTJrWo5iDzNhMBWRyaMOv5zWSrthlf7G" +
            "128qvIlpMT0YNY+n/FaOHE73uLrS/g7swl3/qH/BGFG2Hu4RlL48eb3lLKqTt2xKHdCs6Cd4RMfJPYnzgvI4BNrFUKsjkcu+WD4O" +
            "O2A27Pq1n50cMchmcaXadJhGrOqH5YmHdOCj5NSHzJYrsW0HPlpuAx/ECMeIZYDh6RMqaFM2DXzdKX9NmmyqzJ3o/0lkk/N97gfV" +
            "RLW5hA29yeAwaCViZNCP8iC9aO0q9fQojoa7NQnAtw=="
}
