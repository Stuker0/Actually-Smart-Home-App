package com.actuallysmarthome.lights.tuya

import com.actuallysmarthome.lights.core.Env
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/** Finds Tuya devices by listening to the UDP broadcasts they send every few seconds. */
object Discovery {
    data class Found(val id: String, val ip: String, val version: String)

    private val udpKey = TuyaCrypto.md5("yGAdlopoPVldABfn".toByteArray())

    /** Listens for up to [millis] ms, or until [done] returns true for what was found so far. */
    fun scan(millis: Long, done: (Map<String, Found>) -> Boolean = { false }): Map<String, Found> =
        Env.platform.withBroadcasts { listen(millis, done) }

    private fun listen(millis: Long, done: (Map<String, Found>) -> Boolean): Map<String, Found> {
        val found = LinkedHashMap<String, Found>()
        val sockets = listOf(6666, 6667).mapNotNull { port ->
            runCatching {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 250
                    bind(InetSocketAddress(port))
                }
            }.getOrNull()
        }
        try {
            val deadline = System.currentTimeMillis() + millis
            val buffer = ByteArray(2048)
            while (System.currentTimeMillis() < deadline && !done(found)) {
                for (socket in sockets) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val json = decode(packet.data.copyOf(packet.length)) ?: continue
                    val id = json.optString("gwId").ifEmpty { json.optString("devId") }
                    if (id.isEmpty()) continue
                    val ip = json.optString("ip").ifEmpty { packet.address?.hostAddress.orEmpty() }
                    found[id] = Found(id, ip, json.optString("version"))
                }
            }
        } finally {
            sockets.forEach { it.close() }
        }
        return found
    }

    private fun decode(bytes: ByteArray): JSONObject? = runCatching {
        val frame = Frames.read(DataInputStream(ByteArrayInputStream(bytes))) { udpKey }
        var p = Frames.stripHeaders(frame.payload)
        if (p.isNotEmpty() && p[0] != '{'.code.toByte()) p = TuyaCrypto.ecbDecrypt(udpKey, p)
        JSONObject(String(p, Charsets.UTF_8).trimEnd('\u0000'))
    }.getOrNull()
}
