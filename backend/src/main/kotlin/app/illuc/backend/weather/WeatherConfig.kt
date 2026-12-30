package app.illuc.backend.weather

import app.illuc.backend.maps.MapConfig
import app.illuc.backend.maps.ProviderKind
import java.net.URI

enum class WeatherProviderKind(val source: String) {
    OPEN_METEO("open-meteo"),
    LOCAL("local"),
}

sealed interface WeatherProviderConfig {
    val kind: WeatherProviderKind

    data class OpenMeteo(
        val forecastBaseUrl: String,
        val archiveBaseUrl: String,
    ) : WeatherProviderConfig {
        override val kind: WeatherProviderKind get() = WeatherProviderKind.OPEN_METEO
    }

    data class Local(
        val baseUrl: String,
    ) : WeatherProviderConfig {
        override val kind: WeatherProviderKind get() = WeatherProviderKind.LOCAL
    }
}

class WeatherConfig private constructor(
    internal val provider: WeatherProviderConfig?,
) {
    val isEnabled: Boolean
        get() = provider != null

    val providerSource: String
        get() = provider?.kind?.source ?: "disabled"

    override fun toString(): String = providerSource

    companion object {
        const val OPEN_METEO_FORECAST_BASE_URL = "https://api.open-meteo.com"
        const val OPEN_METEO_ARCHIVE_BASE_URL = "https://archive-api.open-meteo.com"
        private const val MAX_URL_LENGTH = 2048

        fun disabled(): WeatherConfig = WeatherConfig(null)

        fun fromEnv(
            env: Map<String, String> = System.getenv(),
            maps: MapConfig = MapConfig.fromEnv(env),
        ): WeatherConfig = fromEnv(
            env = env,
            maps = maps,
            openMeteoForecastBaseUrl = OPEN_METEO_FORECAST_BASE_URL,
            openMeteoArchiveBaseUrl = OPEN_METEO_ARCHIVE_BASE_URL,
        )

        internal fun fromEnv(
            env: Map<String, String>,
            maps: MapConfig = MapConfig.fromEnv(env),
            openMeteoForecastBaseUrl: String = OPEN_METEO_FORECAST_BASE_URL,
            openMeteoArchiveBaseUrl: String = OPEN_METEO_ARCHIVE_BASE_URL,
        ): WeatherConfig {
            val defaultProvider = when (maps.places?.kind) {
                ProviderKind.OSM_OVERPASS, ProviderKind.GEOAPIFY -> "open-meteo"
                else -> "disabled"
            }
            val provider = when (env["ILLUC_WEATHER_PROVIDER"]?.trim() ?: defaultProvider) {
                "disabled" -> null

                "open-meteo" -> WeatherProviderConfig.OpenMeteo(
                    forecastBaseUrl = openMeteoForecastBaseUrl.trimEnd('/'),
                    archiveBaseUrl = openMeteoArchiveBaseUrl.trimEnd('/'),
                )

                "local" -> {
                    val uri = parseAbsoluteHttpUrl(env["ILLUC_WEATHER_LOCAL_URL"], "ILLUC_WEATHER_LOCAL_URL")
                    WeatherProviderConfig.Local(baseUrl = uri.toASCIIString().trimEnd('/'))
                }

                else -> error("ILLUC_WEATHER_PROVIDER must be open-meteo, local, or disabled.")
            }
            return WeatherConfig(provider)
        }

        private fun parseAbsoluteHttpUrl(raw: String?, name: String): URI {
            val value = raw?.trim().orEmpty()
            require(value.isNotEmpty() && value.length <= MAX_URL_LENGTH && value.none(Char::isISOControl)) {
                "$name must be a valid HTTP(S) URL."
            }
            val uri = runCatching { URI(value) }.getOrNull()
            require(uri != null && uri.rawQuery == null && uri.rawFragment == null && uri.rawUserInfo == null) {
                "$name must be a URL without credentials, query, or fragment."
            }
            val scheme = uri.scheme?.lowercase()
            require(
                scheme in setOf("https", "http") &&
                    !uri.host.isNullOrBlank() &&
                    !uri.path.orEmpty().startsWith("//") &&
                    '\\' !in uri.path.orEmpty() &&
                    uri.path.orEmpty().none(Char::isISOControl),
            ) {
                "$name must be a valid absolute HTTP(S) URL."
            }
            return uri
        }
    }
}
