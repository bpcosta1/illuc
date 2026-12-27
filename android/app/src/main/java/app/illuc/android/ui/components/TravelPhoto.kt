package app.illuc.android.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import app.illuc.android.R
import app.illuc.android.data.model.TripSummary

// Decorative trip covers only. Individual stops and saved places never display stock fallback photos.
@DrawableRes
private fun landscape(id: String) = when (id.hashCode().toUInt() % 3u) {
    0u -> R.drawable.travel_beach
    1u -> R.drawable.travel_hills
    else -> R.drawable.travel_trail
}

@DrawableRes
internal fun TripSummary.coverPhoto(): Int {
    return tripCover(id, destination?.name?.ifBlank { title } ?: title)
}

@DrawableRes
internal fun tripCover(id: String, name: String): Int {
    return when {
        Regex("""\bporto\b""", RegexOption.IGNORE_CASE).containsMatchIn(name) -> R.drawable.travel_porto
        Regex("""\bkyoto\b""", RegexOption.IGNORE_CASE).containsMatchIn(name) -> R.drawable.travel_kyoto
        Regex("""\bdolomit(es|i)\b""", RegexOption.IGNORE_CASE).containsMatchIn(name) -> R.drawable.travel_dolomites
        else -> landscape(id)
    }
}

@Composable
internal fun TravelPhoto(@DrawableRes photo: Int, modifier: Modifier) {
    Image(painterResource(photo), contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
}
