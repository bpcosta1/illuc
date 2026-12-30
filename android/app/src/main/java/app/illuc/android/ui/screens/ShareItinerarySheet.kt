package app.illuc.android.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.ItineraryShareFormatter
import app.illuc.android.util.ItineraryShareScope
import app.illuc.android.util.RedactedItineraryDocument
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShareItinerarySheet(
    snapshot: TripSnapshot,
    days: List<ItineraryDay>,
    initialDayDate: String?,
    allowDaySwitch: Boolean = false,
    onFeedback: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val context = LocalContext.current

    val validInitialDay = remember(days, initialDayDate) {
        initialDayDate?.takeIf { target -> days.any { it.date == target } }
            ?: days.firstOrNull()?.date
    }

    var scope by remember(snapshot.trip.id, initialDayDate) {
        mutableStateOf(
            if (!initialDayDate.isNullOrBlank() && validInitialDay != null) {
                ItineraryShareScope.DAY
            } else {
                ItineraryShareScope.TRIP
            },
        )
    }
    var selectedDayDate by remember(snapshot.trip.id, validInitialDay) {
        mutableStateOf(validInitialDay)
    }
    var pendingPdfBytes by remember { mutableStateOf<ByteArray?>(null) }

    val effectiveScope = if (days.isEmpty()) ItineraryShareScope.TRIP else scope
    val effectiveDayDate = if (effectiveScope == ItineraryShareScope.DAY) {
        selectedDayDate?.takeIf { target -> days.any { it.date == target } } ?: days.firstOrNull()?.date
    } else {
        null
    }

    val doc = remember(snapshot, days, effectiveScope, effectiveDayDate) {
        ItineraryShareFormatter.buildDocument(snapshot, days, effectiveScope, effectiveDayDate)
    }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        val bytes = pendingPdfBytes
        pendingPdfBytes = null
        if (uri != null && bytes != null) {
            writePdfToUri(context, uri, bytes, onFeedback)
        }
    }

    val singleDay = doc.days.singleOrNull().takeIf { doc.scope == ItineraryShareScope.DAY }
    val sheetTitle = if (singleDay != null) "Share Day ${singleDay.dayNumber}" else "Share itinerary"
    val sheetSubtitle = if (singleDay != null) {
        "${singleDay.longDate} · ${doc.tripTitle}"
    } else {
        doc.tripTitle
    }
    val metaSummary = "${doc.dateBadge} · ${if (doc.totalStops == 1) "1 stop" else "${doc.totalStops} stops"}"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = sheetTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.primaryText,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = sheetSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (allowDaySwitch && days.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = effectiveScope == ItineraryShareScope.TRIP,
                        onClick = { scope = ItineraryShareScope.TRIP },
                        label = { Text("Full trip") },
                    )
                    days.forEachIndexed { idx, day ->
                        val pill = DateTimeFormatting.formatMapDayPill(day.date)
                        val active = effectiveScope == ItineraryShareScope.DAY && day.date == effectiveDayDate
                        FilterChip(
                            selected = active,
                            onClick = {
                                scope = ItineraryShareScope.DAY
                                selectedDayDate = day.date
                            },
                            label = { Text("Day ${idx + 1} · $pill") },
                        )
                    }
                }
            }

            // PDF Document Pill Bar (mirrors clean URL/Copy bar adapted for PDF)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colors.canvas,
                border = BorderStroke(1.dp, colors.divider),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PdfBadgeIcon(modifier = Modifier.size(38.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = doc.filename,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = metaSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.action,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button, onClickLabel = "Download PDF") {
                                pendingPdfBytes = ItineraryShareFormatter.generatePdfBytes(doc)
                                savePdfLauncher.launch(doc.filename)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Download,
                                contentDescription = null,
                                tint = colors.onAction,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Download",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onAction,
                            )
                        }
                    }
                }
            }

            // Share to brand apps row
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Share to",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    BrandShareAppButton(
                        label = "WhatsApp",
                        onClick = { sharePdfToApp(context, doc, "com.whatsapp", onFeedback) },
                        icon = { WhatsAppLogoCircle(Modifier.size(54.dp)) },
                    )
                    BrandShareAppButton(
                        label = "Gmail",
                        onClick = { sharePdfToApp(context, doc, "com.google.android.gm", onFeedback) },
                        icon = { GmailLogoCircle(Modifier.size(54.dp)) },
                    )
                    BrandShareAppButton(
                        label = "Telegram",
                        onClick = { sharePdfToApp(context, doc, "org.telegram.messenger", onFeedback) },
                        icon = { TelegramLogoCircle(Modifier.size(54.dp)) },
                    )
                    BrandShareAppButton(
                        label = "Email",
                        onClick = { sharePdfToEmail(context, doc, onFeedback) },
                        icon = { MailLogoCircle(Modifier.size(54.dp)) },
                    )
                    BrandShareAppButton(
                        label = "More",
                        onClick = { sharePdfWithChooser(context, doc, onFeedback) },
                        icon = {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .border(1.dp, colors.divider, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.Share,
                                    contentDescription = null,
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        },
                    )
                }
            }

            Text(
                text = "Includes times, addresses and directions links. Private notes, booking references and tickets are excluded.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        }
    }
}

@Composable
private fun BrandShareAppButton(
    label: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    val colors = LocalIllucColors.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClickLabel = "Share to $label", onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        icon()
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = colors.secondaryText,
            maxLines = 1,
        )
    }
}

@Composable
private fun PdfBadgeIcon(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            // White document sheet
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(w * 0.22f, h * 0.06f),
                size = Size(w * 0.62f, h * 0.88f),
                cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            )
            drawRoundRect(
                color = Color(0xFFE4E4E7),
                topLeft = Offset(w * 0.22f, h * 0.06f),
                size = Size(w * 0.62f, h * 0.88f),
                cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                style = Stroke(width = w * 0.04f),
            )
            // Crimson PDF ribbon pill
            drawRoundRect(
                color = Color(0xFFDC2626),
                topLeft = Offset(w * 0.10f, h * 0.50f),
                size = Size(w * 0.60f, h * 0.30f),
                cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
            )
        }
        Text(
            text = "PDF",
            fontSize = 8.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            modifier = Modifier.padding(top = 6.dp, end = 6.dp),
        )
    }
}

@Composable
private fun WhatsAppLogoCircle(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val r = size.minDimension / 2f
        val cx = size.width / 2f
        val cy = size.height / 2f
        drawCircle(color = Color(0xFF25D366), radius = r)

        // Outer white chat ring with tail
        val ringR = r * 0.52f
        drawCircle(
            color = Color.White,
            radius = ringR,
            center = Offset(cx, cy - r * 0.02f),
            style = Stroke(width = r * 0.11f),
        )
        val tail = Path().apply {
            moveTo(cx - ringR * 0.72f, cy + ringR * 0.55f)
            lineTo(cx - ringR * 1.08f, cy + ringR * 1.05f)
            lineTo(cx - ringR * 0.30f, cy + ringR * 0.88f)
            close()
        }
        drawPath(tail, color = Color.White)

        // Crisp white handset curve inside bubble
        val handset = Path().apply {
            moveTo(cx - ringR * 0.38f, cy - ringR * 0.34f)
            cubicTo(
                cx - ringR * 0.48f, cy + ringR * 0.08f,
                cx - ringR * 0.06f, cy + ringR * 0.44f,
                cx + ringR * 0.36f, cy + ringR * 0.34f,
            )
        }
        drawPath(
            handset,
            color = Color.White,
            style = Stroke(width = r * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun GmailLogoCircle(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val r = size.minDimension / 2f
        drawCircle(color = Color.White, radius = r)
        drawCircle(color = Color(0xFFE5E7EB), radius = r - 1f, style = Stroke(width = 2f))

        val left = size.width * 0.24f
        val right = size.width * 0.76f
        val top = size.height * 0.33f
        val bottom = size.height * 0.69f
        val midX = size.width * 0.50f
        val midY = size.height * 0.54f
        val strokeW = size.width * 0.11f

        // Left blue leg
        drawLine(Color(0xFF4285F4), Offset(left, top + strokeW * 0.3f), Offset(left, bottom), strokeWidth = strokeW, cap = StrokeCap.Round)
        // Right green leg
        drawLine(Color(0xFF34A853), Offset(right, top + strokeW * 0.3f), Offset(right, bottom), strokeWidth = strokeW, cap = StrokeCap.Round)
        // Left-center red V arm
        drawLine(Color(0xFFEA4335), Offset(left, top + strokeW * 0.2f), Offset(midX, midY), strokeWidth = strokeW, cap = StrokeCap.Round)
        // Right-center yellow/red V arm
        drawLine(Color(0xFFFBBC04), Offset(right, top + strokeW * 0.2f), Offset(midX, midY), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(Color(0xFFEA4335), Offset(midX, midY), Offset(midX + (right - midX) * 0.45f, midY - (midY - top) * 0.45f), strokeWidth = strokeW, cap = StrokeCap.Round)
        // Top-left dark crimson corner cap
        drawCircle(Color(0xFFC5221F), radius = strokeW * 0.46f, center = Offset(left, top + strokeW * 0.2f))
    }
}

@Composable
private fun TelegramLogoCircle(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawCircle(
            brush = Brush.verticalGradient(listOf(Color(0xFF37AEE2), Color(0xFF1E96C8))),
            radius = size.minDimension / 2f,
        )
        val w = size.width
        val h = size.height
        val plane = Path().apply {
            moveTo(w * 0.72f, h * 0.29f)
            lineTo(w * 0.23f, h * 0.47f)
            lineTo(w * 0.41f, h * 0.54f)
            lineTo(w * 0.45f, h * 0.70f)
            lineTo(w * 0.54f, h * 0.60f)
            lineTo(w * 0.66f, h * 0.69f)
            close()
        }
        drawPath(plane, color = Color.White)
    }
}

@Composable
private fun MailLogoCircle(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawCircle(
            brush = Brush.verticalGradient(listOf(Color(0xFF28A0F6), Color(0xFF0B6CE8))),
            radius = size.minDimension / 2f,
        )
        val w = size.width
        val h = size.height
        val envLeft = w * 0.25f
        val envTop = h * 0.33f
        val envW = w * 0.50f
        val envH = h * 0.34f
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(envLeft, envTop),
            size = Size(envW, envH),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
        )
        val flap = Path().apply {
            moveTo(envLeft + w * 0.03f, envTop + h * 0.04f)
            lineTo(w * 0.50f, envTop + envH * 0.56f)
            lineTo(envLeft + envW - w * 0.03f, envTop + h * 0.04f)
        }
        drawPath(
            flap,
            color = Color(0xFF0B6CE8),
            style = Stroke(width = w * 0.045f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

private fun writePdfToCacheUri(context: Context, doc: RedactedItineraryDocument): Uri? =
    runCatching {
        val dir = File(context.cacheDir, "shared-itineraries").apply { mkdirs() }
        // Clean old temporary PDFs so cache stays tiny
        dir.listFiles()?.forEach { existing ->
            if (existing.name != doc.filename && existing.isFile) existing.delete()
        }
        val file = File(dir, doc.filename)
        file.writeBytes(ItineraryShareFormatter.generatePdfBytes(doc))
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()

private fun buildPdfSendIntent(doc: RedactedItineraryDocument, uri: Uri, packageName: String? = null): Intent =
    Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, doc.subject)
        putExtra(Intent.EXTRA_TEXT, doc.shareMessage)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (!packageName.isNullOrBlank()) {
            setPackage(packageName)
        }
    }

private fun sharePdfToApp(
    context: Context,
    doc: RedactedItineraryDocument,
    packageName: String,
    onFeedback: (String) -> Unit,
) {
    val uri = writePdfToCacheUri(context, doc)
    if (uri == null) {
        onFeedback("Could not prepare PDF for sharing.")
        return
    }
    try {
        context.startActivity(buildPdfSendIntent(doc, uri, packageName))
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent.createChooser(buildPdfSendIntent(doc, uri), "Share itinerary PDF"))
    }
}

private fun sharePdfToEmail(
    context: Context,
    doc: RedactedItineraryDocument,
    onFeedback: (String) -> Unit,
) {
    val uri = writePdfToCacheUri(context, doc)
    if (uri == null) {
        onFeedback("Could not prepare PDF for sharing.")
        return
    }
    val emailChooser = Intent.createChooser(buildPdfSendIntent(doc, uri), "Email itinerary PDF")
    context.startActivity(emailChooser)
}

private fun sharePdfWithChooser(
    context: Context,
    doc: RedactedItineraryDocument,
    onFeedback: (String) -> Unit,
) {
    val uri = writePdfToCacheUri(context, doc)
    if (uri == null) {
        onFeedback("Could not prepare PDF for sharing.")
        return
    }
    context.startActivity(Intent.createChooser(buildPdfSendIntent(doc, uri), "Share itinerary PDF"))
}

private fun writePdfToUri(
    context: Context,
    uri: Uri,
    bytes: ByteArray,
    onFeedback: (String) -> Unit,
) {
    runCatching {
        context.contentResolver.openOutputStream(uri)?.use { stream ->
            stream.write(bytes)
        } ?: error("Could not open destination file")
    }.onSuccess {
        onFeedback("Itinerary PDF saved.")
    }.onFailure {
        onFeedback("Could not save PDF file.")
    }
}
