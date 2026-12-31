package com.vasilispngs.adblock.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.data.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal val CompactMargin = 16.dp
internal val ContentMargin = 16.dp
internal val WideMargin = 24.dp
internal val SnackbarMargin = 12.dp
internal val MaxListWidth = WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND.dp
internal val SmallSpacing = 8.dp
internal val HeaderSpacing = 20.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BarAction(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(text = label) } },
        state = rememberTooltipState()
    ) {
        IconButton(onClick = onClick, shapes = IconButtonDefaults.shapes(), modifier = modifier) {
            Icon(painter = painterResource(icon), contentDescription = label)
        }
    }
}

@Composable
internal fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .padding(start = ContentMargin, top = HeaderSpacing, end = ContentMargin, bottom = SmallSpacing)
            .semantics { heading() }
    )
}

@Composable
internal fun SwitchThumb(checked: Boolean) {
    Icon(
        painter = painterResource(if (checked) R.drawable.ic_check else R.drawable.ic_close),
        contentDescription = null,
        modifier = Modifier.size(SwitchDefaults.IconSize)
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun rememberTrailingSpinner(visible: Boolean): (@Composable () -> Unit)? {
    val state = remember { MutableTransitionState(visible) }
    state.targetState = visible
    if (!state.currentState && !state.targetState) return null
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    return {
        AnimatedVisibility(
            visibleState = state,
            enter = fadeIn(fade),
            exit = fadeOut(fade)
        ) {
            LoadingIndicator()
        }
    }
}

@Composable
internal fun listItemColors() = MaterialTheme.colorScheme.surfaceContainer.let { container ->
    ListItemDefaults.segmentedColors(containerColor = container, disabledContainerColor = container)
}

@Composable
internal fun rememberCollapsibleScrollBehavior(
    listState: LazyListState,
    barState: TopAppBarState
): Pair<TopAppBarScrollBehavior?, Boolean> {
    val canScrollState = remember(listState, barState) {
        derivedStateOf {
            listState.canScrollForward || listState.canScrollBackward || barState.heightOffset < 0f
        }
    }
    LaunchedEffect(listState, barState) {
        snapshotFlow {
            if (barState.heightOffset >= 0f || listState.isScrollInProgress ||
                listState.canScrollForward || listState.canScrollBackward
            ) {
                false
            } else {
                val info = listState.layoutInfo
                val visible = info.visibleItemsInfo
                val expandedViewport = info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding + barState.heightOffset
                val contentHeight = if (visible.isEmpty()) 0 else (visible.last().offset + visible.last().size) - visible.first().offset
                visible.size == info.totalItemsCount && contentHeight <= expandedViewport
            }
        }.collect { fitsExpanded ->
            if (fitsExpanded) {
                barState.heightOffset = 0f
                barState.contentOffset = 0f
            }
        }
    }
    val canScrollLambda = remember(canScrollState) { { canScrollState.value } }
    val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        state = barState,
        canScroll = canScrollLambda
    )
    val canScroll = canScrollState.value
    return behavior.takeIf { canScroll } to canScroll
}

internal class TopReveal(scope: CoroutineScope, listState: LazyListState, barState: TopAppBarState) {
    val modifier = Modifier.onFocusEvent { state ->
        if (state.hasFocus) scope.reveal(listState, barState)
    }
}

@Composable
internal fun rememberTopReveal(listState: LazyListState, barState: TopAppBarState): TopReveal {
    val scope = rememberCoroutineScope()
    return remember(listState, barState, scope) { TopReveal(scope, listState, barState) }
}

private fun CoroutineScope.reveal(listState: LazyListState, barState: TopAppBarState) {
    if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 && barState.heightOffset == 0f) return
    launch {
        listState.animateScrollToItem(0)
        barState.heightOffset = 0f
        barState.contentOffset = 0f
    }
}

@get:StringRes
internal val ThemeMode.labelRes: Int
    get() = when (this) {
        ThemeMode.System -> R.string.theme_system
        ThemeMode.Light -> R.string.theme_light
        ThemeMode.Dark -> R.string.theme_dark
    }
