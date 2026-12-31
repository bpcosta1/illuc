package app.illuc.backend

import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.PlannerProgress
import app.illuc.backend.itinerary.TravelLegMode
import app.illuc.backend.itinerary.WriteTravelLegPreferenceRequest
import app.illuc.backend.planner.ApplyPlannerRequest
import app.illuc.backend.planner.PlannerPreview
import app.illuc.backend.planner.PlannerRequest
import app.illuc.backend.trips.CreateTripRequest
import app.illuc.backend.trips.StopMutationResponse
import app.illuc.backend.trips.TripSnapshot
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.UUID

class PlannerApiIntegrationTest : ApiIntegrationFixture() {
    @Test
    fun `preview is read only and only the reviewed revision can be applied`() = withIllucApp { client ->
        val token = login(client).token
        val owner = "Bearer $token"
        val date = "2027-05-14"
        val trip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, owner)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest("Porto", startDate = date, endDate = date, homeTimeZone = "Europe/Lisbon"))
        }.body<TripSnapshot>()
        val base = "/api/v1/trips/${trip.trip.id}"
        suspend fun visit(revision: Long, time: String, end: String) = client.post("$base/stops") {
            header(HttpHeaders.Authorization, owner)
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    revision,
                    date,
                    title = "Visit $revision",
                    start = LocalMoment(date, time, "Europe/Lisbon"),
                    end = LocalMoment(date, end, "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>().stop.id
        val first = visit(1, "10:00", "10:30")
        val second = visit(2, "11:00", "11:30")
        client.put("$base/travel-legs") {
            header(HttpHeaders.Authorization, owner)
            contentType(ContentType.Application.Json)
            setBody(WriteTravelLegPreferenceRequest(3, "stop:$first", "stop:$second", TravelLegMode.TRANSIT, 15))
        }.body<TripSnapshot>()
        suspend fun load() = client.get(base) { header(HttpHeaders.Authorization, owner) }.body<TripSnapshot>()
        suspend fun preview(request: PlannerRequest) = client.post("$base/planner/preview") {
            header(HttpHeaders.Authorization, owner)
            contentType(ContentType.Application.Json)
            setBody(request)
        }.body<PlannerPreview>()
        suspend fun apply(id: String, auth: String = owner, revision: Long = 4) = client.post("$base/planner/apply") {
            header(HttpHeaders.Authorization, auth)
            contentType(ContentType.Application.Json)
            setBody(ApplyPlannerRequest(revision, id))
        }

        val request = PlannerRequest(4, date, listOf(second), stopId = first, progress = PlannerProgress.DELAYED, departureTime = "11:00")
        assertEquals(HttpStatusCode.Unauthorized, client.post("$base/planner/preview").status)
        val option = preview(request).options.first()
        assertEquals("11:15", option.rows.last().startTime)
        assertEquals(4L, load().trip.revision)
        createUser(client, token, "planner-outsider")
        val outsider = login(client, username = "planner-outsider", password = "user-pass-1234")
        assertEquals(HttpStatusCode.NotFound, apply(option.id, "Bearer ${outsider.token}").status)
        assertEquals(HttpStatusCode.NotFound, apply(UUID.randomUUID().toString()).status)
        val updated = apply(option.id).body<TripSnapshot>()
        assertEquals(5L, updated.trip.revision)
        val stops = load().days.single().stops
        assertEquals(PlannerProgress.DELAYED, stops.first().progress)
        assertEquals("11:00", stops.first().departureTime)
        assertEquals("11:15", stops.last().start?.time)
        assertEquals("11:45", stops.last().end?.time)
        assertEquals(HttpStatusCode.Conflict, apply(option.id).status)
        assertEquals(HttpStatusCode.NotFound, apply(option.id, revision = 5).status)
        val reset = preview(PlannerRequest(5, date, stopId = first, progress = PlannerProgress.PLANNED)).options.single()
        val restored = apply(reset.id, revision = 5).body<TripSnapshot>().days.single().stops.first()
        assertNull(restored.departureTime)
        assertEquals(PlannerProgress.PLANNED, restored.progress)
        val delayed = preview(request.copy(expectedRevision = 6)).options.last()
        apply(delayed.id, revision = 6).body<TripSnapshot>()
        suspend fun edit(json: String) = client.patch("$base/stops/$first") {
            header(HttpHeaders.Authorization, owner)
            contentType(ContentType.Application.Json)
            setBody(json)
        }.body<StopMutationResponse>().stop
        assertEquals("11:00", edit("""{"expectedRevision":7,"notes":"Bring camera"}""").departureTime)
        val changed = edit("""{"expectedRevision":8,"end":{"date":"$date","time":"11:10","timeZone":"Europe/Lisbon"}}""")
        assertNull(changed.departureTime)
        assertEquals(PlannerProgress.PLANNED, changed.progress)
    }
}
