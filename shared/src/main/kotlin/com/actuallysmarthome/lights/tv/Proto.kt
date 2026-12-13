package com.actuallysmarthome.lights.tv

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

/**
 * Just enough Protocol Buffers for the Android TV remote protocol: building messages field by
 * field and reading them back, without a code generator or library.
 */
internal class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun int(field: Int, value: Long) = apply { tag(field, 0); varint(out, value) }
    fun int(field: Int, value: Int) = int(field, value.toLong())
    fun bool(field: Int, value: Boolean) = int(field, if (value) 1 else 0)
    fun string(field: Int, value: String) = bytes(field, value.toByteArray())
    fun message(field: Int, build: ProtoWriter.() -> Unit) = bytes(field, ProtoWriter().apply(build).toBytes())

    fun bytes(field: Int, value: ByteArray) = apply {
        tag(field, 2)
        varint(out, value.size.toLong())
        out.write(value)
    }

    fun toBytes(): ByteArray = out.toByteArray()

    private fun tag(field: Int, wire: Int) = varint(out, ((field shl 3) or wire).toLong())

    companion object {
        fun varint(out: OutputStream, value: Long) {
            var v = value
            while (v and 0x7FL.inv() != 0L) {
                out.write(((v and 0x7F) or 0x80).toInt())
                v = v ushr 7
            }
            out.write(v.toInt())
        }

        /** Writes one length-prefixed message, as both TV protocols frame them. */
        fun send(out: OutputStream, message: ByteArray) {
            val framed = ByteArrayOutputStream()
            varint(framed, message.size.toLong())
            framed.write(message)
            synchronized(out) {
                out.write(framed.toByteArray())
                out.flush()
            }
        }

        fun readVarint(input: InputStream): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val b = input.read()
                if (b < 0) throw EOFException()
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                if (shift > 63) throw EOFException("bad varint")
            }
        }

        /** Reads one length-prefixed message. */
        fun receive(input: InputStream): ProtoMessage {
            val length = readVarint(input).toInt()
            if (length !in 0..(1 shl 20)) throw EOFException("bad length")
            val bytes = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(bytes, read, length - read)
                if (n < 0) throw EOFException()
                read += n
            }
            return ProtoMessage(bytes)
        }
    }
}

/** A parsed message: field number → raw values (numbers as Long, everything else as bytes). */
internal class ProtoMessage(bytes: ByteArray) {
    private val fields = HashMap<Int, MutableList<Any>>()

    init {
        val input = bytes.inputStream()
        while (input.available() > 0) {
            val tag = ProtoWriter.readVarint(input)
            val field = (tag ushr 3).toInt()
            when ((tag and 7).toInt()) {
                0 -> add(field, ProtoWriter.readVarint(input))
                2 -> {
                    val length = ProtoWriter.readVarint(input).toInt()
                    add(field, ByteArray(length).also { input.read(it) })
                }
                1 -> input.skip(8)
                5 -> input.skip(4)
                else -> break
            }
        }
    }

    private fun add(field: Int, value: Any) {
        fields.getOrPut(field) { mutableListOf() } += value
    }

    fun has(field: Int) = fields.containsKey(field)
    fun int(field: Int): Long = fields[field]?.firstOrNull() as? Long ?: 0L
    fun message(field: Int): ProtoMessage? = (fields[field]?.firstOrNull() as? ByteArray)?.let(::ProtoMessage)
}
