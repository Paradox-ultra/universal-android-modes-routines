package app.paradox.modesroutines.core.device

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import app.paradox.modesroutines.core.automation.ConditionContext
import app.paradox.modesroutines.core.automation.ContextProvider
import app.paradox.modesroutines.core.database.Repository
import java.time.LocalDateTime

/** Small persisted runtime state written by listeners (e.g. which Bluetooth devices are connected). */
class RuntimeState(context: Context) {
    private val prefs = context.getSharedPreferences("runtime_state", Context.MODE_PRIVATE)

    var connectedBluetooth: Set<String>
        get() = prefs.getStringSet("bt", emptySet())!!.toSet()
        set(v) = prefs.edit().putStringSet("bt", v).apply()

    var lastWifiSsid: String?
        get() = prefs.getString("ssid", null)
        set(v) = prefs.edit().putString("ssid", v).apply()

    var lastBatteryLevel: Int
        get() = prefs.getInt("battery", -1)
        set(v) = prefs.edit().putInt("battery", v).apply()
}

object WifiInfoReader {
    /** Current SSID if Android reveals it (needs location permission + location enabled), else null. */
    @Suppress("DEPRECATION")
    fun currentSsid(context: Context): String? = runCatching {
        val wm = context.applicationContext.getSystemService(WifiManager::class.java)
        clean(wm.connectionInfo?.ssid)
    }.getOrNull()

    fun clean(raw: String?): String? {
        val s = raw?.trim()?.removeSurrounding("\"") ?: return null
        return if (s.isBlank() || s == WifiManager.UNKNOWN_SSID.removeSurrounding("\"") || s == "<unknown ssid>") null else s
    }
}

class AndroidConditionContext(
    private val context: Context,
    private val runtime: RuntimeState,
    override val activeModeIds: Set<Long>,
    private val variables: Map<String, String>,
) : ConditionContext {
    override val now: LocalDateTime = LocalDateTime.now()

    private val battery: Intent? by lazy { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }
    private val caps: NetworkCapabilities? by lazy {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
    }

    override val batteryPercent: Int by lazy {
        val bm = context.getSystemService(BatteryManager::class.java)
        bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 } ?: run {
            val l = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val s = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (l < 0) 0 else l * 100 / s
        }
    }
    override val isCharging: Boolean by lazy {
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL ||
            (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }
    override val wifiConnected: Boolean by lazy { caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
    override val wifiSsid: String? by lazy { if (wifiConnected) WifiInfoReader.currentSsid(context) else null }
    override val cellularConnected: Boolean by lazy { caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true }
    override val headphonesConnected: Boolean by lazy { DeviceProbe.headphonesConnected(context) }
    override val connectedBluetooth: Set<String> by lazy { runtime.connectedBluetooth }
    override fun variable(name: String): String? = variables[name]
}

class AndroidContextProvider(
    private val context: Context,
    private val runtime: RuntimeState,
    private val repo: Repository,
    private val variables: suspend () -> Map<String, String>,
) : ContextProvider {
    override suspend fun snapshot(): ConditionContext =
        AndroidConditionContext(context, runtime, repo.activeModes().map { it.id }.toSet(), variables())
}

object DeviceProbe {
    fun headphonesConnected(context: Context): Boolean {
        val am = context.getSystemService(AudioManager::class.java)
        val types = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
        )
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in types }
    }
}
