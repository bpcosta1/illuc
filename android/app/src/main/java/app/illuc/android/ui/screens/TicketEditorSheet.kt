package app.illuc.android.ui.screens

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.illuc.android.data.local.TicketFileValidator
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TripMember
import app.illuc.android.ui.components.EditorSheet
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.components.IllucLabeledTextField
import app.illuc.android.ui.components.destructiveColor
import app.illuc.android.ui.state.TicketEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import java.io.ByteArrayOutputStream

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
