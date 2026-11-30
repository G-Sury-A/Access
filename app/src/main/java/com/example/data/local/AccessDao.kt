package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AccessDao {

    @Query("SELECT * FROM monitored_app_rules ORDER BY category DESC, displayName ASC")
    fun observeAppRules(): Flow<List<MonitoredAppRuleEntity>>

    @Query("SELECT * FROM monitored_app_rules")
    suspend fun getAppRulesSnapshot(): List<MonitoredAppRuleEntity>

    @Query("SELECT * FROM monitored_app_rules WHERE packageName = :packageName LIMIT 1")
    suspend fun getAppRule(packageName: String): MonitoredAppRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppRule(rule: MonitoredAppRuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppRules(rules: List<MonitoredAppRuleEntity>)

    @Query("SELECT * FROM scroll_schedules ORDER BY startEpochMs DESC")
    fun observeSchedules(): Flow<List<ScrollScheduleEntity>>

    @Query("SELECT * FROM scroll_schedules ORDER BY startEpochMs DESC")
    suspend fun getSchedulesSnapshot(): List<ScrollScheduleEntity>

    @Query("SELECT * FROM scroll_schedules WHERE id = :id LIMIT 1")
    suspend fun getScheduleById(id: String): ScrollScheduleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSchedule(schedule: ScrollScheduleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSchedules(schedules: List<ScrollScheduleEntity>)

    @Query("DELETE FROM scroll_schedules WHERE id = :id")
    suspend fun deleteSchedule(id: String)

    @Query("SELECT * FROM daily_wellbeing ORDER BY dateKey DESC LIMIT 21")
    fun observeDailyRecords(): Flow<List<DailyWellbeingEntity>>

    @Query("SELECT * FROM daily_wellbeing ORDER BY dateKey DESC LIMIT 21")
    suspend fun getDailyRecordsSnapshot(): List<DailyWellbeingEntity>

    @Query("SELECT * FROM daily_wellbeing WHERE dateKey = :dateKey LIMIT 1")
    suspend fun getDailyRecord(dateKey: String): DailyWellbeingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyRecord(record: DailyWellbeingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyRecords(records: List<DailyWellbeingEntity>)

    @Query("SELECT * FROM time_vault_entries ORDER BY eventEpochMs DESC LIMIT 60")
    fun observeVaultEntries(): Flow<List<TimeVaultEntryEntity>>

    @Query("SELECT * FROM time_vault_entries ORDER BY eventEpochMs DESC LIMIT 60")
    suspend fun getVaultEntriesSnapshot(): List<TimeVaultEntryEntity>

    @Query("SELECT * FROM time_vault_entries WHERE id = :id LIMIT 1")
    suspend fun getVaultEntryById(id: String): TimeVaultEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVaultEntry(entry: TimeVaultEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVaultEntries(entries: List<TimeVaultEntryEntity>)

    @Query("SELECT * FROM vault_lots WHERE remainingMinutes > 0 ORDER BY CASE WHEN expiresAtMs IS NULL THEN 1 ELSE 0 END ASC, expiresAtMs ASC, createdAtMs ASC")
    fun observeActiveVaultLots(): Flow<List<VaultLotEntity>>

    @Query("SELECT * FROM vault_lots ORDER BY CASE WHEN expiresAtMs IS NULL THEN 1 ELSE 0 END ASC, expiresAtMs ASC, createdAtMs ASC")
    suspend fun getAllVaultLotsSnapshot(): List<VaultLotEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVaultLot(lot: VaultLotEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVaultLots(lots: List<VaultLotEntity>)

    @Query("DELETE FROM vault_lots WHERE id = :id")
    suspend fun deleteVaultLotById(id: String)

    @Query("DELETE FROM vault_lots WHERE remainingMinutes <= 0")
    suspend fun deleteEmptyVaultLots()

    @Query("SELECT * FROM strict_periods ORDER BY startDateKey DESC")
    fun observeStrictPeriods(): Flow<List<StrictPeriodEntity>>

    @Query("SELECT * FROM strict_periods ORDER BY startDateKey DESC")
    suspend fun getStrictPeriodsSnapshot(): List<StrictPeriodEntity>

    @Query("SELECT * FROM strict_periods WHERE id = :id LIMIT 1")
    suspend fun getStrictPeriodById(id: String): StrictPeriodEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStrictPeriod(period: StrictPeriodEntity)

    @Query("DELETE FROM strict_periods WHERE id = :id")
    suspend fun deleteStrictPeriod(id: String)

    @Query("SELECT * FROM user_wellbeing_state WHERE id = 1 LIMIT 1")
    fun observeUserState(): Flow<UserWellbeingStateEntity?>

    @Query("SELECT * FROM user_wellbeing_state WHERE id = 1 LIMIT 1")
    suspend fun getUserStateSnapshot(): UserWellbeingStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUserState(state: UserWellbeingStateEntity)
}
