package app.illuc.android.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import app.illuc.android.R
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TripSummary

// Use the same unsigned 31-based hash as the web gallery.
@DrawableRes
private fun landscape(id: String) = when (id.hashCode().toUInt() % 3u) {
    0u -> R.drawable.travel_beach
    1u -> R.drawable.travel_hills
    else -> R.drawable.travel_trail
}

@DrawableRes
internal fun TripSummary.coverPhoto(): Int {
    val name = destination?.name?.ifBlank { title } ?: title
    return when {
        Regex("""\bporto\b""", RegexOption.IGNORE_CASE).containsMatchIn(name) -> R.drawable.travel_porto
        Regex("""\bkyoto\b""", RegexOption.IGNORE_CASE).containsMatchIn(name) -> R.drawable.travel_kyoto
        Regex("""\bdolomit(es|i)\b""", RegexOption.IGNORE_CASE).containsMatchIn(name) -> R.drawable.travel_dolomites
        else -> landscape(id)
    }
}

@DrawableRes
internal fun ItineraryStop.stopPhoto(): Int {
    val name = location?.name?.ifBlank { title } ?: title
    return when {
        name.contains("são bento", true) || name.contains("sao bento", true) -> R.drawable.travel_station
        name.contains("porto cathedral", true) || name.contains("sé do porto", true) -> R.drawable.travel_cathedral
        name.contains("ribeira", true) -> R.drawable.travel_ribeira
        category == StopCategory.FLIGHT -> R.drawable.travel_flight
        category == StopCategory.FOOD -> R.drawable.travel_cafe
        category == StopCategory.LODGING -> R.drawable.travel_hotel
        else -> landscape(id)
    }
}

@Composable
internal fun TravelPhoto(@DrawableRes photo: Int, modifier: Modifier) {
    Image(painterResource(photo), contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
}
