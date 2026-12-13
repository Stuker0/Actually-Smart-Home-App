package com.actuallysmarthome.lights

import android.content.Context
import android.content.SharedPreferences
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.actuallysmarthome.lights.core.Platform
import com.actuallysmarthome.lights.core.Settings
import com.actuallysmarthome.lights.tv.TvBrand
import com.actuallysmarthome.lights.tv.TvDiscovery
import java.io.File
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** What the shared logic needs from Android: preferences, private files, Wi-Fi and mDNS. */
class AndroidPlatform(context: Context) : Platform {
    private val app = context.applicationContext

    override fun settings(name: String): Settings = PrefsSettings(app.getSharedPreferences(name, Context.MODE_PRIVATE))

    override fun readFile(name: String): String? = File(app.filesDir, name).takeIf { it.exists() }?.readText()

    override fun writeFile(name: String, text: String) {
        val target = File(app.filesDir, name)
        val tmp = File(target.path + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(target)
    }

    /** Wi-Fi drivers drop broadcast packets to save power unless an app holds a multicast lock. */
    override fun <T> withBroadcasts(block: () -> T): T {
        val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("discovery").apply {
            setReferenceCounted(false)
            acquire()
        }
        return try {
            block()
        } finally {
            lock.release()
        }
    }

    override fun openCities(): InputStream = app.assets.open("cities.tsv")

    @Suppress("DEPRECATION") // resolveService is the call available on every supported Android version
    override fun findAndroidTvs(millis: Long): List<TvDiscovery.Found> {
        val manager = app.getSystemService(NsdManager::class.java) ?: return emptyList()
        val queue = LinkedBlockingQueue<NsdServiceInfo>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) { queue += info }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, code: Int) = Unit
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
        }
        runCatching { manager.discoverServices("_androidtvremote2._tcp", NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { return emptyList() }
        val results = mutableListOf<TvDiscovery.Found>()
        val end = System.currentTimeMillis() + millis
        try {
            while (true) {
                val left = end - System.currentTimeMillis()
                if (left <= 0) break
                val service = queue.poll(left, TimeUnit.MILLISECONDS) ?: break
                // Android resolves one service at a time, so wait for each before the next.
                val done = CountDownLatch(1)
                var resolved: NsdServiceInfo? = null
                manager.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onServiceResolved(info: NsdServiceInfo) { resolved = info; done.countDown() }
                    override fun onResolveFailed(info: NsdServiceInfo, code: Int) { done.countDown() }
                })
                done.await(2500, TimeUnit.MILLISECONDS)
                val ip = resolved?.host?.hostAddress?.takeIf { ':' !in it } ?: continue // IPv4 only
                if (results.none { it.ip == ip }) results += TvDiscovery.Found(TvBrand.GOOGLE, service.serviceName, ip)
            }
        } finally {
            runCatching { manager.stopServiceDiscovery(listener) }
        }
        return results
    }
}

/** Settings on SharedPreferences. Reads any stored type as text, so older saved values still load. */
private class PrefsSettings(private val prefs: SharedPreferences) : Settings {
    override fun get(key: String): String? = prefs.all[key]?.takeIf { it !is Set<*> }?.toString()

    override fun edit(changes: Map<String, String?>) {
        val e = prefs.edit()
        changes.forEach { (k, v) -> if (v == null) e.remove(k) else e.putString(k, v) }
        e.apply()
    }

    override fun getSet(key: String): Set<String> = prefs.getStringSet(key, emptySet()).orEmpty()

    override fun putSet(key: String, value: Set<String>) {
        prefs.edit().putStringSet(key, value).apply()
    }
}
