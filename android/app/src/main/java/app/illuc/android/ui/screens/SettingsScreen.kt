package app.illuc.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
import app.illuc.android.data.model.ThemePreference
import app.illuc.android.ui.components.ConfirmDestructiveDialog
import app.illuc.android.ui.components.IllucBrandMark
import app.illuc.android.ui.maps.OfflineTripStore
import app.illuc.android.ui.maps.StoredRegion
import app.illuc.android.ui.state.SettingsUiState
import app.illuc.android.ui.state.IllucUiState
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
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

    val background = if (colors.isDark) colors.canvas else Color(0xFFF2F2F6)
    val mapStyleMode = state.mapsConfig?.style?.mode
    val mapAppearanceSummary = when (mapStyleMode) {
        "custom" -> "Server style"
        "disabled" -> "Maps off"
        else -> state.mapAppearance.base.name
    }
    val displayName = session.displayName.ifBlank { session.username }.ifBlank { "Account" }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val layoutDirection = LocalLayoutDirection.current

    Box(
        Modifier.fillMaxSize().background(background)
            .padding(start = insets.calculateStartPadding(layoutDirection), end = insets.calculateEndPadding(layoutDirection)),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 620.dp).fillMaxSize()) {
            Box(Modifier.fillMaxWidth().padding(top = insets.calculateTopPadding()).padding(start = 16.dp, top = 4.dp, bottom = 4.dp)) {
                FilledIconButton(
                    onClick = onBack,
                    modifier = Modifier.size(48.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = colors.surface,
                        contentColor = colors.primaryText,
                    ),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", Modifier.size(20.dp))
                }
            }

            pageStates.SaveableStateProvider(page.name) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
                        .padding(top = 5.dp, bottom = insets.calculateBottomPadding() + 24.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Text(page.title, Modifier.semantics { heading() }, color = colors.primaryText,
                        style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    when (page) {
                        SettingsPage.Home -> {
                            SettingsGroup {
                                Row(
                                    Modifier.fillMaxWidth().clickable { page = SettingsPage.Account }.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(Modifier.size(44.dp).clip(CircleShape).background(colors.selected),
                                        contentAlignment = Alignment.Center) {
                                        Text(displayName.split(Regex("\\s+")).take(2).joinToString("") { it.take(1) }.uppercase(),
                                            color = colors.primaryText, style = MaterialTheme.typography.titleMedium)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(displayName, color = colors.primaryText, style = MaterialTheme.typography.titleMedium)
                                        if (session.username.isNotBlank()) SettingsCaption("@${session.username}")
                                    }
                                    SettingsChevron()
                                }
                            }
                            SettingsSection("Preferences") {
                                SettingsRow("Appearance", state.themePreference.label, Icons.Outlined.DarkMode) { page = SettingsPage.Appearance }
                                SettingsDivider()
                                SettingsRow("Map appearance", mapAppearanceSummary,
                                    Icons.Outlined.Map) { page = SettingsPage.MapAppearance }
                                SettingsDivider()
                                SettingsRow("Travel estimates", if (state.autoRoutingEnabled) "On" else "Off", Icons.Outlined.Schedule) {
                                    page = SettingsPage.Travel
                                }
                            }
                            SettingsSection("Account") {
                                val sessions = state.settings
                                val deviceCount = sessions.sessions.size.takeIf { sessions.sessionsError == null && !sessions.isLoadingSessions }
                                SettingsRow("Devices", deviceCount?.toString(), Icons.Outlined.Devices) { page = SettingsPage.Devices }
                                SettingsDivider()
                                SettingsRow("Offline maps", regions?.size?.let { if (it == 1) "1 area" else "$it areas" }, Icons.Outlined.Download) {
                                    page = SettingsPage.OfflineMaps
                                }
                                SettingsDivider()
                                SettingsRow("Server", session.serverUrl.toUri().host, Icons.Outlined.Dns) { page = SettingsPage.Server }
                            }
                            SettingsGroup {
                                Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) { showSignOut = true },
                                    contentAlignment = Alignment.Center) {
                                    Text("Sign out", color = colors.primaryText, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                                IllucBrandMark(iconSize = 17.dp, textColor = colors.secondaryText)
                            }
                        }
                        SettingsPage.Appearance -> {
                            SettingsSection("App theme") {
                                Column(Modifier.selectableGroup()) {
                                    ThemePreference.entries.forEachIndexed { index, option ->
                                        if (index > 0) SettingsDivider(16)
                                        SettingsChoice(option.label, option == state.themePreference, onClick = { viewModel.setThemePreference(option) })
                                    }
                                }
                            }
                            SettingsGroup {
                                SettingsToggle("Reduce transparency", state.reduceTransparency, viewModel::setReduceTransparency)
                            }
                            SettingsCaption("Use solid controls over artwork and maps.")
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
    SettingsCaption("To download an area, open a trip and choose Offline map tiles from its map tools.")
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
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tripTitles[region.tripId] ?: "Downloaded trip map",
                        color = LocalIllucColors.current.primaryText, style = MaterialTheme.typography.bodyLarge)
                    SettingsCaption("${format.format(region.bytes / 1_000_000.0)} MB")
                }
                TextButton(onClick = { delete = region }, enabled = !deleting) { Text("Delete") }
            }
        }
    }
    delete?.let { region ->
        ConfirmDestructiveDialog(
            title = "Delete downloaded map?",
            body = "This removes the downloaded map area from this device.",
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
