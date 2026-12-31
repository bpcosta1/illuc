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
        TripDayEntity::class,
        PlaceCollectionEntity::class,
        TripBookingEntity::class,
        PrivateTicketEntity::class,
        TripMemberCacheEntity::class,
        TravelLegPreferenceEntity::class,
        TripWeatherEntity::class,
    ],
    version = 10,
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

        internal val migration4To5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE stops ADD COLUMN savedPlaceId TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `trip_days` (
                        `namespaceKey` TEXT NOT NULL,
                        `tripId` TEXT NOT NULL,
                        `date` TEXT NOT NULL,
                        `title` TEXT,
                        `notes` TEXT,
                        PRIMARY KEY(`namespaceKey`, `tripId`, `date`),
                        FOREIGN KEY(`namespaceKey`, `tripId`) REFERENCES `trips`(`namespaceKey`, `id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `place_collections` (
                        `namespaceKey` TEXT NOT NULL,
                        `tripId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `placeIdsJson` TEXT NOT NULL,
                        PRIMARY KEY(`namespaceKey`, `tripId`, `id`),
                        FOREIGN KEY(`namespaceKey`, `tripId`) REFERENCES `trips`(`namespaceKey`, `id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_place_collections_namespaceKey_tripId_sortOrder` ON `place_collections` (`namespaceKey`, `tripId`, `sortOrder`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `trip_bookings` (
                        `namespaceKey` TEXT NOT NULL,
                        `tripId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `stopIdsJson` TEXT NOT NULL,
                        `provider` TEXT,
                        `referenceCode` TEXT,
                        `url` TEXT,
                        `notes` TEXT,
                        `startDate` TEXT,
                        `startTime` TEXT,
                        `startTimeZone` TEXT,
                        `endDate` TEXT,
                        `endTime` TEXT,
                        `endTimeZone` TEXT,
                        PRIMARY KEY(`namespaceKey`, `tripId`, `id`),
                        FOREIGN KEY(`namespaceKey`, `tripId`) REFERENCES `trips`(`namespaceKey`, `id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_trip_bookings_namespaceKey_tripId_sortOrder` ON `trip_bookings` (`namespaceKey`, `tripId`, `sortOrder`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `private_tickets` (
                        `namespaceKey` TEXT NOT NULL,
                        `tripId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `bookingId` TEXT NOT NULL,
                        `uploaderId` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `holderIdsJson` TEXT NOT NULL,
                        `recipientIdsJson` TEXT NOT NULL,
                        `url` TEXT,
                        `mediaType` TEXT,
                        `sizeBytes` INTEGER,
                        `localFileName` TEXT,
                        `localVerifiedBytes` INTEGER,
                        `localVerifiedMediaType` TEXT,
                        PRIMARY KEY(`namespaceKey`, `tripId`, `id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_private_tickets_namespaceKey_tripId_bookingId` ON `private_tickets` (`namespaceKey`, `tripId`, `bookingId`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `trip_members` (
                        `namespaceKey` TEXT NOT NULL,
                        `tripId` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `username` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `role` TEXT NOT NULL,
                        `joinedAt` TEXT NOT NULL,
                        PRIMARY KEY(`namespaceKey`, `tripId`, `userId`)
                    )
                    """.trimIndent(),
                )
                // Force a full snapshot fetch on next refresh to backfill days, collections, bookings, and savedPlaceId.
                db.execSQL("UPDATE trips SET mapsSynced = 0")
            }
        }

        internal val migration5To6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE private_tickets ADD COLUMN stopId TEXT")
                db.execSQL("ALTER TABLE private_tickets ADD COLUMN validFrom TEXT")
                db.execSQL("ALTER TABLE private_tickets ADD COLUMN validUntil TEXT")
            }
        }

        internal val migration6To7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN tripEventsJson TEXT")
                db.execSQL("ALTER TABLE trip_days ADD COLUMN originJson TEXT")
                db.execSQL("ALTER TABLE trip_bookings ADD COLUMN stayIdsJson TEXT")
                db.execSQL("ALTER TABLE trip_bookings ADD COLUMN transportIdsJson TEXT")
                db.execSQL("ALTER TABLE private_tickets ADD COLUMN stayId TEXT")
                db.execSQL("ALTER TABLE private_tickets ADD COLUMN transportId TEXT")
                db.execSQL("ALTER TABLE private_tickets ADD COLUMN transportSegmentId TEXT")
                db.execSQL("UPDATE stops SET category = 'activity' WHERE category = 'other'")
                db.execSQL("UPDATE trips SET mapsSynced = 0")
            }
        }

        internal val migration7To8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE stops ADD COLUMN durationMinutes INTEGER")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `travel_leg_preferences` (
                        `namespaceKey` TEXT NOT NULL,
                        `tripId` TEXT NOT NULL,
                        `fromEndpoint` TEXT NOT NULL,
                        `toEndpoint` TEXT NOT NULL,
                        `mode` TEXT NOT NULL,
                        `manualDurationMinutes` INTEGER,
                        `updatedAt` TEXT,
                        PRIMARY KEY(`namespaceKey`, `tripId`, `fromEndpoint`, `toEndpoint`),
                        FOREIGN KEY(`namespaceKey`, `tripId`) REFERENCES `trips`(`namespaceKey`, `id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_travel_leg_preferences_namespaceKey_tripId` ON `travel_leg_preferences` (`namespaceKey`, `tripId`)",
                )
                // Force a full snapshot fetch on next refresh to backfill durationMinutes and travelLegPreferences.
                db.execSQL("UPDATE trips SET mapsSynced = 0")
            }
        }

        internal val migration8To9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `trip_weather` (
                        `namespaceKey` TEXT NOT NULL,
                        `tripId` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `fetchedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`namespaceKey`, `tripId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        internal val migration9To10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE stops ADD COLUMN progress TEXT")
                db.execSQL("ALTER TABLE stops ADD COLUMN departureTime TEXT")
                // A server revision can match a cache that predates progress support.
                db.execSQL("UPDATE trips SET mapsSynced = 0")
            }
        }

        fun create(context: Context): IllucDatabase = Room.databaseBuilder(
            context.applicationContext,
            IllucDatabase::class.java,
            DATABASE_NAME,
        )
            .addMigrations(
                migration1To2,
                migration2To3,
                migration3To4,
                migration4To5,
                migration5To6,
                migration6To7,
                migration7To8,
                migration8To9,
                migration9To10,
            )
            .build()
    }
}
