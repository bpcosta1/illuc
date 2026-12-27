package app.illuc.android.ui.maps

import app.illuc.android.data.model.BasemapStyle
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.MapCapabilities
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class OfflineReadinessAndAreaPlannerTest {

    private val openFreeMapStyle = BasemapStyle("openfreemap", "https://tiles.openfreemap.org/styles/liberty")
    private val openFreeMapConfig = MapsConfig(style = openFreeMapStyle, capabilities = MapCapabilities(manualPins = true))
    private val openFreeMapUrl = "https://tiles.openfreemap.org/styles/liberty"

    private fun syntheticLisbonToNycSnapshot(extraStops: List<ItineraryStop> = emptyList()): TripSnapshot {
        val flightLisJfk = ItineraryStop(
            id = "stop-flight",
            tripId = "trip-nyc",
            dayDate = "2026-05-14",
            position = 0,
            category = StopCategory.FLIGHT,
            title = "LIS to JFK (TP 209)",
            start = LocalMoment("2026-05-14", "17:00", "Europe/Lisbon"),
            end = LocalMoment("2026-05-14", "20:05", "America/New_York"),
            location = PlaceLocation("Lisbon Airport (LIS)", latitude = 38.7742, longitude = -9.1342),
            arrivalLocation = PlaceLocation("JFK Airport", latitude = 40.6413, longitude = -73.7781),
            createdAt = "2026-05-01T10:00:00Z",
            updatedAt = "2026-05-01T10:00:00Z",
        )
        val hotel = ItineraryStop(
            id = "stop-hotel",
            tripId = "trip-nyc",
            dayDate = "2026-05-14",
            position = 1,
            category = StopCategory.LODGING,
            title = "Arlo Midtown",
            location = PlaceLocation("Arlo Midtown", latitude = 40.7555, longitude = -73.9918),
            createdAt = "2026-05-01T10:00:00Z",
            updatedAt = "2026-05-01T10:00:00Z",
        )
        val bryantPark = ItineraryStop(
            id = "stop-bryant",
            tripId = "trip-nyc",
            dayDate = "2026-05-15",
            position = 0,
            category = StopCategory.ACTIVITY,
            title = "Bryant Park",
            location = PlaceLocation("Bryant Park", latitude = 40.7536, longitude = -73.9832),
            createdAt = "2026-05-01T10:00:00Z",
            updatedAt = "2026-05-01T10:00:00Z",
        )
        val moma = ItineraryStop(
            id = "stop-moma",
            tripId = "trip-nyc",
            dayDate = "2026-05-15",
            position = 1,
            category = StopCategory.ACTIVITY,
            title = "MoMA",
            location = PlaceLocation("Museum of Modern Art", latitude = 40.7614, longitude = -73.9776),
            createdAt = "2026-05-01T10:00:00Z",
            updatedAt = "2026-05-01T10:00:00Z",
        )
        val centralPark = ItineraryStop(
            id = "stop-central",
            tripId = "trip-nyc",
            dayDate = "2026-05-16",
            position = 0,
            category = StopCategory.ACTIVITY,
            title = "Central Park",
            location = PlaceLocation("Central Park", latitude = 40.7812, longitude = -73.9665),
            createdAt = "2026-05-01T10:00:00Z",
            updatedAt = "2026-05-01T10:00:00Z",
        )
        val distantSaved = SavedPlace(
            id = "saved-montauk",
            tripId = "trip-nyc",
            location = PlaceLocation("Montauk Point", latitude = 41.0710, longitude = -71.8587),
            createdAt = "2026-05-01T10:00:00Z",
            updatedAt = "2026-05-01T10:00:00Z",
        )

        val allStops = listOf(flightLisJfk, hotel, bryantPark, moma, centralPark) + extraStops
        val days = allStops.groupBy { it.dayDate }.entries.sortedBy { it.key }.map { (date, stops) ->
            ItineraryDay(date = date, stops = stops)
        }
        return TripSnapshot(
            trip = Trip(
                id = "trip-nyc",
                title = "New York City",
                startDate = "2026-05-14",
                endDate = "2026-05-16",
                homeTimeZone = "America/New_York",
                revision = 4,
                createdAt = "2026-05-01T10:00:00Z",
                updatedAt = "2026-05-10T10:00:00Z",
                destination = PlaceLocation("Manhattan", latitude = 40.7580, longitude = -73.9855),
            ),
            days = days,
            savedPlaces = listOf(distantSaved),
            generatedAt = "2026-05-10T10:00:00Z",
            lastRefreshedAt = Instant.parse("2026-05-10T10:00:00Z"),
        )
    }

    @Test
    fun `destination scope plans compact Manhattan map and excludes LIS, JFK, and distant saved place`() {
        val snapshot = syntheticLisbonToNycSnapshot()

        // Confirm naive whole-trip bounds would fail (Lisbon to NYC spans > 60 degrees).
        val allPoints = collectTripPins(snapshot).map { it.point }
        assertNull(planOfflineTrip(allPoints))

        // Destination scope selects only the compact Manhattan cluster.
        val result = planOfflineArea(snapshot, OfflineAreaScope.DESTINATION)
        assertTrue(result is OfflineAreaPlanResult.Ready)
        val preview = (result as OfflineAreaPlanResult.Ready).preview
        assertEquals("Manhattan", preview.areaLabel)
        assertTrue(preview.plan.positionTiles in 1..OFFLINE_MAX_POSITION_TILES)
        assertTrue(preview.plan.estimatedBytes.first >= 1_000_000L)
        assertTrue(preview.plan.estimatedBytes.last <= OFFLINE_MAX_BYTES)
        assertTrue(12_000_000L in estimateOfflineBytes(21))
        assertEquals(OFFLINE_MAX_BYTES, estimateOfflineBytes(OFFLINE_MAX_POSITION_TILES).last)
        assertEquals(
            setOf("Arlo Midtown", "Bryant Park", "MoMA", "Central Park"),
            preview.includedStops.mapTo(mutableSetOf()) { it.name },
        )
        assertTrue(preview.includedSavedPlaces.isEmpty())

        val excludedByName = preview.excludedPins.associate { it.pin.name to it.reason }
        assertEquals(ExclusionReason.DISTANT_TRANSPORT, excludedByName["Lisbon Airport (LIS)"])
        assertEquals(ExclusionReason.DISTANT_TRANSPORT, excludedByName["JFK Airport"])
        assertEquals(ExclusionReason.DISTANT_SAVED_PLACE, excludedByName["Montauk Point"])
    }

    @Test
    fun `selected day and visible region scopes enforce limits and preview bounds`() {
        val snapshot = syntheticLisbonToNycSnapshot()

        val dayResult = planOfflineArea(snapshot, OfflineAreaScope.SELECTED_DAY, selectedDayDate = "2026-05-15")
        assertTrue(dayResult is OfflineAreaPlanResult.Ready)
        val dayPreview = (dayResult as OfflineAreaPlanResult.Ready).preview
        assertEquals(OfflineAreaScope.SELECTED_DAY, dayPreview.scope)
        assertTrue(dayPreview.includedStops.any { it.name == "Bryant Park" })
        assertTrue(dayPreview.includedStops.any { it.name == "MoMA" })
        assertTrue(dayPreview.excludedPins.any { it.pin.name == "Lisbon Airport (LIS)" })

        // Missing viewport returns explicit Unavailable.
        val missingViewport = planOfflineArea(snapshot, OfflineAreaScope.VISIBLE_REGION, viewport = null)
        assertTrue(missingViewport is OfflineAreaPlanResult.Unavailable)
        assertEquals(OfflineAreaUnavailableReason.NO_VIEWPORT, (missingViewport as OfflineAreaPlanResult.Unavailable).reason)

        // Overly broad viewport (e.g. entire North Atlantic) is rejected with TOO_BROAD.
        val broadViewport = MapBounds(north = 45.0, east = -50.0, south = 35.0, west = -75.0)
        val broadResult = planOfflineArea(snapshot, OfflineAreaScope.VISIBLE_REGION, viewport = broadViewport)
        assertTrue(broadResult is OfflineAreaPlanResult.Unavailable)
        assertEquals(OfflineAreaUnavailableReason.TOO_BROAD, (broadResult as OfflineAreaPlanResult.Unavailable).reason)

        // Compact Manhattan viewport succeeds.
        val manhattanViewport = MapBounds(north = 40.785, east = -73.955, south = 40.745, west = -74.005)
        val visibleResult = planOfflineArea(snapshot, OfflineAreaScope.VISIBLE_REGION, viewport = manhattanViewport)
        assertTrue(visibleResult is OfflineAreaPlanResult.Ready)
        val visiblePreview = (visibleResult as OfflineAreaPlanResult.Ready).preview
        assertEquals(4, visiblePreview.includedStops.size)
        assertTrue(visiblePreview.boundsSummary.contains("N"))
        assertTrue(visiblePreview.dimensionsSummary.contains("km"))
    }

    @Test
    fun `disabled or disallowed basemap never claims trip is saved offline`() {
        val snapshot = syntheticLisbonToNycSnapshot()
        val disabledConfig = MapsConfig(style = BasemapStyle("disabled", null), capabilities = MapCapabilities())

        val readiness = computeTripOfflineReadiness(
            snapshot = snapshot,
            tickets = emptyList(),
            storedRegions = emptyList(),
            config = disabledConfig,
            styleUrl = null,
            isOnline = true,
        )

        assertEquals(ReadinessLevel.READY, readiness.itinerary.level)
        assertEquals(ReadinessLevel.UNAVAILABLE, readiness.mapCoverage.level)
        assertTrue(readiness.mapCoverage.styleAvailability is OfflineStyleAvailability.Unavailable)
        assertEquals(
            UnavailableStyleReason.BASEMAP_DISABLED,
            (readiness.mapCoverage.styleAvailability as OfflineStyleAvailability.Unavailable).reason,
        )
        assertNotEquals("Saved offline", readiness.headerStatusLabel)
        assertNotEquals("Ready offline", readiness.headerStatusLabel)
        assertEquals("Itinerary saved", readiness.headerStatusLabel)

        // Custom style without build approval is explicitly disallowed.
        val customConfig = MapsConfig(
            style = BasemapStyle("custom", "https://tiles.example.org/style.json"),
            capabilities = MapCapabilities(),
        )
        val customAvailability = evaluateOfflineStyleAvailability(
            config = customConfig,
            styleUrl = "https://tiles.example.org/style.json",
            isOnline = true,
            customAllowedUrl = "",
        )
        assertTrue(customAvailability is OfflineStyleAvailability.Unavailable)
        assertEquals(
            UnavailableStyleReason.PROVIDER_DISALLOWED,
            (customAvailability as OfflineStyleAvailability.Unavailable).reason,
        )
    }

    @Test
    fun `readiness reports two of three passes, issuer links, coverage recheck after out-of-area visit and style change`() {
        val snapshot = syntheticLisbonToNycSnapshot()
        val manhattanPlan = (planOfflineArea(snapshot, OfflineAreaScope.DESTINATION) as OfflineAreaPlanResult.Ready).preview.plan
        val manhattanRegion = OfflineRegionRecord(
            id = "1:pack-nyc",
            tripId = "trip-nyc",
            styleUrl = openFreeMapUrl,
            bounds = manhattanPlan.bounds,
            bytes = 4_200_000L,
            scope = OfflineAreaScope.DESTINATION,
            areaLabel = "Manhattan",
        )
        val tickets = listOf(
            TicketWithOfflineState(
                ticket = Ticket("t1", "b1", "u1", "Outbound PDF", listOf("u1"), listOf("u1"), mediaType = "application/pdf", sizeBytes = 120_000),
                offlineStatus = TicketOfflineStatus.AVAILABLE_OFFLINE,
                localFilePath = "/tmp/t1.pdf",
            ),
            TicketWithOfflineState(
                ticket = Ticket("t2", "b2", "u1", "MoMA Pass", listOf("u1"), listOf("u1"), mediaType = "application/pdf", sizeBytes = 85_000),
                offlineStatus = TicketOfflineStatus.AVAILABLE_OFFLINE,
                localFilePath = "/tmp/t2.pdf",
            ),
            TicketWithOfflineState(
                ticket = Ticket("t3", "b3", "u1", "Return PDF", listOf("u1"), listOf("u1"), mediaType = "application/pdf", sizeBytes = 110_000),
                offlineStatus = TicketOfflineStatus.NOT_DOWNLOADED,
            ),
            TicketWithOfflineState(
                ticket = Ticket("t4", "b4", "u1", "Airline App Link", listOf("u1"), listOf("u1"), url = "https://airline.example/pass"),
                offlineStatus = TicketOfflineStatus.ISSUER_ONLY,
            ),
        )

        val initial = computeTripOfflineReadiness(
            snapshot = snapshot,
            tickets = tickets,
            storedRegions = listOf(manhattanRegion),
            config = openFreeMapConfig,
            styleUrl = openFreeMapUrl,
            isOnline = false,
            currentUserId = "u1",
        )

        assertEquals(ReadinessLevel.READY, initial.itinerary.level)
        assertEquals(2, initial.passes.downloadedCount)
        assertEquals(3, initial.passes.filePassCount)
        assertEquals(1, initial.passes.pendingCount)
        assertEquals(1, initial.passes.issuerLinkCount)
        assertEquals("2 of 3 files saved", initial.passes.headline)
        assertTrue(initial.passes.hasPendingOrFailed)
        assertEquals(ReadinessLevel.READY, initial.mapCoverage.level)
        assertEquals(4, initial.mapCoverage.coveredLocalStops.size)
        assertTrue(initial.mapCoverage.uncoveredLocalStops.isEmpty())
        assertEquals(2, initial.mapCoverage.excludedTransportPins.size)
        assertEquals(1, initial.mapCoverage.uncoveredSavedPlaces.size)
        assertTrue(initial.connectivityNotes.any { it.contains("issuer link", ignoreCase = true) })
        assertTrue(initial.connectivityNotes.any { it.contains("searches", ignoreCase = true) && it.contains("routes", ignoreCase = true) })
        assertEquals("Passes pending", initial.headerStatusLabel)

        val partialMap = computeTripOfflineReadiness(
            snapshot = snapshot,
            tickets = tickets.take(2),
            storedRegions = listOf(manhattanRegion),
            config = openFreeMapConfig,
            styleUrl = openFreeMapUrl,
            isOnline = false,
            currentUserId = "u1",
        )
        assertNotEquals("Ready offline", partialMap.headerStatusLabel)

        // Panning inside Manhattan vs outside (JFK / Lisbon)
        val insideManhattan = MapBounds(40.765, -73.975, 40.750, -73.990)
        val overJfk = MapBounds(40.66, -73.76, 40.62, -73.80)
        assertEquals(ViewportCoverageStatus.INSIDE, evaluateViewportCoverage(insideManhattan, initial.mapCoverage.compatibleRegions))
        assertEquals(ViewportCoverageStatus.OUTSIDE, evaluateViewportCoverage(overJfk, initial.mapCoverage.compatibleRegions))

        // Add an out-of-area visit (Coney Island) -> coverage rechecks to PARTIAL immediately!
        val coneyIsland = ItineraryStop(
            id = "stop-coney",
            tripId = "trip-nyc",
            dayDate = "2026-05-16",
            position = 1,
            category = StopCategory.ACTIVITY,
            title = "Coney Island",
            location = PlaceLocation("Coney Island", latitude = 40.5755, longitude = -73.9707),
            createdAt = "2026-05-02T10:00:00Z",
            updatedAt = "2026-05-02T10:00:00Z",
        )
        val expandedSnapshot = syntheticLisbonToNycSnapshot(extraStops = listOf(coneyIsland))
        val afterNewStop = computeTripOfflineReadiness(
            snapshot = expandedSnapshot,
            tickets = tickets.map { if (it.ticket.id == "t3") it.copy(offlineStatus = TicketOfflineStatus.AVAILABLE_OFFLINE) else it },
            storedRegions = listOf(manhattanRegion),
            config = openFreeMapConfig,
            styleUrl = openFreeMapUrl,
            isOnline = true,
            currentUserId = "u1",
        )
        assertEquals(ReadinessLevel.PARTIAL, afterNewStop.mapCoverage.level)
        assertEquals(4, afterNewStop.mapCoverage.coveredLocalStops.size)
        assertEquals(listOf("Coney Island"), afterNewStop.mapCoverage.uncoveredLocalStops.map { it.name })
        assertTrue(afterNewStop.mapCoverage.detail.contains("Coney Island"))

        // Style change preserves existing Manhattan pack as incompatible rather than silently discarding or claiming covered.
        val switchedStyleUrl = "https://maps.example.org/styles/custom-v2"
        val switchedConfig = MapsConfig(style = BasemapStyle("custom", switchedStyleUrl), capabilities = MapCapabilities())
        val afterStyleChange = computeTripOfflineReadiness(
            snapshot = snapshot,
            tickets = tickets,
            storedRegions = listOf(manhattanRegion),
            config = switchedConfig,
            styleUrl = switchedStyleUrl,
            isOnline = true,
            customAllowedUrl = switchedStyleUrl,
        )
        assertEquals(ReadinessLevel.ATTENTION, afterStyleChange.mapCoverage.level)
        assertTrue(afterStyleChange.mapCoverage.compatibleRegions.isEmpty())
        assertEquals(1, afterStyleChange.mapCoverage.incompatibleRegions.size)
        assertEquals("Downloaded map uses a previous style", afterStyleChange.mapCoverage.headline)
    }

    @Test
    fun `legacy v1 pack metadata and new area-scoped metadata both parse cleanly and stay namespace-isolated`() {
        val legacyRaw = regionKey("ns-alice", "trip-nyc")
        val parsedLegacy = parseRegionMetadata(legacyRaw, "ns-alice")
        assertNotNull(parsedLegacy)
        assertEquals("trip-nyc", parsedLegacy!!.tripId)
        assertTrue(parsedLegacy.isLegacy)
        assertNull(parsedLegacy.areaLabel)
        assertNull(parseRegionMetadata(legacyRaw, "ns-bob"))

        val areaRaw = areaRegionMetadata("ns-alice", "trip-nyc", "abc123", OfflineAreaScope.SELECTED_DAY, "Sat, 15 May")
        val parsedArea = parseRegionMetadata(areaRaw, "ns-alice")
        assertNotNull(parsedArea)
        assertEquals("trip-nyc", parsedArea!!.tripId)
        assertEquals("abc123", parsedArea.packId)
        assertEquals(OfflineAreaScope.SELECTED_DAY, parsedArea.scope)
        assertEquals("Sat, 15 May", parsedArea.areaLabel)
        assertFalse(parsedArea.isLegacy)
        assertNull(parseRegionMetadata(areaRaw, "ns-bob"))
        assertTrue(areaRaw.startsWith("illuc-map-v1/ns-alice/"))
    }
}
