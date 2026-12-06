package com.vasilispngs.adblock

import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vasilispngs.adblock.ui.DnsScreen
import com.vasilispngs.adblock.ui.DnsViewModel
import com.vasilispngs.adblock.ui.TvDnsScreen
import com.vasilispngs.adblock.ui.theme.AdblockTheme
import com.vasilispngs.adblock.ui.theme.AdblockTvTheme
import com.vasilispngs.adblock.vpn.dohUrl

class MainActivity : ComponentActivity() {
    private val viewModel: DnsViewModel by viewModels { DnsViewModel.Factory }
    private var ready = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)
        if (savedInstanceState == null) openFromIntent(intent)
        val isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            themeMode?.let { current ->
                if (isTv) {
                    AdblockTvTheme {
                        TvDnsScreen(viewModel = viewModel, themeMode = current)
                    }
                } else {
                    AdblockTheme {
                        DnsScreen(viewModel = viewModel, themeMode = current)
                    }
                }
                SideEffect { ready = true }
            }
        }
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (ready) content.viewTreeObserver.removeOnPreDrawListener(this)
                return ready
            }
        })
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val light = resources.getBoolean(R.bool.light_system_bars)
        WindowCompat.getInsetsController(window, window.decorView).run {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
        window.setBackgroundDrawableResource(R.color.window_background)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openFromIntent(intent)
    }

    private fun openFromIntent(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        val data = intent.data ?: return
        if (!data.isHierarchical || data.scheme != DEEP_LINK_SCHEME || data.host != DEEP_LINK_HOST) return
        data.getQueryParameter(URL_PARAMETER)?.let(::dohUrl)?.let(viewModel::proposeUrl)
    }

    private companion object {
        const val DEEP_LINK_SCHEME = "adblock"
        const val DEEP_LINK_HOST = "dns"
        const val URL_PARAMETER = "url"
    }
}
