package app.paradox.modesroutines.background

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.paradox.modesroutines.Graph
import app.paradox.modesroutines.core.automation.EventType
import app.paradox.modesroutines.core.automation.TriggerEvent
import app.paradox.modesroutines.core.device.Notifier
import app.paradox.modesroutines.core.device.WifiInfoReader

/**
 * Listener service for events Android only delivers to dynamically registered receivers
 * (screen, unlock, charger, battery level, headset) plus Wi-Fi network callbacks.
 * It is started only while an enabled automation needs one of these triggers, does no polling,
 * and must be a foreground service so Android does not kill it.
 */
class TriggerService : Service() {

    private var lastLevel = -1
    private var fullReported = false
    private var wifiNetwork: Network? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> emit(EventType.SCREEN_ON)
                Intent.ACTION_SCREEN_OFF -> emit(EventType.SCREEN_OFF)
                Intent.ACTION_USER_PRESENT -> emit(EventType.USER_PRESENT)
                Intent.ACTION_POWER_CONNECTED -> emit(EventType.POWER_CONNECTED)
                Intent.ACTION_POWER_DISCONNECTED -> { fullReported = false; emit(EventType.POWER_DISCONNECTED) }
                Intent.ACTION_HEADSET_PLUG -> if (!isInitialStickyBroadcast) {
                    emit(if (intent.getIntExtra("state", 0) == 1) EventType.HEADSET_CONNECTED else EventType.HEADSET_DISCONNECTED)
                }
                Intent.ACTION_BATTERY_CHANGED -> onBattery(intent)
            }
        }
    }

    private fun onBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        if (level < 0) return
        val pct = level * 100 / scale
        val prev = if (lastLevel >= 0) lastLevel else Graph.runtime.lastBatteryLevel
        if (prev >= 0 && pct != prev) {
            emit(EventType.BATTERY_LEVEL, mapOf("level" to pct.toString(), "previous" to prev.toString()))
        }
        if (pct != lastLevel) { lastLevel = pct; Graph.runtime.lastBatteryLevel = pct }
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        if (status == BatteryManager.BATTERY_STATUS_FULL && !fullReported) { fullReported = true; emit(EventType.BATTERY_FULL) }
    }

    private fun onWifiCapabilities(network: Network, caps: NetworkCapabilities) {
        if (wifiNetwork == network) return
        wifiNetwork = network
        val ssid = if (Build.VERSION.SDK_INT >= 31) WifiInfoReader.clean((caps.transportInfo as? WifiInfo)?.ssid)
        else WifiInfoReader.currentSsid(this)
        Graph.runtime.lastWifiSsid = ssid
        emit(EventType.WIFI_CONNECTED, buildMap { ssid?.let { put("ssid", it) } })
    }

    private fun onWifiLost(network: Network) {
        if (wifiNetwork != network) return
        wifiNetwork = null
        val ssid = Graph.runtime.lastWifiSsid
        emit(EventType.WIFI_DISCONNECTED, buildMap { ssid?.let { put("ssid", it) } })
    }

    /**
     * NetworkCallback(int flags) only exists on Android 12+; calling it on Android 10/11 throws
     * NoSuchMethodError, so the no-arg constructor is used there.
     */
    private val wifiCallback: ConnectivityManager.NetworkCallback by lazy {
        if (Build.VERSION.SDK_INT >= 31) {
            object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = onWifiCapabilities(network, caps)
                override fun onLost(network: Network) = onWifiLost(network)
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = onWifiCapabilities(network, caps)
                override fun onLost(network: Network) = onWifiLost(network)
            }
        }
    }

    private var registered = false

    private fun emit(type: EventType, data: Map<String, String> = emptyMap()) = Graph.dispatch(TriggerEvent(type, data))

    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
        startInForeground()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_HEADSET_PLUG); addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        val cm = getSystemService(ConnectivityManager::class.java)
        // Seed the current Wi-Fi network so the initial callback is not reported as a new connection.
        cm.activeNetwork?.let { n -> if (cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) wifiNetwork = n }
        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        runCatching { cm.registerNetworkCallback(req, wifiCallback) }
        registered = true
    }

    private fun startInForeground() {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, Notifier.ID_SERVICE,
            Notifier.serviceNotification(this, TriggerRegistry.listenerTriggerCount.coerceAtLeast(1)), type)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground() // refresh the count shown
        return START_STICKY
    }

    override fun onDestroy() {
        if (registered) {
            runCatching { unregisterReceiver(receiver) }
            runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(wifiCallback) }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun isRunning(ctx: Context): Boolean {
            @Suppress("DEPRECATION")
            val am = ctx.getSystemService(android.app.ActivityManager::class.java)
            @Suppress("DEPRECATION")
            return am.getRunningServices(50).any { it.service.className == TriggerService::class.java.name }
        }
    }
}
