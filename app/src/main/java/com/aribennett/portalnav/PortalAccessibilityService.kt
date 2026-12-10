package com.aribennett.portalnav

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityEvent

class PortalAccessibilityService : AccessibilityService() {
    private val musicControl by lazy { JStreamControl(this) }
    private val handler = Handler(Looper.getMainLooper())
    private var state = CallState.IDLE
    private var lastIncomingAt = 0L
    private var answerStartedAt = 0L

    private var observedWhatsAppAudio = false
    private var normalAudioSince = 0L
    private var lastQuietPause = 0L
    private val audioMonitor = object : Runnable {
        override fun run() {
            // Enforce the music schedule even when the microphone listener is stopped.
            if (QuietSchedule.isQuiet(this@PortalAccessibilityService)) {
                val now = SystemClock.elapsedRealtime()
                if (lastQuietPause == 0L || now - lastQuietPause >= 30000) {
                    musicControl.release()
                    musicControl.execute("pause")
                    lastQuietPause = now
                }
            } else lastQuietPause = 0L
            checkCallAudio()
            handler.postDelayed(this, 500L)
        }
    }

    override fun onServiceConnected() {
        instance = this
        VoiceControlService.start(this)
        handler.removeCallbacks(audioMonitor)
        handler.post(audioMonitor)
        Log.i(TAG, "Accessibility service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.packageName?.toString() != AppConfig.WHATSAPP_PACKAGE) return
        inspectWhatsApp()
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        musicControl.release()
        if (instance === this) {
            instance = null
        }
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun inspectWhatsApp() {
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != AppConfig.WHATSAPP_PACKAGE) return
        val incoming = WhatsAppUiDetector.detectIncoming(root)
        if (incoming != null) {
            handleIncoming(incoming)
            return
        }

        val active = WhatsAppUiDetector.isActiveCall(root)
        if (active && state != CallState.ACTIVE) {
            state = CallState.ACTIVE
            Log.i(TAG, "WhatsApp call active")
            return
        }

    }

    private fun checkCallAudio() {
        val mode = getSystemService(AudioManager::class.java).mode
        val communication = mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_IN_CALL
        val whatsAppVisible = rootInActiveWindow?.packageName?.toString() == AppConfig.WHATSAPP_PACKAGE
        if (communication) {
            if (!observedWhatsAppAudio && whatsAppVisible) {
                observedWhatsAppAudio = true
                state = CallState.ACTIVE
                Log.i(TAG, "WhatsApp call audio started")
            }
            normalAudioSince = 0L
            return
        }
        // Ringing and other non-normal audio states cancel a pending return.
        if (!observedWhatsAppAudio || mode != AudioManager.MODE_NORMAL) {
            normalAudioSince = 0L
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (normalAudioSince == 0L) normalAudioSince = now
        if (now - normalAudioSince < 3_000L) return

        observedWhatsAppAudio = false
        normalAudioSince = 0L
        state = CallState.IDLE
        Log.i(TAG, "Call audio ended; returning to slideshow")
        startActivity(Intent(this, SlideshowActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun handleIncoming(incoming: IncomingCallUi) {
        val now = System.currentTimeMillis()
        if (state == CallState.ANSWERING && now - answerStartedAt < 8_000L) return
        if (now - lastIncomingAt < 5_000L) return
        lastIncomingAt = now
        state = CallState.INCOMING
        Log.i(TAG, "Incoming WhatsApp call detected: ${incoming.caller}")

        if (!ContactsMatcher.isSavedContact(this, incoming.caller)) {
            Log.i(TAG, "Incoming caller not verified as contact; not answering")
            return
        }

        state = CallState.ANSWERING
        answerStartedAt = now
        val swiped = swipeUp(incoming.answerNode)
        Log.i(TAG, "Answer swipe result: $swiped")
        if (swiped) {
            handler.postDelayed({ verifyAnswerProgress() }, 4_000L)
        } else {
            state = CallState.IDLE
        }
    }

    private fun verifyAnswerProgress() {
        val root = rootInActiveWindow
        when {
            WhatsAppUiDetector.isActiveCall(root) -> {
                state = CallState.ACTIVE
                Log.i(TAG, "WhatsApp call active after answer gesture")
            }
            WhatsAppUiDetector.detectIncoming(root) != null -> {
                state = CallState.IDLE
                Log.w(TAG, "WhatsApp still incoming after answer gesture; reset for retry")
            }
            state == CallState.ANSWERING -> {
                state = CallState.IDLE
                Log.i(TAG, "Answer gesture completed without active-call signal; reset for next call")
            }
        }
    }

    private fun swipeUp(node: AccessibilityNodeInfo): Boolean {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.isEmpty) return false

        val centerX = bounds.centerX().toFloat()
        val startY = bounds.centerY().toFloat()
        val distance = maxOf(bounds.height() * 2.2f, 260f)
        val endY = (startY - distance).coerceAtLeast(80f)
        val path = Path().apply {
            moveTo(centerX, startY)
            lineTo(centerX, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 450L))
            .build()
        return dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                Log.i(TAG, "Answer swipe completed")
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                Log.w(TAG, "Answer swipe cancelled")
            }
        }, handler)
    }

    private enum class CallState { IDLE, INCOMING, ANSWERING, ACTIVE }

    companion object {
        private const val TAG = "PortalNavWA"

        @Volatile
        private var instance: PortalAccessibilityService? = null

        fun musicCommand(command: String) {
            instance?.let { service ->
                service.handler.post { service.musicControl.execute(command) }
            }
        }

    }
}
