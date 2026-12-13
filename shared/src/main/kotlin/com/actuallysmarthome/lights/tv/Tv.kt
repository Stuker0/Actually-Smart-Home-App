package com.actuallysmarthome.lights.tv

import com.actuallysmarthome.lights.core.DeviceConfig
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Remote-control buttons every supported TV understands. */
enum class TvKey { POWER, VOL_UP, VOL_DOWN, MUTE, UP, DOWN, LEFT, RIGHT, OK, BACK, HOME, PLAY_PAUSE, CH_UP, CH_DOWN }

/** TV platforms the app can talk to, each with its own local protocol. */
enum class TvBrand(val driver: String, val label: String) {
    GOOGLE("androidtv", "Google TV / Android TV"),
    SAMSUNG("samsung", "Samsung"),
    LG("lg", "LG"),
    ;

    companion object {
        fun of(driver: String): TvBrand? = entries.firstOrNull { it.driver == driver }
    }
}

/** The TV no longer recognises the app (it was reset, or the pairing was removed): pair again. */
class NotPairedException(message: String) : IOException(message)

/** One open control connection to a TV. Blocking calls; [Tv] runs them off the main thread. */
interface TvRemote {
    /** Connects with the saved pairing. Throws [NotPairedException] if the TV refuses the app. */
    fun connect()
    val isOpen: Boolean
    fun press(key: TvKey)
    fun close()
}

/**
 * A TV on the home screen. Keeps one connection open while the app is in use, sends button presses
 * in order on a single background thread, and wakes the TV over the network when it is off.
 */
class Tv(
    config: DeviceConfig,
    private val onConfigChanged: (Tv) -> Unit,
) {
    enum class Status { IDLE, CONNECTING, READY, WAKING, UNREACHABLE, NOT_PAIRED }

    @Volatile var config: DeviceConfig = config
        private set
    val id get() = config.id
    val brand get() = TvBrand.of(config.driver)

    private val _status = MutableStateFlow(Status.IDLE)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "tv-${config.id.takeLast(6)}") }
    private var remote: TvRemote? = null

    fun connect() = worker.execute { ensure() }

    fun disconnect() = worker.execute {
        remote?.close()
        remote = null
        if (_status.value != Status.NOT_PAIRED) _status.value = Status.IDLE
    }

    fun press(key: TvKey) = worker.execute {
        if (!ensure()) {
            // Off TVs usually drop off the network; a Wake-on-LAN packet switches them back on.
            if (key == TvKey.POWER && config.mac.isNotEmpty() && _status.value != Status.NOT_PAIRED) {
                Net.wake(config.mac)
                _status.value = Status.WAKING
            }
            return@execute
        }
        val sent = runCatching { remote!!.press(key) }.isSuccess
        if (!sent) {
            // The TV may have dropped an idle connection: reconnect once and retry.
            remote?.close()
            remote = null
            if (ensure()) runCatching { remote!!.press(key) }
        }
    }

    /** Remotes report a new token or MAC address through here so it is saved. */
    internal fun update(change: (DeviceConfig) -> DeviceConfig) {
        val next = change(config)
        if (next != config) {
            config = next
            onConfigChanged(this)
        }
    }

    private fun ensure(): Boolean {
        remote?.takeIf { it.isOpen }?.let { return true }
        remote?.close()
        _status.value = Status.CONNECTING
        val fresh = when (brand) {
            TvBrand.GOOGLE -> AndroidTvRemote(config.ip)
            TvBrand.SAMSUNG -> SamsungRemote(this)
            TvBrand.LG -> LgRemote(this)
            null -> null
        }
        if (fresh == null) {
            _status.value = Status.UNREACHABLE
            return false
        }
        return try {
            fresh.connect()
            remote = fresh
            _status.value = Status.READY
            true
        } catch (_: NotPairedException) {
            _status.value = Status.NOT_PAIRED
            false
        } catch (_: Exception) {
            _status.value = Status.UNREACHABLE
            false
        }
    }
}
