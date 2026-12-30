package app.illuc.backend.explore

import app.illuc.backend.db.Database
import app.illuc.backend.trips.TripDao
import java.sql.Connection
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

internal class ExploreDismissalRepository(private val database: Database) {
    fun list(tripId: UUID, userId: UUID): Map<String, Boolean> = database.inTransaction(
        isolation = Connection.TRANSACTION_READ_COMMITTED,
        readOnly = true,
    ) { conn ->
        TripDao.requireTripAccess(conn, tripId, userId)
        conn.prepareStatement(
            "SELECT suggestion_key, dismissed FROM trip_explore_dismissals WHERE trip_id = ? AND user_id = ?",
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, userId)
            stmt.executeQuery().use { rs ->
                buildMap {
                    while (rs.next()) put(rs.getString("suggestion_key"), rs.getBoolean("dismissed"))
                }
            }
        }
    }

    fun set(tripId: UUID, userId: UUID, key: String, dismissed: Boolean, now: Instant) {
        database.inTransaction { conn ->
            TripDao.requireTripAccess(conn, tripId, userId, forUpdate = true)
            conn.prepareStatement(
                """
                INSERT INTO trip_explore_dismissals (trip_id, user_id, suggestion_key, dismissed, updated_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (trip_id, user_id, suggestion_key)
                DO UPDATE SET dismissed = EXCLUDED.dismissed, updated_at = EXCLUDED.updated_at
                """.trimIndent(),
            ).use { stmt ->
                stmt.setObject(1, tripId)
                stmt.setObject(2, userId)
                stmt.setString(3, key)
                stmt.setBoolean(4, dismissed)
                stmt.setTimestamp(5, Timestamp.from(now))
                stmt.executeUpdate()
            }
        }
    }
}
