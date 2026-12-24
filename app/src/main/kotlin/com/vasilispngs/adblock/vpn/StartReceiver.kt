package com.vasilispngs.adblock.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.vasilispngs.adblock.appContainer
import com.vasilispngs.adblock.data.consumeSelfUpdate
import com.vasilispngs.adblock.data.notifyUpdated
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class StartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED && context.consumeSelfUpdate()) {
                    context.notifyUpdated()
                }
                val container = context.appContainer
                if (container.preferences.isEnabled() && VpnService.prepare(context) == null) container.tunnel.start()
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
            } finally {
                result.finish()
            }
        }
    }
}
