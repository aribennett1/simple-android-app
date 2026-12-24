package com.aribennett.portalnav

import org.junit.Assert.*
import org.junit.Test

class VoiceCommandValidatorTest {
    private fun recognition(text: String, vararg confidence: Double): VoiceCommandValidator.Recognition {
        val tokens = text.split(" ")
        return VoiceCommandValidator.Recognition(text, tokens.mapIndexed { i, word ->
            VoiceCommandValidator.Word(word, confidence.getOrElse(i) { 0.99 })
        })
    }

    @Test fun allCommandsWorkCombinedAndSeparately() {
        for (command in listOf("play", "pause", "louder", "quieter", "change station")) {
            val validator = VoiceCommandValidator()
            assertEquals(command, validator.evaluate(recognition("hey portal $command"), 100).command)
            assertTrue(validator.evaluate(recognition("hey portal"), 200).wakeActivated)
            assertEquals(command, validator.evaluate(recognition(command), 201).command)
            assertNull(validator.evaluate(recognition(command), 202).command)
        }
    }

    @Test fun everyWordMustMeetThresholdIncludingBothPlaybackCommands() {
        for (command in listOf("play", "change station")) {
            val text = "hey portal $command"
            for (index in text.split(" ").indices) {
                val scores = DoubleArray(text.split(" ").size) { 0.90 }
                scores[index] = 0.89999
                assertNull(VoiceCommandValidator().evaluate(recognition(text, *scores), 100).command)
            }
            assertEquals(command, VoiceCommandValidator().evaluate(
                recognition(text, *DoubleArray(text.split(" ").size) { 0.90 }), 100).command)
        }
    }

    @Test fun separateCommandsAlsoRequireEveryConfidence() {
        for (command in listOf("play", "change station")) {
            for (index in command.split(" ").indices) {
                val validator = VoiceCommandValidator()
                validator.evaluate(recognition("hey portal"), 100)
                val scores = DoubleArray(command.split(" ").size) { 0.99 }
                scores[index] = 0.89
                assertEquals("low_command_confidence", validator.evaluate(recognition(command, *scores), 101).reason)
                assertNull(validator.evaluate(recognition("play"), 102).command)
            }
        }
    }

    @Test fun exactWakeAndCompleteUnambiguousCommandRequired() {
        for (text in listOf("hey portals play", "hey portalplay", "hey portal play please", "hey portal change",
            "hey portal play pause", "[unk]", "hey portal [unk]", "play", "change station")) {
            assertNull(text, VoiceCommandValidator().evaluate(recognition(text), 0).command)
        }
    }

    @Test fun windowExpiresAtThreeSeconds() {
        for ((time, accepted) in listOf(3099L to true, 3100L to false, 5100L to false)) {
            val validator = VoiceCommandValidator()
            validator.evaluate(recognition("hey portal"), 100)
            val result = validator.evaluate(recognition("play"), time)
            assertEquals(accepted, result.command != null)
            if (!accepted) assertEquals("activation_expired", result.reason)
        }
    }

    @Test fun resetAndRejectedSpeechDisarm() {
        val validator = VoiceCommandValidator()
        validator.evaluate(recognition("hey portal"), 100)
        validator.reset()
        assertNull(validator.evaluate(recognition("play"), 101).command)
        validator.evaluate(recognition("hey portal"), 200)
        validator.evaluate(recognition("change"), 201)
        assertNull(validator.evaluate(recognition("play"), 202).command)
    }

    @Test fun invalidMissingAndMismatchedScoresFailClosed() {
        val validator = VoiceCommandValidator()
        for (score in listOf(Double.NaN, Double.POSITIVE_INFINITY, -0.1, 1.1)) {
            assertEquals("invalid_confidence", validator.evaluate(recognition("hey portal play", 1.0, 1.0, score), 100).reason)
        }
        assertNull(validator.evaluate(VoiceCommandValidator.Recognition("hey portal play", emptyList()), 100).command)
        val wrong = recognition("hey portal pause").copy(text = "hey portal play")
        assertEquals("missing_or_mismatched_words", validator.evaluate(wrong, 100).reason)
        assertNull(validator.evaluate(null, 100).command)
        assertNull(validator.evaluate(recognition(""), 100).command)
    }

    @Test fun thresholdIsConfigurable() {
        assertEquals("play", VoiceCommandValidator(0.8).evaluate(recognition("hey portal play", .8, .8, .8), 0).command)
        assertNull(VoiceCommandValidator(.95).evaluate(recognition("hey portal play", .94, .99, .99), 0).command)
    }

    @Test fun parsesOnlyCompleteWordResults() {
        val valid = """{"text":"hey portal play","result":[{"word":"hey","conf":0.99},{"word":"portal","conf":0.99},{"word":"play","conf":0.95}]}"""
        assertEquals("play", VoiceCommandValidator().evaluate(VoiceCommandValidator.parse(valid), 0).command)
        for (json in listOf(null, "bad json", "{}", """{"partial":"hey portal play"}""",
            """{"text":"hey portal play"}""", """{"text":"play","result":[{"word":"play"}]}""",
            """{"text":"play","result":[{"word":"play","conf":"0.99"}]}""",
            """{"alternatives":[],"text":"play","result":[]}""")) {
            assertNull(json, VoiceCommandValidator.parse(json))
        }
    }
}
