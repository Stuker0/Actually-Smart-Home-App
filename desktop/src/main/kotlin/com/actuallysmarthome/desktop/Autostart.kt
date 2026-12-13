package com.actuallysmarthome.desktop

import java.util.concurrent.TimeUnit

/**
 * "Start with Windows": an entry under the current user's Run key that opens the app hidden in
 * the tray, so schedules keep working after a restart. Only available in the installed app.
 */
object Autostart {
    private const val KEY = """HKCU\Software\Microsoft\Windows\CurrentVersion\Run"""
    private const val VALUE = "ActuallySmart"

    /** The installed app's .exe, or null when running from the build tools. */
    private val exe: String? get() = System.getProperty("jpackage.app-path")

    val available: Boolean get() = exe != null

    fun enabled(): Boolean = run("reg", "query", KEY, "/v", VALUE) == 0

    fun set(on: Boolean) {
        val path = exe ?: return
        if (on) {
            run("reg", "add", KEY, "/v", VALUE, "/t", "REG_SZ", "/d", "\"$path\" --tray", "/f")
        } else {
            run("reg", "delete", KEY, "/v", VALUE, "/f")
        }
    }

    private fun run(vararg command: String): Int = runCatching {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        process.inputStream.readAllBytes()
        if (process.waitFor(5, TimeUnit.SECONDS)) process.exitValue() else -1
    }.getOrDefault(-1)
}
