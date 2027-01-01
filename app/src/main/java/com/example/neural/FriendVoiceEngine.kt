package com.example.neural

import com.example.data.local.NeuralContextState
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Intervention and coaching moments where Access's Tier-1 Friend Voice speaks up.
 */
enum class VoiceMode(val label: String) {
    HIGH_URGE_NON_SCHEDULED("High-Urge Block"),
    HIGH_URGE_VAULT_ACTIVE("Urge During Vault"),
    MINDFUL_OVERRIDE("Mindful Override"),
    IMPULSE_BORROW("Vault Borrow"),
    EARNED_BREAK("Earned Break"),
    FOCUS_LOCKDOWN("Focus Lock"),
    PRE_SPIKE("Pre-Spike Heads-Up"),
    STRICT_DAY("Strict Day")
}

/**
 * Playful friend personas learned per mode by the on-device Tone Bandit.
 */
enum class VoiceTone(val label: String, val badgeWord: String) {
    ROAST_BUDDY("Roast Buddy", "ROAST"),
    DRY_SARCASM("Dry Sarcasm", "SARCASTIC"),
    HYPE_FRIEND("Sarcastic Hype", "PROPS"),
    REALITY_CHECK("Witty Mirror", "MIRROR"),
    DEADPAN_CALM("Deadpan Calm", "DRY")
}

/**
 * User-controlled voice intensity dial (persisted in DataStore).
 */
enum class VoiceIntensity(val label: String) {
    OFF("Off"),
    LIGHT("Light"),
    FULL("Full Roast")
}

data class VoiceContext(
    val mode: VoiceMode,
    val contextState: NeuralContextState = NeuralContextState.MIDDAY_BREAK,
    val appName: String = "Reels",
    val riskPercent: Int = 0,
    val topDriver: String = "learned pattern",
    val focusMinutes: Int = 0,
    val vaultBalanceMinutes: Int = 0,
    val streakDays: Int = 0,
    val blocksToday: Int = 0,
    val hourOfDay: Int = 12,
    val dayLabel: String = "today",
    val minutesUntilSpike: Int = 20,
    val sweetSpotHit: Boolean = false,
    val rewardMinutes: Int = 0,
    val intensity: VoiceIntensity = VoiceIntensity.FULL
)

data class VoiceMessage(
    val id: String,
    val mode: VoiceMode,
    val tone: VoiceTone,
    val badgeTag: String,
    val headline: String,
    val body: String,
    val overrideHint: String = "Be mindful — stay within the time you choose."
)

data class VoiceTemplate(
    val id: String,
    val mode: VoiceMode,
    val tone: VoiceTone,
    val headline: String,
    val body: String,
    val overrideHint: String = "Be mindful — stay within the time you choose.",
    val preferredContexts: Set<NeuralContextState> = emptySet(),
    val allowInLightMode: Boolean = false
)

/**
 * Hard safety & UX validator ensuring witty roasts stay warm/friend-like and never break layouts.
 */
object FriendVoiceValidator {
    const val MAX_HEADLINE_LEN = 72
    const val MAX_BODY_LEN = 165

    private val BANNED_TOKENS = listOf(
        "loser", "pathetic", "worthless", "stupid", "idiot", "moron",
        "trash", "addict", "failure", "disgusting", "hate yourself",
        "kill yourself", "dumbass", "useless", "hopeless"
    )

    private val PLACEHOLDER_REGEX = Regex("\\{[a-zA-Z0-9_]+\\}")

    fun validate(message: VoiceMessage): List<String> {
        val issues = mutableListOf<String>()
        if (message.headline.isBlank()) issues.add("Empty headline")
        if (message.body.isBlank()) issues.add("Empty body")
        if (message.headline.length > MAX_HEADLINE_LEN) {
            issues.add("Headline too long (${message.headline.length} > $MAX_HEADLINE_LEN)")
        }
        if (message.body.length > MAX_BODY_LEN) {
            issues.add("Body too long (${message.body.length} > $MAX_BODY_LEN)")
        }
        if (PLACEHOLDER_REGEX.containsMatchIn(message.headline) ||
            PLACEHOLDER_REGEX.containsMatchIn(message.body) ||
            PLACEHOLDER_REGEX.containsMatchIn(message.overrideHint)
        ) {
            issues.add("Unresolved placeholder token")
        }
        val combined = "${message.headline} ${message.body} ${message.overrideHint}".lowercase()
        for (bad in BANNED_TOKENS) {
            if (combined.contains(bad)) {
                issues.add("Banned shaming term '$bad'")
            }
        }
        return issues
    }
}

/**
 * Lightweight per-(mode, tone) bandit tracking which tone actually gets the user off scrolling.
 * Stored as compact JSON inside SharedPreferences — zero Room schema migration needed.
 */
class ToneBanditState {
    private val stats = HashMap<String, IntArray>() // key -> [wins, trials]
    private val recentIds = ArrayDeque<String>()

    @Synchronized
    fun record(mode: VoiceMode, tone: VoiceTone, resisted: Boolean) {
        val k = key(mode, tone)
        val arr = stats.getOrPut(k) { IntArray(2) }
        if (resisted) arr[0]++
        arr[1]++
    }

    @Synchronized
    fun markShown(templateId: String) {
        recentIds.remove(templateId)
        recentIds.addLast(templateId)
        while (recentIds.size > MAX_RECENT_IDS) {
            recentIds.removeFirst()
        }
    }

    @Synchronized
    fun isRecentlyShown(templateId: String): Boolean = templateId in recentIds

    @Synchronized
    fun statsFor(mode: VoiceMode, tone: VoiceTone): Pair<Int, Int> {
        val arr = stats[key(mode, tone)] ?: return 0 to 0
        return arr[0] to arr[1]
    }

    @Synchronized
    fun totalTrials(): Int = stats.values.sumOf { it[1] }

    @Synchronized
    fun favoriteTone(mode: VoiceMode? = null): Pair<VoiceTone, Float>? {
        val candidates = if (mode != null) {
            stats.entries.filter { it.key.startsWith("${mode.name}:") }
        } else {
            val agg = HashMap<VoiceTone, IntArray>()
            for ((k, v) in stats) {
                val toneName = k.substringAfter(':')
                val tone = VoiceTone.entries.firstOrNull { it.name == toneName } ?: continue
                val a = agg.getOrPut(tone) { IntArray(2) }
                a[0] += v[0]
                a[1] += v[1]
            }
            return agg.entries
                .filter { it.value[1] >= 2 }
                .maxByOrNull { (it.value[0] + 1f) / (it.value[1] + 2f) }
                ?.let { (tone, v) -> tone to (v[0].toFloat() / max(1, v[1]).toFloat()) }
        }
        return candidates
            .filter { it.value[1] >= 2 }
            .maxByOrNull { (it.value[0] + 1f) / (it.value[1] + 2f) }
            ?.let { (k, v) ->
                val tone = VoiceTone.entries.firstOrNull { it.name == k.substringAfter(':') } ?: return null
                tone to (v[0].toFloat() / max(1, v[1]).toFloat())
            }
    }

    @Synchronized
    fun selectTone(mode: VoiceMode, allowedTones: List<VoiceTone>, rng: Random): VoiceTone {
        if (allowedTones.size <= 1) return allowedTones.firstOrNull() ?: VoiceTone.DEADPAN_CALM
        val modeTrials = allowedTones.sumOf { stats[key(mode, it)]?.get(1) ?: 0 }
        // Exploration bonus (UCB1-lite) with gentle jitter so voice stays playful and fresh
        return allowedTones.maxByOrNull { tone ->
            val arr = stats[key(mode, tone)]
            val wins = (arr?.get(0) ?: 0).toDouble()
            val trials = (arr?.get(1) ?: 0).toDouble()
            val posteriorMean = (wins + 1.5) / (trials + 3.0)
            val explore = 0.28 * sqrt(ln(modeTrials + 2.0) / (trials + 1.0))
            val jitter = rng.nextDouble() * 0.14
            posteriorMean + explore + jitter
        } ?: allowedTones.first()
    }

    @Synchronized
    fun serialize(): String {
        val pairs = stats.entries.sortedBy { it.key }.joinToString(",") { (k, v) ->
            "\"$k\":[${v[0]},${v[1]}]"
        }
        return "{$pairs}"
    }

    @Synchronized
    fun deserialize(raw: String?) {
        if (raw.isNullOrBlank()) return
        stats.clear()
        val entryRegex = Regex("\"([A-Z_]+:[A-Z_]+)\":\\[(\\d+),(\\d+)\\]")
        entryRegex.findAll(raw).forEach { match ->
            val k = match.groupValues[1]
            val wins = match.groupValues[2].toIntOrNull() ?: 0
            val trials = match.groupValues[3].toIntOrNull() ?: 0
            if (trials >= wins && trials in 0..100_000) {
                stats[k] = intArrayOf(wins, trials)
            }
        }
    }

    private fun key(mode: VoiceMode, tone: VoiceTone): String = "${mode.name}:${tone.name}"

    companion object {
        private const val MAX_RECENT_IDS = 8
    }
}

/**
 * Tier-1 on-device Neural Friend Voice engine.
 * Composes witty, sarcastic, supportive friend-like copy conditioned on:
 * - Current Neural intervention mode (`VoiceMode`)
 * - 7 zero-GPS behavioral modes (`NeuralContextState`)
 * - Live telemetry (`riskPercent`, `focusMinutes`, `blocksToday`, `vaultBalance`, `streakDays`)
 * - Per-mode Tone Bandit preferences learned from the user's real responses.
 */
class FriendVoiceComposer(
    val bandit: ToneBanditState = ToneBanditState(),
    private val rng: Random = Random.Default
) {

    fun compose(ctx: VoiceContext): VoiceMessage {
        if (ctx.intensity == VoiceIntensity.OFF) {
            return neutralFallback(ctx)
        }
        val modePool = FriendVoiceCatalog.templates.filter { tpl ->
            tpl.mode == ctx.mode && (ctx.intensity == VoiceIntensity.FULL || tpl.allowInLightMode)
        }.ifEmpty {
            FriendVoiceCatalog.templates.filter { it.mode == ctx.mode }
        }
        val freshModePool = modePool.filterNot { bandit.isRecentlyShown(it.id) }
        val selectablePool = freshModePool.ifEmpty { modePool }
        val tonesAvailable = selectablePool.map { it.tone }.distinct()
        val chosenTone = bandit.selectTone(ctx.mode, tonesAvailable, rng)
        val tonePool = selectablePool.filter { it.tone == chosenTone }.ifEmpty { selectablePool }

        // Prefer context-matched templates within the chosen fresh tone
        val contextMatched = tonePool.filter { ctx.contextState in it.preferredContexts }
        val finalPool = contextMatched.ifEmpty { tonePool }

        val template = finalPool[rng.nextInt(finalPool.size)]
        bandit.markShown(template.id)

        val rendered = VoiceMessage(
            id = template.id,
            mode = ctx.mode,
            tone = template.tone,
            badgeTag = "${template.tone.badgeWord} • ${ctx.contextState.shortLabel.uppercase()}",
            headline = interpolate(template.headline, ctx),
            body = interpolate(template.body, ctx),
            overrideHint = interpolate(template.overrideHint, ctx)
        )
        return if (FriendVoiceValidator.validate(rendered).isEmpty()) rendered else neutralFallback(ctx)
    }

    fun recordOutcome(mode: VoiceMode, tone: VoiceTone, resisted: Boolean) {
        bandit.record(mode, tone, resisted)
    }

    fun summaryLine(): String {
        val total = bandit.totalTrials()
        val fav = bandit.favoriteTone()
        return when {
            fav != null -> "Favorite tone: ${fav.first.label} (${(fav.second * 100).toInt()}% win • $total reactions)"
            total > 0 -> "Calibrating your humor ($total reactions logged)"
            else -> "Learning what actually gets you off scrolling"
        }
    }

    private fun neutralFallback(ctx: VoiceContext): VoiceMessage = when (ctx.mode) {
        VoiceMode.EARNED_BREAK -> VoiceMessage(
            id = "neutral_earned_break",
            mode = ctx.mode,
            tone = VoiceTone.DEADPAN_CALM,
            badgeTag = "EARNED BREAK",
            headline = "Earned Break • ${ctx.appName}",
            body = "You focused for ${formatDur(ctx.focusMinutes)} before this window. Take a mindful break — not counted as an urge."
        )
        VoiceMode.FOCUS_LOCKDOWN -> VoiceMessage(
            id = "neutral_focus_lock",
            mode = ctx.mode,
            tone = VoiceTone.DEADPAN_CALM,
            badgeTag = "FOCUS LOCK",
            headline = "Focus Lockdown Active",
            body = "Blocking short video across all enabled apps for ${formatDur(ctx.focusMinutes)}."
        )
        VoiceMode.PRE_SPIKE -> VoiceMessage(
            id = "neutral_pre_spike",
            mode = ctx.mode,
            tone = VoiceTone.DEADPAN_CALM,
            badgeTag = "HEADS UP",
            headline = "Urge window in ${ctx.minutesUntilSpike}m",
            body = "On ${ctx.dayLabel}, risk climbs to ${ctx.riskPercent}%. Stay locked in now to earn a break."
        )
        VoiceMode.MINDFUL_OVERRIDE -> VoiceMessage(
            id = "neutral_mindful_override",
            mode = ctx.mode,
            tone = VoiceTone.DEADPAN_CALM,
            badgeTag = "TIME UNLOCKED",
            headline = "Mindful override active",
            body = "Be mindful — stay within the time you choose.",
            overrideHint = "Be mindful — stay within the time you choose."
        )
        VoiceMode.STRICT_DAY -> VoiceMessage(
            id = "neutral_strict_day",
            mode = ctx.mode,
            tone = VoiceTone.DEADPAN_CALM,
            badgeTag = "STRICT DAY",
            headline = "${ctx.appName} Locked",
            body = "Your shared Strict Day allowance is done for today. Time Vault stays closed."
        )
        else -> VoiceMessage(
            id = "neutral_${ctx.mode.name.lowercase()}",
            mode = ctx.mode,
            tone = VoiceTone.DEADPAN_CALM,
            badgeTag = "ACCESS SHIELD",
            headline = "${ctx.appName} Paused",
            body = "Outside your scheduled window. Take a breath or borrow from your Time Vault."
        )
    }

    private fun interpolate(template: String, ctx: VoiceContext): String {
        val safeApp = ctx.appName.ifBlank { "Reels" }.replace(" Reels", "").replace(" Shorts", "").replace(" Video", "").replace(" Spotlight", "")
        val safeDriver = ctx.topDriver.ifBlank { "habit loop" }
        val safeFocus = formatDur(if (ctx.focusMinutes > 0) ctx.focusMinutes else 45)
        val safeReward = "${ctx.rewardMinutes.coerceAtLeast(2)}m"
        val safeDay = ctx.dayLabel.ifBlank { "today" }
        val safeBlocks = ctx.blocksToday.coerceAtLeast(1)
        val safeStreak = ctx.streakDays.coerceAtLeast(1)
        val safeVault = "${ctx.vaultBalanceMinutes.coerceAtLeast(0)}m"
        val dayPhrase = if (safeDay.equals("today", ignoreCase = true)) "today" else "on $safeDay"
        return template
            .replace("on {day}", dayPhrase)
            .replace("On {day}", dayPhrase.replaceFirstChar { it.uppercaseChar() })
            .replace("{app}", safeApp)
            .replace("{risk}", "${ctx.riskPercent.coerceIn(0, 99)}%")
            .replace("{driver}", safeDriver)
            .replace("{focus}", safeFocus)
            .replace("{vault}", safeVault)
            .replace("{streak}", "${safeStreak}d")
            .replace("{blocks}", "$safeBlocks")
            .replace("{mins}", "${ctx.minutesUntilSpike.coerceAtLeast(1)}m")
            .replace("{day}", safeDay)
            .replace("{reward}", safeReward)
    }

    companion object {
        fun formatDur(minutes: Int): String {
            val m = minutes.coerceAtLeast(0)
            val h = m / 60
            val rem = m % 60
            return when {
                h > 0 && rem > 0 -> "${h}h ${rem}m"
                h > 0 -> "${h}h"
                else -> "${rem}m"
            }
        }
    }
}

/**
 * Curated library of warm, witty, friend-like roasts and sarcastic focus praise.
 * Zero shaming, zero cruelty — feels like a sharp best friend protecting your time.
 */
object FriendVoiceCatalog {
    val templates: List<VoiceTemplate> = listOf(
        // ── HIGH_URGE_NON_SCHEDULED (Stage 1 merged overlay) ─────────────────
        VoiceTemplate(
            id = "hun_roast_1",
            mode = VoiceMode.HIGH_URGE_NON_SCHEDULED,
            tone = VoiceTone.ROAST_BUDDY,
            headline = "Caught you red-thumbed",
            body = "You opened {app} like your fingers have their own Wi-Fi. {risk} urge risk says close it, legend.",
            preferredContexts = setOf(NeuralContextState.RAPID_APP_HOPPING, NeuralContextState.MIDDAY_BREAK)
        ),
        VoiceTemplate(
            id = "hun_roast_2",
            mode = VoiceMode.HIGH_URGE_NON_SCHEDULED,
            tone = VoiceTone.ROAST_BUDDY,
            headline = "Plugged in & scrolling?",
            body = "Phone on the charger, brain off the clock. {app} at {risk} risk is a trap — go sleep or stretch.",
            preferredContexts = setOf(NeuralContextState.LATE_NIGHT_CHARGING, NeuralContextState.EVENING_WINDDOWN)
        ),
        VoiceTemplate(
            id = "hun_roast_3",
            mode = VoiceMode.HIGH_URGE_NON_SCHEDULED,
            tone = VoiceTone.ROAST_BUDDY,
            headline = "Bro, didn't we just do this?",
            body = "Rebound scrolling {app} already? That algorithm isn't missing you, promise. Time's locked for now.",
            preferredContexts = setOf(NeuralContextState.POST_SESSION_REBOUND)
        ),
        VoiceTemplate(
            id = "hun_sarcasm_1",
            mode = VoiceMode.HIGH_URGE_NON_SCHEDULED,
            tone = VoiceTone.DRY_SARCASM,
            headline = "Oh, an 'urgent' {app} check",
            body = "Sure, I totally believe {app} has breaking news right now ({risk} risk, driven by {driver}).",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "hun_sarcasm_2",
            mode = VoiceMode.HIGH_URGE_NON_SCHEDULED,
            tone = VoiceTone.DRY_SARCASM,
            headline = "Very productive detour",
            body = "Nothing screams deep work like opening {app} mid-focus. Nice try — {risk} urge risk says nope.",
            preferredContexts = setOf(NeuralContextState.WORK_FOCUS),
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "hun_sarcasm_3",
            mode = VoiceMode.HIGH_URGE_NON_SCHEDULED,
            tone = VoiceTone.DRY_SARCASM,
            headline = "Good morning, dopamine goblin",
            body = "Barely awake and already hunting {app}? Drink water first, then argue with your {risk} urge risk.",
            preferredContexts = setOf(NeuralContextState.MORNING_WAKEUP)
        ),
        VoiceTemplate(
            id = "hun_mirror_1",
            mode = VoiceMode.HIGH_URGE_NON_SCHEDULED,
            tone = VoiceTone.REALITY_CHECK,
            headline = "Plot twist: you've won {blocks}x",
            body = "You're already at {blocks} saves today with a {streak} streak. Don't trade that for 12-second clips.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "hun_mirror_2",
            mode = VoiceMode.HIGH_URGE_NON_SCHEDULED,
            tone = VoiceTone.REALITY_CHECK,
            headline = "Your brain is bored, not broken",
            body = "{driver} is hitting {risk} right now. Staring at a wall for 30s honestly beats burning {vault}.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "hun_hype_1",
            mode = VoiceMode.HIGH_URGE_NON_SCHEDULED,
            tone = VoiceTone.HYPE_FRIEND,
            headline = "Main character check",
            body = "Future-you is literally cheering from the couch begging you to back out of {app}. Be cool.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "hun_deadpan_1",
            mode = VoiceMode.HIGH_URGE_NON_SCHEDULED,
            tone = VoiceTone.DEADPAN_CALM,
            headline = "Nope. Not this hour.",
            body = "{app} is paused at {risk} urge risk ({driver}). Take a breath and walk it off.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "hun_roast_4",
            mode = VoiceMode.HIGH_URGE_NON_SCHEDULED,
            tone = VoiceTone.ROAST_BUDDY,
            headline = "Thumb Olympics gold medalist",
            body = "App-hopping straight into {app} at {risk} risk? Put the phone down like it owes you money.",
            preferredContexts = setOf(NeuralContextState.RAPID_APP_HOPPING)
        ),
        VoiceTemplate(
            id = "hun_sarcasm_4",
            mode = VoiceMode.HIGH_URGE_NON_SCHEDULED,
            tone = VoiceTone.DRY_SARCASM,
            headline = "Fascinating timing",
            body = "Closed window + {risk} urge spike + {app}. Shocked. Truly shocked. Time picker stays greyed out."
        ),

        // ── HIGH_URGE_VAULT_ACTIVE (Urge spike while Vault time is running) ──
        VoiceTemplate(
            id = "huv_roast_1",
            mode = VoiceMode.HIGH_URGE_VAULT_ACTIVE,
            tone = VoiceTone.ROAST_BUDDY,
            headline = "Even on your own time?",
            body = "I know your Vault clock is running, friend, but {risk} risk says you're about to blink and lose it all."
        ),
        VoiceTemplate(
            id = "huv_sarcasm_1",
            mode = VoiceMode.HIGH_URGE_VAULT_ACTIVE,
            tone = VoiceTone.DRY_SARCASM,
            headline = "Speedrunning your Vault?",
            body = "Bold strategy opening {app} during a {risk} spike ({driver}). Sure you want to spend minutes on this?",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "huv_mirror_1",
            mode = VoiceMode.HIGH_URGE_VAULT_ACTIVE,
            tone = VoiceTone.REALITY_CHECK,
            headline = "Quick pit stop",
            body = "You earned {vault} the hard way. Pause 5 seconds — is {app} really how you wanna spend it?",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "huv_hype_1",
            mode = VoiceMode.HIGH_URGE_VAULT_ACTIVE,
            tone = VoiceTone.HYPE_FRIEND,
            headline = "Protect that stash",
            body = "Look at that {streak} streak. Ditching {app} right now is a peak discipline flex."
        ),
        VoiceTemplate(
            id = "huv_deadpan_1",
            mode = VoiceMode.HIGH_URGE_VAULT_ACTIVE,
            tone = VoiceTone.DEADPAN_CALM,
            headline = "Vault pause",
            body = "{risk} spike detected ({driver}) mid-session. Easy exit right here if you're done scrolling.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "huv_roast_2",
            mode = VoiceMode.HIGH_URGE_VAULT_ACTIVE,
            tone = VoiceTone.ROAST_BUDDY,
            headline = "Night-charging alert",
            body = "Your phone is charging, your eyes are tired, and {app} smells blood ({risk} risk). Save the Vault for daylight.",
            preferredContexts = setOf(NeuralContextState.LATE_NIGHT_CHARGING)
        ),

        // ── MINDFUL_OVERRIDE (Stage 2 in-place unlock!) ──────────────────────
        VoiceTemplate(
            id = "mo_sarcasm_1",
            mode = VoiceMode.MINDFUL_OVERRIDE,
            tone = VoiceTone.DRY_SARCASM,
            headline = "Alright, 'definitely not an urge'",
            body = "Unlocked. Totally buying it. Pick your time and actually stick to it, boss.",
            overrideHint = "Totally not an urge — cool. Be mindful and stop when your timer ends.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "mo_roast_1",
            mode = VoiceMode.MINDFUL_OVERRIDE,
            tone = VoiceTone.ROAST_BUDDY,
            headline = "Fine, lawyer, you win",
            body = "Time tiles are open. Don't make me come back in 20 minutes with an 'I told you so.'",
            overrideHint = "Unlocked because you asked nicely. Stay inside the time you choose."
        ),
        VoiceTemplate(
            id = "mo_mirror_1",
            mode = VoiceMode.MINDFUL_OVERRIDE,
            tone = VoiceTone.REALITY_CHECK,
            headline = "Your call — 2× Vault cost",
            body = "Timer's unlocked. Keep it sharp, get what you came for, and hop back out.",
            overrideHint = "Be mindful — stay within the time you choose (2× Vault applies).",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "mo_hype_1",
            mode = VoiceMode.MINDFUL_OVERRIDE,
            tone = VoiceTone.HYPE_FRIEND,
            headline = "Trusting the boss move",
            body = "Alright, tiles unlocked. Prove my urge model wrong and bounce right on time.",
            overrideHint = "Be mindful — prove the timer right and stop on time."
        ),
        VoiceTemplate(
            id = "mo_deadpan_1",
            mode = VoiceMode.MINDFUL_OVERRIDE,
            tone = VoiceTone.DEADPAN_CALM,
            headline = "Unlocked. Clock's yours.",
            body = "Be mindful — stay within the time you choose.",
            overrideHint = "Be mindful — stay within the time you choose.",
            allowInLightMode = true
        ),

        // ── IMPULSE_BORROW (Calm non-scheduled Vault borrow + notification) ──
        VoiceTemplate(
            id = "ib_roast_1",
            mode = VoiceMode.IMPULSE_BORROW,
            tone = VoiceTone.ROAST_BUDDY,
            headline = "Paying double for {app}?",
            body = "Window's closed. Borrowing at 2× Vault cost feels like airport-water pricing, but you do you."
        ),
        VoiceTemplate(
            id = "ib_roast_2",
            mode = VoiceMode.IMPULSE_BORROW,
            tone = VoiceTone.ROAST_BUDDY,
            headline = "Look who's sneaking back in",
            body = "Your schedule said no, your thumb said 'maybe.' Got {vault} left if you wanna pay 2× tax.",
            preferredContexts = setOf(NeuralContextState.POST_SESSION_REBOUND, NeuralContextState.RAPID_APP_HOPPING)
        ),
        VoiceTemplate(
            id = "ib_sarcasm_1",
            mode = VoiceMode.IMPULSE_BORROW,
            tone = VoiceTone.DRY_SARCASM,
            headline = "Luxury scrolling rates",
            body = "Welcome to 2× Vault pricing for {app}. A bargain for your attention span, truly.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "ib_sarcasm_2",
            mode = VoiceMode.IMPULSE_BORROW,
            tone = VoiceTone.DRY_SARCASM,
            headline = "Bedtime toll booth",
            body = "{app} after hours costs double Vault. You sure sleep doesn't sound slightly cheaper?",
            preferredContexts = setOf(NeuralContextState.LATE_NIGHT_CHARGING, NeuralContextState.EVENING_WINDDOWN)
        ),
        VoiceTemplate(
            id = "ib_mirror_1",
            mode = VoiceMode.IMPULSE_BORROW,
            tone = VoiceTone.REALITY_CHECK,
            headline = "2× Vault fee active",
            body = "{vault} banked, schedule closed. Is a quick {app} scroll worth double the minutes?",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "ib_hype_1",
            mode = VoiceMode.IMPULSE_BORROW,
            tone = VoiceTone.HYPE_FRIEND,
            headline = "Keep the Vault stacked",
            body = "Skip {app} now and keep all {vault} for when you actually want it. Easy win."
        ),
        VoiceTemplate(
            id = "ib_deadpan_1",
            mode = VoiceMode.IMPULSE_BORROW,
            tone = VoiceTone.DEADPAN_CALM,
            headline = "Window closed",
            body = "Borrow up to 15m of {app} at 2× Vault ({vault} left), or head back.",
            allowInLightMode = true
        ),

        // ── EARNED_BREAK (SARCASTIC APPRECIATION OF REAL FOCUS!) ──────────────
        VoiceTemplate(
            id = "eb_sarcasm_1",
            mode = VoiceMode.EARNED_BREAK,
            tone = VoiceTone.DRY_SARCASM,
            headline = "Whoa, actual discipline?",
            body = "Who are you and what did you do with my friend? {focus} focused — enjoy the break, not counted as an urge.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "eb_sarcasm_2",
            mode = VoiceMode.EARNED_BREAK,
            tone = VoiceTone.DRY_SARCASM,
            headline = "Frame this day on the wall",
            body = "A whole {focus} of zero chaos? Shocking behavior. Take a guilt-free {app} breather — free pass."
        ),
        VoiceTemplate(
            id = "eb_roast_1",
            mode = VoiceMode.EARNED_BREAK,
            tone = VoiceTone.ROAST_BUDDY,
            headline = "Don't let it go to your head",
            body = "{focus} locked in? Okay, show-off. Go enjoy a quick {app} break — zero urge penalty, you earned it."
        ),
        VoiceTemplate(
            id = "eb_hype_1",
            mode = VoiceMode.EARNED_BREAK,
            tone = VoiceTone.HYPE_FRIEND,
            headline = "Honestly? Respect.",
            body = "Look at you surviving {focus} without peeking once. Take your victory break — doesn't count against you.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "eb_hype_2",
            mode = VoiceMode.EARNED_BREAK,
            tone = VoiceTone.HYPE_FRIEND,
            headline = "Gold star for the adult",
            body = "{focus} of real work before a spike window. Almost like you have willpower — enjoy the free breather."
        ),
        VoiceTemplate(
            id = "eb_mirror_1",
            mode = VoiceMode.EARNED_BREAK,
            tone = VoiceTone.REALITY_CHECK,
            headline = "Earned it fair & square",
            body = "{focus} clean focus before a high-urge hour. Rest is allowed when you actually work for it.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "eb_deadpan_1",
            mode = VoiceMode.EARNED_BREAK,
            tone = VoiceTone.DEADPAN_CALM,
            headline = "Miracles happen",
            body = "{focus} focused without a single detour. Enjoy a break — not counted as an urge.",
            allowInLightMode = true
        ),

        // ── FOCUS_LOCKDOWN (Sarcastic hype for locking in across all apps!) ──
        VoiceTemplate(
            id = "fl_sarcasm_1",
            mode = VoiceMode.FOCUS_LOCKDOWN,
            tone = VoiceTone.DRY_SARCASM,
            headline = "Oh, we're locking in now?",
            body = "{focus} across every enabled app for +{reward} Vault. Look at you making good decisions on purpose.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "fl_roast_1",
            mode = VoiceMode.FOCUS_LOCKDOWN,
            tone = VoiceTone.ROAST_BUDDY,
            headline = "Sweet spot nerd energy",
            body = "{focus} locked for +{reward} Vault. Big-brain dial play — don't blink and cancel early now."
        ),
        VoiceTemplate(
            id = "fl_hype_1",
            mode = VoiceMode.FOCUS_LOCKDOWN,
            tone = VoiceTone.HYPE_FRIEND,
            headline = "Certified lock-in mode",
            body = "All apps sealed for {focus}. Finish it and pocket +{reward} permanent Vault like a menace.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "fl_mirror_1",
            mode = VoiceMode.FOCUS_LOCKDOWN,
            tone = VoiceTone.REALITY_CHECK,
            headline = "Zero loopholes engaged",
            body = "Every guarded app is paused for {focus}. That +{reward} Vault bonus is yours if you hold the line.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "fl_deadpan_1",
            mode = VoiceMode.FOCUS_LOCKDOWN,
            tone = VoiceTone.DEADPAN_CALM,
            headline = "Adulting mode: ON",
            body = "{focus} universal lock active. Finish it for +{reward} Vault. I'll guard the door.",
            allowInLightMode = true
        ),

        // ── PRE_SPIKE (Proactive heads-up before urge window hits) ───────────
        VoiceTemplate(
            id = "ps_sarcasm_1",
            mode = VoiceMode.PRE_SPIKE,
            tone = VoiceTone.DRY_SARCASM,
            headline = "Plot twist arriving in {mins}",
            body = "On {day}, your brain usually wants {app} in {mins} ({risk} risk). Stay sharp now and earn a break.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "ps_roast_1",
            mode = VoiceMode.PRE_SPIKE,
            tone = VoiceTone.ROAST_BUDDY,
            headline = "Incoming doomscroll weather",
            body = "Forecast in {mins}: {risk} chance of 'just one video' on {day}. Grab water before your thumb wakes up."
        ),
        VoiceTemplate(
            id = "ps_hype_1",
            mode = VoiceMode.PRE_SPIKE,
            tone = VoiceTone.HYPE_FRIEND,
            headline = "Boss fight in {mins}",
            body = "Heads up: {risk} urge wave on {day} soon. Hold focus now and unlock a guilt-free earned break.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "ps_mirror_1",
            mode = VoiceMode.PRE_SPIKE,
            tone = VoiceTone.REALITY_CHECK,
            headline = "Pattern heads-up ({mins})",
            body = "Your {day} curve climbs to {risk} shortly. Start a quick lock now and skip the autopilot loop.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "ps_deadpan_1",
            mode = VoiceMode.PRE_SPIKE,
            tone = VoiceTone.DEADPAN_CALM,
            headline = "Early warning: {mins}",
            body = "Urge risk usually hits {risk} soon on {day}. Good time to park the phone.",
            allowInLightMode = true
        ),

        // ── STRICT_DAY (Limit reached on Strict Day) ─────────────────────────
        VoiceTemplate(
            id = "sd_sarcasm_1",
            mode = VoiceMode.STRICT_DAY,
            tone = VoiceTone.DRY_SARCASM,
            headline = "No refunds on Strict Days",
            body = "Your 15m allowance checked out already. Nice try poking {app} though — Vault stays bolted.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "sd_roast_1",
            mode = VoiceMode.STRICT_DAY,
            tone = VoiceTone.ROAST_BUDDY,
            headline = "Strict Day says go outside",
            body = "Remember grass? It's free and has zero {app}. Allowance is done — +20m Vault awaits tomorrow."
        ),
        VoiceTemplate(
            id = "sd_hype_1",
            mode = VoiceMode.STRICT_DAY,
            tone = VoiceTone.HYPE_FRIEND,
            headline = "You signed this contract",
            body = "Past-you locked {app} for a reason. Hold steady tonight and collect that +20m permanent Vault.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "sd_mirror_1",
            mode = VoiceMode.STRICT_DAY,
            tone = VoiceTone.REALITY_CHECK,
            headline = "Done for today",
            body = "All 15m of Strict allowance used. Finish clean today and bank +20m permanent Vault.",
            allowInLightMode = true
        ),
        VoiceTemplate(
            id = "sd_deadpan_1",
            mode = VoiceMode.STRICT_DAY,
            tone = VoiceTone.DEADPAN_CALM,
            headline = "Strict Day: closed",
            body = "{app} is locked until midnight. Time Vault stays sealed for +20m reward.",
            allowInLightMode = true
        )
    )
}
