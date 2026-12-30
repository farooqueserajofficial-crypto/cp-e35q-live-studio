package com.ezystream.app.data

import android.content.Context

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("ezystream_prefs", Context.MODE_PRIVATE)

    var permissionsCompleted: Boolean
        get() = prefs.getBoolean("permissions_completed", false)
        set(value) = prefs.edit().putBoolean("permissions_completed", value).apply()

    var setupCompleted: Boolean
        get() = prefs.getBoolean("setup_completed", false)
        set(value) = prefs.edit().putBoolean("setup_completed", value).apply()

    var relayUrl: String
        get() = prefs.getString("relay_url", "http://192.168.1.50:8787") ?: "http://192.168.1.50:8787"
        set(value) = prefs.edit().putString("relay_url", value.trim().trimEnd('/')).apply()

    var pairingPin: String
        get() = prefs.getString("pairing_pin", "") ?: ""
        set(value) = prefs.edit().putString("pairing_pin", value.trim()).apply()
}
