package app.illuc.backend.planner

import app.illuc.backend.itinerary.PlannerProgress
import app.illuc.backend.itinerary.TravelLegMode
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class PlannerRequest(
    val expectedRevision: Long,
    val dayDate: String,
    val flexibleStopIds: List<String> = emptyList(),
    val rainyHours: List<Int> = emptyList(),
    val allowRouting: Boolean = false,
    val stopId: String? = null,
    val progress: PlannerProgress? = null,
    val departureTime: String? = null,
)

@Serializable
data class ApplyPlannerRequest(val expectedRevision: Long, val optionId: String)

@Serializable
data class PlannerRow(
    val stopId: String,
    val fixed: Boolean,
    val startTime: String? = null,
    val durationMinutes: Int? = null,
    val progress: PlannerProgress = PlannerProgress.PLANNED,
    val departureTime: String? = null,
    val travelMinutes: Int? = null,
    val mode: TravelLegMode? = null,
)

@Serializable
data class PlannerOption(
    val title: String,
    val reason: String,
    val rows: List<PlannerRow>,
    val changedStopIds: List<String>,
    val savedMinutes: Int? = null,
    val warning: String? = null,
    val id: String = UUID.randomUUID().toString(),
)

@Serializable
data class PlannerPreview(
    val current: List<PlannerRow>,
    val options: List<PlannerOption>,
    val message: String? = null,
)
