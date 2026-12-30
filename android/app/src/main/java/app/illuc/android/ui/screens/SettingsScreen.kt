package app.illuc.android.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.TemperatureUnitPreference
import app.illuc.android.data.model.ThemePreference
import app.illuc.android.ui.components.ConfirmDestructiveDialog
import app.illuc.android.ui.components.GlassIcon
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.fadeBehindTopControls
import app.illuc.android.ui.components.rememberGlassSource
import app.illuc.android.ui.maps.OfflineTripStore
import app.illuc.android.ui.maps.StoredRegion
import app.illuc.android.ui.state.SettingsUiState
import app.illuc.android.ui.state.IllucUiState
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.util.DateTimeFormatting
import com.kyant.backdrop.backdrops.layerBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException
import java.text.NumberFormat

private enum class SettingsPage(val title: String) {
    Home("Settings"),
    Appearance("Appearance"),
    MapAppearance("Map appearance"),
    Travel("Travel estimates"),
    Account("Account"),
    Devices("Devices"),
    OfflineMaps("Offline maps"),
    Server("Server"),
}

@Composable
internal fun SettingsScreen(session: ActiveSession, state: IllucUiState, viewModel: IllucViewModel) {
    val context = LocalContext.current.applicationContext
    val offlineStore = remember(context) { OfflineTripStore(context) }
    val scope = rememberCoroutineScope()
    val colors = LocalIllucColors.current
    val pageStates = rememberSaveableStateHolder()
    var page by rememberSaveable { mutableStateOf(SettingsPage.Home) }
    var showSignOut by rememberSaveable { mutableStateOf(false) }
    var regions by remember(session.namespaceKey) { mutableStateOf<List<StoredRegion>?>(null) }
    var offlineError by remember(session.namespaceKey) { mutableStateOf<String?>(null) }
    var deletingRegion by remember(session.namespaceKey) { mutableStateOf(false) }
    suspend fun loadRegions() {
        offlineError = null
        try {
            regions = offlineStore.list(session.namespaceKey)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            offlineError = "Offline map storage could not be read."
        } catch (_: RuntimeException) {
            offlineError = "Offline map storage is unavailable."
        } catch (_: LinkageError) {
            offlineError = "This device does not support offline maps."
        }
    }

    LaunchedEffect(session.namespaceKey) { loadRegions() }
    val onBack = {
        if (page == SettingsPage.Home) viewModel.closeSettings() else page = SettingsPage.Home
    }
    BackHandler(onBack = onBack)

    val background = if (colors.isDark) colors.canvas else Color(0xFFF5F5F7)
    val mapStyleMode = state.mapsConfig?.style?.mode
    val mapAppearanceSummary = when (mapStyleMode) {
        "custom" -> "Server style"
        "disabled" -> "Maps off"
        else -> state.mapAppearance.base.name
    }
    val displayName = session.displayName.ifBlank { session.username }.ifBlank { "Account" }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val layoutDirection = LocalLayoutDirection.current
    val scrollBackdrop = rememberGlassSource()
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    var toolbarHeightPx by remember { mutableIntStateOf(0) }
    val toolbarHeight = if (toolbarHeightPx == 0) 56.dp else with(density) { toolbarHeightPx.toDp() }

    Box(
        Modifier.fillMaxSize().background(background)
            .padding(start = insets.calculateStartPadding(layoutDirection), end = insets.calculateEndPadding(layoutDirection)),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(Modifier.widthIn(max = 620.dp).fillMaxSize()) {
            AnimatedContent(
                targetState = page,
                modifier = Modifier
                    .fillMaxSize()
                    .fadeBehindTopControls(64.dp, color = background)
                    .then(scrollBackdrop?.let { Modifier.layerBackdrop(it) } ?: Modifier)
                    .background(background),
                transitionSpec = {
                    IllucMotion.pushTransition(
                        forward = targetState != SettingsPage.Home,
                        reducedMotion = reducedMotion,
                    )
                },
                label = "Settings page",
            ) { currentPage ->
                pageStates.SaveableStateProvider(currentPage.name) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp)
                            .padding(
                                top = insets.calculateTopPadding() + toolbarHeight + 10.dp,
                                bottom = insets.calculateBottomPadding() + 24.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        when (currentPage) {
                            SettingsPage.Home -> {
                                var query by rememberSaveable { mutableStateOf("") }
                                OutlinedTextField(
                                    value = query, onValueChange = { query = it }, singleLine = true,
                                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                                    placeholder = { Text("Search settings") },
                                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                                    trailingIcon = if (query.isBlank()) null else ({
                                        IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear search") }
                                    }),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        unfocusedContainerColor = if (colors.isDark) colors.surface else Color(0xFFE8E8EC),
                                        focusedContainerColor = colors.surface,
                                        unfocusedBorderColor = Color.Transparent,
                                    ),
                                )
                                AnimatedContent(
                                    targetState = query.isNotBlank(),
                                    transitionSpec = {
                                        IllucMotion.crossfadeTransition(reducedMotion, IllucMotion.FastDurationMs)
                                    },
                                    label = "Settings search",
                                ) { searching ->
                                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                        if (searching) {
                                            val matches = SettingsPage.entries.filter { option ->
                                                val keywords = when (option) {
                                                    SettingsPage.Appearance -> "App theme light dark system reduce transparency temperature units celsius fahrenheit auto weather"
                                                    SettingsPage.MapAppearance -> "Map style icons density labels categories"
                                                    SettingsPage.Account -> "Profile $displayName ${session.username}"
                                                    SettingsPage.Devices -> "Sessions"
                                                    SettingsPage.OfflineMaps -> "Downloads"
                                                    SettingsPage.Server -> "Instance"
                                                    SettingsPage.Travel -> "Automatic routing"
                                                    SettingsPage.Home -> ""
                                                }
                                                option != SettingsPage.Home && "${option.title} $keywords".contains(query.trim(), true)
                                            }
                                            val signOut = "Sign out".contains(query.trim(), true)
                                            if (matches.isEmpty() && !signOut) SettingsCaption("No matching settings")
                                            else SettingsGroup {
                                                matches.forEachIndexed { index, option ->
                                                    if (index > 0) SettingsDivider(0)
                                                    SettingsRow(option.title) { page = option }
                                                }
                                                if (signOut) SettingsRow("Sign out") { showSignOut = true }
                                            }
                                        } else {
                                            SettingsGroup {
                                                Row(
                                                    Modifier.fillMaxWidth().clickable { page = SettingsPage.Account }.padding(14.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                ) {
                                                    Box(Modifier.size(48.dp).clip(CircleShape).background(colors.action),
                                                        contentAlignment = Alignment.Center) {
                                                        Text(displayName.split(Regex("\\s+")).take(2).joinToString("") { it.take(1) }.uppercase(),
                                                            color = colors.onAction, style = MaterialTheme.typography.titleMedium)
                                                    }
                                                    Column(Modifier.weight(1f)) {
                                                        Text(displayName, color = colors.primaryText, style = MaterialTheme.typography.titleMedium)
                                                        if (session.username.isNotBlank()) SettingsCaption("@${session.username}")
                                                    }
                                                    SettingsChevron()
                                                }
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                AppearanceTile("Appearance", state.themePreference.label, { page = SettingsPage.Appearance }) {
                                                    ThemePreview(state.themePreference)
                                                }
                                                AppearanceTile("Map style", mapAppearanceSummary, { page = SettingsPage.MapAppearance }) {
                                                    if (mapStyleMode == "custom" || mapStyleMode == "disabled") {
                                                        Icon(Icons.Outlined.Map, null, Modifier.size(28.dp))
                                                    } else {
                                                        val base = state.mapAppearance.base
                                                        val image = remember(base) {
                                                            context.assets.open("${base.name.lowercase()}.webp").use {
                                                                BitmapFactory.decodeStream(it).asImageBitmap()
                                                            }
                                                        }
                                                        Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                                    }
                                                }
                                            }
                                            SettingsSection("Travel & maps") {
                                                SettingsRow("Travel estimates", if (state.autoRoutingEnabled) "Automatic" else "Off", Icons.Outlined.Schedule) {
                                                    page = SettingsPage.Travel
                                                }
                                                SettingsDivider()
                                                SettingsRow("Offline maps", regions?.size?.let { if (it == 1) "1 area" else "$it areas" }, Icons.Outlined.Download) {
                                                    page = SettingsPage.OfflineMaps
                                                }
                                            }
                                            SettingsSection("Account & server") {
                                                val sessions = state.settings
                                                val deviceCount = sessions.sessions.size.takeIf { sessions.sessionsError == null && !sessions.isLoadingSessions }
                                                val sessionCount = deviceCount?.let { if (it == 1) "1 session" else "$it sessions" }
                                                SettingsRow("Devices", sessionCount, Icons.Outlined.Devices) { page = SettingsPage.Devices }
                                                SettingsDivider()
                                                SettingsRow("Server", session.serverUrl.toUri().host, Icons.Outlined.Dns) { page = SettingsPage.Server }
                                            }
                                            SettingsGroup {
                                                Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) { showSignOut = true },
                                                    contentAlignment = Alignment.Center) {
                                                    Text("Sign out", color = colors.primaryText, fontWeight = FontWeight.SemiBold)
                                                }
                                            }

                                        }
                                    }
                                }
                            }
                            SettingsPage.Appearance -> {
                                SettingsSection("App theme") {
                                    if (LocalDensity.current.fontScale < 1.4f) {
                                        Row(
                                            Modifier.fillMaxWidth().selectableGroup().padding(10.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            ThemePreference.entries.forEach { option ->
                                                ThemeChoiceTile(option, state.themePreference == option) {
                                                    viewModel.setThemePreference(option)
                                                }
                                            }
                                        }
                                    } else {
                                        Column(Modifier.selectableGroup()) {
                                            ThemePreference.entries.forEachIndexed { index, option ->
                                                if (index > 0) SettingsDivider(16)
                                                SettingsChoice(option.label, option == state.themePreference, onClick = { viewModel.setThemePreference(option) })
                                            }
                                        }
                                    }
                                }
                                SettingsSection("Floating controls") {
                                    SettingsToggle("Reduce transparency", state.reduceTransparency, viewModel::setReduceTransparency)
                                }
                                SettingsCaption("Use solid backgrounds for the trip controls, map buttons and menus.")
                                SettingsSection("Temperature units") {
                                    if (LocalDensity.current.fontScale < 1.4f) {
                                        Row(
                                            Modifier.fillMaxWidth().selectableGroup().padding(10.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            TemperatureUnitPreference.entries.forEach { option ->
                                                TemperatureUnitChoiceTile(option, state.temperatureUnitPreference == option) {
                                                    viewModel.setTemperatureUnitPreference(option)
                                                }
                                            }
                                        }
                                    } else {
                                        Column(Modifier.selectableGroup()) {
                                            TemperatureUnitPreference.entries.forEachIndexed { index, option ->
                                                if (index > 0) SettingsDivider(16)
                                                SettingsChoice(option.label, option == state.temperatureUnitPreference, onClick = {
                                                    viewModel.setTemperatureUnitPreference(option)
                                                })
                                            }
                                        }
                                    }
                                }
                                SettingsCaption("Auto follows your device region (Celsius or Fahrenheit) for weather forecasts.")

                            }
                            SettingsPage.MapAppearance -> MapAppearanceSettings(
                                appearance = state.mapAppearance,
                                mapStyleMode = mapStyleMode,
                                onChange = viewModel::setMapAppearance,
                            )
                            SettingsPage.Travel -> {
                                SettingsGroup {
                                    SettingsToggle("Automatic travel estimates", state.autoRoutingEnabled, viewModel::setAutoRoutingEnabled)
                                }
                                SettingsCaption("Sends stop coordinates to your server’s routing provider for walking estimates and routes. Titles, notes and bookings are never sent.")
                            }
                            SettingsPage.Account -> SettingsGroup {
                                SettingsRow("Display name", displayName)
                                if (session.username.isNotBlank()) {
                                    SettingsDivider(16)
                                    SettingsRow("Username", "@${session.username}")
                                }
                                SettingsDivider(16)
                                SettingsRow("Role", session.userRole.label)
                            }
                            SettingsPage.Devices -> DevicesPage(state.settings, viewModel::refreshSessions, viewModel::revokeSession)
                            SettingsPage.Server -> SettingsGroup {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    SettingsCaption("Connected server")
                                    Text(session.serverUrl, color = colors.primaryText, style = MaterialTheme.typography.bodyLarge)
                                }
                                session.deviceName?.takeIf(String::isNotBlank)?.let { device ->
                                    SettingsDivider(16)
                                    SettingsRow("This device", device)
                                }
                            }
                            SettingsPage.OfflineMaps -> {
                                val tripTitles = state.trips.associate { it.id to it.title }
                                OfflineMapsPage(regions, offlineError, tripTitles, deletingRegion,
                                    onReload = { scope.launch { loadRegions() } },
                                    onDelete = { region ->
                                        deletingRegion = true
                                        scope.launch {
                                            try {
                                                offlineStore.delete(region.native)
                                                loadRegions()
                                            } catch (_: IOException) {
                                                offlineError = "The downloaded map could not be deleted."
                                            } finally {
                                                deletingRegion = false
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            Row(
                Modifier.align(Alignment.TopStart).fillMaxWidth()
                    .padding(top = insets.calculateTopPadding())
                    .onSizeChanged { toolbarHeightPx = it.height }
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassIcon(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    label = "Back",
                    backdrop = scrollBackdrop,
                    onClick = onBack,
                )
                Text(
                    page.title,
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineLarge,
                    color = colors.primaryText,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (showSignOut) {
        ConfirmDestructiveDialog(
            title = "Sign out and clear cache?",
            body = "Signing out removes saved trips, booking references and offline maps from this device. When online, it also revokes this device’s session.",
            confirmLabel = "Sign out",
            onConfirm = {
                showSignOut = false
                viewModel.signOut()
            },
            onDismiss = { showSignOut = false },
        )
    }
}

@Composable
private fun DevicesPage(state: SettingsUiState, onRefresh: () -> Unit, onRevoke: (String) -> Unit) {
    var revokeId by rememberSaveable { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Active sessions", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onRefresh, enabled = !state.isLoadingSessions) { Text("Refresh") }
    }
    state.sessionsError?.let { SettingsCaption(it) }
    if (state.isLoadingSessions && state.sessions.isEmpty()) SettingsCaption("Loading active sessions…")
    if (!state.isLoadingSessions && state.sessions.isEmpty() && state.sessionsError == null) {
        SettingsCaption("No active sessions to show.")
    }
    if (state.sessions.isNotEmpty()) SettingsGroup {
        state.sessions.forEachIndexed { index, device ->
            if (index > 0) SettingsDivider(16)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(device.deviceName?.takeIf(String::isNotBlank) ?: "Unnamed device",
                        color = LocalIllucColors.current.primaryText, style = MaterialTheme.typography.bodyLarge)
                    val day = device.expiresAt.take(10)
                    val expiry = DateTimeFormatting.formatFullDate(day) ?: day
                    SettingsCaption(if (device.current) "This device · Expires $expiry" else "Expires $expiry")
                }
                if (!device.current) TextButton(onClick = { revokeId = device.sessionId }, enabled = state.revokingSessionId == null) {
                    Text(if (state.revokingSessionId == device.sessionId) "Revoking…" else "Revoke")
                }
            }
        }
    }
    revokeId?.let { id ->
        ConfirmDestructiveDialog(
            title = "Revoke this session?",
            body = "This device will need to sign in again.",
            confirmLabel = "Revoke",
            onConfirm = {
                revokeId = null
                onRevoke(id)
            },
            onDismiss = { revokeId = null },
        )
    }
}

@Composable
private fun OfflineMapsPage(
    regions: List<StoredRegion>?,
    error: String?,
    tripTitles: Map<String, String>,
    deleting: Boolean,
    onReload: () -> Unit,
    onDelete: (StoredRegion) -> Unit,
) {
    var delete by remember { mutableStateOf<StoredRegion?>(null) }
    SettingsCaption("To download an area, open a trip map and choose Offline maps in Map tools.")
    if (error != null) {
        SettingsCaption(error)
        TextButton(onClick = onReload) { Text("Retry") }
    } else if (regions == null) {
        SettingsCaption("Loading offline maps…")
    } else if (regions.isEmpty()) {
        SettingsCaption("No areas downloaded.")
    }
    if (!regions.isNullOrEmpty()) SettingsGroup {
        val format = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 } }
        regions.forEachIndexed { index, region ->
            if (index > 0) SettingsDivider(16)
            val tripTitle = tripTitles[region.tripId] ?: "Downloaded trip map"
            val areaSuffix = region.record.areaLabel?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "$tripTitle$areaSuffix",
                        color = LocalIllucColors.current.primaryText,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    SettingsCaption("${format.format(region.bytes / 1_000_000.0)} MB")
                }
                TextButton(onClick = { delete = region }, enabled = !deleting) { Text("Delete") }
            }
        }
    }
    delete?.let { region ->
        ConfirmDestructiveDialog(
            title = "Delete downloaded map?",
            body = "This removes the downloaded map area from this device. Your trip itinerary, saved places, and bookings will stay.",
            confirmLabel = "Delete map",
            onConfirm = {
                delete = null
                onDelete(region)
            },
            onDismiss = { delete = null },
        )
    }
}

@Composable
internal fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(LocalIllucColors.current.surface),
        content = content)
}

@Composable
internal fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.padding(start = 10.dp).semantics { heading() },
            color = LocalIllucColors.current.primaryText, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold)
        SettingsGroup(content)
    }
}

@Composable
internal fun SettingsRow(label: String, value: String? = null, icon: ImageVector? = null, onClick: (() -> Unit)? = null) {
    val colors = LocalIllucColors.current
    SettingsRowContent(
        label, icon,
        modifier = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick),
    ) {
        if (value != null || onClick != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (value != null) Text(
                    value,
                    Modifier.widthIn(max = 180.dp),
                    color = colors.secondaryText,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                )
                if (onClick != null) SettingsChevron()
            }
        }
    }
}

@Composable
internal fun SettingsChoice(label: String, selected: Boolean, onClick: () -> Unit, leading: (@Composable () -> Unit)? = null) {
    SettingsRowContent(label, modifier = Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick), leading = leading) {
        if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = LocalIllucColors.current.primaryText)
    }
}

@Composable
internal fun SettingsToggle(label: String, enabled: Boolean, onChange: (Boolean) -> Unit, icon: ImageVector? = null) {
    SettingsRowContent(label, icon, Modifier.toggleable(enabled, role = Role.Switch, onValueChange = onChange)) {
        Switch(checked = enabled, onCheckedChange = null)
    }
}

@Composable
private fun SettingsRowContent(
    label: String,
    icon: ImageVector? = null,
    modifier: Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit,
) {
    val colors = LocalIllucColors.current
    Row(Modifier.fillMaxWidth().then(modifier).heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, Modifier.size(21.dp), tint = colors.primaryText)
        leading?.invoke()
        Text(label, Modifier.weight(1f), color = colors.primaryText, style = MaterialTheme.typography.bodyLarge)
        trailing()
    }
}

@Composable
internal fun SettingsDivider(inset: Int = 45) {
    HorizontalDivider(Modifier.padding(start = inset.dp), color = LocalIllucColors.current.divider)
}

@Composable
internal fun SettingsCaption(text: String) {
    Text(text, color = LocalIllucColors.current.secondaryText, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun SettingsChevron() {
    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = LocalIllucColors.current.secondaryText)
}


@Composable
private fun RowScope.AppearanceTile(label: String, value: String, onClick: () -> Unit, preview: @Composable () -> Unit) {
    val colors = LocalIllucColors.current
    Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(colors.surface)
        .clickable(role = Role.Button, onClick = onClick).padding(11.dp)) {
        Box(Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center) { preview() }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                SettingsCaption(value)
            }
            SettingsChevron()
        }
    }
}

@Composable
private fun ThemePreview(preference: ThemePreference) {
    val light = Color(0xFFEDEDEF)
    val dark = Color(0xFF282829)
    val preview = when (preference) {
        ThemePreference.SYSTEM -> Modifier.background(
            Brush.linearGradient(0f to light, 0.49f to light, 0.50f to dark, 1f to dark),
        )
        ThemePreference.LIGHT -> Modifier.background(light)
        ThemePreference.DARK -> Modifier.background(dark)
    }
    val lines = if (preference == ThemePreference.DARK) Color.White else dark
    Column(
        Modifier.fillMaxSize().then(preview).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically),
    ) {
        Spacer(Modifier.fillMaxWidth(0.28f).height(7.dp).background(lines, CircleShape))
        val detail = if (preference == ThemePreference.SYSTEM) {
            Modifier.background(Brush.horizontalGradient(listOf(dark, dark, Color.White)), CircleShape)
        } else {
            Modifier.background(lines.copy(alpha = 0.6f), CircleShape)
        }
        Spacer(Modifier.fillMaxWidth(0.78f).height(5.dp).then(detail))
        Spacer(Modifier.fillMaxWidth(0.62f).height(5.dp).then(detail))
    }
}

@Composable
private fun RowScope.ThemeChoiceTile(preference: ThemePreference, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalIllucColors.current
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.weight(1f).clip(shape).border(1.dp, if (selected) colors.primaryText else colors.divider, shape)
            .background(if (selected) colors.selected else colors.surface)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(86.dp).clip(RoundedCornerShape(8.dp))) {
            ThemePreview(preference)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            val icon = when (preference) {
                ThemePreference.SYSTEM -> Icons.Outlined.Brightness6
                ThemePreference.LIGHT -> Icons.Outlined.LightMode
                ThemePreference.DARK -> Icons.Outlined.DarkMode
            }
            Icon(icon, null, Modifier.size(13.dp), tint = colors.primaryText)
            Text(preference.label, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                color = colors.primaryText, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
            if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(13.dp), tint = colors.primaryText)
        }
    }
}

@Composable
private fun RowScope.TemperatureUnitChoiceTile(
    preference: TemperatureUnitPreference,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val shape = RoundedCornerShape(14.dp)
    val unitSymbol = when (preference) {
        TemperatureUnitPreference.AUTO -> "°C / °F"
        TemperatureUnitPreference.CELSIUS -> "°C"
        TemperatureUnitPreference.FAHRENHEIT -> "°F"
    }
    Column(
        Modifier.weight(1f).heightIn(min = 52.dp).clip(shape)
            .border(1.dp, if (selected) colors.primaryText else colors.divider, shape)
            .background(if (selected) colors.selected else colors.surface)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = unitSymbol,
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            color = colors.primaryText,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = preference.label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.primaryText,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(13.dp), tint = colors.primaryText)
        }
    }
}
