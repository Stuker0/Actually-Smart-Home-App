package com.actuallysmarthome.lights.core

import com.actuallysmarthome.lights.tv.TvDiscovery
import java.io.InputStream

/*
 * The few things the shared logic needs from the system it runs on. The phone app and the PC
 * app each provide one Platform; everything else (talking to lights and TVs, schedules,
 * theatre maths) is the same code on both.
 */

/** A small key-value store: SharedPreferences on Android, a JSON file on the PC. */
interface Settings {
    fun get(key: String): String?

    /** Applies several changes at once; a null value removes the key. */
    fun edit(changes: Map<String, String?>)

    fun getSet(key: String): Set<String>
    fun putSet(key: String, value: Set<String>)
}

fun Settings.put(key: String, value: String?) = edit(mapOf(key to value))

interface Platform {
    /** A named group of settings, kept privately by the app. */
    fun settings(name: String): Settings

    /** Private app files (the device list). */
    fun readFile(name: String): String?
    fun writeFile(name: String, text: String)

    /** Runs [block] while broadcast packets can be received (Android needs a multicast lock). */
    fun <T> withBroadcasts(block: () -> T): T = block()

    /** Google TV / Android TV announce themselves over mDNS; each system has its own way to listen. */
    fun findAndroidTvs(millis: Long): List<TvDiscovery.Found>

    /** The offline city list used for sunrise and sunset. */
    fun openCities(): InputStream
}

/** The platform this process runs on. Set once at start-up. */
object Env {
    @Volatile private var current: Platform? = null

    val platform: Platform get() = current ?: error("Env.init was not called")

    fun init(platform: Platform) {
        current = platform
    }
}

/** Milliseconds from a clock that never jumps (unaffected by clock or time-zone changes). */
fun uptimeMillis(): Long = System.nanoTime() / 1_000_000
