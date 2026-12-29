package com.vasilispngs.adblock.vpn

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.vasilispngs.adblock.AdblockApplication
import com.vasilispngs.adblock.MainActivity
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.appContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ProtectionTileService : TileService() {
    private var destroyed = false

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val state = (applicationContext as AdblockApplication).currentTunnelState
        tile.state = if (state == TunnelState.Off) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.subtitle = if (state == TunnelState.Connecting) getString(R.string.tunnel_connecting) else null
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun(::toggle) else toggle()
    }

    override fun onDestroy() {
        destroyed = true
        super.onDestroy()
    }

    private fun toggle() {
        val container = appContainer
        val tunnel = container.tunnel
        when (tunnel.state.value) {
            TunnelState.Off -> {
                if (VpnService.prepare(this) != null) {
                    open(Intent(this, MainActivity::class.java))
                } else {
                    container.scope.launch(Dispatchers.Main.immediate) {
                        val validUrl = dohUrl(container.preferences.currentUrl()) != null
                        if (tunnel.state.value != TunnelState.Off) return@launch
                        if (validUrl) {
                            tunnel.start()
                        } else if (!destroyed) {
                            open(Intent(this@ProtectionTileService, MainActivity::class.java))
                        }
                    }
                }
            }
            TunnelState.AlwaysOn, TunnelState.Lockdown -> open(
                if (tunnel.vpnSettings) Intent(Settings.ACTION_VPN_SETTINGS) else Intent(this, MainActivity::class.java)
            )
            TunnelState.Connecting, TunnelState.On -> tunnel.stop()
        }
    }

    private fun open(intent: Intent) {
        val _ = runCatching {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
            )
        }
    }
}
