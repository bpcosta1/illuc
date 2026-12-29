package app.illuc.android.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.MapLookup
import app.illuc.android.data.model.MapCapabilities
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.ui.components.EditorSheet
import app.illuc.android.ui.components.IllucLabeledTextField
import app.illuc.android.ui.components.menuBackdrop
import app.illuc.android.ui.components.rememberMenuBackdrop
import app.illuc.android.ui.maps.ResolvedTripSearchScope
import app.illuc.android.ui.state.StopDraft
import app.illuc.android.ui.state.StopEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StopEditorScreen(
    state: StopEditorUiState,
    savedPlaces: List<SavedPlace>,
    tripBookings: List<TripBooking> = emptyList(),
    tripTickets: List<TicketWithOfflineState> = emptyList(),
    tripHomeTimeZone: String?,
    tripDestination: PlaceLocation?,
    searchScope: ResolvedTripSearchScope? = null,
    isOnline: Boolean,
    onUpdateDraft: ((StopDraft) -> StopDraft) -> Unit,
    onSave: () -> Unit,
    onCreateNewTicket: () -> Unit = {},
    mapsCapabilities: MapCapabilities?,
    onLocationLookup: suspend (MapLookup, Map<String, String>) -> ApiResult<List<PlaceLocation>>,
    onReloadConflict: (keepDraft: Boolean) -> Unit,
    onClose: () -> Unit,
    schedulePreviewContent: (@Composable (onAdjustTime: () -> Unit, onMoveDay: () -> Unit) -> Unit)? = null,
) {
    val colors = LocalIllucColors.current
    val draft = state.draft
    val isTravelLeg = draft.category == StopCategory.FLIGHT || draft.category == StopCategory.TRANSIT
    val isLodging = draft.category == StopCategory.LODGING
    val linkedSavedPlace = remember(draft.savedPlaceId, savedPlaces) {
        draft.savedPlaceId?.let { id -> savedPlaces.firstOrNull { it.id == id } }
    }

    var tzPickerTarget by remember { mutableStateOf<TimeZoneTarget?>(null) }
    var dateTarget by remember { mutableStateOf<StopDateTarget?>(null) }
    var timeTarget by remember { mutableStateOf<StopTimeTarget?>(null) }

    var showEndMoment by rememberSaveable(draft.stopId) {
        mutableStateOf(
            draft.endTime.isNotBlank() ||
                draft.category == StopCategory.FLIGHT ||
                draft.category == StopCategory.TRANSIT ||
                draft.category == StopCategory.LODGING,
        )
    }
    var showArrivalSection by rememberSaveable(draft.stopId) {
        mutableStateOf(
            draft.arrivalLocationName.isNotBlank() ||
                draft.arrivalLocationAddress.isNotBlank() ||
                draft.category == StopCategory.FLIGHT ||
                draft.category == StopCategory.TRANSIT,
        )
    }
    var showCoordinates by rememberSaveable(draft.stopId) { mutableStateOf(false) }

    val coordinatesHaveErrors = state.fieldErrors.keys.any {
        it.endsWith(".latitude") || it.endsWith(".longitude")
    }
    val coordinatesVisible = showCoordinates || coordinatesHaveErrors

    val startRefDate = remember(draft.startDate, draft.dayDate) {
        DateTimeFormatting.parseLocalDate(draft.startDate.ifBlank { draft.dayDate })
    }
    val endRefDate = remember(draft.endDate, draft.startDate, draft.dayDate) {
        DateTimeFormatting.parseLocalDate(draft.endDate.ifBlank { draft.startDate.ifBlank { draft.dayDate } })
    }

    val schedulePreview = remember(
        draft.dayDate,
        draft.startDate,
        draft.startTime,
        draft.startTimeZone,
        draft.endDate,
        draft.endTime,
        draft.endTimeZone,
        tripHomeTimeZone,
    ) {
        DateTimeFormatting.formatStopTimeRange(
            dayDate = draft.dayDate,
            start = draft.buildStartMoment(),
            end = draft.buildEndMoment(),
            fallbackTimeZone = tripHomeTimeZone,
        )
    }

    StopEditorPickerDialogs(
        draft = draft,
        isTravelLeg = isTravelLeg,
        tripHomeTimeZone = tripHomeTimeZone,
        startRefDate = startRefDate,
        endRefDate = endRefDate,
        tzPickerTarget = tzPickerTarget,
        dateTarget = dateTarget,
        timeTarget = timeTarget,
        onDismissTz = { tzPickerTarget = null },
        onDismissDate = { dateTarget = null },
        onDismissTime = { timeTarget = null },
        onUpdateDraft = onUpdateDraft,
    )

    val menuBackdrop = rememberMenuBackdrop()
    EditorSheet(
        // The modal sheet already dims the window behind it.
        modifier = Modifier.menuBackdrop(menuBackdrop, dimAmount = 0f),
        title = if (draft.isEditing) "Edit stop" else "Add stop",
        confirm = "Save stop",
        onClose = onClose,
        onSave = onSave,
        enabled = !state.isReloading && state.conflict == null,
        saving = state.isSaving,
    ) {
        StopEditorStatusBanners(
            state = state,
            isOnline = isOnline,
            onReloadConflict = onReloadConflict,
        )

        StopLocationLookup(
            place = draft.buildLocation(),
            initiallyOpen = !draft.isEditing,
            savedPlaces = savedPlaces,
            tripDestination = tripDestination,
            searchScope = searchScope,
            capabilities = mapsCapabilities,
            online = isOnline,
            lookup = onLocationLookup,
            onSelected = { place ->
                onUpdateDraft { it.withSelectedLocation(place, selectedSavedPlaceId = null) }
            },
            onSelectedSavedPlace = { saved ->
                onUpdateDraft { it.withSelectedLocation(saved.location, selectedSavedPlaceId = saved.id) }
            },
            onClearPlace = { onUpdateDraft { it.withClearedLocation() } },
            onUseZone = { zone -> onUpdateDraft { it.copy(startTimeZone = zone) } },
        )

        if (linkedSavedPlace != null) {
            LinkedSavedPlaceCard(
                linkedSavedPlace = linkedSavedPlace,
                onCopyNote = { savedNote ->
                    onUpdateDraft { cur ->
                        val existing = cur.notes.trim()
                        val merged = if (existing.isEmpty()) savedNote else "$existing\n$savedNote"
                        cur.copy(notes = merged)
                    }
                },
            )
        }

        IllucLabeledTextField(
            value = draft.title,
            onValueChange = { v -> onUpdateDraft { it.withRenamedTitle(v) } },
            label = "Stop title *",
            placeholder = {
                Text(
                    when (draft.category) {
                        StopCategory.FLIGHT -> "e.g. Flight LO 79 Warsaw to Tokyo"
                        StopCategory.LODGING -> "e.g. Hotel check-in"
                        else -> "e.g. Morning walk in Old Town"
                    },
                )
            },
            singleLine = true,
            isError = state.fieldErrors["title"] != null,
            supportingText = state.fieldErrors["title"]?.let { msg -> { Text(msg, color = colors.error) } },
            modifier = Modifier.fillMaxWidth(),
        )

        StopCategorySelector(
            category = draft.category,
            onSelect = { category -> onUpdateDraft { it.copy(category = category) } },
        )

        StopEditorScheduleSection(
            state = state,
            isTravelLeg = isTravelLeg,
            isLodging = isLodging,
            showEndMoment = showEndMoment,
            onShowEndMomentChange = { showEndMoment = it },
            startRefDate = startRefDate,
            endRefDate = endRefDate,
            schedulePreview = schedulePreview,
            onOpenDatePicker = { dateTarget = it },
            onOpenTimePicker = { timeTarget = it },
            onOpenTimeZonePicker = { tzPickerTarget = it },
            onUpdateDraft = onUpdateDraft,
            schedulePreviewContent = schedulePreviewContent,
        )

        HorizontalDivider(color = colors.divider)

        StopEditorLocationSection(
            state = state,
            isTravelLeg = isTravelLeg,
            showArrivalSection = showArrivalSection,
            onShowArrivalSectionChange = { showArrivalSection = it },
            coordinatesVisible = coordinatesVisible,
            coordinatesHaveErrors = coordinatesHaveErrors,
            onToggleCoordinates = { showCoordinates = it },
            savedPlaces = savedPlaces,
            tripDestination = tripDestination,
            searchScope = searchScope,
            mapsCapabilities = mapsCapabilities,
            isOnline = isOnline,
            onLocationLookup = onLocationLookup,
            onUpdateDraft = onUpdateDraft,
        )

        HorizontalDivider(color = colors.divider)

        IllucLabeledTextField(
            value = draft.notes,
            onValueChange = { v -> onUpdateDraft { it.copy(notes = v) } },
            label = "Visit notes (visible to trip members)",
            placeholder = { Text("Meet-up notes, terminal info, check-in window, seat numbers") },
            singleLine = false,
            minLines = 3,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth(),
        )

        HorizontalDivider(color = colors.divider)

        StopEditorBookingsSection(
            linkedBookingIds = draft.linkedBookingIds,
            tripBookings = tripBookings,
            tripTickets = tripTickets,
            isOnline = isOnline,
            onCreateNewTicket = onCreateNewTicket,
            onUpdateDraft = onUpdateDraft,
        )
    }
}
