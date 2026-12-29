package app.illuc.android.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.ItineraryShareFormat
import app.illuc.android.util.ItineraryShareFormatter
import app.illuc.android.util.ItineraryShareOptions
import app.illuc.android.util.ItineraryShareScope

private enum class PendingExportKind(val mimeType: String, val extension: String) {
    TXT("text/plain", "txt"),
    MD("text/markdown", "md"),
    ICS("text/calendar", "ics"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ShareItinerarySheet(
    snapshot: TripSnapshot,
    days: List<ItineraryDay>,
    initialDayDate: String?,
    onFeedback: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val context = LocalContext.current
    val scroll = rememberScrollState()

    val validInitialDay = remember(days, initialDayDate) {
        initialDayDate?.takeIf { target -> days.any { it.date == target } }
            ?: days.firstOrNull()?.date
    }

    var scope by remember(snapshot.trip.id, initialDayDate) {
        mutableStateOf(
            if (!initialDayDate.isNullOrBlank() && validInitialDay != null) {
                ItineraryShareScope.DAY
            } else {
                ItineraryShareScope.TRIP
            },
        )
    }
    var selectedDayDate by remember(snapshot.trip.id, validInitialDay) {
        mutableStateOf(validInitialDay)
    }
    var previewFormat by remember(snapshot.trip.id) {
        mutableStateOf(ItineraryShareFormat.WHATSAPP)
    }
    var options by remember(snapshot.trip.id) {
        mutableStateOf(ItineraryShareOptions())
    }
    var pendingExport by remember { mutableStateOf<Pair<PendingExportKind, String>?>(null) }

    val effectiveScope = if (days.isEmpty()) ItineraryShareScope.TRIP else scope
    val effectiveDayDate = if (effectiveScope == ItineraryShareScope.DAY) {
        selectedDayDate?.takeIf { target -> days.any { it.date == target } } ?: days.firstOrNull()?.date
    } else {
        null
    }

    val whatsappOutput = remember(snapshot, days, effectiveScope, effectiveDayDate, options) {
        ItineraryShareFormatter.format(snapshot, days, effectiveScope, effectiveDayDate, ItineraryShareFormat.WHATSAPP, options)
    }
    val plainOutput = remember(snapshot, days, effectiveScope, effectiveDayDate, options) {
        ItineraryShareFormatter.format(snapshot, days, effectiveScope, effectiveDayDate, ItineraryShareFormat.PLAIN, options)
    }
    val markdownOutput = remember(snapshot, days, effectiveScope, effectiveDayDate, options) {
        ItineraryShareFormatter.format(snapshot, days, effectiveScope, effectiveDayDate, ItineraryShareFormat.MARKDOWN, options)
    }
    val activeOutput = when (previewFormat) {
        ItineraryShareFormat.WHATSAPP -> whatsappOutput
        ItineraryShareFormat.PLAIN -> plainOutput
        ItineraryShareFormat.MARKDOWN -> markdownOutput
    }

    val exportTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val content = pendingExport?.second
        pendingExport = null
        if (uri != null && content != null) {
            writeExportToUri(context, uri, content, onFeedback, "Text itinerary saved.")
        }
    }
    val exportMdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        val content = pendingExport?.second
        pendingExport = null
        if (uri != null && content != null) {
            writeExportToUri(context, uri, content, onFeedback, "Markdown itinerary saved.")
        }
    }
    val exportIcsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/calendar"),
    ) { uri ->
        val content = pendingExport?.second
        pendingExport = null
        if (uri != null && content != null) {
            writeExportToUri(context, uri, content, onFeedback, "Calendar file saved.")
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(scroll)
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (effectiveScope == ItineraryShareScope.DAY) "Share day itinerary" else "Share & export",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.primaryText,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = "Send a clean itinerary through WhatsApp, email, or another app. Recipients do not need an Illuc account.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }

            if (days.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = effectiveScope == ItineraryShareScope.DAY,
                            onClick = { scope = ItineraryShareScope.DAY },
                            label = { Text("Single day") },
                        )
                        FilterChip(
                            selected = effectiveScope == ItineraryShareScope.TRIP,
                            onClick = { scope = ItineraryShareScope.TRIP },
                            label = { Text("Whole trip (${days.size})") },
                        )
                    }

                    if (effectiveScope == ItineraryShareScope.DAY) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            days.forEachIndexed { idx, day ->
                                val pill = DateTimeFormatting.formatMapDayPill(day.date)
                                FilterChip(
                                    selected = day.date == effectiveDayDate,
                                    onClick = { selectedDayDate = day.date },
                                    label = { Text("Day ${idx + 1} · $pill") },
                                )
                            }
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ShareToggleRow(
                        label = "Include directions links",
                        checked = options.includeDirections,
                        onCheckedChange = { options = options.copy(includeDirections = it) },
                    )
                    ShareToggleRow(
                        label = "Include notes",
                        checked = options.includeNotes,
                        onCheckedChange = { options = options.copy(includeNotes = it) },
                    )
                    ShareToggleRow(
                        label = "Include booking references",
                        checked = options.includeBookingReferences,
                        onCheckedChange = { options = options.copy(includeBookingReferences = it) },
                    )
                    Text(
                        text = "Booking references, private notes, and tickets are excluded by default. Tickets are never exported.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Share via",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IllucActionButton(
                        onClick = { shareToWhatsApp(context, whatsappOutput.text) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("WhatsApp")
                    }
                    IllucActionButton(
                        secondary = true,
                        onClick = { shareToGmail(context, plainOutput.subject, plainOutput.text) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Gmail")
                    }
                    IllucActionButton(
                        secondary = true,
                        onClick = { shareToEmail(context, plainOutput.subject, plainOutput.text) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Email")
                    }
                    IllucActionButton(
                        secondary = true,
                        onClick = {
                            copyTextToClipboard(context, activeOutput.subject, activeOutput.text)
                            onFeedback("Itinerary copied to clipboard.")
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy")
                    }
                    IllucActionButton(
                        secondary = true,
                        onClick = { shareWithChooser(context, activeOutput.subject, activeOutput.text) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("More")
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ItineraryShareFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = previewFormat == fmt,
                            onClick = { previewFormat = fmt },
                            label = { Text(fmt.label) },
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.canvas,
                    border = BorderStroke(1.dp, colors.divider),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp),
                ) {
                    SelectionContainer {
                        Text(
                            text = activeOutput.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.primaryText,
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.divider)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Export file",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IllucActionButton(
                        secondary = true,
                        onClick = {
                            pendingExport = PendingExportKind.TXT to "${plainOutput.text}\n"
                            exportTxtLauncher.launch("${plainOutput.filenameBase}.txt")
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                    ) {
                        Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Text (.txt)")
                    }
                    IllucActionButton(
                        secondary = true,
                        onClick = {
                            pendingExport = PendingExportKind.MD to "${markdownOutput.text}\n"
                            exportMdLauncher.launch("${markdownOutput.filenameBase}.md")
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                    ) {
                        Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Markdown (.md)")
                    }
                    IllucActionButton(
                        secondary = true,
                        onClick = {
                            val ics = ItineraryShareFormatter.buildIcs(
                                snapshot = snapshot,
                                days = days,
                                scope = effectiveScope,
                                dayDate = effectiveDayDate,
                                options = options,
                            )
                            pendingExport = PendingExportKind.ICS to ics
                            exportIcsLauncher.launch("${plainOutput.filenameBase}.ics")
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                    ) {
                        Icon(Icons.Outlined.CalendarMonth, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Calendar (.ics)")
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = LocalIllucColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.primaryText,
        )
    }
}

private fun shareToWhatsApp(context: Context, text: String) {
    val waIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        setPackage("com.whatsapp")
        putExtra(Intent.EXTRA_TEXT, text)
    }
    try {
        context.startActivity(waIntent)
    } catch (_: ActivityNotFoundException) {
        try {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(ItineraryShareFormatter.buildWhatsAppUrl(text)))
            context.startActivity(webIntent)
        } catch (_: ActivityNotFoundException) {
            shareWithChooser(context, "Itinerary", text)
        }
    }
}

private fun shareToGmail(context: Context, subject: String, body: String) {
    val gmailIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        setPackage("com.google.android.gm")
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
    }
    try {
        context.startActivity(gmailIntent)
    } catch (_: ActivityNotFoundException) {
        shareToEmail(context, subject, body)
    }
}

private fun shareToEmail(context: Context, subject: String, body: String) {
    val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
        data = Uri.parse("mailto:")
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
    }
    try {
        context.startActivity(Intent.createChooser(emailIntent, "Email itinerary"))
    } catch (_: ActivityNotFoundException) {
        shareWithChooser(context, subject, body)
    }
}

private fun shareWithChooser(context: Context, subject: String, text: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(sendIntent, "Share itinerary"))
}

private fun writeExportToUri(
    context: Context,
    uri: Uri,
    content: String,
    onFeedback: (String) -> Unit,
    successMessage: String,
) {
    runCatching {
        context.contentResolver.openOutputStream(uri)?.use { stream ->
            stream.write(content.toByteArray(Charsets.UTF_8))
        } ?: error("Could not open destination file")
    }.onSuccess {
        onFeedback(successMessage)
    }.onFailure {
        onFeedback("Could not save exported file.")
    }
}
