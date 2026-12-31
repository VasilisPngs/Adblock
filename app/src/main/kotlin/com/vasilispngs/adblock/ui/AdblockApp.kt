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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.data.SelfUpdate
import com.vasilispngs.adblock.data.ThemeMode
import com.vasilispngs.adblock.ui.components.ConfirmUrlDialog
import com.vasilispngs.adblock.ui.components.ThemeDialog
import com.vasilispngs.adblock.ui.components.UrlDialog
import com.vasilispngs.adblock.ui.components.isTelevision
import com.vasilispngs.adblock.vpn.DohResult
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer

@Serializable
internal sealed interface Screen : NavKey {
    @Serializable
    data object Home : Screen

    @Serializable
    data object Settings : Screen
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
