package com.actuallysmarthome.lights.tv

import java.io.IOException
import java.math.BigInteger
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket

/*
 * Google TV / Android TV "remote v2": the protocol the Google TV app on phones uses.
 * Pairing on port 6467 (the TV shows a 6-character code), then commands on port 6466.
 * Both are TLS, with this phone's own certificate (see ClientCert) as its identity.
 */

private const val PAIRING_PORT = 6467
private const val REMOTE_PORT = 6466
private const val STATUS_OK = 200L

/** Pairing: [start] makes the TV show a code, [finish] checks the code the user typed. */
class AndroidTvPairing(private val host: String) {
    private var socket: SSLSocket? = null

    /** Connects and asks the TV to show its pairing code. */
    fun start() {
        val identity = ClientCert.get()
        val s = Net.tls(host, PAIRING_PORT, identity.keyStore(), ClientCert.password)
        s.soTimeout = 60_000
        socket = s
        send { message(10) { string(1, "atvremote"); string(2, "Actually Smart") } } // pairing request
        expect(11)
        send { // options: we type a 6-character hexadecimal code
            message(20) {
                message(1) { int(1, 3); int(2, 6) }
                int(3, 1)
            }
        }
        expect(20)
        send { message(30) { message(1) { int(1, 3); int(2, 6) }; int(2, 1) } } // configuration
        expect(31) // the code is now on the TV screen
    }

    /** Sends the code shown on the TV. True when the TV accepted it. */
    fun finish(code: String): Boolean {
        val s = socket ?: return false
        val clean = code.trim().uppercase()
        if (clean.length != 6 || clean.any { it !in "0123456789ABCDEF" }) return false
        return try {
            val client = ClientCert.get().cert.publicKey as RSAPublicKey
            val server = s.session.peerCertificates.first().publicKey as RSAPublicKey
            val digest = MessageDigest.getInstance("SHA-256").run {
                update(unsigned(client.modulus)); update(unsigned(client.publicExponent))
                update(unsigned(server.modulus)); update(unsigned(server.publicExponent))
                update(hex(clean.substring(2)))
                digest()
            }
            // The code's first byte is a checksum of the rest: catches typos before asking the TV.
            if ((digest[0].toInt() and 0xFF) != clean.substring(0, 2).toInt(16)) return false
            send { message(40) { bytes(1, digest) } }
            expect(41)
            true
        } catch (_: IOException) {
            false
        } finally {
            close()
        }
    }

    fun close() {
        runCatching { socket?.close() }
        socket = null
    }

    private fun send(build: ProtoWriter.() -> Unit) {
        val message = ProtoWriter().int(1, 2).int(2, STATUS_OK).apply(build).toBytes()
        ProtoWriter.send(socket!!.outputStream, message)
    }

    private fun expect(field: Int): ProtoMessage {
        val reply = ProtoWriter.receive(socket!!.inputStream)
        if (reply.int(2) != STATUS_OK) throw IOException("TV refused pairing (status ${reply.int(2)})")
        if (!reply.has(field)) throw IOException("Unexpected reply from the TV")
        return reply
    }

    private fun unsigned(n: BigInteger): ByteArray {
        val bytes = n.toByteArray()
        return if (bytes.size > 1 && bytes[0] == 0.toByte()) bytes.copyOfRange(1, bytes.size) else bytes
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

/** Sends remote-control keys to a paired Google TV / Android TV. */
internal class AndroidTvRemote(private val host: String) : TvRemote {
    private var socket: SSLSocket? = null
    private val ready = CountDownLatch(1)
    @Volatile private var open = false
    @Volatile private var rejected = false
    override val isOpen get() = open

    override fun connect() {
        val identity = ClientCert.get()
        val s = try {
            Net.tls(host, REMOTE_PORT, identity.keyStore(), ClientCert.password)
        } catch (e: javax.net.ssl.SSLException) {
            // The TV drops the handshake when it doesn't know this phone's certificate.
            throw NotPairedException(e.message ?: "Not paired")
        }
        s.soTimeout = 0
        socket = s
        open = true
        Thread(::readLoop, "atv-remote").apply { isDaemon = true }.start()
        if (!ready.await(4, TimeUnit.SECONDS) || !open) {
            close()
            if (rejected) throw NotPairedException("The TV doesn't know this phone")
            throw IOException("TV didn't finish connecting")
        }
    }

    /** Answers the TV's setup and keep-alive messages; commands can go out once it's active. */
    private fun readLoop() {
        val s = socket ?: return
        try {
            while (open) {
                val m = ProtoWriter.receive(s.inputStream)
                when {
                    m.has(1) -> send { // remote_configure: describe ourselves
                        message(1) {
                            int(1, FEATURES)
                            message(2) {
                                string(1, "Phone"); string(2, "Actually Smart"); int(3, 1); string(4, "1")
                                string(5, "atvremote"); string(6, "1.0.0")
                            }
                        }
                    }
                    m.has(2) -> { // remote_set_active
                        send { message(2) { int(1, FEATURES) } }
                        ready.countDown()
                    }
                    m.has(8) -> { // ping: answer or the TV hangs up
                        val value = m.message(8)?.int(1) ?: 0
                        send { message(9) { int(1, value) } }
                    }
                }
            }
        } catch (_: javax.net.ssl.SSLException) {
            // With TLS 1.3 an unknown certificate is only refused after the handshake.
            if (ready.count > 0) rejected = true
        } catch (_: Exception) {
        } finally {
            open = false
            if (ready.count > 0) ready.countDown() // don't leave connect() waiting
        }
    }

    override fun press(key: TvKey) {
        if (!open) throw IOException("Not connected")
        send { message(10) { int(1, keyCode(key)); int(2, 3) } } // key inject, short press
    }

    override fun close() {
        open = false
        runCatching { socket?.close() }
        socket = null
    }

    private fun send(build: ProtoWriter.() -> Unit) {
        val s = socket ?: throw IOException("Not connected")
        ProtoWriter.send(s.outputStream, ProtoWriter().apply(build).toBytes())
    }

    private fun keyCode(key: TvKey) = when (key) { // Android KeyEvent codes
        TvKey.POWER -> 26
        TvKey.VOL_UP -> 24
        TvKey.VOL_DOWN -> 25
        TvKey.MUTE -> 164
        TvKey.UP -> 19
        TvKey.DOWN -> 20
        TvKey.LEFT -> 21
        TvKey.RIGHT -> 22
        TvKey.OK -> 23
        TvKey.BACK -> 4
        TvKey.HOME -> 3
        TvKey.PLAY_PAUSE -> 85
        TvKey.CH_UP -> 166
        TvKey.CH_DOWN -> 167
    }

    private companion object {
        /** Features we support: ping, keys, IME, power, volume, app links. */
        const val FEATURES = 622
    }
}
