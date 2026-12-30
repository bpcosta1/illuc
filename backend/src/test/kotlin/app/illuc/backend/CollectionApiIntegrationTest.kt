package app.illuc.backend

import app.illuc.backend.auth.TripCollaboratorRole
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.maps.AddSavedPlaceToItineraryRequest
import app.illuc.backend.maps.LocationMetadata
import app.illuc.backend.maps.SavedPlaceMutation
import app.illuc.backend.maps.WriteSavedPlaceRequest
import app.illuc.backend.trips.CreateTripInvitationRequest
import app.illuc.backend.trips.CreateTripRequest
import app.illuc.backend.trips.CreatedTripInvitationResponse
import app.illuc.backend.trips.StopMutationResponse
import app.illuc.backend.trips.TripSnapshot
import app.illuc.backend.trips.WriteCollectionRequest
import io.ktor.client.call.body
import io.ktor.client.request.delete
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CollectionApiIntegrationTest : ApiIntegrationFixture() {
    @Test
    fun `collections, saved-place links, copyNotes, venue replacement, and unsave follow planning rules`() = withIllucApp { client ->
        val admin = setupAdmin(client, username = "ana")
        createUser(client, admin.token, username = "viewer", password = "viewer-pass-123")
        val viewer = login(client, username = "viewer", password = "viewer-pass-123")
        val bearer = "Bearer ${admin.token}"
        val viewerBearer = "Bearer ${viewer.token}"

        val porto = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Porto"))
        }.body<TripSnapshot>()
        val otherTrip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Lisbon"))
        }.body<TripSnapshot>()
        val base = "/api/v1/trips/${porto.trip.id}"

        val viewerLink = client.post("$base/invitations") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripInvitationRequest(role = TripCollaboratorRole.VIEWER))
        }.body<CreatedTripInvitationResponse>()
        client.post("/api/v1/trip-invitations/${viewerLink.token}/accept") {
            header(HttpHeaders.Authorization, viewerBearer)
        }

        val cafeLoc = Location(
            name = "Fabrica da Nata",
            address = "Rua de Santa Catarina, Porto",
            latitude = 41.1486,
            longitude = -8.6063,
            metadata = LocationMetadata(category = "food", source = "osm", sourceId = "osm:node:5001"),
        )
        val museumLoc = Location(
            name = "Palacio da Bolsa",
            address = "Rua de Ferreira Borges, Porto",
            latitude = 41.1414,
            longitude = -8.6156,
            metadata = LocationMetadata(category = "sights", source = "osm", sourceId = "osm:node:5002"),
        )

        val cafe = client.post("$base/saved-places") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteSavedPlaceRequest(expectedRevision = 2, location = cafeLoc, notes = "Try the custard tart."))
        }.body<SavedPlaceMutation>().savedPlace

        val museum = client.post("$base/saved-places") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteSavedPlaceRequest(expectedRevision = 3, location = museumLoc, notes = "Book guided tour"))
        }.body<SavedPlaceMutation>().savedPlace

        val otherPlace = client.post("/api/v1/trips/${otherTrip.trip.id}/saved-places") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteSavedPlaceRequest(expectedRevision = 1, location = Location("Other", latitude = 38.7, longitude = -9.1)))
        }.body<SavedPlaceMutation>().savedPlace

        // Viewer cannot create collections (403); cross-trip placeId rejected (400).
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("$base/collections") {
                header(HttpHeaders.Authorization, viewerBearer)
                contentType(ContentType.Application.Json)
                setBody(WriteCollectionRequest(expectedRevision = 4, name = "Viewer list", placeIds = listOf(cafe.id)))
            }.status,
        )
        assertEquals(
            HttpStatusCode.BadRequest,
            client.post("$base/collections") {
                header(HttpHeaders.Authorization, bearer)
                contentType(ContentType.Application.Json)
                setBody(WriteCollectionRequest(expectedRevision = 4, name = "Bad", placeIds = listOf(otherPlace.id)))
            }.status,
        )

        // Create two collections sharing the same cafe (many-to-many).
        val afterCol1 = client.post("$base/collections") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteCollectionRequest(expectedRevision = 4, name = "Breakfast", placeIds = listOf(cafe.id)))
        }.body<TripSnapshot>()
        val breakfastId = afterCol1.collections.single().id

        val afterCol2 = client.post("$base/collections") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteCollectionRequest(expectedRevision = 5, name = "Rainy day", placeIds = listOf(cafe.id, museum.id)))
        }.body<TripSnapshot>()
        val rainyDayId = afterCol2.collections.first { it.name == "Rainy day" }.id
        assertEquals(listOf(cafe.id, museum.id), afterCol2.collections.first { it.id == rainyDayId }.placeIds)

        // Add cafe to Tuesday with default copyNotes=false: linked, no note copied.
        val tuesdayVisit1 = client.post("$base/saved-places/${cafe.id}/add-to-itinerary") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(AddSavedPlaceToItineraryRequest(expectedRevision = 6, dayDate = "2026-06-02", category = StopCategory.FOOD))
        }.body<StopMutationResponse>().stop
        assertEquals(cafe.id, tuesdayVisit1.savedPlaceId)
        assertNull(tuesdayVisit1.notes)

        // Add cafe a second time on the SAME day with copyNotes=true: linked and copies saved note on request.
        val tuesdayVisit2 = client.post("$base/saved-places/${cafe.id}/add-to-itinerary") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(AddSavedPlaceToItineraryRequest(expectedRevision = 7, dayDate = "2026-06-02", category = StopCategory.FOOD, copyNotes = true))
        }.body<StopMutationResponse>().stop
        assertEquals(cafe.id, tuesdayVisit2.savedPlaceId)
        assertEquals("Try the custard tart.", tuesdayVisit2.notes)

        // Add Friday visit via POST /stops with explicit savedPlaceId; reject cross-trip savedPlaceId.
        assertEquals(
            HttpStatusCode.BadRequest,
            client.post("$base/stops") {
                header(HttpHeaders.Authorization, bearer)
                contentType(ContentType.Application.Json)
                setBody(CreateStopRequest(expectedRevision = 8, dayDate = "2026-06-05", title = "Wrong", savedPlaceId = otherPlace.id))
            }.status,
        )
        val fridayVisit = client.post("$base/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 8,
                    dayDate = "2026-06-05",
                    category = StopCategory.FOOD,
                    title = "Morning pastel de nata",
                    location = cafeLoc,
                    savedPlaceId = cafe.id,
                ),
            )
        }.body<StopMutationResponse>().stop
        assertEquals(cafe.id, fridayVisit.savedPlaceId)

        // Rename Tuesday visit and add visit-only note -> keeps savedPlaceId and leaves savedPlace.notes untouched.
        val renamedVisit = client.patch("$base/stops/${tuesdayVisit1.id}") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":9,"title":"Breakfast with Joao","notes":"Meet Joao at 09:00"}""")
        }.body<StopMutationResponse>()
        assertEquals(cafe.id, renamedVisit.stop.savedPlaceId)
        assertEquals("Meet Joao at 09:00", renamedVisit.stop.notes)
        assertEquals("Try the custard tart.", renamedVisit.snapshot.savedPlaces.first { it.id == cafe.id }.notes)

        // Replace venue on tuesdayVisit2 without savedPlaceId -> clears savedPlaceId automatically.
        val replacedVenue = client.patch("$base/stops/${tuesdayVisit2.id}") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":10,"location":${AppJson.encodeToString(museumLoc)}}""")
        }.body<StopMutationResponse>()
        assertNull(replacedVenue.stop.savedPlaceId)

        // Explicitly link tuesdayVisit2 to museum, then explicitly clear via null.
        val relinked = client.patch("$base/stops/${tuesdayVisit2.id}") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":11,"savedPlaceId":"${museum.id}"}""")
        }.body<StopMutationResponse>()
        assertEquals(museum.id, relinked.stop.savedPlaceId)

        // Remove cafe from Breakfast collection via PUT -> Rainy day and visits remain intact.
        val updatedBreakfast = client.put("$base/collections/$breakfastId") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteCollectionRequest(expectedRevision = 12, name = "Breakfast", placeIds = emptyList()))
        }.body<TripSnapshot>()
        assertTrue(updatedBreakfast.collections.first { it.id == breakfastId }.placeIds.isEmpty())
        assertEquals(listOf(cafe.id, museum.id), updatedBreakfast.collections.first { it.id == rainyDayId }.placeIds)

        // Delete Breakfast collection -> saved places survive.
        val afterDelCol = client.delete("$base/collections/$breakfastId?expectedRevision=13") {
            header(HttpHeaders.Authorization, bearer)
        }.body<TripSnapshot>()
        assertEquals(listOf(rainyDayId), afterDelCol.collections.map { it.id })
        assertEquals(2, afterDelCol.savedPlaces.size)

        // Unsave cafe -> detaches savedPlaceId on all visits and removes cafe from Rainy day, keeping visits intact.
        val afterUnsave = client.delete("$base/saved-places/${cafe.id}?expectedRevision=14") {
            header(HttpHeaders.Authorization, bearer)
        }.body<TripSnapshot>()
        assertEquals(listOf(museum.id), afterUnsave.savedPlaces.map { it.id })
        assertEquals(listOf(museum.id), afterUnsave.collections.single().placeIds)
        val remainingStops = afterUnsave.days.flatMap { it.stops }.associateBy { it.id }
        assertNull(remainingStops.getValue(tuesdayVisit1.id).savedPlaceId)
        assertEquals("Meet Joao at 09:00", remainingStops.getValue(tuesdayVisit1.id).notes)
        assertEquals(cafeLoc, remainingStops.getValue(tuesdayVisit1.id).location)
        assertNull(remainingStops.getValue(fridayVisit.id).savedPlaceId)
        assertEquals(museum.id, remainingStops.getValue(tuesdayVisit2.id).savedPlaceId)
    }
}
