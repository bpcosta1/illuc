package app.illuc.backend

import app.illuc.backend.http.ApiErrorResponse
import app.illuc.backend.itinerary.BookingReferenceInput
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.maps.AddSavedPlaceToItineraryRequest
import app.illuc.backend.maps.LocationMetadata
import app.illuc.backend.maps.MapConfig
import app.illuc.backend.maps.MapSearchResponse
import app.illuc.backend.maps.MapsConfig
import app.illuc.backend.maps.RouteMode
import app.illuc.backend.maps.RouteRequest
import app.illuc.backend.maps.RouteResponse
import app.illuc.backend.maps.RouteWaypoint
import app.illuc.backend.maps.SaveRouteRequest
import app.illuc.backend.maps.SavedPlace
import app.illuc.backend.maps.SavedPlaceMutation
import app.illuc.backend.maps.SavedPlaces
import app.illuc.backend.maps.SavedRoute
import app.illuc.backend.maps.SavedRouteMutation
import app.illuc.backend.maps.SavedRoutes
import app.illuc.backend.maps.WriteSavedPlaceRequest
import app.illuc.backend.trips.AllTripsSnapshotResponse
import app.illuc.backend.trips.CreateTripRequest
import app.illuc.backend.trips.StopMutationResponse
import app.illuc.backend.trips.TripSnapshot
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MapsApiIntegrationTest : ApiIntegrationFixture() {
    @Test
    fun `maps default to keyless OSM lookup with public style, durable manual pins, and disabled routing`() = withIllucApp { client ->
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/maps/config").status)
        val token = login(client).token
        val bearer = "Bearer $token"

        val configResponse = client.get("/api/v1/maps/config") { header(HttpHeaders.Authorization, bearer) }
        assertEquals("private, no-store", configResponse.headers[HttpHeaders.CacheControl])
        val maps = configResponse.body<MapsConfig>()
        assertEquals(MapConfig.OPENFREEMAP_STYLE, maps.style.url)
        assertTrue(maps.capabilities.manualPins)
        assertTrue(maps.capabilities.geocoding)
        assertTrue(maps.capabilities.autocomplete)
        assertTrue(maps.capabilities.reverseGeocoding)
        assertTrue(maps.capabilities.places)
        assertTrue(maps.capabilities.placeDetails)
        assertFalse(maps.capabilities.routing)
        assertFalse(maps.capabilities.optimizationPreview)

        for (invalid in listOf(
            "/api/v1/maps/autocomplete?q=L",
            "/api/v1/maps/geocode?q=Lisbon&limit=100",
            "/api/v1/maps/reverse?latitude=NaN&longitude=0",
            "/api/v1/maps/places?category=food&west=170&south=0&east=-170&north=1",
            "/api/v1/maps/places?category=food&latitude=0&longitude=0&radiusMeters=0",
        )) {
            val response = client.get(invalid) { header(HttpHeaders.Authorization, bearer) }
            assertEquals(HttpStatusCode.BadRequest, response.status, invalid)
            assertEquals("validation_error", response.body<ApiErrorResponse>().code)
        }
        val routeRequest = RouteRequest(RouteMode.WALKING, listOf(RouteWaypoint(0.0, 0.0), RouteWaypoint(0.0, 1.0)))
        val unavailableRoute = client.post("/api/v1/routes") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(routeRequest)
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, unavailableRoute.status)
        val oversized = client.post("/api/v1/routes") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(" ".repeat(65_537))
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, oversized.status)

        suspend fun createTrip(title: String) = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title))
        }.body<TripSnapshot>()

        val trip = createTrip("Lisbon")
        val other = createTrip("Porto")
        val base = "/api/v1/trips/${trip.trip.id}"
        val placeLocation = Location(
            name = "Miradouro",
            address = "Alfama",
            latitude = 38.711,
            longitude = -9.13,
            metadata = LocationMetadata("sights", "Europe/Lisbon", "fixture", "point-17", listOf("Fixture attribution")),
        )
        val createdResponse = client.post("$base/saved-places") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteSavedPlaceRequest(1, placeLocation, "Sunset"))
        }
        assertEquals(HttpStatusCode.Created, createdResponse.status)
        assertEquals("\"rev-2\"", createdResponse.headers[HttpHeaders.ETag])
        val created = createdResponse.body<SavedPlaceMutation>()
        val place = created.savedPlace
        val path = "$base/saved-places/${place.id}"
        assertEquals(listOf(place), created.snapshot.savedPlaces)
        assertTrue(created.snapshot.days.isEmpty())
        assertEquals(place, client.get(path) { header(HttpHeaders.Authorization, bearer) }.body<SavedPlace>())
        assertEquals(
            listOf(place),
            client.get("$base/saved-places") {
                header(HttpHeaders.Authorization, bearer)
            }.body<SavedPlaces>().savedPlaces,
        )
        val wrongTrip = client.get("/api/v1/trips/${other.trip.id}/saved-places/${place.id}") {
            header(HttpHeaders.Authorization, bearer)
        }
        assertEquals(HttpStatusCode.NotFound, wrongTrip.status)

        val add = client.post("$path/add-to-itinerary") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(AddSavedPlaceToItineraryRequest(2, "2026-03-16", category = StopCategory.ACTIVITY))
        }.body<StopMutationResponse>()
        assertEquals(placeLocation, add.stop.location)
        assertNull(add.stop.notes)
        assertEquals(place.id, add.stop.savedPlaceId)
        assertEquals(listOf(place), add.snapshot.savedPlaces)
        assertEquals(3L, add.snapshot.trip.revision)
        assertNotEquals(place.id, add.stop.id)

        suspend fun replace(revision: Long) = client.put(path) {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteSavedPlaceRequest(revision, placeLocation.copy(name = "Lookout")))
        }
        assertEquals(HttpStatusCode.Conflict, replace(2).status)
        val updated = replace(3).body<SavedPlaceMutation>()
        assertEquals("Lookout", updated.savedPlace.location.name)
        assertNull(updated.savedPlace.notes)
        assertEquals(place.createdAt, updated.savedPlace.createdAt)
        assertEquals(4L, updated.snapshot.trip.revision)
        val cached = client.get(base) {
            header(HttpHeaders.Authorization, bearer)
            header(HttpHeaders.IfNoneMatch, "\"rev-4\"")
        }
        assertEquals(HttpStatusCode.NotModified, cached.status)
        val offline = client.get("/api/v1/snapshot") {
            header(HttpHeaders.Authorization, bearer)
        }.body<AllTripsSnapshotResponse>().trips.first { it.trip.id == trip.trip.id }
        assertEquals(listOf(updated.savedPlace), offline.savedPlaces)
        assertEquals(placeLocation, offline.days.single().stops.single().location)
        assertEquals(2, offline.snapshotVersion)

        val deleted = client.delete(path) {
            header(HttpHeaders.Authorization, bearer)
            header(HttpHeaders.IfMatch, "\"rev-4\"")
        }.body<TripSnapshot>()
        assertEquals(5L, deleted.trip.revision)
        assertTrue(deleted.savedPlaces.isEmpty())
        assertEquals(placeLocation, deleted.days.single().stops.single().location)
        assertNull(deleted.days.single().stops.single().savedPlaceId)

        val legacyEdit = client.patch("$base/stops/${add.stop.id}") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":5,"location":{"name":"Renamed","latitude":38.711,"longitude":-9.13}}""")
        }.body<StopMutationResponse>()
        assertEquals("Renamed", legacyEdit.stop.location?.name)
        assertEquals(placeLocation.metadata, legacyEdit.stop.location?.metadata)
    }

    @Test
    fun `local gateways provide route previews without moving timed or booked stops and saved routes read offline`() {
        MapProviderFixture { exchange, query ->
            when (exchange.requestURI.path) {
                "/v1/geocode/reverse" -> exchange.reply(200, lisbonFeature())

                "/v1/routing" -> {
                    val waypoints = query.getValue("waypoints")
                    val seconds = if (waypoints.startsWith("0.0,0.0|0.0,1.0")) 15 else 30
                    exchange.reply(200, routeFixture(waypoints, seconds))
                }

                else -> exchange.reply(500)
            }
        }.use { provider ->
            val fixtureConfig = config.copy(
                maps = MapConfig.fromEnv(
                    mapOf(
                        "ILLUC_MAP_STYLE_MODE" to "disabled",
                        "ILLUC_MAP_GEOCODER" to "local",
                        "ILLUC_MAP_LOCAL_GEOCODER_URL" to provider.url,
                        "ILLUC_MAP_PLACES" to "disabled",
                        "ILLUC_MAP_ROUTER" to "local",
                        "ILLUC_MAP_LOCAL_ROUTER_URL" to provider.url,
                    ),
                ),
            )
            withIllucApp(fixtureConfig) { client ->
                val bearer = "Bearer ${login(client).token}"
                val config = client.get("/api/v1/maps/config") { header(HttpHeaders.Authorization, bearer) }.body<MapsConfig>()
                assertEquals("disabled", config.style.mode)
                assertTrue(config.capabilities.routing)
                assertFalse(config.capabilities.places)
                val reverse = client.get("/api/v1/maps/reverse?latitude=38.72&longitude=-9.13") {
                    header(HttpHeaders.Authorization, bearer)
                }.body<MapSearchResponse>().results.single()
                assertEquals("Europe/Lisbon", reverse.metadata?.timeZone)

                val trip = client.post("/api/v1/trips") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(CreateTripRequest("Documented stop order"))
                }.body<TripSnapshot>()
                val base = "/api/v1/trips/${trip.trip.id}"
                val day = "2026-10-12"
                suspend fun createStop(revision: Long, name: String, lon: Double): StopMutationResponse = client.post("$base/stops") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        CreateStopRequest(
                            expectedRevision = revision,
                            dayDate = day,
                            title = name,
                            start = if (name == "Timed") LocalMoment(day, "10:00", "Europe/Lisbon") else null,
                            location = Location(name, latitude = 0.0, longitude = lon),
                            bookings = if (name == "Booked") listOf(BookingReferenceInput(referenceCode = "PRIVATE-CODE")) else emptyList(),
                        ),
                    )
                }.body()

                val timed = createStop(1, "Timed", 3.0).stop
                val booked = createStop(2, "Booked", 6.0).stop
                val coordinates = listOf(0, 2, 1, 3, 5, 4, 6, 8, 7, 9)
                val waypoints = coordinates.map { lon ->
                    when (lon) {
                        3 -> RouteWaypoint(stopId = timed.id)
                        6 -> RouteWaypoint(stopId = booked.id)
                        else -> RouteWaypoint(0.0, lon.toDouble())
                    }
                }
                val request = RouteRequest(RouteMode.WALKING, waypoints, trip.trip.id, 3, optimize = true)
                val result = client.post("/api/v1/routes") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(request)
                }.body<RouteResponse>()
                assertEquals(waypoints.indices.toList(), result.route.order)
                assertEquals(listOf(0, 2, 1, 3, 5, 4, 6, 8, 7, 9), result.optimizationPreview?.order)
                assertEquals(3L, result.tripRevision)
                assertEquals(3, result.route.legs[2].toIndex)
                assertEquals(listOf(2.0, 0.0), result.route.geometry.coordinates[0][1])
                assertEquals(listOf("Route fixture data"), result.route.attribution)
                assertEquals(3, provider.requests.size)
                assertTrue(
                    provider.requests.all { (_, params) ->
                        "apiKey" !in params && params.values.none { "PRIVATE-CODE" in it || timed.id in it || booked.id in it }
                    },
                )

                val savedResponse = client.post("$base/saved-routes") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(SaveRouteRequest("Walk", 3, request.copy(optimize = false)))
                }
                assertEquals(HttpStatusCode.Created, savedResponse.status)
                val saved = savedResponse.body<SavedRouteMutation>()
                assertEquals(4L, saved.snapshot.trip.revision)
                assertEquals(result.route, saved.savedRoute.route)
                assertTrue(saved.savedRoute.waypoints[3].fixed)
                assertTrue(saved.savedRoute.waypoints[6].fixed)
                assertEquals(6.0, saved.savedRoute.waypoints[6].longitude)
                val list = client.get("$base/saved-routes") { header(HttpHeaders.Authorization, bearer) }
                assertEquals(listOf(saved.savedRoute), list.body<SavedRoutes>().savedRoutes)
                val stored = "$base/saved-routes/${saved.savedRoute.id}"
                assertEquals(
                    saved.savedRoute,
                    client.get(stored) {
                        header(HttpHeaders.Authorization, bearer)
                    }.body<SavedRoute>(),
                )
                val offline = client.get("/api/v1/snapshot") { header(HttpHeaders.Authorization, bearer) }
                    .body<AllTripsSnapshotResponse>().trips.single()
                assertEquals(saved.savedRoute, offline.savedRoutes.single())
                assertEquals(listOf(timed.id, booked.id), offline.days.single().stops.map { it.id })

                val stale = client.post("/api/v1/routes") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(request)
                }
                assertEquals(HttpStatusCode.Conflict, stale.status)
                assertEquals(4, provider.requests.size)
                val deleted = client.delete("$stored?expectedRevision=4") { header(HttpHeaders.Authorization, bearer) }
                    .body<TripSnapshot>()
                assertTrue(deleted.savedRoutes.isEmpty())
                assertEquals(5L, deleted.trip.revision)
            }
        }
    }

    @Test
    fun `upstream provider errors produce a bounded Retry-After and redacted API errors`() {
        MapProviderFixture { exchange, query ->
            when (query["text"]) {
                "Broken" -> exchange.reply(500, "private provider data")

                "Limited" -> {
                    exchange.responseHeaders.add("Retry-After", "3")
                    exchange.reply(429, "private rate limit details")
                }

                else -> exchange.reply(200, lisbonFeature())
            }
        }.use { provider ->
            val fixtureConfig = config.copy(
                maps = MapConfig.fromEnv(
                    mapOf(
                        "ILLUC_MAP_GEOCODER" to "local",
                        "ILLUC_MAP_LOCAL_GEOCODER_URL" to provider.url,
                    ),
                ),
            )
            withIllucApp(fixtureConfig) { client ->
                val bearer = "Bearer ${login(client).token}"
                suspend fun search(text: String) = client.get("/api/v1/maps/geocode?q=$text") {
                    header(HttpHeaders.Authorization, bearer)
                }
                val failure = search("Broken")
                assertEquals(HttpStatusCode.BadGateway, failure.status)
                assertFalse(failure.bodyAsText().contains("private provider data"))
                val limited = search("Limited")
                assertEquals(HttpStatusCode.TooManyRequests, limited.status)
                assertEquals("3", limited.headers[HttpHeaders.RetryAfter])
                assertEquals("maps_rate_limited", limited.body<ApiErrorResponse>().code)
                assertEquals(HttpStatusCode.TooManyRequests, search("Again").status)
                assertEquals(2, provider.requests.size)
            }
        }
    }

    @Test
    fun `default osm providers wire Photon and Overpass endpoints and explicit disabled selectors return 503`() {
        lateinit var fixtureBaseUrl: String
        MapProviderFixture { exchange, query ->
            when (exchange.requestURI.path) {
                "/api" -> exchange.reply(200, photonSearchFixture())

                "/reverse" -> exchange.reply(200, photonReverseFixture())

                "/api/interpreter" -> exchange.reply(200, overpassElementsFixture())

                "/w/api.php" -> when {
                    query["action"] == "wbgetentities" -> exchange.reply(
                        200,
                        """{"entities":{"Q300338":{"labels":{"en":{"value":"Cafe A Brasileira"}},"descriptions":{"en":{"value":"historic cafe in Chiado, Lisbon"}},"sitelinks":{"enwiki":{"title":"A Brasileira"},"ptwiki":{"title":"Café A Brasileira"},"frwiki":{"title":"A Brasileira"}}}}}""",
                    )

                    query["prop"]?.contains("imageinfo") == true -> exchange.reply(
                        200,
                        """
                        {"query":{"pages":{"1":{"title":"File:Cafe A Brasileira.jpg","imageinfo":[{
                            "mime":"image/jpeg",
                            "thumburl":"$fixtureBaseUrl/img/cafe.jpg",
                            "descriptionurl":"https://commons.wikimedia.org/wiki/File:Cafe_A_Brasileira.jpg",
                            "extmetadata":{
                                "Artist":{"value":"Test Photographer"},
                                "LicenseShortName":{"value":"CC BY-SA 4.0"}
                            }
                        }]}}}}
                        """.trimIndent(),
                    )

                    query["generator"] == "geosearch" || query["titles"]?.contains("Brasileira") == true -> exchange.reply(
                        200,
                        """
                        {"query":{"pages":{"1":{"title":"Cafe A Brasileira","extract":"Historic cafe in Chiado, Lisbon founded in 1905.","fullurl":"https://en.wikipedia.org/wiki/A_Brasileira","pageimage":"Cafe_A_Brasileira.jpg","thumbnail":{"source":"$fixtureBaseUrl/img/cafe.jpg"},"pageprops":{"wikibase_item":"Q300338"},"coordinates":[{"lat":38.7106,"lon":-9.1421}]}}}}
                        """.trimIndent(),
                    )

                    else -> exchange.reply(200, """{"query":{"pages":{}}}""")
                }

                "/api/v1/plan" -> exchange.reply(
                    200,
                    """
                    {"itineraries":[{"duration":1080,"transfers":0,"legs":[
                        {"mode":"WALK","duration":240,"distance":220.0,"from":{"name":"START","lat":38.7106,"lon":-9.1421},"to":{"name":"Baixa-Chiado","lat":38.7107,"lon":-9.1401}},
                        {"mode":"SUBWAY","duration":480,"routeShortName":"Verde","routeColor":"00a859","routeTextColor":"ffffff","headsign":"Telheiras","from":{"name":"Baixa-Chiado","lat":38.7107,"lon":-9.1401},"to":{"name":"Alameda","lat":38.7371,"lon":-9.1338},"intermediateStops":[{"name":"Rossio"},{"name":"Martim Moniz"},{"name":"Intendente"},{"name":"Anjos"},{"name":"Arroios"}]},
                        {"mode":"WALK","duration":360,"distance":310.0,"from":{"name":"Alameda","lat":38.7371,"lon":-9.1338},"to":{"name":"END","lat":38.7390,"lon":-9.1320}}
                    ]}]}
                    """.trimIndent(),
                )

                else -> exchange.reply(404)
            }
        }.use { osmFixture ->
            fixtureBaseUrl = osmFixture.url
            val osmConfig = config.copy(
                maps = MapConfig.fromEnv(
                    env = emptyMap(),
                    photonBaseUrl = osmFixture.url,
                    overpassBaseUrl = osmFixture.url,
                    wikipediaBaseUrl = osmFixture.url,
                    wikidataBaseUrl = osmFixture.url,
                    commonsBaseUrl = osmFixture.url,
                    transitousBaseUrl = osmFixture.url,
                ),
            )
            withIllucApp(osmConfig) { client ->
                val bearer = "Bearer ${login(client).token}"
                val cfg = client.get("/api/v1/maps/config") { header(HttpHeaders.Authorization, bearer) }.body<MapsConfig>()
                assertTrue(cfg.capabilities.placeEnrichment)
                assertTrue(cfg.capabilities.transitRouting)

                val transitResp = client.post("/api/v1/maps/transit") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        app.illuc.backend.maps.TransitRouteRequest(
                            from = app.illuc.backend.maps.TransitCoordinate(38.7106, -9.1421),
                            to = app.illuc.backend.maps.TransitCoordinate(38.7390, -9.1320),
                            departureDate = "2027-05-15",
                            departureTime = "10:00",
                            timeZone = "Europe/Lisbon",
                        ),
                    )
                }
                assertEquals(HttpStatusCode.OK, transitResp.status)
                val transitBody = transitResp.body<app.illuc.backend.maps.TransitRouteResponse>()
                assertEquals(1080.0, transitBody.route.durationSeconds)
                assertEquals(app.illuc.backend.maps.TransitScheduleType.TYPICAL, transitBody.route.scheduleType)
                assertEquals("Verde", transitBody.route.legs[1].line)
                assertEquals(6, transitBody.route.legs[1].stopCount)

                val samePointTransit = client.post("/api/v1/maps/transit") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        app.illuc.backend.maps.TransitRouteRequest(
                            from = app.illuc.backend.maps.TransitCoordinate(38.7106, -9.1421),
                            to = app.illuc.backend.maps.TransitCoordinate(38.7106, -9.1421),
                        ),
                    )
                }
                assertEquals(HttpStatusCode.UnprocessableEntity, samePointTransit.status)

                val badTimeTransit = client.post("/api/v1/maps/transit") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        app.illuc.backend.maps.TransitRouteRequest(
                            from = app.illuc.backend.maps.TransitCoordinate(38.7106, -9.1421),
                            to = app.illuc.backend.maps.TransitCoordinate(38.7390, -9.1320),
                            departureTime = "25:99",
                        ),
                    )
                }
                assertEquals(HttpStatusCode.BadRequest, badTimeTransit.status)

                val search = client.get("/api/v1/maps/geocode?q=Belem&latitude=38.70&longitude=-9.20") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.OK, search.status)
                assertEquals("Pastéis de Belém", search.body<MapSearchResponse>().results.first().name)

                val reverse = client.get("/api/v1/maps/reverse?latitude=38.7139&longitude=-9.1334") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.OK, reverse.status)
                assertEquals("Castelo de São Jorge", reverse.body<MapSearchResponse>().results.single().name)

                val places = client.get("/api/v1/maps/places?category=food&latitude=38.71&longitude=-9.14&radiusMeters=2000") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.OK, places.status)
                assertEquals("osm:node:101", places.body<MapSearchResponse>().results.first().metadata?.sourceId)

                val detail = client.get("/api/v1/maps/places/detail?sourceId=osm:node:101") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.OK, detail.status)
                val detailBody = detail.body<Location>()
                assertEquals("Cafe A Brasileira", detailBody.name)
                assertEquals("Historic cafe in Chiado, Lisbon founded in 1905.", detailBody.metadata?.enrichment?.summary)
                assertEquals("$fixtureBaseUrl/img/cafe.jpg", detailBody.metadata?.enrichment?.imageUrl)
                assertEquals("CC BY-SA 4.0", detailBody.metadata?.enrichment?.imageLicense)

                val missingParams = client.get("/api/v1/maps/places/detail") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.BadRequest, missingParams.status)

                val badDetail = client.get("/api/v1/maps/places/detail?sourceId=not-an-osm-id") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.NotFound, badDetail.status)

                val landmarks = client.get("/api/v1/maps/landmarks?west=-9.16&south=38.70&east=-9.12&north=38.73") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.OK, landmarks.status)
                val landmarkBody = landmarks.body<MapSearchResponse>()
                assertEquals("Cafe A Brasileira", landmarkBody.results.first().name)
                assertEquals("$fixtureBaseUrl/img/cafe.jpg", landmarkBody.results.first().metadata?.enrichment?.imageUrl)

                val missingLandmarkBounds = client.get("/api/v1/maps/landmarks") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.BadRequest, missingLandmarkBounds.status)

                val unauthLandmarks = client.get("/api/v1/maps/landmarks?west=-9.16&south=38.70&east=-9.12&north=38.73")
                assertEquals(HttpStatusCode.Unauthorized, unauthLandmarks.status)
            }

            withIllucApp(osmConfig) { client ->
                val bearer = "Bearer ${login(client).token}"
                val nearbyDetail = client.get("/api/v1/maps/places/detail?name=Cafe%20A%20Brasileira&latitude=38.7106&longitude=-9.1421") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.OK, nearbyDetail.status)
                val nearbyBody = nearbyDetail.body<Location>()
                assertEquals("osm:node:101", nearbyBody.metadata?.sourceId)
                assertEquals("Historic cafe in Chiado, Lisbon founded in 1905.", nearbyBody.metadata?.enrichment?.summary)
                assertEquals("$fixtureBaseUrl/img/cafe.jpg", nearbyBody.metadata?.enrichment?.imageUrl)
            }
        }

        val disabledConfig = config.copy(
            maps = MapConfig.fromEnv(
                mapOf(
                    "ILLUC_MAP_GEOCODER" to "disabled",
                    "ILLUC_MAP_PLACES" to "disabled",
                ),
            ),
        )
        withIllucApp(disabledConfig) { client ->
            val bearer = "Bearer ${login(client).token}"
            val cfg = client.get("/api/v1/maps/config") { header(HttpHeaders.Authorization, bearer) }.body<MapsConfig>()
            assertFalse(cfg.capabilities.geocoding)
            assertFalse(cfg.capabilities.places)
            assertFalse(cfg.capabilities.routing)

            val disabledGeocode = client.get("/api/v1/maps/geocode?q=Lisbon") {
                header(HttpHeaders.Authorization, bearer)
            }
            assertEquals(HttpStatusCode.ServiceUnavailable, disabledGeocode.status)
            assertEquals("maps_unavailable", disabledGeocode.body<ApiErrorResponse>().code)

            val disabledPlaces = client.get("/api/v1/maps/places?category=food&latitude=38.71&longitude=-9.14") {
                header(HttpHeaders.Authorization, bearer)
            }
            assertEquals(HttpStatusCode.ServiceUnavailable, disabledPlaces.status)
            assertEquals("maps_unavailable", disabledPlaces.body<ApiErrorResponse>().code)

            val disabledLandmarks = client.get("/api/v1/maps/landmarks?west=-9.16&south=38.70&east=-9.12&north=38.73") {
                header(HttpHeaders.Authorization, bearer)
            }
            assertEquals(HttpStatusCode.ServiceUnavailable, disabledLandmarks.status)
            assertEquals("maps_unavailable", disabledLandmarks.body<ApiErrorResponse>().code)
        }
    }
}
