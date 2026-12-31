package app.illuc.backend

import io.swagger.v3.parser.OpenAPIV3Parser
import io.swagger.v3.parser.core.models.ParseOptions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class OpenApiContractTest {
    @Test
    fun `openapi yaml parses cleanly and declares all implemented API routes`() {
        val specPath = Path.of("openapi.yaml").toAbsolutePath().normalize()
        assertTrue(Files.isRegularFile(specPath), "Expected openapi.yaml at $specPath")

        val options = ParseOptions().apply {
            isResolve = true
        }
        val parsed = OpenAPIV3Parser().readLocation(specPath.toUri().toString(), null, options)
        assertTrue(parsed.messages.isNullOrEmpty(), "OpenAPI parser reported errors: ${parsed.messages}")
        val api = parsed.openAPI
        assertNotNull(api, "Parsed OpenAPI model must not be null")
        assertEquals("3.0.3", api.openapi)

        val expectedOperations = mapOf(
            "/health" to setOf("GET"),
            "/api/v1/info" to setOf("GET"),
            "/api/v1/updates" to setOf("GET"),
            "/api/v1/auth/setup" to setOf("POST"),
            "/api/v1/auth/login" to setOf("POST"),
            "/api/v1/auth/session" to setOf("GET"),
            "/api/v1/auth/sessions" to setOf("GET"),
            "/api/v1/auth/logout" to setOf("POST"),
            "/api/v1/auth/sessions/{sessionId}" to setOf("DELETE"),
            "/api/v1/invitations/{token}" to setOf("GET"),
            "/api/v1/invitations/{token}/accept" to setOf("POST"),
            "/api/v1/account" to setOf("PATCH"),
            "/api/v1/account/password" to setOf("POST"),
            "/api/v1/users" to setOf("GET"),
            "/api/v1/admin/users" to setOf("GET", "POST"),
            "/api/v1/admin/users/{userId}" to setOf("PATCH"),
            "/api/v1/admin/users/{userId}/reset-password" to setOf("POST"),
            "/api/v1/admin/invitations" to setOf("GET", "POST"),
            "/api/v1/admin/invitations/{invitationId}" to setOf("DELETE"),
            "/api/v1/snapshot" to setOf("GET"),
            "/api/v1/trips" to setOf("GET", "POST"),
            "/api/v1/trips/{tripId}" to setOf("GET", "PATCH", "DELETE"),
            "/api/v1/trips/{tripId}/members" to setOf("GET"),
            "/api/v1/trips/{tripId}/members/{userId}" to setOf("PATCH", "DELETE"),
            "/api/v1/trips/{tripId}/invitations" to setOf("GET", "POST"),
            "/api/v1/trips/{tripId}/invitations/{invitationId}" to setOf("DELETE"),
            "/api/v1/trip-invitations/{token}" to setOf("GET"),
            "/api/v1/trip-invitations/{token}/accept" to setOf("POST"),
            "/api/v1/trips/{tripId}/transfer-ownership" to setOf("POST"),
            "/api/v1/trips/{tripId}/leave" to setOf("POST"),
            "/api/v1/trips/{tripId}/snapshot" to setOf("GET"),
            "/api/v1/trips/{tripId}/planner/preview" to setOf("POST"),
            "/api/v1/trips/{tripId}/planner/apply" to setOf("POST"),
            "/api/v1/trips/{tripId}/explore" to setOf("GET"),
            "/api/v1/trips/{tripId}/explore/dismissal" to setOf("PUT"),
            "/api/v1/trips/{tripId}/weather" to setOf("GET"),
            "/api/v1/trips/{tripId}/stops" to setOf("POST"),
            "/api/v1/trips/{tripId}/stops/reorder" to setOf("POST"),
            "/api/v1/trips/{tripId}/stops/{stopId}" to setOf("PATCH", "DELETE"),
            "/api/v1/trips/{tripId}/stops/{stopId}/move" to setOf("POST"),
            "/api/v1/trips/{tripId}/days/{date}" to setOf("PUT"),
            "/api/v1/trips/{tripId}/days/{date}/origin" to setOf("PUT"),
            "/api/v1/trips/{tripId}/stays" to setOf("POST"),
            "/api/v1/trips/{tripId}/stays/{stayId}" to setOf("PUT", "DELETE"),
            "/api/v1/trips/{tripId}/transports" to setOf("POST"),
            "/api/v1/trips/{tripId}/transports/{transportId}" to setOf("PUT", "DELETE"),
            "/api/v1/trips/{tripId}/travel-legs" to setOf("PUT", "DELETE"),
            "/api/v1/trips/{tripId}/collections" to setOf("POST"),
            "/api/v1/trips/{tripId}/collections/{collectionId}" to setOf("PUT", "DELETE"),
            "/api/v1/trips/{tripId}/bookings" to setOf("POST"),
            "/api/v1/trips/{tripId}/bookings/{bookingId}" to setOf("PUT", "DELETE"),
            "/api/v1/trips/{tripId}/tickets" to setOf("GET", "POST"),
            "/api/v1/trips/{tripId}/bookings/{bookingId}/tickets" to setOf("POST"),
            "/api/v1/trips/{tripId}/bookings/{bookingId}/tickets/unavailable" to setOf("DELETE"),
            "/api/v1/trips/{tripId}/tickets/{ticketId}" to setOf("PUT", "DELETE"),
            "/api/v1/trips/{tripId}/tickets/{ticketId}/file" to setOf("GET"),
            "/api/v1/maps/config" to setOf("GET"),
            "/api/v1/maps/geocode" to setOf("GET"),
            "/api/v1/maps/autocomplete" to setOf("GET"),
            "/api/v1/maps/reverse" to setOf("GET"),
            "/api/v1/maps/places" to setOf("GET"),
            "/api/v1/maps/places/detail" to setOf("GET"),
            "/api/v1/maps/landmarks" to setOf("GET"),
            "/api/v1/maps/transit" to setOf("POST"),
            "/api/v1/routes" to setOf("POST"),
            "/api/v1/trips/{tripId}/saved-places" to setOf("GET", "POST"),
            "/api/v1/trips/{tripId}/saved-places/{placeId}" to setOf("GET", "PUT", "DELETE"),
            "/api/v1/trips/{tripId}/saved-places/{placeId}/add-to-itinerary" to setOf("POST"),
            "/api/v1/trips/{tripId}/saved-routes" to setOf("GET", "POST"),
            "/api/v1/trips/{tripId}/saved-routes/{routeId}" to setOf("GET", "DELETE"),
        )

        assertEquals(expectedOperations.keys, api.paths.keys)
        expectedOperations.forEach { (path, expectedMethods) ->
            val item = api.paths[path]!!
            val actualMethods = item.readOperationsMap().keys.map { it.name }.toSet()
            assertEquals(expectedMethods, actualMethods, "Methods mismatch for $path")
            if (item.readOperations().any { "Maps" in it.tags.orEmpty() }) {
                assertTrue(item.readOperations().all { operation -> operation.security.any { it.containsKey("bearerAuth") } })
            }
        }

        // Public routes must not require bearer auth; authenticated, account, admin, and trip routes must require bearerAuth.
        assertTrue(api.paths["/health"]!!.get.security.isNullOrEmpty())
        assertTrue(api.paths["/api/v1/info"]!!.get.security.isNullOrEmpty())
        assertTrue(api.paths["/api/v1/auth/setup"]!!.post.security.isNullOrEmpty())
        assertTrue(api.paths["/api/v1/auth/login"]!!.post.security.isNullOrEmpty())
        assertTrue(api.paths["/api/v1/invitations/{token}"]!!.get.security.isNullOrEmpty())
        assertTrue(api.paths["/api/v1/invitations/{token}/accept"]!!.post.security.isNullOrEmpty())
        assertTrue(api.paths["/api/v1/updates"]!!.get.security.any { it.containsKey("bearerAuth") })
        assertTrue(api.paths["/api/v1/account"]!!.patch.security.any { it.containsKey("bearerAuth") })
        assertTrue(api.paths["/api/v1/users"]!!.get.security.any { it.containsKey("bearerAuth") })
        assertTrue(api.paths["/api/v1/admin/users"]!!.get.security.any { it.containsKey("bearerAuth") })
        assertTrue(api.paths["/api/v1/admin/invitations"]!!.post.security.any { it.containsKey("bearerAuth") })
        assertTrue(api.paths["/api/v1/trips"]!!.get.security.any { it.containsKey("bearerAuth") })
        assertTrue(api.paths["/api/v1/trips/{tripId}/members"]!!.get.security.any { it.containsKey("bearerAuth") })
        assertTrue(api.paths["/api/v1/trips/{tripId}/invitations"]!!.get.security.any { it.containsKey("bearerAuth") })
        assertTrue(api.paths["/api/v1/trips/{tripId}/invitations"]!!.post.security.any { it.containsKey("bearerAuth") })
        assertTrue(api.paths["/api/v1/trips/{tripId}/invitations/{invitationId}"]!!.delete.security.any { it.containsKey("bearerAuth") })
        assertTrue(api.paths["/api/v1/trip-invitations/{token}"]!!.get.security.any { it.containsKey("bearerAuth") })
        assertTrue(api.paths["/api/v1/trip-invitations/{token}/accept"]!!.post.security.any { it.containsKey("bearerAuth") })
        assertTrue(api.paths["/api/v1/trips/{tripId}/tickets"]!!.post.security.any { it.containsKey("bearerAuth") })
        assertTrue(api.paths["/api/v1/trips/{tripId}/bookings/{bookingId}/tickets/unavailable"]!!.delete.security.any { it.containsKey("bearerAuth") })
        assertTrue(api.paths["/api/v1/snapshot"]!!.get.security.any { it.containsKey("bearerAuth") })
        val explore = api.paths["/api/v1/trips/{tripId}/explore"]!!.get
        val dismissal = api.paths["/api/v1/trips/{tripId}/explore/dismissal"]!!.put
        assertTrue(explore.security.any { it.containsKey("bearerAuth") })
        assertTrue(dismissal.security.any { it.containsKey("bearerAuth") })
        assertTrue(dismissal.responses.containsKey("204"))
        assertEquals(setOf("key", "dismissed"), api.components.schemas["ExploreDismissal"]!!.required.toSet())
        assertEquals(setOf("results", "partial"), api.components.schemas["ExploreResponse"]!!.required.toSet())
        assertTrue(api.paths["/api/v1/trips/{tripId}/weather"]!!.get.security.any { it.containsKey("bearerAuth") })

        val mapCapabilities = api.components.schemas["MapCapabilities"]
        assertNotNull(mapCapabilities, "Expected MapCapabilities schema")
        assertTrue(mapCapabilities!!.properties.containsKey("weather"))
        assertFalse("weather" in mapCapabilities.required.orEmpty())
        assertNotNull(api.components.schemas["TripWeatherResponse"])
        assertNotNull(api.components.schemas["DayWeather"])
        assertNotNull(api.components.schemas["WeatherHourlyPoint"])
        assertNotNull(api.components.schemas["WeatherKind"])

        val updateSchema = api.components.schemas["UpdateStatus"]
        assertNotNull(updateSchema, "Expected explicit UpdateStatus schema")
        assertEquals(
            setOf("installedVersion", "status", "channel", "pinned"),
            updateSchema!!.required.toSet(),
        )
        assertEquals(
            setOf("installedVersion", "latestVersion", "status", "channel", "pinned", "releaseUrl", "checkedAt"),
            updateSchema.properties.keys,
        )
        assertEquals(
            listOf("available", "current", "disabled", "unavailable", "checking"),
            updateSchema.properties["status"]!!.enum,
        )
        assertEquals(true, updateSchema.properties["latestVersion"]!!.nullable)
        assertEquals(true, updateSchema.properties["releaseUrl"]!!.nullable)
        assertEquals(true, updateSchema.properties["checkedAt"]!!.nullable)
    }
}
