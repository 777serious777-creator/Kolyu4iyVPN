package com.kolyu4iy.vpn

import android.app.Application
import android.content.Context
import com.kolyu4iy.vpn.core.AppPreferences
import com.kolyu4iy.vpn.core.NotificationHelper
import com.kolyu4iy.vpn.core.ProfileStore
import com.kolyu4iy.vpn.core.VpnController

class Kolyu4iyApp : Application() {
    lateinit var profileStore: ProfileStore
        private set
    lateinit var preferences: AppPreferences
        private set
    lateinit var controller: VpnController
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannel(this)
        profileStore = ProfileStore(this)
        preferences = AppPreferences(this)
        controller = VpnController(this, preferences, profileStore)
    }

    companion object {
        fun from(context: Context): Kolyu4iyApp = context.applicationContext as Kolyu4iyApp
    }
}
