package app.illuc.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Bed
import androidx.compose.material.icons.rounded.Church
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.DirectionsTransit
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Museum
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.net.toUri
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.BookingCategory
import app.illuc.android.util.TripPlanningLogic

internal fun copyTextToClipboard(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
}

internal fun openExternalWebUrl(context: Context, url: String) {
    val trimmed = url.trim()
    if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, trimmed.toUri()))
    } catch (_: Exception) {
        // Ignore when no browser is available.
    }
}

internal fun openExternalDirections(
    context: Context,
    location: PlaceLocation,
    onFallbackCopy: (String) -> Unit,
    origin: PlaceLocation? = null,
    mode: app.illuc.android.data.model.RouteMode = app.illuc.android.data.model.RouteMode.WALKING,
) {
    val handoff = TripPlanningLogic.buildDirectionsHandoff(location, origin, mode) ?: return
    val launched = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, handoff.uri.toUri()))
    }.isSuccess || (handoff.fallbackGeoUri != null && runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, handoff.fallbackGeoUri.toUri()))
    }.isSuccess)
    if (!launched) {
        val text = location.address?.takeIf { it.isNotBlank() } ?: location.name
        if (text.isNotBlank()) {
            copyTextToClipboard(context, "Address", text)
            onFallbackCopy("No maps app found. Address copied.")
        }
    }
}

internal fun savedPlaceCategoryIcon(place: PlaceLocation): ImageVector {
    val hint = listOfNotNull(place.metadata?.category, place.name).joinToString(" ").lowercase()
    return when {
        "museum" in hint || "palace" in hint || "palácio" in hint || "gallery" in hint -> Icons.Rounded.Museum
        "book" in hint || "livraria" in hint || "library" in hint -> Icons.AutoMirrored.Rounded.MenuBook
        "café" in hint || "cafe" in hint || "coffee" in hint || "bakery" in hint -> Icons.Rounded.LocalCafe
        "church" in hint || "cathedral" in hint || "basilica" in hint || "temple" in hint -> Icons.Rounded.Church
        "park" in hint || "garden" in hint || "trail" in hint || "viewpoint" in hint -> Icons.Rounded.Park
        "restaurant" in hint || "food" in hint || "bistro" in hint || "dining" in hint -> Icons.Rounded.Restaurant
        "hotel" in hint || "hostel" in hint || "lodging" in hint || "stay" in hint -> Icons.Rounded.Bed
        "station" in hint || "train" in hint || "metro" in hint || "transit" in hint -> Icons.Rounded.DirectionsTransit
        "airport" in hint || "flight" in hint -> Icons.Rounded.Flight
        "shop" in hint || "market" in hint -> Icons.Rounded.ShoppingBag
        else -> Icons.Rounded.Place
    }
}

internal fun bookingCategoryIcon(category: BookingCategory, title: String = ""): ImageVector = when (category) {
    BookingCategory.TRANSPORT -> Icons.Rounded.DirectionsTransit
    BookingCategory.STAY -> Icons.Rounded.Bed
    BookingCategory.FOOD -> Icons.Rounded.Restaurant
    BookingCategory.ACTIVITY -> {
        val lower = title.lowercase()
        if ("museum" in lower || "palácio" in lower || "palace" in lower || "tour" in lower) {
            Icons.Rounded.Museum
        } else {
            Icons.Rounded.Explore
        }
    }
    BookingCategory.OTHER -> Icons.Rounded.ConfirmationNumber
}


internal fun Set<String>.toggle(id: String): Set<String> = if (id in this) this - id else this + id
