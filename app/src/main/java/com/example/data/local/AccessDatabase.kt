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
        UserWellbeingStateEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AccessDatabase : RoomDatabase() {
    abstract fun accessDao(): AccessDao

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

        fun getInstance(context: Context): AccessDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AccessDatabase::class.java,
                    "access_wellbeing.db"
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
