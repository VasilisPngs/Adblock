package com.vasilispngs.adblock.ui

import androidx.annotation.StringRes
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.ui.components.ContentMargin
import com.vasilispngs.adblock.ui.components.SwitchThumb
import com.vasilispngs.adblock.ui.components.TvMaxPaneWidth
import com.vasilispngs.adblock.ui.components.listItemColors
import com.vasilispngs.adblock.ui.components.rememberTopReveal
import com.vasilispngs.adblock.ui.components.rememberTrailingSpinner
import com.vasilispngs.adblock.ui.components.requestFocusSafely
import com.vasilispngs.adblock.ui.components.tvFocusScale
import com.vasilispngs.adblock.vpn.TunnelState
import com.vasilispngs.adblock.vpn.maskDohUrl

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
internal fun HomeScreen(
    listState: LazyListState,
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
    onAppSettings: () -> Unit,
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

    val on = uiState.tunnel != TunnelState.Off
    val lockdown = uiState.tunnel == TunnelState.Lockdown
    val mainSwitchShapes = ListItemDefaults.shapes(
        shape = CircleShape,
        selectedShape = CircleShape,
        pressedShape = MaterialTheme.shapes.large,
        focusedShape = if (television) MaterialTheme.shapes.large else CircleShape,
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
            item(key = "dns") {
                val title = @Composable { Text(text = stringResource(uiState.tunnel.labelRes)) }
                val baseModifier = Modifier
                    .then(reveal?.modifier ?: Modifier)
                    .padding(bottom = ContentMargin - ListItemDefaults.SegmentedGap)
                    .then(if (railFocus != null) Modifier.focusProperties { start = railFocus } else Modifier)
                    .tvFocusScale(enabled = television)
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
                            modifier = baseModifier
                                .semantics { onClick(label = openVpnSettings, action = null) },
                            shapes = mainSwitchShapes,
                            colors = lockedColors,
                            trailingContent = lockedSwitch,
                            content = title
                        )
                    } else {
                        SegmentedListItem(
                            modifier = Modifier
                                .then(reveal?.modifier ?: Modifier)
                                .padding(bottom = ContentMargin - ListItemDefaults.SegmentedGap)
                                .animateItem(fade, placement, fade),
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
                        modifier = baseModifier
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
                val isLast = index == rows.lastIndex
                val shapes = ListItemDefaults.segmentedShapes(index, rows.size)
                val rowModifier = Modifier
                    .then(
                        if (railFocus != null || (isLast && snackbarFocus != null)) {
                            Modifier.focusProperties {
                                if (railFocus != null) start = railFocus
                                if (isLast && snackbarAction && snackbarFocus != null) down = snackbarFocus
                            }
                        } else {
                            Modifier
                        }
                    )
                    .tvFocusScale(enabled = television)
                    .animateItem(fade, placement, fade)
                when (row) {
                    HomeRow.Url -> {
                        SegmentedListItem(
                            onClick = onUrl,
                            enabled = uiState.tunnel != TunnelState.Connecting && !uiState.checkingUrl,
                            modifier = rowModifier,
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
                            modifier = rowModifier,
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
                            modifier = rowModifier,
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
                            modifier = rowModifier,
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
                            modifier = rowModifier,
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
                            modifier = rowModifier,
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
                            modifier = rowModifier,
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

    if (television) {
        Column(
            modifier = Modifier
                .widthIn(max = TvMaxPaneWidth)
                .fillMaxWidth()
                .fillMaxHeight()
        ) {
            Text(
                text = stringResource(R.string.protection),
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

@Composable
private fun WarningIcon() {
    Icon(
        painter = painterResource(R.drawable.ic_warning),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.error
    )
}

@get:StringRes
internal val TunnelState.labelRes: Int
    get() = when (this) {
        TunnelState.Off -> R.string.protection_off
        TunnelState.Connecting -> R.string.tunnel_connecting
        TunnelState.On, TunnelState.AlwaysOn, TunnelState.Lockdown -> R.string.protection_on
    }
