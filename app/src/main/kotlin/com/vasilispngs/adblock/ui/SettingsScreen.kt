package com.vasilispngs.adblock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.data.ThemeMode
import com.vasilispngs.adblock.ui.components.ContentMargin
import com.vasilispngs.adblock.ui.components.SectionHeader
import com.vasilispngs.adblock.ui.components.TvMaxPaneWidth
import com.vasilispngs.adblock.ui.components.labelRes
import com.vasilispngs.adblock.ui.components.listItemColors
import com.vasilispngs.adblock.ui.components.rememberTopReveal
import com.vasilispngs.adblock.ui.components.requestFocusSafely
import com.vasilispngs.adblock.ui.components.tvFocusScale

@Composable
internal fun SettingsScreen(
    listState: LazyListState,
    canScroll: Boolean,
    focus: FocusRequester,
    contentPadding: PaddingValues,
    themeMode: ThemeMode,
    onTheme: () -> Unit,
    barState: TopAppBarState? = null,
    nestedScroll: NestedScrollConnection? = null,
    television: Boolean = false,
    railFocus: FocusRequester? = null,
    snackbarFocus: FocusRequester? = null,
    snackbarAction: Boolean = false,
    focusContent: Boolean = false,
    onFocusConsumed: () -> Unit = {}
) {
    val motion = MaterialTheme.motionScheme
    val fade = motion.defaultEffectsSpec<Float>()
    val placement = motion.defaultSpatialSpec<IntOffset>()
    val reveal = barState?.let { rememberTopReveal(listState, it) }
    val inputModeManager = LocalInputModeManager.current
    if (television) {
        LaunchedEffect(focusContent) {
            if (focusContent) {
                focus.requestFocusSafely()
                onFocusConsumed()
            }
        }
    } else {
        LaunchedEffect(Unit) {
            if (inputModeManager.inputMode == InputMode.Keyboard) focus.requestFocusSafely()
        }
    }

    val listContent: @Composable (Modifier) -> Unit = { listModifier ->
        LazyColumn(
            state = listState,
            userScrollEnabled = canScroll,
            modifier = listModifier
                .then(if (nestedScroll != null) Modifier.nestedScroll(nestedScroll) else Modifier)
                .focusRequester(focus)
                .focusRestorer(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            item(key = "appearance") {
                SectionHeader(
                    text = stringResource(R.string.appearance),
                    modifier = Modifier.animateItem(fade, placement, fade)
                )
            }

            item(key = "theme") {
                SegmentedListItem(
                    onClick = onTheme,
                    shapes = ListItemDefaults.segmentedShapes(0, 1),
                    colors = listItemColors(),
                    modifier = Modifier
                        .then(reveal?.modifier ?: Modifier)
                        .then(
                            if (railFocus != null || snackbarFocus != null) {
                                Modifier.focusProperties {
                                    if (railFocus != null) start = railFocus
                                    if (snackbarAction && snackbarFocus != null) down = snackbarFocus
                                }
                            } else {
                                Modifier
                            }
                        )
                        .tvFocusScale(enabled = television)
                        .animateItem(fade, placement, fade),
                    supportingContent = { Text(text = stringResource(themeMode.labelRes)) }
                ) {
                    Text(text = stringResource(R.string.theme))
                }
            }
        }
    }

    if (television) {
        Column(
            modifier = Modifier
                .widthIn(max = TvMaxPaneWidth)
                .fillMaxWidth()
                .fillMaxHeight()
        ) {
            Text(
                text = stringResource(R.string.settings),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier
                    .padding(start = ContentMargin, bottom = ContentMargin)
                    .semantics { heading() }
            )
            listContent(Modifier.fillMaxSize())
        }
    } else {
        listContent(Modifier.fillMaxSize())
    }
}
