package app.illuc.backend.maps

import java.net.URI

class MapConfig private constructor(
    val style: MapStyle,
    internal val geocoder: ProviderEndpoint?,
    internal val places: ProviderEndpoint?,
    internal val router: ProviderEndpoint?,
    internal val transit: ProviderEndpoint?,
    internal val enrichment: WikimediaEndpoints?,
) {
    fun publicConfig(weatherEnabled: Boolean = false) = MapsConfig(
        style,
        MapCapabilities(
            geocoding = geocoder != null,
            autocomplete = geocoder != null,
            reverseGeocoding = geocoder != null,
            places = places != null,
            placeDetails = places != null || enrichment != null,
            routing = router != null,
            optimizationPreview = router != null,
            placeEnrichment = enrichment != null,
            transitRouting = transit != null,
            weather = weatherEnabled,
        ),
    )

    companion object {
        const val OPENFREEMAP_STYLE = "https://tiles.openfreemap.org/styles/liberty"
        const val OSM_PHOTON_BASE_URL = "https://photon.komoot.io"
        const val OSM_OVERPASS_BASE_URL = "https://overpass-api.de"
        const val TRANSITOUS_BASE_URL = "https://api.transitous.org"
        const val WIKIPEDIA_BASE_URL = "https://en.wikipedia.org"
        const val WIKIDATA_BASE_URL = "https://www.wikidata.org"
        const val WIKIMEDIA_COMMONS_BASE_URL = "https://commons.wikimedia.org"

        fun fromEnv(env: Map<String, String> = System.getenv()): MapConfig = fromEnv(
            env = env,
            photonBaseUrl = OSM_PHOTON_BASE_URL,
            overpassBaseUrl = OSM_OVERPASS_BASE_URL,
            transitousBaseUrl = TRANSITOUS_BASE_URL,
        )

        internal fun fromEnv(
            env: Map<String, String>,
            photonBaseUrl: String,
            overpassBaseUrl: String,
            wikipediaBaseUrl: String = WIKIPEDIA_BASE_URL,
            wikidataBaseUrl: String = WIKIDATA_BASE_URL,
            commonsBaseUrl: String = WIKIMEDIA_COMMONS_BASE_URL,
            transitousBaseUrl: String = TRANSITOUS_BASE_URL,
        ): MapConfig {
            val key = env["ILLUC_GEOAPIFY_API_KEY"]?.trim()?.ifEmpty { null }
            val photonUrl = photonBaseUrl.trimEnd('/')
            val overpassUrl = overpassBaseUrl.trimEnd('/')

            fun endpoint(capability: String, osmKind: ProviderKind?, osmBaseUrl: String?): ProviderEndpoint? {
                val defaultProvider = when {
                    key != null -> "geoapify"
                    osmKind != null -> "osm"
                    else -> "disabled"
                }
                return when (env["ILLUC_MAP_$capability"]?.trim() ?: defaultProvider) {
                    "disabled" -> null

                    "osm" -> if (osmKind != null && osmBaseUrl != null) {
                        ProviderEndpoint(osmBaseUrl, osmKind)
                    } else {
                        error("ILLUC_MAP_$capability must be geoapify, local, or disabled.")
                    }

                    "geoapify" -> key?.let { ProviderEndpoint("https://api.geoapify.com", ProviderKind.GEOAPIFY, it) }

                    "local" -> {
                        val name = "ILLUC_MAP_LOCAL_${capability}_URL"
                        val uri = parseUrl(env[name], name, relativeAllowed = false)
                        ProviderEndpoint(uri.toASCIIString().trimEnd('/'), ProviderKind.LOCAL)
                    }

                    else -> if (osmKind != null) {
                        error("ILLUC_MAP_$capability must be osm, geoapify, local, or disabled.")
                    } else {
                        error("ILLUC_MAP_$capability must be geoapify, local, or disabled.")
                    }
                }
            }

            val style = when (env["ILLUC_MAP_STYLE_MODE"]?.trim() ?: "openfreemap") {
                "openfreemap" -> MapStyle(
                    mode = "openfreemap",
                    url = OPENFREEMAP_STYLE,
                    attribution = listOf("OpenFreeMap", "© OpenMapTiles", "© OpenStreetMap contributors"),
                )

                "disabled" -> MapStyle(mode = "disabled")

                "custom" -> {
                    val url = parseUrl(env["ILLUC_MAP_STYLE_URL"], "ILLUC_MAP_STYLE_URL", relativeAllowed = true)
                    val attribution = env["ILLUC_MAP_STYLE_ATTRIBUTION"]?.trim().orEmpty()
                    require(attribution.isNotEmpty() && attribution.length <= 300 && attribution.none(Char::isISOControl)) {
                        "ILLUC_MAP_STYLE_ATTRIBUTION must contain 1-300 characters."
                    }
                    require(key == null || (!url.toString().contains(key) && !url.path.contains(key) && !attribution.contains(key))) {
                        "Custom map style settings must not contain the Geoapify API key."
                    }
                    MapStyle(mode = "custom", url = url.toASCIIString(), attribution = listOf(attribution))
                }

                else -> error("ILLUC_MAP_STYLE_MODE must be openfreemap, custom, or disabled.")
            }
            val places = endpoint("PLACES", ProviderKind.OSM_OVERPASS, overpassUrl)
            val defaultEnrichment = when (places?.kind) {
                ProviderKind.OSM_OVERPASS, ProviderKind.GEOAPIFY -> "wikimedia"
                else -> "disabled"
            }
            val enrichment = when (env["ILLUC_MAP_ENRICHMENT"]?.trim() ?: defaultEnrichment) {
                "disabled" -> null

                "wikimedia" -> WikimediaEndpoints(
                    wikipediaBaseUrl = wikipediaBaseUrl.trimEnd('/'),
                    wikidataBaseUrl = wikidataBaseUrl.trimEnd('/'),
                    commonsBaseUrl = commonsBaseUrl.trimEnd('/'),
                )

                else -> error("ILLUC_MAP_ENRICHMENT must be wikimedia or disabled.")
            }
            val defaultTransit = when (places?.kind) {
                ProviderKind.OSM_OVERPASS, ProviderKind.GEOAPIFY -> "transitous"
                else -> "disabled"
            }
            val transit = when (env["ILLUC_MAP_TRANSIT"]?.trim() ?: defaultTransit) {
                "disabled" -> null

                "transitous" -> ProviderEndpoint(transitousBaseUrl.trimEnd('/'), ProviderKind.TRANSITOUS)

                "local" -> {
                    val name = "ILLUC_MAP_LOCAL_TRANSIT_URL"
                    val uri = parseUrl(env[name], name, relativeAllowed = false)
                    ProviderEndpoint(uri.toASCIIString().trimEnd('/'), ProviderKind.LOCAL)
                }

                else -> error("ILLUC_MAP_TRANSIT must be transitous, local, or disabled.")
            }
            return MapConfig(
                style = style,
                geocoder = endpoint("GEOCODER", ProviderKind.OSM_PHOTON, photonUrl),
                places = places,
                router = endpoint("ROUTER", osmKind = null, osmBaseUrl = null),
                transit = transit,
                enrichment = enrichment,
            )
        }

        private fun parseUrl(raw: String?, name: String, relativeAllowed: Boolean): URI {
            val value = raw?.trim().orEmpty()
            val uri = runCatching { URI(value) }.getOrNull()
            require(uri != null && uri.rawQuery == null && uri.rawFragment == null && uri.rawUserInfo == null) {
                "$name must be a URL without credentials, query, or fragment."
            }
            val relative = relativeAllowed && uri.scheme == null && uri.rawAuthority == null &&
                value.startsWith('/') && !value.startsWith("//")
            val absolute = uri.scheme in setOf("https", "http") && uri.host != null
            require(
                (relative || absolute) && value.length <= 2048 &&
                    !uri.path.orEmpty().startsWith("//") && '\\' !in uri.path.orEmpty() &&
                    uri.path.orEmpty().none(Char::isISOControl),
            ) { "$name must be a valid HTTP(S) URL or an allowed same-origin path." }
            return uri
        }
    }
}

internal enum class ProviderKind(val source: String) {
    GEOAPIFY("geoapify"),
    OSM_PHOTON("osm"),
    OSM_OVERPASS("osm"),
    LOCAL("local"),
    WIKIMEDIA("wikimedia"),
    TRANSITOUS("transitous"),
}

internal data class WikimediaEndpoints(
    val wikipediaBaseUrl: String,
    val wikidataBaseUrl: String,
    val commonsBaseUrl: String,
) {
    val wikipediaEndpoint = ProviderEndpoint(wikipediaBaseUrl, ProviderKind.WIKIMEDIA)
    val wikidataEndpoint = ProviderEndpoint(wikidataBaseUrl, ProviderKind.WIKIMEDIA)
    val commonsEndpoint = ProviderEndpoint(commonsBaseUrl, ProviderKind.WIKIMEDIA)

    fun wikipediaEndpointForLanguage(lang: String): ProviderEndpoint {
        if (lang == "en" || wikipediaBaseUrl != MapConfig.WIKIPEDIA_BASE_URL) {
            return wikipediaEndpoint
        }
        return ProviderEndpoint("https://$lang.wikipedia.org", ProviderKind.WIKIMEDIA)
    }
}

internal class ProviderEndpoint(
    val baseUrl: String,
    val kind: ProviderKind,
    val apiKey: String? = null,
) {
    val source: String get() = kind.source

    override fun toString(): String = source
}
