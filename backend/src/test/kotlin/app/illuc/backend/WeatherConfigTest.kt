package app.illuc.backend

import app.illuc.backend.config.AppConfig
import app.illuc.backend.maps.MapConfig
import app.illuc.backend.weather.WeatherConfig
import app.illuc.backend.weather.WeatherProviderConfig
import app.illuc.backend.weather.WeatherProviderKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class WeatherConfigTest {
    @Test
    fun `WeatherConfig defaults follow places provider privacy rule`() {
        val defaultOsm = WeatherConfig.fromEnv(emptyMap())
        assertTrue(defaultOsm.isEnabled)
        assertEquals("open-meteo", defaultOsm.toString())
        val openMeteo = defaultOsm.provider as WeatherProviderConfig.OpenMeteo
        assertEquals(WeatherProviderKind.OPEN_METEO, openMeteo.kind)
        assertEquals(WeatherConfig.OPEN_METEO_FORECAST_BASE_URL, openMeteo.forecastBaseUrl)
        assertEquals(WeatherConfig.OPEN_METEO_ARCHIVE_BASE_URL, openMeteo.archiveBaseUrl)

        val geoapifyPlaces = WeatherConfig.fromEnv(mapOf("ILLUC_GEOAPIFY_API_KEY" to "secret-key"))
        assertTrue(geoapifyPlaces.isEnabled)
        assertEquals("open-meteo", geoapifyPlaces.toString())

        val placesDisabled = WeatherConfig.fromEnv(mapOf("ILLUC_MAP_PLACES" to "disabled"))
        assertFalse(placesDisabled.isEnabled)
        assertNull(placesDisabled.provider)
        assertEquals("disabled", placesDisabled.toString())

        val placesLocal = WeatherConfig.fromEnv(
            mapOf(
                "ILLUC_MAP_PLACES" to "local",
                "ILLUC_MAP_LOCAL_PLACES_URL" to "http://places.internal:8090/",
            ),
        )
        assertFalse(placesLocal.isEnabled)
        assertEquals("disabled", placesLocal.toString())
    }

    @Test
    fun `WeatherConfig supports explicit open-meteo, disabled, and local overrides`() {
        val explicitEnabled = WeatherConfig.fromEnv(
            mapOf(
                "ILLUC_MAP_PLACES" to "disabled",
                "ILLUC_WEATHER_PROVIDER" to "open-meteo",
            ),
        )
        assertTrue(explicitEnabled.isEnabled)

        val explicitDisabled = WeatherConfig.fromEnv(
            mapOf("ILLUC_WEATHER_PROVIDER" to "disabled"),
        )
        assertFalse(explicitDisabled.isEnabled)

        val local = WeatherConfig.fromEnv(
            mapOf(
                "ILLUC_WEATHER_PROVIDER" to "local",
                "ILLUC_WEATHER_LOCAL_URL" to "http://weather.internal:8085/",
            ),
        )
        assertTrue(local.isEnabled)
        assertEquals("local", local.toString())
        val localCfg = local.provider as WeatherProviderConfig.Local
        assertEquals(WeatherProviderKind.LOCAL, localCfg.kind)
        assertEquals("http://weather.internal:8085", localCfg.baseUrl)
    }

    @Test
    fun `WeatherConfig rejects invalid providers, empty values, and unsafe local URLs`() {
        assertThrows<IllegalStateException> {
            WeatherConfig.fromEnv(mapOf("ILLUC_WEATHER_PROVIDER" to ""))
        }
        assertThrows<IllegalStateException> {
            WeatherConfig.fromEnv(mapOf("ILLUC_WEATHER_PROVIDER" to "   "))
        }
        assertThrows<IllegalStateException> {
            WeatherConfig.fromEnv(mapOf("ILLUC_WEATHER_PROVIDER" to "openweather"))
        }

        val badUrls = listOf(
            null,
            "",
            "   ",
            "/relative/path",
            "//weather.internal",
            "ftp://weather.internal",
            "javascript:alert(1)",
            "http://user:pass@weather.internal:8080",
            "https://weather.internal?apiKey=secret",
            "https://weather.internal#frag",
            "https://weather.internal/\nnewline",
            "https://weather.internal/\\backslash",
            "https://weather.internal/" + "a".repeat(2040),
        )
        for (bad in badUrls) {
            val env = buildMap {
                put("ILLUC_WEATHER_PROVIDER", "local")
                if (bad != null) put("ILLUC_WEATHER_LOCAL_URL", bad)
            }
            assertThrows<IllegalArgumentException>("Expected failure for URL: $bad") {
                WeatherConfig.fromEnv(env, MapConfig.fromEnv(emptyMap()))
            }
        }
    }

    @Test
    fun `AppConfig wires WeatherConfig from env and preserves default constructor compatibility`() {
        val disabledViaMaps = AppConfig.fromEnv(
            mapOf(
                "JDBC_DATABASE_URL" to "jdbc:postgresql://db:5432/illuc",
                "DB_USER" to "illuc",
                "ILLUC_MAP_PLACES" to "disabled",
            ),
        )
        assertFalse(disabledViaMaps.weather.isEnabled)

        val defaultApp = AppConfig(
            host = "127.0.0.1",
            port = 8080,
            jdbcDatabaseUrl = "jdbc:postgresql://db:5432/illuc",
            dbUser = "illuc",
            dbPassword = "",
            dbMaxPoolSize = 5,
            sessionTtlDays = 30,
            webDir = java.nio.file.Path.of("/tmp"),
            trustForwardedHeaders = false,
        )
        assertTrue(defaultApp.weather.isEnabled)
    }
}
