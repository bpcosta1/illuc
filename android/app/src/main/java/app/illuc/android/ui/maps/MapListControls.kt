package app.illuc.android.ui.maps

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.util.DateTimeFormatting
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun DayPicker(days: List<String>, day: String?, includeAll: Boolean, onSelect: (String?) -> Unit) {
    if (days.isEmpty()) return
    val choices = if (includeAll) listOf(null) + days else days
    val state = rememberLazyListState()
    LaunchedEffect(day, choices) {
        val index = choices.indexOf(day)
        if (index >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == index }) state.scrollToItem(index)
    }
    val colors = LocalIllucColors.current
    val month = day ?: days.first()
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            LocalDate.parse(month).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(if (days.size == 1) "1 day" else "${days.size} days", color = colors.secondaryText)
    }
    LazyRow(
        state = state,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentPadding = PaddingValues(3.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        itemsIndexed(choices) { _, date ->
            val active = day == date
            val shape = RoundedCornerShape(19.dp)
            val reducedMotion = LocalReducedMotion.current
            val chipBg by animateColorAsState(
                targetValue = if (active) colors.action else Color.Transparent,
                animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
                label = "Dialog day picker bg",
            )
            val chipInk by animateColorAsState(
                targetValue = if (active) colors.onAction else colors.primaryText,
                animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
                label = "Dialog day picker ink",
            )
            Surface(
                onClick = { onSelect(date) },
                modifier = Modifier.semantics { selected = active },
                shape = shape,
                color = chipBg,
                contentColor = chipInk,
            ) {
                Column(
                    Modifier
                        .defaultMinSize(minWidth = 56.dp, minHeight = 58.dp)
                        .padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val (weekday, label) = date?.let { DateTimeFormatting.formatDayChipParts(it) } ?: ("All" to "days")
                    Text(weekday, style = MaterialTheme.typography.bodySmall)
                    Text(
                        if (date != null && date.take(7) == month.take(7)) date.takeLast(2).toInt().toString() else label,
                        style = if (date == null || date.take(7) != month.take(7)) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MapListRow(title: String, subtitle: String, onSelect: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(onClick = onSelect, modifier = Modifier.weight(1f), color = Color.Transparent) {
            Column(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 7.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall)
            }
        }
        trailing()
    }
}
