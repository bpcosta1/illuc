package app.illuc.android.ui.maps

import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.state.TripWorkspaceTab

/**
 * Isolated trip workspace navigation helpers for issue #6.
 * Keeps undated-trip landing rules and in-trip Back history cleanly separated from
 * TripMapScreen layout and #3/#4 domain code.
 */
object TripWorkspaceNav {
    fun isUndatedEmptyTrip(trip: Trip, daysCount: Int): Boolean =
        trip.startDate.isNullOrBlank() && trip.endDate.isNullOrBlank() && daysCount == 0

    fun resolveInitialDestination(snapshot: TripSnapshot, daysCount: Int): TripWorkspaceTab =
        if (isUndatedEmptyTrip(snapshot.trip, daysCount)) {
            TripWorkspaceTab.SAVED
        } else {
            TripWorkspaceTab.PLAN
        }

    fun pushTabHistory(
        history: List<TripWorkspaceTab>,
        current: TripWorkspaceTab,
        next: TripWorkspaceTab,
    ): List<TripWorkspaceTab> {
        if (current == next) return history
        return (history.filterNot { it == current } + current).takeLast(6)
    }

    fun popTabHistory(
        history: List<TripWorkspaceTab>,
    ): Pair<TripWorkspaceTab?, List<TripWorkspaceTab>> {
        if (history.isEmpty()) return null to emptyList()
        return history.last() to history.dropLast(1)
    }
}
