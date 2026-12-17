package work.miron.ting.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "alerts")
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
    val snoozedUntilEpochMs: Long? = null
) {
    val alertPriority: AlertPriority
        get() = AlertPriority.fromWire(priority)
}
