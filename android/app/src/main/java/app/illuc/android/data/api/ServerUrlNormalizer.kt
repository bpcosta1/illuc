package app.illuc.android.data.api

import app.illuc.android.BuildConfig
import java.net.URI

sealed class ServerUrlValidation {
    data class Valid(val normalizedUrl: String) : ServerUrlValidation()
    data class Invalid(val message: String) : ServerUrlValidation()
}

object ServerUrlNormalizer {
    private val DEBUG_LOCAL_CLEARTEXT_HOSTS = setOf(
        "localhost",
        "127.0.0.1",
        "::1",
        "10.0.2.2",
        "100.67.4.10",
        "omarchy-laptop",
        "omarchy-laptop.tail0d8786.ts.net",
    )

    fun isDebugLocalCleartextHost(host: String): Boolean {
        val bareHost = host.trim().lowercase().removePrefix("[").removeSuffix("]")
        return bareHost in DEBUG_LOCAL_CLEARTEXT_HOSTS
    }

    fun isCleartextPermitted(
        host: String,
        allowDebugLocalHttp: Boolean = BuildConfig.DEBUG,
    ): Boolean = allowDebugLocalHttp && isDebugLocalCleartextHost(host)

    fun normalize(
        raw: String,
        allowDebugLocalHttp: Boolean = BuildConfig.DEBUG,
    ): ServerUrlValidation {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return ServerUrlValidation.Invalid("Enter your Illuc server URL.")
        }
        if (trimmed.any { it.isWhitespace() }) {
            return ServerUrlValidation.Invalid("Server URL cannot contain spaces.")
        }

        // Always default schemeless input to HTTPS so credentials are never sent in plaintext implicitly.
        val withScheme = if (trimmed.contains("://")) {
            trimmed
        } else {
            "https://$trimmed"
        }

        val uri = try {
            URI(withScheme)
        } catch (_: Exception) {
            return ServerUrlValidation.Invalid("Enter a valid URL such as https://trips.example.com.")
        }

        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return ServerUrlValidation.Invalid("Server URL must use https://.")
        }
        val host = uri.host?.lowercase()
        if (host.isNullOrBlank()) {
            return ServerUrlValidation.Invalid("Server URL must include a host name or IP address.")
        }
        if (uri.userInfo != null) {
            return ServerUrlValidation.Invalid("Do not embed credentials in the server URL.")
        }
        if (uri.query != null || uri.fragment != null) {
            return ServerUrlValidation.Invalid("Server URL should not include query parameters or fragments.")
        }
        val port = uri.port
        if (port < -1 || port == 0 || port > 65535) {
            return ServerUrlValidation.Invalid("Server port must be between 1 and 65535.")
        }

        if (scheme == "http") {
            if (!allowDebugLocalHttp) {
                return ServerUrlValidation.Invalid(
                    "Server URL must use https:// so credentials are not sent in plaintext.",
                )
            }
            if (!isDebugLocalCleartextHost(host)) {
                return ServerUrlValidation.Invalid(
                    "Use https:// for remote or LAN servers. Debug builds allow http:// only for localhost, 127.0.0.1, [::1], or 10.0.2.2.",
                )
            }
        }

        val cleanPath = (uri.rawPath ?: "").trimEnd('/')
        val portSegment = if (port != -1) ":$port" else ""
        val hostSegment = if (host.contains(":") && !host.startsWith("[")) "[$host]" else host
        val normalized = "$scheme://$hostSegment$portSegment$cleanPath"
        return ServerUrlValidation.Valid(normalized)
    }
}
