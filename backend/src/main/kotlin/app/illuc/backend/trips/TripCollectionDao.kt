package app.illuc.backend.trips

import java.sql.Connection
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

internal object TripCollectionDao {
    fun findExistingSavedPlaceIds(conn: Connection, tripId: UUID, placeIds: Collection<UUID>): Set<UUID> {
        if (placeIds.isEmpty()) return emptySet()
        val unique = placeIds.distinct()
        val placeholders = unique.joinToString(",") { "?" }
        return conn.prepareStatement(
            "SELECT id FROM saved_places WHERE trip_id = ? AND id IN ($placeholders)",
        ).use { stmt ->
            stmt.setObject(1, tripId)
            unique.forEachIndexed { idx, id -> stmt.setObject(idx + 2, id) }
            stmt.executeQuery().use { rs ->
                buildSet {
                    while (rs.next()) {
                        add(rs.getObject("id", UUID::class.java))
                    }
                }
            }
        }
    }

    fun collectionExists(conn: Connection, tripId: UUID, collectionId: UUID): Boolean = conn.prepareStatement(
        "SELECT EXISTS (SELECT 1 FROM place_collections WHERE trip_id = ? AND id = ?)",
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, collectionId)
        stmt.executeQuery().use { rs -> rs.next() && rs.getBoolean(1) }
    }

    fun insertCollection(
        conn: Connection,
        id: UUID,
        tripId: UUID,
        name: String,
        placeIds: List<UUID>,
        now: Instant,
    ) {
        conn.prepareStatement(
            """
            INSERT INTO place_collections (id, trip_id, name, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, id)
            stmt.setObject(2, tripId)
            stmt.setString(3, name)
            stmt.setTimestamp(4, Timestamp.from(now))
            stmt.setTimestamp(5, Timestamp.from(now))
            stmt.executeUpdate()
        }
        replaceCollectionItems(conn, id, placeIds)
    }

    fun updateCollection(
        conn: Connection,
        tripId: UUID,
        collectionId: UUID,
        name: String,
        placeIds: List<UUID>,
        now: Instant,
    ): Boolean {
        val updated = conn.prepareStatement(
            """
            UPDATE place_collections
            SET name = ?, updated_at = ?
            WHERE trip_id = ? AND id = ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setString(1, name)
            stmt.setTimestamp(2, Timestamp.from(now))
            stmt.setObject(3, tripId)
            stmt.setObject(4, collectionId)
            stmt.executeUpdate() > 0
        }
        if (!updated) return false
        replaceCollectionItems(conn, collectionId, placeIds)
        return true
    }

    fun deleteCollection(conn: Connection, tripId: UUID, collectionId: UUID): Boolean = conn.prepareStatement(
        "DELETE FROM place_collections WHERE trip_id = ? AND id = ?",
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, collectionId)
        stmt.executeUpdate() > 0
    }

    private fun replaceCollectionItems(conn: Connection, collectionId: UUID, placeIds: List<UUID>) {
        conn.prepareStatement("DELETE FROM place_collection_items WHERE collection_id = ?").use { stmt ->
            stmt.setObject(1, collectionId)
            stmt.executeUpdate()
        }
        if (placeIds.isEmpty()) return
        conn.prepareStatement(
            """
            INSERT INTO place_collection_items (collection_id, place_id, position)
            VALUES (?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            placeIds.forEachIndexed { index, placeId ->
                stmt.setObject(1, collectionId)
                stmt.setObject(2, placeId)
                stmt.setInt(3, index)
                stmt.addBatch()
            }
            stmt.executeBatch()
        }
    }

    fun loadCollectionsForTrips(conn: Connection, tripIds: List<UUID>): Map<UUID, List<PlaceCollection>> {
        if (tripIds.isEmpty()) return emptyMap()
        val placeholders = tripIds.joinToString(",") { "?" }

        data class RawCollection(val id: UUID, val tripId: UUID, val name: String)

        val rawCollections = conn.prepareStatement(
            """
            SELECT id, trip_id, name
            FROM place_collections
            WHERE trip_id IN ($placeholders)
            ORDER BY created_at ASC, id ASC
            """.trimIndent(),
        ).use { stmt ->
            tripIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            RawCollection(
                                id = rs.getObject("id", UUID::class.java),
                                tripId = rs.getObject("trip_id", UUID::class.java),
                                name = rs.getString("name"),
                            ),
                        )
                    }
                }
            }
        }
        if (rawCollections.isEmpty()) return emptyMap()

        val collectionIds = rawCollections.map { it.id }
        val itemPlaceholders = collectionIds.joinToString(",") { "?" }
        val placeIdsByCollection = mutableMapOf<UUID, MutableList<String>>()
        conn.prepareStatement(
            """
            SELECT collection_id, place_id
            FROM place_collection_items
            WHERE collection_id IN ($itemPlaceholders)
            ORDER BY position ASC, place_id ASC
            """.trimIndent(),
        ).use { stmt ->
            collectionIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    val colId = rs.getObject("collection_id", UUID::class.java)
                    val placeId = rs.getObject("place_id", UUID::class.java).toString()
                    placeIdsByCollection.computeIfAbsent(colId) { mutableListOf() }.add(placeId)
                }
            }
        }

        val result = mutableMapOf<UUID, MutableList<PlaceCollection>>()
        rawCollections.forEach { raw ->
            result.computeIfAbsent(raw.tripId) { mutableListOf() }.add(
                PlaceCollection(
                    id = raw.id.toString(),
                    name = raw.name,
                    placeIds = placeIdsByCollection[raw.id].orEmpty(),
                ),
            )
        }
        return result
    }
}
