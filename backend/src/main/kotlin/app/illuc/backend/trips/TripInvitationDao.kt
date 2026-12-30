package app.illuc.backend.trips

import app.illuc.backend.auth.TripCollaboratorRole
import app.illuc.backend.auth.UserSummary
import java.sql.Connection
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

internal object TripInvitationDao {
    fun insertTripInvitation(
        conn: Connection,
        id: UUID,
        tripId: UUID,
        tokenHash: String,
        createdByUserId: UUID,
        role: TripCollaboratorRole,
        note: String?,
        expiresAt: Instant,
        now: Instant,
    ) {
        conn.prepareStatement(
            """
            INSERT INTO trip_invitations (
                id, trip_id, token_hash, created_by_user_id, role, note, expires_at, created_at
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, id)
            stmt.setObject(2, tripId)
            stmt.setString(3, tokenHash)
            stmt.setObject(4, createdByUserId)
            stmt.setString(5, role.dbValue)
            stmt.setString(6, note)
            stmt.setTimestamp(7, Timestamp.from(expiresAt))
            stmt.setTimestamp(8, Timestamp.from(now))
            stmt.executeUpdate()
        }
    }

    fun listActiveTripInvitations(
        conn: Connection,
        tripId: UUID,
        now: Instant,
    ): List<TripInvitationInfo> = conn.prepareStatement(
        """
            SELECT
                ti.id,
                ti.role,
                ti.note,
                ti.expires_at,
                ti.revoked_at,
                ti.uses_count,
                ti.last_used_at,
                ti.created_at,
                u.id AS creator_id,
                u.username AS creator_username,
                u.display_name AS creator_display_name
            FROM trip_invitations ti
            JOIN users u ON u.id = ti.created_by_user_id
            WHERE ti.trip_id = ?
              AND ti.revoked_at IS NULL
              AND ti.expires_at > ?
            ORDER BY ti.created_at DESC
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setTimestamp(2, Timestamp.from(now))
        stmt.executeQuery().use { rs ->
            buildList {
                while (rs.next()) {
                    add(
                        TripInvitationInfo(
                            id = rs.getObject("id", UUID::class.java).toString(),
                            role = TripCollaboratorRole.fromDbValue(rs.getString("role")),
                            note = rs.getString("note"),
                            expiresAt = rs.getTimestamp("expires_at").toInstant().toString(),
                            revokedAt = rs.getTimestamp("revoked_at")?.toInstant()?.toString(),
                            usesCount = rs.getInt("uses_count"),
                            lastUsedAt = rs.getTimestamp("last_used_at")?.toInstant()?.toString(),
                            createdAt = rs.getTimestamp("created_at").toInstant().toString(),
                            createdBy = UserSummary(
                                id = rs.getObject("creator_id", UUID::class.java).toString(),
                                username = rs.getString("creator_username"),
                                displayName = rs.getString("creator_display_name"),
                            ),
                        ),
                    )
                }
            }
        }
    }

    fun revokeAllTripInvitations(conn: Connection, tripId: UUID, now: Instant) {
        conn.prepareStatement("UPDATE trip_invitations SET revoked_at = ? WHERE trip_id = ? AND revoked_at IS NULL").use { stmt ->
            stmt.setTimestamp(1, Timestamp.from(now))
            stmt.setObject(2, tripId)
            stmt.executeUpdate()
        }
    }

    fun revokeTripInvitation(
        conn: Connection,
        tripId: UUID,
        invitationId: UUID,
        now: Instant,
    ): Boolean = conn.prepareStatement(
        """
            UPDATE trip_invitations
            SET revoked_at = ?
            WHERE id = ? AND trip_id = ? AND revoked_at IS NULL
        """.trimIndent(),
    ).use { stmt ->
        stmt.setTimestamp(1, Timestamp.from(now))
        stmt.setObject(2, invitationId)
        stmt.setObject(3, tripId)
        stmt.executeUpdate() > 0
    }

    fun findTripInvitationState(
        conn: Connection,
        tripId: UUID,
        invitationId: UUID,
    ): Pair<Boolean, Boolean>? = conn.prepareStatement(
        """
            SELECT revoked_at IS NOT NULL AS is_revoked
            FROM trip_invitations
            WHERE id = ? AND trip_id = ?
            FOR UPDATE
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, invitationId)
        stmt.setObject(2, tripId)
        stmt.executeQuery().use { rs ->
            if (!rs.next()) null else (true to rs.getBoolean("is_revoked"))
        }
    }

    fun findTripInvitationByHash(
        conn: Connection,
        tokenHash: String,
        forUpdate: Boolean,
    ): TripRepository.TripInvitationRecord? {
        val lockClause = if (forUpdate) " FOR UPDATE OF ti" else ""
        return conn.prepareStatement(
            """
            SELECT
                ti.id,
                ti.trip_id,
                t.title AS trip_title,
                t.owner_id AS trip_owner_id,
                t.start_date AS trip_start_date,
                t.end_date AS trip_end_date,
                ti.role,
                ti.note,
                ti.expires_at,
                ti.revoked_at,
                ti.uses_count,
                ti.last_used_at,
                ti.created_at,
                u.id AS creator_id,
                u.username AS creator_username,
                u.display_name AS creator_display_name
            FROM trip_invitations ti
            JOIN trips t ON t.id = ti.trip_id
            JOIN users u ON u.id = ti.created_by_user_id
            WHERE ti.token_hash = ?$lockClause
            """.trimIndent(),
        ).use { stmt ->
            stmt.setString(1, tokenHash)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) {
                    null
                } else {
                    TripRepository.TripInvitationRecord(
                        id = rs.getObject("id", UUID::class.java),
                        tripId = rs.getObject("trip_id", UUID::class.java),
                        tripTitle = rs.getString("trip_title"),
                        tripOwnerId = rs.getObject("trip_owner_id", UUID::class.java),
                        tripStartDate = rs.getObject("trip_start_date", LocalDate::class.java),
                        tripEndDate = rs.getObject("trip_end_date", LocalDate::class.java),
                        createdBy = UserSummary(
                            id = rs.getObject("creator_id", UUID::class.java).toString(),
                            username = rs.getString("creator_username"),
                            displayName = rs.getString("creator_display_name"),
                        ),
                        role = TripCollaboratorRole.fromDbValue(rs.getString("role")),
                        note = rs.getString("note"),
                        expiresAt = rs.getTimestamp("expires_at").toInstant(),
                        revokedAt = rs.getTimestamp("revoked_at")?.toInstant(),
                        usesCount = rs.getInt("uses_count"),
                        lastUsedAt = rs.getTimestamp("last_used_at")?.toInstant(),
                        createdAt = rs.getTimestamp("created_at").toInstant(),
                    )
                }
            }
        }
    }

    fun incrementTripInvitationUse(
        conn: Connection,
        invitationId: UUID,
        now: Instant,
    ) {
        conn.prepareStatement(
            """
            UPDATE trip_invitations
            SET uses_count = uses_count + 1, last_used_at = ?
            WHERE id = ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setTimestamp(1, Timestamp.from(now))
            stmt.setObject(2, invitationId)
            stmt.executeUpdate()
        }
    }
}
