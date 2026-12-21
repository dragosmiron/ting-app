package work.miron.ting.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface MutedSourceDao {
    @Query("SELECT * FROM muted_sources ORDER BY source ASC")
    fun observeAll(): Flow<List<MutedSourceEntity>>

    @Query("SELECT * FROM muted_sources ORDER BY source ASC")
    suspend fun getAll(): List<MutedSourceEntity>

    @Query("SELECT * FROM muted_sources WHERE source = :source")
    suspend fun getBySource(source: String): MutedSourceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(mutedSource: MutedSourceEntity)

    @Query("DELETE FROM muted_sources WHERE source = :source")
    suspend fun deleteBySource(source: String)

    @Query("DELETE FROM muted_sources")
    suspend fun deleteAll()

    @Query("DELETE FROM muted_sources WHERE mutedUntilEpochMs IS NOT NULL AND mutedUntilEpochMs <= :nowEpochMs")
    suspend fun deleteExpired(nowEpochMs: Long)

    @Transaction
    suspend fun replaceAll(mutedSources: List<MutedSourceEntity>) {
        deleteAll()
        mutedSources.forEach { upsert(it) }
    }
}
