package com.vasilispngs.adblock.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.net.VpnService
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.NavDisplay
import androidx.window.core.layout.WindowSizeClass
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.data.SelfUpdate
import com.vasilispngs.adblock.data.ThemeMode
import com.vasilispngs.adblock.ui.components.BarAction
import com.vasilispngs.adblock.ui.components.CompactMargin
import com.vasilispngs.adblock.ui.components.ConfirmUrlDialog
import com.vasilispngs.adblock.ui.components.ContentMargin
import com.vasilispngs.adblock.ui.components.MaxListWidth
import com.vasilispngs.adblock.ui.components.SharedAxisTransitions
import com.vasilispngs.adblock.ui.components.SmallSpacing
import com.vasilispngs.adblock.ui.components.SnackbarMargin
import com.vasilispngs.adblock.ui.components.TV_RAIL_ITEM_FOCUS_SCALE
import com.vasilispngs.adblock.ui.components.ThemeDialog
import com.vasilispngs.adblock.ui.components.TvOverscanHorizontal
import com.vasilispngs.adblock.ui.components.TvOverscanVertical
import com.vasilispngs.adblock.ui.components.TvPivotScroll
import com.vasilispngs.adblock.ui.components.TvSnackbarHost
import com.vasilispngs.adblock.ui.components.UrlDialog
import com.vasilispngs.adblock.ui.components.WideMargin
import com.vasilispngs.adblock.ui.components.isTelevision
import com.vasilispngs.adblock.ui.components.rememberCollapsibleScrollBehavior
import com.vasilispngs.adblock.ui.components.requestFocusSafely
import com.vasilispngs.adblock.ui.components.tvFocusScale
import com.vasilispngs.adblock.vpn.DohResult
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer

private val TvBrandIconSize = 20.dp
private val TvRailHeaderStartPadding = 20.dp
private val TvRailExpandedBreakpoint = WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND.dp
private val TvWideBreakpoint = WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND.dp

@Serializable
internal sealed interface Screen : NavKey {
    @Serializable
    data object Home : Screen

    @Serializable
    data object Settings : Screen
}

private enum class TvDestination(
    @StringRes val labelRes: Int,
    @DrawableRes val iconRes: Int,
    val screen: Screen
) {
    Protection(R.string.protection, R.drawable.ic_shield, Screen.Home),
    Settings(R.string.settings, R.drawable.ic_settings, Screen.Settings)
}

@Composable
fun AdblockApp(
    viewModel: DnsViewModel,
    themeMode: ThemeMode,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val selfUpdate by viewModel.selfUpdate.collectAsStateWithLifecycle()
    val updateConfirmation by viewModel.updateConfirmation.collectAsStateWithLifecycle()
    ReportDrawnWhen { uiState.loaded }
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val resources = LocalResources.current
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.refresh()
    }
    val requestBattery = {
        if (!context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)) {
            launchSettings(settingsLauncher, batterySettingsIntents(context))
        }
    }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) viewModel.connect() else viewModel.cancel()
    }
    val startTunnel = {
        val intent = VpnService.prepare(context)
        if (intent == null) {
            viewModel.connect()
        } else {
            try {
                consent.launch(intent)
            } catch (_: ActivityNotFoundException) {
                viewModel.cancel()
            }
        }
    }
    val activity = LocalActivity.current
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        startTunnel()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.checkSelfUpdate() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    if (uiState.readyToConnect) {
        SideEffect(Unit) {
            viewModel.connectRequestHandled()
            if (askForNotifications(context, activity)) {
                notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                startTunnel()
            }
        }
    }

    updateConfirmation?.let { confirmation ->
        SideEffect(confirmation) {
            viewModel.updateConfirmationShown(confirmation)
            if (runCatching { context.startActivity(confirmation) }.isFailure) {
                viewModel.updateConfirmationFailed(confirmation)
            }
        }
    }

    uiState.failure?.let { failure ->
        LaunchedEffect(failure) {
            snackbarHostState.showSnackbar(failure.text(resources))
            viewModel.failureShown()
        }
    }

    if (uiState.loaded) {
        AdblockApp(
            uiState = uiState,
            snackbarHostState = snackbarHostState,
            onEnabledChange = { enabled -> if (enabled) viewModel.turnOn() else viewModel.turnOff() },
            onUrlChange = viewModel::setUrl,
            onRetryServer = viewModel::recheckServer,
            onPendingUrlCleared = viewModel::pendingUrlCleared,
            onPrivateDns = { openSettings(context, Settings.ACTION_WIRELESS_SETTINGS) },
            onVpnSettings = { openSettings(context, Settings.ACTION_VPN_SETTINGS) },
            onBatteryOptimization = requestBattery,
            onAppSettings = { launchSettings(settingsLauncher, listOf(appDetailsIntent(context))) },
            themeMode = themeMode,
            onThemeChange = viewModel::setThemeMode,
            selfUpdate = selfUpdate,
            onUpdateApp = viewModel::updateApp,
            modifier = modifier
        )
    }
}

@Composable
internal fun AdblockApp(
    uiState: DnsUiState,
    snackbarHostState: SnackbarHostState,
    onEnabledChange: (Boolean) -> Unit,
    onUrlChange: (String, Boolean) -> Unit,
    onPrivateDns: () -> Unit,
    onVpnSettings: () -> Unit,
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    selfUpdate: SelfUpdate,
    onUpdateApp: () -> Unit,
    modifier: Modifier = Modifier,
    onRetryServer: () -> Unit = {},
    onPendingUrlCleared: () -> Unit = {},
    onBatteryOptimization: () -> Unit = {},
    onAppSettings: () -> Unit = {},
    television: Boolean = isTelevision()
) {
    val backStack = rememberSerializable(serializer = serializer()) { NavBackStack<Screen>(Screen.Home) }
    val current = backStack.last()
    var editing by rememberSaveable { mutableStateOf(false) }
    var enableAfterSave by rememberSaveable { mutableStateOf(false) }
    var themeDialog by rememberSaveable { mutableStateOf(false) }
    val homeListState = rememberLazyListState()
    val settingsListState = rememberLazyListState()
    val homeBarState = rememberTopAppBarState()
    val settingsBarState = rememberTopAppBarState()
    val homeFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val resources = LocalResources.current
    val hasMessage = uiState.failure != null

    LaunchedEffect(selfUpdate, hasMessage) {
        if (hasMessage || selfUpdate == SelfUpdate.Idle) return@LaunchedEffect
        val result = when (selfUpdate) {
            SelfUpdate.Available -> snackbarHostState.showSnackbar(
                message = resources.getString(R.string.self_update_available),
                actionLabel = resources.getString(R.string.self_update_action),
                duration = SnackbarDuration.Indefinite
            )
            SelfUpdate.Downloading -> snackbarHostState.showSnackbar(
                message = resources.getString(R.string.self_update_downloading),
                duration = SnackbarDuration.Indefinite
            )
            SelfUpdate.Installing -> snackbarHostState.showSnackbar(
                message = resources.getString(R.string.self_update_installing),
                duration = SnackbarDuration.Indefinite
            )
            SelfUpdate.Failed -> snackbarHostState.showSnackbar(
                message = resources.getString(R.string.self_update_failed),
                actionLabel = resources.getString(R.string.try_again),
                duration = SnackbarDuration.Indefinite
            )
            SelfUpdate.Idle -> return@LaunchedEffect
        }
        if (result == SnackbarResult.ActionPerformed) onUpdateApp()
    }

    val proposedUrl = uiState.pendingUrl
    LaunchedEffect(proposedUrl) {
        if (proposedUrl != null) {
            themeDialog = false
            backStack.subList(1, backStack.size).clear()
        }
    }

    val goBack: () -> Unit = {
        if (backStack.size > 1) {
            val _ = backStack.removeLastOrNull()
        }
    }
    val openSettings: () -> Unit = {
        if (backStack.last() != Screen.Settings) backStack.add(Screen.Settings)
    }
    val selectScreen: (Screen) -> Unit = { screen ->
        when (screen) {
            Screen.Home -> if (backStack.size > 1) backStack.subList(1, backStack.size).clear()
            Screen.Settings -> openSettings()
        }
    }
    val handleEnabledChange: (Boolean) -> Unit = { enabled ->
        if (enabled && uiState.checkingUrl) {
            Unit
        } else if (enabled && uiState.url.isEmpty()) {
            enableAfterSave = true
            editing = true
        } else {
            onEnabledChange(enabled)
        }
    }
    val openUrlEditor: () -> Unit = {
        enableAfterSave = false
        editing = true
    }

    if (television) {
        TvAdblockShell(
            backStack = backStack,
            homeListState = homeListState,
            settingsListState = settingsListState,
            homeFocus = homeFocus,
            settingsFocus = settingsFocus,
            uiState = uiState,
            snackbarHostState = snackbarHostState,
            themeMode = themeMode,
            onSelectScreen = selectScreen,
            onBack = goBack,
            onEnabledChange = handleEnabledChange,
            onUrl = openUrlEditor,
            onRetryServer = onRetryServer,
            onPrivateDns = onPrivateDns,
            onVpnSettings = onVpnSettings,
            onBatteryOptimization = onBatteryOptimization,
            onAppSettings = onAppSettings,
            onTheme = { themeDialog = true },
            modifier = modifier
        )
    } else {
        MobileAdblockShell(
            backStack = backStack,
            current = current,
            homeListState = homeListState,
            settingsListState = settingsListState,
            homeBarState = homeBarState,
            settingsBarState = settingsBarState,
            homeFocus = homeFocus,
            settingsFocus = settingsFocus,
            uiState = uiState,
            snackbarHostState = snackbarHostState,
            themeMode = themeMode,
            onOpenSettings = openSettings,
            onBack = goBack,
            onEnabledChange = handleEnabledChange,
            onUrl = openUrlEditor,
            onRetryServer = onRetryServer,
            onPrivateDns = onPrivateDns,
            onVpnSettings = onVpnSettings,
            onBatteryOptimization = onBatteryOptimization,
            onAppSettings = onAppSettings,
            onTheme = { themeDialog = true },
            modifier = modifier
        )
    }

    if (themeDialog) {
        ThemeDialog(
            current = themeMode,
            television = television,
            onDismiss = { themeDialog = false },
            onSelect = onThemeChange
        )
    }

    if (proposedUrl != null) {
        ConfirmUrlDialog(
            url = proposedUrl,
            television = television,
            onDismiss = {
                editing = false
                enableAfterSave = false
                onPendingUrlCleared()
            },
            onSave = {
                editing = false
                enableAfterSave = false
                onPendingUrlCleared()
                onUrlChange(proposedUrl, false)
            }
        )
    } else if (editing) {
        UrlDialog(
            current = uiState.url,
            television = television,
            onDismiss = {
                editing = false
                enableAfterSave = false
            },
            onSave = { url ->
                val connect = enableAfterSave
                editing = false
                enableAfterSave = false
                onUrlChange(url, connect)
            }
        )
    }
}

@Composable
private fun MobileAdblockShell(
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
private fun TvAdblockShell(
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

private fun DohResult.text(resources: Resources): String =
    if (this is DohResult.Rejected) {
        resources.getString(R.string.server_rejected, status)
    } else {
        resources.getString(R.string.server_unreachable)
    }

private fun askForNotifications(context: Context, activity: Activity?): Boolean =
    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
        activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == false

@SuppressLint("BatteryLife")
private fun batterySettingsIntents(context: Context): List<Intent> {
    val packageUri = "package:${context.packageName}".toUri()
    return listOf(
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri),
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        appDetailsIntent(context)
    )
}

private fun appDetailsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())

private fun launchSettings(launcher: ManagedActivityResultLauncher<Intent, *>, intents: List<Intent>) {
    for (intent in intents) {
        try {
            launcher.launch(intent)
            return
        } catch (_: ActivityNotFoundException) {
        }
    }
}

private fun openSettings(context: Context, action: String) {
    try {
        context.startActivity(Intent(action))
    } catch (_: ActivityNotFoundException) {
    }
}
