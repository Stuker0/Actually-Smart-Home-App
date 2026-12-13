package com.actuallysmarthome.lights.theatre

/**
 * How theatre mode turns sound into light. Calm profiles glide slowly between soft colours;
 * hard profiles cut to new colours on every beat and flash.
 */
enum class Profile(
    val label: String,
    val blurb: String,
    /** Hue (0..360) and saturation (0..1000) pairs to move between. */
    val palette: List<Pair<Int, Int>>,
    /** Let the bulb fade between updates (true) or jump instantly (false). */
    val smooth: Boolean,
    /** Fraction of the way to the target colour covered per update (1 = cut straight to it). */
    val glide: Float,
    /** Beats between colour changes. */
    val beatsPerChange: Int,
    /** Shortest time a colour is held, in ms, so fast music can't strobe through colours. */
    val holdMs: Int,
    /** Slow hue wander in degrees per update, for living, never-static colour. */
    val drift: Float,
    /** How fast brightness rises and falls with loudness. */
    val attack: Float,
    val release: Float,
    /** Lowest brightness (0..1), so calm passages never go fully dark. */
    val floor: Float,
    /** Extra brightness kick on a beat. */
    val flash: Float,
) {
    AUTO("Auto", "Listens and picks a style that fits the music", emptyList(), true, 0f, 0, 0, 0f, 0f, 0f, 0f, 0f),
    ATMOSPHERIC(
        "Atmospheric", "Slow, drifting blues and purples",
        listOf(210 to 900, 240 to 850, 265 to 800, 190 to 750, 290 to 700),
        smooth = true, glide = 0.03f, beatsPerChange = 8, holdMs = 2000, drift = 0.15f,
        attack = 0.25f, release = 0.06f, floor = 0.30f, flash = 0f,
    ),
    JAZZ(
        "Jazz", "Warm ambers and deep reds, gentle changes",
        listOf(28 to 950, 40 to 900, 12 to 850, 340 to 700, 285 to 600),
        smooth = true, glide = 0.06f, beatsPerChange = 4, holdMs = 900, drift = 0.05f,
        attack = 0.4f, release = 0.12f, floor = 0.22f, flash = 0.1f,
    ),
    POP(
        "Pop", "Bright colours that change on the beat",
        listOf(0 to 1000, 45 to 1000, 120 to 900, 190 to 1000, 230 to 1000, 290 to 900, 330 to 950),
        smooth = true, glide = 0.3f, beatsPerChange = 4, holdMs = 500, drift = 0f,
        attack = 0.6f, release = 0.22f, floor = 0.15f, flash = 0.15f,
    ),
    ROCK(
        "Rock", "Hard reds and oranges with white hits",
        listOf(0 to 1000, 15 to 1000, 30 to 1000, 0 to 0, 220 to 1000),
        smooth = false, glide = 1f, beatsPerChange = 1, holdMs = 225, drift = 0f,
        attack = 0.9f, release = 0.35f, floor = 0.05f, flash = 0.5f,
    ),
    ELECTRONIC(
        "Electronic", "Neon colours and fast cuts",
        listOf(300 to 1000, 180 to 1000, 260 to 1000, 120 to 1000, 330 to 1000),
        smooth = false, glide = 1f, beatsPerChange = 2, holdMs = 200, drift = 0f,
        attack = 0.9f, release = 0.4f, floor = 0.0f, flash = 0.4f,
    ),
    SINGLE(
        "One colour", "Your colour, breathing with the sound",
        emptyList(), smooth = false, glide = 1f, beatsPerChange = Int.MAX_VALUE, holdMs = 0, drift = 0f,
        attack = 0.7f, release = 0.2f, floor = 0.03f, flash = 0.15f,
    ),
}
