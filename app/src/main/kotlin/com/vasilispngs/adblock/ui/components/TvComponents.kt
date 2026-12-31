package com.vasilispngs.adblock.ui.components

import android.content.pm.PackageManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal val TvOverscanHorizontal = 48.dp
internal val TvOverscanVertical = 27.dp
internal val TvMaxPaneWidth = 640.dp
internal val TvMinTouchTarget = 48.dp
internal const val TV_CARD_FOCUS_SCALE = 1.02f
internal const val TV_BUTTON_FOCUS_SCALE = 1.04f
internal const val TV_RAIL_ITEM_FOCUS_SCALE = 1.03f

private val TvSnackbarGap = 12.dp

@Composable
internal fun isTelevision(): Boolean {
    val context = LocalContext.current
    return remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }
}

internal fun FocusRequester.requestFocusSafely() {
    val _ = runCatching { requestFocus() }
}

@Composable
internal fun TvPivotScroll(
    parentFraction: Float = 0.35f,
    childFraction: Float = 0.5f,
    content: @Composable () -> Unit
) {
    val spec = remember(parentFraction, childFraction) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val initialTarget = (parentFraction * containerSize - childFraction * size).coerceAtLeast(0f)
                val target = if (size <= containerSize && (containerSize - initialTarget) < size) {
                    containerSize - size
                } else {
                    initialTarget
                }
                return offset - target
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

@Composable
internal fun Modifier.tvFocusScale(
    enabled: Boolean = true,
    focusedScale: Float = TV_CARD_FOCUS_SCALE
): Modifier {
    if (!enabled) return this
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    return then(TvFocusScaleElement(focusedScale = focusedScale, spec = spec))
}

private data class TvFocusScaleElement(
    val focusedScale: Float,
    val spec: FiniteAnimationSpec<Float>
) : ModifierNodeElement<TvFocusScaleNode>() {
    override fun create(): TvFocusScaleNode = TvFocusScaleNode(focusedScale, spec)

    override fun update(node: TvFocusScaleNode) {
        node.focusedScale = focusedScale
        node.spec = spec
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "tvFocusScale"
        properties["focusedScale"] = focusedScale
    }
}

private class TvFocusScaleNode(
    var focusedScale: Float,
    var spec: FiniteAnimationSpec<Float>
) : Modifier.Node(), FocusEventModifierNode, LayoutModifierNode {
    private var scale = Animatable(1f)
    private var focused = false
    private var job: Job? = null

    override fun onFocusEvent(focusState: FocusState) {
        val next = focusState.hasFocus
        if (next == focused) return
        focused = next
        if (!isAttached) return
        val target = if (next) focusedScale else 1f
        job?.cancel()
        job = coroutineScope.launch {
            scale.animateTo(target, spec)
        }
    }

    override fun onReset() {
        job?.cancel()
        job = null
        focused = false
        scale = Animatable(1f)
    }

    override fun onDetach() {
        job?.cancel()
        job = null
        focused = false
        scale = Animatable(1f)
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val factor = scale.value
                scaleX = factor
                scaleY = factor
            }
        }
    }
}

@Composable
internal fun TvSnackbarHost(
    hostState: SnackbarHostState,
    actionFocus: FocusRequester,
    upFocus: FocusRequester,
    leftFocus: FocusRequester,
    modifier: Modifier = Modifier
) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        val actionLabel = data.visuals.actionLabel
        Surface(
            modifier = Modifier.widthIn(max = TvMaxPaneWidth),
            shape = SnackbarDefaults.shape,
            color = SnackbarDefaults.color,
            contentColor = SnackbarDefaults.contentColor,
            shadowElevation = 6.dp
        ) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = TvMinTouchTarget)
                    .padding(
                        start = ContentMargin,
                        top = SmallSpacing,
                        end = if (actionLabel != null) SmallSpacing else ContentMargin,
                        bottom = SmallSpacing
                    ),
                horizontalArrangement = Arrangement.spacedBy(TvSnackbarGap),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = data.visuals.message,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (actionLabel != null) {
                    TextButton(
                        onClick = {
                            upFocus.requestFocusSafely()
                            data.performAction()
                        },
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.textButtonColors(contentColor = SnackbarDefaults.actionColor),
                        modifier = Modifier
                            .heightIn(min = TvMinTouchTarget)
                            .focusRequester(actionFocus)
                            .focusProperties {
                                up = upFocus
                                left = leftFocus
                            }
                            .tvFocusScale(focusedScale = TV_BUTTON_FOCUS_SCALE)
                    ) {
                        Text(text = actionLabel, maxLines = 1)
                    }
                }
            }
        }
    }
}
