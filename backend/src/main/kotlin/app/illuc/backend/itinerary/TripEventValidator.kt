package app.illuc.backend.itinerary

import app.illuc.backend.http.FieldError
import app.illuc.backend.http.Validation
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

data class ValidatedDayOrigin(
    val mode: DayOriginMode,
    val stayId: UUID? = null,
    val location: ValidatedLocation? = null,
) {
    fun toDto(): DayOrigin = DayOrigin(
        mode = mode,
        stayId = stayId?.toString(),
        location = location?.toDto(),
    )
}

data class ValidatedStayWrite(
    val title: String,
    val checkInDate: LocalDate?,
    val checkInTime: LocalTime?,
    val checkOutDate: LocalDate?,
    val checkOutTime: LocalTime?,
    val timeZone: String?,
    val tentative: Boolean,
    val needsReview: Boolean,
    val location: ValidatedLocation?,
    val savedPlaceId: UUID?,
    val notes: String?,
)

data class ValidatedTransportSegmentWrite(
    val id: UUID,
    val position: Int,
    val mode: TransportMode?,
    val customModeLabel: String?,
    val carrier: String?,
    val serviceNumber: String?,
    val departureDate: LocalDate?,
    val departureTime: LocalTime?,
    val departureTimeZone: String?,
    val arrivalDate: LocalDate?,
    val arrivalTime: LocalTime?,
    val arrivalTimeZone: String?,
    val departureLocation: ValidatedLocation?,
    val arrivalLocation: ValidatedLocation?,
    val notes: String?,
)

data class ValidatedTransportWrite(
    val title: String,
    val mode: TransportMode,
    val customModeLabel: String?,
    val showOnItinerary: Boolean,
    val notes: String?,
    val segments: List<ValidatedTransportSegmentWrite>,
)

object TripEventValidator {
    private const val MAX_TRANSPORT_SEGMENTS = 20

    fun validateDayOrigin(
        origin: DayOrigin?,
        fieldPrefix: String,
        errors: MutableList<FieldError>,
    ): ValidatedDayOrigin? {
        if (origin == null) return null
        return when (origin.mode) {
            DayOriginMode.STAY -> {
                val stayId = Validation.parseOptionalUuid(origin.stayId, "$fieldPrefix.stayId", errors)
                if (stayId == null && errors.none { it.field == "$fieldPrefix.stayId" }) {
                    errors.add(FieldError("$fieldPrefix.stayId", "Choose a stay when day origin mode is 'stay'."))
                }
                ValidatedDayOrigin(mode = DayOriginMode.STAY, stayId = stayId)
            }

            DayOriginMode.CUSTOM -> {
                val location = ItineraryValidator.validateLocation(origin.location, "$fieldPrefix.location", errors)
                if (location == null && errors.none { it.field.startsWith("$fieldPrefix.location") }) {
                    errors.add(FieldError("$fieldPrefix.location", "Provide a starting location when mode is 'custom'."))
                }
                ValidatedDayOrigin(mode = DayOriginMode.CUSTOM, location = location)
            }

            DayOriginMode.NONE -> ValidatedDayOrigin(mode = DayOriginMode.NONE)
        }
    }

    fun validateStay(
        request: WriteStayRequest,
        existingNeedsReview: Boolean,
        errors: MutableList<FieldError>,
    ): ValidatedStayWrite {
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val title = Validation.validateRequiredText(request.title, "title", 200, errors)
        val checkInDate = request.checkInDate?.takeIf { it.isNotBlank() }?.let {
            Validation.parseLocalDate(it, "checkInDate", errors)
        }
        val checkInTime = request.checkInTime?.takeIf { it.isNotBlank() }?.let {
            Validation.parseLocalTime(it, "checkInTime", errors)
        }
        val checkOutDate = request.checkOutDate?.takeIf { it.isNotBlank() }?.let {
            Validation.parseLocalDate(it, "checkOutDate", errors)
        }
        val checkOutTime = request.checkOutTime?.takeIf { it.isNotBlank() }?.let {
            Validation.parseLocalTime(it, "checkOutTime", errors)
        }
        val timeZone = Validation.validateTimeZone(request.timeZone, "timeZone", errors)
        val location = ItineraryValidator.validateLocation(request.location, "location", errors)
        val savedPlaceId = Validation.parseOptionalUuid(request.savedPlaceId, "savedPlaceId", errors)
        val notes = Validation.normalizeOptionalText(request.notes, "notes", 10_000, errors)

        if (checkInTime != null && checkInDate == null) {
            errors.add(FieldError("checkInTime", "Provide check-in date when check-in time is set."))
        }
        if (checkOutTime != null && checkOutDate == null) {
            errors.add(FieldError("checkOutTime", "Provide check-out date when check-out time is set."))
        }
        if (!request.tentative && !existingNeedsReview && checkInDate == null) {
            errors.add(FieldError("checkInDate", "Provide a check-in date or mark this stay as tentative."))
        }
        if (checkInDate != null && checkOutDate != null && checkOutDate.isBefore(checkInDate)) {
            errors.add(FieldError("checkOutDate", "Check-out date must not be earlier than check-in date."))
        }

        val checkInMoment = if (checkInDate != null && checkInTime != null) {
            ValidatedMoment(checkInDate, checkInTime, timeZone).also {
                ItineraryValidator.validateDstGap(it, "checkIn", errors)
            }
        } else {
            null
        }
        val checkOutMoment = if (checkOutDate != null && checkOutTime != null) {
            ValidatedMoment(checkOutDate, checkOutTime, timeZone).also {
                ItineraryValidator.validateDstGap(it, "checkOut", errors)
            }
        } else {
            null
        }
        if (checkInMoment != null && checkOutMoment != null) {
            ItineraryValidator.validateMomentOrder(checkInMoment, checkOutMoment, errors, endFieldName = "checkOut")
        }

        val needsReview = !request.tentative && (checkInDate == null || checkOutDate == null)

        return ValidatedStayWrite(
            title = title,
            checkInDate = checkInDate,
            checkInTime = checkInTime,
            checkOutDate = checkOutDate,
            checkOutTime = checkOutTime,
            timeZone = timeZone,
            tentative = request.tentative,
            needsReview = needsReview,
            location = location,
            savedPlaceId = savedPlaceId,
            notes = notes,
        )
    }

    fun validateTransport(
        request: WriteTransportRequest,
        errors: MutableList<FieldError>,
    ): ValidatedTransportWrite {
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val title = Validation.validateRequiredText(request.title, "title", 200, errors)
        val customModeLabel = Validation.normalizeOptionalText(request.customModeLabel, "customModeLabel", 80, errors)
        val notes = Validation.normalizeOptionalText(request.notes, "notes", 10_000, errors)

        if (request.segments.isEmpty()) {
            errors.add(FieldError("segments", "Provide at least one transportation segment."))
        } else if (request.segments.size > MAX_TRANSPORT_SEGMENTS) {
            errors.add(FieldError("segments", "At most $MAX_TRANSPORT_SEGMENTS segments are allowed per journey."))
        }

        val seenIds = mutableSetOf<UUID>()
        val segments = request.segments.take(MAX_TRANSPORT_SEGMENTS).mapIndexed { index, seg ->
            val prefix = "segments[$index]"
            val id = if (seg.id.isNullOrBlank()) {
                UUID.randomUUID()
            } else {
                Validation.parseOptionalUuid(seg.id, "$prefix.id", errors) ?: UUID.randomUUID()
            }
            if (!seenIds.add(id)) {
                errors.add(FieldError("$prefix.id", "Duplicate segment id '$id'."))
            }
            val segCustomLabel = Validation.normalizeOptionalText(seg.customModeLabel, "$prefix.customModeLabel", 80, errors)
            val carrier = Validation.normalizeOptionalText(seg.carrier, "$prefix.carrier", 200, errors)
            val serviceNumber = Validation.normalizeOptionalText(seg.serviceNumber, "$prefix.serviceNumber", 64, errors)
            val depDate = seg.departureDate?.takeIf { it.isNotBlank() }?.let {
                Validation.parseLocalDate(it, "$prefix.departureDate", errors)
            }
            val depTime = seg.departureTime?.takeIf { it.isNotBlank() }?.let {
                Validation.parseLocalTime(it, "$prefix.departureTime", errors)
            }
            val depZone = Validation.validateTimeZone(seg.departureTimeZone, "$prefix.departureTimeZone", errors)
            val arrDate = seg.arrivalDate?.takeIf { it.isNotBlank() }?.let {
                Validation.parseLocalDate(it, "$prefix.arrivalDate", errors)
            }
            val arrTime = seg.arrivalTime?.takeIf { it.isNotBlank() }?.let {
                Validation.parseLocalTime(it, "$prefix.arrivalTime", errors)
            }
            val arrZone = Validation.validateTimeZone(seg.arrivalTimeZone, "$prefix.arrivalTimeZone", errors)
            val depLocation = ItineraryValidator.validateLocation(seg.departureLocation, "$prefix.departureLocation", errors)
            val arrLocation = ItineraryValidator.validateLocation(seg.arrivalLocation, "$prefix.arrivalLocation", errors)
            val segNotes = Validation.normalizeOptionalText(seg.notes, "$prefix.notes", 4000, errors)

            if (depTime != null && depDate == null) {
                errors.add(FieldError("$prefix.departureTime", "Provide departure date when departure time is set."))
            }
            if (arrTime != null && arrDate == null) {
                errors.add(FieldError("$prefix.arrivalTime", "Provide arrival date when arrival time is set."))
            }

            val depMoment = if (depDate != null && depTime != null) {
                ValidatedMoment(depDate, depTime, depZone).also {
                    ItineraryValidator.validateDstGap(it, "$prefix.departure", errors)
                }
            } else {
                null
            }
            val arrMoment = if (arrDate != null && arrTime != null) {
                ValidatedMoment(arrDate, arrTime, arrZone).also {
                    ItineraryValidator.validateDstGap(it, "$prefix.arrival", errors)
                }
            } else {
                null
            }
            if (depMoment != null && arrMoment != null) {
                ItineraryValidator.validateMomentOrder(
                    depMoment,
                    arrMoment,
                    errors,
                    endFieldName = "$prefix.arrival",
                )
            } else if (depDate != null && arrDate != null) {
                val crossZone = depZone != null && arrZone != null && depZone != arrZone
                val earliestAllowed = if (crossZone) depDate.minusDays(1) else depDate
                if (arrDate.isBefore(earliestAllowed)) {
                    errors.add(FieldError("$prefix.arrivalDate", "Arrival date must not be earlier than departure date."))
                }
            }

            ValidatedTransportSegmentWrite(
                id = id,
                position = index,
                mode = seg.mode,
                customModeLabel = segCustomLabel,
                carrier = carrier,
                serviceNumber = serviceNumber,
                departureDate = depDate,
                departureTime = depTime,
                departureTimeZone = depZone,
                arrivalDate = arrDate,
                arrivalTime = arrTime,
                arrivalTimeZone = arrZone,
                departureLocation = depLocation,
                arrivalLocation = arrLocation,
                notes = segNotes,
            )
        }

        return ValidatedTransportWrite(
            title = title,
            mode = request.mode,
            customModeLabel = customModeLabel,
            showOnItinerary = request.showOnItinerary,
            notes = notes,
            segments = segments,
        )
    }
}
