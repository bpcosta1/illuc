package app.illuc.android.data.model

import kotlinx.serialization.Serializable

enum class PlannerProgress(val apiValue: String, val label: String) {
    PLANNED("planned", "Planned"),
    COMPLETED("completed", "Completed"),
    DELAYED("delayed", "Delayed"),
    SKIPPED("skipped", "Skipped");

    companion object {
        fun fromApi(value: String?) = entries.firstOrNull { it.apiValue == value } ?: PLANNED
    }
}

@Serializable
internal data class PlannerRequest(
    val expectedRevision: Long,
    val dayDate: String,
    val allowRouting: Boolean,
    val rainyHours: List<Int> = emptyList(),
    val flexibleStopIds: List<String> = emptyList(),
    val stopId: String? = null,
    val progress: String? = null,
    val departureTime: String? = null,
)

@Serializable
data class PlannerRow(
    val stopId: String,
    val startTime: String? = null,
    val durationMinutes: Int? = null,
    val progress: String? = null,
    val departureTime: String? = null,
    val travelMinutes: Int? = null,
    val mode: String? = null,
    val fixed: Boolean,
)

@Serializable
data class PlannerOption(
    val id: String,
    val title: String,
    val reason: String,
    val rows: List<PlannerRow>,
    val changedStopIds: List<String>,
    val savedMinutes: Int? = null,
    val warning: String? = null,
)

@Serializable
data class PlannerPreview(
    val current: List<PlannerRow>,
    val options: List<PlannerOption>,
    val message: String? = null,
)

@Serializable
internal data class ApplyPlannerRequest(val expectedRevision: Long, val optionId: String)
