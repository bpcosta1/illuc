package app.illuc.android.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.PlaceCollection
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.ui.components.EditorSheet
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.components.IllucLabeledTextField
import app.illuc.android.ui.components.destructiveColor
import app.illuc.android.ui.state.CollectionEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors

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
