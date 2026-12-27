package app.illuc.backend.itinerary

import app.illuc.backend.http.FieldError
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class TravelLegMode(val dbValue: String) {
    @SerialName("walking")
    WALKING("walking"),

    @SerialName("cycling")
    CYCLING("cycling"),

    @SerialName("driving")
    DRIVING("driving"),

    @SerialName("transit")
    TRANSIT("transit"),

    @SerialName("skip")
    SKIP("skip"),
    ;

    companion object {
        fun fromDbValue(value: String): TravelLegMode = entries.firstOrNull { it.dbValue == value } ?: WALKING
    }
}

@Serializable
data class TravelLegPreference(
    val fromEndpoint: String,
    val toEndpoint: String,
    val mode: TravelLegMode,
    val manualDurationMinutes: Int? = null,
    val updatedAt: String,
)

@Serializable
data class WriteTravelLegPreferenceRequest(
    val expectedRevision: Long,
    val fromEndpoint: String,
    val toEndpoint: String,
    val mode: TravelLegMode,
    val manualDurationMinutes: Int? = null,
)

data class ValidatedTravelLegPreference(
    val fromEndpoint: String,
    val toEndpoint: String,
    val mode: TravelLegMode,
    val manualDurationMinutes: Int?,
)

object TravelPreferenceValidator {
    const val MIN_VISIT_DURATION_MINUTES = 1
    const val MAX_VISIT_DURATION_MINUTES = 10_080
    const val MIN_MANUAL_TRANSIT_MINUTES = 1
    const val MAX_MANUAL_TRANSIT_MINUTES = 1_440
    const val MAX_PREFERENCES_PER_TRIP = 500

    private val ENDPOINT_PATTERN = Regex("^(stop|stay|arrival|origin):[A-Za-z0-9_-]{1,128}$")

    fun validateVisitDuration(
        durationMinutes: Int?,
        errors: MutableList<FieldError>,
        fieldName: String = "durationMinutes",
    ): Int? {
        if (durationMinutes == null) return null
        if (durationMinutes !in MIN_VISIT_DURATION_MINUTES..MAX_VISIT_DURATION_MINUTES) {
            errors.add(
                FieldError(
                    fieldName,
                    "Duration must be between $MIN_VISIT_DURATION_MINUTES and $MAX_VISIT_DURATION_MINUTES minutes.",
                ),
            )
            return null
        }
        return durationMinutes
    }

    fun validateEndpoint(
        raw: String?,
        fieldName: String,
        errors: MutableList<FieldError>,
    ): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || !ENDPOINT_PATTERN.matches(trimmed)) {
            errors.add(
                FieldError(
                    fieldName,
                    "Must be a valid endpoint reference such as stop:<id>, stay:<id>, arrival:<id>, or origin:<id>.",
                ),
            )
            return trimmed
        }
        return trimmed
    }

    fun validateWriteRequest(
        request: WriteTravelLegPreferenceRequest,
        errors: MutableList<FieldError>,
    ): ValidatedTravelLegPreference {
        val from = validateEndpoint(request.fromEndpoint, "fromEndpoint", errors)
        val to = validateEndpoint(request.toEndpoint, "toEndpoint", errors)
        if (from.isNotEmpty() && from == to) {
            errors.add(FieldError("toEndpoint", "Destination endpoint must differ from origin endpoint."))
        }
        val manualMinutes = request.manualDurationMinutes
        when (request.mode) {
            TravelLegMode.TRANSIT -> {
                if (manualMinutes == null || manualMinutes !in MIN_MANUAL_TRANSIT_MINUTES..MAX_MANUAL_TRANSIT_MINUTES) {
                    errors.add(
                        FieldError(
                            "manualDurationMinutes",
                            "Public transport mode requires a duration between $MIN_MANUAL_TRANSIT_MINUTES and $MAX_MANUAL_TRANSIT_MINUTES minutes.",
                        ),
                    )
                }
            }

            else -> {
                if (manualMinutes != null) {
                    errors.add(
                        FieldError(
                            "manualDurationMinutes",
                            "Manual duration is only allowed when mode is 'transit'.",
                        ),
                    )
                }
            }
        }
        return ValidatedTravelLegPreference(
            fromEndpoint = from,
            toEndpoint = to,
            mode = request.mode,
            manualDurationMinutes = if (request.mode == TravelLegMode.TRANSIT) manualMinutes else null,
        )
    }
}
