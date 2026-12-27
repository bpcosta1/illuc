package app.illuc.android.ui.components

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bed
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DirectionsTransit
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.illuc.android.R
import app.illuc.android.data.model.StopCategory
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReduceTransparency
import app.illuc.android.ui.theme.LocalReducedMotion
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight

@Composable
fun IllucBrandMark(
    modifier: Modifier = Modifier,
    iconSize: Dp = 36.dp,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_illuc_logo),
            contentDescription = stringResource(id = R.string.logo_desc),
            modifier = Modifier.size(iconSize),
        )
        Text(
            text = "Illuc",
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.6).sp,
            ),
            color = textColor,
        )
    }
}

@Composable
internal fun glassEnabled(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !LocalReduceTransparency.current

@Composable
internal fun rememberGlassSource(): LayerBackdrop? =
    if (glassEnabled()) rememberLayerBackdrop() else null

internal fun Modifier.glassBackdrop(
    source: Backdrop?,
    outline: RoundedCornerShape,
    surfaceTint: Color,
    sheen: Brush? = null,
): Modifier? {
    if (source == null) return null
    return drawBackdrop(
        backdrop = source,
        shape = { outline },
        effects = {
            vibrancy()
            blur(12.dp.toPx())
            lens(12.dp.toPx(), 16.dp.toPx())
        },
        shadow = null,
        highlight = { Highlight(width = 0.8.dp, alpha = 0.72f) },
        onDrawSurface = {
            drawRect(surfaceTint)
            if (sheen != null) drawRect(sheen)
        },
    )
}

// Liquid Glass rule (see DESIGN.md):
// - Use glass ONLY for controls floating over a real background layer (scrolling content,
//   maps, photos, or dimmed contextual menus) and always pass a recorded LayerBackdrop.
// - Keep inline controls, forms, sheets, dialogs, and buttons inside glass cards opaque
//   with IllucActionButton / SolidIconButton. Never stack glass over glass.
@Composable
internal fun Modifier.controlGlass(
    backdrop: LayerBackdrop?,
    shape: RoundedCornerShape,
    tint: Color,
): Modifier? {
    if (!glassEnabled()) return null
    val fallback = LocalIllucColors.current.canvas
    val source = backdrop ?: rememberCanvasBackdrop { drawRect(fallback) }
    val sheen = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.12f),
        0.45f to Color.Transparent,
        1f to Color.Black.copy(alpha = 0.045f),
    )
    return glassBackdrop(source, shape, tint, sheen)
}

// Apply edge fades after recording the backdrop source so the lens refracts full
// content underneath while gaps around bars and system gestures stay legible.
@Composable
internal fun Modifier.fadeBehindTopControls(
    height: Dp,
    color: Color = LocalIllucColors.current.canvas,
): Modifier {
    val inset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    return drawWithCache {
        val topPx = inset.toPx()
        val endPx = topPx + height.toPx()
        val fade = Brush.verticalGradient(
            0f to color,
            0.58f to color.copy(alpha = 0.78f),
            1f to Color.Transparent,
            startY = topPx,
            endY = endPx,
        )
        onDrawWithContent {
            drawContent()
            drawRect(color, size = size.copy(height = topPx))
            drawRect(fade, topLeft = androidx.compose.ui.geometry.Offset(0f, topPx), size = size.copy(height = height.toPx()))
        }
    }
}

@Composable
internal fun Modifier.fadeBehindControls(height: Dp): Modifier {
    val canvas = LocalIllucColors.current.canvas
    val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return drawWithCache {
        val fade = Brush.verticalGradient(
            0f to Color.Transparent,
            0.45f to canvas.copy(alpha = 0.68f),
            1f to canvas,
            startY = size.height - inset.toPx() - height.toPx(),
            endY = size.height - inset.toPx(),
        )
        onDrawWithContent {
            drawContent()
            drawRect(fade)
        }
    }
}

/**
 * Opaque primary or secondary action button for forms, sheets, dialogs, inline sections,
 * and actions inside floating glass cards (never nested glass).
 */
@Composable
internal fun IllucActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    secondary: Boolean = false,
    shape: RoundedCornerShape = CircleShape,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LocalIllucColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !LocalReducedMotion.current) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 600f),
        label = "Button press",
    )
    Button(
        onClick = onClick,
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale },
        enabled = enabled,
        shape = shape,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        border = if (secondary) BorderStroke(1.dp, colors.divider) else null,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (secondary) colors.surface else colors.action,
            contentColor = if (secondary) colors.primaryText else colors.onAction,
        ),
        content = content,
    )
}

/**
 * Floating Liquid Glass primary/secondary CTA pinned above scrolling content or a map.
 * Always pass a recorded [backdrop].
 */
@Composable
internal fun GlassActionButton(
    onClick: () -> Unit,
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    secondary: Boolean = false,
    shape: RoundedCornerShape = CircleShape,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LocalIllucColors.current
    val tint = if (secondary) colors.glassSurface else colors.action.copy(alpha = 0.91f)
    val glass = if (enabled) Modifier.controlGlass(backdrop, shape, tint) else null
    val solid = if (secondary) colors.surface else colors.action
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !LocalReducedMotion.current) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 600f),
        label = "Glass action press",
    )
    Button(
        onClick = onClick,
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (glass != null) Modifier.shadow(4.dp, shape, clip = false).then(glass) else Modifier),
        enabled = enabled,
        shape = shape,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        border = if (secondary && glass == null) BorderStroke(1.dp, colors.divider) else null,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (glass != null) Color.Transparent else solid,
            contentColor = if (secondary) colors.primaryText else colors.onAction,
        ),
        content = content,
    )
}

@Composable
fun GlassControlSurface(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = CircleShape,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    onClick: (() -> Unit)? = null,
    backdrop: LayerBackdrop?,
    content: @Composable BoxScope.() -> Unit,
) {
    val interactive = if (onClick != null) modifier.pressAction(onClick) else modifier
    BackdropGlassSurface(backdrop, interactive, shape) {
        Box(
            modifier = Modifier.defaultMinSize(minHeight = 40.dp).padding(contentPadding),
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}

@Composable
fun BackdropGlassSurface(
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(18.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LocalIllucColors.current
    val glass = Modifier.controlGlass(backdrop, shape, colors.glassSurface)
    Surface(
        modifier = modifier.shadow(3.dp, shape).then(glass ?: Modifier),
        shape = shape,
        color = if (glass != null) Color.Transparent else colors.surface,
        border = if (glass != null) null else BorderStroke(1.dp, colors.divider),
    ) {
        Box(contentAlignment = Alignment.Center, content = content)
    }
}

@Composable
fun IllucLabeledTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    isError: Boolean = false,
    supportingText: @Composable (() -> Unit)? = null,
) {
    val colors = LocalIllucColors.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = colors.primaryText)
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = label },
            placeholder = placeholder,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedBorderColor = Color.Transparent,
                focusedBorderColor = colors.primaryText,
                errorBorderColor = destructiveColor,
            ),
            isError = isError,
            supportingText = supportingText,
            shape = RoundedCornerShape(12.dp),
        )
    }
}

@Composable
fun CoastalHeroBanner(
    height: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(0.dp),
    backdrop: LayerBackdrop? = null,
    overlayContent: @Composable BoxScope.() -> Unit = {},
) {
    val colors = LocalIllucColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape),
    ) {
        Image(
            painter = painterResource(id = R.drawable.travel_beach),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().then(backdrop?.let { Modifier.layerBackdrop(it) } ?: Modifier),
        )
        // Soft edge gradient so floating controls and transitions onto canvas stay legible
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Black.copy(alpha = if (colors.isDark) 0.28f else 0.10f),
                            0.62f to Color.Transparent,
                            1.0f to colors.canvas.copy(alpha = if (colors.isDark) 0.88f else 0.70f),
                        ),
                    ),
                ),
        )
        overlayContent()
    }
}

@Composable
fun OfflineAndSyncStrip(
    isOnline: Boolean,
    lastRefreshedLabel: String,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    errorText: String? = null,
) {
    val colors = LocalIllucColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, if (!isOnline) colors.sunsetAccent else colors.divider),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    if (!isOnline) {
                        Icon(
                            imageVector = Icons.Rounded.CloudOff,
                            contentDescription = "Offline",
                            tint = colors.sunsetAccent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column {
                        if (!isOnline) {
                            Text(
                                text = "Offline - showing saved copy",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.primaryText,
                            )
                        }
                        Text(
                            text = lastRefreshedLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(
                    onClick = onRefresh,
                    enabled = !isRefreshing,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.action,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Syncing")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Refresh")
                    }
                }
            }
            if (!errorText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            }
        }
    }
}

@Composable
fun ConflictDraftBanner(
    message: String,
    expectedRevision: Long?,
    currentRevision: Long?,
    isReloading: Boolean,
    onReloadKeepDraft: () -> Unit,
    onReloadDiscardDraft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.errorContainer,
        border = BorderStroke(1.dp, colors.error.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SyncProblem,
                    contentDescription = "Update conflict",
                    tint = colors.error,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Trip updated on another device",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.error,
                )
            }
            Text(
                text = "Someone updated this trip on another device since you opened it. Your unsaved edits are still safe below.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.primaryText,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                IllucActionButton(
                    onClick = onReloadKeepDraft,
                    enabled = !isReloading,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Reload & keep draft", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IllucActionButton(
                    secondary = true,
                    onClick = onReloadDiscardDraft,
                    enabled = !isReloading,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Use server copy", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

fun stopCategoryIcon(category: StopCategory): ImageVector = when (category) {
    StopCategory.ACTIVITY -> Icons.Rounded.Explore
    StopCategory.FLIGHT -> Icons.Rounded.Flight
    StopCategory.TRANSIT -> Icons.Rounded.DirectionsTransit
    StopCategory.LODGING -> Icons.Rounded.Bed
    StopCategory.FOOD -> Icons.Rounded.Restaurant
    StopCategory.OTHER -> Icons.Rounded.Place
}
