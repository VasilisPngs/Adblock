package com.vasilispngs.adblock.ui.components

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset
import androidx.navigationevent.NavigationEvent

private const val SLIDE_FRACTION = 0.2f
private const val RAIL_SLIDE_DIVISOR = 16
private const val BACKWARD_TARGET_Z_INDEX = -10f
private const val PREDICTIVE_BACK_TARGET_SCALE = 0.9f

/**
 * Material 3 Shared Axis navigation transitions built on Compose animation and
 * `MaterialTheme.motionScheme`. Ready to swap directly to
 * `HorizontalSharedAxisNavigationTransitions` once Material 3 1.6.0 reaches stable.
 */
internal object SharedAxisTransitions {
    fun forward(
        spatial: FiniteAnimationSpec<IntOffset>,
        fade: FiniteAnimationSpec<Float>
    ): ContentTransform =
        (slideInHorizontally(spatial) { (it * SLIDE_FRACTION).toInt() } + fadeIn(fade)) togetherWith
            (slideOutHorizontally(spatial) { (-it * SLIDE_FRACTION).toInt() } + fadeOut(fade))

    fun backward(
        spatial: FiniteAnimationSpec<IntOffset>,
        fade: FiniteAnimationSpec<Float>
    ): ContentTransform =
        ((slideInHorizontally(spatial) { (-it * SLIDE_FRACTION).toInt() } + fadeIn(fade)) togetherWith
            (slideOutHorizontally(spatial) { (it * SLIDE_FRACTION).toInt() } + fadeOut(fade)))
            .apply { targetContentZIndex = BACKWARD_TARGET_Z_INDEX }

    fun predictiveBack(
        @NavigationEvent.SwipeEdge swipeEdge: Int,
        spatial: FiniteAnimationSpec<IntOffset>,
        fade: FiniteAnimationSpec<Float>
    ): ContentTransform {
        val direction = if (swipeEdge == NavigationEvent.EDGE_RIGHT) -1 else 1
        return ((slideInHorizontally(spatial) { (-it * SLIDE_FRACTION * direction).toInt() } + fadeIn(fade)) togetherWith
            (slideOutHorizontally(spatial) { (it * SLIDE_FRACTION * direction).toInt() } +
                scaleOut(targetScale = PREDICTIVE_BACK_TARGET_SCALE) +
                fadeOut(fade)))
            .apply { targetContentZIndex = BACKWARD_TARGET_Z_INDEX }
    }

    fun railDestination(
        fromIndex: Int?,
        toIndex: Int?,
        spatial: FiniteAnimationSpec<IntOffset>,
        fade: FiniteAnimationSpec<Float>
    ): ContentTransform {
        if (fromIndex != null && toIndex != null && fromIndex != toIndex) {
            val direction = if (toIndex > fromIndex) 1 else -1
            return (slideInVertically(spatial) { it / RAIL_SLIDE_DIVISOR * direction } + fadeIn(fade)) togetherWith
                (slideOutVertically(spatial) { -it / RAIL_SLIDE_DIVISOR * direction } + fadeOut(fade))
        }
        return fadeIn(fade) togetherWith fadeOut(fade)
    }
}
