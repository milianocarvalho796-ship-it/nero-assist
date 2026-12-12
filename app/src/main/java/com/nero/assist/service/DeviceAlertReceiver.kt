package com.nero.assist.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.NetworkInfo
import android.net.wifi.WifiManager
import com.nero.assist.NeroApp

class DeviceAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val message = when (intent.action) {
            Intent.ACTION_POWER_CONNECTED -> "Carregador conectado."
            Intent.ACTION_POWER_DISCONNECTED -> "Carregador desconectado."
            Intent.ACTION_BATTERY_LOW -> "A bateria está fraca."
            WifiManager.NETWORK_STATE_CHANGED_ACTION -> wifiMessage(context, intent)
            else -> null
        } ?: return
        if (!NeroApp.settings.spokenAlertsEnabled) return

        val pending = goAsync()
        NeroApp.speakAlert(message) { pending.finish() }
    }

    @Suppress("DEPRECATION")
    private fun wifiMessage(context: Context, intent: Intent): String? {
        val connected = intent.getParcelableExtra<NetworkInfo>(WifiManager.EXTRA_NETWORK_INFO)
            ?.isConnected ?: return null
        val prefs = context.getSharedPreferences("nero_alert_state", Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_WIFI_CONNECTED)) {
            prefs.edit().putBoolean(KEY_WIFI_CONNECTED, connected).apply()
            return null
        }
        val previous = prefs.getBoolean(KEY_WIFI_CONNECTED, connected)
        if (previous == connected) return null
        prefs.edit().putBoolean(KEY_WIFI_CONNECTED, connected).apply()
        return if (connected) "Wi-Fi conectado." else "Wi-Fi desconectado."
    }

    companion object {
        private const val KEY_WIFI_CONNECTED = "wifi_connected"
    }
}
