package app.illuc.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.ui.maps.ExploreGapContent
import app.illuc.android.ui.maps.GAP_VISIT_STEP_MINUTES
import app.illuc.android.ui.maps.MAX_GAP_VISIT_MINUTES
import app.illuc.android.ui.maps.formatExploreDuration
import app.illuc.android.ui.maps.gapPreviewColor
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.TabularTimeStyle

@Composable
internal fun ExploreGapPreviewRow(preview: ExploreGapContent, onDurationChange: (Int) -> Unit) {
    val suggestion = preview.selected ?: return
    val colors = LocalIllucColors.current
    val accent = gapPreviewColor()
    val shape = RoundedCornerShape(14.dp)
    val duration = preview.duration
    val walking = preview.walking
    val start = preview.timing.visitStart
    val end = preview.timing.visitEnd
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (walking != null) GapWalkChip(walking.firstMinutes)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.size(30.dp).drawBehind {
                    drawCircle(accent, radius = (size.minDimension - 2.dp.toPx()) / 2f, style = Stroke(
                        width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())),
                    ))
                },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp), tint = accent) }
            Row(
                Modifier.weight(1f).background(accent.copy(alpha = 0.1f), shape).drawBehind {
                    val inset = 0.75.dp.toPx()
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - 2 * inset, size.height - 2 * inset),
                        cornerRadius = CornerRadius(14.dp.toPx()),
                        style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 3.dp.toPx()))),
                    )
                }.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    if (start != null && end != null) {
                        val endDate = if (end.date == start.date) "" else " (${end.date})"
                        Text("${start.time}–${end.time}$endDate", style = TabularTimeStyle, color = colors.secondaryText)
                    }
                    Text(
                        suggestion.location.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("Preview", style = MaterialTheme.typography.labelSmall, color = accent)
                }
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onDurationChange(duration - GAP_VISIT_STEP_MINUTES) }, enabled = duration > GAP_VISIT_STEP_MINUTES) {
                            Icon(Icons.Rounded.Remove, "Decrease visit by $GAP_VISIT_STEP_MINUTES minutes", Modifier.size(17.dp))
                        }
                        Text(formatExploreDuration(duration), style = MaterialTheme.typography.labelMedium)
                        IconButton(onClick = { onDurationChange(duration + GAP_VISIT_STEP_MINUTES) }, enabled = duration < MAX_GAP_VISIT_MINUTES) {
                            Icon(Icons.Rounded.Add, "Increase visit by $GAP_VISIT_STEP_MINUTES minutes", Modifier.size(17.dp))
                        }
                    }
                }
            }
        }
        if (walking != null) GapWalkChip(walking.secondMinutes)
    }
}

@Composable
private fun GapWalkChip(minutes: Int) {
    Row(
        Modifier.padding(start = 38.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(Icons.AutoMirrored.Rounded.DirectionsWalk, null, Modifier.size(15.dp))
        Text("${formatExploreDuration(minutes)} walk", style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun GapDayHeading(dayNumber: Int, date: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Day $dayNumber", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            app.illuc.android.util.DateTimeFormatting.formatDayHeader(date),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalIllucColors.current.secondaryText,
        )
    }
}
