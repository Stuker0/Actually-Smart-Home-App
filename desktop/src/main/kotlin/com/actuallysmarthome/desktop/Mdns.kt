package com.actuallysmarthome.desktop

import com.actuallysmarthome.lights.tv.TvBrand
import com.actuallysmarthome.lights.tv.TvDiscovery
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * A minimal mDNS client: asks "who offers _androidtvremote2._tcp?" on the local network and reads
 * the TVs' answers. Enough to find Google TV / Android TV without a full mDNS library.
 */
object Mdns {
    private const val SERVICE = "_androidtvremote2._tcp.local"

    fun findAndroidTvs(millis: Long): List<TvDiscovery.Found> {
        val found = LinkedHashMap<String, TvDiscovery.Found>()
        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 300
                val query = query(SERVICE)
                val group = InetAddress.getByName("224.0.0.251")
                repeat(2) { socket.send(DatagramPacket(query, query.size, group, 5353)) }
                val buffer = ByteArray(9000)
                val end = System.currentTimeMillis() + millis
                while (System.currentTimeMillis() < end) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val from = packet.address as? Inet4Address ?: continue
                    val name = instanceName(packet.data.copyOf(packet.length)) ?: continue
                    val ip = from.hostAddress
                    found.putIfAbsent(ip, TvDiscovery.Found(TvBrand.GOOGLE, name, ip))
                }
            }
        }
        return found.values.toList()
    }

    /** A DNS question for PTR records of [name], asking for a direct (unicast) reply. */
    private fun query(name: String): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0)) // id, flags, 1 question
        name.split('.').forEach { label ->
            out.write(label.length)
            out.write(label.toByteArray())
        }
        out.write(0)
        out.write(byteArrayOf(0, 12, 0x80.toByte(), 1)) // type PTR, class IN with "unicast response" bit
        return out.toByteArray()
    }

    /** The TV's friendly name: the first label of the PTR answer for our service. */
    private fun instanceName(msg: ByteArray): String? = runCatching {
        var pos = 12
        val questions = u16(msg, 4)
        val records = u16(msg, 6) + u16(msg, 8) + u16(msg, 10)
        repeat(questions) { pos = skipName(msg, pos) + 4 }
        repeat(records) {
            val (owner, afterName) = readName(msg, pos)
            val type = u16(msg, afterName)
            val length = u16(msg, afterName + 8)
            val data = afterName + 10
            if (type == 12 && owner.equals(SERVICE, ignoreCase = true)) {
                val (target, _) = readName(msg, data)
                return target.removeSuffix(".$SERVICE").takeIf { it.isNotEmpty() }
            }
            pos = data + length
        }
        null
    }.getOrNull()

    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)

    private fun skipName(b: ByteArray, start: Int): Int {
        var i = start
        while (true) {
            val len = b[i].toInt() and 0xFF
            if (len == 0) return i + 1
            if (len and 0xC0 == 0xC0) return i + 2
            i += len + 1
        }
    }

    /** Reads a (possibly compressed) DNS name; returns it and the position after it. */
    private fun readName(b: ByteArray, start: Int): Pair<String, Int> {
        val labels = mutableListOf<String>()
        var i = start
        var end = -1
        var jumps = 0
        while (true) {
            val len = b[i].toInt() and 0xFF
            when {
                len == 0 -> { if (end < 0) end = i + 1; break }
                len and 0xC0 == 0xC0 -> {
                    if (end < 0) end = i + 2
                    i = ((len and 0x3F) shl 8) or (b[i + 1].toInt() and 0xFF)
                    if (++jumps > 20) break
                }
                else -> {
                    labels += String(b, i + 1, len, Charsets.UTF_8)
                    i += len + 1
                }
            }
        }
        return labels.joinToString(".") to end
    }
}
