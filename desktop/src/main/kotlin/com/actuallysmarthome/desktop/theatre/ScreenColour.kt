package com.actuallysmarthome.desktop.theatre

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.platform.win32.GDI32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HBITMAP
import com.sun.jna.platform.win32.WinDef.HDC
import com.sun.jna.platform.win32.WinGDI
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Reads the main screen's colours: Windows shrinks the whole screen into a tiny 64×36 picture
 * (fast, done by the graphics driver), and the main colour of the scene is worked out from that.
 * Nothing is saved; each picture is thrown away straight after.
 */
class ScreenColour : AutoCloseable {
    /** A colour to show: hue 0..359, saturation and brightness 0..1. */
    data class Sample(val h: Float, val s: Float, val v: Float)

    private interface Gdi : StdCallLibrary {
        fun StretchBlt(dst: HDC, x: Int, y: Int, w: Int, h: Int, src: HDC, sx: Int, sy: Int, sw: Int, sh: Int, rop: Int): Boolean
        fun SetStretchBltMode(dc: HDC, mode: Int): Int
    }

    private val gdi: Gdi = Native.load("gdi32", Gdi::class.java, W32APIOptions.DEFAULT_OPTIONS)
    private val screen: HDC = User32.INSTANCE.GetDC(null)
    private val memory: HDC = GDI32.INSTANCE.CreateCompatibleDC(screen)
    private val bitmap: HBITMAP = GDI32.INSTANCE.CreateCompatibleBitmap(screen, W, H)
    private val pixels = Memory((W * H * 4).toLong())
    private val info = WinGDI.BITMAPINFO().apply {
        bmiHeader.biWidth = W
        bmiHeader.biHeight = -H // top-down rows
        bmiHeader.biPlanes = 1
        bmiHeader.biBitCount = 32
        bmiHeader.biCompression = WinGDI.BI_RGB
    }

    init {
        GDI32.INSTANCE.SelectObject(memory, bitmap)
        gdi.SetStretchBltMode(memory, HALFTONE) // averages pixels instead of skipping them
    }

    /**
     * Grabs the screen and returns one colour per zone ([zones] vertical strips, left to right),
     * so several lights can follow different parts of the picture. Black bars around a film or a
     * 4:3 video are left out, so they neither darken the room nor dilute the colour.
     */
    fun sample(zones: Int = 1): List<Sample> {
        val width = User32.INSTANCE.GetSystemMetrics(0) // SM_CXSCREEN: the main screen
        val height = User32.INSTANCE.GetSystemMetrics(1)
        gdi.StretchBlt(memory, 0, 0, W, H, screen, 0, 0, width, height, SRCCOPY)
        GDI32.INSTANCE.GetDIBits(memory, bitmap, 0, H, pixels, info, WinGDI.DIB_RGB_COLORS)
        return analyse(zones) { i -> pixels.getInt((i * 4).toLong()) }
    }

    /** The same analysis on a made-up 64×36 picture (0xRRGGBB per pixel), for checking it. */
    internal fun analyse(picture: IntArray, zones: Int = 1): List<Sample> = analyse(zones) { picture[it] }

    private inline fun analyse(zones: Int, pixel: (Int) -> Int): List<Sample> {
        for (i in 0 until W * H) {
            val p = pixel(i)
            red[i] = ((p shr 16) and 0xFF) / 255f
            green[i] = ((p shr 8) and 0xFF) / 255f
            blue[i] = (p and 0xFF) / 255f
        }
        val (top, bottom) = bars(H, W) { row, col -> peak(row * W + col) }
        val (left, right) = bars(W, H) { col, row -> peak(row * W + col) }
        val content = right - left
        return (0 until zones).map { z ->
            dominant(left + content * z / zones, left + content * (z + 1) / zones, top, bottom)
        }
    }

    private fun peak(i: Int) = max(red[i], max(green[i], blue[i]))

    /**
     * Black bars at both ends of one axis: whole lines that are nearly black. Returns the first
     * and one-past-last line of the picture. Never cuts more than a third from either side, so a
     * dark scene is not mistaken for bars.
     */
    private fun bars(lines: Int, across: Int, value: (line: Int, at: Int) -> Float): Pair<Int, Int> {
        fun dark(line: Int): Boolean {
            for (k in 0 until across) if (value(line, k) > BAR_LEVEL) return false
            return true
        }
        var start = 0
        while (start < lines / 3 && dark(start)) start++
        var end = lines
        while (end > lines - lines / 3 && dark(end - 1)) end--
        // A fully black screen has no bars, it is just dark.
        return if (start == lines / 3 && end == lines - lines / 3) 0 to lines else start to end
    }

    /**
     * The colour that best represents part of the picture. Each hue family gets a vote from
     * every pixel that has that colour, counting how much of the picture it covers first and how
     * vivid it is second, so the main colour of the scene wins over a small bright detail. Large
     * white or grey areas pull the result towards white; the brightness says how lit the scene
     * is, so a dark scene dims the lights.
     */
    private fun dominant(from: Int, to: Int, top: Int, bottom: Int): Sample {
        weight.fill(0f); hueX.fill(0f); hueY.fill(0f); satSum.fill(0f)
        var neutral = 0f
        var lit = 0f
        var count = 0
        for (y in top until bottom) for (x in from until to) {
            val i = y * W + x
            val r = red[i]
            val g = green[i]
            val b = blue[i]
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            lit += mx
            count++
            if (mx < DARK) continue // black: only lowers the brightness
            val d = mx - mn
            val s = d / mx
            if (s < GREY) { neutral += mx; continue }
            val h = when (mx) {
                r -> 60f * (((g - b) / d) % 6f)
                g -> 60f * ((b - r) / d + 2f)
                else -> 60f * ((r - g) / d + 4f)
            }.let { (it + 360f) % 360f }
            val bin = (h / (360f / BINS)).toInt().coerceIn(0, BINS - 1)
            // Mostly area, partly how vivid and bright the pixel is.
            val w = (0.4f + 0.6f * s) * (0.35f + 0.65f * mx)
            val rad = Math.toRadians(h.toDouble())
            weight[bin] += w
            hueX[bin] += (w * cos(rad)).toFloat()
            hueY[bin] += (w * sin(rad)).toFloat()
            satSum[bin] += s * w
        }
        if (count == 0) return Sample(35f, 0.1f, 0f)
        // Average brightness, with dark scenes pushed further down so they read as dark.
        val v = lit / count
        val brightness = (v * v * (3f - 2f * v)).coerceIn(0f, 1f)

        // The strongest family of hues (a bin with its two neighbours, about 30 degrees wide).
        var best = 0
        var bestScore = -1f
        for (i in 0 until BINS) {
            val score = weight[i] + weight[(i + 1) % BINS] + weight[(i + BINS - 1) % BINS]
            if (score > bestScore) { bestScore = score; best = i }
        }
        if (bestScore <= 0f) return Sample(35f, 0.1f, brightness) // only greys: warm white
        var x = 0f
        var y = 0f
        var sat = 0f
        for (o in -1..1) {
            val i = (best + o + BINS) % BINS
            x += hueX[i]; y += hueY[i]; sat += satSum[i]
        }
        val hue = ((Math.toDegrees(atan2(y.toDouble(), x.toDouble())).toFloat() + 360f) % 360f)
        // How much the scene is this colour rather than white/grey.
        val share = bestScore / (bestScore + 0.7f * neutral)
        // Bulbs look paler than screens at the same saturation, so lift it a little.
        val s = Math.pow((sat / bestScore).toDouble(), 0.75).toFloat() * Math.pow(share.toDouble(), 0.6).toFloat()
        return Sample(hue, s.coerceIn(0f, 1f), brightness)
    }

    private val red = FloatArray(W * H)
    private val green = FloatArray(W * H)
    private val blue = FloatArray(W * H)
    private val weight = FloatArray(BINS)
    private val hueX = FloatArray(BINS)
    private val hueY = FloatArray(BINS)
    private val satSum = FloatArray(BINS)

    override fun close() {
        GDI32.INSTANCE.DeleteObject(bitmap)
        GDI32.INSTANCE.DeleteDC(memory)
        User32.INSTANCE.ReleaseDC(null, screen)
    }

    private companion object {
        const val W = 64
        const val H = 36
        const val BINS = 36
        const val HALFTONE = 4
        const val SRCCOPY = 0x00CC0020
        const val BAR_LEVEL = 0.07f // brighter than this is picture, not a black bar
        const val DARK = 0.08f // darker than this counts as black
        const val GREY = 0.18f // less saturated than this counts as white/grey
    }
}
