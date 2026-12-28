package app.illuc.android.ui.maps

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.TripSummary
import app.illuc.android.ui.components.fadeBehindControls
import app.illuc.android.ui.components.rememberGlassSource
import app.illuc.android.ui.components.rememberMenuBackdrop
import app.illuc.android.ui.state.TripWorkspaceTab
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import com.kyant.backdrop.backdrops.layerBackdrop
import java.time.LocalDate

@Composable
internal fun TripPlanLoadingScreen(
    trip: TripSummary?,
    isOnline: Boolean,
    error: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    showBackButton: Boolean = true,
) {
    val colors = LocalIllucColors.current
    val backdrop = rememberGlassSource()
    val menuBackdrop = rememberMenuBackdrop()
    val loading = error == null && isOnline
    val dates = remember(trip?.startDate, trip?.endDate) {
        val start = trip?.startDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val end = trip?.endDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (start == null) {
            listOfNotNull(end?.toString())
        } else {
            List(5) { offset -> start.plusDays(offset.toLong()) }.takeWhile { it <= (end ?: start) }.map(LocalDate::toString)
        }
    }

    BackHandler(enabled = showBackButton, onBack = onBack)

    Box(Modifier.fillMaxSize().background(colors.canvas)) {
        Column(
            Modifier.fillMaxSize().fadeBehindControls(96.dp)
                .then(backdrop?.let { Modifier.layerBackdrop(it) } ?: Modifier)
                .background(colors.canvas)
                .navigationBarsPadding(),
        ) {
            TripWorkspaceHeader(
                tripTitle = trip?.title ?: "Trip",
                tripDates = DateTimeFormatting.formatCompactRange(trip?.startDate, trip?.endDate),
                memberNames = listOfNotNull(trip?.owner?.let { it.displayName.ifBlank { it.username } }),
                memberCount = trip?.memberCount ?: 1,
                canEdit = trip?.role?.canEdit == true,
                isOwner = trip?.role?.isOwner == true,
                isOnline = isOnline,
                isRefreshing = loading,
                offlineStatusLabel = null,
                showBackButton = showBackButton,
                backdrop = null,
                menuBackdrop = menuBackdrop,
                enabled = false,
                onBack = onBack,
                onOpenTripInfo = {},
                onEditTrip = {},
                onOpenMembers = {},
                onRefresh = {},
                onOpenOfflineMaps = {},
                onDeleteTrip = {},
            )
            TripTabs(TripWorkspaceTab.PLAN, onSelect = null)
            PlanDateStrip(dates, dates.firstOrNull(), rememberLazyListState(), onSelect = null)
            if (loading) {
                val fill = MaterialTheme.colorScheme.surfaceContainerHigh
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp)
                        .padding(bottom = 84.dp).clearAndSetSemantics { contentDescription = "Loading trip plan" },
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Spacer(Modifier.width(172.dp).height(18.dp).background(fill, CircleShape))
                    Spacer(Modifier.width(110.dp).height(11.dp).background(fill, CircleShape))
                    repeat(5) { index ->
                        Row(
                            Modifier.fillMaxWidth().height(62.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Spacer(Modifier.size(30.dp).background(fill, CircleShape))
                            Spacer(Modifier.padding(top = 5.dp).width(39.dp).height(12.dp).background(fill, CircleShape))
                            Column(
                                Modifier.weight(1f).padding(top = 5.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Spacer(Modifier.fillMaxWidth(if (index % 2 == 0) 0.62f else 0.46f).height(14.dp).background(fill, CircleShape))
                                Spacer(Modifier.fillMaxWidth(0.74f).height(10.dp).background(fill, CircleShape))
                            }
                        }
                    }
                }
            } else {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(error ?: "This trip has not been downloaded yet.", color = colors.secondaryText)
                    if (isOnline) TextButton(onClick = onRetry) { Text("Retry") }
                }
            }
        }
        if (loading) {
            Box(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                TripLens(
                    mapVisible = false, split = false, backdrop = backdrop, canEdit = trip?.role?.canEdit == true,
                    saved = false, search = false, enabled = false, onMapChange = {}, onAction = {},
                )
            }
        }
    }
}
