package com.aribennett.portalnav

import android.content.Context
import android.util.Log
import org.json.JSONObject

/** Epoch timestamps generated locally by Hebcal for 21209; no network or device timezone dependency. */
object QuietSchedule {
    data class Window(val start: Long, val end: Long)
    private var windows: List<Window>? = null
    private var validFrom = 0L
    private var validUntil = 0L
    // Only the shell-protected receiver in debug builds writes this for boundary checks.
    internal var testNowMillis: Long? = null

    @Synchronized
    private fun load(context: Context) {
        if (windows != null) return
        try {
            val data = JSONObject(context.assets.open("quiet-calendar.json").bufferedReader().use { it.readText() })
            validFrom = data.getLong("validFrom")
            validUntil = data.getLong("validUntil")
            val entries = data.getJSONArray("intervals")
            windows = (0 until entries.length()).map {
                val entry = entries.getJSONArray(it)
                Window(entry.getLong(0), entry.getLong(1))
            }
        } catch (e: Exception) {
            Log.e("PortalQuiet", "Offline calendar unavailable; keeping voice and music disabled", e)
            windows = emptyList()
        }
    }

    fun isQuiet(context: Context, now: Long = testNowMillis ?: System.currentTimeMillis()): Boolean {
        load(context)
        // Fail closed if the clock is wrong or the calendar needs regeneration.
        if (now < validFrom || now >= validUntil) return true
        val entries = windows.orEmpty()
        var low = 0
        var high = entries.lastIndex
        while (low <= high) {
            val middle = (low + high).ushr(1)
            val window = entries[middle]
            when {
                now < window.start -> high = middle - 1
                now >= window.end -> low = middle + 1
                else -> return true
            }
        }
        return false
    }
}
