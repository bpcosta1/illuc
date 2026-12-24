package app.illuc.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.TabularTimeStyle
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.ResolvedTimeZoneOption
import app.illuc.android.util.TimeZoneCatalog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.launch

data class TimeZoneQuickPick(
    val label: String,
    val timeZoneId: String,
)

@Composable
fun TimeZonePickerField(
    label: String,
    timeZoneId: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search city or country",
    supportingText: String? = null,
    errorText: String? = null,
    referenceDate: LocalDate? = null,
    onClear: (() -> Unit)? = null,
) {
    val colors = LocalIllucColors.current
    val resolved = remember(timeZoneId, referenceDate) {
        TimeZoneCatalog.resolveOption(timeZoneId, referenceDate)
    }
    val hasValue = timeZoneId.isNotBlank()
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (errorText != null) colors.error else colors.secondaryText,
        )
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = if (errorText == null) null else BorderStroke(1.5.dp, destructiveColor),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics {
                    contentDescription = buildString {
                        append(label)
                        append(": ")
                        append(
                            resolved?.entry?.displayTitle
                                ?: timeZoneId.ifBlank { placeholder },
                        )
                    }
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = null,
                    tint = if (hasValue) colors.action else colors.secondaryText,
                    modifier = Modifier.size(20.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (resolved != null) {
                        Text(
                            text = resolved.entry.displayTitle,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = resolved.fieldSecondaryText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else if (hasValue) {
                        Text(
                            text = timeZoneId,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (errorText != null) colors.error else colors.primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (hasValue && onClear != null) {
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear $label",
                            tint = colors.secondaryText,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = colors.secondaryText,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        val helper = errorText ?: supportingText
        if (!helper.isNullOrBlank()) {
            Text(
                text = helper,
                style = MaterialTheme.typography.bodySmall,
                color = if (errorText != null) colors.error else colors.secondaryText,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeZonePickerSheet(
    title: String,
    currentTimeZone: String,
    referenceDate: LocalDate? = null,
    quickPicks: List<TimeZoneQuickPick> = emptyList(),
    onSelect: (String) -> Unit,
    onClear: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchFocusRequester = remember { FocusRequester() }
    var query by remember { mutableStateOf("") }

    val effectiveDate = remember(referenceDate) { referenceDate ?: LocalDate.now() }
    val currentResolved = remember(currentTimeZone, effectiveDate) {
        TimeZoneCatalog.resolveOption(currentTimeZone, effectiveDate)
    }

    val resolvedQuickPicks = remember(quickPicks, effectiveDate) {
        val seenIds = linkedSetOf<String>()
        quickPicks.mapNotNull { pick ->
            val option = TimeZoneCatalog.resolveOption(pick.timeZoneId, effectiveDate) ?: return@mapNotNull null
            if (!seenIds.add(option.entry.id)) return@mapNotNull null
            pick.label to option
        }
    }

    val results = remember(query, effectiveDate) {
        TimeZoneCatalog.search(
            query = query,
            referenceDate = effectiveDate,
            limit = if (query.isBlank()) 450 else 80,
        )
    }

    LaunchedEffect(Unit) {
        try {
            searchFocusRequester.requestFocus()
        } catch (_: Exception) {
            // Focus is best-effort if the sheet animates in.
        }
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
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.primaryText,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (referenceDate != null) {
                        val dateLabel = DateTimeFormatting.formatFullDate(referenceDate.toString())
                        if (dateLabel != null) {
                            Text(
                                text = "UTC offsets for $dateLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                        }
                    }
                }
                if (currentTimeZone.isNotBlank() && onClear != null) {
                    TextButton(
                        onClick = {
                            keyboardController?.hide()
                            onClear()
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Clear")
                    }
                }
                IconButton(
                    onClick = {
                        keyboardController?.hide()
                        onDismiss()
                    },
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close time zone picker",
                        tint = colors.primaryText,
                    )
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("City, country, or time zone (e.g. Warsaw, Poland)") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = { query = "" },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                            )
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { keyboardController?.hide() },
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(searchFocusRequester),
            )

            if (query.isBlank() && resolvedQuickPicks.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 4.dp),
                ) {
                    items(resolvedQuickPicks, key = { "${it.first}_${it.second.entry.id}" }) { (label, option) ->
                        val isSelected = currentResolved?.entry?.id == option.entry.id
                        Surface(
                            shape = CircleShape,
                            color = if (isSelected) colors.selected else colors.canvas,
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isSelected) colors.action else colors.divider,
                            ),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable {
                                    keyboardController?.hide()
                                    onSelect(option.entry.id)
                                },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = "$label: ${option.entry.city}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.primaryText,
                                )
                                Text(
                                    text = option.utcOffsetLabel,
                                    style = TabularTimeStyle.copy(fontWeight = FontWeight.Medium),
                                    color = colors.secondaryText,
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.divider)

            if (results.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp, horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "No matching time zones",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.primaryText,
                    )
                    Text(
                        text = "Try a city, country, abbreviation like CET, or offset like +2.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    if (query.isBlank() && currentResolved != null) {
                        item(key = "selected_header") {
                            Text(
                                text = "Current selection",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.secondaryText,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        }
                        item(key = "selected_${currentResolved.entry.id}") {
                            TimeZoneOptionRow(
                                option = currentResolved,
                                isSelected = true,
                                onClick = {
                                    keyboardController?.hide()
                                    onSelect(currentResolved.entry.id)
                                },
                            )
                        }
                        item(key = "browse_header") {
                            Text(
                                text = "Popular & all time zones",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.secondaryText,
                                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                            )
                        }
                    }

                    items(results, key = { it.entry.id }) { option ->
                        val isSelected = currentResolved?.entry?.id == option.entry.id
                        TimeZoneOptionRow(
                            option = option,
                            isSelected = isSelected,
                            onClick = {
                                keyboardController?.hide()
                                onSelect(option.entry.id)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeZoneOptionRow(
    option: ResolvedTimeZoneOption,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalIllucColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) colors.selected else Color.Transparent,
        border = if (isSelected) BorderStroke(1.dp, colors.action) else null,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = option.entry.displayTitle,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = colors.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = option.entry.displaySubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = option.utcOffsetLabel,
                    style = TabularTimeStyle,
                    color = if (isSelected) colors.action else colors.primaryText,
                )
                if (option.abbreviation != null) {
                    Text(
                        text = option.abbreviation,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.secondaryText,
                    )
                }
            }

            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Selected",
                    tint = colors.action,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
fun DatePickerField(
    label: String,
    isoDate: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Select date",
    errorText: String? = null,
    onClear: (() -> Unit)? = null,
) {
    val colors = LocalIllucColors.current
    val formatted = remember(isoDate) {
        DateTimeFormatting.formatFullDate(isoDate)
    }
    val hasValue = isoDate.isNotBlank()

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (errorText != null) colors.error else colors.secondaryText,
        )
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = if (errorText == null) null else BorderStroke(1.5.dp, destructiveColor),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics {
                    contentDescription = "$label: ${formatted ?: isoDate.ifBlank { placeholder }}"
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CalendarMonth,
                    contentDescription = null,
                    tint = if (hasValue) colors.action else colors.secondaryText,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = formatted ?: isoDate.ifBlank { placeholder },
                    style = if (hasValue) TabularTimeStyle.copy(fontWeight = FontWeight.Normal) else MaterialTheme.typography.bodyMedium,
                    color = when {
                        errorText != null -> colors.error
                        hasValue -> colors.primaryText
                        else -> colors.secondaryText
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (hasValue && onClear != null) {
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 44.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear $label",
                            tint = colors.secondaryText,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(6.dp))
                }
            }
        }
        if (!errorText.isNullOrBlank()) {
            Text(
                text = errorText,
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IllucDatePickerDialog(
    initialIsoDate: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    onClear: (() -> Unit)? = null,
) {
    val initialMillis = remember(initialIsoDate) {
        DateTimeFormatting.parseLocalDate(initialIsoDate)
            ?.atStartOfDay(ZoneOffset.UTC)
            ?.toInstant()
            ?.toEpochMilli()
    }
    val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)

    EditorSheet("Select date", "Set date", onDismiss, enabled = pickerState.selectedDateMillis != null,
        onSave = {
            pickerState.selectedDateMillis?.let {
                onSelect(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString())
            }
        }) {
        DatePicker(state = pickerState, title = null, headline = null, showModeToggle = false,
            colors = DatePickerDefaults.colors(containerColor = LocalIllucColors.current.surface))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val typing = pickerState.displayMode == DisplayMode.Input
            TextButton(onClick = { pickerState.displayMode = if (typing) DisplayMode.Picker else DisplayMode.Input }) {
                Icon(if (typing) Icons.Rounded.CalendarMonth else Icons.Rounded.Keyboard, null)
                Spacer(Modifier.width(6.dp))
                Text(if (typing) "Use calendar" else "Type date")
            }
            if (onClear != null && !initialIsoDate.isNullOrBlank()) {
                TextButton(onClick = onClear) { Text("Clear date") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IllucTimePickerDialog(
    title: String,
    initialTime24h: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    onClear: (() -> Unit)? = null,
) {
    val parsed = remember(initialTime24h) { DateTimeFormatting.parseLocalTime(initialTime24h) }
    val state = rememberTimePickerState(
        initialHour = parsed?.hour ?: 9,
        initialMinute = parsed?.minute ?: 0,
        is24Hour = true,
    )
    var useKeyboardInput by remember { mutableStateOf(false) }

    EditorSheet(title, "Set time", onDismiss, onSave = {
        onSelect(String.format(Locale.US, "%02d:%02d", state.hour, state.minute))
    }) {
        if (useKeyboardInput) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimeInput(state = state) }
        } else {
            val rowHeight = 52.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Spacer(Modifier.fillMaxWidth().height(rowHeight).background(
                    MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TimeWheel("Hour", 24, state.hour, rowHeight) { state.hour = it }
                    Text(":", style = MaterialTheme.typography.headlineLarge)
                    TimeWheel("Minute", 60, state.minute, rowHeight) { state.minute = it }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { useKeyboardInput = !useKeyboardInput }) {
                Icon(if (useKeyboardInput) Icons.Rounded.AccessTime else Icons.Rounded.Keyboard, null)
                Spacer(Modifier.width(6.dp))
                Text(if (useKeyboardInput) "Use wheels" else "Type time")
            }
            if (onClear != null && !initialTime24h.isNullOrBlank()) {
                TextButton(onClick = onClear) { Text("Clear time") }
            }
        }
    }
}

@Composable
private fun TimeWheel(label: String, count: Int, value: Int, rowHeight: androidx.compose.ui.unit.Dp, select: (Int) -> Unit) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = value)
    val scope = rememberCoroutineScope()
    val feedback = LocalHapticFeedback.current
    val heightPx = with(LocalDensity.current) { rowHeight.roundToPx() }
    val current by remember(list, heightPx) {
        derivedStateOf {
            val next = list.firstVisibleItemScrollOffset > heightPx / 2
            (list.firstVisibleItemIndex + if (next) 1 else 0).coerceIn(0, count - 1)
        }
    }
    LaunchedEffect(current) {
        if (current != value) {
            select(current)
            feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    LazyColumn(state = list, modifier = Modifier.width(104.dp).height(rowHeight * 3),
        contentPadding = PaddingValues(vertical = rowHeight),
        flingBehavior = rememberSnapFlingBehavior(list)) {
        items(count) { index ->
            val active = index == current
            Box(Modifier.fillMaxWidth().height(rowHeight)
                .clickable { scope.launch { list.animateScrollToItem(index) } }
                .semantics { selected = active; contentDescription = "$label $index" },
                contentAlignment = Alignment.Center) {
                Text(String.format(Locale.US, "%02d", index),
                    color = if (active) LocalIllucColors.current.primaryText else LocalIllucColors.current.secondaryText,
                    style = if (active) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleLarge)
            }
        }
    }
}
