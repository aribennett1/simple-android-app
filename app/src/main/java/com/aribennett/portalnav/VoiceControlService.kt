package com.aribennett.portalnav

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.*
import android.util.Log
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.util.concurrent.Executors

/** Always-on, on-device recognition. Audio is never saved or uploaded. */
class VoiceControlService : Service(), RecognitionListener {
    private val handler = Handler(Looper.getMainLooper())
    private val loader = Executors.newSingleThreadExecutor()
    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var speech: SpeechService? = null
    private var destroyed = false
    private var armedUntil = 0L
    private var quietMode: Boolean? = null
    private val monitor = object : Runnable {
        override fun run() {
            val audio = getSystemService(AudioManager::class.java)
            val quiet = QuietSchedule.isQuiet(this@VoiceControlService)
            if (quiet != quietMode) {
                quietMode = quiet
                Log.i("PortalQuiet", if (quiet) "Quiet period started: music and voice disabled" else "Quiet period ended: voice enabled; music stays paused")
            }
            if (quiet || audio.mode != AudioManager.MODE_NORMAL) {
                // Android 9 allows only one microphone consumer; release it for calls.
                stopListening()
                armedUntil = 0
            } else if (speech == null && model != null) {
                startListening()
            }
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("voice", "Hey Portal", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, VoiceControlService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        startForeground(7, Notification.Builder(this, "voice")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Listening for Hey Portal")
            .setContentText("Play, pause, louder, quieter, change station")
            .addAction(Notification.Action.Builder(null, "Stop listening", stop).build())
            .build())
        handler.post(monitor)
        loader.execute {
            try {
                val directory = File(filesDir, "voice-model")
                if (!File(directory, ".ready").exists()) {
                    directory.deleteRecursively()
                    copyAssets("voice-model", directory)
                    File(directory, ".ready").writeText("1")
                }
                val loaded = Model(directory.absolutePath)
                handler.post {
                    if (destroyed) loaded.close() else {
                        model = loaded
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Cannot load voice model", e)
                handler.post { stopSelf() }
            }
        }
    }

    private fun copyAssets(path: String, destination: File) {
        val children = assets.list(path).orEmpty()
        if (children.isEmpty()) {
            destination.parentFile?.mkdirs()
            assets.open(path).use { input -> destination.outputStream().use { input.copyTo(it) } }
        } else {
            destination.mkdirs()
            children.forEach { copyAssets("$path/$it", File(destination, it)) }
        }
    }

    private fun startListening() {
        if (QuietSchedule.isQuiet(this)) return
        try {
            val grammar = "[\"hey portal\",\"hey portal play\",\"hey portal pause\",\"hey portal louder\",\"hey portal quieter\",\"hey portal change station\",\"play\",\"pause\",\"louder\",\"quieter\",\"change station\",\"[unk]\"]"
            recognizer = Recognizer(model, 16000f, grammar)
            speech = SpeechService(recognizer, 16000f).also { it.startListening(this) }
            Log.i(TAG, "Listening for Hey Portal")
        } catch (e: Exception) {
            Log.e(TAG, "Cannot start microphone", e)
            stopSelf()
        }
    }

    override fun onResult(hypothesis: String?) = handle(hypothesis)
    override fun onFinalResult(hypothesis: String?) = handle(hypothesis)
    override fun onPartialResult(hypothesis: String?) = Unit
    private fun handle(json: String?) {
        if (QuietSchedule.isQuiet(this)) {
            armedUntil = 0
            return
        }
        val text = runCatching { JSONObject(json ?: "{}").optString("text").trim() }.getOrDefault("")
        val now = SystemClock.elapsedRealtime()
        val command = if (text.startsWith("hey portal")) {
            armedUntil = now + 5000
            text.removePrefix("hey portal").trim()
        } else if (now <= armedUntil) text else return
        if (command in setOf("play", "pause", "louder", "quieter", "change station")) {
            armedUntil = 0
            val audio = getSystemService(AudioManager::class.java)
            if (audio.mode == AudioManager.MODE_NORMAL) {
                Log.i(TAG, "Command: $command")
                PortalAccessibilityService.musicCommand(command)
            }
        }
    }
    override fun onError(exception: Exception?) {
        Log.e(TAG, "Speech error", exception)
        stopListening()
        handler.postDelayed({ if (!destroyed) startListening() }, 2000)
    }
    override fun onTimeout() = Unit
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") stopSelf()
        return START_STICKY
    }
    override fun onBind(intent: Intent?) = null
    private fun stopListening() {
        // Vosk shutdown() releases AudioRecord but does not stop its reader thread.
        // Cancel and join that thread before releasing the microphone or recognizer.
        speech?.cancel()
        speech?.shutdown()
        speech = null
        recognizer?.close()
        recognizer = null
    }

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        stopListening()
        model?.close()
        loader.shutdown()
        super.onDestroy()
    }
    companion object {
        private const val TAG = "PortalVoice"
        fun start(context: Context) {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                context.startForegroundService(Intent(context, VoiceControlService::class.java))
            }
        }
    }
}
