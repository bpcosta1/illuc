package app.illuc.backend.maps

import app.illuc.backend.AppJson
import app.illuc.backend.auth.currentSession
import app.illuc.backend.http.MapsException
import app.illuc.backend.http.Validation
import app.illuc.backend.trips.TripService
import app.illuc.backend.trips.TripSnapshot
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray

internal fun Route.mapRoutes(maps: MapService, saved: SavedMapsService, trips: TripService) {
    route("/maps") {
        get("/config") {
            call.privateMapsResponse()
            call.respond(maps.config)
        }
        get("/geocode") { call.search(maps, autocomplete = false) }
        get("/autocomplete") { call.search(maps, autocomplete = true) }
        get("/reverse") {
            call.privateMapsResponse()
            val point = call.coordinates("latitude", "longitude") ?: invalidMapField("coordinates", "Provide latitude and longitude.")
            val limit = call.integer("limit", 1, 5)
            val geocoder = maps.geocoder ?: throw mapsUnavailable()
            maps.checkBudget(call.currentSession().id)
            call.respond(MapSearchResponse(geocoder.reverse(point, limit)))
        }
        get("/places") {
            call.privateMapsResponse()
            val search = call.text("q", 2, 160)
            val category = call.query("category")?.let { value ->
                PlaceCategory.entries.firstOrNull { it.name.lowercase() == value }
                    ?: invalidMapField("category", "Choose a supported place category.")
            }
            if (category == null && search == null) invalidMapField("category", "Provide a category or search term.")
            val area = call.placeArea()
            val limit = call.integer("limit", 8, 20)
            val places = maps.places ?: throw mapsUnavailable()
            maps.checkBudget(call.currentSession().id)
            call.respond(MapSearchResponse(places.places(category, search, area, limit)))
        }
        get("/places/detail") {
            call.privateMapsResponse()
            val id = call.text("sourceId", 1, 2048)
            val name = call.text("name", 1, 200)
            val point = call.coordinates("latitude", "longitude")
            if (id == null && (name == null || point == null)) {
                invalidMapField("sourceId", "Provide a place sourceId, or provide name with latitude and longitude.")
            }
            call.respond(maps.placeDetail(id, name, point, call.currentSession().id))
        }
        get("/landmarks") {
            call.privateMapsResponse()
            val bounds = call.optionalBounds() ?: invalidMapField("bounds", "Provide west, south, east, and north bounds.")
            val limit = call.integer("limit", 16, 24)
            call.respond(MapSearchResponse(maps.discoverLandmarks(bounds, limit, call.currentSession().id)))
        }
        post("/transit") {
            call.privateMapsResponse()
            val session = call.currentSession()
            call.respond(maps.previewTransit(call.receiveMapBody(), session.id))
        }
    }

    post("/routes") {
        call.privateMapsResponse()
        val session = call.currentSession()
        val calculated = maps.calculate(call.receiveMapBody<RouteRequest>(), session.id, session.userId)
        call.respond(calculated.response)
    }

    route("/trips/{tripId}") {
        route("/saved-places") {
            get {
                call.privateMapsResponse()
                call.respond(saved.listPlaces(call.tripId(), call.currentSession().userId))
            }
            post {
                val result = saved.writePlace(call.tripId(), call.currentSession().userId, null, call.receiveMapBody())
                call.respondMutation(HttpStatusCode.Created, result.snapshot, result)
            }
            route("/{placeId}") {
                get {
                    call.privateMapsResponse()
                    call.respond(saved.getPlace(call.tripId(), call.currentSession().userId, Validation.parseUuidPathParam(call, "placeId")))
                }
                put {
                    val result = saved.writePlace(
                        call.tripId(),
                        call.currentSession().userId,
                        Validation.parseUuidPathParam(call, "placeId"),
                        call.receiveMapBody(),
                    )
                    call.respondMutation(HttpStatusCode.OK, result.snapshot, result)
                }
                delete {
                    val snapshot = saved.deletePlace(
                        call.tripId(),
                        call.currentSession().userId,
                        Validation.parseUuidPathParam(call, "placeId"),
                        Validation.parseExpectedRevisionFromDelete(call),
                    )
                    call.respondMutation(HttpStatusCode.OK, snapshot, snapshot)
                }
                post("/add-to-itinerary") {
                    val result = trips.addSavedPlaceToItinerary(
                        call.tripId(),
                        call.currentSession().userId,
                        Validation.parseUuidPathParam(call, "placeId"),
                        call.receiveMapBody(),
                    )
                    call.respondMutation(HttpStatusCode.Created, result.snapshot, result)
                }
            }
        }

        route("/saved-routes") {
            get {
                call.privateMapsResponse()
                call.respond(saved.listRoutes(call.tripId(), call.currentSession().userId))
            }
            post {
                val session = call.currentSession()
                val result = saved.saveRoute(call.tripId(), session.userId, call.receiveMapBody(), session.id)
                call.respondMutation(HttpStatusCode.Created, result.snapshot, result)
            }
            route("/{routeId}") {
                get {
                    call.privateMapsResponse()
                    call.respond(saved.getRoute(call.tripId(), call.currentSession().userId, Validation.parseUuidPathParam(call, "routeId")))
                }
                delete {
                    val snapshot = saved.deleteRoute(
                        call.tripId(),
                        call.currentSession().userId,
                        Validation.parseUuidPathParam(call, "routeId"),
                        Validation.parseExpectedRevisionFromDelete(call),
                    )
                    call.respondMutation(HttpStatusCode.OK, snapshot, snapshot)
                }
            }
        }
    }
}

private suspend fun ApplicationCall.search(maps: MapService, autocomplete: Boolean) {
    privateMapsResponse()
    val search = text("q", 2, 160) ?: invalidMapField("q", "Provide a search term.")
    val bias = coordinates("latitude", "longitude")
    val bounds = optionalBounds()
    val limit = integer("limit", 8, 20)
    val results = maps.searchLocations(
        query = search,
        bias = bias,
        bounds = bounds,
        limit = limit,
        autocomplete = autocomplete,
        sessionId = currentSession().id,
    )
    respond(MapSearchResponse(results))
}

private fun ApplicationCall.optionalBounds(): PlaceArea.Bounds? {
    val fields = listOf("west", "south", "east", "north")
    if (fields.none { query(it) != null }) return null
    val (west, south, east, north) = fields.map { decimal(it) ?: invalidMapField(it, "All four bounds are required.") }
    if (!Coordinates(south, west).isValid() || !Coordinates(north, east).isValid() ||
        east - west <= 0 || east - west > 5 || north - south <= 0 || north - south > 5
    ) {
        invalidMapField("bounds", "Use valid coordinates with positive spans up to 5 degrees per axis.")
    }
    return PlaceArea.Bounds(west, south, east, north)
}

private fun ApplicationCall.placeArea(): PlaceArea {
    val center = coordinates("latitude", "longitude")
    val bounds = optionalBounds()
    if (bounds != null) {
        if (center != null || query("radiusMeters") != null) {
            invalidMapField("bounds", "Choose either bounds or a circle.")
        }
        return bounds
    }
    return PlaceArea.Circle(
        center ?: invalidMapField("coordinates", "Provide a circle center or bounds."),
        integer("radiusMeters", 2000, 25_000),
    )
}

private fun ApplicationCall.tripId() = Validation.parseUuidPathParam(this, "tripId")

private fun ApplicationCall.coordinates(lat: String, lon: String): Coordinates? {
    val latitude = decimal(lat)
    val longitude = decimal(lon)
    if (latitude == null && longitude == null) return null
    return requiredCoordinates(latitude, longitude, "coordinates")
}

private fun ApplicationCall.decimal(field: String): Double? = query(field)?.let { it.toDoubleOrNull()?.takeIf(Double::isFinite) ?: invalidMapField(field, "Provide a finite number.") }

private fun ApplicationCall.integer(field: String, default: Int, max: Int): Int = query(field)?.let { it.toIntOrNull()?.takeIf { value -> value in 1..max } ?: invalidMapField(field, "Must be an integer between 1 and $max.") }
    ?: default

private fun ApplicationCall.query(field: String): String? {
    val values = request.queryParameters.getAll(field) ?: return null
    if (values.size != 1) invalidMapField(field, "Provide a single value.")
    return values.single().trim()
}

private fun ApplicationCall.text(field: String, min: Int, max: Int): String? = query(field)?.also {
    if (it.length !in min..max || it.any(Char::isISOControl)) {
        invalidMapField(field, "Provide $min to $max characters without control characters.")
    }
}

private fun ApplicationCall.privateMapsResponse() {
    response.header(HttpHeaders.CacheControl, "private, no-store")
}

private suspend inline fun <reified T : Any> ApplicationCall.respondMutation(status: HttpStatusCode, snapshot: TripSnapshot, body: T) {
    privateMapsResponse()
    response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
    respond(status, body)
}

private suspend inline fun <reified T> ApplicationCall.receiveMapBody(): T {
    if (request.contentType().withoutParameters() != ContentType.Application.Json) {
        throw MapsException(HttpStatusCode.UnsupportedMediaType, "unsupported_media_type", "Content-Type must be application/json.")
    }
    val bodyLimit = 64 * 1024L
    val body = receiveChannel().readBuffer(bodyLimit + 1).readByteArray()
    if (body.size > bodyLimit) {
        throw MapsException(HttpStatusCode.PayloadTooLarge, "payload_too_large", "JSON body must be at most 64 KiB.")
    }
    return AppJson.decodeFromString(body.decodeToString())
}
