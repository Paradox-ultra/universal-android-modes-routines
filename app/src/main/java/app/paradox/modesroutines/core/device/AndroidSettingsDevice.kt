package app.paradox.modesroutines.core.device

import android.app.NotificationManager
import android.content.Context
import android.content.res.Resources
import android.media.AudioManager
import android.provider.Settings
import app.paradox.modesroutines.core.automation.SettingsDevice
import app.paradox.modesroutines.core.common.ActionResult
import app.paradox.modesroutines.core.common.AppPermission
import app.paradox.modesroutines.core.common.SettingKey
import kotlin.math.roundToInt

/** Real implementation over Settings.System, AudioManager and NotificationManager. No simulated success. */
class AndroidSettingsDevice(private val context: Context) : SettingsDevice {

    private val audio get() = context.getSystemService(AudioManager::class.java)
    private val nm get() = context.getSystemService(NotificationManager::class.java)
    private val cr get() = context.contentResolver

    /** Device-specific maximum brightness (many Xiaomi/OPPO devices use 2047 or 4095 instead of 255). */
    val brightnessMax: Int by lazy {
        val id = Resources.getSystem().getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android")
        val v = if (id != 0) runCatching { Resources.getSystem().getInteger(id) }.getOrDefault(255) else 255
        if (v in 1..65535) v else 255
    }

    private fun stream(key: SettingKey) = when (key) {
        SettingKey.MEDIA_VOLUME -> AudioManager.STREAM_MUSIC
        SettingKey.RING_VOLUME -> AudioManager.STREAM_RING
        SettingKey.NOTIFICATION_VOLUME -> AudioManager.STREAM_NOTIFICATION
        SettingKey.ALARM_VOLUME -> AudioManager.STREAM_ALARM
        else -> -1
    }

    override fun read(key: SettingKey): Int? = runCatching {
        when (key) {
            SettingKey.BRIGHTNESS -> (Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS) * 100.0 / brightnessMax).roundToInt()
            SettingKey.AUTO_BRIGHTNESS -> Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE)
            SettingKey.SCREEN_TIMEOUT -> Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT) / 1000
            SettingKey.RINGER_MODE -> audio.ringerMode
            SettingKey.DND -> when (nm.currentInterruptionFilter) {
                NotificationManager.INTERRUPTION_FILTER_PRIORITY -> 1
                NotificationManager.INTERRUPTION_FILTER_NONE -> 2
                NotificationManager.INTERRUPTION_FILTER_ALARMS -> 3
                else -> 0
            }
            else -> {
                val s = stream(key)
                val max = audio.getStreamMaxVolume(s).coerceAtLeast(1)
                (audio.getStreamVolume(s) * 100.0 / max).roundToInt()
            }
        }
    }.getOrNull()

    /** Raw device units: brightness level and volume step index; other keys are already exact. */
    override fun readRaw(key: SettingKey): Int? = runCatching {
        when (key) {
            SettingKey.BRIGHTNESS -> Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS)
            SettingKey.MEDIA_VOLUME, SettingKey.RING_VOLUME, SettingKey.NOTIFICATION_VOLUME, SettingKey.ALARM_VOLUME ->
                audio.getStreamVolume(stream(key))
            else -> read(key)
        }
    }.getOrNull()

    override fun writeRaw(key: SettingKey, raw: Int): ActionResult = when (key) {
        SettingKey.BRIGHTNESS -> {
            if (!Settings.System.canWrite(context)) needPermission(AppPermission.WRITE_SETTINGS)
            else runCatching {
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, raw.coerceIn(1, brightnessMax))
                ActionResult.Success("Brightness restored") as ActionResult
            }.getOrElse { ActionResult.Failure("API error: ${it.message}") }
        }
        SettingKey.MEDIA_VOLUME, SettingKey.RING_VOLUME, SettingKey.NOTIFICATION_VOLUME, SettingKey.ALARM_VOLUME -> try {
            val s = stream(key)
            audio.setStreamVolume(s, raw.coerceIn(0, audio.getStreamMaxVolume(s)), 0)
            ActionResult.Success("${key.label} restored")
        } catch (e: SecurityException) {
            ActionResult.Failure("Permission denied: ${e.message}", "Grant Do Not Disturb access", AppPermission.NOTIFICATION_POLICY)
        }
        else -> write(key, raw)
    }

    override fun matches(key: SettingKey, current: Int, desired: Int): Boolean = when (key) {
        SettingKey.BRIGHTNESS -> kotlin.math.abs(current - desired) <= 2
        SettingKey.MEDIA_VOLUME, SettingKey.RING_VOLUME, SettingKey.NOTIFICATION_VOLUME, SettingKey.ALARM_VOLUME -> {
            val max = audio.getStreamMaxVolume(stream(key)).coerceAtLeast(1)
            (current * max / 100.0).roundToInt() == (desired * max / 100.0).roundToInt()
        }
        else -> current == desired
    }

    override fun write(key: SettingKey, value: Int): ActionResult {
        val v = value.coerceIn(key.min, key.max)
        return try {
            when (key) {
                SettingKey.BRIGHTNESS, SettingKey.AUTO_BRIGHTNESS, SettingKey.SCREEN_TIMEOUT -> {
                    if (!Settings.System.canWrite(context)) return needPermission(AppPermission.WRITE_SETTINGS)
                    when (key) {
                        SettingKey.BRIGHTNESS -> {
                            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (v * brightnessMax / 100.0).roundToInt().coerceAtLeast(1))
                        }
                        SettingKey.AUTO_BRIGHTNESS -> Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, v)
                        else -> Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, v * 1000)
                    }
                }
                SettingKey.DND -> {
                    if (!nm.isNotificationPolicyAccessGranted) return needPermission(AppPermission.NOTIFICATION_POLICY)
                    nm.setInterruptionFilter(when (v) {
                        1 -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
                        2 -> NotificationManager.INTERRUPTION_FILTER_NONE
                        3 -> NotificationManager.INTERRUPTION_FILTER_ALARMS
                        else -> NotificationManager.INTERRUPTION_FILTER_ALL
                    })
                }
                SettingKey.RINGER_MODE -> {
                    if (!nm.isNotificationPolicyAccessGranted) return needPermission(AppPermission.NOTIFICATION_POLICY)
                    audio.ringerMode = v
                }
                else -> {
                    val s = stream(key)
                    val max = audio.getStreamMaxVolume(s)
                    audio.setStreamVolume(s, (v * max / 100.0).roundToInt(), 0)
                }
            }
            val after = read(key)
            if (after != null && !matches(key, after, v) && key != SettingKey.BRIGHTNESS) {
                ActionResult.Failure(
                    "${key.label} did not change (device reports ${key.format(after)})",
                    "The system or another app may be blocking this setting (e.g. DND blocks ring volume).",
                )
            } else ActionResult.Success("${key.label} set to ${key.format(v)}")
        } catch (e: SecurityException) {
            val perm = if (key == SettingKey.DND || key == SettingKey.RINGER_MODE || key == SettingKey.RING_VOLUME ||
                key == SettingKey.NOTIFICATION_VOLUME) AppPermission.NOTIFICATION_POLICY else AppPermission.WRITE_SETTINGS
            ActionResult.Failure("Permission denied: ${e.message ?: "SecurityException"}", "Grant ${perm.title}", perm)
        } catch (e: Exception) {
            ActionResult.Failure("API error: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun needPermission(p: AppPermission) =
        ActionResult.Failure("Permission denied: ${p.title} not granted", "Grant ${p.title} in Settings › Permission Center", p)
}
