package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlaceCollection
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.ActionMenu
import app.illuc.android.ui.components.ConfirmDestructiveDialog
import app.illuc.android.ui.components.MenuAction
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.maps.point
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripPlanningLogic

sealed interface SavedFilterSelection {
    data object All : SavedFilterSelection
    data object Unfiled : SavedFilterSelection
    data object Planned : SavedFilterSelection
    data object Unplanned : SavedFilterSelection
    data class CustomCollection(val collectionId: String) : SavedFilterSelection
    data class PlaceCategory(val category: String) : SavedFilterSelection
}

internal fun filterSavedPlaces(
    snapshot: TripSnapshot,
    filter: SavedFilterSelection,
    query: String,
): List<SavedPlace> {
    val allCollectionPlaceIds = snapshot.collections.flatMapTo(mutableSetOf()) { it.placeIds }
    val linkedPlaceIds = snapshot.allStops.mapNotNullTo(mutableSetOf()) { it.savedPlaceId }
    val byFilter = when (filter) {
        SavedFilterSelection.All -> snapshot.savedPlaces
        SavedFilterSelection.Unfiled -> snapshot.savedPlaces.filter { it.id !in allCollectionPlaceIds }
        SavedFilterSelection.Planned -> snapshot.savedPlaces.filter { it.id in linkedPlaceIds }
        SavedFilterSelection.Unplanned -> snapshot.savedPlaces.filter { it.id !in linkedPlaceIds }
        is SavedFilterSelection.CustomCollection -> {
            val ids = snapshot.collections.firstOrNull { it.id == filter.collectionId }?.placeIds.orEmpty().toSet()
            snapshot.savedPlaces.filter { it.id in ids }
        }
        is SavedFilterSelection.PlaceCategory -> {
            snapshot.savedPlaces.filter {
                it.location.metadata?.category.equals(filter.category, ignoreCase = true)
            }
        }
    }
    val q = query.trim().lowercase()
    if (q.isEmpty()) return byFilter
    return byFilter.filter { place ->
        place.location.name.lowercase().contains(q) ||
            place.location.address?.lowercase()?.contains(q) == true ||
            place.notes?.lowercase()?.contains(q) == true ||
            place.location.metadata?.category?.lowercase()?.contains(q) == true
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TripSavedTab(
    snapshot: TripSnapshot,
    days: List<ItineraryDay>,
    activeFilter: SavedFilterSelection,
    searchQuery: String,
    canEdit: Boolean,
    isOnline: Boolean,
    showMapButton: Boolean,
    listState: LazyListState,
    bottomInset: Dp,
    menuBackdrop: MenuBackdrop,
    onFilterChange: (SavedFilterSelection) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenMap: (String?) -> Unit,
    onAddSavedPlace: () -> Unit,
    onEditSavedPlace: (SavedPlace) -> Unit,
    onAddPlaceToDay: (SavedPlace) -> Unit,
    onJumpToStop: (ItineraryStop) -> Unit,
    onLinkSuggestedStop: (ItineraryStop, SavedPlace) -> Unit,
    onManagePlaceCollections: (SavedPlace) -> Unit,
    onRemoveFromCollection: (PlaceCollection, SavedPlace) -> Unit,
    onUnsavePlace: (SavedPlace) -> Unit,
    onCreateCollection: () -> Unit,
    onEditCollection: (PlaceCollection) -> Unit,
    onDeleteCollection: (PlaceCollection) -> Unit,
    onCopiedFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    val context = LocalContext.current
    val dayIndexByDate = remember(days) { days.mapIndexed { idx, d -> d.date to (idx + 1) }.toMap() }
    val filteredPlaces = remember(snapshot, activeFilter, searchQuery) {
        filterSavedPlaces(snapshot, activeFilter, searchQuery)
    }
    val activeCollection = remember(snapshot.collections, activeFilter) {
        (activeFilter as? SavedFilterSelection.CustomCollection)?.let { f ->
            snapshot.collections.firstOrNull { it.id == f.collectionId }
        }
    }
    val allCollectionPlaceIds = remember(snapshot.collections) {
        snapshot.collections.flatMapTo(mutableSetOf()) { it.placeIds }
    }
    val linkedPlaceIds = remember(snapshot.days) {
        snapshot.allStops.mapNotNullTo(mutableSetOf()) { it.savedPlaceId }
    }
    val metadataCategories = remember(snapshot.savedPlaces) {
        snapshot.savedPlaces
            .mapNotNull { it.location.metadata?.category?.trim()?.takeIf { c -> c.isNotEmpty() } }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(6)
    }

    var pendingUnsave by remember { mutableStateOf<SavedPlace?>(null) }
    var pendingDeleteCollection by remember { mutableStateOf<PlaceCollection?>(null) }
    var collectionMenuOpen by remember { mutableStateOf(false) }

    pendingUnsave?.let { place ->
        ConfirmDestructiveDialog(
            title = "Unsave from trip?",
            body = "Remove \"${place.location.name}\" from Saved and its collections? Any visits already on your itinerary will remain intact.",
            confirmLabel = "Unsave",
            onConfirm = {
                pendingUnsave = null
                onUnsavePlace(place)
            },
            onDismiss = { pendingUnsave = null },
        )
    }

    pendingDeleteCollection?.let { collection ->
        ConfirmDestructiveDialog(
            title = "Delete collection?",
            body = "Delete \"${collection.name}\"? Only the collection is removed - all saved places and itinerary visits stay intact.",
            confirmLabel = "Delete collection",
            onConfirm = {
                pendingDeleteCollection = null
                onFilterChange(SavedFilterSelection.All)
                onDeleteCollection(collection)
            },
            onDismiss = { pendingDeleteCollection = null },
        )
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = bottomInset + 24.dp),
    ) {
        // Section header: Saved   [Map]  [+ Add]
        item(key = "saved_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Saved",
                    style = MaterialTheme.typography.headlineLarge,
                    color = colors.primaryText,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                if (showMapButton) {
                    Surface(
                        onClick = { onOpenMap(null) },
                        shape = CircleShape,
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.divider),
                        modifier = Modifier.defaultMinSize(minHeight = 42.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Outlined.Map, null, tint = colors.primaryText, modifier = Modifier.size(18.dp))
                            Text("Map", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (canEdit) {
                    Surface(
                        onClick = onAddSavedPlace,
                        shape = CircleShape,
                        color = colors.action,
                        contentColor = colors.onAction,
                        modifier = Modifier.defaultMinSize(minHeight = 42.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                            Text("Add", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Search input matching android-saved.png
        item(key = "saved_search") {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Search saved places", color = colors.secondaryText) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.secondaryText) },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                } else {
                    null
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedBorderColor = Color.Transparent,
                    focusedBorderColor = colors.primaryText,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }

        // Filter & Collection pills matching android-saved.png
        item(key = "saved_chips") {
            val unfiledCount = snapshot.savedPlaces.count { it.id !in allCollectionPlaceIds }
            val plannedCount = snapshot.savedPlaces.count { it.id in linkedPlaceIds }
            val unplannedCount = snapshot.savedPlaces.size - plannedCount
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "chip_all") {
                    SavedFilterPill(
                        label = "All ${snapshot.savedPlaces.size}",
                        active = activeFilter == SavedFilterSelection.All,
                        onClick = { onFilterChange(SavedFilterSelection.All) },
                    )
                }
                items(snapshot.collections, key = { "col_${it.id}" }) { collection ->
                    val count = collection.placeIds.count { id -> snapshot.savedPlaces.any { it.id == id } }
                    SavedFilterPill(
                        label = "${collection.name} $count",
                        active = activeFilter == SavedFilterSelection.CustomCollection(collection.id),
                        onClick = { onFilterChange(SavedFilterSelection.CustomCollection(collection.id)) },
                    )
                }
                items(metadataCategories, key = { "cat_${it.key}" }) { (cat, count) ->
                    SavedFilterPill(
                        label = "$cat $count",
                        active = activeFilter == SavedFilterSelection.PlaceCategory(cat),
                        onClick = { onFilterChange(SavedFilterSelection.PlaceCategory(cat)) },
                    )
                }
                item(key = "chip_planned") {
                    SavedFilterPill(
                        label = "Planned $plannedCount",
                        active = activeFilter == SavedFilterSelection.Planned,
                        onClick = { onFilterChange(SavedFilterSelection.Planned) },
                    )
                }
                item(key = "chip_unplanned") {
                    SavedFilterPill(
                        label = "Unplanned $unplannedCount",
                        active = activeFilter == SavedFilterSelection.Unplanned,
                        onClick = { onFilterChange(SavedFilterSelection.Unplanned) },
                    )
                }
                if (snapshot.collections.isNotEmpty()) {
                    item(key = "chip_unfiled") {
                        SavedFilterPill(
                            label = "Unfiled $unfiledCount",
                            active = activeFilter == SavedFilterSelection.Unfiled,
                            onClick = { onFilterChange(SavedFilterSelection.Unfiled) },
                        )
                    }
                }
                if (canEdit && isOnline) {
                    item(key = "chip_new_collection") {
                        Surface(
                            onClick = onCreateCollection,
                            shape = CircleShape,
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.divider),
                            modifier = Modifier.defaultMinSize(minHeight = 38.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.Add, null, Modifier.size(16.dp))
                                Text("Collection", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }

        // Active collection heading matching "Rainy day   ..." in android-saved.png
        if (activeCollection != null) {
            item(key = "collection_title_${activeCollection.id}") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = activeCollection.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        if (canEdit) {
                            Box {
                                IconButton(onClick = { collectionMenuOpen = true }) {
                                    Icon(Icons.Rounded.MoreHoriz, contentDescription = "Collection options")
                                }
                                ActionMenu(collectionMenuOpen, menuBackdrop, { collectionMenuOpen = false }) {
                                    MenuAction("Rename & manage places", Icons.Outlined.Edit, enabled = isOnline) {
                                        collectionMenuOpen = false
                                        onEditCollection(activeCollection)
                                    }
                                    MenuAction("Delete collection", Icons.Rounded.DeleteOutline, enabled = isOnline, destructive = true) {
                                        collectionMenuOpen = false
                                        pendingDeleteCollection = activeCollection
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = colors.divider, modifier = Modifier.padding(horizontal = 20.dp))
                }
            }
        }

        if (filteredPlaces.isEmpty()) {
            item(key = "saved_empty") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (snapshot.savedPlaces.isEmpty()) "No saved places yet" else "No matching saved places",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (snapshot.savedPlaces.isEmpty()) {
                                "Collect cafés, museums, and ideas here with research notes, organize them into collections, and add them to days whenever ready."
                            } else {
                                "Try clearing your search or choosing another collection filter."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                        if (canEdit && snapshot.savedPlaces.isEmpty()) {
                            TextButton(onClick = onAddSavedPlace) { Text("+ Save a place") }
                        }
                    }
                }
            }
        } else {
            items(filteredPlaces, key = { it.id }) { place ->
                val visits = remember(snapshot.days, place.id) {
                    TripPlanningLogic.visitsForSavedPlace(snapshot, place.id)
                }
                val suggestedMatches = remember(snapshot.days, place) {
                    if (visits.isEmpty()) TripPlanningLogic.suggestedMatchesForSavedPlace(snapshot, place) else emptyList()
                }
                SavedPlaceListRow(
                    place = place,
                    visits = visits,
                    suggestedMatches = suggestedMatches,
                    dayIndexByDate = dayIndexByDate,
                    activeCollection = activeCollection,
                    canEdit = canEdit,
                    isOnline = isOnline,
                    menuBackdrop = menuBackdrop,
                    onClickRow = { onEditSavedPlace(place) },
                    onAddToDay = { onAddPlaceToDay(place) },
                    onJumpToStop = onJumpToStop,
                    onLinkSuggestedStop = { stop -> onLinkSuggestedStop(stop, place) },
                    onManageCollections = { onManagePlaceCollections(place) },
                    onShowOnMap = { onOpenMap("saved/${place.id}") },
                    onDirections = { openExternalDirections(context, place.location, onCopiedFeedback) },
                    onRemoveFromCollection = activeCollection?.let { col -> { onRemoveFromCollection(col, place) } },
                    onUnsave = { pendingUnsave = place },
                )
                HorizontalDivider(color = colors.divider, modifier = Modifier.padding(horizontal = 20.dp))
            }
        }
    }
}

@Composable
private fun SavedFilterPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalIllucColors.current
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (active) colors.action else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (active) colors.onAction else colors.primaryText,
        modifier = Modifier
            .defaultMinSize(minHeight = 38.dp)
            .semantics { selected = active },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 8.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedPlaceListRow(
    place: SavedPlace,
    visits: List<ItineraryStop>,
    suggestedMatches: List<ItineraryStop>,
    dayIndexByDate: Map<String, Int>,
    activeCollection: PlaceCollection?,
    canEdit: Boolean,
    isOnline: Boolean,
    menuBackdrop: MenuBackdrop,
    onClickRow: () -> Unit,
    onAddToDay: () -> Unit,
    onJumpToStop: (ItineraryStop) -> Unit,
    onLinkSuggestedStop: (ItineraryStop) -> Unit,
    onManageCollections: () -> Unit,
    onShowOnMap: () -> Unit,
    onDirections: () -> Unit,
    onRemoveFromCollection: (() -> Unit)?,
    onUnsave: () -> Unit,
) {
    val colors = LocalIllucColors.current
    var menuOpen by remember(place.id) { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClickRow)
            .padding(start = 20.dp, end = 10.dp, top = 16.dp, bottom = 16.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Soft circular category icon badge (NO random stock photos!)
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.size(44.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = savedPlaceCategoryIcon(place.location),
                    contentDescription = null,
                    tint = colors.primaryText,
                    modifier = Modifier.size(21.dp),
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = place.location.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                    color = colors.primaryText,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "Options for ${place.location.name}", tint = colors.primaryText)
                    }
                    ActionMenu(menuOpen, menuBackdrop, { menuOpen = false }) {
                        if (canEdit) {
                            MenuAction(if (visits.isEmpty()) "Add to day" else "Visit again", Icons.Rounded.Add, enabled = isOnline) {
                                menuOpen = false
                                onAddToDay()
                            }
                            MenuAction("Collections", Icons.Rounded.CollectionsBookmark, enabled = isOnline) {
                                menuOpen = false
                                onManageCollections()
                            }
                            MenuAction("Edit place & note", Icons.Outlined.Edit) {
                                menuOpen = false
                                onClickRow()
                            }
                        }
                        if (place.location.point() != null) {
                            MenuAction("Show on map", Icons.Outlined.Map) {
                                menuOpen = false
                                onShowOnMap()
                            }
                        }
                        MenuAction("Directions", Icons.Rounded.Navigation) {
                            menuOpen = false
                            onDirections()
                        }
                        if (canEdit && onRemoveFromCollection != null && activeCollection != null) {
                            MenuAction("Remove from ${activeCollection.name}", Icons.Outlined.BookmarkRemove, enabled = isOnline) {
                                menuOpen = false
                                onRemoveFromCollection()
                            }
                        }
                        if (canEdit) {
                            MenuAction("Unsave from trip", Icons.Rounded.DeleteOutline, enabled = isOnline, destructive = true) {
                                menuOpen = false
                                onUnsave()
                            }
                        }
                    }
                }
            }

            val meta = listOfNotNull(
                place.location.metadata?.category?.takeIf { it.isNotBlank() },
                place.location.address?.takeIf { it.isNotBlank() && it != place.location.name },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (!place.notes.isNullOrBlank()) {
                Text(
                    text = place.notes,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.primaryText,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            FlowRow(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (visits.isNotEmpty()) {
                    visits.forEach { stop ->
                        val dayNum = dayIndexByDate[stop.dayDate]
                        val label = buildString {
                            if (dayNum != null) append("Day $dayNum") else append(DateTimeFormatting.formatMapDayPill(stop.dayDate))
                            stop.start?.time?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                        }
                        Surface(
                            onClick = { onJumpToStop(stop) },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(Icons.Rounded.Check, null, Modifier.size(15.dp), tint = colors.primaryText)
                                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                    if (canEdit && isOnline) {
                        Surface(
                            onClick = onAddToDay,
                            shape = CircleShape,
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.divider),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.Add, null, Modifier.size(15.dp))
                                Text("Visit again", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                } else if (canEdit) {
                    Surface(
                        onClick = onAddToDay,
                        shape = CircleShape,
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.divider),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.Rounded.Add, null, Modifier.size(16.dp), tint = colors.primaryText)
                            Text("Add to day", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                // Explicit link suggestion for older unlinked stops matching reliable provider IDs
                if (canEdit && isOnline && suggestedMatches.isNotEmpty()) {
                    val match = suggestedMatches.first()
                    Surface(
                        onClick = { onLinkSuggestedStop(match) },
                        shape = CircleShape,
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.divider),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.Link, null, Modifier.size(14.dp), tint = colors.secondaryText)
                            Text(
                                text = "Link \"${match.title}\"",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.secondaryText,
                            )
                        }
                    }
                }
            }
        }
    }
}
