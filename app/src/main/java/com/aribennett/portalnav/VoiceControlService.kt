package com.aribennett.portalnav

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.*
import android.util.Log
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
    private val validator = VoiceCommandValidator(AppConfig.VOICE_CONFIDENCE_THRESHOLD, AppConfig.VOICE_ACTIVATION_WINDOW_MS)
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
                validator.reset()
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
        if (destroyed || speech != null || QuietSchedule.isQuiet(this) ||
            getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL) return
        try {
            val grammar = "[\"hey portal\",\"hey portal play\",\"hey portal pause\",\"hey portal louder\",\"hey portal quieter\",\"hey portal change station\",\"play\",\"pause\",\"louder\",\"quieter\",\"change station\",\"[unk]\"]"
            recognizer = Recognizer(model, 16000f, grammar).also { it.setWords(true) }
            speech = SpeechService(recognizer, 16000f).also { it.startListening(this) }
            diagnostic("listening_started")
            Log.i(TAG, "Listening for Hey Portal")
        } catch (e: Exception) {
            Log.e(TAG, "Cannot start microphone", e)
            stopSelf()
        }
    }

    override fun onResult(hypothesis: String?) = handle(hypothesis)
    override fun onFinalResult(hypothesis: String?) = handle(hypothesis)
    override fun onPartialResult(hypothesis: String?) = Unit // Never act on incomplete hypotheses.
    private fun handle(json: String?) {
        val now = SystemClock.elapsedRealtime()
        val result = VoiceCommandValidator.parse(json)
        diagnostic("recognition", now, "text=${result?.text} words=${result?.words}")
        val audio = getSystemService(AudioManager::class.java)
        if (destroyed || speech == null || QuietSchedule.isQuiet(this) || audio.mode != AudioManager.MODE_NORMAL) {
            validator.reset()
            diagnostic("rejected", now, "reason=recognition_disabled")
            return
        }
        val decision = validator.evaluate(result, now)
        if (decision.wakeActivated) diagnostic("wake_activated", now, "")
        diagnostic(if (decision.command != null) "accepted" else if (decision.wakeActivated) "armed" else "rejected",
            now, "reason=${decision.reason} command=${decision.command}")
        decision.command?.let { PortalAccessibilityService.musicCommand(it) }
    }

    private fun diagnostic(event: String, now: Long = SystemClock.elapsedRealtime(), detail: String = "") {
        if (AppConfig.VOICE_DIAGNOSTICS_ENABLED) {
            Log.d(TAG, "timestampMs=${System.currentTimeMillis()} elapsedMs=$now state=${validator.state(now)} event=$event $detail")
        }
    }
    override fun onError(exception: Exception?) {
        Log.e(TAG, "Speech error", exception)
        stopListening()
        handler.postDelayed({ if (!destroyed) startListening() }, 2000)
    }
    override fun onTimeout() {
        validator.reset()
        diagnostic("recognition_timeout")
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") stopSelf()
        return START_STICKY
    }
    override fun onBind(intent: Intent?) = null
    private fun stopListening() {
        validator.reset()
        if (speech != null) diagnostic("listening_stopped")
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
