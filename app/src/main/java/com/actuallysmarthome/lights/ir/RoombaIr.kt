package com.actuallysmarthome.lights.ir

import android.content.Context
import android.hardware.ConsumerIrManager

/**
 * Drives a Roomba like iRobot's own infrared remote does, through the phone's IR blaster. Works
 * with robots that have no Wi-Fi (such as the 600 series 621/622). Like any remote, the phone
 * has to point at the robot, within a few metres.
 *
 * Each command is one byte. Every bit lasts 4 ms on a 38 kHz carrier: a 1 is 3 ms on and 1 ms
 * off, a 0 is 1 ms on and 3 ms off (iRobot Open Interface specification, "IR characters").
 */
object RoombaIr {
    enum class Command(val label: String, val code: Int) {
        CLEAN("Clean", 136),
        SPOT("Spot", 132),
        DOCK("Dock", 143),
        PAUSE("Pause", 137),
        POWER("Off", 138),
        LEFT("◀", 129),
        FORWARD("▲", 130),
        RIGHT("▶", 131),
    }

    private const val CARRIER_HZ = 38_000
    private const val REPEATS = 3 // the remote repeats while a button is held; a few copies make it reliable

    fun available(context: Context): Boolean =
        context.getSystemService(ConsumerIrManager::class.java)?.hasIrEmitter() == true

    /** Sends a command. Returns false if the phone has no IR blaster. */
    fun send(context: Context, command: Command): Boolean {
        val ir = context.getSystemService(ConsumerIrManager::class.java) ?: return false
        if (!ir.hasIrEmitter()) return false
        val pattern = ArrayList<Int>()
        repeat(REPEATS) { copy ->
            for (bit in 7 downTo 0) {
                val one = (command.code shr bit) and 1 == 1
                pattern += if (one) 3000 else 1000 // on, in microseconds
                pattern += if (one) 1000 else 3000 // off
            }
            if (copy < REPEATS - 1) pattern[pattern.lastIndex] += 16_000 // gap between copies
        }
        return runCatching { ir.transmit(CARRIER_HZ, pattern.toIntArray()) }.isSuccess
    }
}
