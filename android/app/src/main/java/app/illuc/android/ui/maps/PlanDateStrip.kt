package app.illuc.android.ui.maps

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.util.DateTimeFormatting

@Composable
internal fun PlanDateStrip(
    dates: List<String>,
    selectedDate: String?,
    state: LazyListState,
    onSelect: ((String?) -> Unit)?,
) {
    if (dates.isEmpty()) return
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
    LaunchedEffect(dates, selectedDate) {
        val index = dates.indexOf(selectedDate)
        if (index >= 0 && state.layoutInfo.visibleItemsInfo.none { item ->
            item.index == index && item.offset >= state.layoutInfo.viewportStartOffset &&
                item.offset + item.size <= state.layoutInfo.viewportEndOffset
        }) {
            if (reducedMotion) state.scrollToItem(index) else state.animateScrollToItem(index)
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().background(colors.canvas).padding(horizontal = 16.dp, vertical = 10.dp)) {
        val fontScale = LocalDensity.current.fontScale
        val allWidth = if (fontScale < 1.25f) 60.dp else 94.dp
        val gap = 4.dp
        val tileWidth = ((maxWidth - allWidth - gap * 5) / 5).value.toInt().dp.coerceIn(
            minimumValue = if (fontScale < 1.25f) 48.dp else 64.dp,
            maximumValue = 66.dp,
        )
        val shape = RoundedCornerShape(14.dp)
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            val allSelected = selectedDate == null
            Column(
                Modifier.widthIn(min = allWidth).heightIn(min = 58.dp)
                    .clip(shape).background(if (allSelected) colors.action else colors.surface)
                    .border(1.dp, if (allSelected) colors.action else colors.divider, shape)
                    .selectable(allSelected, enabled = onSelect != null, role = Role.Tab) { onSelect?.invoke(null) }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                val ink = if (allSelected) colors.onAction else colors.primaryText
                Icon(Icons.Rounded.Layers, null, Modifier.size(17.dp), tint = ink)
                Text("All days", color = ink, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            }
            LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(gap)) {
                itemsIndexed(dates, key = { _, date -> date }) { index, date ->
                    val selected = selectedDate == date
                    val (weekday, number) = DateTimeFormatting.formatDayChipWeekdayAndNumber(date)
                    Column(
                        Modifier.width(tileWidth).heightIn(min = 58.dp)
                            .clip(shape)
                            .background(if (selected) colors.action else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .selectable(selected, enabled = onSelect != null, role = Role.Tab) { onSelect?.invoke(date) }
                            .semantics { contentDescription = DateTimeFormatting.formatDayHeader(date) }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            weekday, Modifier.clearAndSetSemantics {},
                            color = if (selected) colors.onAction else colors.secondaryText,
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Text(
                            number, Modifier.clearAndSetSemantics {},
                            color = if (selected) colors.onAction else colors.primaryText,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.size(14.dp, 3.dp).background(Color(dayColor(index)), CircleShape))
                    }
                }
            }
        }
    }
}
