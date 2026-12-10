package com.aribennett.portalnav

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Shell-only command injection for device checks; absent from release builds. */
class VoiceCommandTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val command = intent.getStringExtra("command") ?: return
        if (command in setOf("play", "pause", "louder", "quieter", "change station")) {
            PortalAccessibilityService.musicCommand(command)
        }
    }
}
