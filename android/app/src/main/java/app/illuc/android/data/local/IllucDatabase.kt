package app.illuc.android.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SyncMetadataEntity::class,
        TripEntity::class,
        StopEntity::class,
        BookingEntity::class,
        MapItemEntity::class,
        MapsConfigEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class IllucDatabase : RoomDatabase() {
    abstract fun illucDao(): IllucDao

    companion object {
        private const val DATABASE_NAME = "illuc_offline_cache.db"

        internal val migration1To2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN mapsSynced INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE stops ADD COLUMN locationMetadataJson TEXT")
                db.execSQL("ALTER TABLE stops ADD COLUMN arrivalMetadataJson TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS map_items (
                        namespaceKey TEXT NOT NULL, tripId TEXT NOT NULL, kind TEXT NOT NULL,
                        id TEXT NOT NULL, payload TEXT NOT NULL,
                        PRIMARY KEY(namespaceKey, tripId, kind, id),
                        FOREIGN KEY(namespaceKey, tripId) REFERENCES trips(namespaceKey, id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE TABLE IF NOT EXISTS maps_config (namespaceKey TEXT NOT NULL PRIMARY KEY, payload TEXT NOT NULL)")
            }
        }

        internal val migration2To3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN destinationJson TEXT")
                // Cached revisions may match server snapshots whose destination was previously ignored.
                db.execSQL("UPDATE trips SET mapsSynced = 0")
            }
        }

        internal val migration3To4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN role TEXT NOT NULL DEFAULT 'owner'")
                db.execSQL("ALTER TABLE trips ADD COLUMN ownerJson TEXT")
                db.execSQL("ALTER TABLE trips ADD COLUMN memberCount INTEGER NOT NULL DEFAULT 1")
                db.execSQL("UPDATE trips SET mapsSynced = 0")
            }
        }

        fun create(context: Context): IllucDatabase = Room.databaseBuilder(
            context.applicationContext,
            IllucDatabase::class.java,
            DATABASE_NAME,
        )
            .addMigrations(migration1To2, migration2To3, migration3To4)
            .build()
    }
}
