package app.illuc.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import app.illuc.android.ui.state.TicketViewerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private data class RenderedTicketPage(
    val bitmap: Bitmap? = null,
    val pageCount: Int = 0,
    val error: String? = null,
)

@Composable
fun TicketViewerScreen(
    state: TicketViewerState,
    onCopiedFeedback: (String) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    var rendered by remember(state.localFilePath) { mutableStateOf<RenderedTicketPage?>(null) }
    var currentPage by remember(state.localFilePath) { mutableIntStateOf(0) }
    var scale by remember(state.localFilePath, currentPage) { mutableFloatStateOf(1f) }
    var offset by remember(state.localFilePath, currentPage) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(state.localFilePath, state.ticket.mediaType, currentPage) {
        val index = currentPage
        rendered = null
        rendered = withContext(Dispatchers.IO) {
            loadTicketPage(File(state.localFilePath), state.ticket.mediaType, index)
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF0E0E0F),
        contentColor = Color.White,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // High-contrast top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close ticket", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.bookingTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = listOfNotNull(
                        state.ticket.label.takeIf { it.isNotBlank() && it != state.bookingTitle },
                        state.holderNames.takeIf { it.isNotEmpty() }?.joinToString(", "),
                    ).joinToString(" · ")
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!state.referenceCode.isNullOrBlank()) {
                    Surface(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Booking reference", state.referenceCode))
                            onCopiedFeedback("Booking reference copied.")
                        },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.14f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = state.referenceCode,
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                color = Color.White,
                            )
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy reference",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }

            // Zoomable ticket surface
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val content = rendered
                when {
                    content == null -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(color = Color.White)
                            Text("Opening offline ticket...", color = Color.White.copy(alpha = 0.8f))
                        }
                    }
                    content.error != null || content.bitmap == null -> {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = Color.White.copy(alpha = 0.10f),
                        ) {
                            Text(
                                text = content.error ?: "Unable to render ticket file.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White,
                                modifier = Modifier.padding(20.dp),
                            )
                        }
                    }
                    else -> {
                        val safePage = currentPage
                        val bitmap = content.bitmap
                        val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(safePage) {
                                    detectTapGestures(
                                        onDoubleTap = {
                                            if (scale > 1.2f) {
                                                scale = 1f
                                                offset = Offset.Zero
                                            } else {
                                                scale = 2.5f
                                            }
                                        },
                                    )
                                }
                                .pointerInput(safePage) {
                                    detectTransformGestures { _, pan, zoom, _ ->
                                        val nextScale = (scale * zoom).coerceIn(1f, 4.5f)
                                        scale = nextScale
                                        offset = if (nextScale <= 1.01f) {
                                            Offset.Zero
                                        } else {
                                            Offset(
                                                x = (offset.x + pan.x).coerceIn(-1200f, 1200f),
                                                y = (offset.y + pan.y).coerceIn(-1600f, 1600f),
                                            )
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = Color.White,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        translationX = offset.x
                                        translationY = offset.y
                                    },
                            ) {
                                Image(
                                    bitmap = imageBitmap,
                                    contentDescription = "Ticket ${state.ticket.label}, page ${safePage + 1} of ${content.pageCount}",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color.White),
                                )
                            }
                        }
                    }
                }
            }

            // Bottom zoom & page controls
            val pageCount = rendered?.pageCount ?: 0
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(
                        onClick = {
                            scale = (scale - 0.5f).coerceAtLeast(1f)
                            if (scale <= 1.01f) offset = Offset.Zero
                        },
                        enabled = scale > 1.01f,
                    ) {
                        Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom out", tint = Color.White)
                    }
                    Text(
                        text = "${(scale * 100).toInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White.copy(alpha = 0.85f),
                    )
                    IconButton(
                        onClick = { scale = (scale + 0.5f).coerceAtMost(4.5f) },
                        enabled = scale < 4.5f,
                    ) {
                        Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom in", tint = Color.White)
                    }
                }

                if (pageCount > 1) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(
                            onClick = { if (currentPage > 0) currentPage -= 1 },
                            enabled = currentPage > 0,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous page", tint = Color.White)
                        }
                        Text(
                            text = "Page ${currentPage + 1} / $pageCount",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                        )
                        IconButton(
                            onClick = { if (currentPage < pageCount - 1) currentPage += 1 },
                            enabled = currentPage < pageCount - 1,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next page", tint = Color.White)
                        }
                    }
                } else {
                    Spacer(Modifier.width(4.dp))
                }
            }
        }
    }
}

private fun loadTicketPage(file: File, mediaType: String?, index: Int): RenderedTicketPage {
    if (!file.isFile || file.length() <= 0L) {
        return RenderedTicketPage(error = "Offline ticket file is missing.")
    }
    return try {
        val isPdf = mediaType.equals("application/pdf", ignoreCase = true) || file.extension.equals("pdf", ignoreCase = true)
        if (isPdf) {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    // Decode one page at a time, including the last traveler in a large group PDF.
                    renderer.openPage(index).use { page ->
                        val scale = minOf(1600f / page.width, 2600f / page.height)
                        val bitmap = createBitmap(
                            (page.width * scale).toInt().coerceAtLeast(1),
                            (page.height * scale).toInt().coerceAtLeast(1),
                        )
                        Canvas(bitmap).drawColor(AndroidColor.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        RenderedTicketPage(bitmap, renderer.pageCount)
                    }
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (maxDim / sample > 2400) sample *= 2
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
                ?: return RenderedTicketPage(error = "Could not decode image ticket.")
            RenderedTicketPage(bitmap, 1)
        }
    } catch (e: Exception) {
        RenderedTicketPage(error = e.message ?: "Could not open offline ticket file.")
    }
}
