package com.vasilispngs.adblock.vpn

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.vasilispngs.adblock.MainActivity
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.appContainer

class ProtectionTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val state = appContainer.tunnel.state.value
        tile.state = if (state == TunnelState.Off) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.subtitle = if (state == TunnelState.Connecting) getString(R.string.tunnel_connecting) else null
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val tunnel = appContainer.tunnel
        when (tunnel.state.value) {
            TunnelState.Off ->
                if (VpnService.prepare(this) == null) tunnel.start() else open(Intent(this, MainActivity::class.java))
            TunnelState.AlwaysOn, TunnelState.Lockdown -> open(Intent(Settings.ACTION_VPN_SETTINGS))
            TunnelState.Connecting, TunnelState.On -> tunnel.stop()
        }
    }

    private fun open(intent: Intent) {
        startActivityAndCollapse(
            PendingIntent.getActivity(this, 0, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        )
    }
}
