package com.actuallysmarthome.lights.theatre

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import com.actuallysmarthome.lights.MainActivity
import com.actuallysmarthome.lights.R
import com.actuallysmarthome.lights.core.LightState
import com.actuallysmarthome.lights.hub
import kotlinx.coroutines.flow.MutableStateFlow

/** Where theatre mode gets its sound from. */
enum class SoundSource(val label: String) {
    /** What this phone plays. The microphone stays off. */
    PHONE("Phone audio"),

    /** The room, through the microphone. Works with apps that block audio sharing, like Spotify. */
    MIC("Microphone"),
}

/** Settings and live status shared between the theatre screen and the service. */
object Theatre {
    val running = MutableStateFlow(false)
    val level = MutableStateFlow(0f) // 0..1, drives the meter in the UI
    val activeProfile = MutableStateFlow<Profile?>(null) // what Auto chose, for the UI

    /** True while music is playing but the app playing it won't share its sound. */
    val blocked = MutableStateFlow(false)

    @Volatile var profile = Profile.AUTO
    @Volatile var sensitivity = 0.5f
    @Volatile var compat = false
    @Volatile var hue = 265

    @Volatile var source = SoundSource.PHONE
        private set

    fun load(context: Context) {
        val saved = context.getSharedPreferences("theatre", Context.MODE_PRIVATE).getString("source", null)
        source = SoundSource.entries.firstOrNull { it.name == saved } ?: SoundSource.PHONE
    }

    fun setSource(context: Context, value: SoundSource) {
        source = value
        context.getSharedPreferences("theatre", Context.MODE_PRIVATE).edit().putString("source", value.name).apply()
    }
}

/**
 * Theatre mode: drives every light's colour and brightness from sound, either what the phone itself
 * plays (the microphone stays off; calls and notification sounds are excluded by Android) or the
 * room through the microphone. Only loudness and beats are computed; audio is never stored or sent.
 */
class TheatreService : Service() {
    @Volatile private var stopping = false
    private var worker: Thread? = null
    private var projection: MediaProjection? = null
    private var snapshot: Map<String, LightState> = emptyMap()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (worker != null) return START_NOT_STICKY
        val source = if (intent?.getStringExtra(EXTRA_SOURCE) == SoundSource.MIC.name) SoundSource.MIC else SoundSource.PHONE

        if (source == SoundSource.PHONE) {
            val consent = intent?.let { consentData(it) }
            if (consent == null || !phoneAudioSupported) {
                stopSelf()
                return START_NOT_STICKY
            }
            // Android requires the foreground notification to be up before the projection is taken.
            startInForeground(source)
            val manager = getSystemService(MediaProjectionManager::class.java)
            val granted = runCatching { manager.getMediaProjection(Activity.RESULT_OK, consent) }.getOrNull()
            if (granted == null) {
                stopSelf()
                return START_NOT_STICKY
            }
            granted.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() = stopSelf() // ended from the system's status-bar chip or by locking
            }, Handler(Looper.getMainLooper()))
            projection = granted
        } else {
            startInForeground(source)
        }

        val bulbs = hub.bulbs.value
        snapshot = bulbs.associate { it.id to it.state.value }
        bulbs.forEach {
            it.connect()
            it.colour(Theatre.hue, 1000, 1000) // live colour needs the bulbs in colour mode
        }
        stopping = false
        worker = Thread({ listen(source) }, "theatre").also { it.start() }
        Theatre.running.value = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopping = true
        worker?.join(500)
        worker = null
        projection?.stop()
        projection = null
        Theatre.running.value = false
        Theatre.level.value = 0f
        Theatre.activeProfile.value = null
        Theatre.blocked.value = false
        val lights = hub
        lights.bulbs.value.forEach { bulb -> snapshot[bulb.id]?.let(bulb::restore) }
        lights.onTheatreStopped()
        super.onDestroy()
    }

    private fun listen(source: SoundSource) {
        val rate = 16_000
        val frame = 1024 // 64 ms of audio: about 15 light updates a second
        val recorder = if (source == SoundSource.PHONE) phoneRecorder(rate, frame) else micRecorder(rate, frame)
        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder?.release()
            stopSelf()
            return
        }

        val audio = getSystemService(AudioManager::class.java)
        val engine = SoundEngine(rate)
        val samples = ShortArray(frame)
        val lights = hub
        var silentSince = 0L
        recorder.startRecording()
        try {
            while (!stopping) {
                val n = recorder.read(samples, 0, frame)
                if (n <= 0) continue
                val now = SystemClock.uptimeMillis()
                val out = engine.process(samples, n, now, Theatre.profile, Theatre.sensitivity, Theatre.hue)
                lights.live(out.h, out.s, out.v, out.smooth, Theatre.compat)
                Theatre.level.value = out.level
                Theatre.activeProfile.value = out.active

                // Apps like Spotify refuse to share their sound: capture then gives pure digital
                // silence while music is clearly playing. Tell the user so they can use the mic.
                if (source == SoundSource.PHONE) {
                    val digitalSilence = (0 until n).all { samples[it].toInt() == 0 }
                    silentSince = if (digitalSilence && audio.isMusicActive) silentSince.takeIf { it > 0 } ?: now else 0L
                    Theatre.blocked.value = silentSince > 0 && now - silentSince > 3000
                }
            }
        } finally {
            recorder.stop()
            recorder.release()
        }
    }

    @SuppressLint("MissingPermission") // checked by the activity before starting the service
    private fun phoneRecorder(rate: Int, frame: Int): AudioRecord? {
        val projection = projection ?: return null
        if (!phoneAudioSupported) return null
        // Only media, games and untagged app audio: never calls, alarms or notifications.
        val capture = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        return runCatching {
            AudioRecord.Builder()
                .setAudioFormat(format(rate))
                .setBufferSizeInBytes(bufferSize(rate, frame))
                .setAudioPlaybackCaptureConfig(capture)
                .build()
        }.getOrNull()
    }

    @SuppressLint("MissingPermission") // checked by the activity before starting the service
    private fun micRecorder(rate: Int, frame: Int): AudioRecord? {
        val audio = getSystemService(AudioManager::class.java)
        val source = if (audio.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") {
            MediaRecorder.AudioSource.UNPROCESSED // no automatic gain: keeps the music's dynamics
        } else {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        }
        return runCatching {
            AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize(rate, frame))
        }.getOrNull()
    }

    private fun format(rate: Int) = AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .setSampleRate(rate)
        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
        .build()

    private fun bufferSize(rate: Int, frame: Int) =
        maxOf(AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), frame * 4)

    private fun startInForeground(source: SoundSource) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Theatre mode", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, TheatreService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_bulb)
            .setContentTitle("Theatre mode is on")
            .setContentText(
                if (source == SoundSource.PHONE) "Your lights are following what this phone plays"
                else "Your lights are following the sound in the room",
            )
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null as Icon?, "Stop", stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val type = if (source == SoundSource.PHONE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(NOTIFICATION_ID, notification, type)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val CHANNEL = "theatre"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "stop"
        private const val EXTRA_CONSENT = "consent"
        private const val EXTRA_SOURCE = "source"

        /** Following the phone's own audio needs Android 10 or later. */
        val phoneAudioSupported get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

        /**
         * The system dialog that asks to share the phone's audio. Android only offers this as part
         * of screen sharing, but the app never captures the screen: it reads the sound alone.
         */
        fun consentIntent(context: Context): Intent {
            val manager = context.getSystemService(MediaProjectionManager::class.java)
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            } else {
                manager.createScreenCaptureIntent()
            }
        }

        /** Starts following the phone's audio, with the result of [consentIntent]. */
        fun startPhoneAudio(context: Context, consent: Intent) {
            context.startForegroundService(
                Intent(context, TheatreService::class.java)
                    .putExtra(EXTRA_SOURCE, SoundSource.PHONE.name)
                    .putExtra(EXTRA_CONSENT, consent),
            )
        }

        /** Starts listening through the microphone. */
        fun startMic(context: Context) {
            context.startForegroundService(
                Intent(context, TheatreService::class.java).putExtra(EXTRA_SOURCE, SoundSource.MIC.name),
            )
        }

        private fun consentData(intent: Intent): Intent? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(EXTRA_CONSENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_CONSENT)
            }

        fun stop(context: Context) {
            context.stopService(Intent(context, TheatreService::class.java))
        }
    }
}
