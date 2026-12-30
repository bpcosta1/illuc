package app.illuc.backend.weather

import app.illuc.backend.auth.currentSession
import app.illuc.backend.http.Validation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route

internal fun Route.weatherRoutes(weather: WeatherService) {
    route("/trips/{tripId}/weather") {
        get {
            call.response.header(HttpHeaders.CacheControl, "private, no-store")
            val tripId = Validation.parseUuidPathParam(call, "tripId")
            val session = call.currentSession()
            call.respond(
                HttpStatusCode.OK,
                weather.getTripWeather(
                    tripId = tripId,
                    userId = session.userId,
                    sessionId = session.id,
                ),
            )
        }
    }
}
