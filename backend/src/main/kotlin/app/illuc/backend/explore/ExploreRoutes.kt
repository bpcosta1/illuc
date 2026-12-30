package app.illuc.backend.explore

import app.illuc.backend.auth.currentSession
import app.illuc.backend.http.BadRequestException
import app.illuc.backend.http.Validation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.UUID

internal fun Route.exploreRoutes(explore: ExploreService) {
    route("/trips/{tripId}/explore") {
        get {
            call.response.header(HttpHeaders.CacheControl, "private, no-store")
            val tripId = Validation.parseUuidPathParam(call, "tripId")
            val session = call.currentSession()
            call.respond(
                HttpStatusCode.OK,
                explore.get(
                    tripId = tripId,
                    userId = session.userId,
                    sessionId = session.id,
                    date = call.exploreDate(),
                    afterStopId = call.exploreUuid("afterStopId"),
                    beforeStopId = call.exploreUuid("beforeStopId"),
                    rainy = call.exploreRainy(),
                ),
            )
        }

        put("/dismissal") {
            val tripId = Validation.parseUuidPathParam(call, "tripId")
            val session = call.currentSession()
            explore.setDismissal(tripId, session.userId, call.receive<ExploreDismissal>())
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

private fun ApplicationCall.exploreDate(): LocalDate? = singleQueryParameter("date")?.let { raw ->
    if (!DATE_REGEX.matches(raw)) invalidQuery("date", "Use an ISO calendar date (YYYY-MM-DD).")
    try {
        LocalDate.parse(raw).takeIf { it.year in 1..9999 }
            ?: invalidQuery("date", "Use an ISO calendar date (YYYY-MM-DD).")
    } catch (_: DateTimeParseException) {
        invalidQuery("date", "Use an ISO calendar date (YYYY-MM-DD).")
    }
}

private fun ApplicationCall.exploreUuid(field: String): UUID? = singleQueryParameter(field)?.let { raw ->
    try {
        UUID.fromString(raw)
    } catch (_: IllegalArgumentException) {
        invalidQuery(field, "Provide a valid UUID.")
    }
}

private fun ApplicationCall.exploreRainy(): Boolean = singleQueryParameter("rainy")?.let { raw ->
    raw.toBooleanStrictOrNull() ?: invalidQuery("rainy", "Provide true or false.")
} ?: false

private fun io.ktor.server.application.ApplicationCall.singleQueryParameter(field: String): String? {
    val values = request.queryParameters.getAll(field) ?: return null
    if (values.size != 1) invalidQuery(field, "Provide a single value.")
    return values.single().trim().takeIf(String::isNotEmpty) ?: invalidQuery(field, "Provide a non-empty value.")
}

private fun invalidQuery(field: String, message: String): Nothing = throw BadRequestException(
    code = "invalid_parameter",
    message = "Query parameter '$field' is invalid. $message",
)

private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
