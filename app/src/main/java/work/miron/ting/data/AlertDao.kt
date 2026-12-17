package work.miron.ting.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AlertDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(alert: AlertEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(alerts: List<AlertEntity>)

    @Query("SELECT * FROM alerts ORDER BY receivedAtEpochMs DESC, id DESC")
    fun observeAllNewestFirst(): Flow<List<AlertEntity>>

    @Query("SELECT * FROM alerts WHERE source = :source ORDER BY receivedAtEpochMs DESC, id DESC")
    fun observeBySourceNewestFirst(source: String): Flow<List<AlertEntity>>

    @Query("SELECT DISTINCT source FROM alerts WHERE source != '' ORDER BY source ASC")
    fun observeDistinctSources(): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM alerts WHERE isRead = 0")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT * FROM alerts WHERE id = :id")
    suspend fun getById(id: Long): AlertEntity?

    @Query("UPDATE alerts SET isRead = 1 WHERE id = :id")
    suspend fun markRead(id: Long)

    @Query("UPDATE alerts SET isRead = 0 WHERE id = :id")
    suspend fun markUnread(id: Long)

    @Query("UPDATE alerts SET isRead = 1 WHERE id IN (:ids)")
    suspend fun markReadByIds(ids: List<Long>)

    @Query("UPDATE alerts SET isRead = 0 WHERE id IN (:ids)")
    suspend fun markUnreadByIds(ids: List<Long>)

    @Query("UPDATE alerts SET isRead = 1 WHERE isRead = 0")
    suspend fun markAllRead()

    @Query("DELETE FROM alerts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM alerts WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM alerts")
    suspend fun deleteAll()
}
