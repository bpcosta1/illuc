package app.illuc.backend.trips

import app.illuc.backend.itinerary.TravelLegMode
import app.illuc.backend.itinerary.TravelLegPreference
import app.illuc.backend.itinerary.ValidatedTravelLegPreference
import java.sql.Connection
import java.sql.Timestamp
import java.sql.Types
import java.time.Instant
import java.util.UUID

class TravelPreferenceRepository {
    fun loadForTrips(conn: Connection, tripIds: List<UUID>): Map<UUID, List<TravelLegPreference>> {
        if (tripIds.isEmpty()) return emptyMap()
        val placeholders = tripIds.joinToString(",") { "?" }
        return conn.prepareStatement(
            """
            SELECT trip_id, from_endpoint, to_endpoint, mode, manual_duration_minutes, updated_at
            FROM trip_travel_leg_preferences
            WHERE trip_id IN ($placeholders)
            ORDER BY from_endpoint ASC, to_endpoint ASC
            """.trimIndent(),
        ).use { stmt ->
            tripIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                val byTrip = mutableMapOf<UUID, MutableList<TravelLegPreference>>()
                while (rs.next()) {
                    val tripId = rs.getObject("trip_id", UUID::class.java)
                    val manualRaw = rs.getObject("manual_duration_minutes") as? Number
                    byTrip.computeIfAbsent(tripId) { mutableListOf() }.add(
                        TravelLegPreference(
                            fromEndpoint = rs.getString("from_endpoint"),
                            toEndpoint = rs.getString("to_endpoint"),
                            mode = TravelLegMode.fromDbValue(rs.getString("mode")),
                            manualDurationMinutes = manualRaw?.toInt(),
                            updatedAt = rs.getTimestamp("updated_at").toInstant().toString(),
                        ),
                    )
                }
                byTrip
            }
        }
    }

    fun countForTrip(conn: Connection, tripId: UUID): Int = conn.prepareStatement(
        "SELECT COUNT(*) FROM trip_travel_leg_preferences WHERE trip_id = ?",
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
    }

    fun exists(conn: Connection, tripId: UUID, fromEndpoint: String, toEndpoint: String): Boolean = conn.prepareStatement(
        """
        SELECT EXISTS (
            SELECT 1 FROM trip_travel_leg_preferences
            WHERE trip_id = ? AND from_endpoint = ? AND to_endpoint = ?
        )
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setString(2, fromEndpoint)
        stmt.setString(3, toEndpoint)
        stmt.executeQuery().use { rs -> rs.next() && rs.getBoolean(1) }
    }

    fun upsert(
        conn: Connection,
        tripId: UUID,
        preference: ValidatedTravelLegPreference,
        now: Instant,
    ) {
        conn.prepareStatement(
            """
            INSERT INTO trip_travel_leg_preferences (
                trip_id, from_endpoint, to_endpoint, mode, manual_duration_minutes, updated_at
            )
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT (trip_id, from_endpoint, to_endpoint)
            DO UPDATE SET
                mode = EXCLUDED.mode,
                manual_duration_minutes = EXCLUDED.manual_duration_minutes,
                updated_at = EXCLUDED.updated_at
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setString(2, preference.fromEndpoint)
            stmt.setString(3, preference.toEndpoint)
            stmt.setString(4, preference.mode.dbValue)
            if (preference.manualDurationMinutes == null) {
                stmt.setNull(5, Types.INTEGER)
            } else {
                stmt.setInt(5, preference.manualDurationMinutes)
            }
            stmt.setTimestamp(6, Timestamp.from(now))
            stmt.executeUpdate()
        }
    }

    fun delete(
        conn: Connection,
        tripId: UUID,
        fromEndpoint: String,
        toEndpoint: String,
    ): Boolean = conn.prepareStatement(
        """
        DELETE FROM trip_travel_leg_preferences
        WHERE trip_id = ? AND from_endpoint = ? AND to_endpoint = ?
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setString(2, fromEndpoint)
        stmt.setString(3, toEndpoint)
        stmt.executeUpdate() > 0
    }

    fun deleteForRemovedStop(conn: Connection, tripId: UUID, stopId: UUID) {
        val id = stopId.toString()
        conn.prepareStatement(
            """
            DELETE FROM trip_travel_leg_preferences
            WHERE trip_id = ?
              AND (
                from_endpoint IN (?, ?, ?)
                OR to_endpoint IN (?, ?, ?)
              )
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setString(2, "stop:$id")
            stmt.setString(3, "stay:$id")
            stmt.setString(4, "arrival:$id")
            stmt.setString(5, "stop:$id")
            stmt.setString(6, "stay:$id")
            stmt.setString(7, "arrival:$id")
            stmt.executeUpdate()
        }
    }
}
