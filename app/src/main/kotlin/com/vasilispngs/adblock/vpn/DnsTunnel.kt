package com.vasilispngs.adblock.vpn

import android.app.ServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TunnelState { Off, Connecting, On, AlwaysOn, Lockdown }

class DnsTunnel(private val context: Context) {
    private val _state = MutableStateFlow(TunnelState.Off)
    val state: StateFlow<TunnelState> = _state.asStateFlow()

    private val _serverFailure = MutableStateFlow<DohResult?>(null)
    val serverFailure: StateFlow<DohResult?> = _serverFailure.asStateFlow()

    @Volatile
    private var online = false

    val vpnSettings = Intent(Settings.ACTION_VPN_SETTINGS).resolveActivity(context.packageManager) != null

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
        try {
            context.startService(Intent(context, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_STOP))
        } catch (_: IllegalStateException) {
            update(TunnelState.Off)
        }
    }

    internal fun update(state: TunnelState) {
        _state.value = state
        if (state == TunnelState.Connecting) _serverFailure.value = null
    }

    internal fun serverChanged() {
        _serverFailure.value = null
    }

    internal fun setOnline(value: Boolean) {
        online = value
        if (!value && _serverFailure.value is DohResult.Unreachable) _serverFailure.value = null
    }

    internal fun report(result: DohResult) {
        _serverFailure.value = when (result) {
            is DohResult.Answer -> null
            is DohResult.Rejected, DohResult.Failed -> result
            is DohResult.Unreachable -> if (online) result else return
        }
    }
}
