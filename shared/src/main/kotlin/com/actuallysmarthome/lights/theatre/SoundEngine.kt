package com.actuallysmarthome.lights.theatre

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Turns blocks of microphone samples into a light colour and brightness.
 * Pure maths, no Android: one [process] call per block of audio.
 */
class SoundEngine(private val sampleRate: Int) {
    data class Output(val h: Int, val s: Int, val v: Int, val smooth: Boolean, val level: Float, val active: Profile)

    // ---- filters: bass (< ~150 Hz) for kicks, treble (> ~3 kHz) for guitars, hats, cymbals ----
    private val bassAlpha = alpha(150.0)
    private val trebleAlpha = alpha(3000.0)
    private var bassLp = 0.0
    private var trebleLp = 0.0

    // ---- loudness tracking ----
    private var floorDb = -60f
    private var peakDb = -20f
    private var envelope = 0f
    private var flash = 0f

    // ---- beat tracking ----
    private var avgBass = 0.0
    private var avgFull = 0.0
    private var lastBeatMs = 0L
    private var beatsSinceChange = 0
    private var lastChangeMs = 0L
    private val beatTimes = ArrayDeque<Long>()

    // ---- colour: faded in RGB, so red to blue passes through purple, not round the whole rainbow ----
    private var rgb = hsvToRgb(265f, 1f)
    private var targetHue = 265f
    private var targetSat = 1000f
    private var paletteIndex = 0

    // ---- auto profile ----
    private var autoProfile = Profile.JAZZ
    private var candidate: Profile? = null
    private var lastVerdictMs = 0L
    private var trebleRatioAvg = 0.0
    private var levelSum = 0.0
    private var levelSqSum = 0.0
    private var levelCount = 0

    fun process(samples: ShortArray, n: Int, nowMs: Long, chosen: Profile, sensitivity: Float, singleHue: Int): Output {
        // 1. Energies.
        var full = 0.0
        var bass = 0.0
        var treble = 0.0
        for (i in 0 until n) {
            val x = samples[i] / 32768.0
            bassLp += bassAlpha * (x - bassLp)
            trebleLp += trebleAlpha * (x - trebleLp)
            val hi = x - trebleLp
            full += x * x
            bass += bassLp * bassLp
            treble += hi * hi
        }
        full /= n; bass /= n; treble /= n

        // 2. Loudness on an adaptive scale, so a quiet film and a loud party both use the full range.
        val db = (10 * log10(full + 1e-10)).toFloat()
        floorDb += if (db < floorDb) 0.3f * (db - floorDb) else 0.004f * (db - floorDb)
        peakDb = if (db > peakDb) db else peakDb - 0.04f
        peakDb = peakDb.coerceAtLeast(floorDb + 15f)
        val gain = 0.6f + sensitivity * 1.4f
        val loud = (((db - floorDb) / (peakDb - floorDb)) * gain).coerceIn(0f, 1f).pow(1.3f)

        // 3. Beats: a sudden jump in bass energy (kick drum), or in overall energy if there's no bass.
        val audible = db > floorDb + 8
        val bassBeat = avgBass > 0 && bass > avgBass * 2.0 && bass > 1e-6
        val fullBeat = avgFull > 0 && full > avgFull * 2.4
        val beat = audible && (bassBeat || fullBeat) && nowMs - lastBeatMs > 220
        avgBass = if (avgBass == 0.0) bass else avgBass * 0.93 + bass * 0.07
        avgFull = if (avgFull == 0.0) full else avgFull * 0.95 + full * 0.05
        if (beat) {
            lastBeatMs = nowMs
            beatTimes.addLast(nowMs)
        }
        while (beatTimes.isNotEmpty() && nowMs - beatTimes.first() > 8000) beatTimes.removeFirst()

        // 4. Which profile is in charge.
        trebleRatioAvg = trebleRatioAvg * 0.98 + (treble / (full + 1e-12)) * 0.02
        levelSum += loud; levelSqSum += loud * loud; levelCount++
        val profile = if (chosen == Profile.AUTO) autoPick(nowMs) else chosen

        // 5. Brightness.
        envelope += (if (loud > envelope) profile.attack else profile.release) * (loud - envelope)
        if (beat) flash = profile.flash
        val level = (envelope + flash).coerceIn(0f, 1f)
        flash *= 0.7f
        val v = ((profile.floor + (1f - profile.floor) * level) * 990f + 10f).toInt()

        // 6. Colour.
        if (profile == Profile.SINGLE) {
            targetHue = singleHue.toFloat(); targetSat = 1000f
            rgb = hsvToRgb(targetHue, 1f)
        } else {
            if (beat) beatsSinceChange++
            val held = nowMs - lastChangeMs >= profile.holdMs
            val quietTooLong = nowMs - lastChangeMs > 12_000
            if ((held && beatsSinceChange >= profile.beatsPerChange) || quietTooLong) {
                pickNext(profile)
                beatsSinceChange = 0
                lastChangeMs = nowMs
            }
            targetHue = (targetHue + profile.drift + 360f) % 360f
            val target = hsvToRgb(targetHue, targetSat / 1000f)
            for (i in 0..2) rgb[i] += (target[i] - rgb[i]) * profile.glide
        }
        val (h, s) = rgbToHs(rgb)
        return Output(h, s, v, profile.smooth, level, profile)
    }

    /** Hue (degrees) and saturation (0..1) at full value, as RGB 0..1. */
    private fun hsvToRgb(h: Float, s: Float): FloatArray {
        fun f(n: Int): Float {
            val k = (n + h / 60f) % 6f
            return 1f - s * maxOf(0f, minOf(k, 4f - k, 1f))
        }
        return floatArrayOf(f(5), f(3), f(1))
    }

    /** Back to hue 0..359 and saturation 0..1000; brightness is handled separately. */
    private fun rgbToHs(c: FloatArray): Pair<Int, Int> {
        val max = maxOf(c[0], c[1], c[2])
        val min = minOf(c[0], c[1], c[2])
        val d = max - min
        if (max <= 0f || d <= 1e-4f) return targetHue.toInt() % 360 to 0
        val h = when (max) {
            c[0] -> 60f * (((c[1] - c[2]) / d) % 6f)
            c[1] -> 60f * ((c[2] - c[0]) / d + 2f)
            else -> 60f * ((c[0] - c[1]) / d + 4f)
        }
        return ((h + 360f) % 360f).toInt() % 360 to ((d / max) * 1000f).toInt().coerceIn(0, 1000)
    }

    private fun pickNext(profile: Profile) {
        val palette = profile.palette
        if (palette.isEmpty()) return
        paletteIndex = if (palette.size == 1) 0 else (paletteIndex + 1 + Random.nextInt(palette.size - 1)) % palette.size
        val (h, s) = palette[paletteIndex]
        targetHue = h.toFloat()
        targetSat = s.toFloat()
    }

    /**
     * Rough music classification from the last 8 seconds:
     * few beats → atmospheric; very regular fast beats → electronic;
     * loud, bright (lots of treble) and busy → rock; moderate tempo → jazz; else pop.
     * A new verdict has to win twice in a row before it takes over, so it doesn't flicker.
     */
    private fun autoPick(nowMs: Long): Profile {
        if (nowMs - lastVerdictMs < 4000) return autoProfile
        lastVerdictMs = nowMs

        val beatsPerSecond = beatTimes.size / 8.0
        val intervals = beatTimes.zipWithNext { a, b -> (b - a).toDouble() }
        val regularity = if (intervals.size >= 4) {
            val mean = intervals.average()
            sqrt(intervals.sumOf { (it - mean) * (it - mean) } / intervals.size) / mean
        } else 1.0
        val meanLevel = if (levelCount > 0) levelSum / levelCount else 0.0
        val spread = if (levelCount > 0) sqrt(abs(levelSqSum / levelCount - meanLevel * meanLevel)) else 0.0
        levelSum = 0.0; levelSqSum = 0.0; levelCount = 0

        val verdict = when {
            beatsPerSecond < 0.6 -> Profile.ATMOSPHERIC
            beatsPerSecond >= 1.6 && regularity < 0.18 -> Profile.ELECTRONIC
            beatsPerSecond >= 1.4 && trebleRatioAvg > 0.12 && meanLevel > 0.35 -> Profile.ROCK
            beatsPerSecond < 1.4 && spread > 0.12 -> Profile.JAZZ
            else -> Profile.POP
        }
        if (verdict == autoProfile) {
            candidate = null
        } else if (verdict == candidate) {
            autoProfile = verdict
            candidate = null
            beatsSinceChange = Int.MAX_VALUE / 2 // switch colours straight away to show the change
        } else {
            candidate = verdict
        }
        return autoProfile
    }

    /** One-pole low-pass coefficient for cut-off [hz]. */
    private fun alpha(hz: Double): Double {
        val rc = 1.0 / (2 * Math.PI * hz)
        val dt = 1.0 / sampleRate
        return dt / (rc + dt)
    }
}
