package app.illuc.backend

import app.illuc.backend.auth.AuthService
import app.illuc.backend.auth.PasswordHasher
import app.illuc.backend.config.AppConfig
import app.illuc.backend.http.FieldError
import app.illuc.backend.http.PatchValue
import app.illuc.backend.itinerary.BookingReferenceInput
import app.illuc.backend.itinerary.ItineraryValidator
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.MoveStopRequest
import app.illuc.backend.itinerary.UpdateStopRequest
import app.illuc.backend.itinerary.ValidatedLocation
import app.illuc.backend.maps.LocationMetadata
import app.illuc.backend.maps.PlaceEnrichment
import app.illuc.backend.trips.UpdateTripRequest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.nio.file.Path

class ConfigAndValidationTest {
    @Test
    fun `AppConfig loads required env and applies defaults`() {
        val config = AppConfig.fromEnv(
            mapOf(
                "JDBC_DATABASE_URL" to "jdbc:postgresql://db:5432/illuc",
                "DB_USER" to "illuc",
                "DB_PASSWORD" to "secret",
                "ILLUC_SETUP_TOKEN" to "setup-token-value",
            ),
        )
        assertEquals("0.0.0.0", config.host)
        assertEquals(8080, config.port)
        assertEquals("jdbc:postgresql://db:5432/illuc", config.jdbcDatabaseUrl)
        assertEquals("illuc", config.dbUser)
        assertEquals("secret", config.dbPassword)
        assertEquals("setup-token-value", config.setupToken)
        assertFalse(config.legacyInstancePasswordPresent)
        assertEquals(30L, config.sessionTtlDays)
        assertEquals(Path.of("/app/web").toAbsolutePath().normalize(), config.webDir)
        assertEquals(false, config.trustForwardedHeaders)
        assertEquals(Path.of("../VERSION").toFile().readText().trim() + "-dev", config.appVersion)
        assertNull(config.updateRepository)
        assertTrue(config.updateChecksEnabled)
        assertFalse(config.isUpdateCheckingEnabled)
        assertNull(config.imageReference)

        // ILLUC_SETUP_TOKEN is optional once initialized, and legacy ILLUC_PASSWORD is flagged but not used.
        val initialized = AppConfig.fromEnv(
            mapOf(
                "JDBC_DATABASE_URL" to "jdbc:postgresql://db:5432/illuc",
                "DB_USER" to "illuc",
                "ILLUC_PASSWORD" to "legacy-shared-password",
            ),
        )
        assertNull(initialized.setupToken)
        assertTrue(initialized.legacyInstancePasswordPresent)
    }

    @Test
    fun `AppConfig loads and validates update check environment variables`() {
        val enabled = AppConfig.fromEnv(
            mapOf(
                "JDBC_DATABASE_URL" to "jdbc:postgresql://db:5432/illuc",
                "DB_USER" to "illuc",
                "ILLUC_VERSION" to "1.2.0",
                "ILLUC_UPDATE_REPOSITORY" to "example/illuc",
                "ILLUC_UPDATE_CHECKS" to "true",
                "ILLUC_IMAGE" to "ghcr.io/example/illuc:1",
            ),
        )
        assertEquals("1.2.0", enabled.appVersion)
        assertEquals("example/illuc", enabled.updateRepository)
        assertTrue(enabled.updateChecksEnabled)
        assertTrue(enabled.isUpdateCheckingEnabled)
        assertEquals("ghcr.io/example/illuc:1", enabled.imageReference)

        val disabledByFlag = AppConfig.fromEnv(
            mapOf(
                "JDBC_DATABASE_URL" to "jdbc:postgresql://db:5432/illuc",
                "DB_USER" to "illuc",
                "ILLUC_UPDATE_REPOSITORY" to "example/illuc",
                "ILLUC_UPDATE_CHECKS" to "false",
            ),
        )
        assertFalse(disabledByFlag.updateChecksEnabled)
        assertFalse(disabledByFlag.isUpdateCheckingEnabled)

        assertThrows<IllegalArgumentException> {
            AppConfig.fromEnv(
                mapOf(
                    "JDBC_DATABASE_URL" to "jdbc:postgresql://localhost:5432/illuc",
                    "DB_USER" to "illuc",
                    "ILLUC_UPDATE_REPOSITORY" to "https://github.com/example/illuc",
                ),
            )
        }
        assertThrows<IllegalArgumentException> {
            AppConfig.fromEnv(
                mapOf(
                    "JDBC_DATABASE_URL" to "jdbc:postgresql://localhost:5432/illuc",
                    "DB_USER" to "illuc",
                    "ILLUC_UPDATE_REPOSITORY" to "example/..",
                ),
            )
        }
        assertThrows<IllegalArgumentException> {
            AppConfig.fromEnv(
                mapOf(
                    "JDBC_DATABASE_URL" to "jdbc:postgresql://localhost:5432/illuc",
                    "DB_USER" to "illuc",
                    "ILLUC_UPDATE_CHECKS" to "maybe",
                ),
            )
        }
    }

    @Test
    fun `AppConfig fails fast when required variables are missing or invalid`() {
        assertThrows<IllegalArgumentException> {
            AppConfig.fromEnv(
                mapOf(
                    "DB_USER" to "illuc",
                ),
            )
        }
        assertThrows<IllegalArgumentException> {
            AppConfig.fromEnv(
                mapOf(
                    "JDBC_DATABASE_URL" to "jdbc:postgresql://localhost:5432/illuc",
                ),
            )
        }
        assertThrows<IllegalArgumentException> {
            AppConfig.fromEnv(
                mapOf(
                    "JDBC_DATABASE_URL" to "jdbc:postgresql://localhost:5432/illuc",
                    "DB_USER" to "illuc",
                    "PORT" to "99999",
                ),
            )
        }
    }

    @Test
    fun `PasswordHasher hashes with strong PBKDF2 defaults and verifies safely`() {
        val hasher = PasswordHasher()
        val hash1 = hasher.hash("correct-horse-battery-staple")
        val hash2 = hasher.hash("correct-horse-battery-staple")

        assertTrue(hash1.startsWith("pbkdf2_sha256\$${PasswordHasher.DEFAULT_ITERATIONS}\$"))
        assertNotEquals(hash1, hash2)
        assertTrue(hasher.verify("correct-horse-battery-staple", hash1))
        assertTrue(hasher.verify("correct-horse-battery-staple", hash2))
        assertFalse(hasher.verify("wrong-password", hash1))
        assertFalse(hasher.verify("correct-horse-battery-staple", "not-a-valid-hash"))
        assertFalse(hasher.verify("correct-horse-battery-staple", "pbkdf2_sha256\$1000\$bad\$hash"))
        assertFalse(hasher.verify("anything", hash1.dropLast(1) + if (hash1.last() == 'A') 'B' else 'A'))
    }

    @Test
    fun `AuthService validates usernames and passwords`() {
        val okErrors = mutableListOf<FieldError>()
        assertEquals("joao.silva-2", AuthService.validateUsername("  Joao.Silva-2 ", "username", okErrors))
        AuthService.validateNewPassword("strong-pass-123", "password", okErrors)
        assertTrue(okErrors.isEmpty())

        val badErrors = mutableListOf<FieldError>()
        AuthService.validateUsername("a", "username", badErrors)
        AuthService.validateUsername("bad user!", "username2", badErrors)
        AuthService.validateUsername("-leading", "username3", badErrors)
        AuthService.validateNewPassword("short77", "password", badErrors)
        assertEquals(setOf("username", "username2", "username3", "password"), badErrors.map { it.field }.toSet())
    }

    @Test
    fun `PatchValue distinguishes omitted fields, explicit null, and present values`() {
        val tripPatch = AppJson.decodeFromString<UpdateTripRequest>(
            """{"expectedRevision": 2, "title": "Updated", "description": null}""",
        )
        assertEquals(2L, tripPatch.expectedRevision)
        assertEquals(PatchValue.Present("Updated"), tripPatch.title)
        assertEquals(PatchValue.Null, tripPatch.description)
        assertEquals(PatchValue.Unset, tripPatch.startDate)
        assertEquals(PatchValue.Unset, tripPatch.homeTimeZone)

        val stopPatch = AppJson.decodeFromString<UpdateStopRequest>(
            """{"expectedRevision": 3, "start": {"date": "2026-10-10", "time": "22:15", "timeZone": "Europe/Lisbon"}, "notes": null}""",
        )
        assertEquals(
            PatchValue.Present(LocalMoment("2026-10-10", "22:15", "Europe/Lisbon")),
            stopPatch.start,
        )
        assertEquals(PatchValue.Null, stopPatch.notes)
        assertEquals(PatchValue.Unset, stopPatch.end)
        assertEquals(PatchValue.Unset, stopPatch.bookings)
    }

    @Test
    fun `ItineraryValidator allows overnight and date-line flights and rejects inverted times`() {
        val overnightErrors = mutableListOf<FieldError>()
        val lisbonDepart = ItineraryValidator.validateMoment(
            LocalMoment("2026-10-10", "22:15", "Europe/Lisbon"),
            "start",
            overnightErrors,
        )
        val tokyoArrive = ItineraryValidator.validateMoment(
            LocalMoment("2026-10-11", "17:40", "Asia/Tokyo"),
            "end",
            overnightErrors,
        )
        ItineraryValidator.validateMomentOrder(lisbonDepart, tokyoArrive, overnightErrors)
        assertTrue(overnightErrors.isEmpty(), "Expected no errors for Lisbon -> Tokyo flight: $overnightErrors")

        val dateLineErrors = mutableListOf<FieldError>()
        val tokyoDepart = ItineraryValidator.validateMoment(
            LocalMoment("2026-10-15", "17:00", "Asia/Tokyo"),
            "start",
            dateLineErrors,
        )
        val sfArrive = ItineraryValidator.validateMoment(
            LocalMoment("2026-10-15", "10:30", "America/Los_Angeles"),
            "end",
            dateLineErrors,
        )
        ItineraryValidator.validateMomentOrder(tokyoDepart, sfArrive, dateLineErrors)
        assertTrue(dateLineErrors.isEmpty(), "Expected no errors for Tokyo -> SF flight: $dateLineErrors")

        val invertedErrors = mutableListOf<FieldError>()
        val lateStart = ItineraryValidator.validateMoment(
            LocalMoment("2026-10-15", "14:00", "Europe/Lisbon"),
            "start",
            invertedErrors,
        )
        val earlierEnd = ItineraryValidator.validateMoment(
            LocalMoment("2026-10-15", "12:00", "Europe/Lisbon"),
            "end",
            invertedErrors,
        )
        ItineraryValidator.validateMomentOrder(lateStart, earlierEnd, invertedErrors)
        assertEquals(listOf("end"), invertedErrors.map { it.field })
    }

    @Test
    fun `ItineraryValidator rejects invalid coordinates, time zones, and unsafe booking URLs`() {
        val errors = mutableListOf<FieldError>()
        ItineraryValidator.validateMoment(LocalMoment("2026-10-10", "9:00", "Mars/Olympus"), "start", errors)
        ItineraryValidator.validateLocation(Location(name = "Airport", latitude = 38.77, longitude = null), "location", errors)
        ItineraryValidator.validateLocation(Location(name = "Pole", latitude = 95.0, longitude = 190.0), "arrivalLocation", errors)
        ItineraryValidator.validateBookings(
            listOf(
                BookingReferenceInput(
                    provider = "Airline",
                    referenceCode = "   ",
                    url = "javascript:alert(1)",
                ),
            ),
            errors,
        )

        val fields = errors.map { it.field }.toSet()
        assertTrue("start.time" in fields)
        assertTrue("start.timeZone" in fields)
        assertTrue("location" in fields)
        assertTrue("arrivalLocation.latitude" in fields)
        assertTrue("arrivalLocation.longitude" in fields)
        assertTrue("bookings[0].referenceCode" in fields)
        assertTrue("bookings[0].url" in fields)
    }

    @Test
    fun `ItineraryValidator rejects DST spring-forward gaps, allows fall-back overlaps, and checks venue identity`() {
        val gapErrors = mutableListOf<FieldError>()
        ItineraryValidator.validateMoment(LocalMoment("2026-03-29", "01:30", "Europe/Lisbon"), "start", gapErrors)
        assertEquals(listOf("start.time"), gapErrors.map { it.field })

        val overlapErrors = mutableListOf<FieldError>()
        val overlap = ItineraryValidator.validateMoment(LocalMoment("2026-10-25", "01:30", "Europe/Lisbon"), "start", overlapErrors)
        assertTrue(overlapErrors.isEmpty(), "Fall-back ambiguous time should be allowed: $overlapErrors")
        assertEquals(2026, overlap!!.date.year)

        val shifted = ItineraryValidator.shiftMoment(overlap, 3)!!
        assertEquals("2026-10-28", shifted.date.toString())
        assertEquals("01:30", shifted.time.toString())
        assertEquals("Europe/Lisbon", shifted.timeZone)

        val cafe = ValidatedLocation(
            name = "Cafe A",
            address = "Rua 1",
            latitude = 41.1496,
            longitude = -8.6109,
            metadata = LocationMetadata(source = "osm", sourceId = "osm:node:10"),
        )
        assertTrue(ItineraryValidator.isSameVenue(cafe.copy(name = "Cafe A (renamed)"), cafe))
        assertFalse(
            ItineraryValidator.isSameVenue(
                cafe.copy(metadata = LocationMetadata(source = "osm", sourceId = "osm:node:20")),
                cafe,
            ),
        )
        assertFalse(
            ItineraryValidator.isSameVenue(
                ValidatedLocation("Other Place", "Rua 2", 41.1500, -8.6200),
                cafe,
            ),
        )

        val tripPatch = AppJson.decodeFromString<UpdateTripRequest>(
            """{"expectedRevision": 2, "startDate": "2026-10-12", "shiftFlexibleDays": true}""",
        )
        assertTrue(tripPatch.shiftFlexibleDays)

        val moveReq = AppJson.decodeFromString<MoveStopRequest>(
            """{"expectedRevision": 2, "targetDayDate": "2026-10-12", "clearTimes": true}""",
        )
        assertTrue(moveReq.clearTimes)

        val stopPatchWithLink = AppJson.decodeFromString<UpdateStopRequest>(
            """{"expectedRevision": 3, "savedPlaceId": null}""",
        )
        assertEquals(PatchValue.Null, stopPatchWithLink.savedPlaceId)
    }

    @Test
    fun `ItineraryValidator validates place enrichment fields and normalizes blank objects`() {
        val validErrors = mutableListOf<FieldError>()
        val valid = ItineraryValidator.validateLocation(
            Location(
                name = "Eiffel Tower",
                latitude = 48.85837,
                longitude = 2.29448,
                metadata = LocationMetadata(
                    source = "osm",
                    sourceId = "osm:way:5013364",
                    enrichment = PlaceEnrichment(
                        summary = "  Wrought-iron lattice tower in Paris. ",
                        imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a8/Tour_Eiffel.jpg/640px-Tour_Eiffel.jpg",
                        imageAttribution = "Benh / Wikimedia Commons",
                        imageLicense = "CC BY-SA 3.0",
                        imageSourceUrl = "https://commons.wikimedia.org/wiki/File:Tour_Eiffel.jpg",
                        wikipediaUrl = "https://en.wikipedia.org/wiki/Eiffel_Tower",
                        wikidataId = "Q243",
                        website = "https://www.toureiffel.paris",
                        openingHours = "Mo-Su 09:00-23:45",
                        wheelchair = "limited",
                    ),
                ),
            ),
            "location",
            validErrors,
        )
        assertTrue(validErrors.isEmpty(), "Expected no validation errors: $validErrors")
        assertEquals("Wrought-iron lattice tower in Paris.", valid?.metadata?.enrichment?.summary)
        assertEquals("Q243", valid?.metadata?.enrichment?.wikidataId)

        val emptyErrors = mutableListOf<FieldError>()
        val normalizedEmpty = ItineraryValidator.validateLocation(
            Location(
                name = "Simple Pin",
                latitude = 40.0,
                longitude = -8.0,
                metadata = LocationMetadata(enrichment = PlaceEnrichment(summary = "   ")),
            ),
            "location",
            emptyErrors,
        )
        assertTrue(emptyErrors.isEmpty())
        assertEquals(null, normalizedEmpty?.metadata?.enrichment)

        val badErrors = mutableListOf<FieldError>()
        ItineraryValidator.validateLocation(
            Location(
                name = "Bad Enrichment",
                latitude = 40.0,
                longitude = -8.0,
                metadata = LocationMetadata(
                    enrichment = PlaceEnrichment(
                        imageUrl = "javascript:alert(1)",
                        wikipediaUrl = "ftp://en.wikipedia.org/wiki/Test",
                        wikidataId = "not-a-qid",
                        website = "not a url",
                    ),
                ),
            ),
            "location",
            badErrors,
        )
        val badFields = badErrors.map { it.field }.toSet()
        assertTrue("location.metadata.enrichment.imageUrl" in badFields)
        assertTrue("location.metadata.enrichment.wikipediaUrl" in badFields)
        assertTrue("location.metadata.enrichment.wikidataId" in badFields)
        assertTrue("location.metadata.enrichment.website" in badFields)
    }
}
