package com.aribennett.portalnav

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Shell-only command injection for device checks; absent from release builds. */
class VoiceCommandTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.hasExtra("testQuietAt")) {
            val value = intent.getLongExtra("testQuietAt", -1)
            QuietSchedule.testNowMillis = value.takeIf { it >= 0 }
            VoiceControlService.start(context)
            return
        }
        if (intent.hasExtra("testDnd")) {
            val notifications = context.getSystemService(android.app.NotificationManager::class.java)
            if (notifications.isNotificationPolicyAccessGranted) {
                notifications.setInterruptionFilter(intent.getIntExtra("testDnd", 1))
            }
            return
        }
        val command = intent.getStringExtra("command") ?: return
        if (command in setOf("play", "pause", "louder", "quieter", "change station")) {
            PortalAccessibilityService.musicCommand(command)
        }
    }
}
