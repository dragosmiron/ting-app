package work.miron.ting.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [AlertEntity::class],
    version = 1,
    exportSchema = false
)
abstract class TingDatabase : RoomDatabase() {
    abstract fun alertDao(): AlertDao

    companion object {
        @Volatile
        private var instance: TingDatabase? = null

        fun getInstance(context: Context): TingDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TingDatabase::class.java,
                    "ting_alerts.db"
                ).build().also { instance = it }
            }
        }
    }
}
