package app.illuc.android.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SyncMetadataEntity::class,
        TripEntity::class,
        StopEntity::class,
        BookingEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class IllucDatabase : RoomDatabase() {
    abstract fun illucDao(): IllucDao

    companion object {
        private const val DATABASE_NAME = "illuc_offline_cache.db"

        fun create(context: Context): IllucDatabase = Room.databaseBuilder(
            context.applicationContext,
            IllucDatabase::class.java,
            DATABASE_NAME,
        )
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }
}
