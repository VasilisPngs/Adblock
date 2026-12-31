@file:OptIn(
    ExperimentalFoundationApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class
)

package com.vasilispngs.adblock.ui

import androidx.annotation.StringRes
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text as Material3Text
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonColors
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemColors
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.OutlinedButtonDefaults
import androidx.tv.material3.RadioButton
import androidx.tv.material3.RadioButtonDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchColors
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Tab
import androidx.tv.material3.TabDefaults
import androidx.tv.material3.TabRow
import androidx.tv.material3.TabRowDefaults
import androidx.tv.material3.Text
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.data.ThemeMode
import com.vasilispngs.adblock.vpn.TunnelState
import com.vasilispngs.adblock.vpn.dohUrl
import com.vasilispngs.adblock.vpn.maskDohUrl

private val TvListHorizontalPadding = 16.dp
private val TvItemSpacing = 12.dp
private val TvSectionSpacing = 20.dp
private val TvHeaderSpacing = 4.dp
private val TvMaxPaneWidth = 640.dp
private val TvBrandIconSize = 20.dp
private val TvMinTouchTarget = 48.dp
private val TvDialogMinWidth = 320.dp
private val TvDialogMaxWidth = 440.dp
private val TvDialogPadding = 24.dp
private val TvCardScale = ListItemDefaults.scale(focusedScale = 1.025f)
private val TvButtonScale = ButtonDefaults.scale(focusedScale = 1.05f)
private val TvOutlinedButtonScale = OutlinedButtonDefaults.scale(focusedScale = 1.05f)

private enum class TvTopTab(@StringRes val labelRes: Int, val screen: Screen) {
    Protection(R.string.protection, Screen.Home),
    Settings(R.string.settings, Screen.Settings)
}

@Composable
internal fun TvDnsScreen(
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
    val activeTab = if (current == Screen.Settings) TvTopTab.Settings else TvTopTab.Protection
    val motion = MaterialTheme.motionScheme
    val fade = motion.defaultEffectsSpec<Float>()
    val spatial = motion.defaultSpatialSpec<IntOffset>()
    val snackbarFocus = remember { FocusRequester() }
    val snackbarAction = snackbarHostState.currentSnackbarData?.visuals?.actionLabel != null
    val activeContentFocus = if (current == Screen.Home) homeFocus else settingsFocus
    var focusTarget by remember { mutableStateOf<Screen?>(Screen.Home) }
    var snackbarHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    Surface(
        modifier = modifier.fillMaxSize(),
        shape = RectangleShape,
        colors = SurfaceDefaults.colors(
            containerColor = TvMaterialTheme.colorScheme.surface,
            contentColor = TvMaterialTheme.colorScheme.onSurface
        )
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val wide = maxWidth >= 600.dp
            val horizontalOverscan = if (wide) TvOverscanHorizontal else TvListHorizontalPadding
            val bottomPadding = TvListHorizontalPadding + with(density) { snackbarHeight.toDp() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = horizontalOverscan, vertical = TvOverscanVertical)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    TvTopBar(
                        activeTab = activeTab,
                        showBrand = wide,
                        onFocusTab = { tab ->
                            focusTarget = null
                            if (tab != activeTab) onSelectScreen(tab.screen)
                        },
                        onClickTab = { tab ->
                            onSelectScreen(tab.screen)
                            focusTarget = tab.screen
                        }
                    )

                    Spacer(modifier = Modifier.height(TvSectionSpacing))

                    val paneContent: @Composable (Screen) -> Unit = { screen ->
                        when (screen) {
                            Screen.Home -> TvProtectionPane(
                                listState = homeListState,
                                focus = homeFocus,
                                snackbarFocus = snackbarFocus,
                                snackbarAction = snackbarAction,
                                focusContent = focusTarget == Screen.Home,
                                onFocusConsumed = { if (focusTarget == Screen.Home) focusTarget = null },
                                bottomPadding = bottomPadding,
                                uiState = uiState,
                                onEnabledChange = onEnabledChange,
                                onUrl = onUrl,
                                onRetryServer = onRetryServer,
                                onPrivateDns = onPrivateDns,
                                onVpnSettings = onVpnSettings,
                                onBatteryOptimization = onBatteryOptimization,
                                onAppSettings = onAppSettings
                            )

                            Screen.Settings -> TvSettingsPane(
                                listState = settingsListState,
                                focus = settingsFocus,
                                snackbarFocus = snackbarFocus,
                                snackbarAction = snackbarAction,
                                focusContent = focusTarget == Screen.Settings,
                                onFocusConsumed = { if (focusTarget == Screen.Settings) focusTarget = null },
                                bottomPadding = bottomPadding,
                                themeMode = themeMode,
                                onTheme = onTheme
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        TvPivotScroll {
                            NavDisplay(
                                backStack = backStack,
                                modifier = Modifier.fillMaxSize(),
                                onBack = {
                                    onBack()
                                    focusTarget = backStack.lastOrNull()
                                },
                                transitionSpec = { tvTabTransition(initialState.key, targetState.key, spatial, fade) },
                                popTransitionSpec = { tvTabTransition(initialState.key, targetState.key, spatial, fade) },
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
                        upFocus = activeContentFocus
                    )
                }
            }
        }
    }
}

private fun tvTabIndex(sceneKey: Any): Int? =
    TvTopTab.entries.indexOfFirst { it.screen.toString() == sceneKey }.takeIf { it >= 0 }

private fun tvTabTransition(
    fromKey: Any,
    toKey: Any,
    spatial: FiniteAnimationSpec<IntOffset>,
    fade: FiniteAnimationSpec<Float>
): ContentTransform {
    val from = tvTabIndex(fromKey)
    val to = tvTabIndex(toKey)
    if (from != null && to != null && from != to) {
        val direction = if (to > from) 1 else -1
        return (slideInHorizontally(spatial) { it / 12 * direction } + fadeIn(fade)) togetherWith
            (slideOutHorizontally(spatial) { -it / 12 * direction } + fadeOut(fade))
    }
    return fadeIn(fade) togetherWith fadeOut(fade)
}

@Composable
private fun TvPivotScroll(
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
private fun TvTopBar(
    activeTab: TvTopTab,
    showBrand: Boolean,
    onFocusTab: (TvTopTab) -> Unit,
    onClickTab: (TvTopTab) -> Unit
) {
    val tabFocus = remember { List(TvTopTab.entries.size) { FocusRequester() } }
    val tabColors = TabDefaults.pillIndicatorTabColors(
        contentColor = TvMaterialTheme.colorScheme.onSurfaceVariant,
        inactiveContentColor = TvMaterialTheme.colorScheme.onSurfaceVariant,
        selectedContentColor = TvMaterialTheme.colorScheme.onSecondaryContainer,
        focusedContentColor = TvMaterialTheme.colorScheme.inverseOnSurface,
        focusedSelectedContentColor = TvMaterialTheme.colorScheme.inverseOnSurface
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TabRow(
            selectedTabIndex = activeTab.ordinal,
            modifier = Modifier
                .focusProperties { onEnter = { tabFocus[activeTab.ordinal].requestFocusSafely() } }
                .focusGroup(),
            indicator = { tabPositions, doesTabRowHaveFocus ->
                TabRowDefaults.PillIndicator(
                    currentTabPosition = tabPositions[activeTab.ordinal],
                    doesTabRowHaveFocus = doesTabRowHaveFocus,
                    activeColor = TvMaterialTheme.colorScheme.inverseSurface,
                    inactiveColor = TvMaterialTheme.colorScheme.secondaryContainer
                )
            }
        ) {
            TvTopTab.entries.forEach { tab ->
                Tab(
                    selected = tab == activeTab,
                    onFocus = { onFocusTab(tab) },
                    onClick = { onClickTab(tab) },
                    colors = tabColors,
                    modifier = Modifier
                        .heightIn(min = TvMinTouchTarget)
                        .focusRequester(tabFocus[tab.ordinal])
                ) {
                    Text(
                        text = stringResource(tab.labelRes),
                        style = TvMaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
            }
        }

        if (showBrand) {
            Spacer(modifier = Modifier.weight(1f))
            Icon(
                painter = painterResource(R.drawable.ic_shield),
                contentDescription = null,
                tint = TvMaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(TvBrandIconSize)
            )
            Spacer(modifier = Modifier.width(SmallSpacing))
            Text(
                text = stringResource(R.string.app_name),
                style = TvMaterialTheme.typography.titleMedium,
                color = TvMaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TvProtectionPane(
    listState: LazyListState,
    focus: FocusRequester,
    snackbarFocus: FocusRequester,
    snackbarAction: Boolean,
    focusContent: Boolean,
    onFocusConsumed: () -> Unit,
    bottomPadding: Dp,
    uiState: DnsUiState,
    onEnabledChange: (Boolean) -> Unit,
    onUrl: () -> Unit,
    onRetryServer: () -> Unit,
    onPrivateDns: () -> Unit,
    onVpnSettings: () -> Unit,
    onBatteryOptimization: () -> Unit,
    onAppSettings: () -> Unit
) {
    val motion = MaterialTheme.motionScheme
    val fade = motion.defaultEffectsSpec<Float>()
    val placement = motion.defaultSpatialSpec<IntOffset>()
    val canScroll by remember(listState) {
        derivedStateOf { listState.canScrollForward || listState.canScrollBackward }
    }
    LaunchedEffect(focusContent) {
        if (focusContent) {
            focus.requestFocusSafely()
            onFocusConsumed()
        }
    }

    val on = uiState.tunnel != TunnelState.Off
    val lockdown = uiState.tunnel == TunnelState.Lockdown
    val locked = uiState.tunnel == TunnelState.AlwaysOn || lockdown
    val rows = buildList {
        add(HomeRow.Url)
        if (uiState.serverFailure != null) add(HomeRow.ServerFailure)
        if (uiState.vpnSettings && uiState.tunnel == TunnelState.On) add(HomeRow.AlwaysOn)
        if (lockdown) add(HomeRow.Lockdown)
        if (on && uiState.backgroundRestricted) {
            add(HomeRow.BackgroundRestricted)
        } else if (on && uiState.batteryOptimized) {
            add(HomeRow.BatteryOptimization)
        }
        if (uiState.privateDnsServer != null) add(HomeRow.PrivateDns)
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopStart
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = TvMaxPaneWidth)
                .fillMaxWidth()
                .fillMaxHeight()
        ) {
            Text(
                text = stringResource(R.string.protection),
                style = TvMaterialTheme.typography.headlineMedium,
                modifier = Modifier
                    .padding(start = TvListHorizontalPadding, bottom = TvItemSpacing)
                    .semantics { heading() }
            )

            LazyColumn(
                state = listState,
                userScrollEnabled = canScroll,
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(focus)
                    .focusRestorer(),
                contentPadding = PaddingValues(
                    start = TvListHorizontalPadding,
                    top = SmallSpacing,
                    end = TvListHorizontalPadding,
                    bottom = bottomPadding
                ),
                verticalArrangement = Arrangement.spacedBy(TvItemSpacing)
            ) {
                item(key = "dns") {
                    val animated = Modifier
                        .fillMaxWidth()
                        .animateItem(fade, placement, fade)
                    if (locked) {
                        if (uiState.vpnSettings) {
                            val interactionSource = remember { MutableInteractionSource() }
                            val focused by interactionSource.collectIsFocusedAsState()
                            val openVpnSettings = stringResource(R.string.open_vpn_settings)
                            ListItem(
                                selected = false,
                                onClick = onVpnSettings,
                                interactionSource = interactionSource,
                                modifier = animated
                                    .semantics { onClick(label = openVpnSettings, action = null) },
                                headlineContent = { Text(text = stringResource(uiState.tunnel.labelRes)) },
                                trailingContent = {
                                    Switch(
                                        checked = true,
                                        onCheckedChange = null,
                                        enabled = false,
                                        colors = tvSwitchColors(focused = focused),
                                        thumbContent = { TvSwitchThumb(checked = true) }
                                    )
                                },
                                colors = tvCardColors(),
                                scale = TvCardScale,
                                shape = ListItemDefaults.shape(shape = TvMaterialTheme.shapes.medium)
                            )
                        } else {
                            Surface(
                                modifier = animated,
                                shape = TvMaterialTheme.shapes.medium,
                                colors = SurfaceDefaults.colors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                    contentColor = TvMaterialTheme.colorScheme.onSurface
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 56.dp)
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(uiState.tunnel.labelRes),
                                        style = TvMaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = true,
                                        onCheckedChange = null,
                                        enabled = false,
                                        colors = tvSwitchColors(focused = false),
                                        thumbContent = { TvSwitchThumb(checked = true) }
                                    )
                                }
                            }
                        }
                    } else {
                        val interactionSource = remember { MutableInteractionSource() }
                        val focused by interactionSource.collectIsFocusedAsState()
                        ListItem(
                            selected = false,
                            onClick = { onEnabledChange(!on) },
                            interactionSource = interactionSource,
                            modifier = animated
                                .semantics {
                                    role = Role.Switch
                                    toggleableState = ToggleableState(on)
                                },
                            headlineContent = { Text(text = stringResource(uiState.tunnel.labelRes)) },
                            trailingContent = {
                                Switch(
                                    checked = on,
                                    onCheckedChange = null,
                                    colors = tvSwitchColors(focused = focused),
                                    thumbContent = { TvSwitchThumb(checked = on) }
                                )
                            },
                            colors = tvCardColors(),
                            scale = TvCardScale,
                            shape = ListItemDefaults.shape(shape = TvMaterialTheme.shapes.medium)
                        )
                    }
                }

                itemsIndexed(rows, key = { _, row -> row.name }) { index, row ->
                    val isLast = index == rows.lastIndex
                    val animated = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isLast) {
                                Modifier.focusProperties { if (snackbarAction) down = snackbarFocus }
                            } else {
                                Modifier
                            }
                        )
                        .animateItem(fade, placement, fade)
                    when (row) {
                        HomeRow.Url -> {
                            ListItem(
                                selected = false,
                                onClick = onUrl,
                                enabled = uiState.tunnel != TunnelState.Connecting && !uiState.checkingUrl,
                                modifier = animated,
                                headlineContent = { Text(text = stringResource(R.string.server_url)) },
                                supportingContent = {
                                    Text(
                                        text = when {
                                            uiState.checkingUrl -> stringResource(R.string.server_url_checking)
                                            uiState.url.isEmpty() -> stringResource(R.string.server_url_not_set)
                                            else -> maskDohUrl(uiState.url)
                                        }
                                    )
                                },
                                trailingContent = rememberTrailingSpinner(uiState.checkingUrl),
                                colors = tvCardColors(),
                                scale = TvCardScale,
                                shape = ListItemDefaults.shape(shape = TvMaterialTheme.shapes.medium)
                            )
                        }

                        HomeRow.ServerFailure -> {
                            uiState.serverFailure ?: return@itemsIndexed
                            TvWarningRow(
                                title = stringResource(R.string.server_not_answering),
                                description = stringResource(R.string.server_not_answering_description),
                                onClick = onRetryServer,
                                enabled = !uiState.checkingServer,
                                trailingContent = rememberTrailingSpinner(uiState.checkingServer),
                                modifier = animated
                            )
                        }

                        HomeRow.AlwaysOn -> {
                            ListItem(
                                selected = false,
                                onClick = onVpnSettings,
                                modifier = animated,
                                headlineContent = { Text(text = stringResource(R.string.always_on_vpn)) },
                                supportingContent = { Text(text = stringResource(R.string.always_on_vpn_description)) },
                                colors = tvCardColors(),
                                scale = TvCardScale,
                                shape = ListItemDefaults.shape(shape = TvMaterialTheme.shapes.medium)
                            )
                        }

                        HomeRow.Lockdown -> {
                            TvWarningRow(
                                title = stringResource(R.string.lockdown_on),
                                description = stringResource(R.string.lockdown_on_description),
                                onClick = onVpnSettings,
                                modifier = animated
                            )
                        }

                        HomeRow.BackgroundRestricted -> {
                            TvWarningRow(
                                title = stringResource(R.string.background_restricted),
                                description = stringResource(R.string.background_restricted_description),
                                onClick = onAppSettings,
                                modifier = animated
                            )
                        }

                        HomeRow.BatteryOptimization -> {
                            TvWarningRow(
                                title = stringResource(R.string.battery_optimization_on),
                                description = stringResource(R.string.battery_optimization_description),
                                onClick = onBatteryOptimization,
                                modifier = animated
                            )
                        }

                        HomeRow.PrivateDns -> {
                            val server = uiState.privateDnsServer ?: return@itemsIndexed
                            TvWarningRow(
                                title = stringResource(R.string.private_dns_on, server),
                                description = stringResource(R.string.private_dns_on_description),
                                onClick = onPrivateDns,
                                modifier = animated
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvWarningRow(
    title: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    ListItem(
        selected = false,
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier,
        leadingContent = {
            Icon(
                painter = painterResource(R.drawable.ic_warning),
                contentDescription = null,
                tint = if (focused) LocalContentColor.current else TvMaterialTheme.colorScheme.error
            )
        },
        headlineContent = { Text(text = title) },
        supportingContent = { Text(text = description) },
        trailingContent = trailingContent,
        colors = tvCardColors(),
        scale = TvCardScale,
        shape = ListItemDefaults.shape(shape = TvMaterialTheme.shapes.medium)
    )
}

@Composable
private fun TvSettingsPane(
    listState: LazyListState,
    focus: FocusRequester,
    snackbarFocus: FocusRequester,
    snackbarAction: Boolean,
    focusContent: Boolean,
    onFocusConsumed: () -> Unit,
    bottomPadding: Dp,
    themeMode: ThemeMode,
    onTheme: () -> Unit
) {
    val motion = MaterialTheme.motionScheme
    val fade = motion.defaultEffectsSpec<Float>()
    val placement = motion.defaultSpatialSpec<IntOffset>()
    val canScroll by remember(listState) {
        derivedStateOf { listState.canScrollForward || listState.canScrollBackward }
    }
    LaunchedEffect(focusContent) {
        if (focusContent) {
            focus.requestFocusSafely()
            onFocusConsumed()
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopStart
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = TvMaxPaneWidth)
                .fillMaxWidth()
                .fillMaxHeight()
        ) {
            Text(
                text = stringResource(R.string.settings),
                style = TvMaterialTheme.typography.headlineMedium,
                modifier = Modifier
                    .padding(start = TvListHorizontalPadding, bottom = TvItemSpacing)
                    .semantics { heading() }
            )

            LazyColumn(
                state = listState,
                userScrollEnabled = canScroll,
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(focus)
                    .focusRestorer(),
                contentPadding = PaddingValues(
                    start = TvListHorizontalPadding,
                    top = SmallSpacing,
                    end = TvListHorizontalPadding,
                    bottom = bottomPadding
                ),
                verticalArrangement = Arrangement.spacedBy(TvItemSpacing)
            ) {
                item(key = "appearance") {
                    Text(
                        text = stringResource(R.string.appearance),
                        style = TvMaterialTheme.typography.labelLarge,
                        color = TvMaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(bottom = TvHeaderSpacing)
                            .semantics { heading() }
                            .animateItem(fade, placement, fade)
                    )
                }
                item(key = "theme") {
                    ListItem(
                        selected = false,
                        onClick = onTheme,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusProperties { if (snackbarAction) down = snackbarFocus }
                            .animateItem(fade, placement, fade),
                        headlineContent = { Text(text = stringResource(R.string.theme)) },
                        trailingContent = { Text(text = stringResource(themeMode.labelRes)) },
                        colors = tvCardColors(),
                        scale = TvCardScale,
                        shape = ListItemDefaults.shape(shape = TvMaterialTheme.shapes.medium)
                    )
                }
            }
        }
    }
}

@Composable
private fun TvSnackbarHost(
    hostState: SnackbarHostState,
    actionFocus: FocusRequester,
    upFocus: FocusRequester
) {
    SnackbarHost(hostState = hostState) { data ->
        val actionLabel = data.visuals.actionLabel
        Surface(
            modifier = Modifier.widthIn(max = TvMaxPaneWidth),
            shape = TvMaterialTheme.shapes.medium,
            colors = SurfaceDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = TvMaterialTheme.colorScheme.onSurface
            ),
            border = Border(
                border = BorderStroke(1.dp, TvMaterialTheme.colorScheme.borderVariant),
                shape = TvMaterialTheme.shapes.medium
            )
        ) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = TvMinTouchTarget)
                    .padding(
                        start = 16.dp,
                        top = 8.dp,
                        end = if (actionLabel != null) 8.dp else 16.dp,
                        bottom = 8.dp
                    ),
                horizontalArrangement = Arrangement.spacedBy(TvItemSpacing),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = data.visuals.message,
                    style = TvMaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (actionLabel != null) {
                    Button(
                        onClick = {
                            upFocus.requestFocusSafely()
                            data.performAction()
                        },
                        modifier = Modifier
                            .heightIn(min = TvMinTouchTarget)
                            .focusRequester(actionFocus)
                            .focusProperties { up = upFocus },
                        colors = tvPrimaryButtonColors(),
                        scale = TvButtonScale
                    ) {
                        Text(text = actionLabel, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
internal fun TvThemeDialog(
    current: ThemeMode,
    onDismiss: () -> Unit,
    onSelect: (ThemeMode) -> Unit
) {
    val focus = remember { FocusRequester() }
    val scrollState = rememberScrollState()

    Dialog(onDismissRequest = onDismiss, properties = dialogProperties()) {
        val windowInfo = LocalWindowInfo.current
        var focusedOnWindow by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { focus.requestFocusSafely() }
        LaunchedEffect(windowInfo.isWindowFocused) {
            if (windowInfo.isWindowFocused && !focusedOnWindow) {
                focusedOnWindow = true
                focus.requestFocusSafely()
            }
        }
        Surface(
            modifier = Modifier.widthIn(min = TvDialogMinWidth, max = TvDialogMaxWidth),
            shape = MaterialTheme.shapes.extraLarge,
            colors = SurfaceDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = TvMaterialTheme.colorScheme.onSurface
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(TvDialogPadding),
                verticalArrangement = Arrangement.spacedBy(TvListHorizontalPadding)
            ) {
                Text(
                    text = stringResource(R.string.theme),
                    style = TvMaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() }
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(scrollState, enabled = scrollState.canScrollForward || scrollState.canScrollBackward)
                        .padding(vertical = 4.dp)
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(SmallSpacing)
                ) {
                    ThemeMode.entries.forEach { mode ->
                        val selected = mode == current
                        val interactionSource = remember { MutableInteractionSource() }
                        val focused by interactionSource.collectIsFocusedAsState()
                        ListItem(
                            selected = selected,
                            onClick = { onSelect(mode) },
                            interactionSource = interactionSource,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (selected) Modifier.focusRequester(focus) else Modifier),
                            leadingContent = {
                                RadioButton(
                                    selected = selected,
                                    onClick = null,
                                    colors = tvRadioButtonColors(focused = focused)
                                )
                            },
                            headlineContent = { Text(text = stringResource(mode.labelRes)) },
                            colors = tvDialogOptionColors(),
                            scale = TvCardScale,
                            shape = ListItemDefaults.shape(shape = TvMaterialTheme.shapes.medium)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = TvMinTouchTarget),
                        colors = tvPrimaryButtonColors(),
                        scale = TvButtonScale
                    ) {
                        Text(text = stringResource(R.string.ok))
                    }
                }
            }
        }
    }
}

@Composable
internal fun TvConfirmUrlDialog(
    url: String,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    val focus = remember { FocusRequester() }
    val masked = remember(url) { maskDohUrl(url) }

    Dialog(onDismissRequest = onDismiss, properties = dialogProperties()) {
        val windowInfo = LocalWindowInfo.current
        var focusedOnWindow by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { focus.requestFocusSafely() }
        LaunchedEffect(windowInfo.isWindowFocused) {
            if (windowInfo.isWindowFocused && !focusedOnWindow) {
                focusedOnWindow = true
                focus.requestFocusSafely()
            }
        }
        Surface(
            modifier = Modifier.widthIn(min = TvDialogMinWidth, max = TvDialogMaxWidth),
            shape = MaterialTheme.shapes.extraLarge,
            colors = SurfaceDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = TvMaterialTheme.colorScheme.onSurface
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(TvDialogPadding),
                verticalArrangement = Arrangement.spacedBy(TvListHorizontalPadding)
            ) {
                Text(
                    text = stringResource(R.string.server_url),
                    style = TvMaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = masked,
                    style = TvMaterialTheme.typography.bodyMedium,
                    color = TvMaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TvItemSpacing, Alignment.End)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = TvMinTouchTarget),
                        colors = tvOutlinedButtonColors(),
                        border = tvOutlinedButtonBorder(),
                        scale = TvOutlinedButtonScale
                    ) {
                        Text(text = stringResource(R.string.cancel))
                    }
                    Button(
                        onClick = onSave,
                        modifier = Modifier
                            .heightIn(min = TvMinTouchTarget)
                            .focusRequester(focus),
                        colors = tvPrimaryButtonColors(),
                        scale = TvButtonScale
                    ) {
                        Text(text = stringResource(R.string.save))
                    }
                }
            }
        }
    }
}

@Composable
internal fun TvUrlDialog(
    current: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val state = rememberTextFieldState()
    val url = dohUrl(state.text.toString())
    val focus = remember { FocusRequester() }
    val maskedCurrent = remember(current) { current.takeIf { it.isNotEmpty() }?.let(::maskDohUrl) }
    val invalid = state.text.isNotBlank() && url == null

    Dialog(onDismissRequest = onDismiss, properties = dialogProperties()) {
        val windowInfo = LocalWindowInfo.current
        var focusedOnWindow by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { focus.requestFocusSafely() }
        LaunchedEffect(windowInfo.isWindowFocused) {
            if (windowInfo.isWindowFocused && !focusedOnWindow) {
                focusedOnWindow = true
                focus.requestFocusSafely()
            }
        }
        Surface(
            modifier = Modifier.widthIn(min = TvDialogMinWidth, max = TvDialogMaxWidth),
            shape = MaterialTheme.shapes.extraLarge,
            colors = SurfaceDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = TvMaterialTheme.colorScheme.onSurface
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(TvDialogPadding),
                verticalArrangement = Arrangement.spacedBy(TvListHorizontalPadding)
            ) {
                Text(
                    text = stringResource(R.string.server_url),
                    style = TvMaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() }
                )
                if (maskedCurrent != null) {
                    Text(
                        text = maskedCurrent,
                        style = TvMaterialTheme.typography.bodyMedium,
                        color = TvMaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    state = state,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus),
                    shape = OutlinedTextFieldDefaults.roundedShape,
                    colors = OutlinedTextFieldDefaults.tonalColors(),
                    labelPosition = TextFieldLabelPosition.Inside(),
                    label = {
                        Material3Text(
                            text = stringResource(
                                if (maskedCurrent != null) R.string.server_url_new_label else R.string.server_url_label
                            )
                        )
                    },
                    placeholder = { Material3Text(text = stringResource(R.string.server_url_placeholder)) },
                    supportingText = if (invalid) {
                        { Material3Text(text = stringResource(R.string.server_url_invalid)) }
                    } else {
                        null
                    },
                    isError = invalid,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                        showKeyboardOnFocus = false
                    ),
                    onKeyboardAction = { url?.let(onSave) },
                    lineLimits = TextFieldLineLimits.SingleLine
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TvItemSpacing, Alignment.End)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = TvMinTouchTarget),
                        colors = tvOutlinedButtonColors(),
                        border = tvOutlinedButtonBorder(),
                        scale = TvOutlinedButtonScale
                    ) {
                        Text(text = stringResource(R.string.cancel))
                    }
                    Button(
                        onClick = { url?.let(onSave) },
                        enabled = url != null,
                        modifier = Modifier.heightIn(min = TvMinTouchTarget),
                        colors = tvPrimaryButtonColors(),
                        scale = TvButtonScale
                    ) {
                        Text(text = stringResource(R.string.save))
                    }
                }
            }
        }
    }
}

@Composable
private fun tvCardColors(): ListItemColors = ListItemDefaults.colors(
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    contentColor = TvMaterialTheme.colorScheme.onSurface,
    focusedContainerColor = TvMaterialTheme.colorScheme.inverseSurface,
    focusedContentColor = TvMaterialTheme.colorScheme.inverseOnSurface,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    disabledContentColor = TvMaterialTheme.colorScheme.onSurface
)

@Composable
private fun tvDialogOptionColors(): ListItemColors = ListItemDefaults.colors(
    containerColor = Color.Transparent,
    contentColor = TvMaterialTheme.colorScheme.onSurface,
    focusedContainerColor = TvMaterialTheme.colorScheme.inverseSurface,
    focusedContentColor = TvMaterialTheme.colorScheme.inverseOnSurface,
    selectedContainerColor = Color.Transparent,
    selectedContentColor = TvMaterialTheme.colorScheme.onSurface,
    focusedSelectedContainerColor = TvMaterialTheme.colorScheme.inverseSurface,
    focusedSelectedContentColor = TvMaterialTheme.colorScheme.inverseOnSurface
)

@Composable
private fun tvPrimaryButtonColors(): ButtonColors = ButtonDefaults.colors(
    containerColor = TvMaterialTheme.colorScheme.secondaryContainer,
    contentColor = TvMaterialTheme.colorScheme.onSecondaryContainer,
    focusedContainerColor = TvMaterialTheme.colorScheme.inverseSurface,
    focusedContentColor = TvMaterialTheme.colorScheme.inverseOnSurface,
    pressedContainerColor = TvMaterialTheme.colorScheme.inverseSurface,
    pressedContentColor = TvMaterialTheme.colorScheme.inverseOnSurface
)

@Composable
private fun tvOutlinedButtonColors(): ButtonColors = OutlinedButtonDefaults.colors(
    containerColor = Color.Transparent,
    contentColor = TvMaterialTheme.colorScheme.onSurface,
    focusedContainerColor = TvMaterialTheme.colorScheme.inverseSurface,
    focusedContentColor = TvMaterialTheme.colorScheme.inverseOnSurface,
    pressedContainerColor = TvMaterialTheme.colorScheme.inverseSurface,
    pressedContentColor = TvMaterialTheme.colorScheme.inverseOnSurface
)

@Composable
private fun tvOutlinedButtonBorder() = OutlinedButtonDefaults.border(
    border = Border(
        border = BorderStroke(1.dp, TvMaterialTheme.colorScheme.border),
        shape = CircleShape
    ),
    focusedBorder = Border.None
)

// Explicit colors also bypass tv-material 1.1.0 ColorScheme.defaultRadioButtonColorsCached across theme switches.
@Composable
private fun tvRadioButtonColors(focused: Boolean) = RadioButtonDefaults.colors(
    selectedColor = if (focused) TvMaterialTheme.colorScheme.inverseOnSurface else TvMaterialTheme.colorScheme.primary,
    unselectedColor = if (focused) TvMaterialTheme.colorScheme.inverseOnSurface else TvMaterialTheme.colorScheme.onSurfaceVariant,
    disabledSelectedColor = TvMaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
    disabledUnselectedColor = TvMaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
)

// Explicit colors adapt Switch contrast to focused inverseSurface and bypass tv-material 1.1.0's stale cache.
@Composable
private fun tvSwitchColors(focused: Boolean): SwitchColors {
    val scheme = TvMaterialTheme.colorScheme
    val container = MaterialTheme.colorScheme.surfaceContainer
    return if (focused) {
        val trackSurface = scheme.inverseSurface
        val fg = scheme.inverseOnSurface
        SwitchDefaults.colors(
            checkedThumbColor = trackSurface,
            checkedTrackColor = scheme.inversePrimary,
            checkedBorderColor = Color.Transparent,
            checkedIconColor = scheme.inversePrimary,
            uncheckedThumbColor = fg.copy(alpha = 0.72f).compositeOver(trackSurface),
            uncheckedTrackColor = fg.copy(alpha = 0.12f).compositeOver(trackSurface),
            uncheckedBorderColor = fg.copy(alpha = 0.6f).compositeOver(trackSurface),
            uncheckedIconColor = trackSurface,
            disabledCheckedThumbColor = fg.copy(alpha = 0.7f).compositeOver(trackSurface),
            disabledCheckedTrackColor = fg.copy(alpha = 0.24f).compositeOver(trackSurface),
            disabledCheckedBorderColor = Color.Transparent,
            disabledCheckedIconColor = trackSurface,
            disabledUncheckedThumbColor = fg.copy(alpha = 0.38f).compositeOver(trackSurface),
            disabledUncheckedTrackColor = fg.copy(alpha = 0.12f).compositeOver(trackSurface),
            disabledUncheckedBorderColor = fg.copy(alpha = 0.24f).compositeOver(trackSurface),
            disabledUncheckedIconColor = trackSurface
        )
    } else {
        SwitchDefaults.colors(
            checkedThumbColor = scheme.onPrimary,
            checkedTrackColor = scheme.primary,
            checkedBorderColor = Color.Transparent,
            checkedIconColor = scheme.onPrimaryContainer,
            uncheckedThumbColor = scheme.border,
            uncheckedTrackColor = scheme.surfaceVariant,
            uncheckedBorderColor = scheme.border,
            uncheckedIconColor = scheme.surfaceVariant,
            disabledCheckedThumbColor = scheme.onSurface.copy(alpha = 0.72f).compositeOver(container),
            disabledCheckedTrackColor = scheme.onSurface.copy(alpha = 0.22f).compositeOver(container),
            disabledCheckedBorderColor = Color.Transparent,
            disabledCheckedIconColor = container,
            disabledUncheckedThumbColor = scheme.onSurface.copy(alpha = 0.38f).compositeOver(container),
            disabledUncheckedTrackColor = scheme.surfaceVariant.copy(alpha = 0.12f).compositeOver(container),
            disabledUncheckedBorderColor = scheme.onSurface.copy(alpha = 0.12f).compositeOver(container),
            disabledUncheckedIconColor = scheme.surfaceVariant.copy(alpha = 0.38f).compositeOver(container)
        )
    }
}

@Composable
private fun TvSwitchThumb(checked: Boolean) {
    Icon(
        painter = painterResource(if (checked) R.drawable.ic_check else R.drawable.ic_close),
        contentDescription = null,
        modifier = Modifier.size(SwitchDefaults.IconSize)
    )
}

private fun FocusRequester.requestFocusSafely() {
    val _ = runCatching { requestFocus() }
}
