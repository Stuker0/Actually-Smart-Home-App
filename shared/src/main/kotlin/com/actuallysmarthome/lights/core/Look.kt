package com.actuallysmarthome.lights.core

import org.json.JSONObject
import java.util.Locale

/** What a light should look like: white with a brightness and warmth, or a colour. */
data class LightState(
    val online: Boolean? = null, // null until the first connection attempt finishes
    val on: Boolean = false,
    val colour: Boolean = false,
    val bright: Int = 1000, // white brightness, 10..1000
    val temp: Int = 500, // 0 = warm .. 1000 = cool
    val h: Int = 0, // 0..360
    val s: Int = 1000, // 0..1000
    val v: Int = 1000, // colour brightness, 10..1000
    val countdownEnd: Long = 0L, // wall-clock ms when the bulb's own timer fires, 0 = none
) {
    /** Brightness shown on the slider, whichever mode the bulb is in. */
    val level: Int get() = if (colour) v else bright
}

/** A named atmosphere that can be applied to every light at once. */
data class Look(
    val name: String,
    val colour: Boolean,
    val bright: Int = 1000,
    val temp: Int = 0,
    val h: Int = 0,
    val s: Int = 1000,
    val v: Int = 1000,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name).put("colour", colour).put("bright", bright).put("temp", temp)
        .put("h", h).put("s", s).put("v", v)

    companion object {
        fun fromJson(o: JSONObject) = Look(
            name = o.getString("name"),
            colour = o.getBoolean("colour"),
            bright = o.optInt("bright", 1000),
            temp = o.optInt("temp", 0),
            h = o.optInt("h", 0),
            s = o.optInt("s", 1000),
            v = o.optInt("v", 1000),
        )

        fun of(state: LightState, name: String) =
            Look(name, state.colour, state.bright, state.temp, state.h, state.s, state.v)

        val builtIn = listOf(
            Look("Bright", colour = false, bright = 1000, temp = 700),
            Look("Warm", colour = false, bright = 750, temp = 0),
            Look("Reading", colour = false, bright = 900, temp = 450),
            Look("Dim", colour = false, bright = 120, temp = 0),
            Look("Sunset", colour = true, h = 22, s = 900, v = 700),
            Look("Relax", colour = true, h = 280, s = 600, v = 400),
            Look("Ocean", colour = true, h = 200, s = 900, v = 600),
            Look("Forest", colour = true, h = 120, s = 800, v = 500),
            Look("Romance", colour = true, h = 340, s = 850, v = 350),
            Look("Movie", colour = true, h = 230, s = 1000, v = 120),
        )
    }
}

/** Tuya colour_data_v2 encoding: 4 hex digits each for hue, saturation and value. */
fun hsvHex(h: Int, s: Int, v: Int): String =
    String.format(Locale.ROOT, "%04x%04x%04x", h.coerceIn(0, 360), s.coerceIn(0, 1000), v.coerceIn(0, 1000))
