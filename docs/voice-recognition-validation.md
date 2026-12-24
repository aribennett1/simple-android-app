# Portal voice recognition: Phases 1 and 2

Recognition remains offline using the existing Vosk model and combined grammar.
Every word in a completed result must have a numeric confidence in [0, 1] at or
above the configured threshold. The word list must exactly match the transcript.
Only the exact wake words `hey portal` followed by zero or one complete supported
command are accepted. Unknown, incomplete, malformed, and ambiguous results fail
closed. Partial hypotheses never execute or arm recognition.

A wake-only utterance arms recognition for less than 3,000 ms, measured using the
monotonic clock when its completed result arrives. A separate command must also
finish recognition before that deadline. Combined utterances such as `hey portal
change station` remain supported. Execution, rejected completed speech, microphone
shutdown, calls, and quiet periods clear activation. All five commands use the same
validation, including both `play` and `change station`.

## Configuration and diagnostics

Edit `AppConfig.kt` and rebuild/install:

- `VOICE_CONFIDENCE_THRESHOLD`: initially `0.90`, applied individually to wake and command words.
- `VOICE_ACTIVATION_WINDOW_MS`: initially `3_000`.
- `VOICE_DIAGNOSTICS_ENABLED`: initially `false`; enable temporarily for physical-device evaluation.

With diagnostics enabled, inspect `adb logcat -s PortalVoice:D`. Events include
completed transcripts and individual word confidences, wake activations, accepted
and rejected commands with reasons, microphone lifecycle, wall-clock timestamps,
monotonic timestamps, and idle/armed recognition state. These logs can contain
household conversation; disable diagnostics after evaluation. The app does not
record, save, or upload raw audio and does not upload these diagnostics. An
accepted event means validation passed; downstream quiet/call checks can still
prevent execution.

## Verification

Run `./gradlew testDebugUnitTest assembleDebug` with Java 17 and the Android SDK.
The JVM tests cover combined and separate commands, every word's threshold,
threshold configuration, exact wake matching, unsupported/unknown/ambiguous
speech, malformed JSON and missing scores, reset behavior, and expiration at the
three-second boundary.

Physical Portal validation is required before claiming effectiveness:

1. Enable diagnostics and install on the Android 9 Portal. Record threshold,
   build revision, test conditions, and results without recording audio.
2. Run at least 100 intentional first-attempt trials: each of the five commands,
   combined and separate wake/command forms, ten times each. Include normal
   household distances and background conversation. Target at least 95 successes;
   count repetitions as failed first attempts. Check rejected word confidences
   before making threshold changes, then repeat the controlled test.
3. Check commands without a wake phrase, similar wake phrases, incomplete commands,
   multiple commands, low-confidence speech, and commands completed at/after the
   activation deadline. Neither play nor station change should execute.
4. Verify quiet-period boundaries, quiet-period enforcement, WhatsApp calls,
   microphone release/reacquisition, pause, volume controls, and JStream station
   selection on the device.
5. Observe 72 hours of normal household use. Record unsolicited playback incidents
   and their diagnostic context. Target zero. Repeat after threshold changes.

Phase 3 (separate idle/armed grammars, a chime, and separate command utterances)
is deferred pending these results. No chime or two-stage grammar was introduced.
