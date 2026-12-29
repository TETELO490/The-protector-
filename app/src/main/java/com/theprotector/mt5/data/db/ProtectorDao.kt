package com.theprotector.mt5.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ProtectorDao {

    @Query("SELECT * FROM rules WHERE ruleType = :type LIMIT 1")
    suspend fun getRules(type: String): RulesEntity?

    @Query("SELECT * FROM rules")
    fun observeAllRules(): Flow<List<RulesEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRules(entity: RulesEntity)

    @Query("DELETE FROM rules WHERE ruleType = 'PENDING'")
    suspend fun deletePendingRules()

    @Query("DELETE FROM rules WHERE ruleType = :type")
    suspend fun deleteRules(type: String)

    @Query("SELECT * FROM session_state WHERE id = 1 LIMIT 1")
    suspend fun getSessionState(): SessionStateEntity?

    @Query("SELECT * FROM session_state WHERE id = 1 LIMIT 1")
    fun observeSessionState(): Flow<SessionStateEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSessionState(entity: SessionStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: EventLogEntity)

    @Query("SELECT * FROM event_logs ORDER BY timestampEpochMs DESC LIMIT 200")
    fun observeRecentEvents(): Flow<List<EventLogEntity>>

    @Query("DELETE FROM event_logs WHERE id NOT IN (SELECT id FROM event_logs ORDER BY timestampEpochMs DESC LIMIT 500)")
    suspend fun trimOldEvents()
}
