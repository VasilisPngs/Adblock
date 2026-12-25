package com.vasilispngs.adblock.ui.theme

import android.app.UiModeManager
import android.content.pm.PackageManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalRippleThemeConfiguration
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.RippleDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont

private val GoogleSansFlex = GoogleFont("Google Sans Flex")

private val AppTypography = Typography(
    fontFamily = FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
            Font(googleFont = GoogleSansFlex, weight = weight)
        }
    )
)

@Composable
fun AdblockTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val contrast = systemContrast()
    val colorScheme = remember(context, configuration, contrast, darkTheme) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    val rippleTheme = remember(context) {
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) {
            RippleDefaults.InsetFocusRingThemeConfiguration
        } else {
            RippleDefaults.ThemeConfiguration
        }
    }
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = AppTypography
    ) {
        CompositionLocalProvider(
            LocalRippleThemeConfiguration provides rippleTheme,
            content = content
        )
    }
}

@Composable
private fun systemContrast(): Float {
    val context = LocalContext.current
    val uiModeManager = remember(context) { context.getSystemService(UiModeManager::class.java) }
    return produceState(uiModeManager.contrast, uiModeManager) {
        val listener = UiModeManager.ContrastChangeListener { value = it }
        uiModeManager.addContrastChangeListener(context.mainExecutor, listener)
        value = uiModeManager.contrast
        awaitDispose { uiModeManager.removeContrastChangeListener(listener) }
    }.value
}
