package com.actuallysmarthome.lights.tv

import java.util.Base64
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.Socket
import java.net.URI
import java.security.SecureRandom

/**
 * A deliberately small WebSocket client (text messages only), enough for Samsung and LG TVs.
 * Avoids pulling in a whole HTTP library for a few JSON messages.
 */
internal class WebSocket private constructor(private val socket: Socket) {
    private val input = DataInputStream(socket.getInputStream().buffered())
    private val output: OutputStream = socket.getOutputStream()
    private val random = SecureRandom()
    @Volatile var open = true
        private set

    /** Sends one text message. */
    @Synchronized
    fun send(text: String) = frame(0x1, text.toByteArray())

    /** Blocks for the next text message; null when the connection has closed. */
    fun receive(): String? {
        val message = ByteArrayOutputStream()
        try {
            while (true) {
                val b0 = input.readUnsignedByte()
                val b1 = input.readUnsignedByte()
                val fin = b0 and 0x80 != 0
                val opcode = b0 and 0x0F
                var length = (b1 and 0x7F).toLong()
                if (length == 126L) length = input.readUnsignedShort().toLong()
                else if (length == 127L) length = input.readLong()
                val mask = if (b1 and 0x80 != 0) ByteArray(4).also(input::readFully) else null
                val payload = ByteArray(length.toInt()).also(input::readFully)
                if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                when (opcode) {
                    0x8 -> { close(); return null }
                    0x9 -> synchronized(this) { frame(0xA, payload) } // ping → pong
                    0xA -> Unit
                    else -> {
                        message.write(payload)
                        if (fin) return message.toString("UTF-8")
                    }
                }
            }
        } catch (_: IOException) {
            close()
            return null
        }
    }

    /** How long [receive] waits before giving up (0 = forever). */
    fun timeout(ms: Int) {
        socket.soTimeout = ms
    }

    fun close() {
        if (!open) return
        open = false
        runCatching { synchronized(this) { frame(0x8, ByteArray(0)) } }
        runCatching { socket.close() }
    }

    private fun frame(opcode: Int, payload: ByteArray) {
        val header = ByteArrayOutputStream()
        header.write(0x80 or opcode)
        when {
            payload.size < 126 -> header.write(0x80 or payload.size)
            payload.size < 65536 -> { header.write(0x80 or 126); header.write(payload.size shr 8); header.write(payload.size and 0xFF) }
            else -> { header.write(0x80 or 127); for (i in 7 downTo 0) header.write(((payload.size.toLong() shr (8 * i)) and 0xFF).toInt()) }
        }
        val mask = ByteArray(4).also(random::nextBytes) // clients must mask what they send
        header.write(mask)
        val masked = ByteArray(payload.size) { (payload[it].toInt() xor mask[it % 4].toInt()).toByte() }
        output.write(header.toByteArray() + masked)
        output.flush()
    }

    companion object {
        /** Connects to a ws:// or wss:// URL (wss accepts the TV's self-signed certificate). */
        fun connect(url: String, readTimeoutMs: Int = 0): WebSocket {
            val uri = URI(url)
            val secure = uri.scheme == "wss"
            val port = if (uri.port > 0) uri.port else if (secure) 443 else 80
            val socket = if (secure) Net.tls(uri.host, port) else Net.plain(uri.host, port)
            try {
                val key = Base64.getEncoder().encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) })
                val path = (uri.rawPath.ifEmpty { "/" }) + (uri.rawQuery?.let { "?$it" } ?: "")
                val request = "GET $path HTTP/1.1\r\nHost: ${uri.host}:$port\r\nUpgrade: websocket\r\n" +
                    "Connection: Upgrade\r\nSec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n"
                socket.getOutputStream().write(request.toByteArray())
                // Read the response headers byte by byte so no frame data is swallowed.
                val input = socket.getInputStream()
                val head = StringBuilder()
                while (!head.endsWith("\r\n\r\n")) {
                    val c = input.read()
                    if (c < 0 || head.length > 8192) throw IOException("TV closed the connection")
                    head.append(c.toChar())
                }
                if (!head.toString().substringBefore("\r\n").contains(" 101")) {
                    throw IOException("TV refused: ${head.toString().substringBefore("\r\n")}")
                }
                socket.soTimeout = readTimeoutMs
                return WebSocket(socket)
            } catch (e: Exception) {
                socket.close()
                throw e
            }
        }
    }
}
