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
        return parseDetailedElements(response, category, cappedLimit).map { it.location }
    }

    override suspend fun detail(sourceId: String): Location = detailWithHints(sourceId).location

    override suspend fun detailWithHints(sourceId: String): DetailedPlace {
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
        return parseDetailedElements(response, category = null, limit = 1).firstOrNull()
            ?: throw NotFoundException("Place details were not found.")
    }

    override suspend fun lookupNearby(name: String, point: Coordinates): DetailedPlace? {
        val sanitized = sanitizeOverpassRegex(name) ?: return null
        val lat = formatRounded(point.latitude, decimals = 4)
        val lon = formatRounded(point.longitude, decimals = 4)
        val overpassQuery =
            """[out:json][timeout:8];(nwr["name"~"$sanitized",i](around:$NEARBY_LOOKUP_RADIUS_METERS,$lat,$lon);nwr["name:en"~"$sanitized",i](around:$NEARBY_LOOKUP_RADIUS_METERS,$lat,$lon););out center tags 8;"""
        val response = http.postForm(
            endpoint = endpoint,
            path = "/api/interpreter",
            formParams = mapOf("data" to overpassQuery),
            cacheable = true,
            timeoutMillisOverride = timeoutMillis,
        )
        val candidates = parseDetailedElements(response, category = null, limit = 8)
        if (candidates.isEmpty()) return null
        val targetNorm = WikimediaPlaceEnricher.normalizeForMatch(name)
        return candidates
            .filter { candidate ->
                WikimediaPlaceEnricher.matchesLandmarkName(name, candidate.location.name)
            }
            .minByOrNull { candidate ->
                val exactPenalty = if (WikimediaPlaceEnricher.normalizeForMatch(candidate.location.name) == targetNorm) 0.0 else 1.0
                val wikiBonus = if (candidate.hints.wikidataId != null || candidate.hints.wikipediaTag != null) 0.0 else 0.2
                val latDiff = (candidate.location.latitude ?: point.latitude) - point.latitude
                val lonDiff = (candidate.location.longitude ?: point.longitude) - point.longitude
                exactPenalty + wikiBonus + (latDiff * latDiff + lonDiff * lonDiff)
            }
    }

    override suspend fun discoverLandmarkCandidates(bounds: PlaceArea.Bounds): List<LandmarkCandidate> {
        val clamped = clampLandmarkBounds(bounds)
        val areaFilter = "(${formatRounded(clamped.south, 2)},${formatRounded(clamped.west, 2)},${formatRounded(clamped.north, 2)},${formatRounded(clamped.east, 2)})"
        val overpassQuery = buildString {
            append("[out:json][timeout:8];(")
            append("""nwr["wikidata"]["tourism"~"^(attraction|museum|gallery|viewpoint|zoo|aquarium|theme_park)$"]$areaFilter;""")
            append("""nwr["wikidata"]["historic"~"^(monument|castle|palace|cathedral|fort|ruins|landmark)$"]$areaFilter;""")
            append("""wr["wikidata"]["historic"="memorial"]$areaFilter;""")
            append("""nwr["wikidata"]["place"="square"]$areaFilter;""")
            append("""nwr["wikidata"]["man_made"~"^(tower|bridge|lighthouse|observatory)$"]$areaFilter;""")
            append("""nwr["wikidata"]["building"~"^(skyscraper|cathedral|museum|stadium|train_station|tower|palace|castle)$"]$areaFilter;""")
            append("""nwr["wikidata"]["building"]["height"~"^([2-9][0-9]{2}|[1-9][0-9]{3})"]$areaFilter;""")
            append("""wr["wikidata"]["wikipedia"]["leisure"~"^(park|garden|stadium)$"]$areaFilter;""")
            append(");out center tags;")
        }
        val response = http.postForm(
            endpoint = endpoint,
            path = "/api/interpreter",
            formParams = mapOf("data" to overpassQuery),
            cacheable = true,
            timeoutMillisOverride = timeoutMillis,
        )
        return parseLandmarkCandidates(response, clamped)
    }

    private fun clampLandmarkBounds(bounds: PlaceArea.Bounds): PlaceArea.Bounds {
        val latSpan = bounds.north - bounds.south
        val lonSpan = bounds.east - bounds.west
        if (latSpan <= MAX_LANDMARK_LAT_SPAN && lonSpan <= MAX_LANDMARK_LON_SPAN) {
            return bounds
        }
        val centerLat = (bounds.south + bounds.north) / 2.0
        val centerLon = (bounds.west + bounds.east) / 2.0
        val halfLat = minOf(latSpan, MAX_LANDMARK_LAT_SPAN) / 2.0
        val halfLon = minOf(lonSpan, MAX_LANDMARK_LON_SPAN) / 2.0
        return PlaceArea.Bounds(
            west = (centerLon - halfLon).coerceIn(-180.0, 180.0),
            south = (centerLat - halfLat).coerceIn(-90.0, 90.0),
            east = (centerLon + halfLon).coerceIn(-180.0, 180.0),
            north = (centerLat + halfLat).coerceIn(-90.0, 90.0),
        )
    }

    private fun parseLandmarkCandidates(response: JsonObject, bounds: PlaceArea.Bounds): List<LandmarkCandidate> {
        val elements = response["elements"] as? JsonArray ?: throw upstreamError()
        val byWikidata = LinkedHashMap<String, LandmarkCandidate>()

        for (raw in elements) {
            val element = raw as? JsonObject ?: continue
            val type = element.string("type")?.takeIf { it in ALLOWED_OSM_TYPES } ?: continue
            val id = (element["id"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 } ?: continue
            val (lat, lon) = if (type == "node") {
                element.number("lat") to element.number("lon")
            } else {
                val center = element.obj("center")
                center?.number("lat") to center?.number("lon")
            }
            if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite() || !Coordinates(lat, lon).isValid()) {
                continue
            }
            val tags = element.obj("tags") ?: continue
            val name = cleanText(tags.string("name:en") ?: tags.string("name"), 200) ?: continue
            val (enrichment, hints) = PlaceTagParser.extractFromOsmTags(tags)
            val wikidataId = hints.wikidataId ?: continue

            val tourism = tags.string("tourism")
            val historic = tags.string("historic")
            val place = tags.string("place")
            val building = tags.string("building")
            val manMade = tags.string("man_made")
            val leisure = tags.string("leisure")
            val heightMeters = parseHeightMeters(tags.string("height"))

            val isSquare = place == "square"
            val isMajorAttraction = tourism in MAJOR_TOURISM_TAGS
            var prior = 0
            if (hints.wikipediaTag != null) prior += 50
            if (type != "node") prior += 15
            if (tourism in MAJOR_TOURISM_TAGS) {
                prior += 30
            } else if (tourism == "gallery") {
                prior += 10
            }
            if (tourism == "viewpoint") prior += 15
            if (isSquare) prior += 30
            if (historic in MAJOR_HISTORIC_TAGS) {
                prior += 20
            } else if (historic == "memorial") {
                prior += 5
            }
            if (building in MAJOR_BUILDING_TAGS) prior += 25
            if (manMade in MAJOR_MAN_MADE_TAGS) prior += 20
            if (leisure in MAJOR_LEISURE_TAGS) prior += if (hints.wikipediaTag != null) 25 else 15
            if (heightMeters != null && heightMeters >= 200.0) {
                prior += 30
            } else if (heightMeters != null && heightMeters >= 120.0) {
                prior += 15
            }

            val resolvedCategory = cleanText(
                LANDMARK_CATEGORY_TAG_KEYS.firstNotNullOfOrNull { tags.string(it) },
                max = 120,
            )
            val street = cleanText(tags.string("addr:street"), 200)
            val houseNumber = cleanText(tags.string("addr:housenumber"), 40)
            val streetLine = listOfNotNull(street, houseNumber).joinToString(" ").ifEmpty { null }
            val city = cleanText(tags.string("addr:city"), 120)
            val address = cleanText(listOfNotNull(streetLine, city).distinct().joinToString(", "), max = 500)

            val candidate = LandmarkCandidate(
                wikidataId = wikidataId,
                detailed = DetailedPlace(
                    location = Location(
                        name = name,
                        address = address,
                        latitude = lat,
                        longitude = lon,
                        metadata = LocationMetadata(
                            category = resolvedCategory,
                            source = endpoint.source,
                            sourceId = "osm:$type:$id",
                            attribution = ATTRIBUTION,
                            enrichment = enrichment,
                        ),
                    ),
                    hints = hints,
                ),
                priorScore = prior,
                isSquare = isSquare,
                isMajorAttraction = isMajorAttraction,
            )

            val existing = byWikidata[wikidataId]
            if (existing == null) {
                byWikidata[wikidataId] = candidate
            } else if (candidate.priorScore > existing.priorScore) {
                byWikidata[wikidataId] = candidate.copy(
                    isSquare = candidate.isSquare || existing.isSquare,
                    isMajorAttraction = candidate.isMajorAttraction || existing.isMajorAttraction,
                )
            } else {
                byWikidata[wikidataId] = existing.copy(
                    isSquare = existing.isSquare || candidate.isSquare,
                    isMajorAttraction = existing.isMajorAttraction || candidate.isMajorAttraction,
                )
            }
        }

        val sorted = byWikidata.values.sortedByDescending { it.priorScore }
        if (sorted.size <= MAX_LANDMARK_CANDIDATES) return sorted

        val selected = LinkedHashMap<String, LandmarkCandidate>(MAX_LANDMARK_CANDIDATES)
        for (candidate in sorted.take(GLOBAL_PRIOR_SLOTS)) {
            selected[candidate.wikidataId] = candidate
        }
        val remaining = sorted.drop(GLOBAL_PRIOR_SLOTS)
        val latSpan = (bounds.north - bounds.south).coerceAtLeast(1e-6)
        val lonSpan = (bounds.east - bounds.west).coerceAtLeast(1e-6)
        val buckets = Array(9) { ArrayDeque<LandmarkCandidate>() }
        for (candidate in remaining) {
            val lat = candidate.detailed.location.latitude ?: continue
            val lon = candidate.detailed.location.longitude ?: continue
            val row = (((lat - bounds.south) / latSpan) * 3.0).toInt().coerceIn(0, 2)
            val col = (((lon - bounds.west) / lonSpan) * 3.0).toInt().coerceIn(0, 2)
            buckets[row * 3 + col].addLast(candidate)
        }
        var madeProgress = true
        while (selected.size < MAX_LANDMARK_CANDIDATES && madeProgress) {
            madeProgress = false
            for (bucket in buckets) {
                if (selected.size >= MAX_LANDMARK_CANDIDATES) break
                val next = bucket.removeFirstOrNull() ?: continue
                selected.putIfAbsent(next.wikidataId, next)
                madeProgress = true
            }
        }
        return selected.values.toList()
    }

    private fun parseHeightMeters(raw: String?): Double? {
        val cleaned = raw?.trim()?.lowercase()?.removeSuffix("m")?.trim() ?: return null
        val firstToken = cleaned.substringBefore(' ').replace(',', '.')
        return firstToken.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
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

    private fun parseDetailedElements(response: JsonObject, category: PlaceCategory?, limit: Int): List<DetailedPlace> {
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
            val (enrichment, hints) = PlaceTagParser.extractFromOsmTags(tags)

            DetailedPlace(
                location = Location(
                    name = name,
                    address = address,
                    latitude = lat,
                    longitude = lon,
                    metadata = LocationMetadata(
                        category = resolvedCategory,
                        source = endpoint.source,
                        sourceId = sourceId,
                        attribution = ATTRIBUTION,
                        enrichment = enrichment,
                    ),
                ),
                hints = hints,
            )
        }.take(limit).toList()
    }

    companion object {
        internal const val DEFAULT_TIMEOUT_MILLIS = 9_000L
        private const val MAX_LIMIT = 30
        private const val MAX_CIRCLE_RADIUS_METERS = 5_000
        private const val NEARBY_LOOKUP_RADIUS_METERS = 200
        private const val MAX_RAW_LAT_SPAN = 0.25
        private const val MAX_RAW_LON_SPAN = 0.35
        private const val CLAMPED_LAT_SPAN = 0.12
        private const val CLAMPED_LON_SPAN = 0.18
        private const val MAX_LANDMARK_LAT_SPAN = 0.30
        private const val MAX_LANDMARK_LON_SPAN = 0.42
        private const val MAX_LANDMARK_CANDIDATES = 150
        private const val GLOBAL_PRIOR_SLOTS = 110
        private val MAJOR_TOURISM_TAGS = setOf("attraction", "museum", "viewpoint", "zoo", "aquarium", "theme_park")
        private val MAJOR_HISTORIC_TAGS = setOf("monument", "castle", "palace", "cathedral", "fort", "ruins", "landmark")
        private val MAJOR_BUILDING_TAGS = setOf("skyscraper", "cathedral", "museum", "stadium", "train_station", "tower", "palace", "castle")
        private val MAJOR_MAN_MADE_TAGS = setOf("tower", "bridge", "lighthouse", "observatory")
        private val MAJOR_LEISURE_TAGS = setOf("park", "garden", "stadium")
        private val LANDMARK_CATEGORY_TAG_KEYS = listOf(
            "tourism",
            "historic",
            "place",
            "man_made",
            "leisure",
            "building",
            "amenity",
        )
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
