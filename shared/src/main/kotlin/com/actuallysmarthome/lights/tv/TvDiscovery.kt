package com.actuallysmarthome.lights.tv

import com.actuallysmarthome.lights.core.Env
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Finds TVs on the local network the same way their own phone apps do: Google TV / Android TV
 * announce themselves over mDNS, Samsung and LG answer SSDP searches. Nothing leaves the LAN.
 */
object TvDiscovery {
    data class Found(val brand: TvBrand, val name: String, val ip: String, val mac: String = "")

    private const val SAMSUNG_ST = "urn:samsung.com:device:RemoteControlReceiver:1"
    private const val LG_ST = "urn:lge-com:service:webos-second-screen:1"

    /** Blocks for about [millis] ms; call from a background thread. */
    fun scan(millis: Long = 4000): List<Found> {
        val found = ConcurrentHashMap<String, Found>()
        val mdns = Thread({ Env.platform.findAndroidTvs(millis).forEach { found[it.ip] = it } }, "tv-mdns").apply { start() }
        ssdp(millis).forEach { found.putIfAbsent(it.ip, it) }
        mdns.join(millis + 3000)
        return found.values.sortedBy { it.name.lowercase() }
    }

    private fun ssdp(millis: Long): List<Found> {
        val replies = HashMap<String, Pair<String, String>>() // ip → (search type, LOCATION)
        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 400
                val group = InetAddress.getByName("239.255.255.250")
                for (st in listOf(SAMSUNG_ST, LG_ST)) {
                    val search = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n"
                    val bytes = search.toByteArray()
                    repeat(2) { socket.send(DatagramPacket(bytes, bytes.size, group, 1900)) }
                }
                val buffer = ByteArray(2048)
                val end = System.currentTimeMillis() + millis
                while (System.currentTimeMillis() < end) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val headers = String(packet.data, 0, packet.length).split("\r\n").mapNotNull { line ->
                        val i = line.indexOf(':')
                        if (i > 0) line.substring(0, i).trim().uppercase() to line.substring(i + 1).trim() else null
                    }.toMap()
                    val st = headers["ST"] ?: continue
                    if (st == SAMSUNG_ST || st == LG_ST) replies[packet.address.hostAddress ?: continue] = st to headers["LOCATION"].orEmpty()
                }
            }
        }
        return replies.mapNotNull { (ip, reply) ->
            val (st, location) = reply
            if (st == SAMSUNG_ST) {
                val info = Samsung.info(ip)
                val name = info?.name?.takeIf { it.isNotBlank() }
                    ?: friendlyName(location)?.removePrefix("[TV]")?.trim() // older sets: name from UPnP
                    ?: "Samsung TV"
                Found(TvBrand.SAMSUNG, name, ip, info?.mac.orEmpty())
            } else {
                Found(TvBrand.LG, friendlyName(location) ?: "LG TV", ip)
            }
        }
    }

    /** The TV's own name from its UPnP description. */
    private fun friendlyName(location: String): String? = runCatching {
        val uri = URI(location)
        val xml = Net.get(uri.host, if (uri.port > 0) uri.port else 80, uri.rawPath.ifEmpty { "/" }) ?: return null
        Regex("<friendlyName>([^<]*)</friendlyName>").find(xml)?.groupValues?.get(1)
            ?.replace("&amp;", "&")?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()
}
