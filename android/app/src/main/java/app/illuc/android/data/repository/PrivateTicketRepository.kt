package app.illuc.android.data.repository

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.api.WriteTicketRequestDto
import app.illuc.android.data.local.IllucDao
import app.illuc.android.data.local.PrivateTicketEntity
import app.illuc.android.data.local.TicketFileStore
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TripSnapshot
import java.time.Clock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

internal class PrivateTicketRepository(
    private val apiClient: IllucApiClient,
    private val dao: IllucDao,
    private val clock: Clock,
    private val sessions: RepositorySessions,
    private val tripCache: OfflineTripCache,
    private val cacheMutex: Mutex,
    private val cacheJson: Json,
    private val ticketFileStore: TicketFileStore?,
) {
    private val ticketRefreshMutex = Mutex()

    suspend fun refreshTripTickets(tripId: String): ApiResult<List<Ticket>> = ticketRefreshMutex.withLock {
        val session = sessions.requireSession() ?: return@withLock notSignedInFailure()
        when (val result = apiClient.listTickets(session.serverUrl, session.token, tripId)) {
            is ApiResult.Success -> {
                cacheMutex.withLock cache@{
                    if (sessions.activeSession.value != session) return@cache
                    val existing = dao.getPrivateTickets(session.namespaceKey, tripId).associateBy { it.id }
                    val entities = result.data.map { ticket ->
                        val prior = existing[ticket.id]
                        PrivateTicketEntity(
                            namespaceKey = session.namespaceKey,
                            tripId = tripId,
                            id = ticket.id,
                            bookingId = ticket.bookingId,
                            uploaderId = ticket.uploaderId,
                            label = ticket.label,
                            holderIdsJson = cacheJson.encodeToString(ticket.holderIds),
                            recipientIdsJson = cacheJson.encodeToString(ticket.recipientIds),
                            url = ticket.url,
                            mediaType = ticket.mediaType,
                            sizeBytes = ticket.sizeBytes,
                            stopId = ticket.stopId,
                            stayId = ticket.stayId,
                            transportId = ticket.transportId,
                            transportSegmentId = ticket.transportSegmentId,
                            validFrom = ticket.validFrom,
                            validUntil = ticket.validUntil,
                            localFileName = prior?.localFileName,
                            localVerifiedBytes = prior?.localVerifiedBytes,
                            localVerifiedMediaType = prior?.localVerifiedMediaType,
                        )
                    }
                    dao.replacePrivateTicketsForTrip(session.namespaceKey, tripId, entities)
                    ticketFileStore?.reconcileTripFiles(
                        namespaceKey = session.namespaceKey,
                        tripId = tripId,
                        validTicketIds = result.data.filter { it.hasFile }.mapTo(mutableSetOf()) { it.id },
                    )
                }
                result
            }
            is ApiResult.Failure -> {
                if (result.error is ApiError.Forbidden || result.error is ApiError.NotFound) {
                    cacheMutex.withLock {
                        if (sessions.activeSession.value == session) {
                            dao.deletePrivateTicketsForTrip(session.namespaceKey, tripId)
                            ticketFileStore?.clearTrip(session.namespaceKey, tripId)
                        }
                    }
                }
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun createTicket(
        tripId: String,
        bookingId: String?,
        request: WriteTicketRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.createTicket(session.serverUrl, session.token, tripId, bookingId, request, now)
        ) {
            is ApiResult.Success -> {
                tripCache.persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                refreshTripTickets(tripId)
                result
            }
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun updateTicket(
        tripId: String,
        ticketId: String,
        request: WriteTicketRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.updateTicket(session.serverUrl, session.token, tripId, ticketId, request, now)
        ) {
            is ApiResult.Success -> {
                tripCache.persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                refreshTripTickets(tripId)
                result
            }
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun archiveUnavailableTickets(tripId: String, bookingId: String, revision: Long): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.archiveUnavailableTickets(session.serverUrl, session.token, tripId, bookingId, revision, now)) {
            is ApiResult.Success -> {
                tripCache.persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                refreshTripTickets(tripId)
                result
            }
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun deleteTicket(
        tripId: String,
        ticketId: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.deleteTicket(
                session.serverUrl,
                session.token,
                tripId,
                ticketId,
                expectedRevision,
                now,
            )
        ) {
            is ApiResult.Success -> {
                tripCache.persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                ticketFileStore?.deleteTicketFile(session.namespaceKey, tripId, ticketId)
                refreshTripTickets(tripId)
                result
            }
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }
}
