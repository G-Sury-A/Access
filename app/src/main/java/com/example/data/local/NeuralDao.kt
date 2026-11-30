package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface NeuralDao {

    @Query("SELECT * FROM urge_telemetry_events ORDER BY timestampMs DESC LIMIT 200")
    fun observeRecentEvents(): Flow<List<UrgeTelemetryEvent>>

    @Query("SELECT * FROM urge_telemetry_events ORDER BY timestampMs ASC")
    suspend fun getAllEventsSnapshot(): List<UrgeTelemetryEvent>

    @Query("SELECT * FROM urge_telemetry_events ORDER BY timestampMs DESC LIMIT :limit")
    suspend fun getLatestEvents(limit: Int): List<UrgeTelemetryEvent>

    @Query("SELECT * FROM urge_telemetry_events WHERE timestampMs >= :sinceMs ORDER BY timestampMs ASC")
    suspend fun getEventsAfter(sinceMs: Long): List<UrgeTelemetryEvent>

    @Query("SELECT COUNT(*) FROM urge_telemetry_events")
    suspend fun getEventCount(): Int

    @Query("SELECT * FROM urge_telemetry_events ORDER BY timestampMs DESC LIMIT 1")
    suspend fun getLastEvent(): UrgeTelemetryEvent?

    @Query("SELECT * FROM urge_telemetry_events WHERE outcome IN ('SCROLLED', 'BLOCKED') ORDER BY timestampMs DESC LIMIT 1")
    suspend fun getLastUrgeEvent(): UrgeTelemetryEvent?

    @Query("SELECT * FROM urge_telemetry_events WHERE id = :id LIMIT 1")
    suspend fun getEventById(id: String): UrgeTelemetryEvent?

    @Query("SELECT * FROM urge_telemetry_events WHERE timestampMs BETWEEN :startMs AND :endMs ORDER BY timestampMs ASC")
    suspend fun getEventsInWindow(startMs: Long, endMs: Long): List<UrgeTelemetryEvent>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEvent(event: UrgeTelemetryEvent)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEvents(events: List<UrgeTelemetryEvent>)

    @Query("DELETE FROM urge_telemetry_events WHERE id = :id")
    suspend fun deleteEvent(id: String)

    @Query("DELETE FROM urge_telemetry_events")
    suspend fun deleteAllEvents()

    @Query(
        """
        DELETE FROM urge_telemetry_events
        WHERE id NOT IN (
            SELECT id FROM urge_telemetry_events ORDER BY timestampMs DESC LIMIT :keepCount
        )
        """
    )
    suspend fun pruneOldestBeyond(keepCount: Int)

    @Query("SELECT * FROM neural_model_snapshots WHERE id = 1 LIMIT 1")
    fun observeModelSnapshot(): Flow<NeuralModelSnapshot?>

    @Query("SELECT * FROM neural_model_snapshots WHERE id = 1 LIMIT 1")
    suspend fun getModelSnapshot(): NeuralModelSnapshot?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModelSnapshot(snapshot: NeuralModelSnapshot)
}
