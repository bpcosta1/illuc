package app.illuc.backend.config

import app.illuc.backend.maps.MapConfig
import app.illuc.backend.weather.WeatherConfig
import java.nio.file.Path

data class AppConfig(
    val host: String,
    val port: Int,
    val jdbcDatabaseUrl: String,
    val dbUser: String,
    val dbPassword: String,
    val dbMaxPoolSize: Int,
    val setupToken: String? = null,
    val legacyInstancePasswordPresent: Boolean = false,
    val sessionTtlDays: Long,
    val webDir: Path,
    val trustForwardedHeaders: Boolean,
    val appVersion: String = APP_VERSION,
    val updateRepository: String? = null,
    val updateChecksEnabled: Boolean = true,
    val imageReference: String? = null,
    val maps: MapConfig = MapConfig.fromEnv(emptyMap()),
    val weather: WeatherConfig = WeatherConfig.fromEnv(emptyMap(), maps),
) {
    val isUpdateCheckingEnabled: Boolean
        get() = updateChecksEnabled && !updateRepository.isNullOrBlank()

    companion object {
        private val developmentVersion = requireNotNull(AppConfig::class.java.getResource("/illuc-version.txt"))
            .readText().trim() + "-dev"
        val APP_VERSION = System.getenv("ILLUC_VERSION")?.trim().orEmpty().ifEmpty { developmentVersion }
        val SUPPORTED_API_VERSIONS = listOf("v1")
        private val REPOSITORY_REGEX = Regex("""^[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?/[A-Za-z0-9._-]{1,100}$""")

        fun fromEnv(env: Map<String, String> = System.getenv()): AppConfig {
            val host = env["HOST"]?.trim().orEmpty().ifEmpty { "0.0.0.0" }
            val port = parseIntInRange(env["PORT"], default = 8080, min = 1, max = 65535, name = "PORT")

            val jdbcUrl = env["JDBC_DATABASE_URL"]?.trim().orEmpty()
            require(jdbcUrl.isNotEmpty()) {
                "JDBC_DATABASE_URL environment variable is required (for example: jdbc:postgresql://localhost:5432/illuc)."
            }
            require(jdbcUrl.startsWith("jdbc:postgresql:")) {
                "JDBC_DATABASE_URL must start with 'jdbc:postgresql:'."
            }

            val dbUser = env["DB_USER"]?.trim().orEmpty()
            require(dbUser.isNotEmpty()) {
                "DB_USER environment variable is required."
            }
            val dbPassword = env["DB_PASSWORD"] ?: ""

            val dbMaxPoolSize = parseIntInRange(
                env["DB_MAX_POOL_SIZE"],
                default = 10,
                min = 1,
                max = 100,
                name = "DB_MAX_POOL_SIZE",
            )

            val setupToken = env["ILLUC_SETUP_TOKEN"]?.trim()?.ifEmpty { null }
            val legacyInstancePasswordPresent = !env["ILLUC_PASSWORD"].isNullOrEmpty()

            val sessionTtlDays = parseIntInRange(
                env["SESSION_TTL_DAYS"],
                default = 30,
                min = 1,
                max = 3650,
                name = "SESSION_TTL_DAYS",
            ).toLong()

            val webDirRaw = env["WEB_DIR"]?.trim().orEmpty().ifEmpty { "/app/web" }
            val trustForwardedHeaders = env["TRUST_FORWARDED_HEADERS"]?.trim()?.equals("true", ignoreCase = true) ?: false
            val appVersion = env["ILLUC_VERSION"]?.trim().orEmpty().ifEmpty { developmentVersion }
            val updateRepository = parseRepository(env["ILLUC_UPDATE_REPOSITORY"])
            val updateChecksEnabled = parseBoolean(
                env["ILLUC_UPDATE_CHECKS"],
                default = true,
                name = "ILLUC_UPDATE_CHECKS",
            )
            val imageReference = env["ILLUC_IMAGE"]?.trim()?.ifEmpty { null }

            val maps = MapConfig.fromEnv(env)
            val weather = WeatherConfig.fromEnv(env, maps)

            return AppConfig(
                host = host,
                port = port,
                jdbcDatabaseUrl = jdbcUrl,
                dbUser = dbUser,
                dbPassword = dbPassword,
                dbMaxPoolSize = dbMaxPoolSize,
                setupToken = setupToken,
                legacyInstancePasswordPresent = legacyInstancePasswordPresent,
                sessionTtlDays = sessionTtlDays,
                webDir = Path.of(webDirRaw).toAbsolutePath().normalize(),
                trustForwardedHeaders = trustForwardedHeaders,
                appVersion = appVersion,
                updateRepository = updateRepository,
                updateChecksEnabled = updateChecksEnabled,
                imageReference = imageReference,
                maps = maps,
                weather = weather,
            )
        }

        private fun parseRepository(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
            require(REPOSITORY_REGEX.matches(trimmed)) {
                "ILLUC_UPDATE_REPOSITORY must be in 'owner/repo' format."
            }
            val repo = trimmed.substringAfter('/')
            require(repo != "." && repo != "..") {
                "ILLUC_UPDATE_REPOSITORY must be in 'owner/repo' format."
            }
            return trimmed
        }

        private fun parseBoolean(
            raw: String?,
            default: Boolean,
            name: String,
        ): Boolean {
            if (raw.isNullOrBlank()) return default
            return when (raw.trim().lowercase()) {
                "true" -> true
                "false" -> false
                else -> throw IllegalArgumentException("$name must be 'true' or 'false'.")
            }
        }

        private fun parseIntInRange(
            raw: String?,
            default: Int,
            min: Int,
            max: Int,
            name: String,
        ): Int {
            if (raw.isNullOrBlank()) return default
            val parsed = raw.trim().toIntOrNull()
                ?: throw IllegalArgumentException("$name must be a valid integer.")
            require(parsed in min..max) { "$name must be between $min and $max." }
            return parsed
        }
    }
}
