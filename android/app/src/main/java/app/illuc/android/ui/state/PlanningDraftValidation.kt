package app.illuc.android.ui.state

import app.illuc.android.ui.maps.point
import app.illuc.android.util.DateTimeFormatting
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

internal fun validateTripDraft(draft: TripDraft): Map<String, String> {
    val errors = linkedMapOf<String, String>()
    if (draft.title.trim().isEmpty()) {
        errors["title"] = "Trip title is required."
    }
    val destination = draft.destination
    if (destination != null && (destination.name.isBlank() || destination.point() == null)) {
        errors["destination"] = "Choose a destination with valid coordinates."
    }
    val startStr = draft.startDate.trim()
    val endStr = draft.endDate.trim()
    val parsedStart = if (startStr.isNotEmpty()) {
        DateTimeFormatting.parseLocalDate(startStr) ?: run {
            errors["startDate"] = "Choose a valid start date."
            null
        }
    } else {
        null
    }
    val parsedEnd = if (endStr.isNotEmpty()) {
        DateTimeFormatting.parseLocalDate(endStr) ?: run {
            errors["endDate"] = "Choose a valid end date."
            null
        }
    } else {
        null
    }
    if (parsedStart != null && parsedEnd != null && parsedEnd.isBefore(parsedStart)) {
        errors["endDate"] = "End date cannot be before start date."
    }
    val tz = draft.homeTimeZone.trim()
    if (tz.isNotEmpty() && !DateTimeFormatting.isValidTimeZone(tz)) {
        errors["homeTimeZone"] = "Choose a valid time zone."
    }
    return errors
}

internal fun validateStopDraft(draft: StopDraft): Map<String, String> {
    val errors = linkedMapOf<String, String>()
    if (draft.title.trim().isEmpty()) {
        errors["title"] = "Stop title is required."
    }
    if (!DateTimeFormatting.isValidIsoDate(draft.dayDate.trim())) {
        errors["dayDate"] = "Choose a valid day."
    }
    val durationRaw = draft.durationMinutes.trim()
    if (durationRaw.isNotEmpty()) {
        val parsedDuration = durationRaw.toIntOrNull()
        if (parsedDuration == null || parsedDuration !in 1..10_080) {
            errors["durationMinutes"] = "Enter duration between 1 and 10080 minutes."
        }
    }

    val startTimeStr = draft.startTime.trim()
    val endTimeStr = draft.endTime.trim()
    val startDateStr = draft.startDate.trim().ifEmpty { draft.dayDate.trim() }
    val endDateStr = draft.endDate.trim().ifEmpty { startDateStr }

    val parsedStartDate = DateTimeFormatting.parseLocalDate(startDateStr)
    val parsedStartTime = DateTimeFormatting.parseLocalTime(startTimeStr)
    val startTz = draft.startTimeZone.trim()

    if (startTimeStr.isNotEmpty()) {
        if (parsedStartTime == null) {
            errors["start.time"] = "Use 24-hour HH:mm format."
        }
        if (parsedStartDate == null) {
            errors["start.date"] = "Choose a valid start date."
        }
        if (startTz.isNotEmpty() && !DateTimeFormatting.isValidTimeZone(startTz)) {
            errors["start.timeZone"] = "Choose a valid time zone."
        }
    }

    val parsedEndDate = DateTimeFormatting.parseLocalDate(endDateStr)
    val parsedEndTime = DateTimeFormatting.parseLocalTime(endTimeStr)
    val endTz = draft.endTimeZone.trim()

    if (endTimeStr.isNotEmpty()) {
        if (parsedEndTime == null) {
            errors["end.time"] = "Use 24-hour HH:mm format."
        }
        if (parsedEndDate == null) {
            errors["end.date"] = "Choose a valid end date."
        }
        if (endTz.isNotEmpty() && !DateTimeFormatting.isValidTimeZone(endTz)) {
            errors["end.timeZone"] = "Choose a valid time zone."
        }
    }

    if (parsedStartDate != null && parsedStartTime != null && parsedEndDate != null && parsedEndTime != null) {
        val startZoneValid = startTz.isNotEmpty() && DateTimeFormatting.isValidTimeZone(startTz)
        val endZoneValid = endTz.isNotEmpty() && DateTimeFormatting.isValidTimeZone(endTz)
        if (startZoneValid && endZoneValid) {
            val startInstant = ZonedDateTime.of(parsedStartDate, parsedStartTime, ZoneId.of(startTz)).toInstant()
            val endInstant = ZonedDateTime.of(parsedEndDate, parsedEndTime, ZoneId.of(endTz)).toInstant()
            if (endInstant.isBefore(startInstant)) {
                errors["end"] = "Arrival or end time cannot be earlier than start time."
            }
        } else if (startTz.isEmpty() && endTz.isEmpty()) {
            val startLdt = LocalDateTime.of(parsedStartDate, parsedStartTime)
            val endLdt = LocalDateTime.of(parsedEndDate, parsedEndTime)
            if (endLdt.isBefore(startLdt)) {
                errors["end"] = "Arrival or end time cannot be earlier than start time."
            }
        }
    }

    validateCoordinatePair(
        latRaw = draft.locationLatitude.trim(),
        lngRaw = draft.locationLongitude.trim(),
        hasName = draft.locationName.trim().isNotEmpty(),
        prefix = "location",
        errors = errors,
    )
    validateCoordinatePair(
        latRaw = draft.arrivalLocationLatitude.trim(),
        lngRaw = draft.arrivalLocationLongitude.trim(),
        hasName = draft.arrivalLocationName.trim().isNotEmpty(),
        prefix = "arrivalLocation",
        errors = errors,
    )

    draft.bookings.forEachIndexed { index, b ->
        val anyFilled = b.provider.isNotBlank() || b.url.isNotBlank() || b.notes.isNotBlank() || b.referenceCode.isNotBlank()
        if (anyFilled && b.referenceCode.trim().isEmpty()) {
            errors["bookings[$index].referenceCode"] = "Reference code is required."
        }
        val url = b.url.trim()
        if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) {
            errors["bookings[$index].url"] = "URL must start with http:// or https://."
        }
    }

    return errors
}

private fun validateCoordinatePair(
    latRaw: String,
    lngRaw: String,
    hasName: Boolean,
    prefix: String,
    errors: MutableMap<String, String>,
) {
    if ((latRaw.isNotEmpty() || lngRaw.isNotEmpty()) && !hasName) {
        errors["$prefix.name"] = "Add a place name to save coordinates."
    }
    if (latRaw.isNotEmpty()) {
        val lat = latRaw.toDoubleOrNull()
        if (lat == null || lat < -90.0 || lat > 90.0) {
            errors["$prefix.latitude"] = "Latitude must be between -90 and 90."
        }
    }
    if (lngRaw.isNotEmpty()) {
        val lng = lngRaw.toDoubleOrNull()
        if (lng == null || lng < -180.0 || lng > 180.0) {
            errors["$prefix.longitude"] = "Longitude must be between -180 and 180."
        }
    }
}
