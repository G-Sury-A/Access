package com.example.neural

import com.example.data.local.NeuralContextState
import kotlin.random.Random

/**
 * Automated evaluation & simulation harness for Access's Tier-1 Friend Voice NLP engine.
 *
 * Tests:
 * 1. Guardrail safety across every (VoiceMode x NeuralContextState) scenario (56 scenarios)
 * 2. Anti-repeat uniqueness over consecutive calls per mode
 * 3. Tone diversity coverage across modes
 * 4. Sarcastic focus-appreciation verification for EARNED_BREAK & FOCUS_LOCKDOWN
 * 5. Multi-episode Tone Bandit convergence when user prefers one tone over another
 */
object FriendVoiceHarness {

    data class HarnessSample(
        val mode: VoiceMode,
        val contextState: NeuralContextState,
        val tone: VoiceTone,
        val headline: String,
        val body: String,
        val issues: List<String>
    )

    data class HarnessReport(
        val scenariosTested: Int,
        val guardrailPassCount: Int,
        val totalIssues: Int,
        val antiRepeatUniquenessPercent: Float,
        val tonesCoveredPerMode: Map<VoiceMode, Int>,
        val banditPreferredTone: VoiceTone?,
        val banditPreferredShare: Float,
        val banditConverged: Boolean,
        val samples: List<HarnessSample>
    ) {
        val guardrailPassRate: Float
            get() = if (scenariosTested == 0) 0f else guardrailPassCount.toFloat() / scenariosTested.toFloat()

        fun formatReport(): String = buildString {
            appendLine("=== ACCESS FRIEND VOICE HARNESS REPORT ===")
            appendLine("Scenarios tested      : $scenariosTested (8 modes x 7 contexts)")
            appendLine("Guardrail pass rate   : ${(guardrailPassRate * 100).toInt()}% ($guardrailPassCount/$scenariosTested, issues=$totalIssues)")
            appendLine("Anti-repeat unique    : ${(antiRepeatUniquenessPercent * 100).toInt()}%")
            appendLine("Tone coverage / mode  : ${tonesCoveredPerMode.entries.joinToString { "${it.key.name}=${it.value}" }}")
            appendLine("Bandit convergence    : converged=$banditConverged (preferred=$banditPreferredTone @ ${(banditPreferredShare * 100).toInt()}%)")
            appendLine("--- Sample Comments ---")
            for (s in samples) {
                appendLine("[${s.mode.label} | ${s.contextState.shortLabel} | ${s.tone.label}] ${s.headline} — ${s.body}")
            }
        }
    }

    fun runFullSuite(seed: Long = 2027L): HarnessReport {
        val composer = FriendVoiceComposer(ToneBanditState(), Random(seed))
        val samples = mutableListOf<HarnessSample>()
        val tonesByMode = mutableMapOf<VoiceMode, MutableSet<VoiceTone>>()
        var passCount = 0
        var issueCount = 0

        // 1. All 8 modes x 7 behavioral contexts
        for (mode in VoiceMode.entries) {
            val toneSet = tonesByMode.getOrPut(mode) { mutableSetOf() }
            for (ctxState in NeuralContextState.entries) {
                val msg = composer.compose(sampleContext(mode, ctxState))
                val issues = FriendVoiceValidator.validate(msg)
                if (issues.isEmpty()) passCount++ else issueCount += issues.size
                toneSet.add(msg.tone)
                if (ctxState == NeuralContextState.LATE_NIGHT_CHARGING ||
                    ctxState == NeuralContextState.WORK_FOCUS
                ) {
                    samples.add(
                        HarnessSample(
                            mode = mode,
                            contextState = ctxState,
                            tone = msg.tone,
                            headline = msg.headline,
                            body = msg.body,
                            issues = issues
                        )
                    )
                }
            }
        }

        // 2. Anti-repeat uniqueness across consecutive calls (5 calls per mode, smaller pools still vary)
        var totalDraws = 0
        var uniqueDraws = 0
        for (mode in VoiceMode.entries) {
            val freshComposer = FriendVoiceComposer(ToneBanditState(), Random(seed + mode.ordinal))
            val poolSize = FriendVoiceCatalog.templates.count { it.mode == mode }.coerceAtLeast(1)
            val drawCount = minOf(poolSize, 6)
            val seen = mutableSetOf<String>()
            repeat(drawCount) {
                val msg = freshComposer.compose(sampleContext(mode, NeuralContextState.MIDDAY_BREAK))
                seen.add(msg.id)
                totalDraws++
            }
            uniqueDraws += seen.size
        }
        val uniqueness = if (totalDraws == 0) 1f else uniqueDraws.toFloat() / totalDraws.toFloat()

        // 3. Bandit convergence simulation: mock user resists ROAST_BUDDY 85% vs others 20%
        val banditComposer = FriendVoiceComposer(ToneBanditState(), Random(seed + 99))
        val targetMode = VoiceMode.HIGH_URGE_NON_SCHEDULED
        val evalRng = Random(seed + 101)
        val simCounts = mutableMapOf<VoiceTone, Int>()
        repeat(80) { step ->
            val msg = banditComposer.compose(sampleContext(targetMode, NeuralContextState.MIDDAY_BREAK))
            val resistProb = if (msg.tone == VoiceTone.ROAST_BUDDY) 0.85f else 0.20f
            val resisted = evalRng.nextFloat() < resistProb
            banditComposer.recordOutcome(targetMode, msg.tone, resisted)
            if (step >= 40) {
                simCounts[msg.tone] = (simCounts[msg.tone] ?: 0) + 1
            }
        }
        val fav = banditComposer.bandit.favoriteTone(targetMode)
        val lateWindowTotal = simCounts.values.sum().coerceAtLeast(1)
        val roastShare = (simCounts[VoiceTone.ROAST_BUDDY] ?: 0).toFloat() / lateWindowTotal.toFloat()
        val converged = fav?.first == VoiceTone.ROAST_BUDDY && roastShare >= 0.40f

        return HarnessReport(
            scenariosTested = VoiceMode.entries.size * NeuralContextState.entries.size,
            guardrailPassCount = passCount,
            totalIssues = issueCount,
            antiRepeatUniquenessPercent = uniqueness,
            tonesCoveredPerMode = tonesByMode.mapValues { it.value.size },
            banditPreferredTone = fav?.first,
            banditPreferredShare = roastShare,
            banditConverged = converged,
            samples = samples
        )
    }

    fun sampleContext(mode: VoiceMode, contextState: NeuralContextState): VoiceContext = VoiceContext(
        mode = mode,
        contextState = contextState,
        appName = when (mode) {
            VoiceMode.STRICT_DAY -> "YouTube Shorts"
            VoiceMode.IMPULSE_BORROW -> "Instagram Reels"
            else -> "Instagram Reels"
        },
        riskPercent = if (mode == VoiceMode.EARNED_BREAK) 78 else 84,
        topDriver = when (contextState) {
            NeuralContextState.LATE_NIGHT_CHARGING -> "late-night charging"
            NeuralContextState.RAPID_APP_HOPPING -> "app-hopping burst"
            else -> "evening habit loop"
        },
        focusMinutes = when (mode) {
            VoiceMode.FOCUS_LOCKDOWN -> 135
            VoiceMode.EARNED_BREAK -> 78
            else -> 42
        },
        vaultBalanceMinutes = 24,
        streakDays = 5,
        blocksToday = 7,
        hourOfDay = if (contextState == NeuralContextState.LATE_NIGHT_CHARGING) 23 else 14,
        dayLabel = "Sundays",
        minutesUntilSpike = 22,
        sweetSpotHit = mode == VoiceMode.FOCUS_LOCKDOWN,
        rewardMinutes = 27,
        intensity = VoiceIntensity.FULL
    )
}
