package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.illuc.android.ui.components.ConflictDraftBanner
import app.illuc.android.ui.components.TimeZonePickerDialog
import app.illuc.android.ui.state.TripDraft
import app.illuc.android.ui.state.TripEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripEditorScreen(
    state: TripEditorUiState,
    isOnline: Boolean,
    onUpdateDraft: ((TripDraft) -> TripDraft) -> Unit,
    onSave: () -> Unit,
    onReloadConflict: (keepDraft: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val draft = state.draft
    var showTimeZonePicker by remember { mutableStateOf(false) }

    if (showTimeZonePicker) {
        TimeZonePickerDialog(
            currentTimeZone = draft.homeTimeZone,
            onSelect = { zone ->
                onUpdateDraft { it.copy(homeTimeZone = zone) }
                showTimeZonePicker = false
            },
            onClear = {
                onUpdateDraft { it.copy(homeTimeZone = "") }
                showTimeZonePicker = false
            },
            onDismiss = { showTimeZonePicker = false },
        )
    }

    Scaffold(
        containerColor = colors.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (draft.isEditing) "Edit trip" else "New trip",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(imageVector = Icons.Rounded.Close, contentDescription = "Close")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surface,
                    titleContentColor = colors.primaryText,
                ),
            )
        },
        bottomBar = {
            Surface(
                color = colors.surface,
                border = BorderStroke(1.dp, colors.divider),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onClose,
                        enabled = !state.isSaving,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 52.dp),
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = onSave,
                        enabled = !state.isSaving && !state.isReloading && state.conflict == null,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1.4f)
                            .defaultMinSize(minHeight = 52.dp),
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = colors.onAction,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Saving")
                        } else {
                            Text(if (draft.isEditing) "Save changes" else "Create trip")
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!isOnline) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.canvas,
                    border = BorderStroke(1.dp, colors.sunsetAccent),
                ) {
                    Text(
                        text = "You appear offline. Editing requires a connection to your Illuc server; your draft stays intact if saving fails.",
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

            OutlinedTextField(
                value = draft.title,
                onValueChange = { v -> onUpdateDraft { it.copy(title = v) } },
                label = { Text("Trip title *") },
                placeholder = { Text("e.g. Lisbon to Tokyo Autumn 2026") },
                isError = state.fieldErrors["title"] != null,
                supportingText = state.fieldErrors["title"]?.let { msg -> { Text(msg, color = colors.error) } },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = draft.description,
                onValueChange = { v -> onUpdateDraft { it.copy(description = v) } },
                label = { Text("Notes / description") },
                placeholder = { Text("Flights, neighborhoods, packing reminders") },
                minLines = 3,
                maxLines = 6,
                isError = state.fieldErrors["description"] != null,
                supportingText = state.fieldErrors["description"]?.let { msg ->
                    { Text(msg, color = colors.error) }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = draft.startDate,
                    onValueChange = { v -> onUpdateDraft { it.copy(startDate = v) } },
                    label = { Text("Start date") },
                    placeholder = { Text("YYYY-MM-DD") },
                    singleLine = true,
                    isError = state.fieldErrors["startDate"] != null,
                    supportingText = state.fieldErrors["startDate"]?.let { msg ->
                        { Text(msg, color = colors.error) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )

                OutlinedTextField(
                    value = draft.endDate,
                    onValueChange = { v -> onUpdateDraft { it.copy(endDate = v) } },
                    label = { Text("End date") },
                    placeholder = { Text("YYYY-MM-DD") },
                    singleLine = true,
                    isError = state.fieldErrors["endDate"] != null,
                    supportingText = state.fieldErrors["endDate"]?.let { msg ->
                        { Text(msg, color = colors.error) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = draft.homeTimeZone,
                    onValueChange = { v -> onUpdateDraft { it.copy(homeTimeZone = v) } },
                    label = { Text("Home / default time zone") },
                    placeholder = { Text("Europe/Lisbon") },
                    singleLine = true,
                    isError = state.fieldErrors["homeTimeZone"] != null,
                    supportingText = state.fieldErrors["homeTimeZone"]?.let { msg ->
                        { Text(msg, color = colors.error) }
                    } ?: { Text("IANA zone used as default for new stops") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = { showTimeZonePicker = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .defaultMinSize(minWidth = 48.dp, minHeight = 52.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = "Browse time zones",
                    )
                }
            }
        }
    }
}
