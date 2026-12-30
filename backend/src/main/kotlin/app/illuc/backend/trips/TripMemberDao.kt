package app.illuc.backend.trips

import app.illuc.backend.auth.TripCollaboratorRole
import app.illuc.backend.auth.TripRole
import app.illuc.backend.auth.UserSummary
import java.sql.Connection
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

internal object TripMemberDao {
    fun listTripMembers(conn: Connection, trip: TripRecord): List<TripMember> {
        val members = mutableListOf(
            TripMember(
                user = trip.owner,
                role = TripRole.OWNER,
                joinedAt = trip.createdAt.toString(),
            ),
        )
        conn.prepareStatement(
            """
            SELECT u.id, u.username, u.display_name, tm.role, tm.created_at
            FROM trip_members tm
            JOIN users u ON u.id = tm.user_id
            WHERE tm.trip_id = ?
            ORDER BY tm.created_at ASC, u.username ASC
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, trip.id)
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    members.add(
                        TripMember(
                            user = readUserSummary(rs),
                            role = TripRole.fromDbValue(rs.getString("role")),
                            joinedAt = rs.getTimestamp("created_at").toInstant().toString(),
                        ),
                    )
                }
            }
        }
        return members
    }

    fun findActiveUserByUsername(conn: Connection, username: String): UserSummary? = conn.prepareStatement(
        """
            SELECT id, username, display_name
            FROM users
            WHERE username = ? AND status = 'active'
        """.trimIndent(),
    ).use { stmt ->
        stmt.setString(1, username)
        stmt.executeQuery().use { rs -> if (rs.next()) readUserSummary(rs) else null }
    }

    fun findActiveUserById(conn: Connection, userId: UUID): UserSummary? = conn.prepareStatement(
        """
            SELECT id, username, display_name
            FROM users
            WHERE id = ? AND status = 'active'
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, userId)
        stmt.executeQuery().use { rs -> if (rs.next()) readUserSummary(rs) else null }
    }

    fun findUserSummary(conn: Connection, userId: UUID): UserSummary? = conn.prepareStatement(
        "SELECT id, username, display_name FROM users WHERE id = ?",
    ).use { stmt ->
        stmt.setObject(1, userId)
        stmt.executeQuery().use { rs -> if (rs.next()) readUserSummary(rs) else null }
    }

    fun isTripCollaborator(conn: Connection, tripId: UUID, userId: UUID): Boolean = conn.prepareStatement(
        "SELECT EXISTS (SELECT 1 FROM trip_members WHERE trip_id = ? AND user_id = ?)",
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, userId)
        stmt.executeQuery().use { rs -> rs.next() && rs.getBoolean(1) }
    }

    fun findTripCollaboratorRole(conn: Connection, tripId: UUID, userId: UUID): TripRole? = conn.prepareStatement(
        "SELECT role FROM trip_members WHERE trip_id = ? AND user_id = ?",
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, userId)
        stmt.executeQuery().use { rs ->
            if (!rs.next()) null else TripRole.fromDbValue(rs.getString("role"))
        }
    }

    fun insertTripMember(
        conn: Connection,
        tripId: UUID,
        userId: UUID,
        role: TripCollaboratorRole,
        addedByUserId: UUID,
        now: Instant,
    ) {
        conn.prepareStatement(
            """
            INSERT INTO trip_members (trip_id, user_id, role, added_by_user_id, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, userId)
            stmt.setString(3, role.dbValue)
            stmt.setObject(4, addedByUserId)
            stmt.setTimestamp(5, Timestamp.from(now))
            stmt.setTimestamp(6, Timestamp.from(now))
            stmt.executeUpdate()
        }
    }

    fun updateTripMemberRole(
        conn: Connection,
        tripId: UUID,
        userId: UUID,
        role: TripCollaboratorRole,
        now: Instant,
    ): Instant? = conn.prepareStatement(
        """
            UPDATE trip_members
            SET role = ?, updated_at = ?
            WHERE trip_id = ? AND user_id = ?
            RETURNING created_at
        """.trimIndent(),
    ).use { stmt ->
        stmt.setString(1, role.dbValue)
        stmt.setTimestamp(2, Timestamp.from(now))
        stmt.setObject(3, tripId)
        stmt.setObject(4, userId)
        stmt.executeQuery().use { rs ->
            if (!rs.next()) null else rs.getTimestamp("created_at").toInstant()
        }
    }

    fun deleteTripMember(conn: Connection, tripId: UUID, userId: UUID): Boolean {
        conn.prepareStatement(
            "DELETE FROM trip_explore_dismissals WHERE trip_id = ? AND user_id = ?",
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, userId)
            stmt.executeUpdate()
        }
        return conn.prepareStatement(
            "DELETE FROM trip_members WHERE trip_id = ? AND user_id = ?",
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, userId)
            stmt.executeUpdate() > 0
        }
    }

    fun transferTripOwnership(
        conn: Connection,
        tripId: UUID,
        previousOwnerId: UUID,
        newOwnerId: UUID,
        now: Instant,
    ) {
        conn.prepareStatement(
            "DELETE FROM trip_members WHERE trip_id = ? AND user_id = ?",
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, newOwnerId)
            stmt.executeUpdate()
        }
        conn.prepareStatement(
            """
            UPDATE trips
            SET owner_id = ?, revision = revision + 1, updated_at = ?
            WHERE id = ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, newOwnerId)
            stmt.setTimestamp(2, Timestamp.from(now))
            stmt.setObject(3, tripId)
            stmt.executeUpdate()
        }
        conn.prepareStatement(
            """
            INSERT INTO trip_members (trip_id, user_id, role, added_by_user_id, created_at, updated_at)
            VALUES (?, ?, 'editor', ?, ?, ?)
            ON CONFLICT (trip_id, user_id) DO UPDATE SET role = 'editor', updated_at = EXCLUDED.updated_at
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, previousOwnerId)
            stmt.setObject(3, previousOwnerId)
            stmt.setTimestamp(4, Timestamp.from(now))
            stmt.setTimestamp(5, Timestamp.from(now))
            stmt.executeUpdate()
        }
    }

    private fun readUserSummary(rs: ResultSet): UserSummary = UserSummary(
        id = rs.getObject("id", UUID::class.java).toString(),
        username = rs.getString("username"),
        displayName = rs.getString("display_name"),
    )
}
