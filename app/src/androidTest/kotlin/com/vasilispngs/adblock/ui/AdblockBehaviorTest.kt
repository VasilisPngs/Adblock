package com.vasilispngs.adblock.ui

import android.content.pm.PackageManager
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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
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
                AdblockApp(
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

        compose.onNodeWithText(string(R.string.protection_off)).assertIsDisplayed().activate()
        assertEquals(true, lastEnabled)
        compose.onNodeWithText(string(R.string.protection_on)).assertIsDisplayed().activate()
        assertEquals(false, lastEnabled)
        compose.onNodeWithText(string(R.string.protection_off)).assertIsDisplayed()
    }

    @Test
    fun turningOnWithoutServerOpensUrlDialogAndSavesWithEnable() {
        var savedUrl: String? = null
        var savedEnable = false

        compose.setContent {
            AdblockTheme(darkTheme = true) {
                AdblockApp(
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

        compose.onNodeWithText(string(R.string.protection_off)).activate()
        compose.onNode(hasSetTextAction()).performTextInput(SERVER)
        compose.onNodeWithText(string(R.string.save)).activate()

        assertEquals(SERVER, savedUrl)
        assertTrue(savedEnable)
    }

    @Test
    fun masksSavedServerUrlAndKeepsEditAndDeepLinkDialogsWriteOnly() {
        var savedUrl: String? = null
        var pendingUrl by mutableStateOf<String?>(null)
        var pendingCleared = false

        compose.setContent {
            AdblockTheme(darkTheme = true) {
                AdblockApp(
                    uiState = DnsUiState(url = SERVER, pendingUrl = pendingUrl),
                    snackbarHostState = remember { SnackbarHostState() },
                    onEnabledChange = {},
                    onUrlChange = { url, _ -> savedUrl = url },
                    onPendingUrlCleared = {
                        pendingCleared = true
                        pendingUrl = null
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

        compose.onNodeWithText(MASKED_SERVER).assertIsDisplayed()
        compose.onNodeWithText(SERVER, substring = true).assertDoesNotExist()
        compose.onNodeWithText("0123456af2e5", substring = true).assertDoesNotExist()

        compose.onNodeWithText(string(R.string.server_url)).activate()
        compose.onNodeWithText(SERVER, substring = true).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.save)).assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput(OTHER_SERVER)
        compose.onNodeWithText(string(R.string.save)).activate()
        assertEquals(OTHER_SERVER, savedUrl)

        savedUrl = null
        pendingUrl = OTHER_SERVER
        compose.waitForIdle()
        compose.onNodeWithText(MASKED_OTHER_SERVER).assertIsDisplayed()
        compose.onNodeWithText(OTHER_SERVER, substring = true).assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.save)).activate()
        assertEquals(OTHER_SERVER, savedUrl)
        assertTrue(pendingCleared)
    }

    @Test
    fun disablesScrollingWhenContentFitsScreen() {
        compose.setContent {
            AdblockTheme(darkTheme = true) {
                AdblockApp(
                    uiState = DnsUiState(url = SERVER),
                    snackbarHostState = remember { SnackbarHostState() },
                    onEnabledChange = {},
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
        compose.onNode(verticalScrollAction()).assertDoesNotExist()

        openSettings()
        compose.waitForIdle()
        compose.onNode(verticalScrollAction()).assertDoesNotExist()
    }

    @Test
    fun warningsAndFailureTriggerExpectedActions() {
        var retried = false
        var vpnOpened = false
        var privateDnsOpened = false
        var batteryOpened = false

        compose.setContent {
            AdblockTheme(darkTheme = true) {
                AdblockApp(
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

        val serverFailure = string(R.string.server_not_answering)
        scrollToIfScrollable(hasText(serverFailure, substring = true))
        compose.onNodeWithText(serverFailure, substring = true).activate()

        val alwaysOn = string(R.string.always_on_vpn)
        scrollToIfScrollable(hasText(alwaysOn))
        compose.onNodeWithText(alwaysOn).activate()

        val privateDns = compose.activity.getString(R.string.private_dns_on, PRIVATE_DNS)
        scrollToIfScrollable(hasText(privateDns))
        compose.onNodeWithText(privateDns).activate()

        val battery = string(R.string.battery_optimization_on)
        scrollToIfScrollable(hasText(battery))
        compose.onNodeWithText(battery).activate()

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
                AdblockApp(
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
        compose.onNodeWithText(string(R.string.self_update_action)).activate()
        assertTrue(updateTriggered)

        openSettings()
        compose.onNodeWithText(string(R.string.theme)).activate()
        compose.onNodeWithText(string(R.string.theme_dark)).activate()
        compose.onNodeWithText(string(R.string.ok)).activate()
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
                AdblockApp(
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

        openSettings()
        compose.waitForIdle()
        compose.onNode(isFocused()).assertIsDisplayed()
    }

    @Test
    fun tvRailNavigationBetweenProtectionAndSettings() {
        compose.setContent {
            val inputModeManager = LocalInputModeManager.current
            LaunchedEffect(Unit) {
                inputModeManager.requestInputMode(InputMode.Keyboard)
            }
            AdblockTheme(darkTheme = true) {
                AdblockApp(
                    uiState = DnsUiState(url = SERVER),
                    snackbarHostState = remember { SnackbarHostState() },
                    onEnabledChange = {},
                    onUrlChange = { _, _ -> },
                    onPrivateDns = {},
                    onVpnSettings = {},
                    themeMode = ThemeMode.System,
                    onThemeChange = {},
                    selfUpdate = SelfUpdate.Idle,
                    onUpdateApp = {},
                    television = true
                )
            }
        }

        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.protection_off)).assertIsDisplayed()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) }
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.theme)).assertIsDisplayed()

        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.theme)).assertIsDisplayed()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.protection_off)).assertIsDisplayed()

        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) }
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.protection_off)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.theme)).assertDoesNotExist()
    }

    @Test
    fun tvDpadReachesSelfUpdateSnackbarAndThemeDialog() {
        var theme by mutableStateOf(ThemeMode.System)
        var updateTriggered = false

        compose.setContent {
            val inputModeManager = LocalInputModeManager.current
            LaunchedEffect(Unit) {
                inputModeManager.requestInputMode(InputMode.Keyboard)
            }
            AdblockTheme(darkTheme = true) {
                AdblockApp(
                    uiState = DnsUiState(url = SERVER),
                    snackbarHostState = remember { SnackbarHostState() },
                    onEnabledChange = {},
                    onUrlChange = { _, _ -> },
                    onPrivateDns = {},
                    onVpnSettings = {},
                    themeMode = theme,
                    onThemeChange = { theme = it },
                    selfUpdate = SelfUpdate.Available,
                    onUpdateApp = { updateTriggered = true },
                    television = true
                )
            }
        }

        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.self_update_available)).assertIsDisplayed()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        assertTrue(updateTriggered)

        compose.onNode(hasText(string(R.string.settings)) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.theme)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNode(hasText(string(R.string.theme_system)) and isSelected() and isFocused()).assertExists()
        compose.onNodeWithText(string(R.string.theme_dark)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.ok)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(ThemeMode.Dark, theme)
    }

    private fun isTvDevice(): Boolean =
        compose.activity.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    private fun SemanticsNodeInteraction.activate(): SemanticsNodeInteraction {
        if (isTvDevice()) {
            performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
        } else {
            performClick()
        }
        return this
    }

    private fun openSettings() {
        val label = string(R.string.settings)
        if (isTvDevice()) {
            compose.onNode(hasText(label) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
        } else {
            compose.onNodeWithContentDescription(label).performClick()
        }
    }

    private fun verticalScrollAction(): SemanticsMatcher =
        SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasScrollAction()

    private fun scrollToIfScrollable(matcher: SemanticsMatcher) {
        if (compose.onAllNodes(verticalScrollAction()).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNode(verticalScrollAction()).performScrollToNode(matcher)
        }
    }

    private fun string(@StringRes id: Int): String = compose.activity.getString(id)

    private companion object {
        const val SERVER = "https://adblock.example.workers.dev/dns-query/0123456af2e5"
        const val MASKED_SERVER = "https://adblock.example.workers.dev/dns-query/••••••••af2e5"
        const val OTHER_SERVER = "https://adblock.example.workers.dev/dns-query/fedcba987654"
        const val MASKED_OTHER_SERVER = "https://adblock.example.workers.dev/dns-query/••••••••87654"
        const val PRIVATE_DNS = "dns.google"
    }
}
