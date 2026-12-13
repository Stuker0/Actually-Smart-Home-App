package com.actuallysmarthome.lights.tuya

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * One local TCP connection to a Tuya device (port 6668), protocol 3.3 or 3.5.
 *
 * Commands are fire-and-forget so the UI never waits on the bulb; a background thread reads
 * replies and status pushes and hands every data-point update to [onDps].
 */
class TuyaConnection(
    private val deviceId: String,
    localKey: String,
    @Volatile var host: String,
    version: String,
    private val onDps: (JSONObject) -> Unit,
    private val onOnline: (Boolean) -> Unit,
) {
    private val realKey = localKey.toByteArray(Charsets.ISO_8859_1)
    private val v35 = version.startsWith("3.5")
    private val supported = realKey.size == 16 && (v35 || version.startsWith("3.3"))
    private val versionHeader = (if (v35) "3.5" else "3.3").toByteArray() + ByteArray(12)

    @Volatile private var sessionKey = realKey
    @Volatile private var device22 = false
    private var socket: Socket? = null
    private var out: OutputStream? = null
    private var seq = 1

    val isOpen: Boolean
        @Synchronized get() = socket?.let { it.isConnected && !it.isClosed } == true

    @Synchronized
    fun open() {
        if (isOpen) return
        if (!supported) throw IOException("Unsupported protocol or key")
        if (host.isEmpty()) throw IOException("No IP address yet")
        closeLocked()
        val s = Socket()
        try {
            s.tcpNoDelay = true
            s.connect(InetSocketAddress(host, PORT), CONNECT_TIMEOUT_MS)
            s.soTimeout = HANDSHAKE_TIMEOUT_MS
            val input = DataInputStream(BufferedInputStream(s.getInputStream()))
            val output = s.getOutputStream()
            seq = 1
            sessionKey = realKey
            if (v35) negotiateSessionKey(input, output)
            s.soTimeout = READ_TIMEOUT_MS
            socket = s
            out = output
            startReader(s, input)
        } catch (e: Exception) {
            runCatching { s.close() }
            throw e as? IOException ?: IOException(e.message, e)
        }
        onOnline(true)
    }

    @Synchronized
    fun close() {
        val wasOpen = socket != null
        closeLocked()
        if (wasOpen) onOnline(false)
    }

    /** Sets data points, e.g. {"20": true, "22": 500}. */
    fun setDps(dps: JSONObject) {
        val now = System.currentTimeMillis() / 1000
        if (v35) {
            send(Cmd.CONTROL_NEW, JSONObject().put("protocol", 5).put("t", now).put("data", JSONObject().put("dps", dps)))
        } else {
            send(Cmd.CONTROL, JSONObject().put("devId", deviceId).put("uid", deviceId).put("t", now.toString()).put("dps", dps))
        }
    }

    /** Asks for the full status; the answer arrives through [onDps]. */
    fun query() {
        val now = (System.currentTimeMillis() / 1000).toString()
        when {
            v35 -> send(Cmd.DP_QUERY_NEW, JSONObject())
            device22 -> send(
                Cmd.CONTROL_NEW,
                JSONObject().put("devId", deviceId).put("uid", deviceId).put("t", now)
                    .put("dps", JSONObject().apply { listOf("20", "21", "22", "23", "24").forEach { put(it, JSONObject.NULL) } }),
            )
            else -> send(Cmd.DP_QUERY, JSONObject().put("gwId", deviceId).put("devId", deviceId).put("uid", deviceId).put("t", now))
        }
    }

    fun heartbeat() = send(Cmd.HEART_BEAT, JSONObject().put("gwId", deviceId).put("devId", deviceId))

    @Synchronized
    private fun send(cmd: Int, json: JSONObject) {
        val output = out ?: throw IOException("Not connected")
        val body = json.toString().toByteArray(Charsets.UTF_8)
        val frame = if (v35) {
            val plain = if (cmd in Cmd.NO_VERSION_HEADER) body else versionHeader + body
            Frames.pack6699(sessionKey, seq++, cmd, plain)
        } else {
            val encrypted = TuyaCrypto.ecbEncrypt(realKey, body)
            Frames.pack55AA(seq++, cmd, if (cmd in Cmd.NO_VERSION_HEADER) encrypted else versionHeader + encrypted)
        }
        try {
            output.write(frame)
            output.flush()
        } catch (e: IOException) {
            close()
            throw e
        }
    }

    /** Protocol 3.5 handshake: both sides swap nonces and derive a per-connection AES key. */
    private fun negotiateSessionKey(input: DataInputStream, output: OutputStream) {
        val localNonce = TuyaCrypto.randomBytes(16)
        output.write(Frames.pack6699(realKey, seq++, Cmd.SESS_KEY_NEG_START, localNonce))
        output.flush()

        val reply = Frames.read(input) { realKey }
        if (reply.cmd != Cmd.SESS_KEY_NEG_RESP) throw IOException("Unexpected handshake reply ${reply.cmd}")
        val p = if (reply.payload.size >= 52) reply.payload.copyOfRange(4, reply.payload.size) else reply.payload
        if (p.size < 48) throw IOException("Handshake reply too short")
        val remoteNonce = p.copyOfRange(0, 16)
        if (!TuyaCrypto.hmacSha256(realKey, localNonce).contentEquals(p.copyOfRange(16, 48))) {
            throw IOException("Handshake rejected: is the local key right?")
        }

        output.write(Frames.pack6699(realKey, seq++, Cmd.SESS_KEY_NEG_FINISH, TuyaCrypto.hmacSha256(realKey, remoteNonce)))
        output.flush()

        val mixed = ByteArray(16) { (localNonce[it].toInt() xor remoteNonce[it].toInt()).toByte() }
        sessionKey = TuyaCrypto.gcmEncrypt(realKey, localNonce.copyOfRange(0, 12), null, mixed).copyOfRange(0, 16)
    }

    private fun startReader(s: Socket, input: DataInputStream) {
        Thread({
            try {
                while (true) handle(Frames.read(input) { sessionKey })
            } catch (_: Exception) {
                // socket closed, timed out or sent garbage: fall through and drop it
            } finally {
                dropIfCurrent(s)
            }
        }, "tuya-$deviceId").apply { isDaemon = true }.start()
    }

    @Synchronized
    private fun dropIfCurrent(s: Socket) {
        if (socket === s) close() else runCatching { s.close() }
    }

    private fun handle(frame: Frame) {
        var data = Frames.stripHeaders(frame.payload)
        if (data.isEmpty()) return
        if (!v35) {
            if (data.size % 16 != 0) return
            data = runCatching { TuyaCrypto.ecbDecrypt(realKey, data) }.getOrNull() ?: return
        }
        val text = String(data, Charsets.UTF_8)
        if (!v35 && text.contains("data unvalid")) {
            // Some 22-character-ID devices want their status query in a different shape.
            device22 = true
            runCatching { query() }
            return
        }
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
        val dps = json.optJSONObject("dps") ?: json.optJSONObject("data")?.optJSONObject("dps") ?: return
        onDps(dps)
    }

    private fun closeLocked() {
        runCatching { socket?.close() }
        socket = null
        out = null
    }

    private companion object {
        const val PORT = 6668
        const val CONNECT_TIMEOUT_MS = 2500
        const val HANDSHAKE_TIMEOUT_MS = 3000
        const val READ_TIMEOUT_MS = 30_000 // heartbeats every 10 s keep replies flowing
    }
}
