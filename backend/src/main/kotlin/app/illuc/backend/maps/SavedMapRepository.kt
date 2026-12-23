package app.illuc.backend.maps

import app.illuc.backend.AppJson
import app.illuc.backend.http.NotFoundException
import kotlinx.serialization.KSerializer
import java.sql.Connection
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

internal class SavedMapRepository<T>(
    private val table: String,
    private val resource: String,
    private val serializer: KSerializer<T>,
) {
    fun loadByTrip(conn: Connection, tripIds: List<UUID>): Map<UUID, List<T>> {
        if (tripIds.isEmpty()) return emptyMap()
        val placeholders = tripIds.joinToString(",") { "?" }
        return conn.prepareStatement(
            "SELECT trip_id, payload FROM $table WHERE trip_id IN ($placeholders) ORDER BY created_at, id",
        ).use { stmt ->
            tripIds.forEachIndexed { index, id -> stmt.setObject(index + 1, id) }
            stmt.executeQuery().use { rows ->
                val result = mutableMapOf<UUID, MutableList<T>>()
                while (rows.next()) {
                    val tripId = rows.getObject(1, UUID::class.java)
                    result.getOrPut(tripId) { mutableListOf() }.add(AppJson.decodeFromString(serializer, rows.getString(2)))
                }
                result
            }
        }
    }

    fun get(conn: Connection, tripId: UUID, id: UUID): T =
        conn.prepareStatement("SELECT payload FROM $table WHERE trip_id = ? AND id = ?").use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, id)
            stmt.executeQuery().use { rows ->
                if (!rows.next()) throw missing()
                AppJson.decodeFromString(serializer, rows.getString(1))
            }
        }

    fun insert(conn: Connection, tripId: UUID, id: UUID, now: Instant, value: T) {
        conn.prepareStatement("INSERT INTO $table (trip_id, id, created_at, payload) VALUES (?, ?, ?, ?::jsonb)").use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, id)
            stmt.setTimestamp(3, Timestamp.from(now))
            stmt.setString(4, AppJson.encodeToString(serializer, value))
            stmt.executeUpdate()
        }
    }

    fun replace(conn: Connection, tripId: UUID, id: UUID, value: T) {
        conn.prepareStatement("UPDATE $table SET payload = ?::jsonb WHERE trip_id = ? AND id = ?").use { stmt ->
            stmt.setString(1, AppJson.encodeToString(serializer, value))
            stmt.setObject(2, tripId)
            stmt.setObject(3, id)
            if (stmt.executeUpdate() == 0) throw missing()
        }
    }

    fun delete(conn: Connection, tripId: UUID, id: UUID) {
        conn.prepareStatement("DELETE FROM $table WHERE trip_id = ? AND id = ?").use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, id)
            if (stmt.executeUpdate() == 0) throw missing()
        }
    }

    private fun missing() = NotFoundException("$resource was not found in this trip.")

    companion object {
        val places = SavedMapRepository("saved_places", "Saved place", SavedPlace.serializer())
        val routes = SavedMapRepository("saved_routes", "Saved route", SavedRoute.serializer())
    }
}
