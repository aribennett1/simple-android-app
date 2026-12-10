package com.aribennett.portalnav

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** Briefly ducks other media while playing a soft confirmation at the new music volume. */
class VolumeFeedback(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    private var focus: AudioFocusRequest? = null
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun play() {
        stop()
        if (QuietSchedule.isQuiet(context) || audio.mode != AudioManager.MODE_NORMAL) return
        // The actual stream volume is never temporarily changed, so the beep samples
        // the new volume while only JStream's playback is attenuated by audio focus.
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener({ change -> if (change < 0) stop() }, handler)
            .build()
        try {
            if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                Log.w(TAG, "Volume feedback audio focus unavailable")
                return
            }
            focus = request
            val samples = ShortArray(4160) { index ->
                val t = index / 16000.0
                // Synthesized from the user's echo.mp3 reference: a steady ~350 Hz
                // fundamental with a fast attack, short hold, and decaying tail.
                val envelope = when {
                    t < 0.005 -> {
                        val attack = sin(PI * 0.5 * t / 0.005)
                        attack * attack
                    }
                    t < 0.115 -> 1.0
                    else -> exp(-(t - 0.115) / 0.030)
                } * min(1.0, (4159 - index) / 160.0)
                (32767 * envelope * sin(2 * PI * 350 * t)).toInt().toShort()
            }
            val player = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(16000)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build()
            track = player
            check(player.write(samples, 0, samples.size) == samples.size)
            // Allow the system's ducking ramp to finish before sounding the boop.
            handler.postDelayed({
                if (QuietSchedule.isQuiet(context)) {
                    stop()
                    return@postDelayed
                }
                try {
                    player.play()
                    Log.i(TAG, "Volume feedback playing with music ducked")
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Cannot start volume feedback", e)
                    stop()
                }
            }, 180)
            handler.postDelayed({ stop() }, 520)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Cannot play volume feedback", e)
            stop()
        }
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        track?.release()
        track = null
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }

    companion object {
        private const val TAG = "PortalVolume"
    }
}
