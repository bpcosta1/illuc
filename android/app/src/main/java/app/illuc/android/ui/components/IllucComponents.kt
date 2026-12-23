package app.illuc.android.ui.components

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bed
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DirectionsTransit
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.illuc.android.R
import app.illuc.android.data.model.StopCategory
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReduceTransparency
import app.illuc.android.util.DateTimeFormatting

@Composable
fun IllucBrandMark(
    modifier: Modifier = Modifier,
    iconSize: Dp = 36.dp,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_illuc_logo),
            contentDescription = stringResource(id = R.string.logo_desc),
            modifier = Modifier.size(iconSize),
        )
        Text(
            text = "Illuc",
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.6).sp,
            ),
            color = textColor,
        )
    }
}

/**
 * Floating glass container reserved for controls over travel imagery.
 * Uses 85% opaque surface + fine edge highlight + 16dp blur backing on API 31+,
 * and automatically falls back to a clean solid surface on older devices or when
 * reduced transparency is enabled.
 */
@Composable
fun GlassControlSurface(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LocalIllucColors.current
    val reduceTransparency = LocalReduceTransparency.current
    val useGlass = !reduceTransparency && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val bgColor = if (useGlass) colors.glassSurface else colors.surface
    val borderColor = if (useGlass) colors.glassBorder else colors.divider

    val clickableMod = if (onClick != null) {
        Modifier.clickable(onClick = onClick)
    } else {
        Modifier
    }

    Surface(
        modifier = modifier
            .clip(shape)
            .then(clickableMod),
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = if (useGlass) 2.dp else 3.dp,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.defaultMinSize(minHeight = 40.dp),
        ) {
            if (useGlass) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(bgColor)
                        .blur(16.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(bgColor),
                )
            }
            Box(
                modifier = Modifier.padding(contentPadding),
                contentAlignment = Alignment.Center,
                content = content,
            )
        }
    }
}

@Composable
fun CoastalHeroBanner(
    height: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(0.dp),
    overlayContent: @Composable BoxScope.() -> Unit = {},
) {
    val colors = LocalIllucColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape),
    ) {
        Image(
            painter = painterResource(id = R.drawable.illuc_coast),
            contentDescription = stringResource(id = R.string.coast_illustration_desc),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Soft edge gradient so floating controls and transitions onto canvas stay legible
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Black.copy(alpha = if (colors.isDark) 0.28f else 0.10f),
                            0.62f to Color.Transparent,
                            1.0f to colors.canvas.copy(alpha = if (colors.isDark) 0.88f else 0.70f),
                        ),
                    ),
                ),
        )
        overlayContent()
    }
}

@Composable
fun OfflineAndSyncStrip(
    isOnline: Boolean,
    lastRefreshedLabel: String,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    errorText: String? = null,
) {
    val colors = LocalIllucColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, if (!isOnline) colors.sunsetAccent else colors.divider),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    if (!isOnline) {
                        Icon(
                            imageVector = Icons.Rounded.CloudOff,
                            contentDescription = "Offline",
                            tint = colors.sunsetAccent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column {
                        if (!isOnline) {
                            Text(
                                text = "Offline - showing saved copy",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.primaryText,
                            )
                        }
                        Text(
                            text = lastRefreshedLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(
                    onClick = onRefresh,
                    enabled = !isRefreshing,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.action,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Syncing")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Refresh")
                    }
                }
            }
            if (!errorText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            }
        }
    }
}

@Composable
fun ConflictDraftBanner(
    message: String,
    expectedRevision: Long?,
    currentRevision: Long?,
    isReloading: Boolean,
    onReloadKeepDraft: () -> Unit,
    onReloadDiscardDraft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.errorContainer,
        border = BorderStroke(1.dp, colors.error.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SyncProblem,
                    contentDescription = "Update conflict",
                    tint = colors.error,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Trip updated on another device",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.error,
                )
            }
            Text(
                text = buildString {
                    append(message)
                    if (expectedRevision != null && currentRevision != null) {
                        append(" (Your draft is based on rev $expectedRevision; server is at rev $currentRevision.)")
                    }
                    append(" Your unsaved changes are preserved below.")
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.primaryText,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = onReloadKeepDraft,
                    enabled = !isReloading,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Reload & keep draft", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onReloadDiscardDraft,
                    enabled = !isReloading,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Use server copy", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

fun stopCategoryIcon(category: StopCategory): ImageVector = when (category) {
    StopCategory.ACTIVITY -> Icons.Rounded.Explore
    StopCategory.FLIGHT -> Icons.Rounded.Flight
    StopCategory.TRANSIT -> Icons.Rounded.DirectionsTransit
    StopCategory.LODGING -> Icons.Rounded.Bed
    StopCategory.FOOD -> Icons.Rounded.Restaurant
    StopCategory.OTHER -> Icons.Rounded.Place
}

@Composable
fun ConfirmDestructiveDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
        },
        text = {
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryText,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.error,
                    contentColor = if (colors.isDark) colors.canvas else Color.White,
                ),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        containerColor = colors.surface,
        shape = RoundedCornerShape(24.dp),
    )
}

@Composable
fun TimeZonePickerDialog(
    currentTimeZone: String,
    onSelect: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    var query by remember { mutableStateOf("") }
    val filtered = remember(query) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            DateTimeFormatting.allAvailableTimeZones.take(80)
        } else {
            DateTimeFormatting.allAvailableTimeZones.filter {
                it.contains(trimmed, ignoreCase = true)
            }.take(80)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = "Select IANA time zone",
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search e.g. Europe/Lisbon, Asia/Tokyo") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(filtered, key = { it }) { zone ->
                        val isSelected = zone.equals(currentTimeZone.trim(), ignoreCase = true)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) colors.selected else Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(zone) },
                        ) {
                            Text(
                                text = zone,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.primaryText,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (currentTimeZone.isNotBlank()) {
                TextButton(onClick = onClear) {
                    Text("Clear")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}
