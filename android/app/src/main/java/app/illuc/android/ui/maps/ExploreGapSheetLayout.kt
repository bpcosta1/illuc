package app.illuc.android.ui.maps

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.illuc.android.ui.theme.LocalReducedMotion

internal data class GapSheetLayout(val height: Dp, val handle: Modifier)

@Composable
internal fun gapSheetLayout(
    state: ExploreGapState,
    gapOpen: Boolean,
    maxHeight: Dp,
    showingMap: Boolean,
    onDismiss: () -> Unit,
): GapSheetLayout {
    val density = LocalDensity.current
    val reducedMotion = LocalReducedMotion.current
    val gapHeight = if (gapOpen) {
        if (state.expanded) maxHeight * 0.85f
        else if (maxHeight < 500.dp) maxHeight * 0.65f
        else if (showingMap) maxHeight * 0.42f else maxHeight * 0.47f
    } else 0.dp
    var drag by remember(state.anchors) { mutableFloatStateOf(0f) }
    var dragging by remember(state.anchors) { mutableStateOf(false) }
    val dragOffset = with(density) { drag.toDp() }
    val sheetHeight by animateDpAsState(
        targetValue = if (gapOpen) (gapHeight - dragOffset).coerceIn(gapHeight - 38.dp, maxHeight * 0.9f) else 0.dp,
        animationSpec = if (dragging || reducedMotion) snap() else tween(190),
        label = "Gap sheet height",
    )
    if (!gapOpen) return GapSheetLayout(0.dp, Modifier)

    val closeGap by rememberUpdatedState(onDismiss)
    val dragThreshold = with(density) { 40.dp.toPx() }
    val handle = Modifier
        .pointerInput(state, dragThreshold) {
            detectVerticalDragGestures(
                onDragStart = { dragging = true },
                onDragEnd = {
                    when {
                        drag < -dragThreshold -> state.expanded = true
                        drag > dragThreshold && state.expanded -> state.expanded = false
                        drag > dragThreshold -> closeGap()
                    }
                    dragging = false
                    drag = 0f
                },
                onDragCancel = {
                    dragging = false
                    drag = 0f
                },
                onVerticalDrag = { change, amount ->
                    change.consume()
                    drag += amount
                },
            )
        }
        .clickable(role = Role.Button) { state.expanded = !state.expanded }
        .semantics {
            contentDescription = if (state.expanded) "Collapse gap suggestions" else "Expand gap suggestions"
        }
    return GapSheetLayout(sheetHeight, handle)
}
