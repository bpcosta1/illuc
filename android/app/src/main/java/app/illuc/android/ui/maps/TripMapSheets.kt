package app.illuc.android.ui.maps

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.MapCapabilities
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.screens.MapAppearanceSettings
import app.illuc.android.ui.state.IllucUiState
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TripMapSheets(
    snapshot: TripSnapshot,
    session: ActiveSession,
    uiState: IllucUiState,
    config: MapsConfig?,
    styleUrl: String?,
    mapAppearance: MapAppearance?,
    capabilities: MapCapabilities,
    isOnline: Boolean,
    days: List<ItineraryDay>,
    planDates: List<String>,
    visibleDates: List<String>,
    tripTitles: Map<String, String>,
    workspace: TripWorkspaceState,
    sheets: TripWorkspaceSheetState,
    mapState: TripMapState,
    content: TripMapContent,
    offline: TripMapOfflineState,
    actions: TripWorkspaceActions,
    viewModel: IllucViewModel,
) {
    val context = LocalContext.current
    val colors = LocalIllucColors.current
    if (sheets.compareMapDays) {
        AlertDialog(
            onDismissRequest = { sheets.compareMapDays = false },
            title = { Text("Visible map days") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    TextButton(onClick = { workspace.visibleMapDates = planDates }) { Text("Show all days") }
                    TextButton(onClick = { workspace.visibleMapDates = null }) { Text("Follow Plan") }
                    days.forEachIndexed { index, day ->
                        val checked = day.date in visibleDates
                        Row(
                            Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                .toggleable(value = checked, enabled = !checked || visibleDates.size > 1, onValueChange = { show ->
                                    workspace.visibleMapDates = if (show) visibleDates + day.date else visibleDates - day.date
                                }),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Checkbox(checked, onCheckedChange = null, enabled = !checked || visibleDates.size > 1)
                            Surface(shape = CircleShape, color = Color(dayColor(index)), contentColor = Color.White) {
                                Text("${index + 1}", Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                            Text(DateTimeFormatting.formatMapDayPill(day.date))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { sheets.compareMapDays = false }) { Text("Done") } },
        )
    }

    sheets.mapSheet?.let { sheet ->
        ModalBottomSheet(
            onDismissRequest = { sheets.mapSheet = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(sheet.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                when (sheet) {
                    MapSheet.APPEARANCE -> {
                        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            MapAppearanceSettings(uiState.mapAppearance, config?.style?.mode, viewModel::setMapAppearance)
                        }
                    }
                    MapSheet.SEARCH -> {
                        Box(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                            ExplorePanel(
                                capabilities = capabilities,
                                isOnline = isOnline,
                                viewport = mapState.viewport,
                                fallback = mapState.savedCamera?.target?.let { MapPoint(it.latitude, it.longitude) }
                                    ?: content.searchScope.defaultArea?.center ?: content.destinationPoint,
                                searchScope = content.searchScope,
                                savedPlaces = snapshot.savedPlaces,
                                results = mapState.exploreResults,
                                onResults = { mapState.exploreResults = it },
                                viewModel = viewModel,
                                onPick = { picked ->
                                    sheets.mapSheet = null
                                    actions.openPlaceEditor(picked)
                                },
                                onPickSaved = { saved ->
                                    sheets.mapSheet = null
                                    actions.openPlaceEditor(saved.location, saved = saved)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (sheets.showOfflineMaps) {
        OfflineMapsDialog(
            namespace = session.namespaceKey,
            snapshot = snapshot,
            days = days,
            initialDayDate = workspace.selectedDayDate,
            viewport = mapState.viewport,
            otherTripTitles = tripTitles,
            config = config,
            styleUrl = styleUrl,
            isOnline = isOnline,
            onRegionsChanged = { offline.regions = it },
            onRetryMapsConfig = viewModel::refreshMapsConfig,
            onClose = { sheets.showOfflineMaps = false },
        )
    }

    if (sheets.showCreditsDialog) {
        AlertDialog(
            onDismissRequest = { sheets.showCreditsDialog = false },
            title = { Text("Map attribution") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Credits(content.attribution)
                    if (mapAppearance != null) {
                        HorizontalDivider()
                        Text("Illuc map styles", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Based on OpenFreeMap Liberty and Dark, with Illuc colors and place icons.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "Dark Matter look-and-feel: CC BY 4.0. OpenFreeMap style code: BSD-3-Clause.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    "https://github.com/hyperknot/openfreemap-styles/blob/main/styles/dark/LICENSE.md".toUri(),
                                ),
                            )
                        }) { Text("View dark style license") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { sheets.showCreditsDialog = false }) { Text("Close") } },
        )
    }
}
