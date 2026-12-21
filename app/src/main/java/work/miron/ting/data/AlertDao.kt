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

    @Query("SELECT * FROM alerts WHERE archived = 0 ORDER BY receivedAtEpochMs DESC, id DESC")
    fun observeAllNewestFirst(): Flow<List<AlertEntity>>

    @Query("SELECT * FROM alerts WHERE archived = 0 ORDER BY receivedAtEpochMs DESC, id DESC")
    suspend fun getAllNewestFirst(): List<AlertEntity>

    @Query("SELECT * FROM alerts ORDER BY receivedAtEpochMs DESC, id DESC")
    suspend fun getAllIncludingArchivedNewestFirst(): List<AlertEntity>

    @Query(
        """
        SELECT * FROM alerts
        WHERE archived = 0
          AND (:query = '' OR INSTR(LOWER(title), LOWER(:query)) > 0
               OR INSTR(LOWER(body), LOWER(:query)) > 0
               OR INSTR(LOWER(source), LOWER(:query)) > 0)
          AND (:unreadOnly = 0 OR isRead = 0)
          AND (:priority IS NULL OR priority = :priority)
          AND (:source IS NULL OR source = :source)
          AND (:problemsOnly = 0 OR priority != 'info') -- AlertPriority.INFO.wireValue
        ORDER BY receivedAtEpochMs DESC, id DESC
        """,
    )
    fun observeFilteredNewestFirst(
        query: String,
        unreadOnly: Boolean,
        priority: String?,
        source: String?,
        problemsOnly: Boolean = false,
    ): Flow<List<AlertEntity>>

    @Query("SELECT DISTINCT source FROM alerts WHERE source != '' AND archived = 0 ORDER BY source ASC")
    fun observeDistinctSources(): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM alerts WHERE isRead = 0 AND archived = 0")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT * FROM alerts WHERE archived = 1 ORDER BY receivedAtEpochMs DESC, id DESC")
    fun observeArchivedNewestFirst(): Flow<List<AlertEntity>>

    @Query("SELECT COUNT(*) FROM alerts WHERE archived = 1")
    fun observeArchivedCount(): Flow<Int>

    @Query("SELECT * FROM alerts WHERE id = :id")
    suspend fun getById(id: Long): AlertEntity?

    @Query("SELECT * FROM alerts WHERE id = :id")
    fun observeById(id: Long): Flow<AlertEntity?>

    @Query("SELECT * FROM alerts WHERE dedupeKey = :dedupeKey AND archived = 0 ORDER BY id DESC LIMIT 1")
    suspend fun getLatestByDedupeKey(dedupeKey: String): AlertEntity?

    @Query("UPDATE alerts SET isRead = 1, snoozedUntilEpochMs = NULL WHERE id = :id AND archived = 0")
    suspend fun markRead(id: Long)

    @Query("UPDATE alerts SET isRead = 0 WHERE id = :id AND archived = 0")
    suspend fun markUnread(id: Long)

    @Query("UPDATE alerts SET isRead = 1, snoozedUntilEpochMs = NULL WHERE id IN (:ids) AND archived = 0")
    suspend fun markReadByIds(ids: List<Long>)

    @Query("UPDATE alerts SET isRead = 0 WHERE id IN (:ids) AND archived = 0")
    suspend fun markUnreadByIds(ids: List<Long>)

    @Query("UPDATE alerts SET isRead = 1, snoozedUntilEpochMs = NULL WHERE isRead = 0 AND archived = 0")
    suspend fun markAllRead()

    @Query("UPDATE alerts SET isRead = 0, snoozedUntilEpochMs = :snoozedUntilEpochMs WHERE id = :id AND archived = 0")
    suspend fun setSnoozedUntil(
        id: Long,
        snoozedUntilEpochMs: Long,
    )

    @Query("UPDATE alerts SET snoozedUntilEpochMs = NULL WHERE id = :id AND archived = 0")
    suspend fun clearSnooze(id: Long)

    @Query("SELECT id FROM alerts WHERE snoozedUntilEpochMs IS NOT NULL AND archived = 0")
    suspend fun getSnoozedAlertIds(): List<Long>

    @Query("SELECT * FROM alerts WHERE snoozedUntilEpochMs IS NOT NULL AND isRead = 0 AND archived = 0")
    suspend fun getPendingSnoozedAlerts(): List<AlertEntity>

    @Query("DELETE FROM alerts WHERE id = :id AND archived = 0")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM alerts WHERE id IN (:ids) AND archived = 0")
    suspend fun deleteByIds(ids: List<Long>)

    @Query(
        """
        UPDATE alerts
        SET archived = 1, archivedAtEpochMs = :archivedAtEpochMs,
            isRead = 1, snoozedUntilEpochMs = NULL
        WHERE isRead = 1
          AND archived = 0
          AND receivedAtEpochMs < :cutoffEpochMs
        """,
    )
    suspend fun archiveReadOlderThan(
        cutoffEpochMs: Long,
        archivedAtEpochMs: Long,
    ): Int

    @Query(
        """
        UPDATE alerts
        SET archived = 1, archivedAtEpochMs = :archivedAtEpochMs,
            isRead = 1, snoozedUntilEpochMs = NULL
        WHERE isRead = 1
          AND archived = 0
          AND id NOT IN (
              SELECT id FROM alerts
              WHERE isRead = 1
                AND archived = 0
              ORDER BY receivedAtEpochMs DESC, id DESC
              LIMIT MAX(0, :maxTotalCount - (SELECT COUNT(*) FROM alerts WHERE isRead = 0 AND archived = 0))
          )
        """,
    )
    suspend fun archiveReadExceedingTotalCount(
        maxTotalCount: Int,
        archivedAtEpochMs: Long,
    ): Int

    @Query(
        """
        UPDATE alerts
        SET archived = 1, archivedAtEpochMs = :archivedAtEpochMs, isRead = 1, snoozedUntilEpochMs = NULL
        WHERE id = :id AND archived = 0
        """,
    )
    suspend fun archiveById(
        id: Long,
        archivedAtEpochMs: Long,
    ): Int

    @Query(
        """
        UPDATE alerts SET archived = 1, archivedAtEpochMs = :archivedAtEpochMs,
        isRead = 1, snoozedUntilEpochMs = NULL WHERE archived = 0
        """,
    )
    suspend fun archiveAll(archivedAtEpochMs: Long): Int

    @Query(
        """
        UPDATE alerts SET archived = 1, archivedAtEpochMs = :archivedAtEpochMs,
        isRead = 1, snoozedUntilEpochMs = NULL WHERE id IN (:ids) AND archived = 0
        """,
    )
    suspend fun archiveByIds(
        ids: List<Long>,
        archivedAtEpochMs: Long,
    ): Int

    @Query(
        "UPDATE alerts SET archived = 0, archivedAtEpochMs = NULL, isRead = 0 WHERE id = :id AND archived = 1",
    )
    suspend fun restoreById(id: Long): Int

    @Query(
        "UPDATE alerts SET archived = 0, archivedAtEpochMs = NULL, isRead = 0 WHERE id IN (:ids) AND archived = 1",
    )
    suspend fun restoreByIds(ids: List<Long>): Int

    @Query("DELETE FROM alerts WHERE id IN (:ids) AND archived = 1")
    suspend fun deleteArchivedByIds(ids: List<Long>): Int

    @Query(
        """
        DELETE FROM alerts WHERE archived = 1 AND archivedAtEpochMs IS NOT NULL
        AND archivedAtEpochMs < :cutoffEpochMs
        """,
    )
    suspend fun pruneArchivedOlderThan(cutoffEpochMs: Long): Int

    @Query("DELETE FROM alerts WHERE archived = 1")
    suspend fun deleteAllArchived(): Int

    @Query("DELETE FROM alerts")
    suspend fun deleteAll()
}
