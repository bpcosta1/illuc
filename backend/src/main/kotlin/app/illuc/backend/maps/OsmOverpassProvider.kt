package app.illuc.backend.maps

import app.illuc.backend.http.NotFoundException
import app.illuc.backend.itinerary.Location
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

internal class OsmOverpassProvider(
    private val endpoint: ProviderEndpoint,
    private val http: MapProviderHttp,
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
) : PlacesProvider {
    override suspend fun places(
        category: PlaceCategory?,
        query: String?,
        area: PlaceArea,
        limit: Int,
    ): List<Location> {
        val cappedLimit = limit.coerceIn(1, MAX_LIMIT)
        val areaFilter = formatAreaFilter(area)
        val sanitizedQuery = query?.let(::sanitizeOverpassRegex)
        if (query != null && sanitizedQuery == null) {
            return emptyList()
        }

        val nameFilter = if (sanitizedQuery != null) {
            """["name"~"$sanitizedQuery",i]"""
        } else {
            """["name"]"""
        }

        val selectors = if (category != null) {
            categorySelectors(category).map { tagFilter -> "nwr$tagFilter$nameFilter$areaFilter;" }
        } else {
            listOf("nwr$nameFilter$areaFilter;")
        }

        val overpassQuery = "[out:json][timeout:8];(${selectors.joinToString("")});out center tags $cappedLimit;"
        val response = http.postForm(
            endpoint = endpoint,
            path = "/api/interpreter",
            formParams = mapOf("data" to overpassQuery),
            cacheable = true,
            timeoutMillisOverride = timeoutMillis,
        )
        return parseElements(response, category, cappedLimit)
    }

    override suspend fun detail(sourceId: String): Location {
        val match = SOURCE_ID_REGEX.matchEntire(sourceId)
            ?: throw NotFoundException("Place details were not found.")
        val osmType = match.groupValues[1]
        val osmId = match.groupValues[2]
        val overpassQuery = "[out:json][timeout:8];$osmType($osmId);out center tags 1;"
        val response = http.postForm(
            endpoint = endpoint,
            path = "/api/interpreter",
            formParams = mapOf("data" to overpassQuery),
            cacheable = true,
            timeoutMillisOverride = timeoutMillis,
        )
        return parseElements(response, category = null, limit = 1).firstOrNull()
            ?: throw NotFoundException("Place details were not found.")
    }

    private fun formatAreaFilter(area: PlaceArea): String = when (area) {
        is PlaceArea.Circle -> {
            val radius = area.radiusMeters.coerceIn(1, MAX_CIRCLE_RADIUS_METERS)
            val lat = formatRounded(area.center.latitude, decimals = 3)
            val lon = formatRounded(area.center.longitude, decimals = 3)
            "(around:$radius,$lat,$lon)"
        }

        is PlaceArea.Bounds -> {
            val latSpan = area.north - area.south
            val lonSpan = area.east - area.west
            val (south, west, north, east) = if (latSpan > MAX_RAW_LAT_SPAN || lonSpan > MAX_RAW_LON_SPAN) {
                val centerLat = (area.south + area.north) / 2.0
                val centerLon = (area.west + area.east) / 2.0
                val halfLat = minOf(latSpan, CLAMPED_LAT_SPAN) / 2.0
                val halfLon = minOf(lonSpan, CLAMPED_LON_SPAN) / 2.0
                listOf(
                    (centerLat - halfLat).coerceIn(-90.0, 90.0),
                    (centerLon - halfLon).coerceIn(-180.0, 180.0),
                    (centerLat + halfLat).coerceIn(-90.0, 90.0),
                    (centerLon + halfLon).coerceIn(-180.0, 180.0),
                )
            } else {
                listOf(area.south, area.west, area.north, area.east)
            }
            val s = formatRounded(south, decimals = 3)
            val w = formatRounded(west, decimals = 3)
            val n = formatRounded(north, decimals = 3)
            val e = formatRounded(east, decimals = 3)
            "($s,$w,$n,$e)"
        }
    }

    private fun categorySelectors(category: PlaceCategory): List<String> = when (category) {
        PlaceCategory.FOOD -> listOf(
            """["amenity"~"^(restaurant|cafe|bar|pub|fast_food|bakery|ice_cream|biergarten|food_court)$"]""",
        )

        PlaceCategory.LODGING -> listOf(
            """["tourism"~"^(hotel|hostel|guest_house|motel|apartment|chalet|resort|camp_site)$"]""",
        )

        PlaceCategory.SIGHTS -> listOf(
            """["tourism"~"^(attraction|museum|gallery|viewpoint|artwork|theme_park|zoo|aquarium)$"]""",
            """["historic"~"^(monument|memorial|castle|ruins|archaeological_site|palace|cathedral|fort)$"]""",
        )

        PlaceCategory.SHOPPING -> listOf(
            """["shop"]""",
            """["amenity"="marketplace"]""",
        )

        PlaceCategory.TRANSPORT -> listOf(
            """["public_transport"~"^(station|stop_position|platform)$"]""",
            """["railway"~"^(station|halt|tram_stop|subway_entrance)$"]""",
            """["amenity"~"^(bus_station|ferry_terminal)$"]""",
            """["aeroway"="aerodrome"]""",
        )

        PlaceCategory.OUTDOORS -> listOf(
            """["leisure"~"^(park|garden|nature_reserve|playground|beach_resort)$"]""",
            """["natural"~"^(beach|peak|waterfall|wood|cliff|bay)$"]""",
        )
    }

    private fun parseElements(response: JsonObject, category: PlaceCategory?, limit: Int): List<Location> {
        val elements = response["elements"] as? JsonArray ?: throw upstreamError()
        val seen = HashSet<String>()
        return elements.asSequence().mapNotNull { raw ->
            val element = raw as? JsonObject ?: throw upstreamError()
            val type = element.string("type")?.takeIf { it in ALLOWED_OSM_TYPES } ?: return@mapNotNull null
            val id = (element["id"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 } ?: return@mapNotNull null
            val sourceId = "osm:$type:$id"
            if (!seen.add(sourceId)) return@mapNotNull null

            val (lat, lon) = if (type == "node") {
                element.number("lat") to element.number("lon")
            } else {
                val center = element.obj("center")
                center?.number("lat") to center?.number("lon")
            }
            if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite() || !Coordinates(lat, lon).isValid()) {
                return@mapNotNull null
            }

            val tags = element.obj("tags") ?: return@mapNotNull null
            val name = cleanText(tags.string("name:en") ?: tags.string("name"), 200) ?: return@mapNotNull null
            val street = cleanText(tags.string("addr:street"), 200)
            val houseNumber = cleanText(tags.string("addr:housenumber"), 40)
            val streetLine = listOfNotNull(street, houseNumber).joinToString(" ").ifEmpty { null }
            val city = cleanText(tags.string("addr:city"), 120)
            val address = cleanText(
                listOfNotNull(streetLine, city).distinct().joinToString(", "),
                max = 500,
            )
            val resolvedCategory = cleanText(
                CATEGORY_TAG_KEYS.firstNotNullOfOrNull { tags.string(it) } ?: category?.name?.lowercase(),
                max = 120,
            )

            Location(
                name = name,
                address = address,
                latitude = lat,
                longitude = lon,
                metadata = LocationMetadata(
                    category = resolvedCategory,
                    source = endpoint.source,
                    sourceId = sourceId,
                    attribution = ATTRIBUTION,
                ),
            )
        }.take(limit).toList()
    }

    companion object {
        internal const val DEFAULT_TIMEOUT_MILLIS = 9_000L
        private const val MAX_LIMIT = 30
        private const val MAX_CIRCLE_RADIUS_METERS = 5_000
        private const val MAX_RAW_LAT_SPAN = 0.25
        private const val MAX_RAW_LON_SPAN = 0.35
        private const val CLAMPED_LAT_SPAN = 0.12
        private const val CLAMPED_LON_SPAN = 0.18
        private val ALLOWED_OSM_TYPES = setOf("node", "way", "relation")
        private val SOURCE_ID_REGEX = Regex("^osm:(node|way|relation):([1-9][0-9]{0,14})$")
        private val REGEX_META_CHARS = setOf('.', '^', '$', '*', '+', '?', '(', ')', '[', ']', '{', '}', '|')
        private val CATEGORY_TAG_KEYS = listOf(
            "amenity",
            "tourism",
            "historic",
            "shop",
            "leisure",
            "natural",
            "public_transport",
            "railway",
            "aeroway",
        )
        private val ATTRIBUTION = listOf("© OpenStreetMap contributors")

        internal fun sanitizeOverpassRegex(raw: String): String? {
            val stripped = raw
                .filterNot { it.isISOControl() || it == '"' || it == '\\' }
                .trim()
                .ifEmpty { return null }
            val escaped = StringBuilder(stripped.length * 2)
            for (ch in stripped) {
                if (ch in REGEX_META_CHARS) {
                    escaped.append('\\')
                }
                escaped.append(ch)
            }
            return escaped.toString()
        }
    }
}

private fun JsonObject.obj(key: String) = this[key] as? JsonObject
private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.number(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull
