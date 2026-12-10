package com.aribennett.portalnav

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log

/** Controls JStream's exported media service without ever starting an activity. */
class JStreamControl(private val context: Context) {
    private val volumeFeedback = VolumeFeedback(context)
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences("jstream-control", Context.MODE_PRIVATE)
    private var browser: MediaBrowser? = null
    private var busy = false
    private val timeout = Runnable { finish("JStream background connection timed out") }

    fun execute(command: String) {
        val audio = context.getSystemService(AudioManager::class.java)
        if (audio.mode != AudioManager.MODE_NORMAL) return
        if (command == "louder" || command == "quieter") {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                if (command == "louder") AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                0)
            volumeFeedback.play()
            return
        }
        if (command !in setOf("play", "pause", "change station") || busy) return
        busy = true
        handler.postDelayed(timeout, 8000)
        val connection = object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() {
                val connected = browser ?: return
                val controller = MediaController(context, connected.sessionToken)
                if (command == "pause") {
                    sendCommand("pause")
                    finish("pause (background)")
                } else if (command == "play") {
                    // JStream's MediaSession play() toggles; its service command is idempotent.
                    val state = controller.playbackState?.state
                    if (state != PlaybackState.STATE_PLAYING && state != PlaybackState.STATE_BUFFERING) {
                        sendCommand("play")
                    }
                    finish("play (background)")
                } else {
                    connected.subscribe("__HQ__", object : MediaBrowser.SubscriptionCallback() {
                        override fun onChildrenLoaded(parentId: String, children: MutableList<MediaBrowser.MediaItem>) {
                            if (browser !== connected) return
                            val currentName = controller.metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM)
                            val currentId = if (currentName != null) {
                                children.firstOrNull { it.description.title?.toString() == currentName }?.mediaId
                            } else prefs.getString("stationId", null)
                            val index = children.indexOfFirst { it.mediaId == currentId }
                            val target = (1..children.size).asSequence()
                                .map { children[(index + it).mod(children.size)] }
                                .firstOrNull { it.isPlayable && !isSkipped(it.description.title?.toString().orEmpty()) }
                            if (target == null) {
                                finish("No playable stations available")
                                return
                            }
                            controller.transportControls.playFromMediaId(target.mediaId, null)
                            prefs.edit().putString("stationId", target.mediaId).apply()
                            finish("Station: ${target.description.title} (background)")
                        }
                        override fun onError(parentId: String) = finish("Cannot load JStream station list")
                    })
                }
            }
            override fun onConnectionFailed() = finish("JStream background connection failed")
            override fun onConnectionSuspended() = finish("JStream background connection suspended")
        }
        try {
            browser = MediaBrowser(context, ComponentName(PACKAGE, "$PACKAGE.streamer.Streamer"), connection, Bundle())
                .also { it.connect() }
        } catch (e: Exception) {
            Log.e(TAG, "Cannot connect to JStream", e)
            finish("Cannot connect to JStream")
        }
    }

    fun release() {
        volumeFeedback.stop()
        handler.removeCallbacksAndMessages(null)
        browser?.disconnect()
        browser = null
    }

    private fun sendCommand(command: String) {
        context.startService(Intent("com.brochos.jstream.streamer")
            .setComponent(ComponentName(PACKAGE, "$PACKAGE.streamer.Streamer"))
            .putExtra("command", command))
    }

    private fun finish(message: String) {
        Log.i(TAG, message)
        handler.removeCallbacks(timeout)
        // Let the media callback start playback before releasing the browser binding.
        val completed = browser
        browser = null
        handler.postDelayed({ completed?.disconnect() }, 300)
        busy = false
    }

    companion object {
        private const val TAG = "PortalJStream"
        private const val PACKAGE = "com.brochos.jstream"
        fun isSkipped(name: String): Boolean {
            val normalized = name.lowercase().replace(Regex("[^a-z0-9]"), "")
            return normalized.startsWith("radiokolchai") || normalized == "jrootradio" || normalized == "geulafm"
        }
    }
}
