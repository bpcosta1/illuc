package app.illuc.backend.maps

import app.illuc.backend.itinerary.Location
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.net.URI
import java.text.Normalizer
import java.time.Clock
import java.util.Locale
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal data class PlaceEnrichmentHints(
    val wikidataId: String? = null,
    val wikipediaTag: String? = null,
    val wikimediaCommons: String? = null,
)

internal data class DetailedPlace(
    val location: Location,
    val hints: PlaceEnrichmentHints = PlaceEnrichmentHints(),
)

internal data class LandmarkCandidate(
    val wikidataId: String,
    val detailed: DetailedPlace,
    val priorScore: Int = 0,
    val isSquare: Boolean = false,
    val isMajorAttraction: Boolean = false,
)

internal object PlaceTagParser {
    private val WIKIDATA_REGEX = Regex("^Q[1-9][0-9]{0,14}$")
    private val WIKIPEDIA_LANG_REGEX = Regex("^[a-z]{2,3}(-[a-z]{2,4})?$")
    private val DISALLOWED_MEDIA_EXTENSIONS = setOf(
        "svg",
        "pdf",
        "ogg",
        "ogv",
        "webm",
        "tif",
        "tiff",
        "gif",
        "xcf",
        "djvu",
        "mid",
        "wav",
        "flac",
    )
    private val DISALLOWED_MEDIA_TOKENS = listOf(
        "locator_map",
        "location_map",
        "map_of_",
        "flag_of_",
        "coat_of_arms",
        "blason_",
        "emblem_of_",
        "seal_of_",
        "logo",
        "icon",
        "pictogram",
    )

    fun extractFromOsmTags(tags: JsonObject, apiKeyToRedact: String? = null): Pair<PlaceEnrichment?, PlaceEnrichmentHints> {
        val wikidataId = normalizeWikidataId(tags.str("wikidata"))
        val wikipediaTag = normalizeWikipediaTag(tags.str("wikipedia"))
        val commonsFile = normalizeCommonsFile(tags.str("wikimedia_commons") ?: tags.str("image"))

        val enrichment = PlaceEnrichment(
            summary = sanitizeText(tags.str("description:en") ?: tags.str("description"), 1000, apiKeyToRedact),
            wikidataId = wikidataId,
            website = normalizeWebsite(
                tags.str("website") ?: tags.str("contact:website") ?: tags.str("url"),
                apiKeyToRedact,
            ),
            phone = sanitizeText(tags.str("phone") ?: tags.str("contact:phone"), 64, apiKeyToRedact),
            openingHours = sanitizeText(tags.str("opening_hours"), 300, apiKeyToRedact),
            cuisine = normalizeCuisine(tags.str("cuisine"), apiKeyToRedact),
            fee = normalizeFee(tags.str("fee"), tags.str("charge"), apiKeyToRedact),
            wheelchair = normalizeWheelchair(tags.str("wheelchair")),
        ).takeUnless { it.isEmpty() }

        val hints = PlaceEnrichmentHints(
            wikidataId = wikidataId,
            wikipediaTag = wikipediaTag,
            wikimediaCommons = commonsFile,
        )
        return enrichment to hints
    }

    fun normalizeWikidataId(raw: String?): String? = raw?.trim()?.takeIf { WIKIDATA_REGEX.matches(it) }

    fun normalizeWikipediaTag(raw: String?): String? {
        val cleaned = cleanText(raw, 240) ?: return null
        val colon = cleaned.indexOf(':')
        if (colon <= 0 || colon >= cleaned.lastIndex) return null
        val lang = cleaned.substring(0, colon).trim().lowercase(Locale.ROOT)
        val title = cleaned.substring(colon + 1).trim()
        if (!WIKIPEDIA_LANG_REGEX.matches(lang) || title.isEmpty()) return null
        return "$lang:$title"
    }

    fun splitWikipediaTag(tag: String?): Pair<String, String>? {
        val normalized = normalizeWikipediaTag(tag) ?: return null
        val colon = normalized.indexOf(':')
        return normalized.substring(0, colon) to normalized.substring(colon + 1)
    }

    fun normalizeCommonsFile(raw: String?): String? {
        val cleaned = cleanText(raw, 300) ?: return null
        if (cleaned.startsWith("http://", ignoreCase = true) || cleaned.startsWith("https://", ignoreCase = true)) {
            return null
        }
        val withoutPrefix = when {
            cleaned.startsWith("File:", ignoreCase = true) -> cleaned.substring(5).trim()
            cleaned.startsWith("Image:", ignoreCase = true) -> cleaned.substring(6).trim()
            cleaned.startsWith("Category:", ignoreCase = true) -> return null
            else -> cleaned
        }
        if (withoutPrefix.isEmpty() || '/' in withoutPrefix || '?' in withoutPrefix || '#' in withoutPrefix) return null
        return withoutPrefix.takeIf { isLikelyPhotoFilename(it) }
    }

    fun isLikelyPhotoFilename(filename: String): Boolean {
        val lower = filename.trim().lowercase(Locale.ROOT).replace(' ', '_')
        if (lower.isEmpty()) return false
        val dot = lower.lastIndexOf('.')
        if (dot > 0 && dot < lower.lastIndex) {
            val ext = lower.substring(dot + 1)
            if (ext in DISALLOWED_MEDIA_EXTENSIONS) return false
        }
        if (DISALLOWED_MEDIA_TOKENS.any { it in lower }) return false
        return true
    }

    fun normalizeWebsite(raw: String?, apiKeyToRedact: String? = null): String? {
        val trimmed = sanitizeText(raw, 2048, apiKeyToRedact) ?: return null
        val candidate = if (trimmed.startsWith("www.", ignoreCase = true)) "https://$trimmed" else trimmed
        if (candidate.length > 2048 || candidate.any(Char::isWhitespace)) return null
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if ((scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) return null
        return candidate
    }

    fun normalizeCuisine(raw: String?, apiKeyToRedact: String? = null): String? {
        val cleaned = sanitizeText(raw, 240, apiKeyToRedact) ?: return null
        val parts = cleaned.split(';', ',')
            .map { token -> token.trim().replace('_', ' ') }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(4)
        if (parts.isEmpty()) return null
        val joined = parts.mapIndexed { index, part ->
            if (index == 0) part.replaceFirstChar { it.titlecase(Locale.ROOT) } else part.lowercase(Locale.ROOT)
        }.joinToString(", ")
        return joined.take(120)
    }

    fun normalizeFee(fee: String?, charge: String?, apiKeyToRedact: String? = null): String? {
        val cleanedCharge = sanitizeText(charge, 120, apiKeyToRedact)
        if (cleanedCharge != null) return cleanedCharge
        val cleanedFee = sanitizeText(fee, 120, apiKeyToRedact) ?: return null
        return when (cleanedFee.lowercase(Locale.ROOT)) {
            "yes" -> "Admission fee"
            "no" -> "Free"
            "donation" -> "Donation"
            else -> cleanedFee
        }
    }

    fun normalizeWheelchair(raw: String?): String? = when (raw?.trim()?.lowercase(Locale.ROOT)) {
        "yes", "designated" -> "yes"
        "limited" -> "limited"
        "no" -> "no"
        else -> null
    }

    fun sanitizeText(raw: String?, max: Int, apiKeyToRedact: String? = null): String? {
        val cleaned = cleanText(raw, max) ?: return null
        if (apiKeyToRedact != null && cleaned.contains(apiKeyToRedact)) return null
        return cleaned
    }
}

internal class WikimediaPlaceEnricher(
    private val endpoints: WikimediaEndpoints,
    private val http: MapProviderHttp,
    private val clock: Clock,
) {
    private data class CacheEntry(val value: EnrichmentResult?, val expiresAt: Long)

    private data class EnrichmentResult(
        val enrichment: PlaceEnrichment,
        val attribution: List<String>,
    )

    private data class WikiPageInfo(
        val title: String,
        val summary: String?,
        val wikipediaUrl: String?,
        val wikidataId: String?,
        val pageImage: String?,
        val thumbnailUrl: String?,
        val coordinates: Coordinates? = null,
    )

    private data class WikidataInfo(
        val enwikiTitle: String?,
        val fallbackTitle: Pair<String, String>?,
        val imageFile: String?,
        val description: String?,
    )

    private data class CommonsImageInfo(
        val imageUrl: String,
        val attribution: String,
        val license: String?,
        val sourceUrl: String?,
    )

    private data class WikidataLightInfo(
        val wikidataId: String,
        val sitelinkCount: Int,
        val enwikiTitle: String?,
        val enLabel: String?,
        val enDescription: String?,
    )

    private data class LandmarkCacheEntry(val results: List<Location>, val expiresAt: Long)

    private val cache = LinkedHashMap<String, CacheEntry>(32, 0.75f, true)
    private val landmarkCache = LinkedHashMap<String, LandmarkCacheEntry>(32, 0.75f, true)
    private val allowLoopbackImages = endpoints.commonsBaseUrl != MapConfig.WIKIMEDIA_COMMONS_BASE_URL

    suspend fun enrich(location: Location, hints: PlaceEnrichmentHints = PlaceEnrichmentHints()): Location {
        val existing = location.metadata?.enrichment
        val wikidataId = hints.wikidataId ?: existing?.wikidataId
        val wikipediaTag = hints.wikipediaTag
        val commonsHint = hints.wikimediaCommons
        val point = if (location.latitude != null && location.longitude != null) {
            Coordinates(location.latitude, location.longitude)
        } else {
            null
        }

        val cacheKey = buildCacheKey(wikidataId, wikipediaTag, commonsHint, location.name, point)
        val cached = lookupCache(cacheKey)
        val result = if (cached != null) {
            cached.value
        } else {
            resolve(
                name = location.name,
                point = point,
                wikidataId = wikidataId,
                wikipediaTag = wikipediaTag,
                commonsHint = commonsHint,
            ).also { storeCache(cacheKey, it) }
        } ?: return location

        val mergedEnrichment = mergeEnrichment(existing, result.enrichment)
        val currentMeta = location.metadata ?: LocationMetadata()
        val mergedAttribution = (currentMeta.attribution + result.attribution).distinct().take(8)
        return location.copy(
            metadata = currentMeta.copy(
                attribution = mergedAttribution,
                enrichment = mergedEnrichment,
            ),
        )
    }

    suspend fun discoverLandmarks(
        bounds: PlaceArea.Bounds,
        limit: Int,
        fetchCandidates: suspend (PlaceArea.Bounds) -> List<LandmarkCandidate>,
    ): List<Location> {
        val cappedLimit = limit.coerceIn(1, MAX_DISCOVERED_LANDMARKS)
        val cacheKey = buildLandmarkBoundsKey(bounds)
        lookupLandmarkCache(cacheKey)?.let { cached ->
            return cached.take(cappedLimit)
        }

        val providerCandidates = fetchCandidates(bounds)
        val rawCandidates = if (providerCandidates.isNotEmpty()) {
            providerCandidates
        } else {
            fetchWikipediaGeoLandmarkCandidates(bounds)
        }
        if (rawCandidates.isEmpty()) {
            storeLandmarkCache(cacheKey, emptyList())
            return emptyList()
        }

        val uniqueByQid = LinkedHashMap<String, LandmarkCandidate>()
        for (candidate in rawCandidates) {
            val qid = PlaceTagParser.normalizeWikidataId(candidate.wikidataId) ?: continue
            val existing = uniqueByQid[qid]
            if (existing == null || candidate.priorScore > existing.priorScore) {
                uniqueByQid[qid] = candidate.copy(wikidataId = qid)
            }
        }
        if (uniqueByQid.isEmpty()) {
            storeLandmarkCache(cacheKey, emptyList())
            return emptyList()
        }

        val qids = uniqueByQid.keys.take(MAX_WIKIDATA_RANK_CANDIDATES)
        val lightEntities = fetchWikidataLightEntities(qids)

        data class ScoredCandidate(
            val candidate: LandmarkCandidate,
            val light: WikidataLightInfo,
            val importanceScore: Int,
        )

        val scored = qids.mapNotNull { qid ->
            val candidate = uniqueByQid[qid] ?: return@mapNotNull null
            val light = lightEntities[qid] ?: return@mapNotNull null
            val desc = light.enDescription
            if (isNonLandmarkDescription(desc, allowSquare = candidate.isSquare)) {
                return@mapNotNull null
            }
            val displayTitle = light.enLabel ?: candidate.detailed.location.name
            if (isNonPlaceArticleTitle(displayTitle)) return@mapNotNull null
            val minSitelinks = if (candidate.isMajorAttraction || candidate.isSquare) 1 else 3
            if (light.sitelinkCount < minSitelinks) return@mapNotNull null
            val importance = light.sitelinkCount +
                (if (candidate.isMajorAttraction) 8 else 0) +
                (if (candidate.isSquare) 4 else 0)
            ScoredCandidate(candidate, light, importance)
        }.sortedWith(
            compareByDescending<ScoredCandidate> { it.importanceScore }
                .thenByDescending { it.light.sitelinkCount }
                .thenByDescending { it.candidate.priorScore },
        )

        if (scored.isEmpty()) {
            storeLandmarkCache(cacheKey, emptyList())
            return emptyList()
        }

        val inspectionPool = scored.take(MAX_LANDMARK_INSPECTION_POOL)
        val wikiTitles = inspectionPool.mapNotNull { it.light.enwikiTitle }.distinct()
        val wikiPagesByQid = fetchWikipediaBatchByTitles(wikiTitles)

        data class VerifiedCandidate(
            val candidate: LandmarkCandidate,
            val light: WikidataLightInfo,
            val importanceScore: Int,
            val wikiPage: WikiPageInfo?,
            val imageFilename: String?,
            val fallbackThumbUrl: String?,
        )

        val verified = inspectionPool.mapNotNull { item ->
            val location = item.candidate.detailed.location
            val point = Coordinates(
                location.latitude ?: return@mapNotNull null,
                location.longitude ?: return@mapNotNull null,
            )
            val wikiPage = wikiPagesByQid[item.light.wikidataId]
            if (wikiPage != null) {
                if (isNonPlaceArticleTitle(wikiPage.title)) return@mapNotNull null
                val wikiCoords = wikiPage.coordinates
                if (wikiCoords != null && haversineMeters(point, wikiCoords) > MAX_LANDMARK_COORD_DRIFT_METERS) {
                    return@mapNotNull null
                }
            }
            val pageImg = wikiPage?.pageImage?.takeIf { PlaceTagParser.isLikelyPhotoFilename(it) }
            val commonsHint = item.candidate.detailed.hints.wikimediaCommons
                ?.takeIf { PlaceTagParser.isLikelyPhotoFilename(it) }
            val filename = pageImg ?: commonsHint
            val fallbackThumb = wikiPage?.thumbnailUrl?.takeIf { filename != null && isAllowedImageUrl(it) }
            VerifiedCandidate(
                candidate = item.candidate,
                light = item.light,
                importanceScore = item.importanceScore,
                wikiPage = wikiPage,
                imageFilename = filename,
                fallbackThumbUrl = fallbackThumb,
            )
        }

        val missingPhotoTargets = verified
            .filter { it.imageFilename == null }
            .take(MAX_P18_FALLBACK_FETCHES)
        val p18ByQid = if (missingPhotoTargets.isNotEmpty()) {
            coroutineScope {
                missingPhotoTargets.map { target ->
                    async {
                        target.light.wikidataId to fetchWikidataP18(target.light.wikidataId)
                    }
                }.awaitAll().mapNotNull { (qid, file) -> file?.let { qid to it } }.toMap()
            }
        } else {
            emptyMap()
        }

        val withPhotos = verified.mapNotNull { item ->
            val resolvedFile = item.imageFilename ?: p18ByQid[item.light.wikidataId]
            if (resolvedFile == null && item.fallbackThumbUrl == null) return@mapNotNull null
            item.copy(imageFilename = resolvedFile)
        }
        if (withPhotos.isEmpty()) {
            storeLandmarkCache(cacheKey, emptyList())
            return emptyList()
        }

        val viewportDiagMeters = haversineMeters(
            Coordinates(bounds.south, bounds.west),
            Coordinates(bounds.north, bounds.east),
        )
        val primaryMinMeters = maxOf(180.0, viewportDiagMeters * 0.032)
        val secondaryMinMeters = 90.0

        val selected = mutableListOf<VerifiedCandidate>()
        fun pickWithSpacing(minMeters: Double) {
            for (item in withPhotos) {
                if (selected.size >= MAX_DISCOVERED_LANDMARKS) break
                if (selected.any { it.light.wikidataId == item.light.wikidataId }) continue
                val lat = item.candidate.detailed.location.latitude ?: continue
                val lon = item.candidate.detailed.location.longitude ?: continue
                val point = Coordinates(lat, lon)
                val tooClose = selected.any { existing ->
                    val exLat = existing.candidate.detailed.location.latitude ?: return@any false
                    val exLon = existing.candidate.detailed.location.longitude ?: return@any false
                    haversineMeters(point, Coordinates(exLat, exLon)) < minMeters
                }
                if (!tooClose) selected.add(item)
            }
        }
        pickWithSpacing(primaryMinMeters)
        if (selected.size < MAX_DISCOVERED_LANDMARKS) {
            pickWithSpacing(secondaryMinMeters)
        }

        val filenamesToResolve = selected.mapNotNull { it.imageFilename }.distinct()
        val commonsByFilename = fetchCommonsImagesBatch(filenamesToResolve)

        val resolvedLocations = selected.mapNotNull { item ->
            val fileKey = item.imageFilename?.let(::normalizeFilenameKey)
            val commons = fileKey?.let { commonsByFilename[it] }
            val imageUrl = commons?.imageUrl ?: item.fallbackThumbUrl ?: return@mapNotNull null
            val imageAttribution = when {
                commons != null -> commons.attribution
                else -> "Wikimedia Commons"
            }
            val imageSourceUrl = commons?.sourceUrl
                ?: item.imageFilename?.let { "https://commons.wikimedia.org/wiki/File:${it.replace(' ', '_')}" }

            val base = item.candidate.detailed.location
            val displayName = chooseLandmarkDisplayName(item.light.enLabel, base.name)
            val summary = base.metadata?.enrichment?.summary
                ?: item.light.enDescription?.replaceFirstChar { it.titlecase(Locale.ROOT) }
            val wikipediaUrl = item.wikiPage?.wikipediaUrl
                ?: item.light.enwikiTitle?.let { "https://en.wikipedia.org/wiki/${it.replace(' ', '_')}" }

            val incomingEnrichment = PlaceEnrichment(
                summary = summary,
                imageUrl = imageUrl,
                imageAttribution = imageAttribution,
                imageLicense = commons?.license,
                imageSourceUrl = imageSourceUrl,
                wikipediaUrl = wikipediaUrl,
                wikidataId = item.light.wikidataId,
            )
            val mergedEnrichment = mergeEnrichment(base.metadata?.enrichment, incomingEnrichment)
            val currentMeta = base.metadata ?: LocationMetadata()
            val extraAttribution = buildList {
                if (wikipediaUrl != null) add("Wikipedia")
                add("Wikimedia Commons")
                add("Wikidata")
            }
            val mergedAttribution = (currentMeta.attribution + extraAttribution).distinct().take(8)
            base.copy(
                name = displayName,
                metadata = currentMeta.copy(
                    attribution = mergedAttribution,
                    enrichment = mergedEnrichment,
                ),
            )
        }

        storeLandmarkCache(cacheKey, resolvedLocations)
        return resolvedLocations.take(cappedLimit)
    }

    private suspend fun fetchWikidataLightEntities(qids: List<String>): Map<String, WikidataLightInfo> {
        if (qids.isEmpty()) return emptyMap()
        val chunks = qids.chunked(50)
        val batches = coroutineScope {
            chunks.map { chunk ->
                async {
                    val response = safeGet(
                        endpoint = endpoints.wikidataEndpoint,
                        path = "/w/api.php",
                        params = mapOf(
                            "action" to "wbgetentities",
                            "ids" to chunk.joinToString("|"),
                            "props" to "sitelinks|labels|descriptions",
                            "languages" to "en",
                            "format" to "json",
                        ),
                        timeoutMillis = WIKIMEDIA_BATCH_TIMEOUT_MILLIS,
                    ) ?: return@async emptyMap()
                    val entities = response.obj("entities") ?: return@async emptyMap()
                    buildMap {
                        for ((qid, raw) in entities) {
                            val entity = raw as? JsonObject ?: continue
                            if (entity["missing"] != null) continue
                            val sitelinks = entity.obj("sitelinks")
                            val sitelinkCount = sitelinks?.size ?: 0
                            val enwikiTitle = cleanText(sitelinks?.obj("enwiki")?.str("title"), 240)
                            val enLabel = cleanText(entity.obj("labels")?.obj("en")?.str("value"), 200)
                            val enDescription = cleanText(entity.obj("descriptions")?.obj("en")?.str("value"), 400)
                            put(
                                qid,
                                WikidataLightInfo(
                                    wikidataId = qid,
                                    sitelinkCount = sitelinkCount,
                                    enwikiTitle = enwikiTitle,
                                    enLabel = enLabel,
                                    enDescription = enDescription,
                                ),
                            )
                        }
                    }
                }
            }.awaitAll()
        }
        return buildMap {
            for (batch in batches) putAll(batch)
        }
    }

    private suspend fun fetchWikipediaBatchByTitles(titles: List<String>): Map<String, WikiPageInfo> {
        if (titles.isEmpty()) return emptyMap()
        val response = safeGet(
            endpoint = endpoints.wikipediaEndpoint,
            path = "/w/api.php",
            params = mapOf(
                "action" to "query",
                "titles" to titles.joinToString("|"),
                "prop" to "pageimages|coordinates|info|pageprops",
                "piprop" to "thumbnail|name",
                "pithumbsize" to "480",
                "pilimit" to "50",
                "colimit" to "50",
                "inprop" to "url",
                "ppprop" to "wikibase_item",
                "redirects" to "1",
                "format" to "json",
            ),
            timeoutMillis = WIKIMEDIA_BATCH_TIMEOUT_MILLIS,
        ) ?: return emptyMap()

        return buildMap {
            for (page in parseWikiPages(response, requireContent = false)) {
                val qid = page.wikidataId ?: continue
                putIfAbsent(qid, page)
            }
        }
    }

    private suspend fun fetchWikidataP18(wikidataId: String): String? {
        val response = safeGet(
            endpoint = endpoints.wikidataEndpoint,
            path = "/w/api.php",
            params = mapOf(
                "action" to "wbgetclaims",
                "entity" to wikidataId,
                "property" to "P18",
                "format" to "json",
            ),
            timeoutMillis = WIKIMEDIA_TIMEOUT_MILLIS,
        ) ?: return null

        return response.obj("claims")
            ?.arr("P18")
            ?.firstOrNull()
            ?.let { it as? JsonObject }
            ?.obj("mainsnak")
            ?.obj("datavalue")
            ?.str("value")
            ?.let { PlaceTagParser.normalizeCommonsFile(it) }
    }

    private suspend fun fetchCommonsImagesBatch(filenames: List<String>): Map<String, CommonsImageInfo> {
        if (filenames.isEmpty()) return emptyMap()
        val normalized = filenames.mapNotNull { PlaceTagParser.normalizeCommonsFile(it) }.distinct().take(50)
        if (normalized.isEmpty()) return emptyMap()

        val response = safeGet(
            endpoint = endpoints.commonsEndpoint,
            path = "/w/api.php",
            params = mapOf(
                "action" to "query",
                "titles" to normalized.joinToString("|") { "File:$it" },
                "prop" to "imageinfo",
                "iiprop" to "url|extmetadata|mime",
                "iiurlwidth" to "480",
                "redirects" to "1",
                "format" to "json",
            ),
            timeoutMillis = WIKIMEDIA_BATCH_TIMEOUT_MILLIS,
        ) ?: return emptyMap()

        val query = response.obj("query") ?: return emptyMap()
        val pages = query.obj("pages") ?: return emptyMap()

        val byTargetKey = HashMap<String, CommonsImageInfo>()
        for (raw in pages.values) {
            val page = raw as? JsonObject ?: continue
            if (page["missing"] != null) continue
            val title = page.str("title") ?: continue
            val info = page.arr("imageinfo")?.firstOrNull() as? JsonObject ?: continue
            val mime = info.str("mime")?.lowercase(Locale.ROOT)
            if (mime != null && mime !in ALLOWED_IMAGE_MIMES) continue
            val imageUrl = (info.str("thumburl") ?: info.str("url"))?.takeIf(::isAllowedImageUrl) ?: continue
            val sourceUrl = PlaceTagParser.normalizeWebsite(info.str("descriptionurl"))
            val ext = info.obj("extmetadata")
            val artist = stripHtml(ext?.obj("Artist")?.str("value"))?.take(160)
            val license = stripHtml(ext?.obj("LicenseShortName")?.str("value"))?.take(120)
            val attribution = if (!artist.isNullOrBlank()) {
                "$artist / Wikimedia Commons".take(300)
            } else {
                "Wikimedia Commons"
            }
            byTargetKey[normalizeFilenameKey(title)] = CommonsImageInfo(
                imageUrl = imageUrl,
                attribution = attribution,
                license = license,
                sourceUrl = sourceUrl,
            )
        }

        val resolved = HashMap<String, CommonsImageInfo>(byTargetKey)
        val redirectMap = HashMap<String, String>()
        for (section in listOf("normalized", "redirects")) {
            val entries = query.arr(section) ?: continue
            for (raw in entries) {
                val obj = raw as? JsonObject ?: continue
                val from = obj.str("from") ?: continue
                val to = obj.str("to") ?: continue
                redirectMap[normalizeFilenameKey(from)] = normalizeFilenameKey(to)
            }
        }
        for (file in normalized) {
            val startKey = normalizeFilenameKey(file)
            if (startKey in resolved) continue
            var cursor = startKey
            repeat(4) {
                cursor = redirectMap[cursor] ?: return@repeat
                resolved[cursor]?.let {
                    resolved[startKey] = it
                    return@repeat
                }
            }
        }
        return resolved
    }

    private suspend fun fetchWikipediaGeoLandmarkCandidates(bounds: PlaceArea.Bounds): List<LandmarkCandidate> {
        val latSpan = bounds.north - bounds.south
        val lonSpan = bounds.east - bounds.west
        val centerLat = (bounds.south + bounds.north) / 2.0
        val centerLon = (bounds.west + bounds.east) / 2.0
        val halfLat = minOf(latSpan, 0.20) / 2.0
        val halfLon = minOf(lonSpan, 0.28) / 2.0
        val south = (centerLat - halfLat).coerceIn(-90.0, 90.0)
        val north = (centerLat + halfLat).coerceIn(-90.0, 90.0)
        val west = (centerLon - halfLon).coerceIn(-180.0, 180.0)
        val east = (centerLon + halfLon).coerceIn(-180.0, 180.0)

        val response = safeGet(
            endpoint = endpoints.wikipediaEndpoint,
            path = "/w/api.php",
            params = mapOf(
                "action" to "query",
                "generator" to "geosearch",
                "ggsbbox" to "${formatRounded(north, 4)}|${formatRounded(west, 4)}|${formatRounded(south, 4)}|${formatRounded(east, 4)}",
                "ggslimit" to "50",
                "prop" to "coordinates|pageprops|pageimages|info",
                "piprop" to "thumbnail|name",
                "pithumbsize" to "480",
                "pilimit" to "50",
                "colimit" to "50",
                "inprop" to "url",
                "ppprop" to "wikibase_item",
                "format" to "json",
            ),
            timeoutMillis = WIKIMEDIA_BATCH_TIMEOUT_MILLIS,
        ) ?: return emptyList()

        return parseWikiPages(response, requireContent = false).mapNotNull { page ->
            val qid = page.wikidataId ?: return@mapNotNull null
            val coords = page.coordinates ?: return@mapNotNull null
            if (isNonPlaceArticleTitle(page.title)) return@mapNotNull null
            LandmarkCandidate(
                wikidataId = qid,
                detailed = DetailedPlace(
                    location = Location(
                        name = page.title,
                        latitude = coords.latitude,
                        longitude = coords.longitude,
                        metadata = LocationMetadata(
                            category = "Landmark",
                            source = ProviderKind.WIKIMEDIA.source,
                            attribution = listOf("Wikipedia"),
                        ),
                    ),
                    hints = PlaceEnrichmentHints(
                        wikidataId = qid,
                        wikipediaTag = "en:${page.title}",
                        wikimediaCommons = page.pageImage,
                    ),
                ),
                priorScore = 40,
            )
        }
    }

    private fun buildLandmarkBoundsKey(bounds: PlaceArea.Bounds): String {
        val grid = 0.02
        val s = floor(bounds.south / grid) * grid
        val w = floor(bounds.west / grid) * grid
        val n = ceil(bounds.north / grid) * grid
        val e = ceil(bounds.east / grid) * grid
        return "lm:${formatRounded(s, 2)},${formatRounded(w, 2)},${formatRounded(n, 2)},${formatRounded(e, 2)}"
    }

    private fun lookupLandmarkCache(key: String): List<Location>? = synchronized(landmarkCache) {
        val now = clock.millis()
        landmarkCache.values.removeIf { it.expiresAt <= now }
        landmarkCache[key]?.results
    }

    private fun storeLandmarkCache(key: String, results: List<Location>) = synchronized(landmarkCache) {
        val ttlMillis = if (results.isNotEmpty()) POSITIVE_CACHE_TTL_MILLIS else EMPTY_LANDMARK_CACHE_TTL_MILLIS
        landmarkCache[key] = LandmarkCacheEntry(results, clock.millis() + ttlMillis)
        if (landmarkCache.size > MAX_LANDMARK_CACHE_ENTRIES) {
            landmarkCache.remove(landmarkCache.keys.first())
        }
    }

    private suspend fun resolve(
        name: String,
        point: Coordinates?,
        wikidataId: String?,
        wikipediaTag: String?,
        commonsHint: String?,
    ): EnrichmentResult? {
        val taggedWiki = PlaceTagParser.splitWikipediaTag(wikipediaTag)
        var resolvedWikidataId = wikidataId
        var wikidataInfo: WikidataInfo? = null
        var pageInfo: WikiPageInfo? = null

        var prefetchedCommonsImage: CommonsImageInfo? = null
        if (taggedWiki != null && taggedWiki.first == "en") {
            val (wikiRes, hintImg) = coroutineScope {
                val wikiDeferred = async { fetchWikipediaByTitle("en", taggedWiki.second) }
                val commonsDeferred = commonsHint?.let { async { fetchCommonsImage(it) } }
                wikiDeferred.await() to commonsDeferred?.await()
            }
            pageInfo = wikiRes
            prefetchedCommonsImage = hintImg
            if (resolvedWikidataId == null) resolvedWikidataId = pageInfo?.wikidataId
        } else if (resolvedWikidataId != null) {
            wikidataInfo = fetchWikidataEntity(resolvedWikidataId)
            val target = wikidataInfo?.enwikiTitle?.let { "en" to it }
                ?: taggedWiki
                ?: wikidataInfo?.fallbackTitle
            val wdImageFile = wikidataInfo?.imageFile?.takeIf { PlaceTagParser.isLikelyPhotoFilename(it) }
            val (wikiRes, wdImg) = coroutineScope {
                val wikiDeferred = target?.let { async { fetchWikipediaByTitle(it.first, it.second) } }
                val imgDeferred = wdImageFile?.let { async { fetchCommonsImage(it) } }
                wikiDeferred?.await() to imgDeferred?.await()
            }
            pageInfo = wikiRes
            prefetchedCommonsImage = wdImg
        } else if (taggedWiki != null) {
            pageInfo = fetchWikipediaByTitle(taggedWiki.first, taggedWiki.second)
            resolvedWikidataId = pageInfo?.wikidataId
        } else if (point != null && name.isNotBlank()) {
            val (searchMatch, geoMatch) = coroutineScope {
                val searchDeferred = async { fetchWikipediaBySearch(name, point) }
                val geoDeferred = async { fetchWikipediaByGeoSearch(name, point) }
                searchDeferred.await() to geoDeferred.await()
            }
            pageInfo = searchMatch ?: geoMatch
            resolvedWikidataId = pageInfo?.wikidataId
        }

        val imageCandidate = pageInfo?.pageImage?.takeIf { PlaceTagParser.isLikelyPhotoFilename(it) }
            ?: wikidataInfo?.imageFile?.takeIf { PlaceTagParser.isLikelyPhotoFilename(it) }
            ?: commonsHint

        var commonsImage = if (
            prefetchedCommonsImage != null &&
            (
                imageCandidate == null ||
                    imageCandidate.equals(wikidataInfo?.imageFile, ignoreCase = true) ||
                    imageCandidate.equals(commonsHint, ignoreCase = true)
                )
        ) {
            prefetchedCommonsImage
        } else {
            val hasFastThumb = pageInfo?.thumbnailUrl?.let(::isAllowedImageUrl) == true
            imageCandidate?.let { fetchCommonsImage(it, fastFallback = hasFastThumb) } ?: prefetchedCommonsImage
        }
        if (imageCandidate == null && resolvedWikidataId != null && wikidataInfo == null) {
            wikidataInfo = fetchWikidataEntity(resolvedWikidataId)
            commonsImage = wikidataInfo?.imageFile
                ?.takeIf { PlaceTagParser.isLikelyPhotoFilename(it) }
                ?.let { fetchCommonsImage(it) }
        }

        val fallbackThumb = if (commonsImage == null) {
            pageInfo?.thumbnailUrl?.takeIf(::isAllowedImageUrl)
        } else {
            null
        }
        val imageUrl = commonsImage?.imageUrl ?: fallbackThumb
        val imageAttribution = when {
            commonsImage != null -> commonsImage.attribution
            fallbackThumb != null -> "Wikimedia Commons"
            else -> null
        }
        val imageLicense = commonsImage?.license
        val imageSourceUrl = commonsImage?.sourceUrl
            ?: pageInfo?.pageImage?.takeIf { fallbackThumb != null }?.let {
                "https://commons.wikimedia.org/wiki/File:${it.replace(' ', '_')}"
            }

        val summary = pageInfo?.summary ?: wikidataInfo?.description
        val wikipediaUrl = pageInfo?.wikipediaUrl

        if (summary == null && imageUrl == null && wikipediaUrl == null) return null

        val enrichment = PlaceEnrichment(
            summary = summary,
            imageUrl = imageUrl,
            imageAttribution = imageAttribution,
            imageLicense = imageLicense,
            imageSourceUrl = imageSourceUrl,
            wikipediaUrl = wikipediaUrl,
            wikidataId = resolvedWikidataId,
        )

        val attribution = buildList {
            if (pageInfo != null) add("Wikipedia")
            if (imageUrl != null) add("Wikimedia Commons")
            if (pageInfo == null && wikidataInfo != null) add("Wikidata")
        }
        return EnrichmentResult(enrichment, attribution)
    }

    private suspend fun fetchWikidataEntity(wikidataId: String): WikidataInfo? {
        val response = safeGet(
            endpoint = endpoints.wikidataEndpoint,
            path = "/w/api.php",
            params = mapOf(
                "action" to "wbgetentities",
                "ids" to wikidataId,
                "props" to "sitelinks|claims|descriptions",
                "languages" to "en",
                "format" to "json",
            ),
        ) ?: return null

        val entity = response.obj("entities")?.obj(wikidataId) ?: return null
        val sitelinks = entity.obj("sitelinks")
        val enwikiTitle = cleanText(sitelinks?.obj("enwiki")?.str("title"), 240)
        val fallbackTitle = if (enwikiTitle == null && sitelinks != null) {
            sitelinks.entries.firstNotNullOfOrNull { (siteKey, raw) ->
                if (!siteKey.endsWith("wiki") || siteKey == "commonswiki" || siteKey.length !in 6..7) return@firstNotNullOfOrNull null
                val lang = siteKey.removeSuffix("wiki")
                val title = cleanText((raw as? JsonObject)?.str("title"), 240) ?: return@firstNotNullOfOrNull null
                lang to title
            }
        } else {
            null
        }

        val p18 = entity.obj("claims")
            ?.arr("P18")
            ?.firstOrNull()
            ?.let { it as? JsonObject }
            ?.obj("mainsnak")
            ?.obj("datavalue")
            ?.str("value")
            ?.let { PlaceTagParser.normalizeCommonsFile(it) }

        val description = cleanText(
            entity.obj("descriptions")?.obj("en")?.str("value")?.replaceFirstChar { it.titlecase(Locale.ROOT) },
            1000,
        )

        return WikidataInfo(
            enwikiTitle = enwikiTitle,
            fallbackTitle = fallbackTitle,
            imageFile = p18,
            description = description,
        )
    }

    private suspend fun fetchWikipediaByTitle(lang: String, title: String): WikiPageInfo? {
        val response = safeGet(
            endpoint = endpoints.wikipediaEndpointForLanguage(lang),
            path = "/w/api.php",
            params = mapOf(
                "action" to "query",
                "titles" to title,
                "prop" to "extracts|pageimages|info|pageprops",
                "exintro" to "1",
                "explaintext" to "1",
                "exsentences" to "3",
                "piprop" to "thumbnail|name",
                "pithumbsize" to "640",
                "inprop" to "url",
                "ppprop" to "wikibase_item",
                "redirects" to "1",
                "format" to "json",
            ),
        ) ?: return null

        return parseWikiPages(response).firstOrNull()
    }

    private suspend fun fetchWikipediaBySearch(placeName: String, point: Coordinates): WikiPageInfo? {
        val response = safeGet(
            endpoint = endpoints.wikipediaEndpoint,
            path = "/w/api.php",
            params = mapOf(
                "action" to "query",
                "generator" to "search",
                "gsrsearch" to placeName,
                "gsrlimit" to "6",
                "prop" to "extracts|pageimages|info|pageprops|coordinates",
                "exintro" to "1",
                "explaintext" to "1",
                "exsentences" to "3",
                "piprop" to "thumbnail|name",
                "pithumbsize" to "640",
                "inprop" to "url",
                "ppprop" to "wikibase_item",
                "format" to "json",
            ),
        ) ?: return null

        val candidates = parseWikiPages(response).filterNot { isNonPlaceArticleTitle(it.title) }
        val normalizedTarget = normalizeForMatch(placeName)

        val strongMatch = candidates
            .mapNotNull { page ->
                val coords = page.coordinates ?: return@mapNotNull null
                val distance = haversineMeters(point, coords)
                if (distance > MAX_SEARCH_MATCH_DISTANCE_METERS) return@mapNotNull null
                if (!matchesLandmarkName(placeName, page.title)) return@mapNotNull null
                val exactPenalty = if (normalizeForMatch(page.title) == normalizedTarget) 0.0 else 10_000.0
                page to (exactPenalty + distance)
            }
            .minByOrNull { it.second }
            ?.first
        if (strongMatch != null) return strongMatch

        // Alias / acronym fallback (for example "MoMA" -> "Museum of Modern Art") when tightly co-located.
        return candidates
            .mapNotNull { page ->
                val coords = page.coordinates ?: return@mapNotNull null
                val distance = haversineMeters(point, coords)
                if (distance > MAX_ALIAS_MATCH_DISTANCE_METERS) return@mapNotNull null
                page to distance
            }
            .minByOrNull { it.second }
            ?.first
    }

    private suspend fun fetchWikipediaByGeoSearch(placeName: String, point: Coordinates): WikiPageInfo? {
        val response = safeGet(
            endpoint = endpoints.wikipediaEndpoint,
            path = "/w/api.php",
            params = mapOf(
                "action" to "query",
                "generator" to "geosearch",
                "ggscoord" to "${formatRounded(point.latitude, 4)}|${formatRounded(point.longitude, 4)}",
                "ggsradius" to "250",
                "ggslimit" to "6",
                "prop" to "extracts|pageimages|info|pageprops",
                "exintro" to "1",
                "explaintext" to "1",
                "exsentences" to "3",
                "piprop" to "thumbnail|name",
                "pithumbsize" to "640",
                "inprop" to "url",
                "ppprop" to "wikibase_item",
                "format" to "json",
            ),
        ) ?: return null

        return parseWikiPages(response)
            .filterNot { isNonPlaceArticleTitle(it.title) }
            .firstOrNull { candidate ->
                matchesLandmarkName(placeName, candidate.title)
            }
    }

    private fun parseWikiPages(response: JsonObject, requireContent: Boolean = true): List<WikiPageInfo> {
        val pages = response.obj("query")?.obj("pages") ?: return emptyList()
        return pages.values.mapNotNull { raw ->
            val page = raw as? JsonObject ?: return@mapNotNull null
            if (page["missing"] != null) return@mapNotNull null
            val title = cleanText(page.str("title"), 240) ?: return@mapNotNull null
            val extract = cleanSummary(page.str("extract"))
            val fullUrl = PlaceTagParser.normalizeWebsite(page.str("fullurl"))
            val wikidataId = PlaceTagParser.normalizeWikidataId(page.obj("pageprops")?.str("wikibase_item"))
            val pageImage = cleanText(page.str("pageimage"), 300)?.let { PlaceTagParser.normalizeCommonsFile(it) }
            val thumb = page.obj("thumbnail")?.str("source")?.takeIf(::isAllowedImageUrl)
            val coordsObj = page.arr("coordinates")?.firstOrNull() as? JsonObject
            val lat = (coordsObj?.get("lat") as? JsonPrimitive)?.doubleOrNull
            val lon = (coordsObj?.get("lon") as? JsonPrimitive)?.doubleOrNull
            val coords = if (lat != null && lon != null && Coordinates(lat, lon).isValid()) {
                Coordinates(lat, lon)
            } else {
                null
            }
            if (requireContent && extract == null && thumb == null && pageImage == null) return@mapNotNull null
            WikiPageInfo(
                title = title,
                summary = extract,
                wikipediaUrl = fullUrl,
                wikidataId = wikidataId,
                pageImage = pageImage,
                thumbnailUrl = thumb,
                coordinates = coords,
            )
        }
    }

    private suspend fun fetchCommonsImage(filename: String, fastFallback: Boolean = false): CommonsImageInfo? {
        val normalized = PlaceTagParser.normalizeCommonsFile(filename) ?: return null
        val response = safeGet(
            endpoint = endpoints.commonsEndpoint,
            path = "/w/api.php",
            params = mapOf(
                "action" to "query",
                "titles" to "File:$normalized",
                "prop" to "imageinfo",
                "iiprop" to "url|extmetadata|mime",
                "iiurlwidth" to "640",
                "redirects" to "1",
                "format" to "json",
            ),
            timeoutMillis = if (fastFallback) COMMONS_FAST_TIMEOUT_MILLIS else WIKIMEDIA_TIMEOUT_MILLIS,
        ) ?: return null

        val pages = response.obj("query")?.obj("pages") ?: return null
        val page = pages.values.firstOrNull() as? JsonObject ?: return null
        if (page["missing"] != null) return null
        val info = page.arr("imageinfo")?.firstOrNull() as? JsonObject ?: return null
        val mime = info.str("mime")?.lowercase(Locale.ROOT)
        if (mime != null && mime !in ALLOWED_IMAGE_MIMES) return null

        val imageUrl = (info.str("thumburl") ?: info.str("url"))?.takeIf(::isAllowedImageUrl) ?: return null
        val sourceUrl = PlaceTagParser.normalizeWebsite(info.str("descriptionurl"))
        val ext = info.obj("extmetadata")
        val artist = stripHtml(ext?.obj("Artist")?.str("value"))?.take(160)
        val license = stripHtml(ext?.obj("LicenseShortName")?.str("value"))?.take(120)
        val attribution = if (!artist.isNullOrBlank()) {
            "$artist / Wikimedia Commons".take(300)
        } else {
            "Wikimedia Commons"
        }
        return CommonsImageInfo(
            imageUrl = imageUrl,
            attribution = attribution,
            license = license,
            sourceUrl = sourceUrl,
        )
    }

    private suspend fun safeGet(
        endpoint: ProviderEndpoint,
        path: String,
        params: Map<String, String>,
        timeoutMillis: Long = WIKIMEDIA_TIMEOUT_MILLIS,
    ): JsonObject? = try {
        http.get(
            endpoint = endpoint,
            path = path,
            params = params,
            cacheable = true,
            timeoutMillisOverride = timeoutMillis,
        )
    } catch (_: Exception) {
        null
    }

    private fun isAllowedImageUrl(raw: String): Boolean {
        val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (raw.length > 2048 || raw.any(Char::isISOControl)) return false
        if (scheme == "https" && (host == "upload.wikimedia.org" || host == "thumb.wikimedia.org")) return true
        if (allowLoopbackImages && (scheme == "http" || scheme == "https") && (host == "127.0.0.1" || host == "localhost")) {
            return true
        }
        return false
    }

    private fun mergeEnrichment(base: PlaceEnrichment?, incoming: PlaceEnrichment): PlaceEnrichment {
        if (base == null) return incoming
        return PlaceEnrichment(
            summary = incoming.summary ?: base.summary,
            imageUrl = incoming.imageUrl ?: base.imageUrl,
            imageAttribution = incoming.imageAttribution ?: base.imageAttribution,
            imageLicense = incoming.imageLicense ?: base.imageLicense,
            imageSourceUrl = incoming.imageSourceUrl ?: base.imageSourceUrl,
            wikipediaUrl = incoming.wikipediaUrl ?: base.wikipediaUrl,
            wikidataId = incoming.wikidataId ?: base.wikidataId,
            website = base.website ?: incoming.website,
            phone = base.phone ?: incoming.phone,
            openingHours = base.openingHours ?: incoming.openingHours,
            cuisine = base.cuisine ?: incoming.cuisine,
            fee = base.fee ?: incoming.fee,
            wheelchair = base.wheelchair ?: incoming.wheelchair,
        )
    }

    private fun buildCacheKey(
        wikidataId: String?,
        wikipediaTag: String?,
        commonsHint: String?,
        name: String,
        point: Coordinates?,
    ): String = when {
        wikidataId != null -> "wd:$wikidataId|c:${commonsHint.orEmpty()}"
        wikipediaTag != null -> "wp:$wikipediaTag|c:${commonsHint.orEmpty()}"
        point != null -> "geo:${formatRounded(point.latitude, 3)},${formatRounded(point.longitude, 3)}|${normalizeForMatch(name)}|c:${commonsHint.orEmpty()}"
        else -> "name:${normalizeForMatch(name)}|c:${commonsHint.orEmpty()}"
    }

    private fun lookupCache(key: String): CacheEntry? = synchronized(cache) {
        val now = clock.millis()
        cache.values.removeIf { it.expiresAt <= now }
        cache[key]
    }

    private fun storeCache(key: String, value: EnrichmentResult?) = synchronized(cache) {
        val ttlMillis = if (value != null) POSITIVE_CACHE_TTL_MILLIS else NEGATIVE_CACHE_TTL_MILLIS
        cache[key] = CacheEntry(value, clock.millis() + ttlMillis)
        if (cache.size > MAX_CACHE_ENTRIES) {
            cache.remove(cache.keys.first())
        }
    }

    companion object {
        private const val WIKIMEDIA_TIMEOUT_MILLIS = 3_500L
        private const val WIKIMEDIA_BATCH_TIMEOUT_MILLIS = 5_000L
        private const val COMMONS_FAST_TIMEOUT_MILLIS = 1_500L
        private const val POSITIVE_CACHE_TTL_MILLIS = 6 * 60 * 60 * 1_000L
        private const val NEGATIVE_CACHE_TTL_MILLIS = 10 * 60 * 1_000L
        private const val EMPTY_LANDMARK_CACHE_TTL_MILLIS = 2 * 60 * 1_000L
        private const val MAX_CACHE_ENTRIES = 256
        private const val MAX_LANDMARK_CACHE_ENTRIES = 128
        private const val MAX_DISCOVERED_LANDMARKS = 24
        private const val MAX_WIKIDATA_RANK_CANDIDATES = 150
        private const val MAX_LANDMARK_INSPECTION_POOL = 36
        private const val MAX_P18_FALLBACK_FETCHES = 6
        private const val MAX_LANDMARK_COORD_DRIFT_METERS = 5_000.0
        private const val MAX_SEARCH_MATCH_DISTANCE_METERS = 2_000.0
        private const val MAX_ALIAS_MATCH_DISTANCE_METERS = 250.0
        private val ALLOWED_IMAGE_MIMES = setOf("image/jpeg", "image/png", "image/webp")
        private val BROADCAST_CALLSIGN_REGEX = Regex("^[KW][A-Z]{2,3}(?:-(?:FM|AM|TV|LD|DT|CD|LP))?$")
        private val NON_PLACE_TITLE_KEYWORDS = setOf(
            "shooting",
            "crash",
            "fire",
            "murder",
            "attack",
            "bombing",
            "massacre",
            "disaster",
            "collapse",
            "riot",
            "protest",
            "election",
            "siege",
            "battle",
        )
        private val NON_LANDMARK_DESCRIPTION_FRAGMENTS = listOf(
            "wikimedia disambiguation",
            "disambiguation page",
            "politician",
            "president of",
            "prime minister",
            "monarch",
            "actor",
            "actress",
            "singer",
            "musician",
            "writer",
            "painter",
            "sculptor",
            "architect",
            "businessperson",
            "footballer",
            "athlete",
            "television series",
            "television station",
            "television network",
            "radio station",
            "newspaper",
            "magazine",
            "video game",
            "studio album",
            "feature film",
            "documentary film",
            "species of",
            "genus of",
            "chemical compound",
            "historical event",
            "armed conflict",
            "terrorist attack",
            "protest movement",
            "political party",
            "record label",
            "multinational corporation",
            "public company",
            "airline",
        )
        private val ADMIN_AREA_DESCRIPTION_FRAGMENTS = listOf(
            "neighborhood in",
            "neighbourhood in",
            "neighborhood of",
            "neighbourhood of",
            "borough of",
            "borough in",
            "municipality in",
            "municipality of",
            "city in",
            "city of",
            "capital and",
            "capital of",
            "district of",
            "district in",
            "suburb of",
            "suburb in",
            "administrative division",
            "human settlement",
            "historic district",
        )

        internal fun isNonLandmarkDescription(description: String?, allowSquare: Boolean = false): Boolean {
            val lower = description?.trim()?.lowercase(Locale.ROOT) ?: return false
            if (NON_LANDMARK_DESCRIPTION_FRAGMENTS.any { it in lower }) return true
            if (!allowSquare && ADMIN_AREA_DESCRIPTION_FRAGMENTS.any { it in lower }) return true
            return false
        }

        internal fun chooseLandmarkDisplayName(wikidataLabel: String?, osmName: String): String {
            val cleanedLabel = wikidataLabel?.trim()?.takeIf { it.isNotEmpty() && it.length <= 54 }
            val chosen = cleanedLabel ?: osmName.trim()
            return chosen.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
            }
        }

        private fun normalizeFilenameKey(raw: String): String {
            val trimmed = raw.trim()
            val withoutPrefix = when {
                trimmed.startsWith("File:", ignoreCase = true) -> trimmed.substring(5)
                trimmed.startsWith("Image:", ignoreCase = true) -> trimmed.substring(6)
                else -> trimmed
            }
            return withoutPrefix.trim().replace('_', ' ').lowercase(Locale.ROOT)
        }

        internal fun isNonPlaceArticleTitle(title: String): Boolean {
            val trimmed = title.trim()
            if (BROADCAST_CALLSIGN_REGEX.matches(trimmed)) return true
            val lower = trimmed.lowercase(Locale.ROOT)
            if (lower.startsWith("list of ")) return true
            val tokens = normalizeForMatch(trimmed).split(' ')
            return tokens.any { it in NON_PLACE_TITLE_KEYWORDS }
        }

        private fun haversineMeters(a: Coordinates, b: Coordinates): Double {
            val earthRadius = 6_371_000.0
            val dLat = Math.toRadians(b.latitude - a.latitude)
            val dLon = Math.toRadians(b.longitude - a.longitude)
            val lat1 = Math.toRadians(a.latitude)
            val lat2 = Math.toRadians(b.latitude)
            val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
            return 2 * earthRadius * asin(sqrt(h.coerceIn(0.0, 1.0)))
        }
        private val HTML_TAG_REGEX = Regex("<[^>]+>")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val PARENTHETICAL_REGEX = Regex("\\s*\\([^)]*\\)")
        private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
        private val STOP_WORDS = setOf(
            "the",
            "of",
            "and",
            "in",
            "at",
            "to",
            "de",
            "da",
            "do",
            "dos",
            "das",
            "la",
            "le",
            "les",
            "du",
            "des",
            "di",
            "del",
            "della",
            "el",
            "los",
            "las",
            "der",
            "die",
            "st",
            "saint",
            "san",
            "santa",
        )
        private val GENERIC_PLACE_WORDS = setOf(
            "museum",
            "church",
            "cathedral",
            "basilica",
            "chapel",
            "palace",
            "castle",
            "tower",
            "park",
            "garden",
            "square",
            "plaza",
            "bridge",
            "station",
            "hotel",
            "cafe",
            "restaurant",
            "bar",
            "market",
            "street",
            "avenue",
            "road",
            "building",
            "center",
            "centre",
            "temple",
            "shrine",
            "monument",
            "memorial",
            "gallery",
            "theater",
            "theatre",
        )

        internal fun matchesLandmarkName(placeName: String, wikiTitle: String): Boolean {
            val normPlace = normalizeForMatch(placeName)
            val normWikiFull = normalizeForMatch(wikiTitle)
            val normWikiBase = normalizeForMatch(wikiTitle.replace(PARENTHETICAL_REGEX, ""))
            if (normPlace.isEmpty() || normWikiBase.isEmpty()) return false
            if (normPlace == normWikiFull || normPlace == normWikiBase) return true

            val placeTokens = significantTokens(normPlace)
            val wikiTokens = significantTokens(normWikiBase)
            if (placeTokens.isEmpty() || wikiTokens.isEmpty()) return false

            val shared = placeTokens.intersect(wikiTokens)
            if (shared.isEmpty()) return false

            val distinctiveShared = shared.filterNot { it in GENERIC_PLACE_WORDS }
            if (distinctiveShared.isEmpty()) return false

            val smallerSize = minOf(placeTokens.size, wikiTokens.size)
            val largerSize = maxOf(placeTokens.size, wikiTokens.size)
            val containment = shared.size.toDouble() / smallerSize.toDouble()
            val jaccard = shared.size.toDouble() / (placeTokens.size + wikiTokens.size - shared.size).toDouble()

            if (containment >= 1.0 && (smallerSize >= 2 || distinctiveShared.any { it.length >= 5 }) && largerSize <= smallerSize + 2) {
                return true
            }
            return jaccard >= 0.65 && distinctiveShared.isNotEmpty()
        }

        internal fun normalizeForMatch(raw: String): String {
            val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
            val stripped = buildString(decomposed.length) {
                for (ch in decomposed) {
                    if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) {
                        append(ch.lowercaseChar())
                    }
                }
            }
            return stripped.replace(NON_ALNUM_REGEX, " ").trim()
        }

        private fun significantTokens(normalized: String): Set<String> = normalized.split(' ')
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .toSet()

        internal fun stripHtml(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val unescaped = raw
                .replace(HTML_TAG_REGEX, " ")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&apos;", "'")
                .replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace(WHITESPACE_REGEX, " ")
            return cleanText(unescaped, 300)
        }

        internal fun cleanSummary(raw: String?): String? {
            val cleaned = cleanText(raw?.replace(WHITESPACE_REGEX, " "), 1000) ?: return null
            if (cleaned.length < 16) return null
            return cleaned
        }
    }
}

private fun JsonObject.obj(key: String) = this[key] as? JsonObject
private fun JsonObject.arr(key: String) = this[key] as? JsonArray
private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
