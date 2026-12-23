package app.illuc.backend.maps

import java.net.URI

class MapConfig private constructor(
    val style: MapStyle,
    internal val geocoder: ProviderEndpoint?,
    internal val places: ProviderEndpoint?,
    internal val router: ProviderEndpoint?,
) {
    fun publicConfig() = MapsConfig(
        style,
        MapCapabilities(
            geocoding = geocoder != null,
            autocomplete = geocoder != null,
            reverseGeocoding = geocoder != null,
            places = places != null,
            placeDetails = places != null,
            routing = router != null,
            optimizationPreview = router != null,
        ),
    )

    companion object {
        const val OPENFREEMAP_STYLE = "https://tiles.openfreemap.org/styles/liberty"

        fun fromEnv(env: Map<String, String> = System.getenv()): MapConfig {
            val key = env["ILLUC_GEOAPIFY_API_KEY"]?.trim()?.ifEmpty { null }
            val defaultProvider = if (key == null) "disabled" else "geoapify"

            fun endpoint(capability: String): ProviderEndpoint? =
                when (env["ILLUC_MAP_$capability"]?.trim() ?: defaultProvider) {
                    "disabled" -> null
                    "geoapify" -> key?.let { ProviderEndpoint("https://api.geoapify.com", it) }
                    "local" -> {
                        val name = "ILLUC_MAP_LOCAL_${capability}_URL"
                        val uri = parseUrl(env[name], name, relativeAllowed = false)
                        ProviderEndpoint(uri.toASCIIString().trimEnd('/'))
                    }
                    else -> error("ILLUC_MAP_$capability must be geoapify, local, or disabled.")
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
                        "ILLUC_MAP_STYLE_ATTRIBUTION must contain 1–300 characters."
                    }
                    require(key == null || (!url.toString().contains(key) && !url.path.contains(key) && !attribution.contains(key))) {
                        "Custom map style settings must not contain the Geoapify API key."
                    }
                    MapStyle(mode = "custom", url = url.toASCIIString(), attribution = listOf(attribution))
                }
                else -> error("ILLUC_MAP_STYLE_MODE must be openfreemap, custom, or disabled.")
            }
            return MapConfig(style, endpoint("GEOCODER"), endpoint("PLACES"), endpoint("ROUTER"))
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
            require((relative || absolute) && value.length <= 2048 &&
                !uri.path.orEmpty().startsWith("//") && '\\' !in uri.path.orEmpty() &&
                uri.path.orEmpty().none(Char::isISOControl)
            ) { "$name must be a valid HTTP(S) URL or an allowed same-origin path." }
            return uri
        }
    }
}

internal class ProviderEndpoint(val baseUrl: String, val apiKey: String? = null) {
    val source: String get() = if (apiKey == null) "local" else "geoapify"

    override fun toString(): String = source
}
