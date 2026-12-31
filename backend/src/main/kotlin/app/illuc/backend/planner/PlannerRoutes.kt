package app.illuc.backend.planner

import app.illuc.backend.auth.currentSession
import app.illuc.backend.http.Validation
import io.ktor.http.HttpHeaders
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route

internal fun Route.plannerRoutes(planner: PlannerService) {
    route("/trips/{tripId}/planner") {
        post("/preview") {
            val session = call.currentSession()
            val trip = Validation.parseUuidPathParam(call, "tripId")
            call.response.header(HttpHeaders.CacheControl, "private, no-store")
            call.respond(planner.preview(trip, session.userId, session.id, call.receive<PlannerRequest>()))
        }
        post("/apply") {
            val trip = Validation.parseUuidPathParam(call, "tripId")
            call.response.header(HttpHeaders.CacheControl, "private, no-store")
            call.respond(planner.apply(trip, call.currentSession().userId, call.receive<ApplyPlannerRequest>()))
        }
    }
}
