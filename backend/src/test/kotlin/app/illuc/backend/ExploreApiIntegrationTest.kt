package app.illuc.backend

import app.illuc.backend.auth.TripCollaboratorRole
import app.illuc.backend.config.AppConfig
import app.illuc.backend.explore.ExploreDismissal
import app.illuc.backend.explore.ExploreResponse
import app.illuc.backend.explore.ExploreSection
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.maps.LocationMetadata
import app.illuc.backend.maps.MapConfig
import app.illuc.backend.maps.SavedPlaceMutation
import app.illuc.backend.maps.WriteSavedPlaceRequest
import app.illuc.backend.trips.CreateTripInvitationRequest
import app.illuc.backend.trips.CreateTripRequest
import app.illuc.backend.trips.CreatedTripInvitationResponse
import app.illuc.backend.trips.StopMutationResponse
import app.illuc.backend.trips.TripSnapshot
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class ExploreApiIntegrationTest : ApiIntegrationFixture() {
    @Test
    fun `known restaurant suggestions include a sourced local food tip`() = withIllucApp(noProvidersConfig()) { client ->
        val auth = "Bearer ${login(client).token}"
        val trip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, auth)
            contentType(ContentType.Application.Json)
            setBody(
                CreateTripRequest(
                    title = "Lisbon food",
                    destination = Location("Belém", latitude = 38.697, longitude = -9.203),
                ),
            )
        }.body<TripSnapshot>()
        val base = "/api/v1/trips/${trip.trip.id}"
        client.post("$base/saved-places") {
            header(HttpHeaders.Authorization, auth)
            contentType(ContentType.Application.Json)
            setBody(
                WriteSavedPlaceRequest(
                    expectedRevision = 1,
                    location = Location(
                        name = "Pastéis de Belém",
                        latitude = 38.697,
                        longitude = -9.203,
                        metadata = LocationMetadata(category = "catering.restaurant", source = "fixture", sourceId = "food:42"),
                    ),
                ),
            )
        }

        val result = client.get("$base/explore") { header(HttpHeaders.Authorization, auth) }
            .body<ExploreResponse>().results.single()
        assertEquals(ExploreSection.SAVED, result.section)
        assertTrue(result.foodTip?.contains("custard tart") == true)
        assertTrue(result.location.metadata?.attribution?.any { it.startsWith("Local food tip source: https://") } == true)
        assertTrue(result.indoor)
    }

    @Test
    fun `saved explore state is private to members and purged when access is removed`() = withIllucApp(noProvidersConfig()) { client ->
        val ownerToken = login(client).token
        val ownerAuth = "Bearer $ownerToken"
        val viewerInfo = createUser(client, ownerToken, "explore-viewer")
        val viewerToken = login(client, username = "explore-viewer", password = "user-pass-1234").token

        val trip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, ownerAuth)
            contentType(ContentType.Application.Json)
            setBody(
                CreateTripRequest(
                    title = "Lisbon",
                    startDate = "2026-07-01",
                    endDate = "2026-07-14",
                    homeTimeZone = "Europe/Lisbon",
                    destination = Location("Lisbon", latitude = 38.7223, longitude = -9.1393),
                ),
            )
        }.body<TripSnapshot>()
        val tripId = trip.trip.id
        val base = "/api/v1/trips/$tripId"
        val saved = client.post("$base/saved-places") {
            header(HttpHeaders.Authorization, ownerAuth)
            contentType(ContentType.Application.Json)
            setBody(WriteSavedPlaceRequest(1, Location("Garden of Lisbon", latitude = 38.72, longitude = -9.14)))
        }.body<SavedPlaceMutation>().savedPlace

        val unauthenticated = client.get("$base/explore")
        assertEquals(HttpStatusCode.Unauthorized, unauthenticated.status)

        val initial = client.get("$base/explore?date=2026-07-04&rainy=true") {
            header(HttpHeaders.Authorization, ownerAuth)
        }
        assertEquals(HttpStatusCode.OK, initial.status)
        assertEquals("private, no-store", initial.headers[HttpHeaders.CacheControl])
        val initialExplore = initial.body<ExploreResponse>()
        assertTrue(initialExplore.partial)
        assertEquals(1, initialExplore.results.size)
        val suggestion = initialExplore.results.single()
        assertEquals(ExploreSection.SAVED, suggestion.section)
        assertEquals(saved.id, suggestion.savedPlaceId)
        assertEquals("Garden of Lisbon", suggestion.location.name)
        assertTrue(suggestion.key.matches(Regex("^[A-Za-z0-9_-]{43}$")))
        val revisionBeforeDismissal = client.get("$base") { header(HttpHeaders.Authorization, ownerAuth) }
            .body<TripSnapshot>().trip.revision

        val ownerDismissal = client.put("$base/explore/dismissal") {
            header(HttpHeaders.Authorization, ownerAuth)
            contentType(ContentType.Application.Json)
            setBody(ExploreDismissal(suggestion.key, dismissed = true))
        }
        assertEquals(HttpStatusCode.NoContent, ownerDismissal.status)
        assertEquals(
            true,
            client.get("$base/explore") { header(HttpHeaders.Authorization, ownerAuth) }
                .body<ExploreResponse>().results.single().dismissed,
        )
        assertEquals(
            revisionBeforeDismissal,
            client.get(base) { header(HttpHeaders.Authorization, ownerAuth) }.body<TripSnapshot>().trip.revision,
        )

        val invite = client.post("$base/invitations") {
            header(HttpHeaders.Authorization, ownerAuth)
            contentType(ContentType.Application.Json)
            setBody(CreateTripInvitationRequest(role = TripCollaboratorRole.VIEWER))
        }.body<CreatedTripInvitationResponse>()
        assertEquals(
            HttpStatusCode.OK,
            client.post("/api/v1/trip-invitations/${invite.token}/accept") {
                header(HttpHeaders.Authorization, "Bearer $viewerToken")
            }.status,
        )

        val viewerInitial = client.get("$base/explore") { header(HttpHeaders.Authorization, "Bearer $viewerToken") }
            .body<ExploreResponse>().results.single()
        assertFalse(viewerInitial.dismissed)
        assertEquals(
            HttpStatusCode.NoContent,
            client.put("$base/explore/dismissal") {
                header(HttpHeaders.Authorization, "Bearer $viewerToken")
                contentType(ContentType.Application.Json)
                setBody(ExploreDismissal(suggestion.key, dismissed = true))
            }.status,
        )
        assertTrue(
            client.get("$base/explore") { header(HttpHeaders.Authorization, "Bearer $viewerToken") }
                .body<ExploreResponse>().results.single().dismissed,
        )
        assertEquals(
            HttpStatusCode.NoContent,
            client.put("$base/explore/dismissal") {
                header(HttpHeaders.Authorization, "Bearer $viewerToken")
                contentType(ContentType.Application.Json)
                setBody(ExploreDismissal(suggestion.key, dismissed = false))
            }.status,
        )
        assertFalse(
            client.get("$base/explore") { header(HttpHeaders.Authorization, "Bearer $viewerToken") }
                .body<ExploreResponse>().results.single().dismissed,
        )
        assertTrue(
            client.get("$base/explore") { header(HttpHeaders.Authorization, ownerAuth) }
                .body<ExploreResponse>().results.single().dismissed,
        )

        assertEquals(2, dismissalCount(tripId))
        assertEquals(
            HttpStatusCode.NoContent,
            client.delete("$base/members/${viewerInfo.id}") { header(HttpHeaders.Authorization, ownerAuth) }.status,
        )
        assertEquals(1, dismissalCount(tripId))
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("$base/explore") { header(HttpHeaders.Authorization, "Bearer $viewerToken") }.status,
        )

        val revision = client.get(base) { header(HttpHeaders.Authorization, ownerAuth) }.body<TripSnapshot>().trip.revision
        assertEquals(
            HttpStatusCode.NoContent,
            client.delete("$base?expectedRevision=$revision") { header(HttpHeaders.Authorization, ownerAuth) }.status,
        )
        assertEquals(0, dismissalCount(tripId))
    }

    @Test
    fun `explore rejects malformed dates and invalid visit anchors`() = withIllucApp(noProvidersConfig()) { client ->
        val auth = "Bearer ${login(client).token}"
        val trip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, auth)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Dated", startDate = "2026-08-01", endDate = "2026-08-10"))
        }.body<TripSnapshot>()
        val base = "/api/v1/trips/${trip.trip.id}/explore"
        val firstStop = client.post("/api/v1/trips/${trip.trip.id}/stops") {
            header(HttpHeaders.Authorization, auth)
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 1,
                    dayDate = "2026-08-03",
                    category = StopCategory.ACTIVITY,
                    title = "First visit",
                    location = Location("First visit", latitude = 38.70, longitude = -9.10),
                ),
            )
        }.body<StopMutationResponse>().stop
        val secondStop = client.post("/api/v1/trips/${trip.trip.id}/stops") {
            header(HttpHeaders.Authorization, auth)
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 2,
                    dayDate = "2026-08-03",
                    category = StopCategory.ACTIVITY,
                    title = "Second visit",
                    location = Location("Second visit", latitude = 38.72, longitude = -9.12),
                ),
            )
        }.body<StopMutationResponse>().stop

        for (path in listOf(
            "$base?date=2026-02-30",
            "$base?date=2026-08-11",
            "$base?afterStopId=not-a-uuid",
            "$base?date=2026-08-04&afterStopId=${firstStop.id}",
            "$base?afterStopId=${secondStop.id}&beforeStopId=${firstStop.id}",
        )) {
            assertEquals(HttpStatusCode.BadRequest, client.get(path) { header(HttpHeaders.Authorization, auth) }.status, path)
        }
        val validGap = client.get("$base?afterStopId=${firstStop.id}&beforeStopId=${secondStop.id}") {
            header(HttpHeaders.Authorization, auth)
        }
        assertEquals(HttpStatusCode.OK, validGap.status)
        val unknownAnchor = client.get("$base?afterStopId=${UUID.randomUUID()}") {
            header(HttpHeaders.Authorization, auth)
        }
        assertEquals(HttpStatusCode.NotFound, unknownAnchor.status)
    }

    private fun noProvidersConfig(): AppConfig = config.copy(
        maps = MapConfig.fromEnv(
            mapOf(
                "ILLUC_MAP_STYLE_MODE" to "disabled",
                "ILLUC_MAP_GEOCODER" to "disabled",
                "ILLUC_MAP_PLACES" to "disabled",
                "ILLUC_MAP_ROUTER" to "disabled",
                "ILLUC_MAP_TRANSIT" to "disabled",
                "ILLUC_MAP_ENRICHMENT" to "disabled",
            ),
        ),
    )

    private fun dismissalCount(tripId: String): Int = database.withConnection { conn ->
        conn.prepareStatement("SELECT COUNT(*) FROM trip_explore_dismissals WHERE trip_id = ?").use { stmt ->
            stmt.setObject(1, UUID.fromString(tripId))
            stmt.executeQuery().use { rs ->
                check(rs.next())
                rs.getInt(1)
            }
        }
    }
}
