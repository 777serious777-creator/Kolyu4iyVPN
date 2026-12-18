package com.kolyu4iy.vpn.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.kolyu4iy.vpn.Kolyu4iyApp

/** Handles the "Disconnect" action on the ongoing VPN notification. */
class VpnActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == ACTION_DISCONNECT) {
            Kolyu4iyApp.from(context).controller.disconnect()
        }
    }

    companion object {
        const val ACTION_DISCONNECT = "com.kolyu4iy.vpn.action.DISCONNECT"
    }
}
