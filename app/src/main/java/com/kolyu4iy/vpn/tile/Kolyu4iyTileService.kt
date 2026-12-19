package com.kolyu4iy.vpn.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.kolyu4iy.vpn.Kolyu4iyApp
import com.kolyu4iy.vpn.MainActivity
import com.kolyu4iy.vpn.R
import com.kolyu4iy.vpn.core.VpnStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Quick Settings tile: toggles the active profile or opens the app to create one. */
class Kolyu4iyTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        collectJob?.cancel()
        collectJob = scope.launch {
            Kolyu4iyApp.from(this@Kolyu4iyTileService).controller.status.collectLatest { updateTile(it) }
        }
    }

    override fun onStopListening() {
        collectJob?.cancel()
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.coroutineContext.cancelChildren()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        val app = Kolyu4iyApp.from(this)
        val status = app.controller.status.value
        when (status) {
            is VpnStatus.Connected, is VpnStatus.Preparing, is VpnStatus.Disconnecting -> {
                app.controller.disconnect()
            }
            else -> {
                val profile = app.profileStore.profiles.value.firstOrNull { it.id == app.profileStore.activeId.value }
                    ?: app.profileStore.profiles.value.firstOrNull()
                if (profile == null || VpnService.prepare(this) != null) {
                    openApp()
                } else {
                    app.controller.connect(profile)
                }
            }
        }
    }

    private fun updateTile(status: VpnStatus) {
        val tile: Tile = qsTile ?: return
        val connected = status is VpnStatus.Connected
        val verified = (status as? VpnStatus.Connected)?.verified == true
        val busy = status is VpnStatus.Preparing || status is VpnStatus.Disconnecting
        tile.state = when {
            connected && verified -> Tile.STATE_ACTIVE
            connected || busy -> Tile.STATE_UNAVAILABLE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = "Kolyu4iyVPN"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when (status) {
                is VpnStatus.Connected -> if (status.verified) status.endpoint else "Трафик не идёт"
                is VpnStatus.Preparing -> "Подключение…"
                is VpnStatus.Disconnecting -> "Отключение…"
                is VpnStatus.Failed -> "Ошибка"
                else -> "Выключено"
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
