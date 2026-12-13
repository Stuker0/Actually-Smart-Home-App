package com.actuallysmarthome.lights.tv

import java.util.Base64
import java.io.IOException
import org.json.JSONObject

/*
 * Samsung TVs. Tizen models (2016 and later) use a WebSocket "remote control" channel: the first
 * time, the TV asks "Allow Actually Smart?" and then hands out a token the app reuses silently.
 * Newer ones use port 8002 (TLS, with tokens), some older Tizen ones only 8001.
 * Earlier Smart TVs (2010-2015, e.g. the F series) use the legacy protocol on port 55000 instead.
 */

private const val SECURE_PORT = 8002
private const val PLAIN_PORT = 8001
internal const val LEGACY_PORT = 55000

internal class SamsungRemote(private val tv: Tv) : TvRemote {
    private var socket: WebSocket? = null
    private var legacy: SamsungLegacy? = null
    private var playing = false
    override val isOpen get() = socket?.open == true || legacy?.open == true

    override fun connect() {
        val c = tv.config
        if (c.version == LEGACY_PORT.toString()) {
            legacy = SamsungLegacy.open(c.ip, waitMs = 6000)
            return
        }
        val (ws, link) = Samsung.handshake(c.ip, c.key, c.version.toIntOrNull(), waitMs = 6000)
        socket = ws
        if (link.token.isNotEmpty() && link.token != c.key) tv.update { it.copy(key = link.token) }
        Thread({ while (ws.receive() != null) Unit }, "samsung-tv").apply { isDaemon = true }.start()
        if (c.mac.isEmpty()) {
            Thread({ Samsung.info(c.ip)?.mac?.let { mac -> tv.update { it.copy(mac = mac) } } }, "samsung-info").start()
        }
    }

    override fun press(key: TvKey) {
        val code = when (key) {
            TvKey.POWER -> if (legacy != null) "KEY_POWEROFF" else "KEY_POWER"
            TvKey.VOL_UP -> "KEY_VOLUP"
            TvKey.VOL_DOWN -> "KEY_VOLDOWN"
            TvKey.MUTE -> "KEY_MUTE"
            TvKey.UP -> "KEY_UP"
            TvKey.DOWN -> "KEY_DOWN"
            TvKey.LEFT -> "KEY_LEFT"
            TvKey.RIGHT -> "KEY_RIGHT"
            TvKey.OK -> "KEY_ENTER"
            TvKey.BACK -> "KEY_RETURN"
            TvKey.HOME -> if (legacy != null) "KEY_CONTENTS" else "KEY_HOME" // older sets call it Smart Hub
            TvKey.PLAY_PAUSE -> { playing = !playing; if (playing) "KEY_PLAY" else "KEY_PAUSE" }
            TvKey.CH_UP -> "KEY_CHUP"
            TvKey.CH_DOWN -> "KEY_CHDOWN"
        }
        legacy?.let { return it.send(code) }
        val ws = socket?.takeIf { it.open } ?: throw IOException("Not connected")
        ws.send(
            JSONObject()
                .put("method", "ms.remote.control")
                .put(
                    "params",
                    JSONObject().put("Cmd", "Click").put("DataOfCmd", code)
                        .put("Option", "false").put("TypeOfRemote", "SendRemoteKey"),
                )
                .toString(),
        )
    }

    override fun close() {
        socket?.close()
        socket = null
        legacy?.close()
        legacy = null
    }
}

object Samsung {
    /** What a successful connection gives back: the token to keep and the port that worked. */
    data class Link(val token: String, val port: Int)
    data class Info(val name: String, val mac: String)

    /**
     * Connects and waits for the TV to accept. On first contact the TV shows an Allow prompt, so
     * pairing waits long enough for someone to press it.
     */
    internal fun handshake(host: String, token: String, port: Int?, waitMs: Int): Pair<WebSocket, Link> {
        val ports = if (port == PLAIN_PORT) listOf(PLAIN_PORT) else listOf(SECURE_PORT, PLAIN_PORT)
        var failure: Exception = IOException("Couldn't reach the TV")
        for (p in ports) {
            val ws = try {
                val scheme = if (p == SECURE_PORT) "wss" else "ws"
                val name = Base64.getEncoder().encodeToString("Actually Smart".toByteArray())
                val tokenPart = if (p == SECURE_PORT && token.isNotEmpty()) "&token=$token" else ""
                WebSocket.connect("$scheme://$host:$p/api/v2/channels/samsung.remote.control?name=$name$tokenPart", waitMs)
            } catch (e: Exception) {
                failure = e
                continue // try the older port
            }
            while (true) {
                val text = ws.receive() ?: break
                val event = runCatching { JSONObject(text) }.getOrNull() ?: continue
                when (event.optString("event")) {
                    "ms.channel.connect" -> {
                        ws.timeout(0)
                        val newToken = event.optJSONObject("data")?.optString("token").orEmpty()
                        return ws to Link(newToken.ifEmpty { token }, p)
                    }
                    "ms.channel.unauthorized" -> {
                        ws.close()
                        throw NotPairedException("The TV didn't allow this phone")
                    }
                    "ms.channel.timeOut" -> break
                }
            }
            ws.close()
            failure = IOException("The TV didn't answer in time")
            break // the port worked, the TV just didn't accept: don't fall back
        }
        throw failure
    }

    /** Pairs with a TV: returns what to save. Blocks until the user answers the TV's prompt. */
    fun pair(host: String): Link {
        val modern = try {
            handshake(host, "", null, waitMs = 45_000)
        } catch (e: NotPairedException) {
            throw e
        } catch (e: IOException) {
            // No Tizen remote service: try the protocol of pre-2016 Smart TVs.
            SamsungLegacy.open(host, waitMs = 45_000).close()
            return Link("", LEGACY_PORT)
        }
        modern.first.close()
        return modern.second
    }

    /** Name and Wi-Fi MAC address from the TV's info page (no pairing needed). */
    fun info(host: String): Info? {
        val body = Net.get(host, PLAIN_PORT, "/api/v2/") ?: return null
        return runCatching {
            val json = JSONObject(body)
            val device = json.optJSONObject("device")
            Info(
                name = device?.optString("name")?.takeIf { it.isNotBlank() } ?: json.optString("name"),
                mac = device?.optString("wifiMac").orEmpty(),
            )
        }.getOrNull()
    }
}

/**
 * Pre-2016 Samsung Smart TVs: length-prefixed packets on port 55000. The TV asks to allow the
 * controller the first time and then remembers its id. These sets can't be switched on over the
 * network, only off.
 */
internal class SamsungLegacy private constructor(private val socket: java.net.Socket) {
    private val input = java.io.DataInputStream(socket.getInputStream())
    @Volatile var open = true
        private set

    @Synchronized
    fun send(key: String) {
        try {
            write(byteArrayOf(0, 0, 0) + string(key))
            readReply()
        } catch (e: IOException) {
            close()
            throw e
        }
    }

    fun close() {
        open = false
        runCatching { socket.close() }
    }

    private fun write(payload: ByteArray) {
        socket.getOutputStream().apply {
            write(byteArrayOf(0, 0, 0) + string(payload, raw = true))
            flush()
        }
    }

    /** Reads one reply. True when access is granted, false while the TV is still asking the user. */
    private fun readReply(): Boolean {
        val header = ByteArray(3).also(input::readFully)
        input.skipBytes(littleEndian(header[1], header[2])) // the TV's app name
        val lengthBytes = ByteArray(2).also(input::readFully)
        val reply = ByteArray(littleEndian(lengthBytes[0], lengthBytes[1])).also(input::readFully)
        return when {
            reply.contentEquals(byteArrayOf(0x64, 0, 1, 0)) -> true
            reply.contentEquals(byteArrayOf(0x64, 0, 0, 0)) -> throw NotPairedException("The TV didn't allow this phone")
            reply.isNotEmpty() && reply[0] == 0x0A.toByte() -> false
            reply.isNotEmpty() && reply[0] == 0x65.toByte() -> throw IOException("The TV didn't answer in time")
            else -> true // key acknowledgements
        }
    }

    private fun littleEndian(lo: Byte, hi: Byte) = (lo.toInt() and 0xFF) or ((hi.toInt() and 0xFF) shl 8)

    companion object {
        private const val ID = "actually-smart-remote"
        private const val NAME = "Actually Smart"

        /** Connects and identifies; waits up to [waitMs] for the user to allow it on the TV. */
        fun open(host: String, waitMs: Int): SamsungLegacy {
            val socket = Net.plain(host, LEGACY_PORT)
            val remote = SamsungLegacy(socket)
            try {
                socket.soTimeout = waitMs
                remote.write(byteArrayOf(0x64, 0) + string(NAME) + string(ID) + string(NAME))
                while (!remote.readReply()) Unit // 0x0A: still waiting for the user
                socket.soTimeout = 5000
                return remote
            } catch (e: Exception) {
                remote.close()
                throw e
            }
        }

        private fun string(text: String) = string(text.toByteArray(), raw = false)

        private fun string(bytes: ByteArray, raw: Boolean): ByteArray {
            val body = if (raw) bytes else Base64.getEncoder().encode(bytes)
            return byteArrayOf((body.size and 0xFF).toByte(), ((body.size shr 8) and 0xFF).toByte()) + body
        }
    }
}
