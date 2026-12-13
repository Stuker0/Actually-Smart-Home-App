package com.actuallysmarthome.lights.tuya

import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer

internal object Cmd {
    const val SESS_KEY_NEG_START = 3
    const val SESS_KEY_NEG_RESP = 4
    const val SESS_KEY_NEG_FINISH = 5
    const val CONTROL = 7
    const val HEART_BEAT = 9
    const val DP_QUERY = 10
    const val CONTROL_NEW = 13
    const val DP_QUERY_NEW = 16
    const val UPDATEDPS = 18
    const val LAN_EXT_STREAM = 0x40

    /** Commands sent without the "3.x" + 12 zero bytes version header. */
    val NO_VERSION_HEADER = setOf(
        DP_QUERY, DP_QUERY_NEW, UPDATEDPS, HEART_BEAT,
        SESS_KEY_NEG_START, SESS_KEY_NEG_RESP, SESS_KEY_NEG_FINISH, LAN_EXT_STREAM,
    )
}

/**
 * A received frame. For 6699 frames [payload] is already decrypted; for 55AA frames it is
 * the raw body. Either way it may still start with a return code and version header:
 * see [Frames.stripHeaders].
 */
internal class Frame(val cmd: Int, val payload: ByteArray)

/** Packing and parsing of Tuya's two frame formats (55AA for 3.1–3.3, 6699 for 3.5). */
internal object Frames {
    private const val PREFIX_55AA = 0x000055AA
    private const val SUFFIX_55AA = 0x0000AA55
    private const val PREFIX_6699 = 0x00006699
    private const val SUFFIX_6699 = 0x00009966
    private const val MAX_LENGTH = 0x10000

    /** Header, payload, CRC32 of everything before it, suffix. */
    fun pack55AA(seq: Int, cmd: Int, payload: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(16 + payload.size + 8)
        buf.putInt(PREFIX_55AA).putInt(seq).putInt(cmd).putInt(payload.size + 8).put(payload)
        buf.putInt(TuyaCrypto.crc32(buf.array(), 16 + payload.size)).putInt(SUFFIX_55AA)
        return buf.array()
    }

    /** Header, IV, AES-GCM ciphertext, tag, suffix. Header bytes 4..18 are the GCM AAD. */
    fun pack6699(key: ByteArray, seq: Int, cmd: Int, plain: ByteArray): ByteArray {
        val length = 12 + plain.size + 16
        val header = ByteBuffer.allocate(18)
            .putInt(PREFIX_6699).putShort(0).putInt(seq).putInt(cmd).putInt(length)
            .array()
        val iv = TuyaCrypto.randomBytes(12)
        val sealed = TuyaCrypto.gcmEncrypt(key, iv, header.copyOfRange(4, 18), plain)
        return ByteBuffer.allocate(18 + length + 4)
            .put(header).put(iv).put(sealed).putInt(SUFFIX_6699)
            .array()
    }

    /** Blocks until one full frame has been read. 6699 frames are decrypted with [gcmKey]. */
    fun read(input: DataInputStream, gcmKey: () -> ByteArray): Frame {
        var prefix = input.readInt()
        while (prefix != PREFIX_55AA && prefix != PREFIX_6699) {
            prefix = (prefix shl 8) or input.readUnsignedByte() // resync one byte at a time
        }
        return if (prefix == PREFIX_55AA) {
            input.readInt() // seq
            val cmd = input.readInt()
            val length = input.readInt()
            if (length < 8 || length > MAX_LENGTH) throw IOException("Bad 55AA length $length")
            val body = ByteArray(length).also { input.readFully(it) }
            Frame(cmd, body.copyOfRange(0, length - 8)) // drop CRC + suffix
        } else {
            val header = ByteArray(14).also { input.readFully(it) } // reserved, seq, cmd, length
            val fields = ByteBuffer.wrap(header)
            fields.short
            fields.int
            val cmd = fields.int
            val length = fields.int
            if (length < 28 || length > MAX_LENGTH) throw IOException("Bad 6699 length $length")
            val body = ByteArray(length).also { input.readFully(it) }
            input.readInt() // suffix
            val plain = TuyaCrypto.gcmDecrypt(gcmKey(), body.copyOfRange(0, 12), header, body.copyOfRange(12, length))
            Frame(cmd, plain)
        }
    }

    private fun hasVersionHeader(b: ByteArray) =
        b.size >= 15 && b[0] == '3'.code.toByte() && b[1] == '.'.code.toByte()

    /** Removes a leading 4-byte return code and a "3.x" + 12-byte version header, when present. */
    fun stripHeaders(payload: ByteArray): ByteArray {
        var p = payload
        if (p.size >= 4 && p[0] != '{'.code.toByte() && !hasVersionHeader(p)) p = p.copyOfRange(4, p.size)
        if (hasVersionHeader(p)) p = p.copyOfRange(15, p.size)
        return p
    }
}
