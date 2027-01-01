package com.example.neural

import com.example.data.local.NeuralContextState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FriendVoiceHarnessTest {

    @Test
    fun fullHarnessPassesGuardrailsDiversityAndBanditConvergence() {
        val report = FriendVoiceHarness.runFullSuite(seed = 2027L)
        println(report.formatReport())

        assertEquals(56, report.scenariosTested)
        assertEquals("Expected zero guardrail issues across all 56 scenarios", 0, report.totalIssues)
        assertEquals(1.0f, report.guardrailPassRate, 0.0001f)
        assertTrue(
            "Expected high anti-repeat uniqueness >= 0.90, got ${report.antiRepeatUniquenessPercent}",
            report.antiRepeatUniquenessPercent >= 0.90f
        )
        assertTrue(
            "Expected Tone Bandit to converge on ROAST_BUDDY, got ${report.banditPreferredTone} (${report.banditPreferredShare})",
            report.banditConverged
        )
        // Every mode should have at least 3 distinct tones represented in catalog
        for (mode in VoiceMode.entries) {
            val toneCount = FriendVoiceCatalog.templates.filter { it.mode == mode }.map { it.tone }.distinct().size
            assertTrue("Mode $mode has too few tones: $toneCount", toneCount >= 4)
        }
    }

    @Test
    fun validatorRejectsUnresolvedTokensToxicityAndLongCopy() {
        val badPlaceholder = VoiceMessage("x1", VoiceMode.IMPULSE_BORROW, VoiceTone.ROAST_BUDDY, "TAG", "Hi {app}", "Fine body")
        assertTrue(FriendVoiceValidator.validate(badPlaceholder).isNotEmpty())

        val badToxic = VoiceMessage("x2", VoiceMode.IMPULSE_BORROW, VoiceTone.ROAST_BUDDY, "TAG", "Wow", "You are such a loser")
        assertTrue(FriendVoiceValidator.validate(badToxic).isNotEmpty())

        val badLen = VoiceMessage("x3", VoiceMode.IMPULSE_BORROW, VoiceTone.ROAST_BUDDY, "TAG", "Short", "A".repeat(200))
        assertTrue(FriendVoiceValidator.validate(badLen).isNotEmpty())
    }

    @Test
    fun everyTemplatePassesGuardrailsInFullAndLightModes() {
        val composer = FriendVoiceComposer(ToneBanditState(), Random(77))
        for (tpl in FriendVoiceCatalog.templates) {
            val ctx = FriendVoiceHarness.sampleContext(tpl.mode, tpl.preferredContexts.firstOrNull() ?: NeuralContextState.MIDDAY_BREAK)
            val msg = composer.compose(ctx)
            val issues = FriendVoiceValidator.validate(msg)
            assertTrue("Template ${msg.id} failed validation: $issues", issues.isEmpty())
        }
        // Light mode skips ROAST_BUDDY-only entries
        val lightMsg = composer.compose(
            FriendVoiceHarness.sampleContext(VoiceMode.HIGH_URGE_NON_SCHEDULED, NeuralContextState.MIDDAY_BREAK)
                .copy(intensity = VoiceIntensity.LIGHT)
        )
        assertFalse("Light mode should avoid full ROAST_BUDDY templates", lightMsg.tone == VoiceTone.ROAST_BUDDY)

        // Off mode returns neutral message cleanly
        val offMsg = composer.compose(
            FriendVoiceHarness.sampleContext(VoiceMode.EARNED_BREAK, NeuralContextState.WORK_FOCUS)
                .copy(intensity = VoiceIntensity.OFF)
        )
        assertEquals("neutral_earned_break", offMsg.id)

        // Ensure "on today" phrasing is normalized cleanly to "today"
        val preSpikeToday = composer.compose(
            FriendVoiceHarness.sampleContext(VoiceMode.PRE_SPIKE, NeuralContextState.WORK_FOCUS)
                .copy(dayLabel = "today", intensity = VoiceIntensity.FULL)
        )
        assertFalse(
            "Should not contain awkward 'on today': ${preSpikeToday.body}",
            Regex("\\bon today\\b", RegexOption.IGNORE_CASE).containsMatchIn(preSpikeToday.body)
        )
    }

    @Test
    fun banditStateSerializesAndDeserializesRoundTrip() {
        val original = ToneBanditState()
        original.record(VoiceMode.HIGH_URGE_NON_SCHEDULED, VoiceTone.ROAST_BUDDY, resisted = true)
        original.record(VoiceMode.HIGH_URGE_NON_SCHEDULED, VoiceTone.ROAST_BUDDY, resisted = true)
        original.record(VoiceMode.HIGH_URGE_NON_SCHEDULED, VoiceTone.DRY_SARCASM, resisted = false)
        val json = original.serialize()

        val restored = ToneBanditState()
        restored.deserialize(json)
        assertEquals(2 to 2, restored.statsFor(VoiceMode.HIGH_URGE_NON_SCHEDULED, VoiceTone.ROAST_BUDDY))
        assertEquals(0 to 1, restored.statsFor(VoiceMode.HIGH_URGE_NON_SCHEDULED, VoiceTone.DRY_SARCASM))
    }
}
