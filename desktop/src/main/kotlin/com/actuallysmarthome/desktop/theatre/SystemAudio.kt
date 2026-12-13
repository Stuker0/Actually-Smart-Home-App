package com.actuallysmarthome.desktop.theatre

import com.sun.jna.Function
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.WTypes
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference

/**
 * Listens to what the PC is playing (WASAPI loopback on the default speakers or headphones), so
 * any app works, Spotify included, and no microphone is involved. Delivers 16 kHz mono blocks of
 * [frame] samples, the format the sound engine expects. Nothing is stored.
 */
class SystemAudio(private val frame: Int = 1024, private val onBlock: (ShortArray) -> Unit) {
    @Volatile private var stopping = false
    private var worker: Thread? = null

    fun start() {
        stopping = false
        worker = Thread(::run, "system-audio").apply { isDaemon = true; start() }
    }

    fun stop() {
        stopping = true
        worker?.join(1000)
        worker = null
    }

    private fun run() {
        Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_MULTITHREADED)
        try {
            while (!stopping) {
                // The default output can change (headphones plugged in): start again when it does.
                runCatching { capture() }
                if (!stopping) Thread.sleep(1000)
            }
        } finally {
            Ole32.INSTANCE.CoUninitialize()
        }
    }

    private fun capture() {
        val enumerator = Com.create(CLSID_MM_DEVICE_ENUMERATOR, IID_IMM_DEVICE_ENUMERATOR)
        var device: Com? = null
        var client: Com? = null
        var captureClient: Com? = null
        var format: Pointer? = null
        try {
            val deviceRef = PointerByReference()
            check(enumerator.call(4, 0, 1, deviceRef)) // GetDefaultAudioEndpoint(eRender, eMultimedia)
            device = Com(deviceRef.value)
            val clientRef = PointerByReference()
            check(device.call(3, Guid.REFIID(IID_IAUDIO_CLIENT), CLSCTX_ALL, null, clientRef)) // Activate
            client = Com(clientRef.value)
            val formatRef = PointerByReference()
            check(client.call(8, formatRef)) // GetMixFormat
            format = formatRef.value
            val channels = format.getShort(2).toInt()
            val rate = format.getInt(4)
            val bits = format.getShort(14).toInt()
            val tag = format.getShort(0).toInt() and 0xFFFF
            val isFloat = tag == 3 || (tag == 0xFFFE && format.getInt(24) == 3) // IEEE float sub-format
            val blockAlign = format.getShort(12).toInt()
            check(client.call(3, 0, AUDCLNT_STREAMFLAGS_LOOPBACK, 2_000_000L, 0L, format, null)) // Initialize, 200 ms buffer
            val captureRef = PointerByReference()
            check(client.call(14, Guid.REFIID(IID_IAUDIO_CAPTURE_CLIENT), captureRef)) // GetService
            captureClient = Com(captureRef.value)
            check(client.call(10)) // Start

            val resampler = Resampler(rate, 16_000, frame, onBlock)
            val packet = IntByReference()
            val data = PointerByReference()
            val frames = IntByReference()
            val flags = IntByReference()
            var lastData = System.nanoTime()
            while (!stopping) {
                check(captureClient.call(5, packet)) // GetNextPacketSize
                if (packet.value == 0) {
                    // Windows sends nothing while nothing plays: feed silence so the lights settle.
                    if (System.nanoTime() - lastData > 100_000_000L) {
                        resampler.silence(rate / 10)
                        lastData = System.nanoTime()
                    }
                    Thread.sleep(8)
                    continue
                }
                check(captureClient.call(3, data, frames, flags, null, null)) // GetBuffer
                val n = frames.value
                if (flags.value and AUDCLNT_BUFFERFLAGS_SILENT != 0) {
                    resampler.silence(n)
                } else {
                    val p = data.value
                    for (i in 0 until n) {
                        var sum = 0f
                        for (c in 0 until channels) {
                            val offset = (i * blockAlign + c * (bits / 8)).toLong()
                            sum += when {
                                isFloat -> p.getFloat(offset)
                                bits == 16 -> p.getShort(offset) / 32768f
                                bits == 32 -> p.getInt(offset) / 2147483648f
                                else -> 0f
                            }
                        }
                        resampler.push(sum / channels)
                    }
                }
                captureClient.call(4, n) // ReleaseBuffer
                lastData = System.nanoTime()
            }
            client.call(11) // Stop
        } finally {
            captureClient?.release()
            client?.release()
            device?.release()
            enumerator.release()
            format?.let { Ole32.INSTANCE.CoTaskMemFree(it) }
        }
    }

    private fun check(hr: Int) {
        if (hr < 0) throw IllegalStateException("WASAPI error 0x${Integer.toHexString(hr)}")
    }

    /** Averages the PC's samples down to 16 kHz and hands out fixed-size blocks. */
    private class Resampler(srcRate: Int, dstRate: Int, private val frame: Int, private val out: (ShortArray) -> Unit) {
        private val step = srcRate.toDouble() / dstRate
        private var phase = 0.0
        private var sum = 0f
        private var count = 0
        private var block = ShortArray(frame)
        private var filled = 0

        fun push(sample: Float) {
            sum += sample
            count++
            phase += 1.0
            if (phase >= step) {
                phase -= step
                emit((sum / count).coerceIn(-1f, 1f))
                sum = 0f
                count = 0
            }
        }

        fun silence(samples: Int) = repeat(samples) { push(0f) }

        private fun emit(v: Float) {
            block[filled++] = (v * 32767f).toInt().toShort()
            if (filled == frame) {
                out(block)
                block = ShortArray(frame)
                filled = 0
            }
        }
    }

    /** A COM object pointer with calls by vtable slot. */
    private class Com(val pointer: Pointer) {
        fun call(slot: Int, vararg args: Any?): Int {
            val table = pointer.getPointer(0)
            val function = Function.getFunction(table.getPointer(slot.toLong() * com.sun.jna.Native.POINTER_SIZE))
            return function.invokeInt(arrayOf(pointer, *args))
        }

        fun release() = call(2)

        companion object {
            fun create(clsid: Guid.CLSID, iid: Guid.IID): Com {
                val ref = PointerByReference()
                val hr = Ole32.INSTANCE.CoCreateInstance(clsid, null, CLSCTX_ALL, iid, ref)
                if (hr.toInt() < 0) throw IllegalStateException("CoCreateInstance 0x${Integer.toHexString(hr.toInt())}")
                return Com(ref.value)
            }
        }
    }

    private companion object {
        val CLSID_MM_DEVICE_ENUMERATOR = Guid.CLSID("BCDE0395-E52F-467C-8E3D-C4579291692E")
        val IID_IMM_DEVICE_ENUMERATOR = Guid.IID("A95664D2-9614-4F35-A746-DE8DB63617E6")
        val IID_IAUDIO_CLIENT = Guid.IID("1CB9AD4C-DBFA-4c32-B178-C2F568A703B2")
        val IID_IAUDIO_CAPTURE_CLIENT = Guid.IID("C8ADBD64-E71E-48a0-A4DE-185C395CD317")
        const val CLSCTX_ALL = WTypes.CLSCTX_ALL
        const val AUDCLNT_STREAMFLAGS_LOOPBACK = 0x00020000
        const val AUDCLNT_BUFFERFLAGS_SILENT = 0x2
    }
}
