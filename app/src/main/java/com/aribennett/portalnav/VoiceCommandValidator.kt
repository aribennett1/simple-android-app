package com.aribennett.portalnav

import org.json.JSONObject

/** Validates completed Vosk results without Android, microphone, or playback dependencies. */
class VoiceCommandValidator(
    private val confidenceThreshold: Double = 0.90,
    private val activationWindowMs: Long = 3_000L
) {
    data class Word(val text: String, val confidence: Double)
    data class Recognition(val text: String, val words: List<Word>)
    data class Decision(val command: String? = null, val wakeActivated: Boolean = false,
                        val reason: String, val state: String)

    private var armedUntil: Long? = null

    init {
        require(confidenceThreshold.isFinite() && confidenceThreshold in 0.0..1.0)
        require(activationWindowMs > 0)
    }

    fun reset() { armedUntil = null }
    fun state(now: Long): String = if (armedUntil?.let { now < it } == true) "armed" else "idle"

    fun evaluate(result: Recognition?, now: Long): Decision {
        val expired = armedUntil?.let { now >= it } == true
        if (expired) reset()
        fun reject(reason: String): Decision {
            reset() // Rejected speech must not leave a playback opportunity open.
            return Decision(reason = reason, state = "idle")
        }
        if (result == null) return reject("malformed_result")
        val tokens = result.text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return reject("empty_result")
        if (tokens.contains("[unk]")) return reject("unknown_speech")
        if (result.words.map { it.text } != tokens) return reject("missing_or_mismatched_words")
        if (result.words.any { !it.confidence.isFinite() || it.confidence !in 0.0..1.0 }) {
            return reject("invalid_confidence")
        }
        val wake = tokens.take(2) == listOf("hey", "portal")
        if (wake && result.words.take(2).any { it.confidence < confidenceThreshold }) {
            return reject("low_wake_confidence")
        }
        val commandTokens = if (wake) tokens.drop(2) else tokens
        val command = commandTokens.joinToString(" ")
        if (commandTokens.isNotEmpty() && command !in COMMANDS) return reject("unsupported_or_ambiguous_command")
        if (!wake && state(now) != "armed") return reject(if (expired) "activation_expired" else "wake_required")
        if (result.words.drop(if (wake) 2 else 0).any { it.confidence < confidenceThreshold }) {
            return reject("low_command_confidence")
        }
        if (commandTokens.isEmpty()) {
            armedUntil = now + activationWindowMs
            return Decision(wakeActivated = true, reason = "wake_accepted", state = "armed")
        }
        reset()
        return Decision(command, wake, "command_accepted", "idle")
    }

    companion object {
        private val COMMANDS = setOf("play", "pause", "louder", "quieter", "change station")

        fun parse(json: String?): Recognition? = runCatching {
            val root = JSONObject(requireNotNull(json))
            // Alternative hypotheses are deliberately unsupported: never choose an ambiguous candidate.
            require(!root.has("alternatives"))
            val text = root.get("text") as String
            val entries = root.getJSONArray("result")
            val words = (0 until entries.length()).map { index ->
                val entry = entries.getJSONObject(index)
                val confidence = entry.get("conf") as Number
                Word(entry.get("word") as String, confidence.toDouble())
            }
            Recognition(text, words)
        }.getOrNull()
    }
}
