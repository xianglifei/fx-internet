package com.fxinternet.android.vpn

import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.fxinternet.android.MainActivity
import com.fxinternet.android.data.shortNodeName

class FxTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        FxRuntime.init(this)
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        FxRuntime.init(this)
        val state = FxRuntime.uiState.value
        if (state.vpnRunning || state.vpnStarting) {
            FxRuntime.stopVpn(this)
        } else {
            val settings = FxRuntime.settingsStore.current
            val needsSetup = settings.subscriptionUrl.isBlank() ||
                settings.allowedPackages.isEmpty() ||
                VpnService.prepare(this) != null
            if (needsSetup) {
                val launch = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val pi = android.app.PendingIntent.getActivity(
                        this,
                        2,
                        launch,
                        android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    startActivityAndCollapse(pi)
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(launch)
                }
            } else {
                FxRuntime.startVpn(this)
            }
        }
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val s = FxRuntime.uiState.value
        tile.state = when {
            s.vpnRunning -> Tile.STATE_ACTIVE
            s.vpnStarting -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = "fx-internet"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                s.vpnRunning -> {
                    val exit = shortNodeName(if (s.proxyNow == "AUTO") s.autoNow else s.proxyNow)
                    exit.ifBlank { s.statusTitle }
                }
                s.vpnStarting -> "启动中…"
                else -> "已停止"
            }
        }
        tile.updateTile()
    }
}
