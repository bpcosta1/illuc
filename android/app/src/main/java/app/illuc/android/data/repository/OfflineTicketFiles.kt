package app.illuc.android.data.repository

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.local.IllucDao
import app.illuc.android.data.local.LocalTicketCheckResult
import app.illuc.android.data.local.PrivateTicketEntity
import app.illuc.android.data.local.TicketFileStore
import app.illuc.android.data.local.VerifiedTicketFile
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TicketWithOfflineState
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

@OptIn(ExperimentalCoroutinesApi::class)
internal class OfflineTicketFiles(
    private val apiClient: IllucApiClient,
    private val dao: IllucDao,
    private val sessions: RepositorySessions,
    private val cacheMutex: Mutex,
    private val cacheJson: Json,
    private val ticketFileStore: TicketFileStore?,
) {
    fun observeTripTickets(tripId: String): Flow<List<TicketWithOfflineState>> =
        sessions.activeSession.flatMapLatest { session ->
            if (session == null) {
                flowOf(emptyList())
            } else {
                dao.observePrivateTickets(session.namespaceKey, tripId).map { entities ->
                    entities.map { entity -> entity.toTicketWithOfflineState(session.namespaceKey) }
                }
            }
        }

    suspend fun downloadTicketFile(
        tripId: String,
        ticketId: String,
    ): ApiResult<VerifiedTicketFile> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val store = ticketFileStore ?: return ApiResult.Failure(
            ApiError.ServerError(0, "ticket_storage_unavailable", "Private ticket storage is unavailable."),
        )
        return when (val result = apiClient.downloadTicketFile(session.serverUrl, session.token, tripId, ticketId)) {
            is ApiResult.Success -> {
                val saved = cacheMutex.withLock {
                    if (sessions.activeSession.value != session) return@withLock null
                    // A concurrent sync may have revoked or replaced the ticket during download.
                    val ticket = dao.getPrivateTicket(session.namespaceKey, tripId, ticketId) ?: return@withLock null
                    if (ticket.mediaType != result.data.mediaType ||
                        (ticket.sizeBytes != null && ticket.sizeBytes != result.data.bytes.size.toLong())
                    ) return@withLock null
                    val verified = store.saveVerifiedFile(
                        namespaceKey = session.namespaceKey,
                        tripId = tripId,
                        ticketId = ticketId,
                        declaredMediaType = result.data.mediaType,
                        bytes = result.data.bytes,
                    ) ?: return@withLock null
                    dao.updatePrivateTicketFileState(
                        namespaceKey = session.namespaceKey,
                        tripId = tripId,
                        ticketId = ticketId,
                        localFileName = verified.fileName,
                        localVerifiedBytes = verified.sizeBytes,
                        localVerifiedMediaType = verified.mediaType,
                    )
                    verified
                }
                if (saved == null) {
                    ApiResult.Failure(
                        ApiError.ServerError(
                            statusCode = 0,
                            code = "ticket_verification_failed",
                            userMessage = "Ticket file could not be verified on this device.",
                        ),
                    )
                } else {
                    ApiResult.Success(saved)
                }
            }
            is ApiResult.Failure -> {
                if (result.error is ApiError.Forbidden || result.error is ApiError.NotFound) {
                    cacheMutex.withLock {
                        if (sessions.activeSession.value == session) {
                            store.deleteTicketFile(session.namespaceKey, tripId, ticketId)
                            dao.deletePrivateTicket(session.namespaceKey, tripId, ticketId)
                        }
                    }
                }
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun verifyLocalTicketFile(tripId: String, ticketId: String): File? {
        val session = sessions.requireSession() ?: return null
        val store = ticketFileStore ?: return null
        val row = dao.getPrivateTicket(session.namespaceKey, tripId, ticketId) ?: return null
        val inspection = store.inspectStoredFile(
            namespaceKey = session.namespaceKey,
            tripId = tripId,
            ticket = row.toDomainTicket(),
            storedFileName = row.localFileName,
        )
        return if (inspection.result == LocalTicketCheckResult.VERIFIED) inspection.file else null
    }

    suspend fun removeLocalTicketFile(tripId: String, ticketId: String) {
        val session = sessions.requireSession() ?: return
        cacheMutex.withLock {
            if (sessions.activeSession.value != session) return@withLock
            ticketFileStore?.deleteTicketFile(session.namespaceKey, tripId, ticketId)
            dao.updatePrivateTicketFileState(
                namespaceKey = session.namespaceKey,
                tripId = tripId,
                ticketId = ticketId,
                localFileName = null,
                localVerifiedBytes = null,
                localVerifiedMediaType = null,
            )
        }
    }

    suspend fun removeAllLocalTicketFiles(tripId: String) {
        val session = sessions.requireSession() ?: return
        cacheMutex.withLock {
            if (sessions.activeSession.value != session) return@withLock
            ticketFileStore?.clearTrip(session.namespaceKey, tripId)
            dao.clearPrivateTicketFileStateForTrip(session.namespaceKey, tripId)
        }
    }

    private fun PrivateTicketEntity.toDomainTicket(): Ticket = Ticket(
        id = id,
        bookingId = bookingId,
        uploaderId = uploaderId,
        label = label,
        holderIds = try {
            cacheJson.decodeFromString<List<String>>(holderIdsJson)
        } catch (_: Exception) {
            emptyList()
        },
        recipientIds = try {
            cacheJson.decodeFromString<List<String>>(recipientIdsJson)
        } catch (_: Exception) {
            emptyList()
        },
        url = url,
        mediaType = mediaType,
        stopId = stopId,
        stayId = stayId,
        transportId = transportId,
        transportSegmentId = transportSegmentId,
        validFrom = validFrom,
        validUntil = validUntil,
        sizeBytes = sizeBytes,
    )

    private fun PrivateTicketEntity.toTicketWithOfflineState(namespaceKey: String): TicketWithOfflineState {
        val ticket = toDomainTicket()
        if (!ticket.hasFile) {
            return TicketWithOfflineState(
                ticket = ticket,
                offlineStatus = if (ticket.isIssuerOnly) {
                    TicketOfflineStatus.ISSUER_ONLY
                } else {
                    TicketOfflineStatus.NOT_DOWNLOADED
                },
            )
        }
        val store = ticketFileStore
            ?: return TicketWithOfflineState(ticket = ticket, offlineStatus = TicketOfflineStatus.NOT_DOWNLOADED)
        val inspection = store.inspectStoredFile(
            namespaceKey = namespaceKey,
            tripId = tripId,
            ticket = ticket,
            storedFileName = localFileName,
        )
        return when (inspection.result) {
            LocalTicketCheckResult.VERIFIED -> TicketWithOfflineState(
                ticket = ticket,
                offlineStatus = TicketOfflineStatus.AVAILABLE_OFFLINE,
                localFilePath = inspection.file?.absolutePath,
            )
            LocalTicketCheckResult.OUTDATED -> TicketWithOfflineState(
                ticket = ticket,
                offlineStatus = TicketOfflineStatus.OUTDATED,
                localFilePath = inspection.file?.absolutePath,
            )
            LocalTicketCheckResult.MISSING -> TicketWithOfflineState(
                ticket = ticket,
                offlineStatus = TicketOfflineStatus.NOT_DOWNLOADED,
            )
        }
    }
}
