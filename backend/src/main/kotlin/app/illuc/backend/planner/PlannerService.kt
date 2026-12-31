package app.illuc.backend.planner

import app.illuc.backend.auth.TripRole
import app.illuc.backend.db.Database
import app.illuc.backend.http.FieldError
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.http.StaleRevisionException
import app.illuc.backend.http.Validation
import app.illuc.backend.http.ValidationException
import app.illuc.backend.itinerary.ValidatedMoment
import app.illuc.backend.maps.MapService
import app.illuc.backend.trips.TripRepository
import app.illuc.backend.trips.TripSnapshot
import app.illuc.backend.trips.setMoment
import app.illuc.backend.trips.setNullableInt
import java.sql.Connection
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

internal class PlannerService(
    private val database: Database,
    private val maps: MapService,
    private val clock: Clock,
    private val repository: TripRepository = TripRepository(),
) {
    // Keep only schedule changes, never titles, bookings, route geometry or trip snapshots.
    private data class Pending(
        val user: UUID,
        val trip: UUID,
        val revision: Long,
        val date: LocalDate,
        val changes: List<Change>,
        val expires: Instant,
    )

    private data class Change(val position: Int, val before: PlannerRow, val after: PlannerRow)

    private val pending = linkedMapOf<String, Pending>()

    suspend fun preview(trip: UUID, user: UUID, session: UUID, request: PlannerRequest): PlannerPreview {
        val errors = mutableListOf<FieldError>()
        val date = Validation.parseLocalDate(request.dayDate, "dayDate", errors)
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        if (date == null || errors.isNotEmpty()) throw ValidationException(errors)
        val snapshot = database.inTransaction(Connection.TRANSACTION_REPEATABLE_READ, readOnly = true) { conn ->
            val access = repository.requireTripAccess(conn, trip, user, TripRole.EDITOR)
            if (request.expectedRevision != access.revision) throw StaleRevisionException(request.expectedRevision, access.revision)
            repository.loadTripSnapshot(conn, trip, user, clock.instant())
        }
        val preview = DayPlanner(snapshot, request.copy(dayDate = date.toString()), maps.plannerRouter(session, user)).preview()
        val current = preview.current.associateBy { it.stopId }
        val now = clock.instant()
        synchronized(pending) {
            pending.values.removeIf { it.expires <= now }
            for (option in preview.options) {
                val changed = option.changedStopIds.toSet()
                val edits = option.rows.mapIndexedNotNull { position, row ->
                    if (row.stopId in changed) Change(position, current.getValue(row.stopId), row) else null
                }
                pending[option.id] = Pending(user, trip, request.expectedRevision, date, edits, now.plusSeconds(900))
                if (pending.size > 512) pending.remove(pending.keys.first())
            }
        }
        return preview
    }

    fun apply(trip: UUID, user: UUID, request: ApplyPlannerRequest): TripSnapshot = database.inTransaction { conn ->
        repository.lockTripForUpdate(conn, trip, user, request.expectedRevision)
        val now = clock.instant()
        val option = synchronized(pending) { pending[request.optionId] }
            ?.takeIf { it.user == user && it.trip == trip && it.revision == request.expectedRevision && it.expires > now }
            ?: throw NotFoundException("Preview unavailable. Review this day again before applying changes.", "planner_preview_missing")
        save(conn, option, now)
        repository.bumpTripRevision(conn, trip, now)
        repository.loadTripSnapshot(conn, trip, user, now)
    }

    private fun save(conn: Connection, option: Pending, now: Instant) {
        val stops = repository.listStopRecordsForDay(conn, option.trip, option.date).associateBy { it.id.toString() }
        conn.prepareStatement(
            """
            UPDATE itinerary_stops SET position = ?, progress = ?, departure_time = ?, duration_minutes = ?,
                start_date = ?, start_time = ?, start_time_zone = ?, end_date = ?, end_time = ?, end_time_zone = ?, updated_at = ?
            WHERE trip_id = ? AND id = ?
            """.trimIndent(),
        ).use { stmt ->
            for ((position, before, row) in option.changes) {
                val stop = stops.getValue(row.stopId)
                val moved = row.startTime != before.startTime
                val shortened = row.durationMinutes != before.durationMinutes
                val start = if (moved) {
                    ValidatedMoment(option.date, LocalTime.parse(requireNotNull(row.startTime)), stop.start?.timeZone ?: stop.location?.metadata?.timeZone)
                } else {
                    stop.start
                }
                val end = if ((moved || shortened) && stop.end != null) {
                    stop.end.copy(time = requireNotNull(start).time.plusMinutes(requireNotNull(row.durationMinutes).toLong()))
                } else {
                    stop.end
                }
                stmt.setInt(1, position)
                stmt.setString(2, row.progress.name.lowercase())
                stmt.setObject(3, row.departureTime?.let(LocalTime::parse))
                setNullableInt(stmt, 4, if (shortened) row.durationMinutes else stop.durationMinutes)
                setMoment(stmt, 5, start)
                setMoment(stmt, 8, end)
                stmt.setTimestamp(11, Timestamp.from(now))
                stmt.setObject(12, option.trip)
                stmt.setObject(13, stop.id)
                stmt.addBatch()
            }
            stmt.executeBatch()
        }
    }
}
