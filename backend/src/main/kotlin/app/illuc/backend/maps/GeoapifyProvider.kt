package app.illuc.backend.maps

import app.illuc.backend.http.MapsException
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.itinerary.Location
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import java.time.ZoneId

internal interface GeocodingProvider {
    suspend fun search(
        query: String,
        bias: Coordinates?,
        limit: Int,
        autocomplete: Boolean,
        bounds: PlaceArea.Bounds? = null,
    ): List<Location>
    suspend fun reverse(point: Coordinates, limit: Int): List<Location>
}

internal interface PlacesProvider {
    suspend fun places(category: PlaceCategory?, query: String?, area: PlaceArea, limit: Int): List<Location>
    suspend fun explore(area: PlaceArea.Circle): ExplorePlaceDiscovery
    suspend fun detail(sourceId: String): Location
    suspend fun detailWithHints(sourceId: String): DetailedPlace = DetailedPlace(detail(sourceId))
    suspend fun lookupNearby(name: String, point: Coordinates): DetailedPlace? = null
    suspend fun discoverLandmarkCandidates(bounds: PlaceArea.Bounds): List<LandmarkCandidate> = emptyList()
}

internal interface RoutingProvider {
    suspend fun route(mode: RouteMode, points: List<Coordinates>, order: List<Int>): CalculatedRoute
}

internal class GeoapifyProvider(
    private val endpoint: ProviderEndpoint,
    private val http: MapProviderHttp,
) : GeocodingProvider,
    PlacesProvider,
    RoutingProvider {
    override suspend fun search(
        query: String,
        bias: Coordinates?,
        limit: Int,
        autocomplete: Boolean,
        bounds: PlaceArea.Bounds?,
    ): List<Location> {
        val path = if (autocomplete) "/v1/geocode/autocomplete" else "/v1/geocode/search"
        val params = linkedMapOf(
            "text" to query,
            "limit" to limit.toString(),
            "format" to "geojson",
            "bias" to (bias?.let { "proximity:${it.lonLat()}" } ?: "countrycode:none"),
        )
        if (bounds != null) {
            params["filter"] = "rect:${bounds.west},${bounds.south},${bounds.east},${bounds.north}"
        }
        return locations(http.get(endpoint, path, params, cacheable = true), limit)
    }

    override suspend fun reverse(point: Coordinates, limit: Int): List<Location> {
        val params = mapOf(
            "lat" to point.latitude.toString(),
            "lon" to point.longitude.toString(),
            "limit" to limit.toString(),
            "format" to "geojson",
        )
        return locations(http.get(endpoint, "/v1/geocode/reverse", params, cacheable = true), limit)
    }

    override suspend fun explore(area: PlaceArea.Circle): ExplorePlaceDiscovery {
        var partial = false
        suspend fun lookup(category: PlaceCategory?, limit: Int) = try {
            places(category, null, area, limit)
        } catch (_: MapsException) {
            partial = true
            emptyList()
        }
        val candidates = lookup(null, 30) + lookup(PlaceCategory.FOOD, 12)
        return ExplorePlaceDiscovery(candidates, partial)
    }

    override suspend fun places(category: PlaceCategory?, query: String?, area: PlaceArea, limit: Int): List<Location> {
        val categories = category?.upstream ?: PlaceCategory.entries.joinToString(",") { it.upstream }
        val params = mutableMapOf("categories" to categories, "limit" to limit.toString())
        when (area) {
            is PlaceArea.Circle -> {
                params["filter"] = "circle:${area.center.lonLat()},${area.radiusMeters}"
                params["bias"] = "proximity:${area.center.lonLat()}"
            }

            is PlaceArea.Bounds -> params["filter"] = "rect:${area.west},${area.south},${area.east},${area.north}"
        }
        query?.let { params["name"] = it }
        return locations(http.get(endpoint, "/v2/places", params, cacheable = true), limit)
    }

    override suspend fun detail(sourceId: String): Location = detailWithHints(sourceId).location

    override suspend fun detailWithHints(sourceId: String): DetailedPlace {
        val result = http.get(
            endpoint,
            "/v2/place-details",
            mapOf("id" to sourceId, "features" to "details"),
            cacheable = true,
            missing = { NotFoundException("Place details were not found.") },
        )
        return detailedLocations(result, 1).firstOrNull() ?: throw NotFoundException("Place details were not found.")
    }

    override suspend fun lookupNearby(name: String, point: Coordinates): DetailedPlace? {
        val categories = PlaceCategory.entries.joinToString(",") { it.upstream }
        val params = mapOf(
            "categories" to categories,
            "name" to name,
            "filter" to "circle:${point.lonLat()},250",
            "bias" to "proximity:${point.lonLat()}",
            "limit" to "5",
        )
        val candidates = detailedLocations(http.get(endpoint, "/v2/places", params, cacheable = true), 5)
        val matched = candidates.firstOrNull { candidate ->
            WikimediaPlaceEnricher.matchesLandmarkName(name, candidate.location.name)
        } ?: return null
        val sourceId = matched.location.metadata?.sourceId ?: return matched
        return try {
            detailWithHints(sourceId)
        } catch (_: Exception) {
            matched
        }
    }

    override suspend fun discoverLandmarkCandidates(bounds: PlaceArea.Bounds): List<LandmarkCandidate> {
        val params = mapOf(
            "categories" to "tourism.sights,tourism.attraction,entertainment.museum,building.historic,leisure.park",
            "conditions" to "named",
            "filter" to "rect:${bounds.west},${bounds.south},${bounds.east},${bounds.north}",
            "limit" to "50",
        )
        val candidates = detailedLocations(http.get(endpoint, "/v2/places", params, cacheable = true), 50)
        return candidates.mapNotNull { detailed ->
            val wikidataId = detailed.hints.wikidataId ?: return@mapNotNull null
            val category = detailed.location.metadata?.category?.lowercase().orEmpty()
            val isSquare = category.contains("square") || category.contains("plaza")
            val isMajorAttraction = category.contains("attraction") ||
                category.contains("viewpoint") ||
                category.contains("museum") ||
                category.contains("monument") ||
                category.contains("tower")
            val prior = (if (detailed.hints.wikipediaTag != null) 50 else 0) +
                (if (isMajorAttraction) 30 else 15) +
                (if (isSquare) 25 else 0)
            LandmarkCandidate(
                wikidataId = wikidataId,
                detailed = detailed,
                priorScore = prior,
                isSquare = isSquare,
                isMajorAttraction = isMajorAttraction,
            )
        }
    }

    override suspend fun route(mode: RouteMode, points: List<Coordinates>, order: List<Int>): CalculatedRoute {
        val response = http.get(
            endpoint,
            "/v1/routing",
            mapOf(
                "waypoints" to order.joinToString("|") { "${points[it].latitude},${points[it].longitude}" },
                "mode" to mode.upstream,
                "format" to "geojson",
                "units" to "metric",
                "intermediate_waypoint_mode" to "stopover",
                "optimize_stops" to "false",
            ),
            cacheable = false,
            missing = ::routeNotFound,
            missingStatuses = setOf(400, 404, 422),
        )
        val feature = response.features().firstOrNull() ?: throw routeNotFound()
        val properties = feature.obj("properties") ?: throw upstreamError()
        val geometry = feature.obj("geometry") ?: throw upstreamError()
        if (geometry.string("type") != "MultiLineString") throw upstreamError()
        val lines = geometry.array("coordinates") ?: throw upstreamError()
        val legs = properties.array("legs") ?: throw upstreamError()
        if (lines.size != order.size - 1 || legs.size != lines.size) throw upstreamError()

        var positionCount = 0
        val coordinates = lines.map { line ->
            val positions = (line as? JsonArray) ?: throw upstreamError()
            positionCount += positions.size
            if (positions.size < 2 || positionCount > 30_000) throw upstreamError()
            positions.map { raw ->
                val position = raw as? JsonArray ?: throw upstreamError()
                if (position.size != 2) throw upstreamError()
                val lon = (position[0] as? JsonPrimitive)?.doubleOrNull ?: throw upstreamError()
                val lat = (position[1] as? JsonPrimitive)?.doubleOrNull ?: throw upstreamError()
                if (!Coordinates(lat, lon).isValid()) throw upstreamError()
                listOf(lon, lat)
            }
        }
        val routeLegs = legs.mapIndexed { index, raw ->
            val leg = raw as? JsonObject ?: throw upstreamError()
            RouteLeg(order[index], order[index + 1], leg.measure("distance"), leg.measure("time"))
        }
        return CalculatedRoute(
            order = order,
            geometry = MultiLineGeometry(coordinates),
            legs = routeLegs,
            attribution = attribution(properties),
            distanceMeters = properties.measure("distance"),
            durationSeconds = properties.measure("time"),
        )
    }

    private fun locations(response: JsonObject, limit: Int): List<Location> = detailedLocations(response, limit).map { it.location }

    private fun detailedLocations(response: JsonObject, limit: Int): List<DetailedPlace> = response.features().asSequence().mapNotNull { feature ->
        val props = feature.obj("properties") ?: throw upstreamError()
        val point = feature.obj("geometry")?.takeIf { it.string("type") == "Point" }?.array("coordinates")
        val lon = props.number("lon") ?: (point?.getOrNull(0) as? JsonPrimitive)?.doubleOrNull
        val lat = props.number("lat") ?: (point?.getOrNull(1) as? JsonPrimitive)?.doubleOrNull
        if (lat == null || lon == null || !Coordinates(lat, lon).isValid()) return@mapNotNull null
        val address = safeText(props.string("formatted"), 500)
        val name = safeText(props.string("name") ?: props.string("address_line1"), 200)
            ?: address?.take(200) ?: return@mapNotNull null
        val timeZone = props.obj("timezone")?.string("name")?.takeIf { it in zoneIds }
        val category = selectGeoapifyCategory(props.array("categories"))
            ?: props.string("result_type")
        val (enrichment, hints) = extractGeoapifyEnrichment(props)
        DetailedPlace(
            location = Location(
                name = name,
                address = address,
                latitude = lat,
                longitude = lon,
                metadata = LocationMetadata(
                    category = safeText(category, 120),
                    timeZone = safeText(timeZone, 100),
                    source = endpoint.source,
                    sourceId = safeText(props.string("place_id"), 2048, truncate = false),
                    attribution = attribution(props),
                    enrichment = enrichment,
                ),
            ),
            hints = hints,
        )
    }.take(limit).toList()

    private fun extractGeoapifyEnrichment(props: JsonObject): Pair<PlaceEnrichment?, PlaceEnrichmentHints> {
        val rawOsm = props.obj("datasource")?.obj("raw")
        val (rawEnrichment, rawHints) = rawOsm?.let { PlaceTagParser.extractFromOsmTags(it, endpoint.apiKey) }
            ?: (null to PlaceEnrichmentHints())

        val wikiAndMedia = props.obj("wiki_and_media")
        val wikidataId = PlaceTagParser.normalizeWikidataId(wikiAndMedia?.string("wikidata")) ?: rawHints.wikidataId
        val wikipediaTag = PlaceTagParser.normalizeWikipediaTag(wikiAndMedia?.string("wikipedia")) ?: rawHints.wikipediaTag
        val commonsFile = PlaceTagParser.normalizeCommonsFile(wikiAndMedia?.string("image")) ?: rawHints.wikimediaCommons

        val wheelchairFlag = (props.obj("facilities")?.get("wheelchair") as? JsonPrimitive)?.booleanOrNull
        val wheelchair = rawEnrichment?.wheelchair ?: when (wheelchairFlag) {
            true -> "yes"
            false -> "no"
            null -> null
        }

        val enrichment = PlaceEnrichment(
            summary = rawEnrichment?.summary,
            wikidataId = wikidataId ?: rawEnrichment?.wikidataId,
            website = PlaceTagParser.normalizeWebsite(props.string("website"), endpoint.apiKey) ?: rawEnrichment?.website,
            phone = safeText(props.obj("contact")?.string("phone"), 64) ?: rawEnrichment?.phone,
            openingHours = safeText(props.string("opening_hours"), 300) ?: rawEnrichment?.openingHours,
            cuisine = PlaceTagParser.normalizeCuisine(props.obj("catering")?.string("cuisine"), endpoint.apiKey) ?: rawEnrichment?.cuisine,
            fee = rawEnrichment?.fee,
            wheelchair = wheelchair,
        ).takeUnless { it.isEmpty() }

        return enrichment to PlaceEnrichmentHints(
            wikidataId = wikidataId,
            wikipediaTag = wikipediaTag,
            wikimediaCommons = commonsFile,
        )
    }

    private fun attribution(props: JsonObject): List<String> {
        val source = props.obj("datasource")?.string("attribution")
        val sources = props.array("datasources")?.mapNotNull { (it as? JsonObject)?.string("attribution") }.orEmpty()
        val labels = (listOfNotNull(source) + sources).mapNotNull { safeText(it, 300) }.distinct()
        return if (endpoint.apiKey != null) {
            (listOf("Powered by Geoapify") + labels.ifEmpty { listOf("© OpenStreetMap contributors") }).take(8)
        } else {
            labels.ifEmpty { listOf("Local map provider") }.take(8)
        }
    }

    private fun safeText(text: String?, max: Int, truncate: Boolean = true): String? {
        val value = text?.trim()?.takeIf { it.isNotEmpty() && it.none(Char::isISOControl) } ?: return null
        if (endpoint.apiKey?.let { value.contains(it) } == true) return null
        return if (truncate) value.take(max) else value.takeIf { it.length <= max }
    }

    private fun selectGeoapifyCategory(categories: JsonArray?): String? {
        val values = categories
            ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        if (values.isEmpty()) return null
        val nonAttribute = values.filterNot { cat ->
            val root = cat.substringBefore('.')
            root in ATTRIBUTE_CATEGORY_PREFIXES
        }
        val pool = nonAttribute.ifEmpty { values }
        val specific = pool.filterNot { it == "building" || it == "named" || it == "access" }
        return (specific.lastOrNull() ?: pool.lastOrNull())
            ?.substringAfterLast('.')
            ?.replace('_', ' ')
            ?.replaceFirstChar { it.uppercaseChar() }
    }

    companion object {
        private val zoneIds = ZoneId.getAvailableZoneIds()
        private val ATTRIBUTE_CATEGORY_PREFIXES = setOf(
            "wheelchair",
            "internet_access",
            "dogs",
            "vegetarian",
            "vegan",
            "halal",
            "kosher",
            "fee",
            "no_fee",
            "access",
            "access_limited",
            "named",
            "populated_place",
        )
    }
}

private fun JsonObject.obj(key: String) = this[key] as? JsonObject
private fun JsonObject.array(key: String) = this[key] as? JsonArray
private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.number(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull
private fun JsonObject.measure(key: String) = number(key)?.takeIf { it.isFinite() && it >= 0 } ?: throw upstreamError()
private fun JsonObject.features(): List<JsonObject> {
    if (string("type") != "FeatureCollection") throw upstreamError()
    return (array("features") ?: throw upstreamError()).map { it as? JsonObject ?: throw upstreamError() }
}
