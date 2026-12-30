package app.illuc.backend

import io.ktor.client.request.put
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.util.UUID

class BookingMigrationIntegrationTest : ApiIntegrationFixture() {
    @Test
    fun `V5 migration preserves stop_bookings IDs without merging identical reference codes`() {
        val schema = "v5_migration_test_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        database.inTransaction { conn ->
            conn.createStatement().use { stmt -> stmt.execute("CREATE SCHEMA $schema") }
        }
        try {
            Flyway.configure()
                .dataSource(database.rawDataSource)
                .schemas(schema)
                .defaultSchema(schema)
                .locations("classpath:db/migration")
                .target("4")
                .load()
                .migrate()

            val userId = UUID.randomUUID()
            val tripId = UUID.randomUUID()
            val stop1Id = UUID.randomUUID()
            val stop2Id = UUID.randomUUID()
            val booking1Id = UUID.randomUUID()
            val booking2Id = UUID.randomUUID()
            val booking3Id = UUID.randomUUID()

            database.inTransaction { conn ->
                conn.createStatement().use { stmt -> stmt.execute("SET LOCAL search_path TO $schema") }
                conn.prepareStatement(
                    "INSERT INTO users (id, username, display_name, password_hash, role) VALUES (?, 'ana', 'Ana', 'hash', 'admin')",
                ).use { stmt ->
                    stmt.setObject(1, userId)
                    stmt.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO trips (id, owner_id, title, revision) VALUES (?, ?, 'Migrated Trip', 1)",
                ).use { stmt ->
                    stmt.setObject(1, tripId)
                    stmt.setObject(2, userId)
                    stmt.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO itinerary_stops (id, trip_id, day_date, position, category, title) VALUES (?, ?, DATE '2026-08-01', 0, 'flight', 'Flight Out'), (?, ?, DATE '2026-08-05', 0, 'flight', 'Flight Back')",
                ).use { stmt ->
                    stmt.setObject(1, stop1Id)
                    stmt.setObject(2, tripId)
                    stmt.setObject(3, stop2Id)
                    stmt.setObject(4, tripId)
                    stmt.executeUpdate()
                }
                // Two stops share the same reference code 'SHARED-CODE' plus an extra booking on stop1.
                conn.prepareStatement(
                    """
                    INSERT INTO stop_bookings (id, stop_id, position, provider, reference_code, url, notes)
                    VALUES
                        (?, ?, 0, 'Airline', 'SHARED-CODE', 'https://airline.example/1', 'Seat 1A'),
                        (?, ?, 1, 'Lounge', 'LOUNGE-1', NULL, NULL),
                        (?, ?, 0, 'Airline', 'SHARED-CODE', 'https://airline.example/2', 'Seat 2B')
                    """.trimIndent(),
                ).use { stmt ->
                    stmt.setObject(1, booking1Id)
                    stmt.setObject(2, stop1Id)
                    stmt.setObject(3, booking2Id)
                    stmt.setObject(4, stop1Id)
                    stmt.setObject(5, booking3Id)
                    stmt.setObject(6, stop2Id)
                    stmt.executeUpdate()
                }
            }

            Flyway.configure()
                .dataSource(database.rawDataSource)
                .schemas(schema)
                .defaultSchema(schema)
                .locations("classpath:db/migration")
                .target("5")
                .load()
                .migrate()

            database.inTransaction { conn ->
                conn.createStatement().use { stmt -> stmt.execute("SET LOCAL search_path TO $schema") }
                // All 3 original bookings must exist separately with exact original IDs (never merged by code).
                val migrated = conn.prepareStatement(
                    "SELECT id, trip_id, title, category, provider, reference_code FROM trip_bookings",
                ).use { stmt ->
                    stmt.executeQuery().use { rs ->
                        buildMap {
                            while (rs.next()) {
                                put(
                                    rs.getObject("id", UUID::class.java),
                                    listOf(
                                        rs.getObject("trip_id", UUID::class.java).toString(),
                                        rs.getString("title"),
                                        rs.getString("category"),
                                        rs.getString("provider"),
                                        rs.getString("reference_code"),
                                    ),
                                )
                            }
                        }
                    }
                }
                assertEquals(setOf(booking1Id, booking2Id, booking3Id), migrated.keys)
                assertEquals("Flight Out", migrated.getValue(booking1Id)[1])
                assertEquals("flight", migrated.getValue(booking1Id)[2])
                assertEquals("SHARED-CODE", migrated.getValue(booking1Id)[4])
                assertEquals("Flight Back", migrated.getValue(booking3Id)[1])
                assertEquals("SHARED-CODE", migrated.getValue(booking3Id)[4])

                // Each migrated booking has exactly one stop link with preserved booking_position.
                val links = conn.prepareStatement(
                    "SELECT booking_id, stop_id, booking_position FROM trip_booking_stops",
                ).use { stmt ->
                    stmt.executeQuery().use { rs ->
                        buildMap {
                            while (rs.next()) {
                                put(
                                    rs.getObject("booking_id", UUID::class.java),
                                    rs.getObject("stop_id", UUID::class.java) to rs.getInt("booking_position"),
                                )
                            }
                        }
                    }
                }
                assertEquals(
                    mapOf(
                        booking1Id to (stop1Id to 0),
                        booking2Id to (stop1Id to 1),
                        booking3Id to (stop2Id to 0),
                    ),
                    links,
                )

                // Legacy stop_bookings table was dropped.
                val stopBookingsExists = conn.prepareStatement(
                    "SELECT to_regclass(?)",
                ).use { stmt ->
                    stmt.setString(1, "$schema.stop_bookings")
                    stmt.executeQuery().use { rs -> rs.next() && rs.getString(1) != null }
                }
                assertFalse(stopBookingsExists)
            }
        } finally {
            database.inTransaction { conn ->
                conn.createStatement().use { stmt -> stmt.execute("DROP SCHEMA IF EXISTS $schema CASCADE") }
            }
        }
    }
}
