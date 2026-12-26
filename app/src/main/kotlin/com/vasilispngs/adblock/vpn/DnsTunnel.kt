package com.vasilispngs.adblock.vpn

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ServiceStartNotAllowedException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import android.service.quicksettings.TileService
import androidx.core.net.toUri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate

enum class TunnelState { Off, Connecting, On, AlwaysOn, Lockdown }

data class BackgroundProtection(
    val batteryOptimized: Boolean = false,
    val backgroundRestricted: Boolean = false
)

class DnsTunnel(private val context: Context) {
    private val packageUri = "package:${context.packageName}".toUri()
    private val _state = MutableStateFlow(TunnelState.Off)
    val state: StateFlow<TunnelState> = _state.asStateFlow()

    private val _serverFailure = MutableStateFlow<DohResult?>(null)
    val serverFailure: StateFlow<DohResult?> = _serverFailure.asStateFlow()

    private val reportLock = Any()
    private var unreachableCount = 0

    @Volatile
    private var online = false

    val vpnSettings = hasActivity(Intent(Settings.ACTION_VPN_SETTINGS))
    private val batterySettings = hasBatterySettings()
    private val appDetailsSettings = hasActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))

    private val _background = MutableStateFlow(readBackground())
    val background: StateFlow<BackgroundProtection> = _background.asStateFlow()

    fun refreshBackground() {
        _background.value = readBackground()
    }

    fun start() {
        val previous = _state.value
        if (previous == TunnelState.Off) update(TunnelState.Connecting)
        try {
            context.startForegroundService(Intent(context, DnsVpnService::class.java))
        } catch (_: ServiceStartNotAllowedException) {
            if (previous == TunnelState.Off) update(TunnelState.Off)
        }
    }

    fun stop() {
        if (_state.value == TunnelState.Off) return
        try {
            context.startService(Intent(context, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_STOP))
        } catch (_: IllegalStateException) {
            update(TunnelState.Off)
        }
    }

    internal fun update(state: TunnelState) {
        val previous = _state.getAndUpdate { state }
        if (state == TunnelState.Connecting || state == TunnelState.Off) {
            synchronized(reportLock) {
                unreachableCount = 0
                _serverFailure.value = null
            }
        }
        if (previous != state) TileService.requestListeningState(context, ComponentName(context, ProtectionTileService::class.java))
    }

    internal fun serverChanged() {
        synchronized(reportLock) {
            unreachableCount = 0
            _serverFailure.value = null
        }
    }

    internal fun setOnline(value: Boolean) {
        synchronized(reportLock) {
            online = value
            if (!value) {
                unreachableCount = 0
                if (_serverFailure.value is DohResult.Unreachable) _serverFailure.value = null
            }
        }
    }

    internal fun report(result: DohResult, immediate: Boolean = false) {
        synchronized(reportLock) {
            when (result) {
                is DohResult.Answer -> {
                    unreachableCount = 0
                    _serverFailure.value = null
                }
                is DohResult.Rejected, DohResult.Failed -> {
                    unreachableCount = 0
                    _serverFailure.value = result
                }
                is DohResult.Unreachable -> {
                    if (!online) return
                    unreachableCount++
                    if (immediate || _serverFailure.value != null || unreachableCount >= UNREACHABLE_THRESHOLD) {
                        _serverFailure.value = result
                    }
                }
            }
        }
    }

    private fun readBackground(): BackgroundProtection {
        val power = context.getSystemService(PowerManager::class.java)
        val activity = context.getSystemService(ActivityManager::class.java)
        return BackgroundProtection(
            batteryOptimized = batterySettings && power?.isIgnoringBatteryOptimizations(context.packageName) == false,
            backgroundRestricted = appDetailsSettings && activity?.isBackgroundRestricted == true
        )
    }

    @SuppressLint("BatteryLife")
    private fun hasBatterySettings(): Boolean =
        hasActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri)) ||
            hasActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))

    private fun hasActivity(intent: Intent): Boolean =
        context.packageManager.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(0)) != null

    private companion object {
        const val UNREACHABLE_THRESHOLD = 3
    }
}
