package app.illuc.android.ui.maps

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.PlaceEnrichment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

private object PlaceImageCache {
    private val cache = LruCache<String, ImageBitmap>(24)
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    suspend fun load(url: String): ImageBitmap? {
        cache.get(url)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Illuc-Android/0.1 (+https://github.com/bpcosta1/illuc)")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val bytes = response.body.bytes()
                    if (bytes.isEmpty() || bytes.size > 2 * 1024 * 1024) return@use null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@use null
                    var sample = 1
                    while (bounds.outWidth / sample > 1280 || bounds.outHeight / sample > 1280) {
                        sample *= 2
                    }
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
                }
            }.getOrNull()?.also { bitmap ->
                cache.put(url, bitmap)
            }
        }
    }
}

private fun formatWheelchairLabel(raw: String?): String? = when (raw?.lowercase()) {
    "yes" -> "Wheelchair accessible"
    "limited" -> "Limited wheelchair access"
    "no" -> "Not wheelchair accessible"
    else -> null
}

private fun formatWebsiteHost(url: String): String = runCatching {
    URI(url).host?.removePrefix("www.") ?: "Website"
}.getOrDefault("Website")

@Composable
internal fun rememberPlaceImage(url: String?, online: Boolean): ImageBitmap? {
    val source = url?.takeIf { online }
    var bitmap by remember(source) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(source) { bitmap = source?.let { PlaceImageCache.load(it) } }
    return bitmap
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaceEnrichmentSection(
    enrichment: PlaceEnrichment?,
    placeName: String,
    online: Boolean,
) {
    if (enrichment == null) return
    val uriHandler = LocalUriHandler.current
    val imageBitmap = rememberPlaceImage(enrichment.imageUrl, online)

    val wheelchairLabel = formatWheelchairLabel(enrichment.wheelchair)
    val facts = listOfNotNull(
        enrichment.openingHours,
        enrichment.fee,
        enrichment.cuisine,
        wheelchairLabel,
    )
    val hasContent = imageBitmap != null ||
        !enrichment.summary.isNullOrBlank() ||
        !enrichment.wikipediaUrl.isNullOrBlank() ||
        facts.isNotEmpty() ||
        !enrichment.website.isNullOrBlank() ||
        !enrichment.phone.isNullOrBlank()

    if (!hasContent) return

    HorizontalDivider()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        imageBitmap?.let { bitmap ->
            Image(
                bitmap = bitmap,
                contentDescription = placeName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(12.dp)),
            )
            val credit = listOfNotNull(enrichment.imageAttribution, enrichment.imageLicense).joinToString(" · ")
            if (credit.isNotBlank()) {
                val sourceUrl = enrichment.imageSourceUrl
                if (sourceUrl != null) {
                    TextButton(onClick = { runCatching { uriHandler.openUri(sourceUrl) } }) {
                        Text(
                            text = credit,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(
                        text = credit,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        enrichment.summary?.takeIf(String::isNotBlank)?.let { summary ->
            Text(
                text = summary,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (facts.isNotEmpty()) {
            Text(
                text = facts.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val hasLinks = !enrichment.wikipediaUrl.isNullOrBlank() ||
            !enrichment.website.isNullOrBlank() ||
            !enrichment.phone.isNullOrBlank()
        if (hasLinks) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                enrichment.wikipediaUrl?.let { url ->
                    TextButton(onClick = { runCatching { uriHandler.openUri(url) } }) {
                        Text("Read on Wikipedia")
                    }
                }
                enrichment.website?.let { url ->
                    TextButton(onClick = { runCatching { uriHandler.openUri(url) } }) {
                        Text(formatWebsiteHost(url))
                    }
                }
                enrichment.phone?.let { phone ->
                    TextButton(onClick = { runCatching { uriHandler.openUri("tel:${phone.filterNot(Char::isWhitespace)}") } }) {
                        Text(phone)
                    }
                }
            }
        }
    }
}
