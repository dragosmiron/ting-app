package work.miron.ting.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "muted_sources")
data class MutedSourceEntity(
    @PrimaryKey
    val source: String,
    val mutedUntilEpochMs: Long? = null,
) {
    fun isActiveAt(nowEpochMs: Long): Boolean {
        val until = mutedUntilEpochMs ?: return true
        return until > nowEpochMs
    }
}
