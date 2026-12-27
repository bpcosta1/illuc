package app.illuc.backend.maps

import app.illuc.backend.itinerary.Location
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.util.Locale
import kotlin.math.round

internal class OsmPhotonProvider(
    private val endpoint: ProviderEndpoint,
    private val http: MapProviderHttp,
) : GeocodingProvider {
    override suspend fun search(
        query: String,
        bias: Coordinates?,
        limit: Int,
        autocomplete: Boolean,
        bounds: PlaceArea.Bounds?,
    ): List<Location> {
        val params = linkedMapOf(
            "q" to query,
            "limit" to limit.toString(),
        )
        if (bias != null) {
            params["lat"] = formatRounded(bias.latitude, decimals = 2)
            params["lon"] = formatRounded(bias.longitude, decimals = 2)
        }
        if (bounds != null) {
            params["bbox"] = listOf(
                formatRounded(bounds.west, decimals = 2),
                formatRounded(bounds.south, decimals = 2),
                formatRounded(bounds.east, decimals = 2),
                formatRounded(bounds.north, decimals = 2),
            ).joinToString(",")
        }
        return parseFeatures(http.get(endpoint, "/api", params, cacheable = true), limit)
    }

    override suspend fun reverse(point: Coordinates, limit: Int): List<Location> {
        val params = linkedMapOf(
            "lat" to formatRounded(point.latitude, decimals = 4),
            "lon" to formatRounded(point.longitude, decimals = 4),
            "limit" to limit.toString(),
        )
        return parseFeatures(http.get(endpoint, "/reverse", params, cacheable = true), limit)
    }

    private fun parseFeatures(response: JsonObject, limit: Int): List<Location> {
        if (response.string("type") != "FeatureCollection") throw upstreamError()
        val features = response.array("features") ?: throw upstreamError()
        return features.asSequence().mapNotNull { raw ->
            val feature = raw as? JsonObject ?: throw upstreamError()
            val props = feature.obj("properties") ?: throw upstreamError()
            val coords = feature.obj("geometry")
                ?.takeIf { it.string("type") == "Point" }
                ?.array("coordinates")
                ?: return@mapNotNull null
            val lon = (coords.getOrNull(0) as? JsonPrimitive)?.doubleOrNull
            val lat = (coords.getOrNull(1) as? JsonPrimitive)?.doubleOrNull
            if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite() || !Coordinates(lat, lon).isValid()) {
                return@mapNotNull null
            }

            val street = cleanText(props.string("street"), 200)
            val houseNumber = cleanText(props.string("housenumber"), 40)
            val streetLine = listOfNotNull(street, houseNumber).joinToString(" ").ifEmpty { null }
            val city = cleanText(props.string("city"), 120)
            val state = cleanText(props.string("state"), 120)
            val country = cleanText(props.string("country"), 120)
            val address = cleanText(
                listOfNotNull(streetLine, city, state, country).distinct().joinToString(", "),
                max = 500,
            )
            val name = cleanText(props.string("name"), 200)
                ?: streetLine?.take(200)
                ?: address?.take(200)
                ?: return@mapNotNull null

            val osmType = when (props.string("osm_type")?.trim()?.lowercase(Locale.ROOT)) {
                "n", "node" -> "node"
                "w", "way" -> "way"
                "r", "relation" -> "relation"
                else -> null
            }
            val osmId = (props["osm_id"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
            val sourceId = if (osmType != null && osmId != null) "osm:$osmType:$osmId" else null
            val category = cleanText(props.string("osm_value") ?: props.string("osm_key"), 120)

            Location(
                name = name,
                address = address,
                latitude = lat,
                longitude = lon,
                metadata = LocationMetadata(
                    category = category,
                    source = endpoint.source,
                    sourceId = sourceId,
                    attribution = ATTRIBUTION,
                ),
            )
        }.take(limit).toList()
    }

    companion object {
        private val ATTRIBUTION = listOf("Search by Photon", "© OpenStreetMap contributors")
    }
}

internal fun formatRounded(value: Double, decimals: Int): String {
    val factor = when (decimals) {
        2 -> 100.0
        3 -> 1_000.0
        4 -> 10_000.0
        else -> error("Unsupported decimal precision: $decimals")
    }
    val rounded = round(value * factor) / factor
    val normalized = if (rounded == 0.0) 0.0 else rounded
    return String.format(Locale.ROOT, "%.${decimals}f", normalized)
}

internal fun cleanText(text: String?, max: Int, truncate: Boolean = true): String? {
    val cleaned = text?.filterNot(Char::isISOControl)?.trim()?.ifEmpty { null } ?: return null
    return if (truncate) cleaned.take(max) else cleaned.takeIf { it.length <= max }
}

private fun JsonObject.obj(key: String) = this[key] as? JsonObject
private fun JsonObject.array(key: String) = this[key] as? JsonArray
private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
