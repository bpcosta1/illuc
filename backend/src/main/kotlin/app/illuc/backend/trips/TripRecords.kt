package app.illuc.backend.trips

import app.illuc.backend.auth.TripRole
import app.illuc.backend.auth.UserSummary
import app.illuc.backend.itinerary.BookingCategory
import app.illuc.backend.itinerary.DayOrigin
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.PlannerProgress
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.ValidatedLocation
import app.illuc.backend.itinerary.ValidatedMoment
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

data class TripRecord(
    val id: UUID,
    val title: String,
    val description: String?,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
    val homeTimeZone: String?,
    val destination: Location?,
    val revision: Long,
    val createdAt: Instant,
    val updatedAt: Instant,
    val ownerId: UUID,
    val owner: UserSummary,
    val role: TripRole,
    val memberCount: Int,
) {
    fun toDto(): Trip = Trip(
        id = id.toString(),
        title = title,
        description = description,
        startDate = startDate?.toString(),
        endDate = endDate?.toString(),
        homeTimeZone = homeTimeZone,
        destination = destination,
        revision = revision,
        createdAt = createdAt.toString(),
        updatedAt = updatedAt.toString(),
        role = role,
        owner = owner,
        memberCount = memberCount,
    )
}

data class StopRecord(
    val id: UUID,
    val tripId: UUID,
    val dayDate: LocalDate,
    val position: Int,
    val category: StopCategory,
    val title: String,
    val start: ValidatedMoment?,
    val end: ValidatedMoment?,
    val durationMinutes: Int? = null,
    val location: ValidatedLocation?,
    val arrivalLocation: ValidatedLocation?,
    val notes: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
    val savedPlaceId: UUID? = null,
    val progress: PlannerProgress = PlannerProgress.PLANNED,
    val departureTime: String? = null,
)

data class TripDayRecord(
    val tripId: UUID,
    val dayDate: LocalDate,
    val title: String?,
    val notes: String?,
    val origin: DayOrigin? = null,
)

data class TripBookingRecord(
    val id: UUID,
    val tripId: UUID,
    val title: String,
    val category: BookingCategory,
    val provider: String?,
    val referenceCode: String?,
    val url: String?,
    val notes: String?,
    val start: ValidatedMoment?,
    val end: ValidatedMoment?,
    val createdAt: Instant,
    val updatedAt: Instant,
)

data class StopShiftUpdate(
    val stopId: UUID,
    val dayDate: LocalDate,
    val position: Int,
    val start: ValidatedMoment?,
    val end: ValidatedMoment?,
)
