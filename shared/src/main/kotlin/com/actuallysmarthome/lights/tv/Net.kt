package com.actuallysmarthome.lights.tv

import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/** Small network helpers shared by the TV remotes. LAN only. */
internal object Net {
    const val CONNECT_TIMEOUT = 2500

    /**
     * TVs use self-signed certificates that no authority can vouch for, so the app accepts them.
     * Traffic stays encrypted; it just isn't checked against a certificate authority.
     */
    private object AcceptTvCertificates : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    /** Opens a TLS connection to a TV, optionally presenting this app's own certificate. */
    fun tls(host: String, port: Int, clientKeys: KeyStore? = null, password: CharArray? = null): SSLSocket {
        val context = SSLContext.getInstance("TLS")
        val keyManagers = clientKeys?.let {
            KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(it, password) }.keyManagers
        }
        context.init(keyManagers, arrayOf(AcceptTvCertificates), SecureRandom())
        val raw = Socket()
        raw.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT)
        val socket = context.socketFactory.createSocket(raw, host, port, true) as SSLSocket
        socket.soTimeout = CONNECT_TIMEOUT * 4
        socket.startHandshake()
        return socket
    }

    fun plain(host: String, port: Int): Socket {
        val socket = Socket()
        socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT)
        socket.soTimeout = CONNECT_TIMEOUT * 4
        return socket
    }

    /** Plain HTTP GET on the local network; returns the body, or null. */
    fun get(host: String, port: Int, path: String): String? = runCatching {
        plain(host, port).use { s ->
            s.getOutputStream().write("GET $path HTTP/1.0\r\nHost: $host:$port\r\nConnection: close\r\n\r\n".toByteArray())
            val all = ByteArrayOutputStream()
            s.getInputStream().copyTo(all)
            val text = all.toString("UTF-8")
            val split = text.indexOf("\r\n\r\n")
            if (!text.startsWith("HTTP/1.") || !text.substringBefore("\r\n").contains(" 200")) null
            else if (split < 0) "" else text.substring(split + 4)
        }
    }.getOrNull()

    /**
     * Wake-on-LAN: the "magic packet" that switches on a TV whose network card is listening in
     * standby. Sent as a broadcast to the usual ports.
     */
    fun wake(mac: String) {
        val bytes = mac.split(':', '-').mapNotNull { it.toIntOrNull(16)?.toByte() }
        if (bytes.size != 6) return
        val packet = ByteArray(6) { 0xFF.toByte() } + List(16) { bytes }.flatten().toByteArray()
        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                val broadcast = InetAddress.getByName("255.255.255.255")
                for (port in intArrayOf(9, 7)) {
                    repeat(3) { socket.send(DatagramPacket(packet, packet.size, broadcast, port)) }
                }
            }
        }
    }
}
