package work.miron.ting.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "alerts",
    indices = [Index(value = ["dedupeKey"]), Index(value = ["archived"])],
)
data class AlertEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val body: String,
    val priority: String,
    val source: String,
    val url: String,
    val receivedAtEpochMs: Long,
    val isRead: Boolean = false,
    val imageUrl: String = "",
    val label: String = "",
    val topic: String = "",
    val snoozedUntilEpochMs: Long? = null,
    val dedupeKey: String? = null,
    val updateCount: Int = 0,
    val updatedAtEpochMs: Long? = null,
    val isResolved: Boolean = false,
    val archived: Boolean = false,
    val archivedAtEpochMs: Long? = null,
    val sentAtEpochMs: Long? = null,
) {
    val alertPriority: AlertPriority
        get() = AlertPriority.fromWire(priority)
}
