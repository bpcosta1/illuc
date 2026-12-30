package app.illuc.android.ui.maps

import app.illuc.android.BuildConfig
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.util.DateTimeFormatting
import java.time.Instant

internal data class OfflineRegionRecord(
    val id: String,
    val tripId: String,
    val styleUrl: String,
    val bounds: MapBounds?,
    val bytes: Long,
    val scope: OfflineAreaScope = OfflineAreaScope.DESTINATION,
    val areaLabel: String? = null,
    val isLegacy: Boolean = false,
)

internal enum class ReadinessLevel {
    READY,
    PARTIAL,
    IN_PROGRESS,
    ATTENTION,
    UNAVAILABLE,
}

internal data class ItineraryReadiness(
    val level: ReadinessLevel,
    val isSynced: Boolean,
    val dayCount: Int,
    val stopCount: Int,
    val savedPlaceCount: Int,
    val lastRefreshedAt: Instant?,
    val lastError: String?,
    val headline: String,
    val detail: String,
)

internal data class PassFilesReadiness(
    val level: ReadinessLevel,
    val filePassCount: Int,
    val downloadedCount: Int,
    val downloadingCount: Int,
    val pendingCount: Int,
    val failedCount: Int,
    val issuerLinkCount: Int,
    val mineFilePassCount: Int,
    val mineDownloadedCount: Int,
    val refreshError: String?,
    val downloadedBytes: Long,
    val headline: String,
    val detail: String,
) {
    val hasPendingOrFailed: Boolean
        get() = pendingCount > 0 || failedCount > 0 || refreshError != null
}

internal data class MapCoverageReadiness(
    val level: ReadinessLevel,
    val styleAvailability: OfflineStyleAvailability,
    val compatibleRegions: List<OfflineRegionRecord>,
    val incompatibleRegions: List<OfflineRegionRecord>,
    val coveredLocalStops: List<OfflinePin>,
    val uncoveredLocalStops: List<OfflinePin>,
    val excludedTransportPins: List<OfflinePin>,
    val coveredSavedPlaces: List<OfflinePin>,
    val uncoveredSavedPlaces: List<OfflinePin>,
    val totalTripMapBytes: Long,
    val headline: String,
    val detail: String,
)

internal enum class ViewportCoverageStatus {
    NO_PACKS,
    INSIDE,
    PARTIAL,
    OUTSIDE,
}

internal data class TripOfflineReadiness(
    val itinerary: ItineraryReadiness,
    val passes: PassFilesReadiness,
    val mapCoverage: MapCoverageReadiness,
    val lastSuccessfulRefreshAt: Instant?,
    val headerStatusLabel: String?,
    val connectivityNotes: List<String>,
    val reclaimableMapBytes: Long,
    val reclaimablePassBytes: Long,
) {
    val hasReclaimableDownloads: Boolean
        get() = mapCoverage.compatibleRegions.isNotEmpty() ||
            mapCoverage.incompatibleRegions.isNotEmpty() ||
            passes.downloadedCount > 0
}

internal fun computeTripOfflineReadiness(
    snapshot: TripSnapshot,
    tickets: List<TicketWithOfflineState>,
    storedRegions: List<OfflineRegionRecord>,
    config: MapsConfig?,
    styleUrl: String?,
    isOnline: Boolean,
    isRefreshingTrip: Boolean = false,
    tripRefreshError: String? = null,
    isLoadingTickets: Boolean = false,
    ticketsError: String? = null,
    currentUserId: String = "",
    customAllowedUrl: String = BuildConfig.OFFLINE_STYLE_URL,
): TripOfflineReadiness {
    val itinerary = buildItineraryReadiness(snapshot, isRefreshingTrip, tripRefreshError)
    val passes = buildPassFilesReadiness(tickets, isLoadingTickets, ticketsError, currentUserId)
    val mapCoverage = buildMapCoverageReadiness(
        snapshot = snapshot,
        storedRegions = storedRegions,
        config = config,
        styleUrl = styleUrl,
        isOnline = isOnline,
        customAllowedUrl = customAllowedUrl,
    )

    val headerStatusLabel = computeHeaderStatusLabel(itinerary, passes, mapCoverage)

    val connectivityNotes = buildList {
        if (passes.issuerLinkCount > 0) {
            val noun = if (passes.issuerLinkCount == 1) "external issuer link" else "external issuer links"
            add("${passes.issuerLinkCount} $noun may require a connection or the issuer's app.")
        } else {
            add("External issuer links require a connection or the issuer's app.")
        }
        add("New place searches, uncached routes and trip edits require a connection.")
        if (config?.capabilities?.weather == true) {
            add("Weather forecasts refresh while online and stay cached for up to 72 hours offline.")
        }
    }

    return TripOfflineReadiness(
        itinerary = itinerary,
        passes = passes,
        mapCoverage = mapCoverage,
        lastSuccessfulRefreshAt = snapshot.lastRefreshedAt,
        headerStatusLabel = headerStatusLabel,
        connectivityNotes = connectivityNotes,
        reclaimableMapBytes = mapCoverage.totalTripMapBytes,
        reclaimablePassBytes = passes.downloadedBytes,
    )
}

private fun buildItineraryReadiness(
    snapshot: TripSnapshot,
    isRefreshing: Boolean,
    refreshError: String?,
): ItineraryReadiness {
    val days = DateTimeFormatting.buildDisplayDays(snapshot)
    val dayCount = days.size
    val stopCount = snapshot.allStops.size
    val savedCount = snapshot.savedPlaces.size
    val isSynced = snapshot.lastRefreshedAt != null

    val level = when {
        isRefreshing -> ReadinessLevel.IN_PROGRESS
        !isSynced -> ReadinessLevel.ATTENTION
        refreshError != null -> ReadinessLevel.ATTENTION
        else -> ReadinessLevel.READY
    }

    val counts = buildList {
        if (dayCount > 0) add(if (dayCount == 1) "1 day" else "$dayCount days")
        add(if (stopCount == 1) "1 stop" else "$stopCount stops")
        if (savedCount > 0) add(if (savedCount == 1) "1 saved place" else "$savedCount saved places")
    }.joinToString(" · ")

    val headline = when {
        !isSynced -> "Not synced yet"
        refreshError != null -> "Saved copy kept (refresh failed)"
        dayCount > 1 -> "All $dayCount days saved"
        else -> "Itinerary saved"
    }
    val detail = when {
        !isSynced -> "Connect and refresh to cache this itinerary on this device."
        refreshError != null -> "$counts · $refreshError"
        else -> counts
    }

    return ItineraryReadiness(
        level = level,
        isSynced = isSynced,
        dayCount = dayCount,
        stopCount = stopCount,
        savedPlaceCount = savedCount,
        lastRefreshedAt = snapshot.lastRefreshedAt,
        lastError = refreshError,
        headline = headline,
        detail = detail,
    )
}

private fun buildPassFilesReadiness(
    tickets: List<TicketWithOfflineState>,
    isLoadingTickets: Boolean,
    ticketsError: String?,
    currentUserId: String,
): PassFilesReadiness {
    val filePasses = tickets.filter { it.ticket.hasFile }
    val issuerLinks = tickets.filter { it.ticket.isIssuerOnly }
    val downloaded = filePasses.filter { it.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE }
    val downloading = filePasses.filter { it.offlineStatus == TicketOfflineStatus.DOWNLOADING }
    val pending = filePasses.filter {
        it.offlineStatus == TicketOfflineStatus.NOT_DOWNLOADED || it.offlineStatus == TicketOfflineStatus.OUTDATED
    }
    val failed = filePasses.filter { it.offlineStatus == TicketOfflineStatus.ERROR }

    val mineFilePasses = if (currentUserId.isNotBlank()) {
        filePasses.filter { currentUserId in it.ticket.holderIds }
    } else {
        emptyList()
    }
    val mineDownloaded = mineFilePasses.count { it.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE }
    val downloadedBytes = downloaded.sumOf { it.ticket.sizeBytes ?: 0L }

    val level = when {
        isLoadingTickets || downloading.isNotEmpty() -> ReadinessLevel.IN_PROGRESS
        ticketsError != null || failed.isNotEmpty() -> ReadinessLevel.ATTENTION
        filePasses.isEmpty() && issuerLinks.isEmpty() -> ReadinessLevel.READY
        filePasses.isEmpty() && issuerLinks.isNotEmpty() -> ReadinessLevel.UNAVAILABLE
        downloaded.size == filePasses.size -> ReadinessLevel.READY
        else -> ReadinessLevel.PARTIAL
    }

    val headline = when {
        ticketsError != null && filePasses.isEmpty() -> "Pass list refresh failed"
        filePasses.isEmpty() && issuerLinks.isEmpty() -> "No authorized pass files"
        filePasses.isEmpty() -> {
            val noun = if (issuerLinks.size == 1) "issuer link" else "issuer links"
            "${issuerLinks.size} $noun (needs connection)"
        }
        downloading.isNotEmpty() -> "Downloading passes (${downloaded.size} of ${filePasses.size} saved)"
        else -> "${downloaded.size} of ${filePasses.size} files saved"
    }

    val detailParts = buildList {
        if (mineFilePasses.isNotEmpty() && mineFilePasses.size < filePasses.size) {
            add("Yours: $mineDownloaded of ${mineFilePasses.size}")
        }
        if (pending.isNotEmpty()) {
            add("${pending.size} pending download")
        }
        if (failed.isNotEmpty()) {
            add("${failed.size} failed")
        }
        if (issuerLinks.isNotEmpty() && filePasses.isNotEmpty()) {
            val noun = if (issuerLinks.size == 1) "external link" else "external links"
            add("${issuerLinks.size} $noun (needs connection)")
        }
        if (ticketsError != null) {
            add(ticketsError)
        }
    }
    val detail = detailParts.joinToString(" · ").ifEmpty {
        when {
            filePasses.isNotEmpty() -> "Authorized originals verified on this device."
            issuerLinks.isNotEmpty() -> "External issuer links open online or in the issuer's app."
            else -> "Attached PDF or image passes appear here."
        }
    }

    return PassFilesReadiness(
        level = level,
        filePassCount = filePasses.size,
        downloadedCount = downloaded.size,
        downloadingCount = downloading.size,
        pendingCount = pending.size,
        failedCount = failed.size,
        issuerLinkCount = issuerLinks.size,
        mineFilePassCount = mineFilePasses.size,
        mineDownloadedCount = mineDownloaded,
        refreshError = ticketsError,
        downloadedBytes = downloadedBytes,
        headline = headline,
        detail = detail,
    )
}

private fun buildMapCoverageReadiness(
    snapshot: TripSnapshot,
    storedRegions: List<OfflineRegionRecord>,
    config: MapsConfig?,
    styleUrl: String?,
    isOnline: Boolean,
    customAllowedUrl: String,
): MapCoverageReadiness {
    val styleAvailability = evaluateOfflineStyleAvailability(config, styleUrl, isOnline, customAllowedUrl)
    val tripRegions = storedRegions.filter { it.tripId == snapshot.trip.id }
    val compatible = if (styleUrl != null) {
        tripRegions.filter { it.styleUrl == styleUrl }
    } else {
        emptyList()
    }
    val incompatible = if (styleUrl != null) {
        tripRegions.filter { it.styleUrl != styleUrl }
    } else {
        tripRegions
    }
    val totalTripBytes = tripRegions.sumOf { it.bytes }

    val allPins = collectTripPins(snapshot)
    val visitPins = allPins.filter { it.kind == OfflinePinKind.VISIT_STOP }
    val transportPins = allPins.filter { it.isTransportEndpoint }
    val savedPins = allPins.filter { it.kind == OfflinePinKind.SAVED_PLACE }

    val localTargetPins = visitPins.ifEmpty { transportPins }
    val coveredLocal = localTargetPins.filter { pin ->
        compatible.any { region -> region.bounds?.contains(pin.point) == true }
    }
    val uncoveredLocal = localTargetPins.filter { pin ->
        compatible.none { region -> region.bounds?.contains(pin.point) == true }
    }
    val excludedTransports = transportPins.filter { pin ->
        compatible.none { region -> region.bounds?.contains(pin.point) == true }
    }
    val coveredSaved = savedPins.filter { pin ->
        compatible.any { region -> region.bounds?.contains(pin.point) == true }
    }
    val uncoveredSaved = savedPins.filter { pin ->
        compatible.none { region -> region.bounds?.contains(pin.point) == true }
    }

    if (styleAvailability is OfflineStyleAvailability.Unavailable) {
        val headline = when (styleAvailability.reason) {
            UnavailableStyleReason.BASEMAP_DISABLED -> "Basemap disabled"
            UnavailableStyleReason.CONFIG_NOT_CACHED -> "Basemap settings not cached"
            UnavailableStyleReason.CONFIG_NOT_LOADED -> "Map settings not loaded"
            UnavailableStyleReason.STYLE_URL_UNAVAILABLE -> "Basemap style unavailable"
            UnavailableStyleReason.PROVIDER_DISALLOWED -> "Offline downloads disabled for style"
        }
        val extraPackNote = if (tripRegions.isNotEmpty()) {
            " ${tripRegions.size} saved ${if (tripRegions.size == 1) "pack" else "packs"} kept on device."
        } else {
            ""
        }
        return MapCoverageReadiness(
            level = ReadinessLevel.UNAVAILABLE,
            styleAvailability = styleAvailability,
            compatibleRegions = emptyList(),
            incompatibleRegions = tripRegions,
            coveredLocalStops = emptyList(),
            uncoveredLocalStops = localTargetPins,
            excludedTransportPins = excludedTransports,
            coveredSavedPlaces = emptyList(),
            uncoveredSavedPlaces = savedPins,
            totalTripMapBytes = totalTripBytes,
            headline = headline,
            detail = styleAvailability.message + extraPackNote,
        )
    }

    if (compatible.isEmpty()) {
        val level = if (incompatible.isNotEmpty()) ReadinessLevel.ATTENTION else ReadinessLevel.UNAVAILABLE
        val headline = if (incompatible.isNotEmpty()) {
            "Downloaded map uses a previous style"
        } else {
            "No map area downloaded"
        }
        val detail = if (incompatible.isNotEmpty()) {
            "Your previous pack is preserved, but does not match the current basemap style. Download an area for the active style or reclaim old packs."
        } else if (localTargetPins.isEmpty()) {
            "Download a destination or visible map area for offline street tiles."
        } else {
            "None of ${localTargetPins.size} pinned ${if (localTargetPins.size == 1) "stop" else "stops"} have offline map tiles yet."
        }
        return MapCoverageReadiness(
            level = level,
            styleAvailability = styleAvailability,
            compatibleRegions = emptyList(),
            incompatibleRegions = incompatible,
            coveredLocalStops = emptyList(),
            uncoveredLocalStops = localTargetPins,
            excludedTransportPins = excludedTransports,
            coveredSavedPlaces = emptyList(),
            uncoveredSavedPlaces = savedPins,
            totalTripMapBytes = totalTripBytes,
            headline = headline,
            detail = detail,
        )
    }

    val areaName = compatible
        .mapNotNull { it.areaLabel?.takeIf(String::isNotBlank) }
        .distinct()
        .take(2)
        .joinToString(", ")
        .ifBlank {
            if (compatible.size == 1) "Downloaded map area" else "${compatible.size} downloaded areas"
        }

    val allLocalCovered = uncoveredLocal.isEmpty()
    val level = if (allLocalCovered) ReadinessLevel.READY else ReadinessLevel.PARTIAL

    val headline = when {
        localTargetPins.isEmpty() -> "$areaName downloaded"
        allLocalCovered -> "$areaName · ${coveredLocal.size} ${if (coveredLocal.size == 1) "stop" else "stops"} covered"
        else -> "${coveredLocal.size} of ${localTargetPins.size} stops covered"
    }

    val detailParts = buildList {
        if (uncoveredLocal.isNotEmpty()) {
            val sample = uncoveredLocal.take(2).joinToString(", ") { it.name }
            val extra = if (uncoveredLocal.size > 2) " +${uncoveredLocal.size - 2}" else ""
            add("Outside area: $sample$extra")
        }
        if (visitPins.isNotEmpty() && excludedTransports.isNotEmpty()) {
            val sample = excludedTransports.take(2).joinToString(", ") { it.name }
            val extra = if (excludedTransports.size > 2) " +${excludedTransports.size - 2}" else ""
            add("Excludes $sample$extra")
        }
        if (uncoveredSaved.isNotEmpty()) {
            val noun = if (uncoveredSaved.size == 1) "saved place" else "saved places"
            add("${uncoveredSaved.size} $noun outside")
        }
        if (incompatible.isNotEmpty()) {
            val noun = if (incompatible.size == 1) "older style pack" else "older style packs"
            add("${incompatible.size} $noun kept")
        }
    }
    val detail = detailParts.joinToString(" · ").ifEmpty {
        "Offline map tiles cover all pinned stops for this trip."
    }

    return MapCoverageReadiness(
        level = level,
        styleAvailability = styleAvailability,
        compatibleRegions = compatible,
        incompatibleRegions = incompatible,
        coveredLocalStops = coveredLocal,
        uncoveredLocalStops = uncoveredLocal,
        excludedTransportPins = excludedTransports,
        coveredSavedPlaces = coveredSaved,
        uncoveredSavedPlaces = uncoveredSaved,
        totalTripMapBytes = totalTripBytes,
        headline = headline,
        detail = detail,
    )
}

private fun computeHeaderStatusLabel(
    itinerary: ItineraryReadiness,
    passes: PassFilesReadiness,
    mapCoverage: MapCoverageReadiness,
): String? {
    if (!itinerary.isSynced) return null
    if (itinerary.lastError != null || passes.failedCount > 0 || passes.refreshError != null) {
        return "Sync incomplete"
    }
    val passesComplete = passes.level == ReadinessLevel.READY
    val mapReady = mapCoverage.level == ReadinessLevel.READY && mapCoverage.compatibleRegions.isNotEmpty()
    return when {
        passesComplete && mapReady && passes.issuerLinkCount == 0 &&
            mapCoverage.excludedTransportPins.isEmpty() && mapCoverage.uncoveredSavedPlaces.isEmpty() -> "Ready offline"
        passes.downloadingCount > 0 -> "Downloading passes..."
        passes.pendingCount > 0 -> "Passes pending"
        passes.filePassCount > 0 && passesComplete -> "Itinerary & passes saved"
        else -> "Itinerary saved"
    }
}

internal fun evaluateViewportCoverage(
    viewport: MapBounds?,
    compatibleRegions: List<OfflineRegionRecord>,
): ViewportCoverageStatus {
    val withBounds = compatibleRegions.filter { it.bounds != null }
    if (withBounds.isEmpty()) return ViewportCoverageStatus.NO_PACKS
    if (viewport == null || !viewport.isValidSingleBox()) return ViewportCoverageStatus.INSIDE

    val center = viewport.centerPoint()
    val fullyContained = withBounds.any { it.bounds!!.containsBounds(viewport) }
    if (fullyContained) return ViewportCoverageStatus.INSIDE

    val centerInside = withBounds.any { it.bounds!!.contains(center) }
    if (centerInside) return ViewportCoverageStatus.PARTIAL

    val anyOverlap = withBounds.any { it.bounds!!.overlaps(viewport) }
    return if (anyOverlap) ViewportCoverageStatus.PARTIAL else ViewportCoverageStatus.OUTSIDE
}
