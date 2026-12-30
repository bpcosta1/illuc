package app.illuc.android.ui.maps

import android.content.Context
import androidx.compose.runtime.Composable
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.screens.TicketChoicesDialog
import app.illuc.android.ui.screens.openExternalWebUrl
import app.illuc.android.ui.state.IllucUiState
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.util.TripPlanningLogic

internal class TripWorkspaceTickets(
    private val context: Context,
    private val snapshot: TripSnapshot,
    private val session: ActiveSession,
    private val isOnline: Boolean,
    private val sheets: TripWorkspaceSheetState,
    private val viewModel: IllucViewModel,
) {
    fun openTicket(booking: TripBooking, item: TicketWithOfflineState) {
        if (item.ticket.isIssuerOnly) {
            item.ticket.url?.let { openExternalWebUrl(context, it) }
        } else {
            viewModel.openTicketViewer(item.ticket, booking)
        }
    }

    private fun openChosenPass(booking: TripBooking, item: TicketWithOfflineState) {
        val canOpen = if (item.ticket.isIssuerOnly) {
            isOnline && !item.ticket.url.isNullOrBlank()
        } else {
            item.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE || isOnline
        }
        if (canOpen) openTicket(booking, item)
        else sheets.selectedBookingDetailId = booking.id
    }

    fun openTicketShortcut(booking: TripBooking, bookingTickets: List<TicketWithOfflineState>, stopId: String) {
        val choices = TripPlanningLogic.selectRelevantTickets(snapshot, bookingTickets, session.userId, stopId = stopId)
        when {
            choices.size > 1 -> sheets.ticketChoiceTarget = booking.id to stopId
            choices.size == 1 -> openChosenPass(booking, choices.single().ticketState)
            else -> sheets.selectedBookingDetailId = booking.id
        }
    }

    @Composable
    fun TicketChoiceDialog(
        ticketsByBookingId: Map<String, List<TicketWithOfflineState>>,
        uiState: IllucUiState,
    ) {
        sheets.ticketChoiceTarget?.let { (bookingId, stopId) ->
            val choices = TripPlanningLogic.selectRelevantTickets(
                snapshot, ticketsByBookingId[bookingId].orEmpty(), session.userId, stopId = stopId,
            )
            if (choices.isNotEmpty()) {
                TicketChoicesDialog(
                    choices = choices,
                    members = uiState.tripMembersCache,
                    isOnline = isOnline,
                    onSelect = { choice ->
                        sheets.ticketChoiceTarget = null
                        openChosenPass(choice.booking, choice.ticketState)
                    },
                    onDismiss = { sheets.ticketChoiceTarget = null },
                )
            }
        }
    }
}
