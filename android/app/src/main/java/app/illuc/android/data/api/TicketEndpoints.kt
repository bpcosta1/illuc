package app.illuc.android.data.api

import app.illuc.android.data.local.TicketFileValidator
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TripSnapshot
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import javax.net.ssl.SSLException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

internal class TicketEndpoints(
    private val http: ApiHttpTransport,
    private val httpClient: OkHttpClient,
    private val ioDispatcher: CoroutineDispatcher,
) {
    suspend fun listTickets(
        serverUrl: String,
        token: String,
        tripId: String,
    ): ApiResult<List<Ticket>> = http.execute(
        request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "tickets"))
            .header("Cache-Control", "no-store")
            .get()
            .build(),
    ) { code, body, etag ->
        if (code == 200) {
            val dto = http.json.decodeFromString(TicketListResponseDto.serializer(), body)
            ApiResult.Success(dto.tickets.map { it.toDomain() }, etag = etag)
        } else {
            http.parseError(code, body)
        }
    }

    suspend fun createTicket(
        serverUrl: String,
        token: String,
        tripId: String,
        bookingId: String?,
        requestDto: WriteTicketRequestDto,
        now: Instant,
    ): ApiResult<TripSnapshot> {
        val payload = http.json.encodeToString(WriteTicketRequestDto.serializer(), requestDto)
        val path = if (bookingId == null) tripCollectionPath(tripId, "tickets") else "${tripCollectionPath(tripId, "bookings", bookingId)}/tickets"
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, path)
                .header("If-Match", "\"rev-${requestDto.expectedRevision}\"")
                .post(http.jsonBody(payload))
                .build(),
        ) { code, body, etag ->
            if (code == 200 || code == 201) {
                val dto = http.json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                http.parseError(code, body)
            }
        }
    }

    suspend fun updateTicket(
        serverUrl: String,
        token: String,
        tripId: String,
        ticketId: String,
        requestDto: WriteTicketRequestDto,
        now: Instant,
    ): ApiResult<TripSnapshot> {
        val payload = http.json.encodeToString(WriteTicketRequestDto.serializer(), requestDto)
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "tickets", ticketId))
                .header("If-Match", "\"rev-${requestDto.expectedRevision}\"")
                .put(http.jsonBody(payload))
                .build(),
        ) { code, body, etag ->
            if (code == 200) {
                val dto = http.json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                http.parseError(code, body)
            }
        }
    }

    suspend fun deleteTicket(
        serverUrl: String,
        token: String,
        tripId: String,
        ticketId: String,
        expectedRevision: Long,
        now: Instant,
    ): ApiResult<TripSnapshot> = http.execute(
        request = http.authorizedRequest(
            serverUrl,
            token,
            "${tripCollectionPath(tripId, "tickets", ticketId)}?expectedRevision=$expectedRevision",
        )
            .header("If-Match", "\"rev-$expectedRevision\"")
            .delete()
            .build(),
    ) { code, body, etag ->
        if (code == 200) {
            val dto = http.json.decodeFromString(TripSnapshotDto.serializer(), body)
            ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
        } else {
            http.parseError(code, body)
        }
    }

    suspend fun archiveUnavailableTickets(
        serverUrl: String,
        token: String,
        tripId: String,
        bookingId: String,
        revision: Long,
        now: Instant,
    ): ApiResult<TripSnapshot> = http.execute(
        request = http.authorizedRequest(serverUrl, token, "${tripCollectionPath(tripId, "bookings", bookingId)}/tickets/unavailable?expectedRevision=$revision")
            .delete()
            .build(),
    ) { code, body, etag ->
        if (code == 200) {
            val dto = http.json.decodeFromString(TripSnapshotDto.serializer(), body)
            ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
        } else {
            http.parseError(code, body)
        }
    }

    suspend fun downloadTicketFile(
        serverUrl: String,
        token: String,
        tripId: String,
        ticketId: String,
    ): ApiResult<DownloadedTicketFile> = withContext(ioDispatcher) {
        val path = "${tripCollectionPath(tripId, "tickets", ticketId)}/file"
        val request = Request.Builder()
            .url("${serverUrl.trimEnd('/')}$path")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/pdf, image/jpeg, image/png")
            .header("Cache-Control", "no-store")
            .get()
            .build()
        http.insecureRequestFailure(request)?.let { return@withContext it }
        try {
            httpClient.newCall(request).execute().use { response ->
                val code = response.code
                if (code != 200) {
                    val errorBody = try {
                        response.body.string()
                    } catch (_: Exception) {
                        ""
                    }
                    return@withContext http.parseError(code, errorBody)
                }
                val declaredType = response.header("Content-Type")
                val normalizedType = TicketFileValidator.normalizeMediaType(declaredType)
                    ?: return@withContext ApiResult.Failure(
                        ApiError.ServerError(
                            statusCode = code,
                            code = "unsupported_ticket_media_type",
                            userMessage = "Ticket file has an unsupported format. Only PDF, JPEG, and PNG files are allowed.",
                        ),
                    )
                val contentLength = response.body.contentLength()
                if (contentLength > TicketFileValidator.MAX_TICKET_FILE_BYTES) {
                    return@withContext ApiResult.Failure(
                        ApiError.ServerError(
                            statusCode = code,
                            code = "ticket_too_large",
                            userMessage = "Ticket file exceeds the 8 MiB safety limit.",
                        ),
                    )
                }
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                response.body.byteStream().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > TicketFileValidator.MAX_TICKET_FILE_BYTES) {
                            return@withContext ApiResult.Failure(
                                ApiError.ServerError(
                                    statusCode = code,
                                    code = "ticket_too_large",
                                    userMessage = "Ticket file exceeds the 8 MiB safety limit.",
                                ),
                            )
                        }
                        output.write(buffer, 0, read)
                    }
                }
                val bytes = output.toByteArray()
                val verifiedType = TicketFileValidator.validateBytes(bytes, normalizedType)
                    ?: return@withContext ApiResult.Failure(
                        ApiError.ServerError(
                            statusCode = code,
                            code = "invalid_ticket_file",
                            userMessage = "Downloaded ticket file failed format verification.",
                        ),
                    )
                ApiResult.Success(DownloadedTicketFile(bytes = bytes, mediaType = verifiedType))
            }
        } catch (e: UnknownHostException) {
            ApiResult.Failure(ApiError.ConnectionFailed("Could not reach server. Check the URL and your network connection.", e))
        } catch (e: ConnectException) {
            ApiResult.Failure(ApiError.ConnectionFailed("Connection refused by server. Verify the server is running and reachable.", e))
        } catch (e: SocketTimeoutException) {
            ApiResult.Failure(ApiError.ConnectionFailed("Server timed out while downloading ticket.", e))
        } catch (e: SSLException) {
            ApiResult.Failure(ApiError.ConnectionFailed("Secure HTTPS connection failed while downloading ticket.", e))
        } catch (e: IOException) {
            ApiResult.Failure(ApiError.ConnectionFailed("Network error while downloading ticket.", e))
        }
    }
}
