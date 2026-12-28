package app.illuc.android.ui.maps

import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.LocationMetadata
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.RouteMode
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripRole
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.state.StopDraft
import app.illuc.android.util.TripPlanningLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchScopeAndDirectionsTest {
    private val newYork = PlaceLocation(
        name = "New York",
        address = "New York, NY, USA",
        latitude = 40.75,
        longitude = -73.98,
    )
    private val lisbonAirport = PlaceLocation(
        name = "Lisbon Airport (LIS)",
        address = "Alameda das Comunidades Portuguesas, Lisbon, Portugal",
        latitude = 38.77,
        longitude = -9.13,
    )
    private val jfkAirport = PlaceLocation(
        name = "JFK Airport (JFK)",
        address = "Queens, New York, NY, USA",
        latitude = 40.64,
        longitude = -73.78,
    )
    private val empireState = PlaceLocation(
        name = "Empire State Building",
        address = "20 W 34th St, New York, NY 10001, USA",
        latitude = 40.7484,
        longitude = -73.9857,
        metadata = LocationMetadata(
            category = "attraction",
            timeZone = "America/New_York",
            source = "geoapify",
            sourceId = "geo:esb",
            attribution = listOf("Powered by Geoapify", "© OpenStreetMap contributors"),
        ),
    )

    private fun tripSnapshot(
        destination: PlaceLocation? = newYork,
        days: List<ItineraryDay> = emptyList(),
        savedPlaces: List<SavedPlace> = emptyList(),
    ): TripSnapshot = TripSnapshot(
        trip = Trip(
            id = "trip-ny",
            title = "New York Trip",
            description = null,
            startDate = "2027-05-15",
            endDate = "2027-05-16",
            homeTimeZone = "America/New_York",
            destination = destination,
            role = TripRole.OWNER,
            revision = 1L,
            createdAt = "2027-01-01T00:00:00Z",
            updatedAt = "2027-01-01T00:00:00Z",
        ),
        days = days,
        savedPlaces = savedPlaces,
        generatedAt = "2027-01-01T00:00:00Z",
    )

    private fun stop(
        id: String,
        dayDate: String,
        category: StopCategory,
        title: String,
        location: PlaceLocation? = null,
        arrivalLocation: PlaceLocation? = null,
        start: LocalMoment? = null,
        end: LocalMoment? = null,
        savedPlaceId: String? = null,
    ) = ItineraryStop(
        id = id,
        tripId = "trip-ny",
        dayDate = dayDate,
        position = 0,
        category = category,
        title = title,
        start = start,
        end = end,
        location = location,
        arrivalLocation = arrivalLocation,
        notes = null,
        bookings = emptyList(),
        createdAt = "2027-01-01T00:00:00Z",
        updatedAt = "2027-01-01T00:00:00Z",
        savedPlaceId = savedPlaceId,
    )

    @Test
    fun `LIS to JFK on New York trip scopes search to New York and excludes Lisbon from default camera fit`() {
        val flight = stop(
            id = "flight-1",
            dayDate = "2027-05-15",
            category = StopCategory.FLIGHT,
            title = "TP 209 LIS -> JFK",
            location = lisbonAirport,
            arrivalLocation = jfkAirport,
        )
        val day1 = ItineraryDay("2027-05-15", listOf(flight))
        val snapshot = tripSnapshot(destination = newYork, days = listOf(day1))

        val scope = SearchScopeResolver.resolve(snapshot, listOf(day1), "2027-05-15")
        val area = requireNotNull(scope.defaultArea)
        assertEquals("New York", area.label)
        assertEquals(40.75, area.center.latitude, 0.001)
        assertEquals(-73.98, area.center.longitude, 0.001)
        val params = area.apiParameters()
        assertEquals("40.75", params["latitude"])
        assertEquals("-73.98", params["longitude"])
        assertNotNull(params["west"])
        assertNotNull(params["south"])
        assertNotNull(params["east"])
        assertNotNull(params["north"])

        // Default camera fit excludes Lisbon departure and offers full journey framing.
        assertTrue("flight-1" in scope.distantMarkerIds)
        val markers = listOf(
            MapMarker("flight-1", "1", MapPoint(38.77, -9.13), 0),
            MapMarker("arrival/flight-1", "1A", MapPoint(40.64, -73.78), 0),
        )
        val fitPlan = SearchScopeResolver.resolveCameraFitPoints(markers, scope.distantMarkerIds, newYork.point())
        assertTrue(fitPlan.hasDistantEndpoints)
        assertEquals(listOf(MapPoint(40.64, -73.78)), fitPlan.defaultPoints)
        assertEquals(2, fitPlan.allPoints.size)
    }

    @Test
    fun `active day city beats trip destination and multi-city day exposes city choices`() {
        val tokyo = PlaceLocation("Tokyo", "Tokyo, Japan", 35.68, 139.76)
        val kyotoTemple = PlaceLocation("Fushimi Inari", "68 Fukakusa, Kyoto, Japan", 34.9671, 135.7727)
        val hiroshimaPark = PlaceLocation("Peace Memorial Park", "1-2 Nakajimacho, Hiroshima, Japan", 34.3929, 132.4525)

        val kyotoOnlyDay = ItineraryDay(
            "2027-05-16",
            listOf(stop("s1", "2027-05-16", StopCategory.ACTIVITY, "Fushimi Inari", kyotoTemple)),
        )
        val singleCityScope = SearchScopeResolver.resolve(
            tripSnapshot(destination = tokyo, days = listOf(kyotoOnlyDay)),
            listOf(kyotoOnlyDay),
            "2027-05-16",
        )
        assertEquals("Kyoto", singleCityScope.defaultArea?.label)
        assertFalse(singleCityScope.hasAmbiguousCities)

        val multiCityDay = ItineraryDay(
            "2027-05-16",
            listOf(
                stop("s1", "2027-05-16", StopCategory.ACTIVITY, "Fushimi Inari", kyotoTemple),
                stop("s2", "2027-05-16", StopCategory.ACTIVITY, "Peace Park", hiroshimaPark),
            ),
        )
        val multiScope = SearchScopeResolver.resolve(
            tripSnapshot(destination = tokyo, days = listOf(multiCityDay)),
            listOf(multiCityDay),
            "2027-05-16",
        )
        assertTrue(multiScope.hasAmbiguousCities)
        assertTrue(multiScope.cityOptions.any { it.label == "Kyoto" })
        assertTrue(multiScope.cityOptions.any { it.label == "Hiroshima" })
    }

    @Test
    fun `street numbers do not replace the search area label`() {
        val date = "2027-05-15"
        val addresses = listOf("Rua das Carmelitas, 144", "Rua das Carmelitas, 144-146A", "Rua das Carmelitas, 144, Portugal")
        for (address in addresses) {
            val library = PlaceLocation("Livraria Lello", address, 41.146837, -8.614841)
            val day = ItineraryDay(date, listOf(stop("library", date, StopCategory.ACTIVITY, library.name, library)))
            val snapshot = tripSnapshot(destination = null, days = listOf(day))

            val area = requireNotNull(SearchScopeResolver.resolve(snapshot, listOf(day), date).defaultArea)
            assertEquals(address, "Day area", area.label)
            assertEquals(41.14684, area.center.latitude, 0.00001)
            assertEquals(-8.61484, area.center.longitude, 0.00001)
        }
    }

    @Test
    fun `no destination and no stops defaults cleanly to Anywhere`() {
        val snapshot = tripSnapshot(destination = null, days = emptyList())
        val scope = SearchScopeResolver.resolve(snapshot, emptyList(), null)
        assertNull(scope.defaultArea)
        assertTrue(scope.cityOptions.isEmpty())
    }

    @Test
    fun `saved places match partial normalized names and deduplicate against provider matches`() {
        val savedTower = SavedPlace(
            id = "sp-tower",
            tripId = "trip-ny",
            location = PlaceLocation(
                name = "Trump Tower",
                address = null,
                latitude = 40.7624,
                longitude = -73.9738,
                metadata = LocationMetadata(source = "osm", sourceId = "osm:way:1001"),
            ),
            notes = "Check lobby",
            createdAt = "2027-01-01T00:00:00Z",
            updatedAt = "2027-01-01T00:00:00Z",
        )
        val providerDuplicate = PlaceLocation(
            name = "Trump Tower",
            address = "725 5th Ave, New York, NY",
            latitude = 40.76242,
            longitude = -73.97381,
            metadata = LocationMetadata(source = "osm", sourceId = "osm:way:1001"),
        )
        val providerOther = PlaceLocation(
            name = "Beekman Tower",
            address = "3 Mitchell Pl, New York, NY",
            latitude = 40.7536,
            longitude = -73.9675,
            metadata = LocationMetadata(source = "osm", sourceId = "osm:way:1002"),
        )

        val merged = SearchScopeResolver.mergeSavedAndProviderResults(
            savedPlaces = listOf(savedTower),
            providerResults = listOf(providerDuplicate, providerOther),
            query = "tow",
            scopeCenter = newYork.point(),
        )
        assertEquals(2, merged.size)
        assertEquals("sp-tower", merged[0].savedPlace?.id)
        assertEquals("725 5th Ave, New York, NY", merged[0].location.address)
        assertEquals("Beekman Tower", merged[1].location.name)
    }

    @Test
    fun `stop draft preserves metadata and savedPlaceId, detaches stale pin on replacement, and keeps pin on rename`() {
        val initial = StopDraft.forNew("trip-ny", 1L, "2027-05-15", "America/New_York")

        // Selecting a saved place preserves full identity + metadata.
        val pickedSaved = initial.withSelectedLocation(empireState, selectedSavedPlaceId = "sp-esb")
        val builtSaved = requireNotNull(pickedSaved.buildLocation())
        assertEquals("Empire State Building", builtSaved.name)
        assertEquals("20 W 34th St, New York, NY 10001, USA", builtSaved.address)
        assertEquals(40.7484, builtSaved.latitude!!, 0.0001)
        assertEquals(-73.9857, builtSaved.longitude!!, 0.0001)
        assertEquals("geo:esb", builtSaved.metadata?.sourceId)
        assertEquals("America/New_York", builtSaved.metadata?.timeZone)
        assertEquals("sp-esb", pickedSaved.savedPlaceId)

        // Renaming the visit title keeps the pin, metadata, and savedPlaceId intact.
        val renamed = pickedSaved.withRenamedTitle("Sunset at Empire State")
        assertEquals("Sunset at Empire State", renamed.title)
        assertEquals("40.7484", renamed.locationLatitude)
        assertEquals("-73.9857", renamed.locationLongitude)
        assertEquals("geo:esb", renamed.locationMetadata?.sourceId)
        assertEquals("sp-esb", renamed.savedPlaceId)

        // Replacing location text A -> free-text B detaches stale coordinates, address, metadata, and savedPlaceId.
        val replaced = renamed.withReplacedLocationName("Central Park Boat House")
        val builtReplaced = requireNotNull(replaced.buildLocation())
        assertEquals("Central Park Boat House", builtReplaced.name)
        assertNull(builtReplaced.address)
        assertNull(builtReplaced.latitude)
        assertNull(builtReplaced.longitude)
        assertNull(builtReplaced.metadata)
        assertNull(replaced.savedPlaceId)

        // Replacing arrival location also detaches stale arrival coordinates and metadata.
        val withArrival = initial.withSelectedArrivalLocation(jfkAirport)
        assertEquals("40.64", withArrival.arrivalLocationLatitude)
        val replacedArrival = withArrival.withReplacedArrivalLocationName("Newark Terminal B")
        assertEquals("", replacedArrival.arrivalLocationLatitude)
        assertEquals("", replacedArrival.arrivalLocationLongitude)
        assertNull(replacedArrival.arrivalLocationMetadata)
    }

    @Test
    fun `directions handoff uses preceding exit including journey arrival and planned mode, and labels destination-only`() {
        val overnightFlight = stop(
            id = "f1",
            dayDate = "2027-05-14",
            category = StopCategory.FLIGHT,
            title = "LIS -> JFK",
            location = lisbonAirport,
            arrivalLocation = jfkAirport,
            start = LocalMoment("2027-05-14", "22:00", "Europe/Lisbon"),
            end = LocalMoment("2027-05-15", "06:30", "America/New_York"),
        )
        val museum = stop(
            id = "s1",
            dayDate = "2027-05-15",
            category = StopCategory.ACTIVITY,
            title = "Empire State",
            location = empireState,
        )
        val hotel = stop(
            id = "s2",
            dayDate = "2027-05-15",
            category = StopCategory.LODGING,
            title = "Arlo Midtown",
            location = PlaceLocation("Arlo Midtown", "351 W 38th St, New York", 40.7554, -73.9935),
        )

        // First stop after overnight arrival uses JFK arrival as origin!
        val (originForFirst, fromIdFirst) = TripPlanningLogic.resolvePrecedingOrigin(
            dayDate = "2027-05-15",
            dayStops = listOf(museum, hotel),
            stopIndex = 0,
            arrivalsOnDay = listOf(overnightFlight),
        )
        assertEquals("arrival/f1", fromIdFirst)
        assertEquals(jfkAirport, originForFirst)

        val drivingHandoff = requireNotNull(
            TripPlanningLogic.buildDirectionsHandoff(
                destination = empireState,
                origin = originForFirst,
                mode = RouteMode.DRIVING,
            ),
        )
        assertTrue(drivingHandoff.includesOrigin)
        assertTrue(drivingHandoff.includesMode)
        assertEquals("Directions", drivingHandoff.actionLabel)
        assertTrue(drivingHandoff.uri.contains("origin=40.64%2C-73.78"))
        assertTrue(drivingHandoff.uri.contains("destination=40.7484%2C-73.9857"))
        assertTrue(drivingHandoff.uri.contains("travelmode=driving"))
        assertNotNull(drivingHandoff.fallbackGeoUri)

        // Destination-only (e.g. saved place or first stop with no preceding arrival) labels "Open destination".
        val destOnly = requireNotNull(
            TripPlanningLogic.buildDirectionsHandoff(destination = empireState, origin = null),
        )
        assertFalse(destOnly.includesOrigin)
        assertEquals("Open destination", destOnly.actionLabel)
        assertTrue(destOnly.uri.startsWith("geo:40.7484,-73.9857"))

        // Missing coordinates still works via address/name without server routing!
        val addressOnly = requireNotNull(
            TripPlanningLogic.buildDirectionsHandoff(
                destination = PlaceLocation("Clerigos Tower", "Rua de Sao Filipe de Nery, Porto"),
                origin = PlaceLocation("Sao Bento", "Praca Almeida Garrett, Porto"),
                mode = RouteMode.CYCLING,
            ),
        )
        assertTrue(addressOnly.includesOrigin)
        assertTrue(addressOnly.uri.contains("travelmode=bicycling"))
        assertTrue(addressOnly.uri.contains("origin="))
        assertTrue(addressOnly.uri.contains("destination="))
    }
}
