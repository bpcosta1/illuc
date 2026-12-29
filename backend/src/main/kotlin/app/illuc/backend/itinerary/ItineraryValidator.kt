package app.illuc.backend.itinerary

import app.illuc.backend.http.FieldError
import app.illuc.backend.http.Validation
import app.illuc.backend.maps.LocationMetadata
import app.illuc.backend.maps.PlaceEnrichment
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

data class ValidatedMoment(
    val date: LocalDate,
    val time: LocalTime,
    val timeZone: String?,
)

data class ValidatedLocation(
    val name: String,
    val address: String?,
    val latitude: Double?,
    val longitude: Double?,
    val metadata: LocationMetadata? = null,
) {
    fun toDto() = Location(name, address, latitude, longitude, metadata)
}

data class ValidatedBooking(
    val id: UUID,
    val provider: String?,
    val referenceCode: String,
    val url: String?,
    val notes: String?,
)

object ItineraryValidator {
    private const val MAX_BOOKINGS_PER_STOP = 50

    fun validateMoment(
        moment: LocalMoment?,
        fieldPrefix: String,
        errors: MutableList<FieldError>,
    ): ValidatedMoment? {
        if (moment == null) return null
        val date = Validation.parseLocalDate(moment.date, "$fieldPrefix.date", errors)
        val time = Validation.parseLocalTime(moment.time, "$fieldPrefix.time", errors)
        val zone = Validation.validateTimeZone(moment.timeZone, "$fieldPrefix.timeZone", errors)
        if (date == null || time == null) return null
        val validated = ValidatedMoment(date = date, time = time, timeZone = zone)
        validateDstGap(validated, fieldPrefix, errors)
        return validated
    }

    fun shiftMoment(moment: ValidatedMoment?, deltaDays: Long): ValidatedMoment? = moment?.let { it.copy(date = it.date.plusDays(deltaDays)) }

    fun validateDstGap(
        moment: ValidatedMoment?,
        fieldPrefix: String,
        errors: MutableList<FieldError>,
    ) {
        if (moment == null) return
        val zone = moment.timeZone ?: return
        val transition = ZoneId.of(zone).rules.getTransition(LocalDateTime.of(moment.date, moment.time))
        if (transition != null && transition.isGap) {
            errors.add(
                FieldError(
                    "$fieldPrefix.time",
                    "Local time ${moment.time} does not exist on ${moment.date} in $zone due to a daylight-saving transition.",
                ),
            )
        }
    }

    fun validateMomentOrder(
        start: ValidatedMoment?,
        end: ValidatedMoment?,
        errors: MutableList<FieldError>,
        endFieldName: String = "end",
    ) {
        if (start == null || end == null) return

        val startZone = start.timeZone
        val endZone = end.timeZone
        if (startZone != null && endZone != null) {
            val startInstant = ZonedDateTime.of(start.date, start.time, ZoneId.of(startZone)).toInstant()
            val endInstant = ZonedDateTime.of(end.date, end.time, ZoneId.of(endZone)).toInstant()
            if (endInstant.isBefore(startInstant)) {
                errors.add(FieldError(endFieldName, "End moment must not be earlier than start moment."))
            }
        } else if (startZone == null && endZone == null) {
            val startLdt = LocalDateTime.of(start.date, start.time)
            val endLdt = LocalDateTime.of(end.date, end.time)
            if (endLdt.isBefore(startLdt)) {
                errors.add(FieldError(endFieldName, "End moment must not be earlier than start moment."))
            }
        }
    }

    fun isSameVenue(updated: ValidatedLocation, previous: ValidatedLocation?): Boolean {
        if (previous == null) return false
        val updatedSource = updated.metadata?.source
        val updatedSourceId = updated.metadata?.sourceId
        val previousSource = previous.metadata?.source
        val previousSourceId = previous.metadata?.sourceId
        if (updatedSource != null && updatedSourceId != null && previousSource != null && previousSourceId != null) {
            return updatedSource == previousSource && updatedSourceId == previousSourceId
        }
        if (updated.latitude != null && updated.longitude != null && previous.latitude != null && previous.longitude != null) {
            return updated.latitude == previous.latitude && updated.longitude == previous.longitude
        }
        if (updated.latitude == null && updated.longitude == null && previous.latitude == null && previous.longitude == null) {
            return updated.name == previous.name && updated.address == previous.address
        }
        return false
    }

    fun validateLocation(
        location: Location?,
        fieldPrefix: String,
        errors: MutableList<FieldError>,
    ): ValidatedLocation? {
        if (location == null) return null
        val name = Validation.validateRequiredText(location.name, "$fieldPrefix.name", 200, errors)
        val address = Validation.normalizeOptionalText(location.address, "$fieldPrefix.address", 500, errors)
        val lat = location.latitude
        val lng = location.longitude
        if ((lat == null) != (lng == null)) {
            errors.add(FieldError(fieldPrefix, "Latitude and longitude must either both be provided or both be omitted."))
        } else if (lat != null && lng != null) {
            if (!lat.isFinite() || lat !in -90.0..90.0) {
                errors.add(FieldError("$fieldPrefix.latitude", "Must be a finite number between -90 and 90."))
            }
            if (!lng.isFinite() || lng !in -180.0..180.0) {
                errors.add(FieldError("$fieldPrefix.longitude", "Must be a finite number between -180 and 180."))
            }
        }
        return ValidatedLocation(
            name = name,
            address = address,
            latitude = lat,
            longitude = lng,
            metadata = location.metadata?.let { validateMetadata(it, "$fieldPrefix.metadata", errors) },
        )
    }

    private val WIKIDATA_ID_REGEX = Regex("^Q[1-9][0-9]{0,14}$")

    private fun validateMetadata(
        metadata: LocationMetadata,
        prefix: String,
        errors: MutableList<FieldError>,
    ): LocationMetadata {
        if (metadata.attribution.size > 8) {
            errors.add(FieldError("$prefix.attribution", "At most 8 attribution labels are allowed."))
        }
        val attribution = metadata.attribution.take(8).mapIndexed { index, label ->
            Validation.validateRequiredText(label, "$prefix.attribution[$index]", 300, errors)
        }
        return LocationMetadata(
            category = Validation.normalizeOptionalText(metadata.category, "$prefix.category", 120, errors),
            timeZone = Validation.validateTimeZone(metadata.timeZone, "$prefix.timeZone", errors),
            source = Validation.normalizeOptionalText(metadata.source, "$prefix.source", 64, errors),
            sourceId = Validation.normalizeOptionalText(metadata.sourceId, "$prefix.sourceId", 2048, errors),
            attribution = attribution.distinct(),
            enrichment = metadata.enrichment?.let { validateEnrichment(it, "$prefix.enrichment", errors) },
        )
    }

    private fun validateEnrichment(
        enrichment: PlaceEnrichment,
        prefix: String,
        errors: MutableList<FieldError>,
    ): PlaceEnrichment? {
        val wikidataId = Validation.normalizeOptionalText(enrichment.wikidataId, "$prefix.wikidataId", 32, errors)?.also {
            if (!WIKIDATA_ID_REGEX.matches(it)) {
                errors.add(FieldError("$prefix.wikidataId", "Must be a valid Wikidata Q-identifier (for example: Q243)."))
            }
        }
        val normalized = PlaceEnrichment(
            summary = Validation.normalizeOptionalText(enrichment.summary, "$prefix.summary", 1000, errors),
            imageUrl = Validation.validateHttpUrl(enrichment.imageUrl, "$prefix.imageUrl", 2048, errors),
            imageAttribution = Validation.normalizeOptionalText(enrichment.imageAttribution, "$prefix.imageAttribution", 300, errors),
            imageLicense = Validation.normalizeOptionalText(enrichment.imageLicense, "$prefix.imageLicense", 120, errors),
            imageSourceUrl = Validation.validateHttpUrl(enrichment.imageSourceUrl, "$prefix.imageSourceUrl", 2048, errors),
            wikipediaUrl = Validation.validateHttpUrl(enrichment.wikipediaUrl, "$prefix.wikipediaUrl", 2048, errors),
            wikidataId = wikidataId,
            website = Validation.validateHttpUrl(enrichment.website, "$prefix.website", 2048, errors),
            phone = Validation.normalizeOptionalText(enrichment.phone, "$prefix.phone", 64, errors),
            openingHours = Validation.normalizeOptionalText(enrichment.openingHours, "$prefix.openingHours", 300, errors),
            cuisine = Validation.normalizeOptionalText(enrichment.cuisine, "$prefix.cuisine", 120, errors),
            fee = Validation.normalizeOptionalText(enrichment.fee, "$prefix.fee", 120, errors),
            wheelchair = Validation.normalizeOptionalText(enrichment.wheelchair, "$prefix.wheelchair", 64, errors),
        )
        return normalized.takeUnless { it.isEmpty() }
    }

    fun validateBookings(
        bookings: List<BookingReferenceInput>,
        errors: MutableList<FieldError>,
    ): List<ValidatedBooking> {
        if (bookings.size > MAX_BOOKINGS_PER_STOP) {
            errors.add(FieldError("bookings", "At most $MAX_BOOKINGS_PER_STOP booking references are allowed per stop."))
            return emptyList()
        }
        val seenIds = mutableSetOf<UUID>()
        return bookings.mapIndexed { index, item ->
            val prefix = "bookings[$index]"
            val id = if (item.id.isNullOrBlank()) {
                UUID.randomUUID()
            } else {
                try {
                    UUID.fromString(item.id.trim())
                } catch (_: IllegalArgumentException) {
                    errors.add(FieldError("$prefix.id", "Must be a valid UUID."))
                    UUID.randomUUID()
                }
            }
            if (!seenIds.add(id)) {
                errors.add(FieldError("$prefix.id", "Duplicate booking id '$id'."))
            }
            val provider = Validation.normalizeOptionalText(item.provider, "$prefix.provider", 200, errors)
            val referenceCode = Validation.validateRequiredText(item.referenceCode, "$prefix.referenceCode", 120, errors)
            val url = Validation.validateHttpUrl(item.url, "$prefix.url", 2048, errors)
            val notes = Validation.normalizeOptionalText(item.notes, "$prefix.notes", 2000, errors)
            ValidatedBooking(
                id = id,
                provider = provider,
                referenceCode = referenceCode,
                url = url,
                notes = notes,
            )
        }
    }
}
