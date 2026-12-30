package app.illuc.android.ui.state

import app.illuc.android.data.repository.IllucRepository
import kotlinx.serialization.json.Json

internal inline fun <reified T> IllucRepository.restoreDraft(key: String): T? =
    loadPlanningDraft(key)?.let { runCatching { Json.decodeFromString<T>(it) }.getOrNull() }

internal fun draftConflict(base: Long?, latest: Long): ConflictNotice? =
    base?.takeIf { it != latest }?.let {
        ConflictNotice("The trip changed since you started this draft.", it, latest)
    }
