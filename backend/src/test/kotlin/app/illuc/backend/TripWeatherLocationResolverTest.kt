package app.illuc.backend

import app.illuc.backend.auth.TripRole
import app.illuc.backend.itinerary.DayOrigin
import app.illuc.backend.itinerary.DayOriginMode
import app.illuc.backend.itinerary.ItineraryDay
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.TransportMode
import app.illuc.backend.itinerary.TripStay
import app.illuc.backend.itinerary.TripTransport
import app.illuc.backend.itinerary.TripTransportSegment
import app.illuc.backend.trips.Trip
import app.illuc.backend.trips.TripSnapshot
import app.illuc.backend.weather.TripWeatherLocationResolver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.math.abs

class TripWeatherLocationResolverTest {
    private val tokyoDest = Location(
        name = "Tokyo",
        address = "Tokyo, Japan",
        latitude = 35.6762,
        longitude = 139.6503,
    )

    private val lisbonAirport = Location(
        name = "Lisbon Airport (LIS)",
        address = "Alameda das Comunidades Portuguesas, Lisbon, Portugal",
        latitude = 38.7742,
        longitude = -9.1342,
    )

    private val naritaAirport = Location(
        name = "Narita Airport (NRT)",
        address = "1-1 Furugome, Narita, Chiba, Japan",
        latitude = 35.7720,
        longitude = 140.3929,
    )

    private val nycDest = Location(
        name = "New York",
        address = "New York, NY, USA",
        latitude = 40.7580,
        longitude = -73.9855,
    )

    private val jfkAirport = Location(
        name = "JFK Airport (JFK)",
        address = "Queens, New York, NY, USA",
        latitude = 40.6413,
        longitude = -73.7781,
    )

    @Test
    fun `resolves multi-city trip priorities, active stays, day origin overrides, and outlier flights`() {
        val snapshot = TripSnapshot(
            trip = Trip(
                id = "trip-1",
                title = "Japan Multi-City",
                startDate = "2027-05-01",
                endDate = "2027-05-07",
                homeTimeZone = "Asia/Tokyo",
                revision = 1,
                createdAt = "2027-01-01T00:00:00Z",
                updatedAt = "2027-01-01T00:00:00Z",
                destination = tokyoDest,
                role = TripRole.OWNER,
            ),
            days = listOf(
                // Day 2: pinned visits in Tokyo -> Tokyo centroid and destination label within 120 km.
                ItineraryDay(
                    date = "2027-05-02",
                    stops = listOf(
                        stop("s1", "2027-05-02", StopCategory.ACTIVITY, "Senso-ji", 35.7148, 139.7967, "2-3-1 Asakusa, Taito, Tokyo, Japan"),
                        stop("s2", "2027-05-02", StopCategory.FOOD, "Tsukiji", 35.6655, 139.7707, "Tsukiji, Tokyo, Japan"),
                    ),
                ),
                // Day 3: explicit day.origin override (custom Osaka location) overrides active Tokyo stay.
                ItineraryDay(
                    date = "2027-05-03",
                    stops = emptyList(),
                    origin = DayOrigin(
                        mode = DayOriginMode.CUSTOM,
                        location = Location(
                            name = "Osaka Castle",
                            address = "1-1 Osakajo, Chuo Ward, Osaka, Japan",
                            latitude = 34.6873,
                            longitude = 135.5262,
                        ),
                    ),
                ),
                // Day 6: multi-city stops on same day -> Kyoto lodging (weight 3) beats distant Nara stop (weight 2) if separate clusters.
                ItineraryDay(
                    date = "2027-05-06",
                    stops = listOf(
                        stop("s3", "2027-05-06", StopCategory.LODGING, "Kyoto Ryokan", 35.0116, 135.7681, "Nakagyo Ward, Kyoto, Japan"),
                        stop("s4", "2027-05-06", StopCategory.ACTIVITY, "Hiroshima Peace Park", 34.3955, 132.4536, "1-2 Nakajimacho, Hiroshima, Japan"),
                    ),
                ),
            ),
            stays = listOf(
                // Tentative stay covering 2027-05-01..2027-05-04 in Yokohama, overridden by confirmed Tokyo stay.
                TripStay(
                    id = "stay-tentative",
                    tripId = "trip-1",
                    title = "Tentative Yokohama",
                    checkInDate = "2027-05-01",
                    checkOutDate = "2027-05-04",
                    tentative = true,
                    location = Location("Yokohama Hotel", "Yokohama, Kanagawa, Japan", 35.4437, 139.6380),
                    createdAt = "2027-01-01T00:00:00Z",
                    updatedAt = "2027-01-01T00:00:00Z",
                ),
                TripStay(
                    id = "stay-tokyo",
                    tripId = "trip-1",
                    title = "Shinjuku Hotel",
                    checkInDate = "2027-05-02",
                    checkOutDate = "2027-05-05",
                    tentative = false,
                    location = Location("Shinjuku Granbell", "2-14-5 Kabukicho, Shinjuku, Tokyo, Japan", 35.6960, 139.7048),
                    createdAt = "2027-01-01T00:00:00Z",
                    updatedAt = "2027-01-01T00:00:00Z",
                ),
                TripStay(
                    id = "stay-kyoto",
                    tripId = "trip-1",
                    title = "Kyoto Machiya",
                    checkInDate = "2027-05-05",
                    checkOutDate = "2027-05-07",
                    tentative = false,
                    location = Location("Machiya", "Shimogyo Ward, Kyoto, Japan", 34.9949, 135.7588),
                    createdAt = "2027-01-01T00:00:00Z",
                    updatedAt = "2027-01-01T00:00:00Z",
                ),
            ),
            transports = listOf(
                // Outbound flight LIS -> NRT arriving 2027-05-01 (day 1): excludes LIS, uses NRT (labeled Tokyo because <= 120 km of Tokyo dest).
                TripTransport(
                    id = "t-out",
                    tripId = "trip-1",
                    title = "LIS -> NRT",
                    mode = TransportMode.PLANE,
                    showOnItinerary = true,
                    segments = listOf(
                        TripTransportSegment(
                            id = "seg-1",
                            position = 0,
                            departureDate = "2027-04-30",
                            arrivalDate = "2027-05-01",
                            departureLocation = lisbonAirport,
                            arrivalLocation = naritaAirport,
                        ),
                    ),
                    createdAt = "2027-01-01T00:00:00Z",
                    updatedAt = "2027-01-01T00:00:00Z",
                ),
                // Hidden transport must be ignored.
                TripTransport(
                    id = "t-hidden",
                    tripId = "trip-1",
                    title = "Hidden Sapporo",
                    mode = TransportMode.PLANE,
                    showOnItinerary = false,
                    segments = listOf(
                        TripTransportSegment(
                            id = "seg-hidden",
                            position = 0,
                            departureDate = "2027-05-08",
                            arrivalDate = "2027-05-08",
                            arrivalLocation = Location("Sapporo", "Sapporo, Japan", 43.0618, 141.3545),
                        ),
                    ),
                    createdAt = "2027-01-01T00:00:00Z",
                    updatedAt = "2027-01-01T00:00:00Z",
                ),
            ),
            snapshotVersion = 2,
            generatedAt = "2027-01-01T00:00:00Z",
        )

        val resolved = TripWeatherLocationResolver.resolveDayLocations(snapshot).associateBy { it.date.toString() }
        // Visible transport departure 2027-04-30 is collected, while hidden transport date 2027-05-08 must not be collected.
        assertEquals(
            setOf("2027-04-30", "2027-05-01", "2027-05-02", "2027-05-03", "2027-05-04", "2027-05-05", "2027-05-06", "2027-05-07"),
            resolved.keys,
        )

        // Day 0 (2027-04-30 overnight departure): excludes LIS outlier and falls back to Tokyo destination.
        assertEquals("Tokyo", resolved["2027-04-30"]!!.locationLabel)

        // Day 1: tentative Yokohama stay has checkInDate == 2027-05-01 (Priority 3 beats Priority 4 transport).
        assertEquals("Tokyo", resolved["2027-05-01"]!!.locationLabel)
        assertTrue(abs(resolved["2027-05-01"]!!.latitude - 35.4437) < 0.01)

        // Day 2: stops in Tokyo -> Tokyo centroid.
        assertEquals("Tokyo", resolved["2027-05-02"]!!.locationLabel)
        assertTrue(abs(resolved["2027-05-02"]!!.latitude - 35.69015) < 0.01)

        // Day 3: explicit day.origin override -> Osaka (>120 km from Tokyo -> city extracted from address).
        assertEquals("Osaka", resolved["2027-05-03"]!!.locationLabel)
        assertEquals(34.6873, resolved["2027-05-03"]!!.latitude, 0.001)

        // Day 4: confirmed Tokyo stay beats tentative Yokohama stay.
        assertEquals("Tokyo", resolved["2027-05-04"]!!.locationLabel)
        assertEquals(35.6960, resolved["2027-05-04"]!!.latitude, 0.001)

        // Day 5: transition day (Tokyo checks out, Kyoto checks in) -> new check-in Kyoto wins.
        assertEquals("Kyoto", resolved["2027-05-05"]!!.locationLabel)
        assertEquals(34.9949, resolved["2027-05-05"]!!.latitude, 0.001)

        // Day 6: Kyoto lodging stop (weight 3) wins over Hiroshima activity stop (weight 2).
        assertEquals("Kyoto", resolved["2027-05-06"]!!.locationLabel)

        // Day 7: Kyoto checkout day -> Kyoto stay.
        assertEquals("Kyoto", resolved["2027-05-07"]!!.locationLabel)
    }

    @Test
    fun `excludes home airport outlier on outbound and return flights and falls back to destination`() {
        val snapshot = TripSnapshot(
            trip = Trip(
                id = "trip-ny",
                title = "NYC",
                startDate = "2027-06-01",
                endDate = "2027-06-04",
                homeTimeZone = "America/New_York",
                revision = 1,
                createdAt = "2027-01-01T00:00:00Z",
                updatedAt = "2027-01-01T00:00:00Z",
                destination = nycDest,
            ),
            days = listOf(
                // Legacy overnight outbound flight departing LIS on June 1 and arriving JFK on June 1.
                ItineraryDay(
                    date = "2027-06-01",
                    stops = listOf(
                        ItineraryStop(
                            id = "f-out",
                            tripId = "trip-ny",
                            dayDate = "2027-06-01",
                            position = 0,
                            category = StopCategory.FLIGHT,
                            title = "TP 209",
                            location = lisbonAirport,
                            arrivalLocation = jfkAirport,
                            createdAt = "2027-01-01T00:00:00Z",
                            updatedAt = "2027-01-01T00:00:00Z",
                        ),
                    ),
                ),
            ),
            transports = listOf(
                // Return flight leaving JFK on June 4 arriving LIS on June 5 (>250 km from NYC).
                TripTransport(
                    id = "t-ret",
                    tripId = "trip-ny",
                    title = "JFK -> LIS",
                    mode = TransportMode.PLANE,
                    showOnItinerary = true,
                    segments = listOf(
                        TripTransportSegment(
                            id = "seg-ret",
                            position = 0,
                            departureDate = "2027-06-04",
                            arrivalDate = "2027-06-05",
                            departureLocation = jfkAirport,
                            arrivalLocation = lisbonAirport,
                        ),
                    ),
                    createdAt = "2027-01-01T00:00:00Z",
                    updatedAt = "2027-01-01T00:00:00Z",
                ),
            ),
            snapshotVersion = 2,
            generatedAt = "2027-01-01T00:00:00Z",
        )

        val resolved = TripWeatherLocationResolver.resolveDayLocations(snapshot).associateBy { it.date.toString() }
        // Every day resolves to New York (none resolves to Lisbon!).
        assertEquals("New York", resolved["2027-06-01"]!!.locationLabel)
        assertEquals("New York", resolved["2027-06-02"]!!.locationLabel) // destination fallback
        assertEquals("New York", resolved["2027-06-03"]!!.locationLabel) // destination fallback
        assertEquals("New York", resolved["2027-06-04"]!!.locationLabel) // return departure uses JFK (labeled New York)
        assertEquals("New York", resolved["2027-06-05"]!!.locationLabel) // LIS arrival excluded as outlier -> destination fallback
        assertTrue(resolved.values.all { it.longitude < -70.0 })
    }

    @Test
    fun `clusters nearby days within 20 km and caps distinct clusters at 8 prioritizing earliest dates`() {
        val days = (0 until 12).map { index ->
            val date = LocalDate.of(2027, 7, 1).plusDays(index.toLong())
            // First two days are 5 km apart (cluster 1); remaining 10 days each jump 1 degree latitude (~111 km).
            val lat = if (index <= 1) 40.0 + index * 0.04 else 40.0 + index * 1.0
            ItineraryDay(
                date = date.toString(),
                stops = listOf(
                    stop("s-$index", date.toString(), StopCategory.ACTIVITY, "City $index", lat, -8.0, "City$index, Portugal"),
                ),
            )
        }
        val snapshot = TripSnapshot(
            trip = Trip(
                id = "trip-clusters",
                title = "Grand Tour",
                startDate = "2027-07-01",
                endDate = "2027-07-12",
                revision = 1,
                createdAt = "2027-01-01T00:00:00Z",
                updatedAt = "2027-01-01T00:00:00Z",
            ),
            days = days,
            snapshotVersion = 2,
            generatedAt = "2027-01-01T00:00:00Z",
        )

        val clusters = TripWeatherLocationResolver.resolveClusters(snapshot)
        assertEquals(8, clusters.size)
        // Cluster 0 contains both 2027-07-01 and 2027-07-02 (within 20 km).
        assertEquals(listOf("2027-07-01", "2027-07-02"), clusters[0].days.map { it.date.toString() })
        // Earliest 8 distinct locations kept, last 3 days (Jul 10, 11, 12) capped out.
        assertEquals("2027-07-09", clusters.last().days.single().date.toString())
    }

    @Test
    fun `extractCityFromLocation handles US states, European addresses, and ignores street house numbers`() {
        assertEquals(
            "New York",
            TripWeatherLocationResolver.extractCityFromLocation(Location("Empire State", "20 W 34th St, New York, NY 10118, USA")),
        )
        assertEquals(
            "Lisbon",
            TripWeatherLocationResolver.extractCityFromLocation(Location("Pasteis", "Rua de Belem 84, Lisbon, Portugal")),
        )
        assertEquals(
            "Tokyo",
            TripWeatherLocationResolver.extractCityFromLocation(Location("Tokyo Station", "Tokyo, Japan")),
        )
        assertEquals(
            null,
            TripWeatherLocationResolver.extractCityFromLocation(Location("Livraria Lello", "Rua das Carmelitas, 144")),
        )
    }

    @Test
    fun `day origin stay reference overrides active stay while origin none falls through`() {
        val snapshot = TripSnapshot(
            trip = Trip(
                id = "trip-origin",
                title = "Origin Test",
                startDate = "2027-08-01",
                endDate = "2027-08-02",
                revision = 1,
                createdAt = "2027-01-01T00:00:00Z",
                updatedAt = "2027-01-01T00:00:00Z",
                destination = Location("Lisbon", "Lisbon, Portugal", 38.7223, -9.1393),
            ),
            days = listOf(
                ItineraryDay(
                    date = "2027-08-01",
                    stops = emptyList(),
                    origin = DayOrigin(mode = DayOriginMode.STAY, stayId = "stay-porto"),
                ),
                ItineraryDay(
                    date = "2027-08-02",
                    stops = emptyList(),
                    origin = DayOrigin(mode = DayOriginMode.NONE),
                ),
            ),
            stays = listOf(
                TripStay(
                    id = "stay-lisbon",
                    tripId = "trip-origin",
                    title = "Lisbon Stay",
                    checkInDate = "2027-08-01",
                    checkOutDate = "2027-08-02",
                    location = Location("Lisbon Hotel", "Lisbon, Portugal", 38.7223, -9.1393),
                    createdAt = "2027-01-01T00:00:00Z",
                    updatedAt = "2027-01-01T00:00:00Z",
                ),
                TripStay(
                    id = "stay-porto",
                    tripId = "trip-origin",
                    title = "Porto Stay",
                    location = Location("Porto Guesthouse", "Rua Santa Catarina, Porto, Portugal", 41.1496, -8.6109),
                    createdAt = "2027-01-01T00:00:00Z",
                    updatedAt = "2027-01-01T00:00:00Z",
                ),
            ),
            snapshotVersion = 2,
            generatedAt = "2027-01-01T00:00:00Z",
        )

        val resolved = TripWeatherLocationResolver.resolveDayLocations(snapshot).associateBy { it.date.toString() }
        assertEquals("Porto", resolved["2027-08-01"]!!.locationLabel)
        assertEquals(41.1496, resolved["2027-08-01"]!!.latitude, 0.001)
        assertEquals("Lisbon", resolved["2027-08-02"]!!.locationLabel)
    }

    private fun stop(
        id: String,
        dayDate: String,
        category: StopCategory,
        name: String,
        lat: Double,
        lon: Double,
        address: String? = null,
    ) = ItineraryStop(
        id = id,
        tripId = "trip-1",
        dayDate = dayDate,
        position = 0,
        category = category,
        title = name,
        start = LocalMoment(dayDate, "10:00"),
        location = Location(name = name, address = address, latitude = lat, longitude = lon),
        createdAt = "2027-01-01T00:00:00Z",
        updatedAt = "2027-01-01T00:00:00Z",
    )
}
