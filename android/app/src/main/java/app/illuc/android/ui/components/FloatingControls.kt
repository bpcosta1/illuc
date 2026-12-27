package app.illuc.android.ui.components

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReduceTransparency
import app.illuc.android.ui.theme.LocalReducedMotion
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop

@Composable
internal fun Modifier.pressAction(onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed && !LocalReducedMotion.current) 0.94f else 1f,
        spring(dampingRatio = 0.8f, stiffness = 600f), label = "Control press",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(source, indication = null, role = Role.Button, onClick = onClick)
}

@Composable
internal fun GlassIcon(icon: ImageVector, label: String, backdrop: LayerBackdrop?, onClick: () -> Unit) {
    GlassControlSurface(Modifier.size(48.dp), contentPadding = PaddingValues(0.dp),
        backdrop = backdrop, onClick = onClick) {
        Icon(icon, label, tint = LocalIllucColors.current.primaryText)
    }
}

/**
 * Solid tonal circular icon button for opaque sheets, forms, and inline controls.
 */
@Composable
internal fun SolidIconButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = LocalIllucColors.current
    Surface(
        modifier = modifier
            .size(48.dp)
            .then(if (enabled) Modifier.pressAction(onClick) else Modifier),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (enabled) colors.primaryText else colors.primaryText.copy(alpha = 0.38f),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorSheet(
    title: String,
    confirm: String,
    onClose: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    saving: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalIllucColors.current
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val bodyHeight = if (windowHeight >= 640.dp) windowHeight * 0.82f - 100.dp else windowHeight
    val isSaving by rememberUpdatedState(saving)
    ModalBottomSheet(
        modifier = modifier,
        onDismissRequest = { if (!saving) onClose() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { !isSaving || it != SheetValue.Hidden }),
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(width = 36.dp, color = colors.divider) },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            SolidIconButton(Icons.Rounded.Close, "Cancel", enabled = !saving) { if (!saving) onClose() }
            Text(title, Modifier.weight(1f).semantics { heading() }, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleLarge)
            IllucActionButton(
                onClick = onSave, enabled = enabled && !saving,
                modifier = Modifier.size(48.dp), contentPadding = PaddingValues(0.dp),
            ) {
                if (saving) CircularProgressIndicator(Modifier.size(20.dp), color = colors.onAction, strokeWidth = 2.dp)
                else Icon(Icons.Rounded.Check, confirm)
            }
        }
        Column(Modifier.fillMaxWidth().heightIn(max = bodyHeight).imePadding().verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

@Stable
internal class MenuBackdrop(val layer: GraphicsLayer?) {
    var visible by mutableStateOf(false)
    var origin by mutableStateOf(Offset.Zero)
}

@Composable
internal fun rememberMenuBackdrop(): MenuBackdrop {
    val layer = if (glassEnabled()) rememberGraphicsLayer() else null
    return remember(layer) { MenuBackdrop(layer) }
}

@Composable
internal fun Modifier.menuBackdrop(backdrop: MenuBackdrop, dimAmount: Float = 0.13f): Modifier {
    val opacity by animateFloatAsState(
        if (backdrop.visible) dimAmount else 0f, label = "Menu scrim",
    )
    return onGloballyPositioned { backdrop.origin = it.positionOnScreen() }
        .drawWithContent {
            val layer = backdrop.layer
            if (backdrop.visible && layer != null) {
                layer.record {
                    this@drawWithContent.drawContent()
                    drawRect(Color.Black.copy(alpha = opacity))
                }
                drawLayer(layer)
            } else {
                drawContent()
                if (opacity > 0f) drawRect(Color.Black.copy(alpha = opacity))
            }
        }
}

// DropdownMenu has its own window. Align both layers in screen coordinates so the
// lens samples the stop under the popup even when it opens above its anchor.
@Composable
private fun Modifier.menuGlass(backdrop: MenuBackdrop, shape: RoundedCornerShape): Modifier? {
    val layer = backdrop.layer ?: return null
    var origin by remember { mutableStateOf(Offset.Zero) }
    val surface = LocalIllucColors.current.surface
    val source = rememberCanvasBackdrop {
        drawRect(surface)
        val offset = backdrop.origin - origin
        translate(offset.x, offset.y) { drawLayer(layer) }
    }
    val tint = if (LocalIllucColors.current.isDark) Color(0x80201F22) else Color(0x65FFF6F6)
    return onGloballyPositioned { origin = it.positionOnScreen() }
        .glassBackdrop(source, shape, tint)
}

@Composable
internal fun ActionMenu(
    expanded: Boolean,
    backdrop: MenuBackdrop,
    dismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalIllucColors.current
    val shape = RoundedCornerShape(22.dp)
    val glass = Modifier.menuGlass(backdrop, shape)
    DropdownMenu(
        modifier = glass ?: Modifier,
        expanded = expanded, onDismissRequest = dismiss,
        shape = shape,
        containerColor = if (glass != null) Color.Transparent else colors.surface,
        tonalElevation = 0.dp,
        border = if (glass == null) BorderStroke(1.dp, colors.divider) else null,
        shadowElevation = 5.dp,
    ) {
        // Follow the popup lifetime, including system back and removal of its anchor.
        DisposableEffect(backdrop) {
            backdrop.visible = true
            onDispose { backdrop.visible = false }
        }
        content()
    }
}

internal val destructiveColor: Color
    @Composable get() = if (LocalIllucColors.current.isDark) Color(0xFFFF9995) else Color(0xFFB91C25)

@Composable
internal fun MenuAction(label: String, icon: ImageVector, enabled: Boolean = true,
    destructive: Boolean = false, onClick: () -> Unit) {
    if (destructive) HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    val tint = when {
        destructive -> destructiveColor
        !enabled -> LocalIllucColors.current.primaryText.copy(alpha = 0.38f)
        else -> LocalIllucColors.current.primaryText
    }
    DropdownMenuItem(
        modifier = Modifier.widthIn(min = 236.dp),
        text = { Text(label, color = tint, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) },
        trailingIcon = { Icon(icon, null, tint = tint) },
        enabled = enabled, onClick = onClick)
}

@Composable
fun ConfirmDestructiveDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val reduced = LocalReduceTransparency.current
    Dialog(onDismissRequest = onDismiss) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && window != null && !reduced) {
            DisposableEffect(window) {
                window.setDimAmount(0.42f)
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply { blurBehindRadius = 16 }
                onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND) }
            }
        }
        Surface(shape = RoundedCornerShape(32.dp), color = colors.surface.copy(alpha = if (reduced) 1f else 0.96f),
            border = BorderStroke(1.dp, colors.glassBorder)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(title, Modifier.semantics { heading() }, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleLarge)
                Text(body, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(false, true).forEach { destructive ->
                        val color = if (destructive) destructiveColor else colors.primaryText
                        Button(onClick = if (destructive) onConfirm else onDismiss,
                            modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                            contentPadding = PaddingValues(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = color.copy(alpha = 0.1f), contentColor = color)) {
                            Text(if (destructive) confirmLabel else "Cancel", textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PickerRow(
    label: String, value: String, icon: ImageVector, error: String?, onClick: () -> Unit,
) {
    val colors = LocalIllucColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(1f), textAlign = TextAlign.End, color = colors.primaryText,
            style = MaterialTheme.typography.labelLarge)
        Icon(Icons.Rounded.ExpandMore, null, Modifier.size(18.dp))
    }
    if (error != null) Text(error, Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        color = destructiveColor, style = MaterialTheme.typography.bodySmall)
}
