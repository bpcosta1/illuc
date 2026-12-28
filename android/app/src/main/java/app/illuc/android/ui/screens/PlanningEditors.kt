package app.illuc.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import app.illuc.android.ui.components.tripCover
import app.illuc.android.ui.maps.OfflineReadinessPanel
import app.illuc.android.ui.maps.TripOfflineReadiness
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bed
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Church
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsTransit
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Museum
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.illuc.android.data.local.TicketFileValidator
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlaceCollection
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.ConfirmDestructiveDialog
import app.illuc.android.ui.components.ConflictDraftBanner
import app.illuc.android.ui.components.DatePickerField
import app.illuc.android.ui.components.EditorSheet
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.components.IllucDatePickerDialog
import app.illuc.android.ui.components.IllucLabeledTextField
import app.illuc.android.ui.components.IllucTimePickerDialog
import app.illuc.android.ui.components.destructiveColor
import app.illuc.android.ui.state.BookingEditorUiState
import app.illuc.android.ui.state.CollectionEditorUiState
import app.illuc.android.ui.state.DayEditorUiState
import app.illuc.android.ui.state.MoveStopDialogState
import app.illuc.android.ui.state.TicketEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.FeaturedTicketItem
import app.illuc.android.util.TimeZoneCatalog
import app.illuc.android.util.TripPlanningLogic
import java.io.ByteArrayOutputStream

internal fun copyTextToClipboard(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
}

internal fun openExternalWebUrl(context: Context, url: String) {
    val trimmed = url.trim()
    if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, trimmed.toUri()))
    } catch (_: Exception) {
        // Ignore when no browser is available.
    }
}

internal fun openExternalDirections(
    context: Context,
    location: PlaceLocation,
    onFallbackCopy: (String) -> Unit,
    origin: PlaceLocation? = null,
    mode: app.illuc.android.data.model.RouteMode = app.illuc.android.data.model.RouteMode.WALKING,
) {
    val handoff = TripPlanningLogic.buildDirectionsHandoff(location, origin, mode) ?: return
    val launched = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, handoff.uri.toUri()))
    }.isSuccess || (handoff.fallbackGeoUri != null && runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, handoff.fallbackGeoUri.toUri()))
    }.isSuccess)
    if (!launched) {
        val text = location.address?.takeIf { it.isNotBlank() } ?: location.name
        if (text.isNotBlank()) {
            copyTextToClipboard(context, "Address", text)
            onFallbackCopy("No maps app found. Address copied.")
        }
    }
}

internal fun savedPlaceCategoryIcon(place: PlaceLocation): ImageVector {
    val hint = listOfNotNull(place.metadata?.category, place.name).joinToString(" ").lowercase()
    return when {
        "museum" in hint || "palace" in hint || "palácio" in hint || "gallery" in hint -> Icons.Rounded.Museum
        "book" in hint || "livraria" in hint || "library" in hint -> Icons.AutoMirrored.Rounded.MenuBook
        "café" in hint || "cafe" in hint || "coffee" in hint || "bakery" in hint -> Icons.Rounded.LocalCafe
        "church" in hint || "cathedral" in hint || "basilica" in hint || "temple" in hint -> Icons.Rounded.Church
        "park" in hint || "garden" in hint || "trail" in hint || "viewpoint" in hint -> Icons.Rounded.Park
        "restaurant" in hint || "food" in hint || "bistro" in hint || "dining" in hint -> Icons.Rounded.Restaurant
        "hotel" in hint || "hostel" in hint || "lodging" in hint || "stay" in hint -> Icons.Rounded.Bed
        "station" in hint || "train" in hint || "metro" in hint || "transit" in hint -> Icons.Rounded.DirectionsTransit
        "airport" in hint || "flight" in hint -> Icons.Rounded.Flight
        "shop" in hint || "market" in hint -> Icons.Rounded.ShoppingBag
        else -> Icons.Rounded.Place
    }
}

internal fun bookingCategoryIcon(category: BookingCategory, title: String = ""): ImageVector = when (category) {
    BookingCategory.TRANSPORT -> Icons.Rounded.DirectionsTransit
    BookingCategory.STAY -> Icons.Rounded.Bed
    BookingCategory.FOOD -> Icons.Rounded.Restaurant
    BookingCategory.ACTIVITY -> {
        val lower = title.lowercase()
        if ("museum" in lower || "palácio" in lower || "palace" in lower || "tour" in lower) {
            Icons.Rounded.Museum
        } else {
            Icons.Rounded.Explore
        }
    }
    BookingCategory.OTHER -> Icons.Rounded.ConfirmationNumber
}

@Composable
fun DayEditorSheet(
    state: DayEditorUiState,
    isOnline: Boolean,
    onUpdate: ((DayEditorUiState) -> DayEditorUiState) -> Unit,
    onSave: () -> Unit,
    onReloadConflict: (keepDraft: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalIllucColors.current
    EditorSheet(
        title = DateTimeFormatting.formatMapDayPill(state.date),
        confirm = "Save day",
        onClose = onClose,
        onSave = onSave,
        enabled = isOnline && state.conflict == null,
        saving = state.isSaving,
    ) {
        if (!isOnline) {
            Text(
                text = "Connect to the server to save day details.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        }
        state.conflict?.let { conflict ->
            ConflictDraftBanner(
                message = conflict.message,
                expectedRevision = conflict.expectedRevision,
                currentRevision = conflict.currentRevision,
                isReloading = false,
                onReloadKeepDraft = { onReloadConflict(true) },
                onReloadDiscardDraft = { onReloadConflict(false) },
            )
        }
        state.errorMessage?.let { err ->
            Text(err, color = destructiveColor, style = MaterialTheme.typography.bodySmall)
        }
        IllucLabeledTextField(
            label = "Day title",
            value = state.title,
            onValueChange = { v -> onUpdate { it.copy(title = v.take(200)) } },
            placeholder = { Text("e.g. Old town & riverside, or Rest day") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        IllucLabeledTextField(
            label = "Day note",
            value = state.notes,
            onValueChange = { v -> onUpdate { it.copy(notes = v.take(4000)) } },
            placeholder = { Text("Reminders for this day, visible to trip members") },
            singleLine = false,
            minLines = 3,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "Day titles and notes are shared with all members of this trip and stay saved even on an empty rest day. Leave both blank to clear.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryText,
        )
    }
}

@Composable
fun CollectionEditorSheet(
    state: CollectionEditorUiState,
    savedPlaces: List<SavedPlace>,
    isOnline: Boolean,
    onUpdate: ((CollectionEditorUiState) -> CollectionEditorUiState) -> Unit,
    onSave: () -> Unit,
    onReloadConflict: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalIllucColors.current
    EditorSheet(
        title = if (state.isEditing) "Edit collection" else "New collection",
        confirm = "Save collection",
        onClose = onClose,
        onSave = onSave,
        enabled = isOnline && state.conflict == null && state.name.isNotBlank(),
        saving = state.isSaving,
    ) {
        state.conflict?.let { conflict ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.errorContainer,
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(conflict.message, style = MaterialTheme.typography.bodySmall, color = colors.error)
                    TextButton(onClick = onReloadConflict) { Text("Reload latest trip") }
                }
            }
        }
        state.errorMessage?.let { err ->
            Text(err, color = destructiveColor, style = MaterialTheme.typography.bodySmall)
        }
        IllucLabeledTextField(
            label = "Collection name *",
            value = state.name,
            onValueChange = { v -> onUpdate { it.copy(name = v.take(120)) } },
            placeholder = { Text("e.g. Rainy day, Breakfast, Viewpoints") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "Saved places in this collection",
            style = MaterialTheme.typography.titleSmall,
            color = colors.primaryText,
        )
        if (savedPlaces.isEmpty()) {
            Text(
                text = "Save places to this trip first, or create an empty collection now and add places later.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                savedPlaces.forEach { place ->
                    val checked = place.id in state.placeIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onUpdate { cur ->
                                    val next = if (checked) cur.placeIds - place.id else cur.placeIds + place.id
                                    cur.copy(placeIds = next)
                                }
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { isChecked ->
                                onUpdate { cur ->
                                    val next = if (isChecked) cur.placeIds + place.id else cur.placeIds - place.id
                                    cur.copy(placeIds = next)
                                }
                            },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(place.location.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            place.location.address?.takeIf { it.isNotBlank() }?.let { addr ->
                                Text(addr, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaceCollectionsSheet(
    place: SavedPlace,
    collections: List<PlaceCollection>,
    canEdit: Boolean,
    isOnline: Boolean,
    onSaveMemberships: (Set<String>) -> Unit,
    onCreateCollection: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    var selectedIds by remember(place.id, collections) {
        mutableStateOf(collections.filter { place.id in it.placeIds }.mapTo(mutableSetOf()) { it.id }.toSet())
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Collections", style = MaterialTheme.typography.titleLarge)
            Text(place.location.name, style = MaterialTheme.typography.bodyMedium, color = colors.secondaryText)
            if (collections.isEmpty()) {
                Text(
                    text = "No collections yet. Create one to group ideas like Breakfast or Rainy day.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            } else {
                collections.forEach { collection ->
                    val checked = collection.id in selectedIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = canEdit && isOnline) {
                                selectedIds = if (checked) selectedIds - collection.id else selectedIds + collection.id
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Checkbox(
                            checked = checked,
                            enabled = canEdit && isOnline,
                            onCheckedChange = { isChecked ->
                                selectedIds = if (isChecked) selectedIds + collection.id else selectedIds - collection.id
                            },
                        )
                        Text(collection.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text("${collection.placeIds.size}", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (canEdit && isOnline) {
                    TextButton(onClick = { onDismiss(); onCreateCollection() }) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New collection")
                    }
                } else {
                    Spacer(Modifier.width(4.dp))
                }
                IllucActionButton(
                    enabled = canEdit && isOnline && collections.isNotEmpty(),
                    onClick = { onSaveMemberships(selectedIds); onDismiss() },
                ) {
                    Text("Save")
                }
            }
        }
    }
}

@Composable
fun AddSavedPlaceToDayDialog(
    place: SavedPlace,
    availableDays: List<String>,
    defaultDay: String,
    isOnline: Boolean,
    onSetDates: (() -> Unit)? = null,
    onConfirm: (dayDate: String, category: StopCategory, copyNotes: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    var selectedDay by remember(place.id) { mutableStateOf(defaultDay) }
    var category by remember(place.id) { mutableStateOf(StopCategory.ACTIVITY) }
    var copyNotes by remember(place.id) { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    if (showDatePicker) {
        IllucDatePickerDialog(
            initialIsoDate = selectedDay,
            onSelect = { selectedDay = it; showDatePicker = false },
            onDismiss = { showDatePicker = false },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Add to itinerary", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(place.location.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (availableDays.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(availableDays, key = { it }) { date ->
                            val active = selectedDay == date
                            FilterChip(
                                selected = active,
                                onClick = { selectedDay = date },
                                label = { Text(DateTimeFormatting.formatMapDayPill(date)) },
                            )
                        }
                    }
                }
                DatePickerField(
                    label = "Day",
                    isoDate = selectedDay,
                    placeholder = "Pick a date",
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (availableDays.isEmpty()) {
                    Text(
                        text = "This trip has no dates yet. Pick a date for this visit, or set trip dates first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                    if (onSetDates != null) {
                        TextButton(onClick = onSetDates) {
                            Text("Set dates")
                        }
                    }
                }
                Text("Category", style = MaterialTheme.typography.labelLarge, color = colors.secondaryText)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(StopCategory.ACTIVITY, StopCategory.FOOD), key = { it.apiValue }) { item ->
                        FilterChip(
                            selected = category == item,
                            onClick = { category = item },
                            label = { Text(item.label) },
                        )
                    }
                }
                if (!place.notes.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.canvas,
                        border = BorderStroke(1.dp, colors.divider),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { copyNotes = !copyNotes }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Checkbox(checked = copyNotes, onCheckedChange = { copyNotes = it })
                            Column(Modifier.weight(1f)) {
                                Text("Copy saved note to this visit", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    text = "Saved place notes and visit notes stay independent after adding.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            IllucActionButton(
                enabled = isOnline && DateTimeFormatting.isValidIsoDate(selectedDay),
                onClick = { onConfirm(selectedDay, category, copyNotes) },
            ) {
                Text("Add to day")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TicketChoicesDialog(
    choices: List<FeaturedTicketItem>,
    members: List<TripMember>,
    isOnline: Boolean,
    onSelect: (FeaturedTicketItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val names = members.associate { it.user.id to it.user.displayName }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose ticket") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                choices.forEach { choice ->
                    val state = choice.ticketState
                    val holders = state.ticket.holderIds.map { names[it] ?: "Traveler" }.joinToString(", ")
                    val event = choice.stop?.title ?: choice.booking.title
                    val source = when {
                        state.ticket.isIssuerOnly -> "Issuer link"
                        state.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE -> "Available offline"
                        else -> "Original file"
                    }
                    TextButton(
                        enabled = isOnline || state.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE,
                        onClick = { onSelect(choice) },
                    ) { Text(listOf(state.ticket.label, holders, event, source).filter { it.isNotBlank() }.joinToString(" · ")) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookingDetailSheet(
    booking: TripBooking,
    snapshot: TripSnapshot,
    tickets: List<TicketWithOfflineState>,
    members: List<TripMember>,
    currentUserId: String,
    currentUserDisplayName: String,
    canEdit: Boolean,
    isOnline: Boolean,
    onJumpToStop: (ItineraryStop) -> Unit,
    onEditBooking: () -> Unit,
    onDeleteBooking: () -> Unit,
    onArchiveUnavailableTickets: () -> Unit,
    onAddTicket: () -> Unit,
    onOpenTicket: (TicketWithOfflineState) -> Unit,
    onDownloadTicket: (Ticket) -> Unit,
    onRemoveLocalTicket: (Ticket) -> Unit,
    onEditTicket: (Ticket) -> Unit,
    onDeleteTicket: (Ticket) -> Unit,
    onCopiedFeedback: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val context = LocalContext.current
    val stopsById = remember(snapshot) { snapshot.allStops.associateBy { it.id } }
    val linkedStops = remember(booking.stopIds, stopsById) { booking.stopIds.mapNotNull { stopsById[it] } }
    val linkedStays = snapshot.stays.filter { it.id in booking.stayIds }
    val linkedJourneys = snapshot.transports.filter { it.id in booking.transportIds }
    val membersById = remember(members) { members.associateBy { it.user.id } }
    var confirmArchive by remember { mutableStateOf(false) }
    if (confirmArchive) {
        ConfirmDestructiveDialog(
            title = "Delete unavailable uploads?",
            body = "Permanently remove uploads from former members and viewers on this booking. Its itinerary links stay in place.",
            confirmLabel = "Delete uploads",
            onConfirm = { confirmArchive = false; onArchiveUnavailableTickets() },
            onDismiss = { confirmArchive = false },
        )
    }
    var confirmDeleteBooking by remember { mutableStateOf(false) }
    var pendingDeleteTicket by remember { mutableStateOf<Ticket?>(null) }

    fun displayNameFor(userId: String): String =
        membersById[userId]?.user?.displayName
            ?: if (userId == currentUserId && currentUserDisplayName.isNotBlank()) currentUserDisplayName else "Member"

    if (confirmDeleteBooking) {
        ConfirmDestructiveDialog(
            title = "Delete booking?",
            body = "Delete \"${booking.title}\"? Linked itinerary stops will remain on your schedule.",
            confirmLabel = "Delete booking",
            onConfirm = {
                confirmDeleteBooking = false
                onDismiss()
                onDeleteBooking()
            },
            onDismiss = { confirmDeleteBooking = false },
        )
    }

    pendingDeleteTicket?.let { ticket ->
        ConfirmDestructiveDialog(
            title = "Delete ticket?",
            body = "Remove \"${ticket.label}\" from this booking and delete its cached copy on this phone?",
            confirmLabel = "Delete ticket",
            onConfirm = {
                pendingDeleteTicket = null
                onDeleteTicket(ticket)
            },
            onDismiss = { pendingDeleteTicket = null },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(46.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = bookingCategoryIcon(booking.category, booking.title),
                            contentDescription = null,
                            tint = colors.primaryText,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(booking.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    val meta = listOfNotNull(
                        booking.category.label,
                        booking.provider?.takeIf { it.isNotBlank() },
                        DateTimeFormatting.formatBookingDateRange(booking.start, booking.end),
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    }
                }
            }

            if (!booking.referenceCode.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Booking reference (shared with trip)", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                            Text(
                                text = booking.referenceCode,
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        IconButton(
                            onClick = {
                                copyTextToClipboard(context, "Booking reference", booking.referenceCode)
                                onCopiedFeedback("Booking reference copied.")
                            },
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy reference")
                        }
                    }
                }
            }

            if (!booking.url.isNullOrBlank()) {
                TextButton(
                    onClick = { openExternalWebUrl(context, booking.url) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open booking link", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            if (!booking.notes.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.canvas,
                    border = BorderStroke(1.dp, colors.divider),
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Notes", style = MaterialTheme.typography.labelMedium, color = colors.secondaryText)
                        Text(booking.notes, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // Linked itinerary stops + discrepancy warnings
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Linked events",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (canEdit && isOnline) {
                        TextButton(onClick = { onDismiss(); onEditBooking() }) {
                            Text("Edit links")
                        }
                    }
                }
                if (linkedStops.isEmpty() && linkedStays.isEmpty() && linkedJourneys.isEmpty()) {
                    Text(
                        text = "No linked events yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                } else {
                    linkedStays.forEach { stay -> Text("Stay · ${stay.title}", style = MaterialTheme.typography.bodyMedium) }
                    linkedJourneys.forEach { journey ->
                        Text("Transportation · ${journey.title}", style = MaterialTheme.typography.bodyMedium)
                    }
                    val sortedLinkedStops = remember(linkedStops) {
                        linkedStops.sortedWith(
                            compareBy<ItineraryStop>(
                                { it.dayDate },
                                { it.start?.time ?: "99:99" },
                                { it.position },
                            ),
                        )
                    }
                    sortedLinkedStops.forEachIndexed { index, stop ->
                        val legLabel = when {
                            sortedLinkedStops.size == 2 && index == 0 -> "Outbound"
                            sortedLinkedStops.size == 2 && index == 1 -> "Return"
                            sortedLinkedStops.size > 2 -> "Leg ${index + 1} of ${sortedLinkedStops.size}"
                            else -> null
                        }
                        val stopSchedule = DateTimeFormatting.formatStopTimeRange(
                            stop.dayDate,
                            stop.start,
                            stop.end,
                            snapshot.trip.homeTimeZone,
                        )
                        val stopWhen = listOfNotNull(
                            legLabel,
                            DateTimeFormatting.formatMapDayPill(stop.dayDate),
                            stopSchedule?.primary,
                            DateTimeFormatting.shortZoneLabel(stop.start?.timeZone ?: snapshot.trip.homeTimeZone),
                        ).joinToString(" · ")
                        val discrepancy = TripPlanningLogic.bookingTimeDiscrepancy(booking, stop)
                        Surface(
                            onClick = { onDismiss(); onJumpToStop(stop) },
                            shape = RoundedCornerShape(14.dp),
                            color = colors.canvas,
                            border = BorderStroke(1.dp, colors.divider),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(stop.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = stopWhen,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.secondaryText,
                                )
                                if (discrepancy != null) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Icons.Rounded.WarningAmber, null, Modifier.size(15.dp), tint = destructiveColor)
                                        Text(discrepancy, style = MaterialTheme.typography.bodySmall, color = destructiveColor)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.divider)

            // Private tickets section
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Tickets & passes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = "Only tickets shared with you appear here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
                if (canEdit && isOnline) {
                    TextButton(onClick = { onDismiss(); onAddTicket() }) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add ticket")
                    }
                }
            }

            if (snapshot.trip.role.isOwner && isOnline) {
                TextButton(onClick = { confirmArchive = true }) { Text("Delete unavailable uploads") }
            }

            if (tickets.isEmpty()) {
                Text(
                    text = "No tickets attached that you have access to. A booking reference alone is not a boarding pass.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            } else {
                tickets.forEach { state ->
                    val ticket = state.ticket
                    val isUploader = currentUserId.isNotBlank() && ticket.uploaderId == currentUserId
                    val holdersText = ticket.holderIds.map(::displayNameFor).ifEmpty { listOf("Unassigned") }.joinToString(", ")
                    val recipientsText = (ticket.recipientIds + ticket.uploaderId).distinct().map(::displayNameFor).joinToString(", ")
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.canvas,
                        border = BorderStroke(1.dp, colors.divider),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(ticket.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                TicketOfflineBadge(state.offlineStatus)
                            }
                            Text(
                                text = "Holder: $holdersText",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primaryText,
                            )
                            val eventTitle = when {
                                ticket.stayId != null -> snapshot.stays.firstOrNull { it.id == ticket.stayId }?.title
                                ticket.transportId != null -> snapshot.transports.firstOrNull { it.id == ticket.transportId }?.let { journey ->
                                    val segment = journey.segments.firstOrNull { it.id == ticket.transportSegmentId }
                                    if (segment == null) journey.title else "${journey.title} · Segment ${segment.position + 1}"
                                }
                                else -> stopsById[ticket.stopId]?.title
                            }
                            eventTitle?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.Lock, null, Modifier.size(13.dp), tint = colors.secondaryText)
                                Text(
                                    text = "Can open: $recipientsText",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                )
                            }
                            state.errorMessage?.let { err ->
                                Text(err, style = MaterialTheme.typography.bodySmall, color = destructiveColor)
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                when {
                                    ticket.isIssuerOnly -> {
                                        IllucActionButton(
                                            onClick = { ticket.url?.let { openExternalWebUrl(context, it) } },
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Open in issuer app")
                                        }
                                    }
                                    state.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE -> {
                                        IllucActionButton(onClick = { onOpenTicket(state) }) {
                                            Icon(Icons.Rounded.ConfirmationNumber, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Open ticket")
                                        }
                                        TextButton(onClick = { onRemoveLocalTicket(ticket) }) {
                                            Text("Remove offline copy")
                                        }
                                    }
                                    state.offlineStatus == TicketOfflineStatus.DOWNLOADING -> {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                            Text("Downloading...", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                    else -> {
                                        IllucActionButton(
                                            enabled = isOnline,
                                            onClick = { onDownloadTicket(ticket) },
                                        ) {
                                            Icon(Icons.Rounded.CloudDownload, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(if (state.offlineStatus == TicketOfflineStatus.OUTDATED) "Update offline copy" else "Download offline")
                                        }
                                    }
                                }
                                if (isUploader && isOnline) {
                                    if (canEdit) TextButton(onClick = { onDismiss(); onEditTicket(ticket) }) {
                                        Text("Edit & sharing")
                                    }
                                    TextButton(onClick = { pendingDeleteTicket = ticket }) {
                                        Text("Delete", color = destructiveColor)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (canEdit) {
                HorizontalDivider(color = colors.divider)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        enabled = isOnline && tickets.isEmpty(),
                        onClick = { confirmDeleteBooking = true },
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp), tint = if (tickets.isEmpty()) destructiveColor else colors.secondaryText)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (tickets.isEmpty()) "Delete booking" else "Remove tickets first",
                            color = if (tickets.isEmpty()) destructiveColor else colors.secondaryText,
                        )
                    }
                    IllucActionButton(
                        secondary = true,
                        enabled = isOnline,
                        onClick = { onDismiss(); onEditBooking() },
                    ) {
                        Icon(Icons.Rounded.Edit, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Edit booking")
                    }
                }
            }
        }
    }
}

@Composable
internal fun TicketOfflineBadge(status: TicketOfflineStatus) {
    val colors = LocalIllucColors.current
    val (icon, label) = when (status) {
        TicketOfflineStatus.AVAILABLE_OFFLINE -> Icons.Rounded.CheckCircle to "Available offline"
        TicketOfflineStatus.NOT_DOWNLOADED -> Icons.Rounded.CloudDownload to "Not downloaded"
        TicketOfflineStatus.OUTDATED -> Icons.Rounded.WarningAmber to "Update available"
        TicketOfflineStatus.ISSUER_ONLY -> Icons.AutoMirrored.Rounded.OpenInNew to "Issuer app only"
        TicketOfflineStatus.DOWNLOADING -> Icons.Rounded.CloudDownload to "Downloading..."
        TicketOfflineStatus.ERROR -> Icons.Rounded.CloudOff to "Download failed"
    }
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, null, Modifier.size(13.dp), tint = if (status == TicketOfflineStatus.ERROR) destructiveColor else colors.primaryText)
            Text(label, style = MaterialTheme.typography.labelSmall, color = if (status == TicketOfflineStatus.ERROR) destructiveColor else colors.primaryText)
        }
    }
}

@Composable
fun BookingEditorSheet(
    state: BookingEditorUiState,
    allStops: List<ItineraryStop>,
    stays: List<TripStay>,
    transports: List<TripTransport>,
    isOnline: Boolean,
    onUpdate: ((BookingEditorUiState) -> BookingEditorUiState) -> Unit,
    onSave: () -> Unit,
    onReloadConflict: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalIllucColors.current
    var pickStartDate by remember { mutableStateOf(false) }
    var pickStartTime by remember { mutableStateOf(false) }
    var pickEndDate by remember { mutableStateOf(false) }
    var pickEndTime by remember { mutableStateOf(false) }

    if (pickStartDate) {
        IllucDatePickerDialog(
            initialIsoDate = state.startDate,
            onSelect = { d -> onUpdate { it.copy(startDate = d) }; pickStartDate = false },
            onClear = { onUpdate { it.copy(startDate = "", startTime = "") }; pickStartDate = false },
            onDismiss = { pickStartDate = false },
        )
    }
    if (pickEndDate) {
        IllucDatePickerDialog(
            initialIsoDate = state.endDate.ifBlank { state.startDate },
            onSelect = { d -> onUpdate { it.copy(endDate = d) }; pickEndDate = false },
            onClear = { onUpdate { it.copy(endDate = "", endTime = "") }; pickEndDate = false },
            onDismiss = { pickEndDate = false },
        )
    }
    if (pickStartTime) {
        IllucTimePickerDialog(
            title = "Confirmed start time",
            initialTime24h = state.startTime,
            onSelect = { t -> onUpdate { it.copy(startTime = t) }; pickStartTime = false },
            onClear = { onUpdate { it.copy(startTime = "") }; pickStartTime = false },
            onDismiss = { pickStartTime = false },
        )
    }
    if (pickEndTime) {
        IllucTimePickerDialog(
            title = "Confirmed end time",
            initialTime24h = state.endTime,
            onSelect = { t -> onUpdate { it.copy(endTime = t) }; pickEndTime = false },
            onClear = { onUpdate { it.copy(endTime = "") }; pickEndTime = false },
            onDismiss = { pickEndTime = false },
        )
    }

    EditorSheet(
        title = if (state.isEditing) "Edit booking" else "Add booking",
        confirm = "Save booking",
        onClose = onClose,
        onSave = onSave,
        enabled = isOnline && state.conflict == null && state.title.isNotBlank(),
        saving = state.isSaving,
    ) {
        state.conflict?.let { conflict ->
            Surface(shape = RoundedCornerShape(14.dp), color = colors.errorContainer) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(conflict.message, style = MaterialTheme.typography.bodySmall, color = colors.error)
                    TextButton(onClick = onReloadConflict) { Text("Reload latest trip") }
                }
            }
        }
        state.errorMessage?.let { err ->
            Text(err, color = destructiveColor, style = MaterialTheme.typography.bodySmall)
        }
        IllucLabeledTextField(
            label = "Title *",
            value = state.title,
            onValueChange = { v -> onUpdate { it.copy(title = v.take(200)) } },
            placeholder = { Text("e.g. Palácio da Bolsa, Porto River Hotel") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Category", style = MaterialTheme.typography.labelLarge, color = colors.secondaryText)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(BookingCategory.entries, key = { it.apiValue }) { cat ->
                FilterChip(
                    selected = state.category == cat,
                    onClick = { onUpdate { it.copy(category = cat) } },
                    label = { Text(cat.label) },
                )
            }
        }
        IllucLabeledTextField(
            label = "Provider",
            value = state.provider,
            onValueChange = { v -> onUpdate { it.copy(provider = v.take(200)) } },
            placeholder = { Text("e.g. CP Comboios, TAP Air Portugal") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        IllucLabeledTextField(
            label = "Reference code (shared)",
            value = state.referenceCode,
            onValueChange = { v -> onUpdate { it.copy(referenceCode = v.take(120)) } },
            placeholder = { Text("e.g. PNR9X4") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        IllucLabeledTextField(
            label = "Booking link (optional)",
            value = state.url,
            onValueChange = { v -> onUpdate { it.copy(url = v.take(2048)) } },
            placeholder = { Text("https://...") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Confirmed schedule (optional)", style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DatePickerField(
                label = "Start date",
                isoDate = state.startDate,
                placeholder = "Optional",
                onClick = { pickStartDate = true },
                onClear = state.startDate.takeIf { it.isNotBlank() }?.let { { onUpdate { s -> s.copy(startDate = "", startTime = "") } } },
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 52.dp).clickable { pickStartTime = true },
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("Start time", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                    Text(state.startTime.ifBlank { "Optional" }, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DatePickerField(
                label = "End date",
                isoDate = state.endDate,
                placeholder = "Optional",
                onClick = { pickEndDate = true },
                onClear = state.endDate.takeIf { it.isNotBlank() }?.let { { onUpdate { s -> s.copy(endDate = "", endTime = "") } } },
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 52.dp).clickable { pickEndTime = true },
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("End time", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                    Text(state.endTime.ifBlank { "Optional" }, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        IllucLabeledTextField(
            label = "Notes (visible to trip members)",
            value = state.notes,
            onValueChange = { v -> onUpdate { it.copy(notes = v.take(2000)) } },
            singleLine = false,
            minLines = 2,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Link to events (optional)", style = MaterialTheme.typography.titleSmall)
        stays.forEach { stay ->
            FilterChip(
                selected = stay.id in state.stayIds,
                onClick = { onUpdate { it.copy(stayIds = it.stayIds.toggle(stay.id)) } },
                label = { Text("Stay · ${stay.title}") },
            )
        }
        transports.forEach { journey ->
            FilterChip(
                selected = journey.id in state.transportIds,
                onClick = { onUpdate { it.copy(transportIds = it.transportIds.toggle(journey.id)) } },
                label = { Text("Transportation · ${journey.title}") },
            )
        }
        if (allStops.isEmpty() && stays.isEmpty() && transports.isEmpty()) {
            Text(
                text = "You can link this confirmation to events later.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        } else {
            allStops.forEach { stop ->
                val linked = stop.id in state.stopIds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onUpdate { cur ->
                                cur.copy(stopIds = if (linked) cur.stopIds - stop.id else cur.stopIds + stop.id)
                            }
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(
                        checked = linked,
                        onCheckedChange = { c ->
                            onUpdate { cur ->
                                cur.copy(stopIds = if (c) cur.stopIds + stop.id else cur.stopIds - stop.id)
                            }
                        },
                    )
                    Column(Modifier.weight(1f)) {
                        Text(stop.title, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = DateTimeFormatting.formatMapDayPill(stop.dayDate),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TicketEditorSheet(
    state: TicketEditorUiState,
    allStops: List<ItineraryStop>,
    stays: List<TripStay>,
    transports: List<TripTransport>,
    members: List<TripMember>,
    currentUserId: String,
    currentUserDisplayName: String,
    isOnline: Boolean,
    onUpdate: ((TicketEditorUiState) -> TicketEditorUiState) -> Unit,
    onSave: () -> Unit,
    onReloadConflict: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val context = LocalContext.current

    val memberOptions = remember(members, currentUserId, currentUserDisplayName) {
        if (members.isNotEmpty()) {
            members.map { it.user.id to "${it.user.displayName}${if (it.user.id == currentUserId) " (you)" else ""}" }
        } else if (currentUserId.isNotBlank()) {
            listOf(currentUserId to "${currentUserDisplayName.ifBlank { "You" }} (you)")
        } else {
            emptyList()
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val mimeType = context.contentResolver.getType(uri)
            val displayName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: "ticket"
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            var tooBig = false
            context.contentResolver.openInputStream(uri)?.use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > TicketFileValidator.MAX_TICKET_FILE_BYTES) {
                        tooBig = true
                        break
                    }
                    output.write(buffer, 0, read)
                }
            }
            if (tooBig) {
                onUpdate { it.copy(errorMessage = "File exceeds the 8 MiB limit.") }
                return@rememberLauncherForActivityResult
            }
            val bytes = output.toByteArray()
            val verifiedType = TicketFileValidator.validateBytes(bytes, mimeType)
                ?: TicketFileValidator.validateBytes(bytes, null)
            if (verifiedType == null) {
                onUpdate { it.copy(errorMessage = "Only valid PDF, JPEG, or PNG files are allowed.") }
                return@rememberLauncherForActivityResult
            }
            onUpdate {
                it.copy(
                    useIssuerLink = false,
                    selectedFileName = displayName,
                    selectedMediaType = verifiedType,
                    selectedFileBytes = bytes,
                    errorMessage = null,
                )
            }
        } catch (_: Exception) {
            onUpdate { it.copy(errorMessage = "Could not read selected file.") }
        }
    }

    EditorSheet(
        title = when {
            state.isEditing -> "Edit ticket"
            state.createsBooking -> "Add ticket & booking"
            else -> "Add ticket"
        },
        confirm = "Save ticket",
        onClose = onClose,
        onSave = onSave,
        enabled = isOnline && state.conflict == null,
        saving = state.isSaving,
    ) {
        state.conflict?.let { conflict ->
            Surface(shape = RoundedCornerShape(14.dp), color = colors.errorContainer) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(conflict.message, style = MaterialTheme.typography.bodySmall, color = colors.error)
                    TextButton(onClick = onReloadConflict) { Text("Reload latest trip") }
                }
            }
        }
        state.errorMessage?.let { err ->
            Text(err, color = destructiveColor, style = MaterialTheme.typography.bodySmall)
        }

        if (state.createsBooking) {
            IllucLabeledTextField(
                label = "Booking title *",
                value = state.bookingTitle,
                onValueChange = { v -> onUpdate { it.copy(bookingTitle = v.take(200)) } },
                placeholder = { Text("e.g. Palácio da Bolsa") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Category", style = MaterialTheme.typography.labelLarge, color = colors.secondaryText)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(BookingCategory.entries, key = { it.apiValue }) { cat ->
                    FilterChip(
                        selected = state.bookingCategory == cat,
                        onClick = { onUpdate { it.copy(bookingCategory = cat) } },
                        label = { Text(cat.label) },
                    )
                }
            }
        }

        IllucLabeledTextField(
            label = if (state.createsBooking) "Ticket label (optional)" else "Ticket label *",
            value = state.label,
            onValueChange = { v -> onUpdate { it.copy(label = v.take(200)) } },
            placeholder = { Text("e.g. Guided tour - Ana Costa, Boarding pass") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        HorizontalDivider(color = colors.divider)

        Text("Segment, stay, or visit (optional)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        fun select(stopId: String? = null, stayId: String? = null, transportId: String? = null, segmentId: String? = null) {
            onUpdate { it.copy(stopId = stopId, stayId = stayId, transportId = transportId, transportSegmentId = segmentId) }
        }
        FilterChip(
            selected = state.stopId == null && state.stayId == null && state.transportId == null,
            onClick = { select() },
            label = { Text("Entire booking") },
        )
        stays.forEach { stay ->
            FilterChip(
                selected = state.stayId == stay.id,
                onClick = { select(stayId = stay.id) },
                label = { Text("Stay · ${stay.title}") },
            )
        }
        transports.forEach { journey ->
            FilterChip(
                selected = state.transportId == journey.id && state.transportSegmentId == null,
                onClick = { select(transportId = journey.id) },
                label = { Text(journey.title) },
            )
            journey.segments.sortedBy { it.position }.forEach { segment ->
                FilterChip(
                    selected = state.transportSegmentId == segment.id,
                    onClick = { select(transportId = journey.id, segmentId = segment.id) },
                    label = { Text("${journey.title} · Segment ${segment.position + 1}") },
                )
            }
        }
        if (state.stopId != null && allStops.none { it.id == state.stopId }) {
            Text("Previous stop (unavailable)", style = MaterialTheme.typography.bodySmall)
        }
        if (allStops.isNotEmpty()) {
            Text("Saving also links this stop to the booking.", style = MaterialTheme.typography.bodySmall)
            allStops.forEach { stop ->
                FilterChip(
                    selected = state.stopId == stop.id,
                    onClick = { select(stopId = stop.id) },
                    label = { Text("${stop.title} · ${DateTimeFormatting.formatMapDayPill(stop.dayDate)}") },
                )
            }
        }
        if (state.createsBooking && allStops.isNotEmpty()) {
            Text("Other stops covered by the booking", style = MaterialTheme.typography.titleSmall)
            allStops.filter { it.id != state.stopId }.forEach { stop ->
                FilterChip(
                    selected = stop.id in state.bookingStopIds,
                    onClick = { onUpdate { draft ->
                        val ids = draft.bookingStopIds
                        draft.copy(bookingStopIds = if (stop.id in ids) ids - stop.id else ids + stop.id)
                    } },
                    label = { Text("${stop.title} · ${DateTimeFormatting.formatMapDayPill(stop.dayDate)}") },
                )
            }
        }
        IllucLabeledTextField(
            label = "Valid from (optional)",
            value = state.validFrom,
            onValueChange = { value -> onUpdate { it.copy(validFrom = value) } },
            placeholder = { Text("YYYY-MM-DD HH:MM") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        IllucLabeledTextField(
            label = "Valid until (optional)",
            value = state.validUntil,
            onValueChange = { value -> onUpdate { it.copy(validUntil = value) } },
            placeholder = { Text("YYYY-MM-DD HH:MM") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Times use ${java.time.ZoneId.systemDefault().id}.", style = MaterialTheme.typography.bodySmall)

        HorizontalDivider(color = colors.divider)

        // File vs Issuer link toggle
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !state.useIssuerLink,
                onClick = { onUpdate { it.copy(useIssuerLink = false) } },
                label = { Text("PDF or image file") },
            )
            FilterChip(
                selected = state.useIssuerLink,
                onClick = { onUpdate { it.copy(useIssuerLink = true) } },
                label = { Text("Issuer app / link") },
            )
        }

        if (!state.useIssuerLink) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val fileLabel = when {
                        state.selectedFileName != null -> "${state.selectedFileName} (${(state.selectedFileBytes?.size ?: 0) / 1024} KB)"
                        state.isEditing && state.hasExistingFile -> "Current file kept unless you choose a replacement."
                        else -> "No file selected (PDF, JPEG, or PNG up to 8 MiB)"
                    }
                    Text(fileLabel, style = MaterialTheme.typography.bodySmall, color = colors.primaryText)
                    IllucActionButton(
                        secondary = true,
                        onClick = {
                            pickerLauncher.launch(arrayOf("application/pdf", "image/jpeg", "image/png"))
                        },
                    ) {
                        Icon(Icons.Rounded.UploadFile, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isEditing && state.hasExistingFile) "Replace file" else "Choose file")
                    }
                }
            }
        } else {
            IllucLabeledTextField(
                label = "Issuer ticket link",
                value = state.url,
                onValueChange = { v -> onUpdate { it.copy(url = v.take(2048)) } },
                placeholder = { Text("https://...") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "Issuer links open in the provider's app or browser and are not stored offline.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        }

        HorizontalDivider(color = colors.divider)

        // Separate Holders vs Access Recipients
        Text("Ticket holder(s)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(
            text = "Assigning a holder helps find the right pass at the gate. It does not grant file access by itself.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryText,
        )
        memberOptions.forEach { (id, name) ->
            val checked = id in state.holderIds
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onUpdate { cur ->
                            val nextHolders = if (checked) cur.holderIds - id else cur.holderIds + id
                            cur.copy(holderIds = nextHolders)
                        }
                    }
                    .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = { isChecked ->
                        onUpdate { cur ->
                            val nextHolders = if (isChecked) cur.holderIds + id else cur.holderIds - id
                            cur.copy(holderIds = nextHolders)
                        }
                    },
                )
                Text(name, style = MaterialTheme.typography.bodyMedium)
            }
        }

        HorizontalDivider(color = colors.divider)

        Text("Who can open this ticket", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(
            text = "Private files are never included in shared snapshots. Only you (as uploader) and people selected below can open or download this file.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryText,
        )
        memberOptions.forEach { (id, name) ->
            val isSelf = id == currentUserId
            val checked = isSelf || id in state.recipientIds
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isSelf) {
                        onUpdate { cur ->
                            val next = if (id in cur.recipientIds) cur.recipientIds - id else cur.recipientIds + id
                            cur.copy(recipientIds = next)
                        }
                    }
                    .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Checkbox(
                    checked = checked,
                    enabled = !isSelf,
                    onCheckedChange = { isChecked ->
                        onUpdate { cur ->
                            val next = if (isChecked) cur.recipientIds + id else cur.recipientIds - id
                            cur.copy(recipientIds = next)
                        }
                    },
                )
                Text(name, style = MaterialTheme.typography.bodyMedium)
            }
        }

        val effectiveAccessIds = (state.recipientIds + currentUserId).filter { it.isNotBlank() }.distinct()
        val accessSummary = memberOptions
            .filter { it.first in effectiveAccessIds }
            .map { it.second }
            .joinToString(", ")
            .ifBlank { "Only you" }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Lock, null, Modifier.size(16.dp))
                    Text("Access summary: $accessSummary", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
                if (effectiveAccessIds.size > 1 && !state.useIssuerLink) {
                    Text(
                        text = "Everyone listed above will be able to open all pages of this file. Revoking access later cannot recall copies already saved offline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            }
        }
    }
}

@Composable
internal fun TripDetailsTab(
    scroll: ScrollState,
    snapshot: TripSnapshot,
    offlineReadiness: TripOfflineReadiness,
    isOnline: Boolean,
    isRefreshing: Boolean,
    autoRoutingEnabled: Boolean,
    routingSupportedByServer: Boolean,
    onToggleAutoRouting: (Boolean) -> Unit,
    onEditTrip: () -> Unit,
    onOpenMembers: () -> Unit,
    onOpenOfflineMaps: () -> Unit,
    onRetrySync: () -> Unit,
    onRetryPasses: () -> Unit,
    onRetryMapsConfig: () -> Unit,
    onReclaimPassFiles: () -> Unit,
    onReclaimMapDownloads: () -> Unit,
    onDelete: () -> Unit,
    topInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val colors = LocalIllucColors.current
    val trip = snapshot.trip
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp)
            .padding(top = topInset + 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        TripPostcard(
            photo = tripCover(trip.id, trip.destination?.name?.ifBlank { trip.title } ?: trip.title),
            title = trip.title,
            subtitle = listOfNotNull(trip.destination?.name?.takeUnless { it == trip.title },
                DateTimeFormatting.formatDateRange(trip.startDate, trip.endDate) ?: "Dates not set").joinToString(" · "),
            details = true,
            onEdit = onEditTrip.takeIf { trip.role.canEdit },
        )
        SettingsGroup {
            SettingsRow("Time zone", TimeZoneCatalog.formatDisplayLabel(trip.homeTimeZone), Icons.Rounded.Explore,
                onEditTrip.takeIf { trip.role.canEdit })
            SettingsDivider()
            SettingsRow(if (trip.role.isOwner) "Share & members" else "Members",
                "${trip.memberCount} · ${trip.role.label}", Icons.Rounded.Group, onOpenMembers)
            SettingsDivider()
            SettingsRow(
                label = "Offline map",
                value = offlineReadiness.mapCoverage.headline,
                icon = Icons.Rounded.CloudDownload,
                onClick = onOpenOfflineMaps,
            )
        }
        if (!trip.description.isNullOrBlank()) {
            SettingsSection("Notes") {
                Text(trip.description, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        OfflineReadinessPanel(
            readiness = offlineReadiness,
            isOnline = isOnline,
            isRefreshing = isRefreshing,
            onRetrySync = onRetrySync,
            onRetryPasses = onRetryPasses,
            onRetryMapsConfig = onRetryMapsConfig,
            onOpenOfflineMaps = onOpenOfflineMaps,
            onReclaimPassFiles = onReclaimPassFiles,
            onReclaimMapDownloads = onReclaimMapDownloads,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Automatic travel estimates", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(
                    text = if (routingSupportedByServer) {
                        "Sends stop coordinates to the server's routing provider to show walking times and map paths. Titles, notes, and bookings are never sent."
                    } else {
                        "Routing is disabled on this server. Numbered pins, copyable addresses, and external Directions remain available."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
            Switch(
                checked = autoRoutingEnabled,
                onCheckedChange = onToggleAutoRouting,
            )
        }
        if (trip.role.isOwner) {
            TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                Text("Delete trip", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
fun PlanningMoveStopDialog(
    state: MoveStopDialogState,
    snapshot: TripSnapshot,
    availableDays: List<String>,
    onUpdateTarget: (dayDate: String, position: Int?, clearTimes: Boolean?, bookingReviewed: Boolean?) -> Unit,
    onConfirm: () -> Unit,
    onReloadTrip: () -> Unit,
    onDismiss: () -> Unit,
    schedulePreviewContent: (@Composable (ItineraryStop, Int?) -> Unit)? = null,
) {
    val colors = LocalIllucColors.current
    var showDatePicker by remember { mutableStateOf(false) }
    val linkedBookings = remember(snapshot, state.stop.id) {
        TripPlanningLogic.bookingsForStop(snapshot, state.stop.id)
    }
    val preview = remember(state.stop, state.targetDayDate, state.clearTimes, linkedBookings) {
        TripPlanningLogic.previewMoveStop(state.stop, state.targetDayDate, state.clearTimes, linkedBookings)
    }
    val hasTimes = state.stop.start != null || state.stop.end != null
    val dayChanged = state.targetDayDate != state.stop.dayDate

    if (showDatePicker) {
        IllucDatePickerDialog(
            initialIsoDate = state.targetDayDate,
            onSelect = { date ->
                onUpdateTarget(date, state.targetPosition, null, null)
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = "Move \"${state.stop.title}\"",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.conflict?.let { conflict ->
                    Surface(shape = RoundedCornerShape(12.dp), color = colors.errorContainer) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(conflict.message, style = MaterialTheme.typography.bodySmall, color = colors.error)
                            TextButton(onClick = onReloadTrip) { Text("Reload latest trip") }
                        }
                    }
                }

                if (availableDays.isNotEmpty()) {
                    Text("Choose a day", style = MaterialTheme.typography.labelLarge, color = colors.secondaryText)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(availableDays, key = { it }) { date ->
                            val selected = state.targetDayDate == date
                            Surface(
                                shape = CircleShape,
                                color = if (selected) colors.action else colors.canvas,
                                border = BorderStroke(1.dp, if (selected) colors.action else colors.divider),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 44.dp)
                                    .clickable { onUpdateTarget(date, state.targetPosition, null, null) },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        text = DateTimeFormatting.formatMapDayPill(date),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) colors.onAction else colors.primaryText,
                                    )
                                }
                            }
                        }
                    }
                }

                DatePickerField(
                    label = "Target day",
                    isoDate = state.targetDayDate,
                    placeholder = "Select date",
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.targetPosition == null,
                        onClick = { onUpdateTarget(state.targetDayDate, null, null, null) },
                        label = { Text("End of day") },
                    )
                    FilterChip(
                        selected = state.targetPosition == 0,
                        onClick = { onUpdateTarget(state.targetDayDate, 0, null, null) },
                        label = { Text("Start of day") },
                    )
                }

                if (hasTimes) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Schedule preview", style = MaterialTheme.typography.labelLarge)
                            if (state.clearTimes) {
                                Text("Scheduled times will be removed (item becomes untimed).", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                            } else {
                                val formatted = DateTimeFormatting.formatStopTimeRange(
                                    dayDate = state.targetDayDate,
                                    start = preview.previewStart,
                                    end = preview.previewEnd,
                                    fallbackTimeZone = snapshot.trip.homeTimeZone,
                                )
                                Text(
                                    text = buildString {
                                        append(DateTimeFormatting.formatMapDayPill(state.targetDayDate))
                                        formatted?.primary?.let { append(" · $it") }
                                        formatted?.dayOffsetBadge?.let { append(" ($it)") }
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                formatted?.secondaryDetail?.let { detail ->
                                    Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onUpdateTarget(state.targetDayDate, state.targetPosition, !state.clearTimes, null) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = state.clearTimes,
                                    onCheckedChange = { onUpdateTarget(state.targetDayDate, state.targetPosition, it, null) },
                                )
                                Text("Remove times instead of shifting dates", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                preview.dstWarnings.forEach { warning ->
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.WarningAmber, null, Modifier.size(16.dp), tint = colors.primaryText)
                        Text(warning, style = MaterialTheme.typography.bodySmall, color = colors.primaryText)
                    }
                }

                preview.elapsedTimeError?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = destructiveColor)
                }

                if (preview.requiresBookingReview && dayChanged) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.errorContainer,
                        border = BorderStroke(1.dp, colors.divider),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Booked travel requires review",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Moving this stop only updates your itinerary plan and never changes an issued reservation or ticket.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onUpdateTarget(state.targetDayDate, state.targetPosition, null, !state.bookingReviewed) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = state.bookingReviewed,
                                    onCheckedChange = { onUpdateTarget(state.targetDayDate, state.targetPosition, null, it) },
                                )
                                Text("I understand this will not change my booking", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                if (!state.errorMessage.isNullOrBlank()) {
                    Text(state.errorMessage, style = MaterialTheme.typography.bodySmall, color = destructiveColor)
                }
                schedulePreviewContent?.invoke(
                    state.stop.copy(
                        dayDate = state.targetDayDate,
                        start = preview.previewStart,
                        end = preview.previewEnd,
                    ),
                    state.targetPosition ?: snapshot.days.firstOrNull { it.date == state.targetDayDate }
                        ?.stops.orEmpty().count { it.id != state.stop.id },
                )
            }
        },
        confirmButton = {
            val canConfirm = !state.isMoving &&
                preview.elapsedTimeError == null &&
                (!preview.requiresBookingReview || !dayChanged || state.bookingReviewed)
            IllucActionButton(
                onClick = onConfirm,
                enabled = canConfirm,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (state.isMoving) "Moving..." else "Move")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun Set<String>.toggle(id: String): Set<String> = if (id in this) this - id else this + id
