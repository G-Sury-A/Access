package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class PlatformCategory(val label: String) {
    SHORT_FORM("Short-Form"),
    FEEDS("Video Feeds")
}

enum class SculpturalFinish(val label: String) {
    ROSE_GOLD("Rose-Gold"),
    BRUSHED_COPPER("Brushed Copper"),
    FROSTED_OBSIDIAN("Frosted Obsidian"),
    WARM_BRONZE("Warm Bronze")
}

enum class ScheduleSource(val label: String) {
    DAILY_ALLOWANCE("Daily Allowance"),
    TIME_VAULT("Time Vault")
}

enum class ScheduleStatus(val label: String) {
    UPCOMING("Scheduled"),
    ACTIVE("Open Window"),
    COMPLETED("Completed"),
    ENDED_EARLY("Ended Early")
}

enum class VaultEntryType(val label: String) {
    DEPOSIT_DAILY_SAVINGS("Daily Savings (7d)"),
    DEPOSIT_EARLY_END("Early Session End (7d)"),
    DEPOSIT_REWARD("Permanent Reward"),
    DEPOSIT_STRICT_DAY("Strict Day Reward"),
    WITHDRAW_SCHEDULE("Scheduled Spend"),
    WITHDRAW_IMPULSE_2X("Impulse Borrow (2×)"),
    REDEEM_STREAK_FREEZE("Streak Freeze"),
    EXPIRED_SAVINGS("7-Day Expiry")
}

enum class StrictPeriodPreset(val label: String) {
    DAY("Single Day"),
    WEEK("7-Day Week"),
    MONTH("30-Day Month"),
    CUSTOM("Custom Range")
}

enum class MaterialBadgeTier(
    val id: String,
    val title: String,
    val material: String,
    val requirementLabel: String,
    val requiredStreak: Int,
    val requiredSavedMinutes: Int
) {
    RAW_STONE(
        id = "raw_stone",
        title = "Raw Stone",
        material = "Matte Limestone",
        requirementLabel = "1-day streak or 30m saved",
        requiredStreak = 1,
        requiredSavedMinutes = 30
    ),
    BRUSHED_COPPER(
        id = "brushed_copper",
        title = "Brushed Copper",
        material = "Satin Copper",
        requirementLabel = "3-day streak or 120m saved",
        requiredStreak = 3,
        requiredSavedMinutes = 120
    ),
    WARM_BRONZE(
        id = "warm_bronze",
        title = "Warm Bronze",
        material = "Cast Bronze",
        requirementLabel = "7-day streak or 300m saved",
        requiredStreak = 7,
        requiredSavedMinutes = 300
    ),
    FROSTED_OBSIDIAN(
        id = "frosted_obsidian",
        title = "Frosted Obsidian",
        material = "Volcanic Glass",
        requirementLabel = "14-day streak or 600m saved",
        requiredStreak = 14,
        requiredSavedMinutes = 600
    )
}

/**
 * Claimable achievements that deposit +15m or +20m of PERMANENT bonus scroll time
 * directly into the user's Time Vault (plus Focus Points) when unlocked and claimed.
 */
enum class AccessAchievement(
    val id: String,
    val title: String,
    val description: String,
    val materialTier: MaterialBadgeTier,
    val vaultRewardMinutes: Int,
    val focusPointsReward: Int
) {
    FIRST_GUARD(
        id = "ach_first_guard",
        title = "First Line of Calm",
        description = "Activate Access with at least 1 Reels or Shorts shield enabled",
        materialTier = MaterialBadgeTier.RAW_STONE,
        vaultRewardMinutes = 15,
        focusPointsReward = 100
    ),
    CALENDAR_ARCHITECT(
        id = "ach_calendar_architect",
        title = "Calendar Architect",
        description = "Create your first scheduled scroll window in Access",
        materialTier = MaterialBadgeTier.RAW_STONE,
        vaultRewardMinutes = 15,
        focusPointsReward = 150
    ),
    URGE_BREAKER(
        id = "ach_urge_breaker",
        title = "Urge Breaker",
        description = "Intercept 5 mindless Reels or Shorts scroll attempts",
        materialTier = MaterialBadgeTier.BRUSHED_COPPER,
        vaultRewardMinutes = 15,
        focusPointsReward = 200
    ),
    DEEP_STILLNESS(
        id = "ach_deep_stillness",
        title = "Deep Stillness",
        description = "Engage a timed Focus Lockdown using the Radial Dial",
        materialTier = MaterialBadgeTier.BRUSHED_COPPER,
        vaultRewardMinutes = 20,
        focusPointsReward = 250
    ),
    VAULT_KEEPER(
        id = "ach_vault_keeper",
        title = "Time Vault Keeper",
        description = "Save 60 minutes of unused scroll time into your Time Vault",
        materialTier = MaterialBadgeTier.WARM_BRONZE,
        vaultRewardMinutes = 15,
        focusPointsReward = 250
    ),
    THREE_DAY_RHYTHM(
        id = "ach_three_day_rhythm",
        title = "3-Day Rhythm",
        description = "Maintain a 3-day intentional scrolling streak",
        materialTier = MaterialBadgeTier.WARM_BRONZE,
        vaultRewardMinutes = 20,
        focusPointsReward = 350
    ),
    WEEK_OF_CALM(
        id = "ach_week_of_calm",
        title = "Week of Calm",
        description = "Honor your schedules for 7 consecutive days",
        materialTier = MaterialBadgeTier.FROSTED_OBSIDIAN,
        vaultRewardMinutes = 20,
        focusPointsReward = 550
    ),
    OBSIDIAN_DISCIPLINE(
        id = "ach_obsidian_discipline",
        title = "Obsidian Discipline",
        description = "Reach a 14-day streak or block 50 Reels & Shorts attempts",
        materialTier = MaterialBadgeTier.FROSTED_OBSIDIAN,
        vaultRewardMinutes = 20,
        focusPointsReward = 800
    )
}

@Entity(tableName = "monitored_app_rules")
data class MonitoredAppRuleEntity(
    @PrimaryKey val packageName: String,
    val displayName: String,
    val shortCode: String,
    val category: String,
    val finish: String,
    val shieldEnabled: Boolean,
    val strictLockdown: Boolean,
    val dailyCapMinutes: Int,
    val blockedCount: Int,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "scroll_schedules")
data class ScrollScheduleEntity(
    @PrimaryKey val id: String,
    val targetPackage: String,
    val targetName: String,
    val category: String,
    val startEpochMs: Long,
    val durationMinutes: Int,
    val source: String,
    val status: String,
    val bankedMinutes: Int = 0,
    val createdAtMs: Long = System.currentTimeMillis(),
    val startMinuteOfDay: Int = 900,
    val endMinuteOfDay: Int = 1050,
    val daysOfWeekMask: Int = 0,
    val usedShortFormSeconds: Int = 0,
    val calendarEventId: Long = -1L,
    val lastActiveDateKey: String = "",
    val lastSettledDateKey: String = ""
)

@Entity(tableName = "daily_wellbeing")
data class DailyWellbeingEntity(
    @PrimaryKey val dateKey: String,
    val dailyLimitMinutes: Int,
    val scrolledMinutes: Int,
    val reclaimedMinutes: Int,
    val shortFormBlocked: Int,
    val feedsBlocked: Int,
    val urgeSpikes: Int,
    val recoveryScore: Int,
    val settled: Boolean = false,
    val shortFormSecondsTracked: Int = 0,
    val strictDayUsedSeconds: Int = 0,
    val strictRewardCredited: Boolean = false
)

@Entity(tableName = "time_vault_entries")
data class TimeVaultEntryEntity(
    @PrimaryKey val id: String,
    val entryType: String,
    val deltaMinutes: Int,
    val note: String,
    val eventEpochMs: Long = System.currentTimeMillis()
)

/**
 * Discrete FIFO Time Vault balance lot.
 * - Saved scroll minutes have `isReward = false` and `expiresAtMs = createdAtMs + 7 days`.
 * - Achievement / Focus Dial / Strict Lock-In Day bonuses have `isReward = true` and `expiresAtMs = null` (never expire!).
 * Spending always consumes soonest-expiring saved lots FIRST before touching permanent rewards.
 */
@Entity(tableName = "vault_lots")
data class VaultLotEntity(
    @PrimaryKey val id: String,
    val originalMinutes: Int,
    val remainingMinutes: Int,
    val createdAtMs: Long,
    val expiresAtMs: Long?,
    val isReward: Boolean,
    val sourceLabel: String
)

/**
 * Calendar-integrated Strict Lock-In period (single day, week, month, or custom range).
 * On active Strict Days: all 7 distracting apps share a 15m unscheduled pool, Time Vault is locked,
 * and each Strict Day rewards +20m of permanent Vault time.
 */
@Entity(tableName = "strict_periods")
data class StrictPeriodEntity(
    @PrimaryKey val id: String,
    val label: String,
    val startDateKey: String,
    val endDateKey: String,
    val presetType: String,
    val calendarEventId: Long = -1L,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "user_wellbeing_state")
data class UserWellbeingStateEntity(
    @PrimaryKey val id: Int = 1,
    val dailyLimitMinutes: Int = 0,
    val vaultBalanceMinutes: Int = 0,
    val currentStreak: Int = 1,
    val longestStreak: Int = 1,
    val streakFreezes: Int = 0,
    val focusPoints: Int = 50,
    val strictModeEnabled: Boolean = false,
    val unlockedBadgesCsv: String = "raw_stone",
    val lastEvaluatedDateKey: String = "",
    val claimedAchievementsCsv: String = "",
    val focusLockdownUntilMs: Long = 0L,
    val focusLockdownDurationMins: Int = 0,
    val completedFocusSessions: Int = 0
)
