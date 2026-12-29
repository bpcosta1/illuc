package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.StopCategory
import app.illuc.android.ui.components.ConflictDraftBanner
import app.illuc.android.ui.components.stopCategoryIcon
import app.illuc.android.ui.state.StopDraft
import app.illuc.android.ui.state.StopEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors

@Composable
internal fun StopEditorStatusBanners(
    state: StopEditorUiState,
    isOnline: Boolean,
    onReloadConflict: (keepDraft: Boolean) -> Unit,
) {
    val colors = LocalIllucColors.current
    if (!isOnline) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = colors.canvas,
            border = BorderStroke(1.dp, colors.sunsetAccent),
        ) {
            Text(
                text = "Offline. Saving needs a connection to your server - your draft will stay here.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.primaryText,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            )
        }
    }

    if (state.conflict != null) {
        ConflictDraftBanner(
            message = state.conflict.message,
            expectedRevision = state.conflict.expectedRevision,
            currentRevision = state.conflict.currentRevision,
            isReloading = state.isReloading,
            onReloadKeepDraft = { onReloadConflict(true) },
            onReloadDiscardDraft = { onReloadConflict(false) },
        )
    }

    state.latestStop?.let { latest ->
        Text("Latest saved stop: ${latest.title} · ${latest.dayDate}", style = MaterialTheme.typography.bodyMedium)
        latest.notes?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Text("Saving reapplies your changed fields and booking links.", style = MaterialTheme.typography.bodySmall)
    }

    if (!state.errorMessage.isNullOrBlank()) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = colors.errorContainer,
        ) {
            Text(
                text = state.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            )
        }
    }
}

@Composable
internal fun LinkedSavedPlaceCard(
    linkedSavedPlace: SavedPlace,
    onCopyNote: (String) -> Unit,
) {
    val colors = LocalIllucColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Linked to saved place: ${linkedSavedPlace.location.name}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!linkedSavedPlace.notes.isNullOrBlank()) {
                TextButton(onClick = { onCopyNote(linkedSavedPlace.notes.trim()) }) {
                    Text("Copy saved note")
                }
            }
        }
    }
}

@Composable
internal fun StopCategorySelector(
    category: StopCategory,
    onSelect: (StopCategory) -> Unit,
) {
    val colors = LocalIllucColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Category",
            style = MaterialTheme.typography.labelLarge,
            color = colors.secondaryText,
        )
        val categories = listOf(StopCategory.ACTIVITY, StopCategory.FOOD)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (category !in categories && category != StopCategory.OTHER) {
                Text(category.label, style = MaterialTheme.typography.bodyMedium)
            } else {
                categories.forEach { item ->
                    val selected = category == item ||
                        (category == StopCategory.OTHER && item == StopCategory.ACTIVITY)
                    CategoryChip(item, selected, Modifier.weight(1f)) {
                        onSelect(item)
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryChip(
    category: StopCategory,
    active: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val colors = LocalIllucColors.current
    Surface(
        modifier = modifier.defaultMinSize(minHeight = 48.dp).semantics { selected = active },
        shape = CircleShape,
        onClick = onClick,
        color = if (active) colors.action else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (active) colors.onAction else colors.primaryText,
    ) {
        Row(
            Modifier.padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        ) {
            Icon(stopCategoryIcon(category), null, Modifier.size(16.dp))
            Text(category.label, style = MaterialTheme.typography.labelLarge)
        }
    }
}
