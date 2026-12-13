package com.actuallysmarthome.lights

import android.app.Application
import android.content.Context
import com.actuallysmarthome.lights.core.Env
import com.actuallysmarthome.lights.core.LightsHub
import com.actuallysmarthome.lights.schedule.Scheduler
import com.actuallysmarthome.lights.theatre.Theatre

class App : Application() {
    val hub: LightsHub by lazy { LightsHub().apply { theatreRunning = { Theatre.running.value } } }

    override fun onCreate() {
        super.onCreate()
        Env.init(AndroidPlatform(this))
        // Some phones (Xiaomi especially) drop alarms when they kill an app: re-arm on every start.
        Scheduler.armAll(this)
        Theatre.load(this)
    }
}

val Context.hub: LightsHub get() = (applicationContext as App).hub
