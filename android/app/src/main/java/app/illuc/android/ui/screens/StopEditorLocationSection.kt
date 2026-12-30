package app.illuc.android.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.MapLookup
import app.illuc.android.data.model.MapCapabilities
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.ui.components.IllucLabeledTextField
import app.illuc.android.ui.maps.LocationProvenance
import app.illuc.android.ui.maps.LocationSearch
import app.illuc.android.ui.maps.ResolvedTripSearchScope
import app.illuc.android.ui.maps.TimeZoneSuggestion
import app.illuc.android.ui.maps.point
import app.illuc.android.ui.state.StopDraft
import app.illuc.android.ui.state.StopEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors
import kotlinx.coroutines.launch

@Composable
internal fun StopEditorLocationSection(
    state: StopEditorUiState,
    isTravelLeg: Boolean,
    showArrivalSection: Boolean,
    onShowArrivalSectionChange: (Boolean) -> Unit,
    coordinatesVisible: Boolean,
    coordinatesHaveErrors: Boolean,
    onToggleCoordinates: (Boolean) -> Unit,
    savedPlaces: List<SavedPlace>,
    tripDestination: PlaceLocation?,
    searchScope: ResolvedTripSearchScope?,
    mapsCapabilities: MapCapabilities?,
    isOnline: Boolean,
    onLocationLookup: suspend (MapLookup, Map<String, String>) -> ApiResult<List<PlaceLocation>>,
    onUpdateDraft: ((StopDraft) -> StopDraft) -> Unit,
) {
    val colors = LocalIllucColors.current
    val draft = state.draft

    var manual by rememberSaveable(draft.stopId) { mutableStateOf(false) }
    val locationRequired = isTravelLeg || showArrivalSection || coordinatesHaveErrors ||
        state.fieldErrors.keys.any { it.startsWith("location") }
    if (!locationRequired) {
        TextButton(onClick = { manual = !manual }) {
            Text(
                when {
                    manual -> "Hide location details"
                    draft.locationName.isNotBlank() -> "Edit location · ${draft.locationName}"
                    else -> "Enter location manually"
                },
            )
        }
    }
    if (manual || locationRequired) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (showArrivalSection) "Departure place" else "Location",
                style = MaterialTheme.typography.titleMedium,
                color = colors.primaryText,
            )
            TextButton(
                onClick = { onToggleCoordinates(!coordinatesVisible) },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(if (coordinatesVisible) "Hide coordinates" else "+ Coordinates")
            }
        }

        IllucLabeledTextField(
            value = draft.locationName,
            onValueChange = { v -> onUpdateDraft { it.withReplacedLocationName(v) } },
            label = "Place name",
            placeholder = { Text("e.g. Warsaw Chopin Airport (WAW)") },
            singleLine = true,
            isError = state.fieldErrors["location.name"] != null,
            supportingText = state.fieldErrors["location.name"]?.let { msg ->
                { Text(msg, color = colors.error) }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        IllucLabeledTextField(
            value = draft.locationAddress,
            onValueChange = { v -> onUpdateDraft { it.copy(locationAddress = v) } },
            label = "Address",
            placeholder = { Text("Street, terminal, or neighborhood") },
            singleLine = false,
            minLines = 1,
            maxLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )

        if (coordinatesVisible) {
            CoordinateFieldsRow(
                latitude = draft.locationLatitude,
                longitude = draft.locationLongitude,
                latitudeError = state.fieldErrors["location.latitude"],
                longitudeError = state.fieldErrors["location.longitude"],
                onLatitudeChange = { v ->
                    onUpdateDraft { it.copy(locationLatitude = v, locationMetadata = null, savedPlaceId = null) }
                },
                onLongitudeChange = { v ->
                    onUpdateDraft { it.copy(locationLongitude = v, locationMetadata = null, savedPlaceId = null) }
                },
            )
        }
    }

    if (!showArrivalSection && manual) {
        TextButton(
            onClick = { onShowArrivalSectionChange(true) },
            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
        ) {
            Icon(imageVector = Icons.Rounded.Add, contentDescription = null)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Add arrival place")
        }
    } else if (showArrivalSection) {
        Text(
            text = "Arrival place (optional)",
            style = MaterialTheme.typography.titleMedium,
            color = colors.primaryText,
        )
        IllucLabeledTextField(
            value = draft.arrivalLocationName,
            onValueChange = { v -> onUpdateDraft { it.withReplacedArrivalLocationName(v) } },
            label = "Arrival place name",
            placeholder = { Text("e.g. Haneda Airport Terminal 3 (HND)") },
            singleLine = true,
            isError = state.fieldErrors["arrivalLocation.name"] != null,
            supportingText = state.fieldErrors["arrivalLocation.name"]?.let { msg ->
                { Text(msg, color = colors.error) }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        IllucLabeledTextField(
            value = draft.arrivalLocationAddress,
            onValueChange = { v -> onUpdateDraft { it.copy(arrivalLocationAddress = v) } },
            label = "Arrival address",
            singleLine = false,
            minLines = 1,
            maxLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        StopLocationLookup(
            place = draft.buildArrivalLocation(),
            savedPlaces = savedPlaces,
            tripDestination = tripDestination,
            searchScope = searchScope,
            capabilities = mapsCapabilities,
            online = isOnline,
            lookup = onLocationLookup,
            onSelected = { place ->
                onToggleCoordinates(true)
                onUpdateDraft { it.withSelectedArrivalLocation(place) }
            },
            onSelectedSavedPlace = { saved ->
                onToggleCoordinates(true)
                onUpdateDraft { it.withSelectedArrivalLocation(saved.location) }
            },
            onClearPlace = { onUpdateDraft { it.withClearedArrivalLocation() } },
            onUseZone = { zone -> onUpdateDraft { it.copy(endTimeZone = zone) } },
        )

        if (coordinatesVisible) {
            CoordinateFieldsRow(
                latitude = draft.arrivalLocationLatitude,
                longitude = draft.arrivalLocationLongitude,
                latitudeError = state.fieldErrors["arrivalLocation.latitude"],
                longitudeError = state.fieldErrors["arrivalLocation.longitude"],
                onLatitudeChange = { v ->
                    onUpdateDraft { it.copy(arrivalLocationLatitude = v, arrivalLocationMetadata = null) }
                },
                onLongitudeChange = { v ->
                    onUpdateDraft { it.copy(arrivalLocationLongitude = v, arrivalLocationMetadata = null) }
                },
            )
        }
    }
}

@Composable
private fun CoordinateFieldsRow(
    latitude: String,
    longitude: String,
    latitudeError: String?,
    longitudeError: String?,
    onLatitudeChange: (String) -> Unit,
    onLongitudeChange: (String) -> Unit,
) {
    val colors = LocalIllucColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        IllucLabeledTextField(
            value = latitude,
            onValueChange = onLatitudeChange,
            label = "Latitude",
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            isError = latitudeError != null,
            supportingText = latitudeError?.let { msg -> { Text(msg, color = colors.error) } },
            modifier = Modifier.weight(1f),
        )
        IllucLabeledTextField(
            value = longitude,
            onValueChange = onLongitudeChange,
            label = "Longitude",
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            isError = longitudeError != null,
            supportingText = longitudeError?.let { msg -> { Text(msg, color = colors.error) } },
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StopLocationLookup(
    initiallyOpen: Boolean = false,
    savedPlaces: List<SavedPlace> = emptyList(),
    place: PlaceLocation?,
    tripDestination: PlaceLocation?,
    searchScope: ResolvedTripSearchScope? = null,
    capabilities: MapCapabilities?,
    online: Boolean,
    lookup: suspend (MapLookup, Map<String, String>) -> ApiResult<List<PlaceLocation>>,
    onSelected: (PlaceLocation) -> Unit,
    onSelectedSavedPlace: ((SavedPlace) -> Unit)? = null,
    onClearPlace: (() -> Unit)? = null,
    onUseZone: (String) -> Unit,
) {
    var searchOpen by remember { mutableStateOf(initiallyOpen && place == null) }
    val point = place.point()
    var reverse by remember(point) { mutableStateOf<PlaceLocation?>(null) }
    var message by remember(point) { mutableStateOf<String?>(null) }
    var loading by remember(point) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var savedOpen by remember { mutableStateOf(false) }
    val searchable = online && capabilities != null && (capabilities.autocomplete || capabilities.geocoding)
    if (searchable && searchOpen) {
        LocationSearch(
            capabilities = requireNotNull(capabilities),
            lookup = lookup,
            onSelect = { onSelected(it); searchOpen = false },
            bias = searchScope?.defaultArea?.center ?: point ?: tripDestination.point(),
            scope = searchScope,
            savedPlaces = savedPlaces,
            onSelectSaved = { saved ->
                if (onSelectedSavedPlace != null) onSelectedSavedPlace(saved)
                else onSelected(saved.location)
                searchOpen = false
            },
            onBookmarks = if (savedPlaces.isEmpty()) null else ({ savedOpen = true }),
        )
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (searchable) TextButton(onClick = { searchOpen = true }) { Text(if (place != null) "Replace place" else "Look up a place") }
            if (savedPlaces.isNotEmpty()) TextButton(onClick = { savedOpen = true }) { Text("Saved places") }
            if (place != null && onClearPlace != null) {
                TextButton(onClick = { onClearPlace(); searchOpen = true }) { Text("Clear") }
            }
        }
    }
    if (savedOpen) {
        ModalBottomSheet(onDismissRequest = { savedOpen = false }, containerColor = LocalIllucColors.current.surface) {
            Text("Saved places", Modifier.padding(horizontal = 18.dp), style = MaterialTheme.typography.titleLarge)
            LazyColumn(contentPadding = PaddingValues(16.dp)) {
                items(savedPlaces, key = { it.id }) { saved ->
                    Column(
                        Modifier.fillMaxWidth().clickable {
                            if (onSelectedSavedPlace != null) onSelectedSavedPlace(saved)
                            else onSelected(saved.location)
                            searchOpen = false
                            savedOpen = false
                        }.padding(vertical = 14.dp),
                    ) {
                        Text(saved.location.name, style = MaterialTheme.typography.titleMedium)
                        saved.location.address?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    if (place != null) LocationProvenance(place)
    TimeZoneSuggestion(place, onUseZone)
    if (online && capabilities?.reverseGeocoding == true && point != null && place?.metadata?.timeZone == null) {
        TextButton(enabled = !loading, onClick = {
            loading = true
            message = null
            scope.launch {
                try {
                    when (val result = lookup(MapLookup.REVERSE, point.apiParameters())) {
                        is ApiResult.Success -> {
                            reverse = result.data.firstOrNull()
                            if (reverse?.metadata?.timeZone == null) message = "No time zone suggestion was found."
                        }
                        is ApiResult.Failure -> message = result.error.userMessage
                    }
                } finally { loading = false }
            }
        }) { Text(if (loading) "Looking up time zone…" else "Look up time zone from coordinates") }
        reverse?.let { LocationProvenance(it) }
        TimeZoneSuggestion(reverse, onUseZone)
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
