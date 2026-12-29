package com.vasilispngs.adblock.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemColors
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Text
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.data.ThemeMode
import com.vasilispngs.adblock.vpn.TunnelState
import com.vasilispngs.adblock.vpn.maskDohUrl

private val TvNavRailWidth = 240.dp
private val TvPaneGap = 32.dp
private val TvListHorizontalPadding = 16.dp
private val TvItemSpacing = 12.dp
private val TvSectionSpacing = 20.dp
private val TvMaxPaneWidth = 640.dp
private val TvBrandIconSize = 20.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    var focusContent by remember { mutableStateOf(true) }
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
            val railWidth = if (wide) TvNavRailWidth else (maxWidth * 0.36f).coerceAtMost(TvNavRailWidth)
            val paneGap = if (wide) TvPaneGap else TvItemSpacing
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = horizontalOverscan, vertical = TvOverscanVertical)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = TvSectionSpacing),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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

                    Row(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .width(railWidth)
                                .fillMaxHeight()
                                .focusRestorer(),
                            verticalArrangement = Arrangement.spacedBy(SmallSpacing)
                        ) {
                            TvNavItem(
                                icon = R.drawable.ic_shield,
                                label = R.string.protection,
                                selected = current == Screen.Home,
                                onFocus = { onSelectScreen(Screen.Home) },
                                onClick = {
                                    onSelectScreen(Screen.Home)
                                    focusContent = true
                                }
                            )
                            TvNavItem(
                                icon = R.drawable.ic_settings,
                                label = R.string.settings,
                                selected = current == Screen.Settings,
                                onFocus = { onSelectScreen(Screen.Settings) },
                                onClick = {
                                    onSelectScreen(Screen.Settings)
                                    focusContent = true
                                }
                            )
                        }

                        Spacer(modifier = Modifier.width(paneGap))

                        val bottomPadding = TvListHorizontalPadding + with(density) { snackbarHeight.toDp() }
                        NavDisplay(
                            backStack = backStack,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onBack = {
                                onBack()
                                focusContent = true
                            },
                            transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
                            popTransitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
                            predictivePopTransitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) }
                        ) { screen ->
                            NavEntry(screen) {
                                when (screen) {
                                    Screen.Home -> TvProtectionPane(
                                        listState = homeListState,
                                        focus = homeFocus,
                                        focusContent = focusContent,
                                        onFocusConsumed = { focusContent = false },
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
                                        focusContent = focusContent,
                                        onFocusConsumed = { focusContent = false },
                                        bottomPadding = bottomPadding,
                                        themeMode = themeMode,
                                        onTheme = onTheme
                                    )
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .onSizeChanged { snackbarHeight = it.height }
                ) {
                    SnackbarHost(hostState = snackbarHostState)
                }
            }
        }
    }
}

@Composable
private fun TvNavItem(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    selected: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit
) {
    ListItem(
        selected = selected,
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { if (it.isFocused) onFocus() },
        leadingContent = {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(ListItemDefaults.IconSizeDense)
            )
        },
        headlineContent = {
            Text(text = stringResource(label))
        },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = TvMaterialTheme.colorScheme.onSurfaceVariant,
            focusedContainerColor = TvMaterialTheme.colorScheme.inverseSurface,
            focusedContentColor = TvMaterialTheme.colorScheme.inverseOnSurface,
            selectedContainerColor = TvMaterialTheme.colorScheme.secondaryContainer,
            selectedContentColor = TvMaterialTheme.colorScheme.onSecondaryContainer,
            focusedSelectedContainerColor = TvMaterialTheme.colorScheme.inverseSurface,
            focusedSelectedContentColor = TvMaterialTheme.colorScheme.inverseOnSurface
        ),
        scale = ListItemDefaults.scale(focusedScale = 1f),
        shape = ListItemDefaults.shape(shape = TvMaterialTheme.shapes.medium)
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TvProtectionPane(
    listState: LazyListState,
    focus: FocusRequester,
    focusContent: Boolean,
    onFocusConsumed: () -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp,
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
            focus.requestFocus()
            onFocusConsumed()
        }
    }

    val on = uiState.tunnel != TunnelState.Off
    val lockdown = uiState.tunnel == TunnelState.Lockdown
    val locked = uiState.tunnel == TunnelState.AlwaysOn || lockdown
    val lockedWithoutSettings = locked && !uiState.vpnSettings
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = TvMaxPaneWidth)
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
                    val lockedSwitch = @Composable {
                        Switch(
                            checked = true,
                            onCheckedChange = null,
                            enabled = false,
                            thumbContent = { TvSwitchThumb(checked = true) }
                        )
                    }
                    if (uiState.vpnSettings) {
                        val openVpnSettings = stringResource(R.string.open_vpn_settings)
                        ListItem(
                            selected = false,
                            onClick = onVpnSettings,
                            modifier = animated
                                .focusRequester(focus)
                                .semantics { onClick(label = openVpnSettings, action = null) },
                            headlineContent = { Text(text = stringResource(uiState.tunnel.labelRes)) },
                            trailingContent = lockedSwitch,
                            colors = tvCardColors(),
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
                                lockedSwitch()
                            }
                        }
                    }
                } else {
                    ListItem(
                        selected = false,
                        onClick = { onEnabledChange(!on) },
                        modifier = animated
                            .focusRequester(focus)
                            .semantics {
                                role = Role.Switch
                                toggleableState = ToggleableState(on)
                            },
                        headlineContent = { Text(text = stringResource(uiState.tunnel.labelRes)) },
                        trailingContent = {
                            Switch(
                                checked = on,
                                onCheckedChange = null,
                                thumbContent = { TvSwitchThumb(checked = on) }
                            )
                        },
                        colors = tvCardColors(),
                        shape = ListItemDefaults.shape(shape = TvMaterialTheme.shapes.medium)
                    )
                }
            }

            items(rows, key = { row -> row.name }) { row ->
                val animated = Modifier
                    .fillMaxWidth()
                    .animateItem(fade, placement, fade)
                val cardModifier = if (row == HomeRow.Url && lockedWithoutSettings) {
                    animated.focusRequester(focus)
                } else {
                    animated
                }
                when (row) {
                    HomeRow.Url -> {
                        ListItem(
                            selected = false,
                            onClick = onUrl,
                            enabled = uiState.tunnel != TunnelState.Connecting && !uiState.checkingUrl,
                            modifier = cardModifier,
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
                            shape = ListItemDefaults.shape(shape = TvMaterialTheme.shapes.medium)
                        )
                    }

                    HomeRow.ServerFailure -> {
                        uiState.serverFailure ?: return@items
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
                        val server = uiState.privateDnsServer ?: return@items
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
        shape = ListItemDefaults.shape(shape = TvMaterialTheme.shapes.medium)
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TvSettingsPane(
    listState: LazyListState,
    focus: FocusRequester,
    focusContent: Boolean,
    onFocusConsumed: () -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp,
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
            focus.requestFocus()
            onFocusConsumed()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = TvMaxPaneWidth)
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
                        .padding(bottom = SmallSpacing)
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
                        .focusRequester(focus)
                        .animateItem(fade, placement, fade),
                    headlineContent = { Text(text = stringResource(R.string.theme)) },
                    trailingContent = { Text(text = stringResource(themeMode.labelRes)) },
                    colors = tvCardColors(),
                    shape = ListItemDefaults.shape(shape = TvMaterialTheme.shapes.medium)
                )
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
private fun TvSwitchThumb(checked: Boolean) {
    Icon(
        painter = painterResource(if (checked) R.drawable.ic_check else R.drawable.ic_close),
        contentDescription = null,
        modifier = Modifier.size(SwitchDefaults.IconSize)
    )
}
