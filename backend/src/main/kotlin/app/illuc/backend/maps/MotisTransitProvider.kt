package app.illuc.backend.maps

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.pow

internal data class TransitRouteQuery(
    val from: Coordinates,
    val to: Coordinates,
    val departureDate: LocalDate? = null,
    val departureTime: LocalTime? = null,
    val timeZone: ZoneId? = null,
)

internal interface TransitProvider {
    suspend fun preview(query: TransitRouteQuery): TransitRoute
}

internal class MotisTransitProvider(
    private val endpoint: ProviderEndpoint,
    private val http: MapProviderHttp,
    private val clock: Clock,
) : TransitProvider {
    private val cache = LinkedHashMap<String, CachedRoute>(32, 0.75f, true)

    private data class CachedRoute(
        val route: TransitRoute,
        val expiresAt: Long,
    )

    private data class ResolvedDeparture(
        val instant: Instant,
        val scheduleType: TransitScheduleType,
        val fallbackInstant: Instant?,
    )

    override suspend fun preview(query: TransitRouteQuery): TransitRoute {
        val fromKey = formatCoord(query.from)
        val toKey = formatCoord(query.to)
        val resolved = resolveDeparture(query)
        val primaryKey = cacheKey(fromKey, toKey, resolved.instant, resolved.scheduleType)
        readCache(primaryKey)?.let { return it }

        val primary = fetchPlan(fromKey, toKey, resolved.instant, resolved.scheduleType)
        if (primary != null) {
            writeCache(primaryKey, primary)
            return primary
        }

        val fallbackInstant = resolved.fallbackInstant
        if (fallbackInstant != null) {
            val fallbackKey = cacheKey(fromKey, toKey, fallbackInstant, TransitScheduleType.TYPICAL)
            readCache(fallbackKey)?.let { return it }
            val fallback = fetchPlan(fromKey, toKey, fallbackInstant, TransitScheduleType.TYPICAL)
            if (fallback != null) {
                writeCache(fallbackKey, fallback)
                writeCache(primaryKey, fallback)
                return fallback
            }
        }

        throw routeNotFound()
    }

    private suspend fun fetchPlan(
        fromPlace: String,
        toPlace: String,
        departure: Instant,
        scheduleType: TransitScheduleType,
    ): TransitRoute? {
        val response = http.get(
            endpoint = endpoint,
            path = "/api/v1/plan",
            params = linkedMapOf(
                "fromPlace" to fromPlace,
                "toPlace" to toPlace,
                "time" to departure.toString(),
                "numItineraries" to "5",
                "detailedTransfers" to "false",
                "timeout" to "5",
            ),
            cacheable = true,
            timeoutMillisOverride = TRANSIT_TIMEOUT_MILLIS,
            missing = { routeNotFound() },
            missingStatuses = setOf(404, 422),
        )
        return parseBestItinerary(response, scheduleType)
    }

    private fun resolveDeparture(query: TransitRouteQuery): ResolvedDeparture {
        val zone = query.timeZone ?: ZoneOffset.UTC
        val nowInstant = clock.instant()
        val nowZoned = nowInstant.atZone(zone)
        val desiredTime = quantizeTime(query.departureTime ?: DEFAULT_DEPARTURE_TIME)

        if (query.departureDate == null) {
            val currentBucket = quantizeTime(nowZoned.toLocalTime())
            val currentZoned = ZonedDateTime.of(nowZoned.toLocalDate(), currentBucket, zone)
            val fallbackZoned = nextMatchingWeekday(nowZoned.toLocalDate(), nowZoned.dayOfWeek, desiredTime, zone)
            return ResolvedDeparture(
                instant = currentZoned.toInstant(),
                scheduleType = TransitScheduleType.SCHEDULED,
                fallbackInstant = fallbackZoned.toInstant(),
            )
        }

        val requestedZoned = ZonedDateTime.of(query.departureDate, desiredTime, zone)
        val requestedInstant = requestedZoned.toInstant()
        val earliestLive = nowInstant.minus(Duration.ofDays(1))
        val latestLive = nowInstant.plus(Duration.ofDays(LIVE_SCHEDULE_WINDOW_DAYS))
        val typicalZoned = nextMatchingWeekday(nowZoned.toLocalDate(), query.departureDate.dayOfWeek, desiredTime, zone)

        return if (!requestedInstant.isBefore(earliestLive) && !requestedInstant.isAfter(latestLive)) {
            ResolvedDeparture(
                instant = requestedInstant,
                scheduleType = TransitScheduleType.SCHEDULED,
                fallbackInstant = typicalZoned.toInstant().takeUnless { it == requestedInstant },
            )
        } else {
            ResolvedDeparture(
                instant = typicalZoned.toInstant(),
                scheduleType = TransitScheduleType.TYPICAL,
                fallbackInstant = null,
            )
        }
    }

    private fun parseBestItinerary(
        payload: JsonObject,
        scheduleType: TransitScheduleType,
    ): TransitRoute? {
        val itineraries = payload.arr("itineraries") ?: return null
        val candidates = itineraries.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            parseItinerary(obj, scheduleType)
        }
        return candidates.minByOrNull { it.score }?.route
    }

    private data class ScoredRoute(
        val score: Double,
        val route: TransitRoute,
    )

    private fun parseItinerary(
        itinerary: JsonObject,
        scheduleType: TransitScheduleType,
    ): ScoredRoute? {
        val rawLegs = itinerary.arr("legs") ?: return null
        if (rawLegs.isEmpty()) return null

        val legs = mutableListOf<TransitLeg>()
        val geometrySegments = mutableListOf<List<List<Double>>>()
        var walkingDurationSeconds = 0.0
        var walkingDistanceMeters = 0.0
        var totalPointCount = 0

        for (raw in rawLegs) {
            val legObj = raw as? JsonObject ?: continue
            val mode = mapMode(legObj.str("mode"))
            val durationSeconds = (legObj.num("duration") ?: 0.0).coerceAtLeast(0.0)
            val distanceMeters = legObj.num("distance")?.takeIf { it.isFinite() && it >= 0.0 }

            if (mode == TransitLegMode.WALK && durationSeconds <= 0.0 && (distanceMeters == null || distanceMeters <= 0.0)) {
                continue
            }

            val fromObj = legObj.obj("from")
            val toObj = legObj.obj("to")
            val fromName = safeStopName(fromObj?.str("name"))
            val toName = safeStopName(toObj?.str("name"))

            if (mode == TransitLegMode.WALK) {
                walkingDurationSeconds += durationSeconds
                walkingDistanceMeters += distanceMeters ?: 0.0
                legs.add(
                    TransitLeg(
                        mode = TransitLegMode.WALK,
                        durationSeconds = durationSeconds,
                        distanceMeters = distanceMeters,
                        fromName = fromName,
                        toName = toName,
                    ),
                )
            } else {
                val line = safeText(
                    legObj.str("routeShortName")
                        ?: legObj.str("displayName")
                        ?: legObj.str("routeLongName"),
                    64,
                )
                val lineColor = normalizeHexColor(legObj.str("routeColor"))
                val lineTextColor = normalizeHexColor(legObj.str("routeTextColor"))
                val headsign = safeText(legObj.str("headsign"), 200)
                val agency = safeText(legObj.str("agencyName"), 160)
                val intermediateCount = legObj.arr("intermediateStops")?.size ?: 0
                val stopCount = (intermediateCount + 1).coerceAtLeast(1)

                legs.add(
                    TransitLeg(
                        mode = mode,
                        durationSeconds = durationSeconds,
                        distanceMeters = distanceMeters,
                        line = line,
                        lineColor = lineColor,
                        lineTextColor = lineTextColor,
                        headsign = headsign,
                        agency = agency,
                        fromName = fromName,
                        toName = toName,
                        stopCount = stopCount,
                    ),
                )
            }

            val segment = extractLegSegment(legObj, fromObj, toObj)
            if (segment.size >= 2 && totalPointCount + segment.size <= MAX_TOTAL_ROUTE_POINTS) {
                geometrySegments.add(segment)
                totalPointCount += segment.size
            }
        }

        val transitLegs = legs.filter { it.mode != TransitLegMode.WALK }
        if (transitLegs.isEmpty()) return null

        val reportedDuration = itinerary.num("duration")?.takeIf { it.isFinite() && it > 0.0 }
        val summedDuration = legs.sumOf { it.durationSeconds }
        val durationSeconds = reportedDuration ?: summedDuration
        if (durationSeconds <= 0.0) return null

        val transfers = (itinerary.int("transfers") ?: (transitLegs.size - 1)).coerceAtLeast(0)
        val degenerateTransitCount = transitLegs.count { it.durationSeconds < 30.0 && (it.stopCount ?: 1) <= 1 }
        val score = durationSeconds + transfers * TRANSFER_PENALTY_SECONDS + degenerateTransitCount * DEGENERATE_LEG_PENALTY_SECONDS

        val attribution = when (endpoint.kind) {
            ProviderKind.TRANSITOUS -> listOf("Transitous", "© OpenStreetMap contributors")
            else -> listOf("Local transit provider")
        }

        return ScoredRoute(
            score = score,
            route = TransitRoute(
                durationSeconds = durationSeconds,
                walkingDurationSeconds = walkingDurationSeconds,
                walkingDistanceMeters = walkingDistanceMeters,
                transfers = transfers,
                scheduleType = scheduleType,
                legs = legs,
                geometry = MultiLineGeometry(geometrySegments),
                attribution = attribution,
            ),
        )
    }

    private fun extractLegSegment(
        legObj: JsonObject,
        fromObj: JsonObject?,
        toObj: JsonObject?,
    ): List<List<Double>> {
        val geomObj = legObj.obj("legGeometry")
        val encoded = geomObj?.str("points").orEmpty()
        val precision = geomObj?.int("precision")?.takeIf { it in 5..7 } ?: DEFAULT_MOTIS_POLYLINE_PRECISION
        if (encoded.isNotEmpty()) {
            val decoded = decodePolyline(encoded, precision)
            if (decoded.size >= 2) return decoded
        }
        val fromLat = fromObj?.num("lat")
        val fromLon = fromObj?.num("lon")
        val toLat = toObj?.num("lat")
        val toLon = toObj?.num("lon")
        if (fromLat != null && fromLon != null && toLat != null && toLon != null &&
            Coordinates(fromLat, fromLon).isValid() && Coordinates(toLat, toLon).isValid() &&
            (fromLat != toLat || fromLon != toLon)
        ) {
            return listOf(listOf(fromLon, fromLat), listOf(toLon, toLat))
        }
        return emptyList()
    }

    private fun readCache(key: String): TransitRoute? = synchronized(cache) {
        val now = clock.millis()
        cache.values.removeIf { it.expiresAt <= now }
        cache[key]?.route
    }

    private fun writeCache(key: String, route: TransitRoute) = synchronized(cache) {
        cache[key] = CachedRoute(route, clock.millis() + CACHE_TTL_MILLIS)
        if (cache.size > MAX_CACHE_ENTRIES) {
            cache.remove(cache.keys.first())
        }
    }

    companion object {
        private const val TRANSIT_TIMEOUT_MILLIS = 6_000L
        private const val LIVE_SCHEDULE_WINDOW_DAYS = 14L
        private const val CACHE_TTL_MILLIS = 6L * 60L * 60L * 1000L
        private const val MAX_CACHE_ENTRIES = 256
        private const val MAX_LEG_POINTS = 2_000
        private const val MAX_TOTAL_ROUTE_POINTS = 10_000
        private const val DEFAULT_MOTIS_POLYLINE_PRECISION = 7
        private const val TRANSFER_PENALTY_SECONDS = 240.0
        private const val DEGENERATE_LEG_PENALTY_SECONDS = 600.0
        private val DEFAULT_DEPARTURE_TIME = LocalTime.of(10, 0)
        private val HEX_COLOR_REGEX = Regex("^#?([0-9A-Fa-f]{6})$")

        internal fun mapMode(raw: String?): TransitLegMode = when (raw?.trim()?.uppercase(Locale.US)) {
            "WALK" -> TransitLegMode.WALK
            "SUBWAY", "METRO" -> TransitLegMode.SUBWAY
            "BUS", "COACH", "TROLLEYBUS", "ODM", "FLEX" -> TransitLegMode.BUS
            "TRAM", "STREETCAR", "CABLE_CAR", "FUNICULAR", "AERIAL_LIFT" -> TransitLegMode.TRAM
            "RAIL", "REGIONAL_RAIL", "REGIONAL_FAST_RAIL", "LONG_DISTANCE", "HIGH_SPEED_RAIL", "SUBURBAN", "NIGHT_RAIL", "MONORAIL", "TRANSIT" -> TransitLegMode.RAIL
            "FERRY" -> TransitLegMode.FERRY
            else -> TransitLegMode.OTHER
        }

        internal fun normalizeHexColor(raw: String?): String? {
            val match = HEX_COLOR_REGEX.matchEntire(raw?.trim().orEmpty()) ?: return null
            return "#${match.groupValues[1].uppercase(Locale.US)}"
        }

        internal fun decodePolyline(encoded: String, precision: Int = DEFAULT_MOTIS_POLYLINE_PRECISION): List<List<Double>> {
            val factor = 10.0.pow(precision)
            val points = mutableListOf<List<Double>>()
            var index = 0
            var lat = 0L
            var lon = 0L
            val len = encoded.length

            while (index < len && points.size < MAX_LEG_POINTS) {
                val latDelta = decodeSignedValue(encoded, index) ?: break
                lat += latDelta.first
                index = latDelta.second
                if (index >= len) break
                val lonDelta = decodeSignedValue(encoded, index) ?: break
                lon += lonDelta.first
                index = lonDelta.second

                val latitude = lat / factor
                val longitude = lon / factor
                if (!Coordinates(latitude, longitude).isValid()) continue
                val coord = listOf(longitude, latitude)
                if (points.lastOrNull() != coord) {
                    points.add(coord)
                }
            }
            return points
        }

        private fun decodeSignedValue(encoded: String, startIndex: Int): Pair<Long, Int>? {
            var result = 0L
            var shift = 0
            var index = startIndex
            while (index < encoded.length) {
                val b = encoded[index++].code - 63
                if (b < 0) return null
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
                if (shift > 60) return null
                if (b < 0x20) {
                    val delta = if ((result and 1L) != 0L) (result shr 1).inv() else (result shr 1)
                    return delta to index
                }
            }
            return null
        }

        private fun quantizeTime(time: LocalTime): LocalTime {
            val bucketMinute = (time.minute / 30) * 30
            return LocalTime.of(time.hour, bucketMinute)
        }

        private fun nextMatchingWeekday(
            today: LocalDate,
            dayOfWeek: java.time.DayOfWeek,
            time: LocalTime,
            zone: ZoneId,
        ): ZonedDateTime {
            val delta = ((dayOfWeek.value - today.dayOfWeek.value) + 7) % 7
            val offsetDays = if (delta == 0) 7L else delta.toLong()
            return ZonedDateTime.of(today.plusDays(offsetDays), time, zone)
        }

        private fun formatCoord(point: Coordinates): String = String.format(Locale.US, "%.4f,%.4f", point.latitude, point.longitude)

        private fun cacheKey(
            fromKey: String,
            toKey: String,
            departure: Instant,
            scheduleType: TransitScheduleType,
        ): String = "$fromKey->$toKey:${departure.epochSecond / 1800}:${scheduleType.name}"

        private fun safeText(text: String?, max: Int): String? = text?.trim()?.takeIf { it.isNotEmpty() && it.none(Char::isISOControl) }?.take(max)

        private fun safeStopName(raw: String?): String? {
            val clean = safeText(raw, 200) ?: return null
            if (clean.equals("START", ignoreCase = true) || clean.equals("END", ignoreCase = true)) {
                return null
            }
            return clean
        }
    }
}

private fun JsonObject.obj(key: String) = this[key] as? JsonObject
private fun JsonObject.arr(key: String) = this[key] as? JsonArray
private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.num(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull
private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
