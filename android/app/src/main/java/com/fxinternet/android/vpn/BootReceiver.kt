package com.fxinternet.android.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        FxRuntime.init(context)
        val settings = FxRuntime.settingsStore.current
        if (!settings.autoStartOnBoot || !settings.vpnDesiredActive) return
        if (settings.subscriptionUrl.isBlank() || settings.allowedPackages.isEmpty()) return

        // Only auto-start if VPN permission was already granted by the user
        if (VpnService.prepare(context) == null) {
            FxRuntime.startVpn(context)
        }
    }
}
