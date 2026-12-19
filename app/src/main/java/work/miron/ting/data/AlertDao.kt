package work.miron.ting.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Suppress("TooManyFunctions")
@Dao
interface AlertDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(alert: AlertEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(alerts: List<AlertEntity>)

    @Update
    suspend fun update(alert: AlertEntity)

    @Query("SELECT * FROM alerts ORDER BY receivedAtEpochMs DESC, id DESC")
    fun observeAllNewestFirst(): Flow<List<AlertEntity>>

    @Query("SELECT * FROM alerts ORDER BY receivedAtEpochMs DESC, id DESC")
    suspend fun getAllNewestFirst(): List<AlertEntity>

    @Query(
        """
        SELECT * FROM alerts
        WHERE (:query = '' OR INSTR(LOWER(title), LOWER(:query)) > 0
               OR INSTR(LOWER(body), LOWER(:query)) > 0
               OR INSTR(LOWER(source), LOWER(:query)) > 0)
          AND (:unreadOnly = 0 OR isRead = 0)
          AND (:priority IS NULL OR priority = :priority)
          AND (:source IS NULL OR source = :source)
        ORDER BY receivedAtEpochMs DESC, id DESC
        """,
    )
    fun observeFilteredNewestFirst(
        query: String,
        unreadOnly: Boolean,
        priority: String?,
        source: String?,
    ): Flow<List<AlertEntity>>

    @Query("SELECT DISTINCT source FROM alerts WHERE source != '' ORDER BY source ASC")
    fun observeDistinctSources(): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM alerts WHERE isRead = 0")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT * FROM alerts WHERE id = :id")
    suspend fun getById(id: Long): AlertEntity?

    @Query("SELECT * FROM alerts WHERE dedupeKey = :dedupeKey ORDER BY id DESC LIMIT 1")
    suspend fun getLatestByDedupeKey(dedupeKey: String): AlertEntity?

    @Query("UPDATE alerts SET isRead = 1, snoozedUntilEpochMs = NULL WHERE id = :id")
    suspend fun markRead(id: Long)

    @Query("UPDATE alerts SET isRead = 0 WHERE id = :id")
    suspend fun markUnread(id: Long)

    @Query("UPDATE alerts SET isRead = 1, snoozedUntilEpochMs = NULL WHERE id IN (:ids)")
    suspend fun markReadByIds(ids: List<Long>)

    @Query("UPDATE alerts SET isRead = 0 WHERE id IN (:ids)")
    suspend fun markUnreadByIds(ids: List<Long>)

    @Query("UPDATE alerts SET isRead = 1, snoozedUntilEpochMs = NULL WHERE isRead = 0")
    suspend fun markAllRead()

    @Query("UPDATE alerts SET isRead = 0, snoozedUntilEpochMs = :snoozedUntilEpochMs WHERE id = :id")
    suspend fun setSnoozedUntil(
        id: Long,
        snoozedUntilEpochMs: Long,
    )

    @Query("UPDATE alerts SET snoozedUntilEpochMs = NULL WHERE id = :id")
    suspend fun clearSnooze(id: Long)

    @Query("SELECT id FROM alerts WHERE snoozedUntilEpochMs IS NOT NULL")
    suspend fun getSnoozedAlertIds(): List<Long>

    @Query("SELECT * FROM alerts WHERE snoozedUntilEpochMs IS NOT NULL AND isRead = 0")
    suspend fun getPendingSnoozedAlerts(): List<AlertEntity>

    @Query("DELETE FROM alerts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM alerts WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM alerts WHERE isRead = 1 AND receivedAtEpochMs < :cutoffEpochMs")
    suspend fun pruneReadOlderThan(cutoffEpochMs: Long): Int

    @Query(
        """
        DELETE FROM alerts
        WHERE isRead = 1
          AND id NOT IN (
              SELECT id FROM alerts
              WHERE isRead = 1
              ORDER BY receivedAtEpochMs DESC, id DESC
              LIMIT MAX(0, :maxTotalCount - (SELECT COUNT(*) FROM alerts WHERE isRead = 0))
          )
        """,
    )
    suspend fun pruneReadExceedingTotalCount(maxTotalCount: Int): Int

    @Query("DELETE FROM alerts")
    suspend fun deleteAll()
}
