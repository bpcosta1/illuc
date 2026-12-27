package app.illuc.android.ui.maps

import android.content.Context
import androidx.core.content.edit
import app.illuc.android.BuildConfig
import app.illuc.android.data.model.BasemapStyle
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.ResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val OPENFREEMAP_STYLE = "https://tiles.openfreemap.org/styles/liberty"
internal const val OFFLINE_MAX_RESOURCES = 3_000
internal const val OFFLINE_MAX_BYTES = 50_000_000L
internal const val OFFLINE_MAX_ZOOM = 14
internal const val OFFLINE_MAX_PACKS = 6
private const val PREFS = "illuc_map_downloads"

interface OfflineMapCleaner {
    suspend fun clearTrip(namespaceKey: String, tripId: String)
    suspend fun clearOtherSessions(activeNamespaceKey: String?)
    suspend fun clearAll()
}

internal fun BasemapStyle.resolveUrl(serverUrl: String): String? {
    if (mode != "openfreemap" && mode != "custom") return null
    val value = url ?: return null
    val base = serverUrl.toHttpUrlOrNull()
    val resolved = if (value.startsWith('/') && !value.startsWith("//")) {
        base?.resolve(value)?.takeIf { it.host == base.host && it.port == base.port && it.scheme == base.scheme }
    } else value.toHttpUrlOrNull()
    if (resolved == null || resolved.username.isNotEmpty() || resolved.password.isNotEmpty() ||
        resolved.query != null || resolved.fragment != null
    ) return null
    if (resolved.isHttps) return resolved.toString()
    val debugHost = resolved.host in setOf("localhost", "127.0.0.1", "::1", "10.0.2.2")
    return resolved.toString().takeIf { BuildConfig.DEBUG && debugHost }
}

internal fun BasemapStyle.allowsOffline(styleUrl: String?, customAllowedUrl: String = BuildConfig.OFFLINE_STYLE_URL): Boolean {
    val parsed = styleUrl?.toHttpUrlOrNull() ?: return false
    return when (mode) {
        "openfreemap" -> styleUrl == OPENFREEMAP_STYLE
        "custom" -> parsed.isHttps && parsed.host != "tiles.openfreemap.org" && styleUrl == customAllowedUrl
        else -> false
    }
}

internal data class OfflinePlan(
    val bounds: MapBounds,
    val positionTiles: Int,
) {
    val estimatedBytes: LongRange get() = estimateOfflineBytes(positionTiles)
}

internal fun planOfflineTrip(points: List<MapPoint>): OfflinePlan? {
    if (points.isEmpty()) return null
    val padding = OFFLINE_BOUNDS_PADDING_DEGREES
    val bounds = MapBounds(
        north = points.maxOf { it.latitude } + padding,
        east = points.maxOf { it.longitude } + padding,
        south = points.minOf { it.latitude } - padding,
        west = points.minOf { it.longitude } - padding,
    )
    return planBoundsForOffline(bounds)
}

internal class DownloadBudget(
    private val origin: HttpUrl,
    transferLimit: Long = 44_000_000L,
) {
    private var requests = 0
    // Leave headroom for response headers, in-flight response data and protocol overhead.
    private var bytesRemaining = transferLimit
    @Volatile private var message: String? = null
    val failure: String? get() = message

    @Synchronized
    fun begin(url: HttpUrl) {
        message?.let { throw IOException(it) }
        if (url.scheme != origin.scheme || url.host != origin.host || url.port != origin.port) {
            reject("This style requests offline resources from a host outside the approved origin.")
        }
        if (++requests > OFFLINE_MAX_RESOURCES) reject("The download reached its 3,000-resource limit.")
    }

    @Synchronized
    fun requireFits(length: Long) {
        message?.let { throw IOException(it) }
        if (length > bytesRemaining) reject("The download reached its size limit.")
    }

    @Synchronized
    fun reserve(upTo: Long): Long {
        requireFits(1)
        return minOf(bytesRemaining, upTo, 8192).also { bytesRemaining -= it }
    }

    @Synchronized
    fun refund(bytes: Long) {
        bytesRemaining += bytes
    }

    fun limitBody(body: ResponseBody): ResponseBody {
        requireFits(body.contentLength())
        return object : ResponseBody() {
            private val bounded = object : ForwardingSource(body.source()) {
                override fun read(sink: Buffer, byteCount: Long): Long {
                    if (byteCount == 0L) return 0
                    val reserved = reserve(byteCount)
                    var read = 0L
                    try {
                        read = super.read(sink, reserved)
                        return read
                    } finally {
                        refund(reserved - read.coerceAtLeast(0))
                    }
                }
            }.buffer()
            override fun contentType() = body.contentType()
            override fun contentLength() = body.contentLength()
            override fun source() = bounded
        }
    }

    @Synchronized
    fun close() {
        if (message == null) message = "Download finished or canceled."
    }

    private fun reject(reason: String): Nothing {
        message = reason
        throw IOException(reason)
    }
}

internal object TileTransport {
    private var initialized = false
    @Volatile private var active: DownloadBudget? = null

    fun initialize(context: Context) {
        if (initialized) return
        MapLibre.getInstance(context.applicationContext)
        val dispatcher = Dispatcher().apply {
            maxRequests = 4
            maxRequestsPerHost = 4
        }
        val online = OkHttpClient.Builder().dispatcher(dispatcher).build()
        val offline = online.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .addInterceptor { chain ->
                val request = chain.request()
                val budget = requireNotNull(request.tag(DownloadBudget::class.java))
                budget.begin(request.url)
                chain.proceed(request)
            }
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val budget = requireNotNull(request.tag(DownloadBudget::class.java))
                val response = chain.proceed(request)
                try {
                    // Network interceptors see encoded bytes. The cap also covers streamed bodies
                    // without a Content-Length, as used by the public style and TileJSON.
                    response.newBuilder().body(budget.limitBody(response.body)).build()
                } catch (e: IOException) {
                    response.close()
                    throw e
                }
            }.build()
        HttpRequestUtil.setOkHttpClient { request ->
            val budget = active
            val decorated = request.newBuilder()
                .header("User-Agent", "Illuc-Android/${BuildConfig.VERSION_NAME} (app.illuc.android)")
            if (budget == null) online.newCall(decorated.build())
            else offline.newCall(decorated.tag(DownloadBudget::class.java, budget).build())
        }
        initialized = true
    }

    fun start(styleUrl: HttpUrl): DownloadBudget {
        check(active == null) { "A map download is already running." }
        return DownloadBudget(styleUrl).also { active = it }
    }

    fun stop(budget: DownloadBudget) {
        budget.close()
        if (active == budget) active = null
    }
}

internal class OfflineTripStore(private val context: Context) : OfflineMapCleaner {
    private val manager: OfflineManager by lazy {
        TileTransport.initialize(context)
        OfflineManager.getInstance(context)
    }

    private fun hasCreatedRegions(): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("created", false)

    suspend fun list(namespace: String): List<StoredRegion> {
        if (!hasCreatedRegions()) return emptyList()
        return buildList {
            for (region in regions()) {
                val metadata = region.metadata.toString(Charsets.UTF_8)
                val parsed = parseRegionMetadata(metadata, namespace) ?: continue
                val status = region.status()
                if (status.isUsable && status.completedResourceSize <= OFFLINE_MAX_BYTES &&
                    status.requiredResourceCount <= OFFLINE_MAX_RESOURCES
                ) {
                    val def = region.definition as? OfflineTilePyramidRegionDefinition
                    val bounds = def?.bounds?.let { b ->
                        MapBounds(
                            north = b.latitudeNorth,
                            east = b.longitudeEast,
                            south = b.latitudeSouth,
                            west = b.longitudeWest,
                        )
                    }
                    add(
                        StoredRegion(
                            native = region,
                            record = OfflineRegionRecord(
                                id = "${region.id}:${parsed.packId}",
                                tripId = parsed.tripId,
                                styleUrl = region.definition.styleURL.orEmpty(),
                                bounds = bounds,
                                bytes = status.completedResourceSize,
                                scope = parsed.scope,
                                areaLabel = parsed.areaLabel,
                                isLegacy = parsed.isLegacy,
                            ),
                        ),
                    )
                } else {
                    delete(region)
                }
            }
        }
    }

    override suspend fun clearTrip(namespaceKey: String, tripId: String) {
        if (!hasCreatedRegions()) return
        for (region in regions()) {
            val parsed = parseRegionMetadata(region.metadata.toString(Charsets.UTF_8), namespaceKey)
            if (parsed?.tripId == tripId) {
                delete(region)
            }
        }
    }

    override suspend fun clearOtherSessions(activeNamespaceKey: String?) {
        if (!hasCreatedRegions()) return
        val prefix = activeNamespaceKey?.let { "illuc-map-v1/$it/" }
        for (region in regions()) {
            val value = region.metadata.toString(Charsets.UTF_8)
            if (value.startsWith("illuc-map-v1/") && (prefix == null || !value.startsWith(prefix))) delete(region)
        }
    }

    override suspend fun clearAll() {
        clearOtherSessions(null)
    }

    suspend fun download(
        namespace: String,
        tripId: String,
        style: BasemapStyle,
        styleUrl: String,
        plan: OfflinePlan,
        scope: OfflineAreaScope = OfflineAreaScope.DESTINATION,
        areaLabel: String? = null,
        progress: (Long, Long) -> Unit,
    ) {
        if (!style.allowsOffline(styleUrl)) throw IOException("The configured provider does not allow offline downloads.")
        if (plan.positionTiles <= 0 || plan.positionTiles > OFFLINE_MAX_POSITION_TILES || !plan.bounds.isValidSingleBox()) {
            throw IOException("The selected map area exceeds offline region limits.")
        }
        if (regions().size >= OFFLINE_MAX_PACKS) throw IOException("This device can hold $OFFLINE_MAX_PACKS offline map areas.")
        val bounds = plan.bounds
        val url = styleUrl.toHttpUrlOrNull() ?: throw IOException("The map style URL is unavailable.")
        val definition = OfflineTilePyramidRegionDefinition(
            styleUrl, LatLngBounds.from(bounds.north, bounds.east, bounds.south, bounds.west),
            0.0, OFFLINE_MAX_ZOOM.toDouble(), 1f, false,
        )
        val packId = UUID.randomUUID().toString().replace("-", "").take(10)
        val metadata = areaRegionMetadata(
            namespace = namespace,
            tripId = tripId,
            packId = packId,
            scope = scope,
            areaLabel = areaLabel ?: scope.label,
        )
        val budget = TileTransport.start(url)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("created", true) }
        try {
            val region = create(definition, metadata)
            try {
                region.download(budget, progress)
            } catch (e: Exception) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    try {
                        delete(region)
                    } catch (cleanup: IOException) {
                        e.addSuppressed(cleanup)
                    }
                }
                throw e
            }
        } finally {
            TileTransport.stop(budget)
        }
    }

    suspend fun delete(region: OfflineRegion) = suspendCancellableCoroutine { continuation ->
        region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() = continuation.resume(Unit)
            override fun onError(error: String) = continuation.resumeWithException(IOException(error))
        })
    }

    private suspend fun regions(): List<OfflineRegion> = suspendCancellableCoroutine { continuation ->
        manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) = continuation.resume(offlineRegions.orEmpty().toList())
            override fun onError(error: String) = continuation.resumeWithException(IOException(error))
        })
    }

    private suspend fun create(definition: OfflineTilePyramidRegionDefinition, key: String): OfflineRegion =
        suspendCancellableCoroutine { continuation ->
            manager.createOfflineRegion(definition, key.toByteArray(), object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) {
                    continuation.resume(offlineRegion) { _, abandoned, _ ->
                        abandoned.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                            override fun onDelete() = Unit
                            override fun onError(error: String) = Unit
                        })
                    }
                }

                override fun onError(error: String) = continuation.resumeWithException(IOException(error))
            })
        }

    private suspend fun OfflineRegion.status(): OfflineRegionStatus = suspendCancellableCoroutine { continuation ->
        getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
            override fun onStatus(status: OfflineRegionStatus?) {
                if (status == null) continuation.resumeWithException(IOException("Offline map status is unavailable."))
                else continuation.resume(status)
            }

            override fun onError(error: String?) = continuation.resumeWithException(IOException(error))
        })
    }

    private suspend fun OfflineRegion.download(
        budget: DownloadBudget,
        progress: (Long, Long) -> Unit,
    ) {
        try {
            suspendCancellableCoroutine { continuation ->
                val region = this
                fun finish(error: String? = null) {
                    if (!continuation.isActive) return
                    region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    if (error == null) continuation.resume(Unit) else continuation.resumeWithException(IOException(error))
                }
                setObserver(object : OfflineRegion.OfflineRegionObserver {
                    override fun onStatusChanged(status: OfflineRegionStatus) {
                        if (!continuation.isActive) return
                        progress(status.completedResourceCount, status.requiredResourceCount)
                        when {
                            status.requiredResourceCount > OFFLINE_MAX_RESOURCES ||
                                status.completedResourceSize > OFFLINE_MAX_BYTES -> finish("The download exceeds its region limits.")
                            status.isUsable -> finish()
                        }
                    }

                    override fun onError(error: OfflineRegionError) = finish(budget.failure ?: "The tile server interrupted the download.")
                    override fun mapboxTileCountLimitExceeded(limit: Long) = finish("The download reached the tile limit.")
                })
                setDownloadState(OfflineRegion.STATE_ACTIVE)
            }
        } finally {
            setDownloadState(OfflineRegion.STATE_INACTIVE)
            setObserver(null)
        }
    }
}

private val OfflineRegionStatus.isUsable: Boolean
    get() = isRequiredResourceCountPrecise && requiredResourceCount > 0 && isComplete

internal data class StoredRegion(
    val native: OfflineRegion,
    val record: OfflineRegionRecord,
) {
    val tripId: String get() = record.tripId
    val bytes: Long get() = record.bytes
}

internal data class ParsedRegionMetadata(
    val tripId: String,
    val packId: String,
    val scope: OfflineAreaScope,
    val areaLabel: String?,
    val isLegacy: Boolean,
)

internal fun regionKey(namespace: String, tripId: String) = "illuc-map-v1/$namespace/$tripId"

internal fun areaRegionMetadata(
    namespace: String,
    tripId: String,
    packId: String,
    scope: OfflineAreaScope,
    areaLabel: String,
): String {
    val cleanPackId = packId.replace('/', '_').replace('|', '_').trim().ifEmpty { "area" }
    val cleanLabel = areaLabel.replace('\n', ' ').replace('\r', ' ').replace('|', ' ').trim().take(60)
    return "${regionKey(namespace, tripId)}/$cleanPackId|${scope.storageValue}|$cleanLabel"
}

internal fun parseRegionMetadata(raw: String, namespace: String): ParsedRegionMetadata? {
    val prefix = regionKey(namespace, "")
    if (!raw.startsWith(prefix)) return null
    val remainder = raw.removePrefix(prefix)
    if (remainder.isBlank()) return null
    val slash = remainder.indexOf('/')
    if (slash < 0) {
        return ParsedRegionMetadata(
            tripId = remainder,
            packId = "legacy",
            scope = OfflineAreaScope.DESTINATION,
            areaLabel = null,
            isLegacy = true,
        )
    }
    val tripId = remainder.substring(0, slash)
    if (tripId.isBlank()) return null
    val tail = remainder.substring(slash + 1)
    val parts = tail.split('|', limit = 3)
    val packId = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: "area"
    val scope = OfflineAreaScope.fromStorage(parts.getOrNull(1))
    val areaLabel = parts.getOrNull(2)?.takeIf { it.isNotBlank() }
    return ParsedRegionMetadata(
        tripId = tripId,
        packId = packId,
        scope = scope,
        areaLabel = areaLabel,
        isLegacy = false,
    )
}
