package com.aribennett.portalnav

object AppConfig {
    const val VOICE_CONFIDENCE_THRESHOLD = 0.90
    const val VOICE_ACTIVATION_WINDOW_MS = 3_000L
    // Opt-in logcat diagnostics include recognized household speech; no audio is recorded.
    const val VOICE_DIAGNOSTICS_ENABLED = false
    const val VOICE_VOLUME_MAX_PERCENT = 45
    const val WHATSAPP_PACKAGE = "com.whatsapp"
    const val GAS_ENDPOINT = "https://script.google.com/macros/s/AKfycbxeDIqqq6SrhiTcwahfNleueLvbbgvIV4Fxw-CQQA9oLwgz1_eHGI62qWVs2KAhRHHG/exec"
    const val PHOTO_DIR = "photos"
    const val SLIDESHOW_INTERVAL_MS = 30_000L
    const val SYNC_INTERVAL_MS = 6L * 60L * 60L * 1000L
}
