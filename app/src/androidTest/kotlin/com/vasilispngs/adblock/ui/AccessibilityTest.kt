package com.vasilispngs.adblock.ui

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.core.view.WindowCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.data.SelfUpdate
import com.vasilispngs.adblock.data.ThemeMode
import com.vasilispngs.adblock.ui.theme.AdblockTheme
import com.vasilispngs.adblock.vpn.DohResult
import com.vasilispngs.adblock.vpn.TunnelState
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

class AccessibilityTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var dark by mutableStateOf(false)

    @Before
    fun enableAccessibilityChecks() {
        compose.enableAccessibilityChecks()
    }

    @Test
    fun off() = check("off", DnsUiState(url = SERVER))

    @Test
    fun withoutServer() = check("without_server", DnsUiState())

    @Test
    fun connecting() = check("connecting", DnsUiState(url = SERVER, tunnel = TunnelState.Connecting))

    @Test
    fun on() = check(
        "on",
        DnsUiState(
            url = SERVER,
            tunnel = TunnelState.On,
            vpnSettings = true,
            batteryOptimized = true,
            privateDnsServer = PRIVATE_DNS
        )
    )

    @Test
    fun backgroundRestricted() = check(
        "background_restricted",
        DnsUiState(
            url = SERVER,
            tunnel = TunnelState.AlwaysOn,
            backgroundRestricted = true
        )
    )

    @Test
    fun alwaysOn() = check("always_on", DnsUiState(url = SERVER, tunnel = TunnelState.AlwaysOn))

    @Test
    fun lockdown() = check("lockdown", DnsUiState(url = SERVER, tunnel = TunnelState.Lockdown, vpnSettings = true))

    @Test
    fun serverNotAnswering() = check("server_not_answering", DnsUiState(url = SERVER, tunnel = TunnelState.On, serverFailure = DohResult.Rejected(503)))

    @Test
    fun recheckingServer() = check("rechecking_server", DnsUiState(url = SERVER, tunnel = TunnelState.On, serverFailure = DohResult.Rejected(503), checkingServer = true))

    @Test
    fun checkingServerUrl() = check("checking_server_url", DnsUiState(url = SERVER, tunnel = TunnelState.On, checkingUrl = true))

    @Test
    fun serverUrl() {
        show(DnsUiState(url = SERVER), SelfUpdate.Idle)

        compose.onNodeWithText(string(R.string.server_url)).activate()
        compose.onNodeWithText(string(R.string.save)).assertExists()
        checkLightAndDark("server_url")
    }

    @Test
    fun settings() {
        show(DnsUiState(url = SERVER), SelfUpdate.Idle)

        openSettings()
        checkLightAndDark("settings")
        compose.onNodeWithText(string(R.string.theme)).activate()
        checkLightAndDark("settings_theme")
    }

    @Test
    fun appUpdateAvailable() {
        show(DnsUiState(url = SERVER), SelfUpdate.Available)
        checkLightAndDark("app_update_available")
    }

    private fun check(name: String, state: DnsUiState) {
        show(state, SelfUpdate.Idle)
        checkLightAndDark(name)
    }

    private fun checkLightAndDark(name: String) {
        applyTheme(false)
        compose.onRoot().tryPerformAccessibilityChecks()
        screenshot("${name}_light")
        applyTheme(true)
        compose.onRoot().tryPerformAccessibilityChecks()
        screenshot("${name}_dark")
    }

    private fun applyTheme(darkTheme: Boolean) {
        dark = darkTheme
        compose.runOnUiThread {
            WindowCompat.getInsetsController(compose.activity.window, compose.activity.window.decorView).run {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    private fun screenshot(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val dir = File(
            InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
                ?: "/sdcard/Android/media/${instrumentation.targetContext.packageName}/additional_test_output"
        )
        check(dir.exists() || dir.mkdirs())
        compose.waitForIdle()
        SystemClock.sleep(100)
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        try {
            check(File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) })
        } finally {
            bitmap.recycle()
        }
    }

    private fun show(state: DnsUiState, selfUpdate: SelfUpdate) {
        compose.setContent {
            AdblockTheme(darkTheme = dark) {
                AdblockApp(
                    uiState = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    onEnabledChange = {},
                    onUrlChange = { _, _ -> },
                    onPrivateDns = {},
                    onVpnSettings = {},
                    themeMode = ThemeMode.System,
                    onThemeChange = {},
                    selfUpdate = selfUpdate,
                    onUpdateApp = {}
                )
            }
        }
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

    private fun string(@StringRes id: Int): String = compose.activity.getString(id)

    private companion object {
        const val SERVER = "https://adblock.example.workers.dev/dns-query/0123456af2e5"
        const val PRIVATE_DNS = "dns.google"
    }
}
