package com.vasilispngs.adblock.ui

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.data.SelfUpdate
import com.vasilispngs.adblock.data.ThemeMode
import com.vasilispngs.adblock.ui.theme.AdblockTheme
import com.vasilispngs.adblock.vpn.DohResult
import com.vasilispngs.adblock.vpn.TunnelState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AdblockBehaviorTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun protectionSwitchReflectsStatusCopyAndTogglesState() {
        var tunnel by mutableStateOf(TunnelState.Off)
        var lastEnabled: Boolean? = null

        compose.setContent {
            AdblockTheme(darkTheme = true) {
                DnsScreen(
                    uiState = DnsUiState(url = SERVER, tunnel = tunnel),
                    snackbarHostState = remember { SnackbarHostState() },
                    onEnabledChange = { enabled ->
                        lastEnabled = enabled
                        tunnel = if (enabled) TunnelState.On else TunnelState.Off
                    },
                    onUrlChange = { _, _ -> },
                    onPrivateDns = {},
                    onVpnSettings = {},
                    themeMode = ThemeMode.System,
                    onThemeChange = {},
                    selfUpdate = SelfUpdate.Idle,
                    onUpdateApp = {}
                )
            }
        }

        compose.onNodeWithText(string(R.string.protection_off)).assertIsDisplayed().performClick()
        assertEquals(true, lastEnabled)
        compose.onNodeWithText(string(R.string.protection_on)).assertIsDisplayed().performClick()
        assertEquals(false, lastEnabled)
        compose.onNodeWithText(string(R.string.protection_off)).assertIsDisplayed()
    }

    @Test
    fun turningOnWithoutServerOpensUrlDialogAndSavesWithEnable() {
        var savedUrl: String? = null
        var savedEnable = false

        compose.setContent {
            AdblockTheme(darkTheme = true) {
                DnsScreen(
                    uiState = DnsUiState(url = "", tunnel = TunnelState.Off),
                    snackbarHostState = remember { SnackbarHostState() },
                    onEnabledChange = {},
                    onUrlChange = { url, enable ->
                        savedUrl = url
                        savedEnable = enable
                    },
                    onPrivateDns = {},
                    onVpnSettings = {},
                    themeMode = ThemeMode.System,
                    onThemeChange = {},
                    selfUpdate = SelfUpdate.Idle,
                    onUpdateApp = {}
                )
            }
        }

        compose.onNodeWithText(string(R.string.protection_off)).performClick()
        compose.onNode(hasSetTextAction()).performTextInput(SERVER)
        compose.onNodeWithText(string(R.string.save)).performClick()

        assertEquals(SERVER, savedUrl)
        assertTrue(savedEnable)
    }

    @Test
    fun warningsAndFailureTriggerExpectedActions() {
        var retried = false
        var vpnOpened = false
        var privateDnsOpened = false
        var batteryOpened = false

        compose.setContent {
            AdblockTheme(darkTheme = true) {
                DnsScreen(
                    uiState = DnsUiState(
                        url = SERVER,
                        tunnel = TunnelState.On,
                        vpnSettings = true,
                        batteryOptimized = true,
                        privateDnsServer = PRIVATE_DNS,
                        serverFailure = DohResult.Rejected(503)
                    ),
                    snackbarHostState = remember { SnackbarHostState() },
                    onEnabledChange = {},
                    onUrlChange = { _, _ -> },
                    onPrivateDns = { privateDnsOpened = true },
                    onVpnSettings = { vpnOpened = true },
                    themeMode = ThemeMode.System,
                    onThemeChange = {},
                    selfUpdate = SelfUpdate.Idle,
                    onUpdateApp = {},
                    onRetryServer = { retried = true },
                    onBatteryOptimization = { batteryOpened = true }
                )
            }
        }

        val list = compose.onNode(hasScrollAction())
        val serverFailure = string(R.string.server_not_answering)
        list.performScrollToNode(hasText(serverFailure, substring = true))
        compose.onNodeWithText(serverFailure, substring = true).performClick()

        val alwaysOn = string(R.string.always_on_vpn)
        list.performScrollToNode(hasText(alwaysOn))
        compose.onNodeWithText(alwaysOn).performClick()

        val privateDns = compose.activity.getString(R.string.private_dns_on, PRIVATE_DNS)
        list.performScrollToNode(hasText(privateDns))
        compose.onNodeWithText(privateDns).performClick()

        val battery = string(R.string.battery_optimization_on)
        list.performScrollToNode(hasText(battery))
        compose.onNodeWithText(battery).performClick()

        assertTrue(retried)
        assertTrue(vpnOpened)
        assertTrue(privateDnsOpened)
        assertTrue(batteryOpened)
    }

    @Test
    fun settingsThemeChangeAndSelfUpdateActionWork() {
        var theme by mutableStateOf(ThemeMode.System)
        var updateTriggered = false

        compose.setContent {
            AdblockTheme(darkTheme = true) {
                DnsScreen(
                    uiState = DnsUiState(url = SERVER),
                    snackbarHostState = remember { SnackbarHostState() },
                    onEnabledChange = {},
                    onUrlChange = { _, _ -> },
                    onPrivateDns = {},
                    onVpnSettings = {},
                    themeMode = theme,
                    onThemeChange = { theme = it },
                    selfUpdate = SelfUpdate.Available,
                    onUpdateApp = { updateTriggered = true }
                )
            }
        }

        compose.onNodeWithText(string(R.string.self_update_available)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.self_update_action)).performClick()
        assertTrue(updateTriggered)

        compose.onNodeWithContentDescription(string(R.string.settings)).performClick()
        compose.onNodeWithText(string(R.string.theme)).performClick()
        compose.onNodeWithText(string(R.string.theme_dark)).performClick()
        compose.onNodeWithText(string(R.string.ok)).performClick()
        assertEquals(ThemeMode.Dark, theme)
    }

    @Test
    fun dpadNavigationTraversesHomeAndSettings() {
        var enabled = false

        compose.setContent {
            val inputModeManager = LocalInputModeManager.current
            LaunchedEffect(Unit) {
                inputModeManager.requestInputMode(InputMode.Keyboard)
            }
            AdblockTheme(darkTheme = true) {
                DnsScreen(
                    uiState = DnsUiState(url = SERVER),
                    snackbarHostState = remember { SnackbarHostState() },
                    onEnabledChange = { enabled = it },
                    onUrlChange = { _, _ -> },
                    onPrivateDns = {},
                    onVpnSettings = {},
                    themeMode = ThemeMode.System,
                    onThemeChange = {},
                    selfUpdate = SelfUpdate.Idle,
                    onUpdateApp = {}
                )
            }
        }

        compose.waitForIdle()
        compose.onNode(isFocused()).assertIsDisplayed()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNode(isFocused()).assertIsDisplayed()
        assertFalse(enabled)

        compose.onNodeWithContentDescription(string(R.string.settings)).performClick()
        compose.waitForIdle()
        compose.onNode(isFocused()).assertIsDisplayed()
    }

    private fun string(@StringRes id: Int): String = compose.activity.getString(id)

    private companion object {
        const val SERVER = "https://adblock.example.workers.dev/dns-query/0123abcd"
        const val PRIVATE_DNS = "dns.google"
    }
}
