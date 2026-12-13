package com.actuallysmarthome.desktop.theatre

import com.actuallysmarthome.lights.core.Env
import com.actuallysmarthome.lights.core.LightState
import com.actuallysmarthome.lights.core.LightsHub
import com.actuallysmarthome.lights.core.uptimeMillis
import com.actuallysmarthome.lights.theatre.Profile
import com.actuallysmarthome.lights.theatre.SoundEngine
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Theatre mode on the PC. Two independent inputs:
 *  - Screen: the lights take the colour of what's on screen (optionally a different part of the
 *    screen per light, like an ambilight).
 *  - Sound: what the PC plays drives brightness and beats (and the colour too, using the same
 *    styles as the phone, when the screen input is off).
 */
object DesktopTheatre {
    val running = MutableStateFlow(false)
    val level = MutableStateFlow(0f)
    val activeProfile = MutableStateFlow<Profile?>(null)

    /** The colour currently sent to each light (hue, saturation 0..1000, brightness 10..1000), for the preview. */
    val preview = MutableStateFlow<List<Triple<Int, Int, Int>>>(emptyList())

    @Volatile var useScreen = true
    @Volatile var useSound = true
    @Volatile var spread = false
    @Volatile var profile = Profile.AUTO
    @Volatile var sensitivity = 0.5f
    @Volatile var hue = 265
    @Volatile var compat = false

    @Volatile private var stopping = false
    private var worker: Thread? = null
    private var snapshot: Map<String, LightState> = emptyMap()

    fun load() {
        val s = Env.platform.settings("theatre")
        useScreen = s.get("screen")?.toBoolean() ?: true
        useSound = s.get("sound")?.toBoolean() ?: true
        spread = s.get("spread")?.toBoolean() ?: false
        profile = Profile.entries.firstOrNull { it.name == s.get("profile") } ?: Profile.AUTO
        sensitivity = s.get("sensitivity")?.toFloatOrNull() ?: 0.5f
        hue = s.get("hue")?.toIntOrNull() ?: 265
        compat = s.get("compat")?.toBoolean() ?: false
    }

    fun save() {
        Env.platform.settings("theatre").edit(
            mapOf(
                "screen" to useScreen.toString(), "sound" to useSound.toString(), "spread" to spread.toString(),
                "profile" to profile.name, "sensitivity" to sensitivity.toString(), "hue" to hue.toString(),
                "compat" to compat.toString(),
            ),
        )
    }

    @Synchronized
    fun start(hub: LightsHub) {
        if (running.value || (!useScreen && !useSound)) return
        save()
        val bulbs = hub.bulbs.value
        snapshot = bulbs.associate { it.id to it.state.value }
        bulbs.forEach {
            it.connect()
            it.colour(hue, 1000, 1000) // live colour needs the bulbs in colour mode
        }
        stopping = false
        running.value = true
        worker = Thread({ loop(hub) }, "theatre").apply { isDaemon = true; start() }
    }

    @Synchronized
    fun stop(hub: LightsHub) {
        if (!running.value) return
        stopping = true
        worker?.join(1500)
        worker = null
        running.value = false
        level.value = 0f
        activeProfile.value = null
        preview.value = emptyList()
        hub.bulbs.value.forEach { bulb -> snapshot[bulb.id]?.let(bulb::restore) }
        hub.onTheatreStopped()
    }

    private fun loop(hub: LightsHub) {
        val engine = SoundEngine(16_000)
        val sound = AtomicReference<SoundEngine.Output?>(null) // written by the audio thread
        val audio = if (useSound) {
            SystemAudio { block ->
                sound.set(engine.process(block, block.size, uptimeMillis(), profile, sensitivity, hue))
            }.also { it.start() }
        } else null
        val screen = if (useScreen) runCatching { ScreenColour() }.getOrNull() else null
        val smoothed = HashMap<Int, FloatArray>() // per zone, RGB 0..1, for gentle fades between scenes
        val lighting = HashMap<Int, Float>() // per zone, how lit the scene is (0 dark .. 1 bright)

        try {
            while (!stopping) {
                val started = uptimeMillis()
                val bulbs = hub.bulbs.value
                val zones = if (screen != null && spread && bulbs.size > 1) bulbs.size else 1
                val colours = screen?.let { s ->
                    runCatching { s.sample(zones) }.getOrNull()?.mapIndexed { i, c ->
                        val target = hsvToRgb(c.h, c.s)
                        val current = smoothed.getOrPut(i) { target.copyOf() }
                        for (k in 0..2) current[k] += (target[k] - current[k]) * GLIDE
                        val (h, sat) = rgbToHs(current)
                        // Brightness follows cuts to black quickly and brightens a little slower.
                        val before = lighting[i] ?: c.v
                        val lit = before + (c.v - before) * (if (c.v < before) DIM_GLIDE else GLIDE)
                        lighting[i] = lit
                        Triple(h, sat, lit)
                    }
                }
                val heard = sound.get()
                val shown = ArrayList<Triple<Int, Int, Int>>()
                bulbs.forEachIndexed { i, bulb ->
                    val colour = colours?.getOrNull(if (zones == 1) 0 else i)
                    val h = colour?.first ?: heard?.h ?: hue
                    val s = colour?.second ?: heard?.s ?: 1000
                    val v = when {
                        // Sound sets the intensity, scaled down when the picture is dark.
                        heard != null && colour != null -> (heard.v * scene(colour.third)).toInt().coerceAtLeast(10)
                        heard != null -> heard.v
                        colour != null -> (scene(colour.third) * 990f + 10f).toInt() // follow the picture
                        else -> 1000
                    }
                    val smooth = colour != null || heard?.smooth != false
                    bulb.live(h, s, v, smooth, compat)
                    shown += Triple(h, s, v)
                }
                preview.value = shown
                level.value = heard?.level ?: colours?.firstOrNull()?.third ?: 0f
                activeProfile.value = if (colours == null) heard?.active else null
                val spent = uptimeMillis() - started
                Thread.sleep((FRAME_MS - spent).coerceAtLeast(5))
            }
        } finally {
            audio?.stop()
            screen?.close()
        }
    }

    /**
     * How strongly to light the room for a picture this bright: black scenes go down to a few
     * percent, ordinary scenes stay close to full.
     */
    private fun scene(lit: Float): Float = 0.04f + 0.96f * Math.pow(minOf(1f, lit * 1.8f).toDouble(), 0.7).toFloat()

    private fun hsvToRgb(h: Float, s: Float): FloatArray {
        fun f(n: Int): Float {
            val k = (n + h / 60f) % 6f
            return 1f - s * maxOf(0f, minOf(k, 4f - k, 1f))
        }
        return floatArrayOf(f(5), f(3), f(1))
    }

    /** Hue 0..359 and saturation 0..1000 of an RGB colour (brightness is handled separately). */
    private fun rgbToHs(c: FloatArray): Pair<Int, Int> {
        val max = maxOf(c[0], c[1], c[2])
        val min = minOf(c[0], c[1], c[2])
        val d = max - min
        if (max <= 0f || d <= 1e-4f) return 0 to 0
        val h = when (max) {
            c[0] -> 60f * (((c[1] - c[2]) / d) % 6f)
            c[1] -> 60f * ((c[2] - c[0]) / d + 2f)
            else -> 60f * ((c[0] - c[1]) / d + 4f)
        }
        return ((h + 360f) % 360f).toInt() % 360 to ((d / max) * 1000f).toInt().coerceIn(0, 1000)
    }

    private const val FRAME_MS = 66L // about 15 updates a second, as fast as the bulbs take them
    private const val GLIDE = 0.3f
    private const val DIM_GLIDE = 0.55f
}
