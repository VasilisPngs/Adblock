package com.vasilispngs.adblock.ui

import android.Manifest
import android.app.Activity
import android.net.VpnService
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.NavigationDrawer
import androidx.tv.material3.NavigationDrawerItem
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.RadioButton
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.data.SelfUpdate
import com.vasilispngs.adblock.data.ThemeMode
import com.vasilispngs.adblock.vpn.TunnelState
import com.vasilispngs.adblock.vpn.dohUrl
import com.vasilispngs.adblock.vpn.errorCode

private val TvOverscanHorizontal = 48.dp
private val TvOverscanVertical = 27.dp
private val TvDrawerGap = 16.dp
private val TvContentGap = 24.dp
private val TvItemSpacing = 12.dp
private val TvSectionTopSpacing = 16.dp
private val TvDialogPadding = 24.dp
private val TvDialogMaxWidth = 520.dp
private val TvInputPaddingHorizontal = 16.dp
private val TvInputPaddingVertical = 14.dp
private val TvBorderWidth = 2.dp

private enum class TvSection(
    @StringRes val labelRes: Int,
    @DrawableRes val iconRes: Int,
    @DrawableRes val selectedIconRes: Int
) {
    Home(R.string.home, R.drawable.ic_home, R.drawable.ic_home_filled),
    Settings(R.string.settings, R.drawable.ic_settings, R.drawable.ic_settings_filled)
}

@Composable
fun TvDnsScreen(
    viewModel: DnsViewModel,
    themeMode: ThemeMode,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val selfUpdate by viewModel.selfUpdate.collectAsStateWithLifecycle()
    val updateConfirmation by viewModel.updateConfirmation.collectAsStateWithLifecycle()
    ReportDrawnWhen { uiState.loaded }
    val context = LocalContext.current
    val activity = LocalActivity.current
    val connect = {
        viewModel.connect()
        requestUnrestrictedBattery(context)
    }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) connect() else viewModel.cancel()
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.turnOn()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.checkSelfUpdate() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    if (uiState.readyToConnect) {
        SideEffect(Unit) {
            viewModel.connectRequestHandled()
            VpnService.prepare(context)?.let(consent::launch) ?: connect()
        }
    }

    updateConfirmation?.let { confirmation ->
        SideEffect(confirmation) {
            viewModel.updateConfirmationShown(confirmation)
            val _ = runCatching { context.startActivity(confirmation) }
        }
    }

    if (uiState.loaded) {
        TvDnsContent(
            uiState = uiState,
            themeMode = themeMode,
            selfUpdate = selfUpdate,
            onEnabledChange = { enabled ->
                when {
                    !enabled -> viewModel.turnOff()
                    askForNotifications(context, activity) -> notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else -> viewModel.turnOn()
                }
            },
            onUrlChange = viewModel::setUrl,
            onPendingUrlCleared = viewModel::pendingUrlCleared,
            onFailureDismiss = viewModel::failureShown,
            onPrivateDns = { openSettings(context, Settings.ACTION_WIRELESS_SETTINGS) },
            onVpnSettings = { openSettings(context, Settings.ACTION_VPN_SETTINGS) },
            onThemeChange = viewModel::setThemeMode,
            onUpdateApp = viewModel::updateApp,
            modifier = modifier
        )
    }
}

@Composable
private fun TvDnsContent(
    uiState: DnsUiState,
    themeMode: ThemeMode,
    selfUpdate: SelfUpdate,
    onEnabledChange: (Boolean) -> Unit,
    onUrlChange: (String) -> Unit,
    onPendingUrlCleared: () -> Unit,
    onFailureDismiss: () -> Unit,
    onPrivateDns: () -> Unit,
    onVpnSettings: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onUpdateApp: () -> Unit,
    modifier: Modifier = Modifier
) {
    var section by rememberSaveable { mutableStateOf(TvSection.Home) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var themeDialog by rememberSaveable { mutableStateOf(false) }
    val contentFocus = remember { FocusRequester() }
    val resources = LocalResources.current

    val proposedUrl = uiState.pendingUrl
    LaunchedEffect(proposedUrl) {
        if (proposedUrl != null) {
            themeDialog = false
            section = TvSection.Home
        }
    }

    LaunchedEffect(Unit) { contentFocus.requestFocus() }

    Surface(
        modifier = modifier.fillMaxSize(),
        colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.background)
    ) {
        NavigationDrawer(
            drawerContent = {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(
                            start = TvOverscanHorizontal,
                            top = TvOverscanVertical,
                            end = TvDrawerGap,
                            bottom = TvOverscanVertical
                        )
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(TvItemSpacing, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.Start
                ) {
                    TvSection.entries.forEach { item ->
                        val selected = item == section
                        NavigationDrawerItem(
                            selected = selected,
                            onClick = { section = item },
                            leadingContent = {
                                Icon(
                                    painter = painterResource(if (selected) item.selectedIconRes else item.iconRes),
                                    contentDescription = null
                                )
                            }
                        ) {
                            Text(text = stringResource(item.labelRes))
                        }
                    }
                }
            }
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = TvContentGap,
                    top = TvOverscanVertical,
                    end = TvOverscanHorizontal,
                    bottom = TvOverscanVertical
                ),
                verticalArrangement = Arrangement.spacedBy(TvItemSpacing)
            ) {
                item(key = "title") {
                    Text(
                        text = stringResource(section.labelRes),
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier
                            .padding(bottom = TvItemSpacing)
                            .semantics { heading() }
                    )
                }

                if (selfUpdate != SelfUpdate.Idle) {
                    item(key = "self-update") {
                        val actionable = selfUpdate == SelfUpdate.Available || selfUpdate is SelfUpdate.Failed
                        val headline = when (selfUpdate) {
                            SelfUpdate.Available -> stringResource(R.string.self_update_available)
                            SelfUpdate.Downloading -> stringResource(R.string.self_update_downloading)
                            SelfUpdate.Installing -> stringResource(R.string.self_update_installing)
                            is SelfUpdate.Failed -> stringResource(R.string.self_update_failed).withCode(selfUpdate.code, resources)
                            SelfUpdate.Idle -> ""
                        }
                        val actionLabel = when (selfUpdate) {
                            SelfUpdate.Available -> stringResource(R.string.self_update_install)
                            is SelfUpdate.Failed -> stringResource(R.string.try_again)
                            else -> null
                        }
                        ListItem(
                            selected = false,
                            onClick = { if (actionable) onUpdateApp() },
                            enabled = actionable,
                            headlineContent = { Text(text = headline) },
                            trailingContent = actionLabel?.let { label ->
                                { Text(text = label, style = MaterialTheme.typography.labelLarge) }
                            }
                        )
                    }
                }

                uiState.failure?.let { failure ->
                    item(key = "failure") {
                        ListItem(
                            selected = false,
                            onClick = onFailureDismiss,
                            leadingContent = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_warning),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            headlineContent = { Text(text = failure.text(resources)) }
                        )
                    }
                }

                when (section) {
                    TvSection.Home -> {
                        val on = uiState.tunnel != TunnelState.Off
                        val alwaysOnOrLockdown = uiState.tunnel == TunnelState.AlwaysOn || uiState.tunnel == TunnelState.Lockdown
                        val alwaysOnShown = uiState.vpnSettings && uiState.tunnel == TunnelState.On
                        val lockdown = uiState.tunnel == TunnelState.Lockdown

                        item(key = "dns") {
                            ListItem(
                                selected = false,
                                onClick = {
                                    when {
                                        alwaysOnOrLockdown -> onVpnSettings()
                                        !on && uiState.url.isEmpty() -> editing = true
                                        else -> onEnabledChange(!on)
                                    }
                                },
                                modifier = Modifier
                                    .focusRequester(contentFocus)
                                    .semantics { role = Role.Switch },
                                headlineContent = { Text(text = stringResource(R.string.dns_over_https)) },
                                supportingContent = { Text(text = stringResource(uiState.tunnel.labelRes)) },
                                trailingContent = {
                                    Switch(
                                        checked = on,
                                        onCheckedChange = null,
                                        enabled = !alwaysOnOrLockdown
                                    )
                                }
                            )
                        }

                        item(key = "url") {
                            ListItem(
                                selected = false,
                                onClick = { editing = true },
                                enabled = uiState.tunnel != TunnelState.Connecting && !uiState.checkingUrl,
                                headlineContent = { Text(text = stringResource(R.string.server_url)) },
                                supportingContent = {
                                    Text(
                                        text = when {
                                            uiState.checkingUrl -> stringResource(R.string.server_url_checking)
                                            uiState.url.isEmpty() -> stringResource(R.string.server_url_not_set)
                                            else -> uiState.url
                                        }
                                    )
                                }
                            )
                        }

                        uiState.serverFailure?.let { failure ->
                            item(key = "server-failing") {
                                ListItem(
                                    selected = false,
                                    onClick = { editing = true },
                                    leadingContent = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_warning),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    headlineContent = {
                                        Text(
                                            text = stringResource(R.string.server_not_answering)
                                                .withCode(failure.errorCode(), resources)
                                        )
                                    },
                                    supportingContent = { Text(text = stringResource(R.string.server_not_answering_description)) }
                                )
                            }
                        }

                        if (alwaysOnShown) {
                            item(key = "always-on") {
                                ListItem(
                                    selected = false,
                                    onClick = onVpnSettings,
                                    headlineContent = { Text(text = stringResource(R.string.always_on_vpn)) },
                                    supportingContent = { Text(text = stringResource(R.string.always_on_vpn_description)) }
                                )
                            }
                        }

                        if (lockdown) {
                            item(key = "lockdown") {
                                ListItem(
                                    selected = false,
                                    onClick = onVpnSettings,
                                    leadingContent = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_warning),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    headlineContent = { Text(text = stringResource(R.string.lockdown_on)) },
                                    supportingContent = { Text(text = stringResource(R.string.lockdown_on_description)) }
                                )
                            }
                        }

                        uiState.privateDnsServer?.let { server ->
                            item(key = "private-dns") {
                                ListItem(
                                    selected = false,
                                    onClick = onPrivateDns,
                                    leadingContent = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_warning),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    headlineContent = { Text(text = stringResource(R.string.private_dns_on, server)) },
                                    supportingContent = { Text(text = stringResource(R.string.private_dns_on_description)) }
                                )
                            }
                        }
                    }

                    TvSection.Settings -> {
                        item(key = "appearance") {
                            Text(
                                text = stringResource(R.string.appearance),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(top = TvSectionTopSpacing)
                                    .semantics { heading() }
                            )
                        }

                        item(key = "theme") {
                            ListItem(
                                selected = false,
                                onClick = { themeDialog = true },
                                modifier = Modifier.focusRequester(contentFocus),
                                headlineContent = { Text(text = stringResource(R.string.theme)) },
                                supportingContent = { Text(text = stringResource(themeMode.labelRes)) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (themeDialog) {
        TvThemeDialog(
            current = themeMode,
            onDismiss = { themeDialog = false },
            onSelect = { mode ->
                themeDialog = false
                onThemeChange(mode)
            }
        )
    }

    val dialogUrl = proposedUrl ?: if (editing) uiState.url else null
    if (dialogUrl != null) {
        key(proposedUrl) {
            TvUrlDialog(
                current = dialogUrl,
                onDismiss = {
                    editing = false
                    if (proposedUrl != null) onPendingUrlCleared()
                },
                onSave = { url ->
                    editing = false
                    if (proposedUrl != null) onPendingUrlCleared()
                    onUrlChange(url)
                }
            )
        }
    }
}

@Composable
private fun TvUrlDialog(
    current: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val state = rememberTextFieldState(current)
    val url = dohUrl(state.text.toString())
    val invalid = state.text.isNotBlank() && url == null
    val fieldFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) { fieldFocus.requestFocus() }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.widthIn(max = TvDialogMaxWidth),
            shape = MaterialTheme.shapes.extraLarge,
            colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(
                modifier = Modifier.padding(TvDialogPadding),
                verticalArrangement = Arrangement.spacedBy(TvDrawerGap)
            ) {
                Text(text = stringResource(R.string.server_url), style = MaterialTheme.typography.headlineSmall)
                Surface(
                    onClick = { fieldFocus.requestFocus() },
                    shape = ClickableSurfaceDefaults.shape(shape = MaterialTheme.shapes.medium),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        focusedContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                    border = ClickableSurfaceDefaults.border(
                        border = Border(
                            BorderStroke(
                                TvBorderWidth,
                                if (invalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.borderVariant
                            )
                        ),
                        focusedBorder = Border(
                            BorderStroke(
                                TvBorderWidth,
                                if (invalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                        )
                    )
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = TvInputPaddingHorizontal, vertical = TvInputPaddingVertical)
                    ) {
                        if (state.text.isEmpty()) {
                            Text(
                                text = stringResource(R.string.server_url_placeholder),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        BasicTextField(
                            state = state,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(fieldFocus),
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Done
                            ),
                            onKeyboardAction = { url?.let(onSave) },
                            lineLimits = TextFieldLineLimits.SingleLine
                        )
                    }
                }
                if (invalid) {
                    Text(
                        text = stringResource(R.string.server_url_invalid),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TvItemSpacing, Alignment.End)
                ) {
                    OutlinedButton(onClick = onDismiss) {
                        Text(text = stringResource(R.string.cancel))
                    }
                    Button(onClick = { url?.let(onSave) }, enabled = url != null) {
                        Text(text = stringResource(R.string.save))
                    }
                }
            }
        }
    }
}

@Composable
private fun TvThemeDialog(
    current: ThemeMode,
    onDismiss: () -> Unit,
    onSelect: (ThemeMode) -> Unit
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.widthIn(max = TvDialogMaxWidth),
            shape = MaterialTheme.shapes.extraLarge,
            colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(
                modifier = Modifier
                    .padding(TvDialogPadding)
                    .selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(TvItemSpacing)
            ) {
                Text(text = stringResource(R.string.theme), style = MaterialTheme.typography.headlineSmall)
                ThemeMode.entries.forEach { mode ->
                    val selected = mode == current
                    ListItem(
                        selected = selected,
                        onClick = { onSelect(mode) },
                        modifier = (if (selected) Modifier.focusRequester(focus) else Modifier)
                            .semantics { role = Role.RadioButton },
                        leadingContent = { RadioButton(selected = selected, onClick = null) },
                        headlineContent = { Text(text = stringResource(mode.labelRes)) }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    OutlinedButton(onClick = onDismiss) {
                        Text(text = stringResource(R.string.cancel))
                    }
                }
            }
        }
    }
}
