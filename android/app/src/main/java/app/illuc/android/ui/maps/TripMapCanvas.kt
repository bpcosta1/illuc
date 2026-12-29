package app.illuc.android.ui.maps

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.ui.theme.LocalIllucColors
import com.kyant.backdrop.backdrops.LayerBackdrop

@Composable
internal fun TripMapCanvas(
    config: MapsConfig?,
    configError: String?,
    styleUrl: String?,
    mapAppearance: MapAppearance?,
    isOnline: Boolean,
    canEdit: Boolean,
    allowsManualPins: Boolean,
    mapState: TripMapState,
    content: TripMapContent,
    backdrop: LayerBackdrop?,
    topInset: Dp,
    bottomInset: Dp,
    onSelectMarker: (String) -> Unit,
    onSelectPoi: (PlaceLocation) -> Unit,
    onDropPin: (MapPoint) -> Unit,
    onRetry: () -> Unit,
) {
    val colors = LocalIllucColors.current
    if (styleUrl != null && mapState.renderedError == null) {
        NativeTripMap(
            styleUrl = styleUrl,
            markers = content.markers,
            selectedId = content.activeSelectedMarkerId,
            route = content.overlayLines,
            camera = mapState.camera,
            initialPoints = content.selectedPoint?.let(::listOf) ?: content.fitPoints,
            savedCamera = mapState.savedCamera,
            onCameraIdle = { mapState.savedCamera = it },
            onCameraApplied = { if (mapState.camera == it) mapState.camera = null },
            topInset = topInset,
            bottomInset = bottomInset,
            dropping = mapState.droppingPin && canEdit,
            canDrop = canEdit && allowsManualPins,
            onSelect = onSelectMarker,
            onSelectMapPoi = onSelectPoi,
            basemapAttribution = config?.style?.attribution.orEmpty(),
            backdrop = backdrop,
            appearance = mapAppearance,
            onDrop = { if (canEdit && allowsManualPins) onDropPin(it) },
            onViewport = { mapState.viewport = it },
            onError = { error ->
                if (mapAppearance != null) mapState.fallbackStyle = true
                else {
                    mapState.renderedError = error
                    mapState.droppingPin = false
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        val fallbackNotice = mapState.renderedError ?: when {
            !isOnline && config == null -> "Offline - basemap settings have not been cached yet."
            configError != null && config == null -> configError
            config?.style?.mode == "disabled" -> "The server has disabled the basemap."
            config != null && styleUrl == null -> "Basemap style is unavailable."
            else -> "Loading map..."
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = colors.secondaryText,
                modifier = Modifier.size(34.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = fallbackNotice,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryText,
            )
            if (isOnline) {
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = onRetry) {
                    Text("Retry map")
                }
            }
        }
    }
}


@Composable
internal fun TripMapPane(
    modifier: Modifier,
    isSplitPane: Boolean,
    showSelectionCard: Boolean,
    lensClearance: Dp,
    creditsClearance: Dp,
    canvas: @Composable (topInset: Dp, bottomInset: Dp) -> Unit,
    topOverlays: @Composable ColumnScope.(onChromeSizeChanged: (Int) -> Unit) -> Unit,
    bottomOverlays: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val colors = LocalIllucColors.current
    var mapTopChromeHeight by remember { mutableIntStateOf(0) }
    val topInset = when {
        mapTopChromeHeight > 0 -> with(density) { mapTopChromeHeight.toDp() } + 62.dp
        isSplitPane -> 108.dp
        else -> 208.dp
    }
    Box(modifier = modifier.background(colors.canvas)) {
        canvas(
            topInset,
            creditsClearance + (if (!isSplitPane) lensClearance + 45.dp else 0.dp) +
                (if (showSelectionCard) 140.dp else 12.dp),
        )
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
            topOverlays { mapTopChromeHeight = it }
        }
        // Attribution and the selected item float above the lens.
        Column(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding(),
        ) {
            bottomOverlays()
        }
    }
}
