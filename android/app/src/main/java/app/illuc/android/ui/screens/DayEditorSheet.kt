package app.illuc.android.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.illuc.android.ui.components.ConflictDraftBanner
import app.illuc.android.ui.components.EditorSheet
import app.illuc.android.ui.components.IllucLabeledTextField
import app.illuc.android.ui.components.destructiveColor
import app.illuc.android.ui.state.DayEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting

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
