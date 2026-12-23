package app.illuc.android.util

import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

data class TimeZoneEntry(
    val id: String,
    val city: String,
    val countryCode: String,
    val country: String,
    val regionComment: String,
    val aliases: List<String>,
    val popularityRank: Int,
) {
    val displayTitle: String
        get() = when {
            id == "UTC" -> "UTC"
            country.isNotBlank() && !city.equals(country, ignoreCase = true) -> "$city, $country"
            else -> city
        }

    val displaySubtitle: String
        get() = buildString {
            append(id)
            val conciseRegion = conciseRegionLabel(regionComment, city, country)
            if (conciseRegion != null) {
                append(" · ")
                append(conciseRegion)
            }
        }

    companion object {
        private fun conciseRegionLabel(comment: String, city: String, country: String): String? {
            val trimmed = comment.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed.equals(city, ignoreCase = true) || trimmed.equals(country, ignoreCase = true)) {
                return null
            }
            if (trimmed.length > 36) {
                val beforeParen = trimmed.substringBefore(" (").trim()
                return beforeParen.takeIf { it.isNotEmpty() && it.length <= 36 }
            }
            return trimmed
        }
    }
}

data class ResolvedTimeZoneOption(
    val entry: TimeZoneEntry,
    val utcOffsetLabel: String,
    val abbreviation: String?,
    val offsetSeconds: Int,
) {
    val badgeText: String
        get() = if (abbreviation != null) "$abbreviation · $utcOffsetLabel" else utcOffsetLabel

    val fieldSecondaryText: String
        get() = buildString {
            append(entry.id)
            append(" · ")
            append(utcOffsetLabel)
            if (abbreviation != null) {
                append(" (")
                append(abbreviation)
                append(")")
            }
        }
}

object TimeZoneCatalog {
    private val combiningMarksRegex = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val nameSplitRegex = Regex("[^a-z0-9]+")
    private val querySplitRegex = Regex("[^a-z0-9+:-]+")
    private val hyphenNotOffsetRegex = Regex("-(?!\\d)")
    private val abbreviationFormatter = DateTimeFormatter.ofPattern("zzz", Locale.US)

    private val availableZoneIds: Set<String> by lazy {
        ZoneId.getAvailableZoneIds()
    }

    private val popularRankById: Map<String, Int> by lazy {
        TimeZoneCatalogData.popularZoneIds.withIndex().associate { (index, id) ->
            id to (TimeZoneCatalogData.popularZoneIds.size - index)
        }
    }

    private val zoneCountByCountry: Map<String, Int> by lazy {
        entries.groupingBy { it.countryCode }.eachCount()
    }

    private data class IndexedEntry(
        val entry: TimeZoneEntry,
        val idLower: String,
        val idSegments: List<String>,
        val cityFolded: String,
        val cityWords: List<String>,
        val countryFolded: String,
        val countryWords: List<String>,
        val countryCodeLower: String,
        val aliasesFolded: List<String>,
        val aliasWords: List<String>,
        val regionFolded: String,
        val regionWords: List<String>,
    )

    val entries: List<TimeZoneEntry> by lazy {
        val available = availableZoneIds
        val seenIds = linkedSetOf<String>()
        val result = mutableListOf<TimeZoneEntry>()

        for (raw in TimeZoneCatalogData.records) {
            val resolvedId = when {
                raw.id in available -> raw.id
                raw.id == "Europe/Kyiv" && "Europe/Kiev" in available -> "Europe/Kiev"
                else -> continue
            }
            if (!seenIds.add(resolvedId)) continue

            val combinedAliases = buildList {
                TimeZoneCatalogData.zoneAliases[raw.id]?.let { addAll(it) }
                if (raw.countryCode.isNotEmpty()) {
                    TimeZoneCatalogData.countryAliases[raw.countryCode]?.let { addAll(it) }
                }
            }.distinct()

            result.add(
                TimeZoneEntry(
                    id = resolvedId,
                    city = raw.city,
                    countryCode = raw.countryCode,
                    country = raw.country,
                    regionComment = raw.regionComment,
                    aliases = combinedAliases,
                    popularityRank = popularRankById[resolvedId] ?: 0,
                ),
            )
        }
        result
    }

    private val entriesById: Map<String, TimeZoneEntry> by lazy {
        entries.associateBy { it.id }
    }

    private val entriesByLowerId: Map<String, TimeZoneEntry> by lazy {
        entries.associateBy { it.id.lowercase(Locale.ROOT) }
    }

    private val indexedEntries: List<IndexedEntry> by lazy {
        entries.map { entry ->
            val cityFolded = foldForSearch(entry.city)
            val countryFolded = foldForSearch(entry.country)
            val regionFolded = foldForSearch(entry.regionComment)
            val aliasesFolded = entry.aliases.map { foldForSearch(it) }.filter { it.isNotEmpty() }
            IndexedEntry(
                entry = entry,
                idLower = entry.id.lowercase(Locale.ROOT),
                idSegments = entry.id.split('/').map { foldForSearch(it.replace('_', ' ')) },
                cityFolded = cityFolded,
                cityWords = splitNameWords(cityFolded),
                countryFolded = countryFolded,
                countryWords = splitNameWords(countryFolded),
                countryCodeLower = entry.countryCode.lowercase(Locale.ROOT),
                aliasesFolded = aliasesFolded,
                aliasWords = aliasesFolded.flatMap { splitNameWords(it) }.distinct(),
                regionFolded = regionFolded,
                regionWords = splitNameWords(regionFolded),
            )
        }
    }

    private val defaultOrderedEntries: List<TimeZoneEntry> by lazy {
        entries.sortedWith(
            compareByDescending<TimeZoneEntry> { it.popularityRank }
                .thenBy { it.city.lowercase(Locale.ROOT) }
                .thenBy { it.country.lowercase(Locale.ROOT) },
        )
    }

    fun isValidIanaTimeZone(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        return trimmed in availableZoneIds
    }

    fun canonicalizeTimeZoneId(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val redirected = TimeZoneCatalogData.legacyZoneRedirects[trimmed] ?: trimmed
        if (redirected in availableZoneIds) return redirected
        if (trimmed in availableZoneIds) return trimmed
        return null
    }

    fun defaultDeviceTimeZoneId(systemZone: ZoneId = ZoneId.systemDefault()): String {
        return canonicalizeTimeZoneId(systemZone.id)
            ?: if ("UTC" in availableZoneIds) "UTC" else systemZone.id
    }

    fun findById(rawId: String?): TimeZoneEntry? {
        val trimmed = rawId?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        entriesById[trimmed]?.let { return it }
        entriesByLowerId[trimmed.lowercase(Locale.ROOT)]?.let { return it }

        val redirected = TimeZoneCatalogData.legacyZoneRedirects[trimmed]
        if (redirected != null) {
            entriesById[redirected]?.let { return it }
        }

        if (trimmed in availableZoneIds) {
            val slash = trimmed.lastIndexOf('/')
            val city = if (slash >= 0 && slash < trimmed.length - 1) {
                trimmed.substring(slash + 1).replace('_', ' ')
            } else {
                trimmed
            }
            return TimeZoneEntry(
                id = trimmed,
                city = city,
                countryCode = "",
                country = "",
                regionComment = "",
                aliases = emptyList(),
                popularityRank = 0,
            )
        }
        return null
    }

    fun resolveOption(
        rawId: String?,
        referenceDate: LocalDate? = null,
    ): ResolvedTimeZoneOption? {
        val entry = findById(rawId) ?: return null
        return resolveEntry(entry, referenceDate ?: LocalDate.now())
    }

    fun formatDisplayLabel(rawId: String?): String? {
        val trimmed = rawId?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return findById(trimmed)?.displayTitle ?: DateTimeFormatting.shortZoneLabel(trimmed)
    }

    fun formatCompactLabel(
        rawId: String?,
        referenceDate: LocalDate? = null,
    ): String? {
        val resolved = resolveOption(rawId, referenceDate) ?: return null
        return "${resolved.entry.displayTitle} (${resolved.utcOffsetLabel})"
    }

    fun search(
        query: String,
        referenceDate: LocalDate? = null,
        limit: Int = 100,
    ): List<ResolvedTimeZoneOption> {
        val effectiveDate = referenceDate ?: LocalDate.now()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return defaultOrderedEntries
                .take(limit)
                .map { resolveEntry(it, effectiveDate) }
        }

        val queryLower = trimmed.lowercase(Locale.ROOT)
        val redirectedTarget = TimeZoneCatalogData.legacyZoneRedirects.entries
            .firstOrNull { it.key.equals(trimmed, ignoreCase = true) }
            ?.value

        val queryFolded = foldForSearch(trimmed)
        val tokens = splitWords(queryFolded)
        if (tokens.isEmpty()) {
            return defaultOrderedEntries
                .take(limit)
                .map { resolveEntry(it, effectiveDate) }
        }

        val scored = ArrayList<Pair<Int, ResolvedTimeZoneOption>>(64)
        for (indexed in indexedEntries) {
            val resolved = resolveEntry(indexed.entry, effectiveDate)
            val score = scoreEntry(
                indexed = indexed,
                resolved = resolved,
                queryLower = queryLower,
                queryFolded = queryFolded,
                tokens = tokens,
                redirectedTarget = redirectedTarget,
            )
            if (score > 0) {
                scored.add(score to resolved)
            }
        }

        scored.sortWith(
            compareByDescending<Pair<Int, ResolvedTimeZoneOption>> { it.first }
                .thenByDescending { it.second.entry.popularityRank }
                .thenBy { it.second.entry.city.lowercase(Locale.ROOT) },
        )

        return scored.take(limit).map { it.second }
    }

    private fun scoreEntry(
        indexed: IndexedEntry,
        resolved: ResolvedTimeZoneOption,
        queryLower: String,
        queryFolded: String,
        tokens: List<String>,
        redirectedTarget: String?,
    ): Int {
        val offsetTokens = buildOffsetSearchTokens(resolved)
        val abbrLower = resolved.abbreviation?.lowercase(Locale.ROOT)

        var totalScore = 0
        var matchedCountryDirect = false

        for (token in tokens) {
            val tokenScore = scoreToken(
                indexed = indexed,
                token = token,
                abbrLower = abbrLower,
                offsetTokens = offsetTokens,
            )
            if (tokenScore <= 0) {
                return 0
            }
            if (indexed.countryFolded.startsWith(token) || indexed.countryCodeLower == token) {
                matchedCountryDirect = true
            }
            totalScore += tokenScore
        }

        // Full-query exact bonuses keep exact city, country, alias, or IANA IDs at #1.
        if (indexed.idLower == queryLower || (redirectedTarget != null && indexed.entry.id == redirectedTarget)) {
            totalScore += 400
        } else if (indexed.cityFolded == queryFolded) {
            totalScore += 320
        } else if (indexed.countryFolded == queryFolded) {
            totalScore += 300
        } else if (indexed.aliasesFolded.any { it == queryFolded }) {
            totalScore += 280
        } else if (indexed.cityFolded.startsWith(queryFolded)) {
            totalScore += 180
        } else if (indexed.countryFolded.startsWith(queryFolded)) {
            totalScore += 170
        } else if (indexed.aliasesFolded.any { it.startsWith(queryFolded) }) {
            totalScore += 140
        }

        // Prefer single-zone countries (e.g. Poland -> Europe/Warsaw) when querying by country.
        if (matchedCountryDirect && zoneCountByCountry[indexed.entry.countryCode] == 1) {
            totalScore += 35
        }

        // Tie-breaker bonus for major travel hubs within multi-zone countries.
        totalScore += indexed.entry.popularityRank
        return totalScore
    }

    private fun scoreToken(
        indexed: IndexedEntry,
        token: String,
        abbrLower: String?,
        offsetTokens: List<String>,
    ): Int {
        var best = 0

        if (indexed.idLower == token) {
            best = maxOf(best, 1000)
        }
        if (indexed.cityFolded == token) {
            best = maxOf(best, 980)
        }
        if (indexed.countryFolded == token) {
            best = maxOf(best, 960)
        }
        if (indexed.aliasesFolded.any { it == token }) {
            best = maxOf(best, 930)
        }
        if (token.length == 2 && indexed.countryCodeLower == token) {
            best = maxOf(best, 900)
        }
        if (indexed.cityFolded.startsWith(token)) {
            best = maxOf(best, 880)
        }
        if (indexed.countryFolded.startsWith(token)) {
            best = maxOf(best, 860)
        }
        if (indexed.aliasesFolded.any { it.startsWith(token) }) {
            best = maxOf(best, 800)
        }
        if (indexed.cityWords.any { it.startsWith(token) }) {
            best = maxOf(best, 760)
        }
        if (indexed.countryWords.any { it.startsWith(token) }) {
            best = maxOf(best, 700)
        }
        if (indexed.aliasWords.any { it.startsWith(token) }) {
            best = maxOf(best, 680)
        }
        if (indexed.idSegments.any { it.startsWith(token) } || indexed.idLower.startsWith(token)) {
            best = maxOf(best, 620)
        }
        if (abbrLower != null && (abbrLower == token || abbrLower.startsWith(token))) {
            best = maxOf(best, if (abbrLower == token) 660 else 560)
        }
        if (offsetTokens.any { it == token }) {
            best = maxOf(best, 640)
        } else if (offsetTokens.any { it.startsWith(token) }) {
            best = maxOf(best, 520)
        }
        if (indexed.regionWords.any { it.startsWith(token) }) {
            best = maxOf(best, 460)
        }

        // Mid-word substring fallbacks stay strictly below all prefix/word-start matches
        // so e.g. "Pol" ranks Poland (860+) far above Tripoli or Indianapolis (180).
        if (best == 0 && token.length >= 2) {
            if (indexed.cityFolded.contains(token) ||
                indexed.countryFolded.contains(token) ||
                indexed.aliasesFolded.any { it.contains(token) } ||
                indexed.idLower.contains(token) ||
                indexed.regionFolded.contains(token)
            ) {
                best = 180
            }
        }
        return best
    }

    private fun resolveEntry(
        entry: TimeZoneEntry,
        referenceDate: LocalDate,
    ): ResolvedTimeZoneOption {
        val zoneId = try {
            ZoneId.of(entry.id)
        } catch (_: Exception) {
            ZoneOffset.UTC
        }
        val zonedNoon = LocalDateTime.of(referenceDate, LocalTime.NOON).atZone(zoneId)
        val offset = zonedNoon.offset
        val utcOffsetLabel = formatUtcOffset(offset)
        val rawAbbr = try {
            abbreviationFormatter.format(zonedNoon)
        } catch (_: Exception) {
            null
        }
        val abbreviation = rawAbbr?.takeIf { abbr ->
            abbr.isNotBlank() &&
                !abbr.startsWith("GMT+", ignoreCase = true) &&
                !abbr.startsWith("GMT-", ignoreCase = true) &&
                !abbr.startsWith("UTC+", ignoreCase = true) &&
                !abbr.startsWith("UTC-", ignoreCase = true) &&
                !(entry.id == "UTC" && abbr.equals("UTC", ignoreCase = true))
        }
        return ResolvedTimeZoneOption(
            entry = entry,
            utcOffsetLabel = utcOffsetLabel,
            abbreviation = abbreviation,
            offsetSeconds = offset.totalSeconds,
        )
    }

    fun formatUtcOffset(offset: ZoneOffset): String {
        val totalSeconds = offset.totalSeconds
        if (totalSeconds == 0) return "UTC+00:00"
        val sign = if (totalSeconds >= 0) "+" else "-"
        val absSeconds = kotlin.math.abs(totalSeconds)
        val hours = absSeconds / 3600
        val minutes = (absSeconds % 3600) / 60
        return String.format(Locale.US, "UTC%s%02d:%02d", sign, hours, minutes)
    }

    private fun buildOffsetSearchTokens(resolved: ResolvedTimeZoneOption): List<String> {
        val totalSeconds = resolved.offsetSeconds
        val sign = if (totalSeconds >= 0) "+" else "-"
        val absSeconds = kotlin.math.abs(totalSeconds)
        val hours = absSeconds / 3600
        val minutes = (absSeconds % 3600) / 60
        val padded = String.format(Locale.US, "%s%02d:%02d", sign, hours, minutes)
        val compact = if (minutes == 0) "$sign$hours" else String.format(Locale.US, "%s%d:%02d", sign, hours, minutes)
        return buildList {
            add("utc$padded")
            add("utc$compact")
            add("gmt$padded")
            add("gmt$compact")
            add(padded)
            add(compact)
            if (totalSeconds == 0) {
                add("utc+0")
                add("utc0")
                add("gmt")
            }
        }
    }

    internal fun foldForSearch(raw: String): String {
        if (raw.isEmpty()) return ""
        val preMapped = buildString(raw.length) {
            for (ch in raw) {
                when (ch) {
                    'ł', 'Ł' -> append('l')
                    'đ', 'Đ' -> append('d')
                    'ø', 'Ø' -> append('o')
                    'ß' -> append("ss")
                    'æ', 'Æ' -> append("ae")
                    'œ', 'Œ' -> append("oe")
                    'þ', 'Þ' -> append("th")
                    'ı', 'İ' -> append('i')
                    else -> append(ch)
                }
            }
        }
        val normalized = Normalizer.normalize(preMapped, Normalizer.Form.NFD)
        return combiningMarksRegex
            .replace(normalized, "")
            .lowercase(Locale.ROOT)
            .trim()
    }

    private fun splitNameWords(folded: String): List<String> =
        folded.split(nameSplitRegex).filter { it.isNotEmpty() }

    private fun splitWords(folded: String): List<String> =
        hyphenNotOffsetRegex.replace(folded, " ")
            .split(querySplitRegex)
            .filter { it.isNotEmpty() }
}
