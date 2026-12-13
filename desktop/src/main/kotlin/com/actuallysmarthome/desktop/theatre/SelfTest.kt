package com.actuallysmarthome.desktop.theatre

import kotlin.math.sqrt

/**
 * `--selftest`: checks the two theatre inputs without touching any light. Prints the loudness of
 * what the PC plays for a few seconds, the screen colour, and the results for a few made-up
 * pictures, then exits.
 */
object SelfTest {
    private const val W = 64
    private const val H = 36

    fun run() {
        var blocks = 0
        var peak = 0.0
        val audio = SystemAudio { block ->
            var sum = 0.0
            for (x in block) sum += x.toDouble() * x
            val rms = sqrt(sum / block.size) / 32768.0
            blocks++
            if (rms > peak) peak = rms
        }
        audio.start()
        Thread.sleep(3000)
        audio.stop()
        println("audio: $blocks blocks in 3 s (expect ~47), peak level ${"%.3f".format(peak)}")

        ScreenColour().use { screen ->
            println("screen now: ${screen.sample(1).map(::fmt)}")
            val cases = linkedMapOf(
                // Film with black bars: mostly deep blue sky, a small bright red sign.
                "letterboxed blue + red sign" to picture { x, y ->
                    when {
                        y < 5 || y >= 31 -> 0x000000
                        x in 40..44 && y in 15..18 -> 0xFF2020
                        else -> 0x2050B0
                    }
                },
                "night scene (near black, dim blue)" to picture { x, _ -> if (x % 7 == 0) 0x101830 else 0x050508 },
                "pure black" to picture { _, _ -> 0x000000 },
                "white page with green logo" to picture { x, y -> if (x < 6 && y < 4) 0x20C040 else 0xF4F4F4 },
                "sunset: orange + purple" to picture { _, y -> if (y < 20) 0xF08030 else 0x603080 },
                "forest: mixed greens" to picture { x, y -> if ((x + y) % 3 == 0) 0x2E7D32 else if (x % 2 == 0) 0x558B2F else 0x1B3A1B },
            )
            cases.forEach { (name, pic) -> println("%-38s %s".format(name, fmt(screen.analyse(pic).first()))) }
            println("left/right zones of sunset+sea split: " + screen.analyse(picture { x, _ -> if (x < 32) 0xF08030 else 0x1060C0 }, 2).map(::fmt))
        }
    }

    private fun picture(colour: (x: Int, y: Int) -> Int) = IntArray(W * H) { colour(it % W, it / W) }

    private fun fmt(s: ScreenColour.Sample) = "h%3.0f s%.2f v%.2f".format(s.h, s.s, s.v)
}
