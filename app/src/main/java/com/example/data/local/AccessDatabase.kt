package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        MonitoredAppRuleEntity::class,
        ScrollScheduleEntity::class,
        DailyWellbeingEntity::class,
        TimeVaultEntryEntity::class,
        VaultLotEntity::class,
        StrictPeriodEntity::class,
        UserWellbeingStateEntity::class,
        UrgeTelemetryEvent::class,
        NeuralModelSnapshot::class
    ],
    version = 7,
    exportSchema = false
)
abstract class AccessDatabase : RoomDatabase() {
    abstract fun accessDao(): AccessDao
    abstract fun neuralDao(): NeuralDao

    companion object {
        @Volatile
        private var INSTANCE: AccessDatabase? = null

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE user_wellbeing_state ADD COLUMN claimedAchievementsCsv TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE user_wellbeing_state ADD COLUMN focusLockdownUntilMs INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE user_wellbeing_state ADD COLUMN focusLockdownDurationMins INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE user_wellbeing_state ADD COLUMN completedFocusSessions INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vault_lots` (
                        `id` TEXT NOT NULL,
                        `originalMinutes` INTEGER NOT NULL,
                        `remainingMinutes` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `expiresAtMs` INTEGER,
                        `isReward` INTEGER NOT NULL,
                        `sourceLabel` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `strict_periods` (
                        `id` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `startDateKey` TEXT NOT NULL,
                        `endDateKey` TEXT NOT NULL,
                        `presetType` TEXT NOT NULL,
                        `calendarEventId` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "ALTER TABLE daily_wellbeing ADD COLUMN strictDayUsedSeconds INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE daily_wellbeing ADD COLUMN strictRewardCredited INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `urge_telemetry_events` (
                        `id` TEXT NOT NULL,
                        `timestampMs` INTEGER NOT NULL,
                        `hourOfDay` INTEGER NOT NULL,
                        `dayOfWeek` INTEGER NOT NULL,
                        `targetPackage` TEXT NOT NULL,
                        `targetDisplayName` TEXT NOT NULL,
                        `placeTag` TEXT NOT NULL,
                        `coarseAreaLabel` TEXT NOT NULL,
                        `trigger` TEXT NOT NULL,
                        `sessionDurationSeconds` INTEGER NOT NULL,
                        `gapMinutes` REAL NOT NULL,
                        `burst60m` INTEGER NOT NULL,
                        `urgeIntensity` INTEGER NOT NULL,
                        `outcome` TEXT NOT NULL,
                        `strictModeActive` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `neural_model_snapshots` (
                        `id` INTEGER NOT NULL,
                        `architecture` TEXT NOT NULL,
                        `weightsJson` TEXT NOT NULL,
                        `totalSamples` INTEGER NOT NULL,
                        `positiveCount` INTEGER NOT NULL,
                        `negativeCount` INTEGER NOT NULL,
                        `totalEpochs` INTEGER NOT NULL,
                        `latestLoss` REAL NOT NULL,
                        `valAccuracy` REAL NOT NULL,
                        `maturityStage` TEXT NOT NULL,
                        `neuralAutoGuardEnabled` INTEGER NOT NULL,
                        `lastTrainedMs` INTEGER NOT NULL,
                        `activePlaceTag` TEXT NOT NULL,
                        `activePlaceUpdatedMs` INTEGER NOT NULL,
                        `sensitivityThreshold` REAL NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE urge_telemetry_events ADD COLUMN contextState TEXT NOT NULL DEFAULT 'MIDDAY_BREAK'"
                )
                db.execSQL(
                    "ALTER TABLE urge_telemetry_events ADD COLUMN isCharging INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE urge_telemetry_events ADD COLUMN appSwitchCount5m INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE neural_model_snapshots ADD COLUMN bootstrapCompleted INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE neural_model_snapshots ADD COLUMN autoGuardPausedByUser INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE neural_model_snapshots ADD COLUMN validationPrecision REAL NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE neural_model_snapshots ADD COLUMN validationRecall REAL NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE neural_model_snapshots ADD COLUMN validationF05 REAL NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE neural_model_snapshots ADD COLUMN thresholdOffset REAL NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE neural_model_snapshots ADD COLUMN pendingNewSamples INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE neural_model_snapshots ADD COLUMN lastFullCalibrationMs INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE neural_model_snapshots ADD COLUMN lastCleanSampleMs INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE urge_telemetry_events ADD COLUMN patternStatus TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE urge_telemetry_events ADD COLUMN isOutOfPattern INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        fun getInstance(context: Context): AccessDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AccessDatabase::class.java,
                    "access_wellbeing.db"
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
