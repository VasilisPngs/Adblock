@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalSharedAxisNavigationTransitions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.ScrimDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.isCrossWindowBlurEnabled
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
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
import com.vasilispngs.adblock.vpn.DohResult
import com.vasilispngs.adblock.vpn.TunnelState
import com.vasilispngs.adblock.vpn.dohUrl
import com.vasilispngs.adblock.vpn.maskDohUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer

private val CompactMargin = 16.dp
private val ContentMargin = 16.dp
private val WideMargin = 24.dp
private val SnackbarMargin = 12.dp
private val MaxListWidth = WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND.dp
internal val SmallSpacing = 8.dp
private val HeaderSpacing = 20.dp
internal val TvOverscanHorizontal = 48.dp
internal val TvOverscanVertical = 27.dp
private val DialogBlurRadius = 15.dp
private const val BLURRED_SCRIM_ALPHA = 0.2f

@Serializable
internal sealed interface Screen : NavKey {
    @Serializable
    data object Home : Screen

    @Serializable
    data object Settings : Screen
}

@Composable
fun DnsScreen(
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
        DnsScreen(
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
internal fun DnsScreen(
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
        TvDnsScreen(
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
        val windowInfo = currentWindowAdaptiveInfoV2()
        val margin = if (windowInfo.windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)) {
            WideMargin
        } else {
            CompactMargin
        }
        val window = LocalWindow.current
        val navigationBarScrim = WindowInsets.navigationBars.getBottom(LocalDensity.current) > 0
        SideEffect(window, navigationBarScrim) { window?.isNavigationBarContrastEnforced = navigationBarScrim }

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
                                        onClick = goBack,
                                        modifier = Modifier.focusProperties { down = settingsFocus }
                                    )
                                }
                            },
                            actions = {
                                if (screen == Screen.Home) {
                                    BarAction(
                                        icon = R.drawable.ic_settings,
                                        label = stringResource(R.string.settings),
                                        onClick = openSettings,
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
                        Screen.Home -> HomeView(
                            listState = homeListState,
                            barState = homeBarState,
                            nestedScroll = scrollBehavior?.nestedScrollConnection,
                            canScroll = canScroll,
                            focus = homeFocus,
                            contentPadding = contentPadding,
                            uiState = uiState,
                            onEnabledChange = handleEnabledChange,
                            onUrl = openUrlEditor,
                            onRetryServer = onRetryServer,
                            onPrivateDns = onPrivateDns,
                            onVpnSettings = onVpnSettings,
                            onBatteryOptimization = onBatteryOptimization,
                            onAppSettings = onAppSettings
                        )
                        Screen.Settings -> SettingsView(
                            listState = settingsListState,
                            barState = settingsBarState,
                            nestedScroll = scrollBehavior?.nestedScrollConnection,
                            canScroll = canScroll,
                            focus = settingsFocus,
                            contentPadding = contentPadding,
                            themeMode = themeMode,
                            onTheme = { themeDialog = true }
                        )
                    }
                }
            }
        }
        val density = LocalDensity.current
        val scrimColor = HorizontalSharedAxisNavigationTransitions.scrimColor
        NavDisplay(
            backStack = backStack,
            modifier = modifier,
            onBack = goBack,
            transitionSpec = { HorizontalSharedAxisNavigationTransitions.forwardTransform() },
            popTransitionSpec = { HorizontalSharedAxisNavigationTransitions.backwardTransform() },
            predictivePopTransformSpec = { backEvent ->
                HorizontalSharedAxisNavigationTransitions.predictiveBackTransform(backEvent, density, scrimColor)
            }
        ) { screen -> NavEntry(screen, content = content) }
    }

    if (themeDialog) {
        if (television) {
            TvThemeDialog(
                current = themeMode,
                onDismiss = { themeDialog = false },
                onSelect = onThemeChange
            )
        } else {
            ThemeDialog(
                current = themeMode,
                onDismiss = { themeDialog = false },
                onSelect = onThemeChange
            )
        }
    }

    if (proposedUrl != null) {
        val dismissProposed = {
            editing = false
            enableAfterSave = false
            onPendingUrlCleared()
        }
        val saveProposed = {
            editing = false
            enableAfterSave = false
            onPendingUrlCleared()
            onUrlChange(proposedUrl, false)
        }
        if (television) {
            TvConfirmUrlDialog(
                url = proposedUrl,
                onDismiss = dismissProposed,
                onSave = saveProposed
            )
        } else {
            ConfirmUrlDialog(
                url = proposedUrl,
                onDismiss = dismissProposed,
                onSave = saveProposed
            )
        }
    } else if (editing) {
        val dismissEditor = {
            editing = false
            enableAfterSave = false
        }
        val saveEditor: (String) -> Unit = { url ->
            val connect = enableAfterSave
            editing = false
            enableAfterSave = false
            onUrlChange(url, connect)
        }
        if (television) {
            TvUrlDialog(
                current = uiState.url,
                onDismiss = dismissEditor,
                onSave = saveEditor
            )
        } else {
            UrlDialog(
                current = uiState.url,
                onDismiss = dismissEditor,
                onSave = saveEditor
            )
        }
    }
}

internal enum class HomeRow {
    Url,
    ServerFailure,
    AlwaysOn,
    Lockdown,
    BackgroundRestricted,
    BatteryOptimization,
    PrivateDns
}

@Composable
private fun HomeView(
    listState: LazyListState,
    barState: TopAppBarState,
    nestedScroll: NestedScrollConnection?,
    canScroll: Boolean,
    focus: FocusRequester,
    contentPadding: PaddingValues,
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
    val reveal = rememberTopReveal(listState, barState)
    val inputModeManager = LocalInputModeManager.current
    LaunchedEffect(Unit) {
        if (inputModeManager.inputMode == InputMode.Keyboard) focus.requestFocus()
    }
    val on = uiState.tunnel != TunnelState.Off
    val lockdown = uiState.tunnel == TunnelState.Lockdown
    val mainSwitchShapes = ListItemDefaults.shapes(
        shape = CircleShape,
        selectedShape = CircleShape,
        pressedShape = MaterialTheme.shapes.large,
        focusedShape = CircleShape,
        hoveredShape = CircleShape
    )
    val mainSwitchColors = ListItemDefaults.colors(
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        trailingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        disabledContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedTrailingContentColor = MaterialTheme.colorScheme.onPrimaryContainer
    )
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
    LazyColumn(
        state = listState,
        userScrollEnabled = canScroll,
        modifier = Modifier
            .fillMaxSize()
            .then(if (nestedScroll != null) Modifier.nestedScroll(nestedScroll) else Modifier)
            .focusRequester(focus)
            .focusRestorer(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    ) {
        item(key = "dns") {
            val title = @Composable { Text(text = stringResource(uiState.tunnel.labelRes)) }
            val animated = Modifier
                .padding(bottom = ContentMargin - ListItemDefaults.SegmentedGap)
                .animateItem(fade, placement, fade)
            if (uiState.tunnel == TunnelState.AlwaysOn || lockdown) {
                val lockedColors = mainSwitchColors.copy(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    trailingContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
                val lockedSwitch = @Composable {
                    Switch(
                        checked = true,
                        onCheckedChange = null,
                        enabled = false,
                        thumbContent = { SwitchThumb(checked = true) }
                    )
                }
                if (uiState.vpnSettings) {
                    val openVpnSettings = stringResource(R.string.open_vpn_settings)
                    SegmentedListItem(
                        onClick = onVpnSettings,
                        modifier = reveal.modifier
                            .then(animated)
                            .semantics { onClick(label = openVpnSettings, action = null) },
                        shapes = mainSwitchShapes,
                        colors = lockedColors,
                        trailingContent = lockedSwitch,
                        content = title
                    )
                } else {
                    SegmentedListItem(
                        modifier = reveal.modifier.then(animated),
                        shapes = mainSwitchShapes,
                        colors = lockedColors,
                        trailingContent = lockedSwitch,
                        content = title
                    )
                }
            } else {
                SegmentedListItem(
                    checked = on,
                    onCheckedChange = onEnabledChange,
                    modifier = reveal.modifier
                        .then(animated)
                        .semantics { role = Role.Switch },
                    shapes = mainSwitchShapes,
                    colors = mainSwitchColors,
                    trailingContent = {
                        Switch(
                            checked = on,
                            onCheckedChange = null,
                            thumbContent = { SwitchThumb(checked = on) }
                        )
                    },
                    content = title
                )
            }
        }
        itemsIndexed(rows, key = { _, row -> row.name }) { index, row ->
            val shapes = ListItemDefaults.segmentedShapes(index, rows.size)
            val animated = Modifier.animateItem(fade, placement, fade)
            when (row) {
                HomeRow.Url -> {
                    SegmentedListItem(
                        onClick = onUrl,
                        enabled = uiState.tunnel != TunnelState.Connecting && !uiState.checkingUrl,
                        modifier = animated,
                        shapes = shapes,
                        colors = listItemColors(),
                        supportingContent = {
                            Text(
                                text = when {
                                    uiState.checkingUrl -> stringResource(R.string.server_url_checking)
                                    uiState.url.isEmpty() -> stringResource(R.string.server_url_not_set)
                                    else -> maskDohUrl(uiState.url)
                                }
                            )
                        },
                        trailingContent = rememberTrailingSpinner(uiState.checkingUrl)
                    ) {
                        Text(text = stringResource(R.string.server_url))
                    }
                }

                HomeRow.ServerFailure -> {
                    uiState.serverFailure ?: return@itemsIndexed
                    SegmentedListItem(
                        onClick = onRetryServer,
                        enabled = !uiState.checkingServer,
                        modifier = animated,
                        shapes = shapes,
                        colors = listItemColors(),
                        leadingContent = { WarningIcon() },
                        supportingContent = { Text(text = stringResource(R.string.server_not_answering_description)) },
                        trailingContent = rememberTrailingSpinner(uiState.checkingServer)
                    ) {
                        Text(text = stringResource(R.string.server_not_answering))
                    }
                }

                HomeRow.AlwaysOn -> {
                    SegmentedListItem(
                        onClick = onVpnSettings,
                        modifier = animated,
                        shapes = shapes,
                        colors = listItemColors(),
                        supportingContent = { Text(text = stringResource(R.string.always_on_vpn_description)) }
                    ) {
                        Text(text = stringResource(R.string.always_on_vpn))
                    }
                }

                HomeRow.Lockdown -> {
                    SegmentedListItem(
                        onClick = onVpnSettings,
                        modifier = animated,
                        shapes = shapes,
                        colors = listItemColors(),
                        leadingContent = { WarningIcon() },
                        supportingContent = { Text(text = stringResource(R.string.lockdown_on_description)) }
                    ) {
                        Text(text = stringResource(R.string.lockdown_on))
                    }
                }

                HomeRow.BackgroundRestricted -> {
                    SegmentedListItem(
                        onClick = onAppSettings,
                        modifier = animated,
                        shapes = shapes,
                        colors = listItemColors(),
                        leadingContent = { WarningIcon() },
                        supportingContent = { Text(text = stringResource(R.string.background_restricted_description)) }
                    ) {
                        Text(text = stringResource(R.string.background_restricted))
                    }
                }

                HomeRow.BatteryOptimization -> {
                    SegmentedListItem(
                        onClick = onBatteryOptimization,
                        modifier = animated,
                        shapes = shapes,
                        colors = listItemColors(),
                        leadingContent = { WarningIcon() },
                        supportingContent = { Text(text = stringResource(R.string.battery_optimization_description)) }
                    ) {
                        Text(text = stringResource(R.string.battery_optimization_on))
                    }
                }

                HomeRow.PrivateDns -> {
                    val server = uiState.privateDnsServer ?: return@itemsIndexed
                    SegmentedListItem(
                        onClick = onPrivateDns,
                        modifier = animated,
                        shapes = shapes,
                        colors = listItemColors(),
                        leadingContent = { WarningIcon() },
                        supportingContent = { Text(text = stringResource(R.string.private_dns_on_description)) }
                    ) {
                        Text(text = stringResource(R.string.private_dns_on, server))
                    }
                }
            }
        }
    }
}

@Composable
private fun WarningIcon() {
    Icon(
        painter = painterResource(R.drawable.ic_warning),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.error
    )
}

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
internal fun isTelevision(): Boolean {
    val context = LocalContext.current
    return remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }
}

@Composable
private fun BarAction(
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
private fun SettingsView(
    listState: LazyListState,
    barState: TopAppBarState,
    nestedScroll: NestedScrollConnection?,
    canScroll: Boolean,
    focus: FocusRequester,
    contentPadding: PaddingValues,
    themeMode: ThemeMode,
    onTheme: () -> Unit
) {
    val motion = MaterialTheme.motionScheme
    val fade = motion.defaultEffectsSpec<Float>()
    val placement = motion.defaultSpatialSpec<IntOffset>()
    val reveal = rememberTopReveal(listState, barState)
    val inputModeManager = LocalInputModeManager.current
    LaunchedEffect(Unit) {
        if (inputModeManager.inputMode == InputMode.Keyboard) focus.requestFocus()
    }
    LazyColumn(
        state = listState,
        userScrollEnabled = canScroll,
        modifier = Modifier
            .fillMaxSize()
            .then(if (nestedScroll != null) Modifier.nestedScroll(nestedScroll) else Modifier)
            .focusRequester(focus)
            .focusRestorer(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    ) {
        item(key = "appearance") {
            SectionHeader(text = stringResource(R.string.appearance), modifier = Modifier.animateItem(fade, placement, fade))
        }

        item(key = "theme") {
            SegmentedListItem(
                onClick = onTheme,
                shapes = ListItemDefaults.segmentedShapes(0, 1),
                colors = listItemColors(),
                modifier = reveal.modifier.animateItem(fade, placement, fade),
                supportingContent = { Text(text = stringResource(themeMode.labelRes)) }
            ) {
                Text(text = stringResource(R.string.theme))
            }
        }
    }
}

@Composable
private fun ConfirmUrlDialog(
    url: String,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    val parentInput = LocalInputModeManager.current
    val focus = remember { FocusRequester() }
    val masked = remember(url) { maskDohUrl(url) }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            val dialogInput = LocalInputModeManager.current
            TextButton(
                onClick = onSave,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.focusRequester(focus)
            ) {
                Text(text = stringResource(R.string.save))
            }
            LaunchedEffect(Unit) {
                if (parentInput.inputMode == InputMode.Keyboard || dialogInput.inputMode == InputMode.Keyboard) {
                    focus.requestFocus()
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(text = stringResource(R.string.cancel))
            }
        },
        title = { Text(text = stringResource(R.string.server_url)) },
        text = { Text(text = masked) },
        properties = dialogProperties()
    )
}

@Composable
private fun UrlDialog(
    current: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val state = rememberTextFieldState()
    val url = dohUrl(state.text.toString())
    val focus = remember { FocusRequester() }
    val maskedCurrent = remember(current) { current.takeIf { it.isNotEmpty() }?.let(::maskDohUrl) }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { url?.let(onSave) }, enabled = url != null, shapes = ButtonDefaults.shapes()) {
                Text(text = stringResource(R.string.save))
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(text = stringResource(R.string.cancel))
            }
        },
        title = { Text(text = stringResource(R.string.server_url)) },
        text = {
            val invalid = state.text.isNotBlank() && url == null
            Column(verticalArrangement = Arrangement.spacedBy(ContentMargin)) {
                if (maskedCurrent != null) {
                    Text(text = maskedCurrent)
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
                        Text(
                            text = stringResource(
                                if (maskedCurrent != null) R.string.server_url_new_label else R.string.server_url_label
                            )
                        )
                    },
                    placeholder = { Text(text = stringResource(R.string.server_url_placeholder)) },
                    supportingText = if (invalid) {
                        { Text(text = stringResource(R.string.server_url_invalid)) }
                    } else {
                        null
                    },
                    isError = invalid,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                        showKeyboardOnFocus = !isTelevision()
                    ),
                    onKeyboardAction = { url?.let(onSave) },
                    lineLimits = TextFieldLineLimits.SingleLine
                )
            }
        },
        properties = dialogProperties()
    )
}

@Composable
private fun SwitchThumb(checked: Boolean) {
    Icon(
        painter = painterResource(if (checked) R.drawable.ic_check else R.drawable.ic_close),
        contentDescription = null,
        modifier = Modifier.size(SwitchDefaults.IconSize)
    )
}

@Composable
private fun ThemeDialog(
    current: ThemeMode,
    onDismiss: () -> Unit,
    onSelect: (ThemeMode) -> Unit
) {
    val parentInput = LocalInputModeManager.current
    val focus = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    val colors = ListItemDefaults.colors(
        containerColor = Color.Transparent,
        selectedContainerColor = Color.Transparent,
        selectedContentColor = MaterialTheme.colorScheme.onSurface,
        selectedLeadingContentColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val rowPadding = PaddingValues(
        top = ListItemDefaults.ContentPadding.calculateTopPadding(),
        bottom = ListItemDefaults.ContentPadding.calculateBottomPadding()
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            val dialogInput = LocalInputModeManager.current
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(text = stringResource(R.string.ok))
            }
            LaunchedEffect(Unit) {
                if (parentInput.inputMode == InputMode.Keyboard || dialogInput.inputMode == InputMode.Keyboard) {
                    focus.requestFocus()
                }
            }
        },
        title = { Text(text = stringResource(R.string.theme)) },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(scrollState, enabled = scrollState.canScrollForward || scrollState.canScrollBackward)
                    .selectableGroup()
            ) {
                ThemeMode.entries.forEach { mode ->
                    val selected = mode == current
                    ListItem(
                        selected = selected,
                        onClick = { onSelect(mode) },
                        colors = colors,
                        contentPadding = rowPadding,
                        modifier = if (selected) Modifier.focusRequester(focus) else Modifier,
                        leadingContent = { RadioButton(selected = selected, onClick = null) }
                    ) {
                        Text(text = stringResource(mode.labelRes))
                    }
                }
            }
        },
        properties = dialogProperties()
    )
}

@Composable
private fun SectionHeader(text: String, modifier: Modifier = Modifier) {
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
internal fun dialogProperties() = DialogProperties(
    blurBehindRadius = DialogBlurRadius,
    scrimAlpha = if (LocalWindowInfo.current.isCrossWindowBlurEnabled) BLURRED_SCRIM_ALPHA else ScrimDefaults.color.alpha
)

@Composable
private fun rememberCollapsibleScrollBehavior(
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

private class TopReveal(scope: CoroutineScope, listState: LazyListState, barState: TopAppBarState) {
    val modifier = Modifier.onFocusEvent { state ->
        if (state.hasFocus) scope.reveal(listState, barState)
    }
}

@Composable
private fun rememberTopReveal(listState: LazyListState, barState: TopAppBarState): TopReveal {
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

@Composable
private fun listItemColors() = MaterialTheme.colorScheme.surfaceContainer.let { container ->
    ListItemDefaults.segmentedColors(containerColor = container, disabledContainerColor = container)
}

@get:StringRes
internal val ThemeMode.labelRes: Int
    get() = when (this) {
        ThemeMode.System -> R.string.theme_system
        ThemeMode.Light -> R.string.theme_light
        ThemeMode.Dark -> R.string.theme_dark
    }

@get:StringRes
internal val TunnelState.labelRes: Int
    get() = when (this) {
        TunnelState.Off -> R.string.protection_off
        TunnelState.Connecting -> R.string.tunnel_connecting
        TunnelState.On, TunnelState.AlwaysOn, TunnelState.Lockdown -> R.string.protection_on
    }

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
