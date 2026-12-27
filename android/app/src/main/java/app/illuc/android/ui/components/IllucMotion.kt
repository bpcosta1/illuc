package app.illuc.android.ui.components

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/**
 * Shared Illuc mobile motion timings and transitions (DESIGN.md: 160-220 ms,
 * always respecting [app.illuc.android.ui.theme.LocalReducedMotion]).
 */
internal object IllucMotion {
    const val ScreenDurationMs = 210
    const val ContentDurationMs = 180
    const val FastDurationMs = 160

    fun <T> contentTween(durationMs: Int = ContentDurationMs) =
        tween<T>(durationMillis = durationMs, easing = FastOutSlowInEasing)

    fun <T> fastTween() = tween<T>(durationMillis = FastDurationMs, easing = FastOutSlowInEasing)

    fun sizeSpring() = spring<IntSize>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    /**
     * Directional shared-axis push/pop transition for full-screen navigation
     * (Trips <-> Trip workspace, Trips <-> Settings, Settings home <-> subpages).
     */
    fun pushTransition(forward: Boolean, reducedMotion: Boolean): ContentTransform {
        if (reducedMotion) return EnterTransition.None togetherWith ExitTransition.None
        val sign = if (forward) 1 else -1
        val enter = slideInHorizontally(
            animationSpec = tween(ScreenDurationMs, easing = FastOutSlowInEasing),
            initialOffsetX = { (it * 0.14f * sign).roundToInt() },
        ) + fadeIn(tween(ScreenDurationMs, easing = FastOutSlowInEasing))
        val exit = slideOutHorizontally(
            animationSpec = tween(ContentDurationMs, easing = FastOutSlowInEasing),
            targetOffsetX = { (-it * 0.06f * sign).roundToInt() },
        ) + fadeOut(tween(FastDurationMs, easing = FastOutSlowInEasing))
        return enter togetherWith exit
    }

    /**
     * Subtle horizontal nudge + crossfade for peer tabs and segmented views.
     */
    fun tabTransition(direction: Int, reducedMotion: Boolean): ContentTransform {
        if (reducedMotion) return EnterTransition.None togetherWith ExitTransition.None
        val sign = if (direction >= 0) 1 else -1
        val enter = slideInHorizontally(
            animationSpec = tween(ContentDurationMs, easing = FastOutSlowInEasing),
            initialOffsetX = { (it * 0.06f * sign).roundToInt() },
        ) + fadeIn(tween(ContentDurationMs, easing = FastOutSlowInEasing))
        val exit = slideOutHorizontally(
            animationSpec = tween(FastDurationMs, easing = FastOutSlowInEasing),
            targetOffsetX = { (-it * 0.04f * sign).roundToInt() },
        ) + fadeOut(tween(FastDurationMs, easing = FastOutSlowInEasing))
        return enter togetherWith exit
    }

    /**
     * Grounded crossfade + gentle scale for top-level state changes (Sign-in <-> App).
     */
    fun fadeScaleTransition(reducedMotion: Boolean): ContentTransform {
        if (reducedMotion) return EnterTransition.None togetherWith ExitTransition.None
        val enter = fadeIn(tween(ScreenDurationMs, easing = FastOutSlowInEasing)) +
            scaleIn(tween(ScreenDurationMs, easing = FastOutSlowInEasing), initialScale = 0.97f)
        val exit = fadeOut(tween(ContentDurationMs, easing = FastOutSlowInEasing)) +
            scaleOut(tween(ContentDurationMs, easing = FastOutSlowInEasing), targetScale = 0.98f)
        return enter togetherWith exit
    }

    /**
     * Clean crossfade without scaling, ideal for Map <-> List switches and search results.
     */
    fun crossfadeTransition(reducedMotion: Boolean, durationMs: Int = ContentDurationMs): ContentTransform {
        if (reducedMotion) return EnterTransition.None togetherWith ExitTransition.None
        return fadeIn(tween(durationMs, easing = FastOutSlowInEasing)) togetherWith
            fadeOut(tween(FastDurationMs, easing = FastOutSlowInEasing))
    }

    /**
     * Modal overlay entrance/exit (e.g. full-screen ticket viewer).
     */
    fun modalEnter(reducedMotion: Boolean): EnterTransition {
        if (reducedMotion) return EnterTransition.None
        return slideInVertically(
            animationSpec = tween(ScreenDurationMs, easing = FastOutSlowInEasing),
            initialOffsetY = { (it * 0.08f).roundToInt() },
        ) + fadeIn(tween(ScreenDurationMs, easing = FastOutSlowInEasing))
    }

    fun modalExit(reducedMotion: Boolean): ExitTransition {
        if (reducedMotion) return ExitTransition.None
        return slideOutVertically(
            animationSpec = tween(ContentDurationMs, easing = FastOutSlowInEasing),
            targetOffsetY = { (it * 0.08f).roundToInt() },
        ) + fadeOut(tween(FastDurationMs, easing = FastOutSlowInEasing))
    }

    /**
     * Floating bottom dock entrance/exit (e.g. TripLens bar).
     */
    fun dockEnter(reducedMotion: Boolean): EnterTransition {
        if (reducedMotion) return EnterTransition.None
        return slideInVertically(
            animationSpec = tween(ContentDurationMs, easing = FastOutSlowInEasing),
            initialOffsetY = { it / 2 },
        ) + fadeIn(tween(ContentDurationMs, easing = FastOutSlowInEasing))
    }

    fun dockExit(reducedMotion: Boolean): ExitTransition {
        if (reducedMotion) return ExitTransition.None
        return slideOutVertically(
            animationSpec = tween(FastDurationMs, easing = FastOutSlowInEasing),
            targetOffsetY = { it / 2 },
        ) + fadeOut(tween(FastDurationMs, easing = FastOutSlowInEasing))
    }

    /**
     * Inline expandable section entrance/exit (stop quick actions, form toggles, banners).
     */
    fun expandEnter(reducedMotion: Boolean): EnterTransition {
        if (reducedMotion) return EnterTransition.None
        return expandVertically(
            animationSpec = tween(ContentDurationMs, easing = FastOutSlowInEasing),
            expandFrom = Alignment.Top,
        ) + fadeIn(tween(ContentDurationMs, easing = FastOutSlowInEasing))
    }

    fun collapseExit(reducedMotion: Boolean): ExitTransition {
        if (reducedMotion) return ExitTransition.None
        return shrinkVertically(
            animationSpec = tween(FastDurationMs, easing = FastOutSlowInEasing),
            shrinkTowards = Alignment.Top,
        ) + fadeOut(tween(FastDurationMs, easing = FastOutSlowInEasing))
    }
}
