package app.illuc.backend.http

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import java.nio.file.Files
import java.nio.file.Path

fun Route.spaRoutes(webDir: Path) {
    val normalizedRoot = webDir.toAbsolutePath().normalize()

    get("/") {
        serveSpaPath(call, normalizedRoot, "")
    }

    get("/{spaPath...}") {
        val requestPath = call.request.path()
        if (requestPath == "/api" || requestPath.startsWith("/api/")) {
            throw NotFoundException("API endpoint not found.")
        }
        val segments = call.parameters.getAll("spaPath").orEmpty()
        val relativePath = segments.joinToString("/")
        serveSpaPath(call, normalizedRoot, relativePath)
    }
}

private suspend fun serveSpaPath(
    call: ApplicationCall,
    webRoot: Path,
    relativePath: String,
) {
    if (!Files.isDirectory(webRoot)) {
        call.respond(
            HttpStatusCode.NotFound,
            ApiErrorResponse(
                code = "web_assets_unavailable",
                message = "Web application assets are not available on this server.",
            ),
        )
        return
    }

    if (relativePath.isNotEmpty()) {
        val candidate = webRoot.resolve(relativePath).normalize()
        if (!candidate.startsWith(webRoot)) {
            call.respond(
                HttpStatusCode.NotFound,
                ApiErrorResponse(code = "not_found", message = "Resource not found."),
            )
            return
        }
        if (Files.isRegularFile(candidate)) {
            if (relativePath.startsWith("assets/")) {
                call.response.header(HttpHeaders.CacheControl, "public, max-age=31536000, immutable")
            } else {
                call.response.header(HttpHeaders.CacheControl, "no-cache")
            }
            call.respondFile(candidate.toFile())
            return
        }
        // Do not serve index.html for missing static files under /assets/.
        if (relativePath.startsWith("assets/")) {
            call.respond(
                HttpStatusCode.NotFound,
                ApiErrorResponse(code = "not_found", message = "Static asset not found."),
            )
            return
        }
    }

    val indexFile = webRoot.resolve("index.html").normalize()
    if (!indexFile.startsWith(webRoot) || !Files.isRegularFile(indexFile)) {
        call.respond(
            HttpStatusCode.NotFound,
            ApiErrorResponse(
                code = "web_assets_unavailable",
                message = "Web application entry point (index.html) was not found.",
            ),
        )
        return
    }

    call.response.header(HttpHeaders.CacheControl, "no-cache")
    call.respondFile(indexFile.toFile())
}
