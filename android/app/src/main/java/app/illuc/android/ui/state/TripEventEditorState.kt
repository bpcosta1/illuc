package app.illuc.android.ui.state

import app.illuc.android.data.api.WriteDayOriginRequest
import app.illuc.android.data.api.WriteStayRequest
import app.illuc.android.data.api.WriteTransportRequest

sealed interface TripEventDraft {
    data class Stay(val id: String?, val request: WriteStayRequest, val needsReview: Boolean = false) : TripEventDraft
    data class Transport(val id: String?, val request: WriteTransportRequest) : TripEventDraft
    data class Origin(val date: String, val request: WriteDayOriginRequest) : TripEventDraft
}

data class TripEventEditorState(
    val tripId: String,
    val draft: TripEventDraft,
    val saving: Boolean = false,
    val error: String? = null,
)
