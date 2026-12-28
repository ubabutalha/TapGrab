package com.tapgrab.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager

/** Everything that can hold a download back: network choice and battery. */
object Guard {
    val limits = listOf(0, 10, 15, 20, 25, 30)

    /** Null when the download may run, otherwise the text that says what it waits for. */
    fun problem(c: Context, force: Boolean = false): Int? = Net.problem(c) ?: if (!force && batteryLow(c)) R.string.err_battery else null

    fun batteryLow(limit: Int, level: Int, charging: Boolean) = limit > 0 && level in 0 until limit && !charging
    private fun batteryLow(c: Context): Boolean {
        val now = c.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        val scale = now.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return batteryLow(Prefs.battery(c), now.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / scale, now.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
    }
}

/** Applies the "Download using" setting. */
object Net {
    val choices = listOf("any" to R.string.net_any, "wifi" to R.string.net_wifi, "mobile" to R.string.net_mobile)

    fun manager(c: Context) = c.getSystemService(ConnectivityManager::class.java)!!

    /** Null when downloading is allowed right now, otherwise the text that explains why not. */
    fun problem(c: Context, caps: NetworkCapabilities? = manager(c).let { it.getNetworkCapabilities(it.activeNetwork) }): Int? {
        if (caps == null) return R.string.err_network
        val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val mobile = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        return when (Prefs.network(c)) {
            "wifi" -> if (wifi) null else R.string.err_wifi
            "mobile" -> if (mobile && !wifi) null else R.string.err_mobile
            else -> null
        }
    }
}
