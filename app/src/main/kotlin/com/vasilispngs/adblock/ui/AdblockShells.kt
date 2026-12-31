package com.vasilispngs.adblock.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import androidx.window.core.layout.WindowSizeClass
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.data.ThemeMode
import com.vasilispngs.adblock.ui.components.BarAction
import com.vasilispngs.adblock.ui.components.CompactMargin
import com.vasilispngs.adblock.ui.components.ContentMargin
import com.vasilispngs.adblock.ui.components.MaxListWidth
import com.vasilispngs.adblock.ui.components.SharedAxisTransitions
import com.vasilispngs.adblock.ui.components.SmallSpacing
import com.vasilispngs.adblock.ui.components.SnackbarMargin
import com.vasilispngs.adblock.ui.components.TV_RAIL_ITEM_FOCUS_SCALE
import com.vasilispngs.adblock.ui.components.TvOverscanHorizontal
import com.vasilispngs.adblock.ui.components.TvOverscanVertical
import com.vasilispngs.adblock.ui.components.TvPivotScroll
import com.vasilispngs.adblock.ui.components.TvSnackbarHost
import com.vasilispngs.adblock.ui.components.WideMargin
import com.vasilispngs.adblock.ui.components.rememberCollapsibleScrollBehavior
import com.vasilispngs.adblock.ui.components.requestFocusSafely
import com.vasilispngs.adblock.ui.components.tvFocusScale

private val TvBrandIconSize = 20.dp
private val TvRailHeaderStartPadding = 20.dp
private val TvRailExpandedBreakpoint = WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND.dp
private val TvWideBreakpoint = WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND.dp

private enum class TvDestination(
    @StringRes val labelRes: Int,
    @DrawableRes val iconRes: Int,
    val screen: Screen
) {
    Protection(R.string.protection, R.drawable.ic_shield, Screen.Home),
    Settings(R.string.settings, R.drawable.ic_settings, Screen.Settings)
}

@Composable
internal fun MobileAdblockShell(
    backStack: NavBackStack<Screen>,
    current: Screen,
    homeListState: LazyListState,
    settingsListState: LazyListState,
    homeBarState: TopAppBarState,
    settingsBarState: TopAppBarState,
    homeFocus: FocusRequester,
    settingsFocus: FocusRequester,
    uiState: DnsUiState,
    snackbarHostState: SnackbarHostState,
    themeMode: ThemeMode,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onUrl: () -> Unit,
    onRetryServer: () -> Unit,
    onPrivateDns: () -> Unit,
    onVpnSettings: () -> Unit,
    onBatteryOptimization: () -> Unit,
    onAppSettings: () -> Unit,
    onTheme: () -> Unit,
    modifier: Modifier = Modifier
) {
    val windowInfo = currentWindowAdaptiveInfoV2()
    val margin = if (windowInfo.windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)) {
        WideMargin
    } else {
        CompactMargin
    }
    val window = LocalWindow.current
    val navigationBarScrim = WindowInsets.navigationBars.getBottom(LocalDensity.current) > 0
    SideEffect(window, navigationBarScrim) { window?.isNavigationBarContrastEnforced = navigationBarScrim }

    val motion = MaterialTheme.motionScheme
    val fade = motion.defaultEffectsSpec<Float>()
    val spatial = motion.defaultSpatialSpec<IntOffset>()

    val content: @Composable (Screen) -> Unit = { screen ->
        val listState = if (screen == Screen.Home) homeListState else settingsListState
        val barState = if (screen == Screen.Home) homeBarState else settingsBarState
        val (scrollBehavior, canScroll) = rememberCollapsibleScrollBehavior(listState, barState)
        val contentInsets = ScaffoldDefaults.contentWindowInsets
        var snackbarHeight by remember { mutableIntStateOf(0) }
        BoxWithConstraints {
            val layoutDirection = LocalLayoutDirection.current
            val insets = contentInsets.asPaddingValues()
            val safeWidth = maxWidth - insets.calculateStartPadding(layoutDirection) - insets.calculateEndPadding(layoutDirection)
            val sideMargin = ((safeWidth - MaxListWidth) / 2).coerceAtLeast(margin)
            val barSidePadding = (sideMargin - CompactMargin).coerceAtLeast(0.dp)
            Scaffold(
                topBar = {
                    MediumFlexibleTopAppBar(
                        title = {
                            val titleRes = if (screen == Screen.Home) R.string.app_name else R.string.settings
                            Text(text = stringResource(titleRes), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        navigationIcon = {
                            if (screen == Screen.Settings) {
                                BarAction(
                                    icon = R.drawable.ic_arrow_back,
                                    label = stringResource(R.string.back),
                                    onClick = onBack,
                                    modifier = Modifier.focusProperties { down = settingsFocus }
                                )
                            }
                        },
                        actions = {
                            if (screen == Screen.Home) {
                                BarAction(
                                    icon = R.drawable.ic_settings,
                                    label = stringResource(R.string.settings),
                                    onClick = onOpenSettings,
                                    modifier = Modifier.focusProperties { down = homeFocus }
                                )
                            }
                        },
                        windowInsets = TopAppBarDefaults.windowInsets
                            .add(WindowInsets(left = barSidePadding, right = barSidePadding)),
                        scrollBehavior = scrollBehavior
                    )
                },
                snackbarHost = {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = (sideMargin - SnackbarMargin).coerceAtLeast(0.dp))
                            .onSizeChanged { snackbarHeight = it.height }
                    ) {
                        if (screen == current) {
                            SnackbarHost(hostState = snackbarHostState)
                        }
                    }
                },
                contentWindowInsets = contentInsets
            ) { padding ->
                val density = LocalDensity.current
                val contentPadding = PaddingValues(
                    start = padding.calculateStartPadding(layoutDirection) + sideMargin,
                    top = padding.calculateTopPadding(),
                    end = padding.calculateEndPadding(layoutDirection) + sideMargin,
                    bottom = padding.calculateBottomPadding() + margin + with(density) { snackbarHeight.toDp() }
                )
                when (screen) {
                    Screen.Home -> HomeScreen(
                        listState = homeListState,
                        barState = homeBarState,
                        nestedScroll = scrollBehavior?.nestedScrollConnection,
                        canScroll = canScroll,
                        focus = homeFocus,
                        contentPadding = contentPadding,
                        uiState = uiState,
                        onEnabledChange = onEnabledChange,
                        onUrl = onUrl,
                        onRetryServer = onRetryServer,
                        onPrivateDns = onPrivateDns,
                        onVpnSettings = onVpnSettings,
                        onBatteryOptimization = onBatteryOptimization,
                        onAppSettings = onAppSettings
                    )
                    Screen.Settings -> SettingsScreen(
                        listState = settingsListState,
                        barState = settingsBarState,
                        nestedScroll = scrollBehavior?.nestedScrollConnection,
                        canScroll = canScroll,
                        focus = settingsFocus,
                        contentPadding = contentPadding,
                        themeMode = themeMode,
                        onTheme = onTheme
                    )
                }
            }
        }
    }

    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        onBack = onBack,
        transitionSpec = { SharedAxisTransitions.forward(spatial, fade) },
        popTransitionSpec = { SharedAxisTransitions.backward(spatial, fade) },
        predictivePopTransitionSpec = { swipeEdge -> SharedAxisTransitions.predictiveBack(swipeEdge, spatial, fade) }
    ) { screen -> NavEntry(screen, contentKey = screen.toString(), content = content) }
}

@Composable
internal fun TvAdblockShell(
    backStack: NavBackStack<Screen>,
    homeListState: LazyListState,
    settingsListState: LazyListState,
    homeFocus: FocusRequester,
    settingsFocus: FocusRequester,
    uiState: DnsUiState,
    snackbarHostState: SnackbarHostState,
    themeMode: ThemeMode,
    onSelectScreen: (Screen) -> Unit,
    onBack: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onUrl: () -> Unit,
    onRetryServer: () -> Unit,
    onPrivateDns: () -> Unit,
    onVpnSettings: () -> Unit,
    onBatteryOptimization: () -> Unit,
    onAppSettings: () -> Unit,
    onTheme: () -> Unit,
    modifier: Modifier = Modifier
) {
    val current = backStack.last()
    val activeDestination = if (current == Screen.Settings) TvDestination.Settings else TvDestination.Protection
    val motion = MaterialTheme.motionScheme
    val fade = motion.defaultEffectsSpec<Float>()
    val spatial = motion.defaultSpatialSpec<IntOffset>()
    val railItemFocus = remember { List(TvDestination.entries.size) { FocusRequester() } }
    val activeRailFocus = railItemFocus[activeDestination.ordinal]
    val snackbarFocus = remember { FocusRequester() }
    val snackbarAction = snackbarHostState.currentSnackbarData?.visuals?.actionLabel != null
    val activeContentFocus = if (current == Screen.Home) homeFocus else settingsFocus
    var focusTarget by remember { mutableStateOf<Screen?>(Screen.Home) }
    var snackbarHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val wide = maxWidth >= TvWideBreakpoint
            val railExpanded = maxWidth >= TvRailExpandedBreakpoint
            val railState = rememberWideNavigationRailState(
                initialValue = if (railExpanded) WideNavigationRailValue.Expanded else WideNavigationRailValue.Collapsed
            )
            LaunchedEffect(railExpanded) {
                if (railExpanded) railState.expand() else railState.collapse()
            }
            val horizontalOverscan = if (wide) TvOverscanHorizontal else CompactMargin
            val bottomPadding = ContentMargin + with(density) { snackbarHeight.toDp() }
            val contentPadding = PaddingValues(
                start = ContentMargin,
                top = SmallSpacing,
                end = ContentMargin,
                bottom = bottomPadding
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = horizontalOverscan, vertical = TvOverscanVertical)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    WideNavigationRail(
                        state = railState,
                        windowInsets = WindowInsets(0),
                        contentPadding = PaddingValues(0.dp),
                        header = if (railExpanded) {
                            {
                                Row(
                                    modifier = Modifier.padding(
                                        start = TvRailHeaderStartPadding,
                                        top = SmallSpacing,
                                        end = TvRailHeaderStartPadding
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(SmallSpacing),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_shield),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(TvBrandIconSize)
                                    )
                                    Text(
                                        text = stringResource(R.string.app_name),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        } else {
                            null
                        },
                        modifier = Modifier
                            .fillMaxHeight()
                            .focusProperties {
                                onEnter = { activeRailFocus.requestFocusSafely() }
                            }
                            .focusGroup()
                    ) {
                        TvDestination.entries.forEach { destination ->
                            val selected = destination == activeDestination
                            WideNavigationRailItem(
                                selected = selected,
                                onClick = {
                                    if (destination.screen == current) {
                                        activeContentFocus.requestFocusSafely()
                                    } else {
                                        onSelectScreen(destination.screen)
                                        focusTarget = destination.screen
                                    }
                                },
                                icon = {
                                    Icon(
                                        painter = painterResource(destination.iconRes),
                                        contentDescription = null
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(destination.labelRes),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                railExpanded = railExpanded,
                                modifier = Modifier
                                    .focusRequester(railItemFocus[destination.ordinal])
                                    .onFocusChanged { state ->
                                        if (state.hasFocus) {
                                            focusTarget = null
                                            if (destination != activeDestination) {
                                                onSelectScreen(destination.screen)
                                            }
                                        }
                                    }
                                    .focusProperties { end = activeContentFocus }
                                    .tvFocusScale(focusedScale = TV_RAIL_ITEM_FOCUS_SCALE)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(if (wide) WideMargin else SmallSpacing))

                    val paneContent: @Composable (Screen) -> Unit = { screen ->
                        when (screen) {
                            Screen.Home -> {
                                val canScroll by remember(homeListState) {
                                    derivedStateOf { homeListState.canScrollForward || homeListState.canScrollBackward }
                                }
                                HomeScreen(
                                    listState = homeListState,
                                    canScroll = canScroll,
                                    focus = homeFocus,
                                    contentPadding = contentPadding,
                                    uiState = uiState,
                                    onEnabledChange = onEnabledChange,
                                    onUrl = onUrl,
                                    onRetryServer = onRetryServer,
                                    onPrivateDns = onPrivateDns,
                                    onVpnSettings = onVpnSettings,
                                    onBatteryOptimization = onBatteryOptimization,
                                    onAppSettings = onAppSettings,
                                    television = true,
                                    railFocus = activeRailFocus,
                                    snackbarFocus = snackbarFocus,
                                    snackbarAction = snackbarAction,
                                    focusContent = focusTarget == Screen.Home,
                                    onFocusConsumed = { if (focusTarget == Screen.Home) focusTarget = null }
                                )
                            }

                            Screen.Settings -> {
                                val canScroll by remember(settingsListState) {
                                    derivedStateOf { settingsListState.canScrollForward || settingsListState.canScrollBackward }
                                }
                                SettingsScreen(
                                    listState = settingsListState,
                                    canScroll = canScroll,
                                    focus = settingsFocus,
                                    contentPadding = contentPadding,
                                    themeMode = themeMode,
                                    onTheme = onTheme,
                                    television = true,
                                    railFocus = activeRailFocus,
                                    snackbarFocus = snackbarFocus,
                                    snackbarAction = snackbarAction,
                                    focusContent = focusTarget == Screen.Settings,
                                    onFocusConsumed = { if (focusTarget == Screen.Settings) focusTarget = null }
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        TvPivotScroll {
                            NavDisplay(
                                backStack = backStack,
                                modifier = Modifier.fillMaxSize(),
                                onBack = {
                                    onBack()
                                    focusTarget = backStack.lastOrNull()
                                },
                                transitionSpec = {
                                    SharedAxisTransitions.railDestination(
                                        fromIndex = tvDestinationIndex(initialState.key),
                                        toIndex = tvDestinationIndex(targetState.key),
                                        spatial = spatial,
                                        fade = fade
                                    )
                                },
                                popTransitionSpec = {
                                    SharedAxisTransitions.railDestination(
                                        fromIndex = tvDestinationIndex(initialState.key),
                                        toIndex = tvDestinationIndex(targetState.key),
                                        spatial = spatial,
                                        fade = fade
                                    )
                                },
                                predictivePopTransitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) }
                            ) { screen -> NavEntry(screen, contentKey = screen.toString(), content = paneContent) }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .onSizeChanged { snackbarHeight = it.height }
                ) {
                    TvSnackbarHost(
                        hostState = snackbarHostState,
                        actionFocus = snackbarFocus,
                        upFocus = activeContentFocus,
                        leftFocus = activeRailFocus
                    )
                }
            }
        }
    }
}

private fun tvDestinationIndex(sceneKey: Any): Int? =
    TvDestination.entries.indexOfFirst { it.screen.toString() == sceneKey }.takeIf { it >= 0 }
