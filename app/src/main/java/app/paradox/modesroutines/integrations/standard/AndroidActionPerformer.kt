package app.paradox.modesroutines.integrations.standard

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import app.paradox.modesroutines.core.automation.ActionPerformer
import app.paradox.modesroutines.core.automation.VariableStore
import app.paradox.modesroutines.core.automation.describe
import app.paradox.modesroutines.core.common.*
import app.paradox.modesroutines.core.device.AndroidSettingsDevice
import app.paradox.modesroutines.core.device.Notifier
import app.paradox.modesroutines.core.device.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/** Tracks whether an app screen is visible, which decides if activities may be started directly. */
object ForegroundTracker {
    @Volatile var visibleActivities = 0
    val isForeground get() = visibleActivities > 0
}

/** Executes actions with standard Android APIs only. Every result reflects the real API outcome. */
class AndroidActionPerformer(
    private val context: Context,
    private val device: AndroidSettingsDevice,
    private val secrets: SecretStore,
) : ActionPerformer {

    override suspend fun perform(action: Action, vars: VariableStore): ActionResult = when (action) {
        is SetSettingAction -> device.write(action.key, action.value)
        is LaunchAppAction -> {
            val intent = context.packageManager.getLaunchIntentForPackage(action.packageName)
            if (intent == null) ActionResult.Failure("App ${action.packageName} is not installed or has no launcher screen",
                "Edit the action and pick an installed app")
            else startActivity(intent, action.label ?: action.packageName)
        }
        is OpenUrlAction -> {
            val uri = Uri.parse(action.url.trim())
            if (uri.scheme.isNullOrBlank()) ActionResult.Failure("Invalid URL", "Use a full URL such as https://example.com")
            else startActivity(Intent(Intent.ACTION_VIEW, uri), action.url)
        }
        is NavigateAction -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(action.destination))), "Navigation")
        is OpenSettingsAction -> startActivity(Intent(panelAction(action.panel)), "${action.panel.label} settings")
        is StartTimerAction -> startActivity(Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, action.seconds.coerceIn(1, 86_399))
            .putExtra(AlarmClock.EXTRA_MESSAGE, action.label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true), "Timer")
        is NotifyAction -> {
            val title = interpolate(action.title, vars); val text = interpolate(action.text, vars)
            if (Notifier.userNotification(context, title, text)) ActionResult.Success("Notification posted")
            else ActionResult.Failure("Notifications are blocked for this app", "Allow notifications", AppPermission.POST_NOTIFICATIONS)
        }
        is HttpAction -> http(action, vars)
        else -> ActionResult.Failure("Action ${action.describe()} is handled by the engine, not the performer")
    }

    private suspend fun interpolate(text: String, vars: VariableStore): String {
        var out = text
        Regex("""\{([A-Za-z0-9_]+)\}""").findAll(text).forEach { m ->
            vars.get(m.groupValues[1])?.let { out = out.replace(m.value, it) }
        }
        return out
    }

    private fun panelAction(p: SettingsPanel) = when (p) {
        SettingsPanel.WIFI -> Settings.Panel.ACTION_WIFI
        SettingsPanel.INTERNET -> Settings.Panel.ACTION_INTERNET_CONNECTIVITY
        SettingsPanel.VOLUME -> Settings.Panel.ACTION_VOLUME
        SettingsPanel.NFC -> Settings.Panel.ACTION_NFC
        SettingsPanel.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
        SettingsPanel.AIRPLANE -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
        SettingsPanel.SOUND -> Settings.ACTION_SOUND_SETTINGS
        SettingsPanel.DISPLAY -> Settings.ACTION_DISPLAY_SETTINGS
        SettingsPanel.BATTERY -> Settings.ACTION_BATTERY_SAVER_SETTINGS
        SettingsPanel.LOCATION -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
        SettingsPanel.ACCESSIBILITY -> Settings.ACTION_ACCESSIBILITY_SETTINGS
        SettingsPanel.APPS -> Settings.ACTION_APPLICATION_SETTINGS
    }

    private suspend fun startActivity(intent: Intent, label: String): ActionResult = withContext(Dispatchers.Main) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) == null) {
            return@withContext ActionResult.Failure("No app on this device can open $label", "Install an app that handles this action")
        }
        if (!ForegroundTracker.isForeground) {
            return@withContext if (Notifier.tapToOpen(context, label, intent))
                ActionResult.Success("App in background: posted a tap-to-open notification for $label")
            else ActionResult.Failure("Android blocks opening $label from the background and notifications are off",
                "Allow notifications so a tap-to-open notification can be shown", AppPermission.POST_NOTIFICATIONS)
        }
        try {
            context.startActivity(intent); ActionResult.Success("Opened $label")
        } catch (e: ActivityNotFoundException) {
            ActionResult.Failure("No app can open $label")
        } catch (e: SecurityException) {
            ActionResult.Failure("Android refused to open $label: ${e.message}")
        }
    }

    private suspend fun http(a: HttpAction, vars: VariableStore): ActionResult {
        val (url, missingInUrl) = secrets.resolve(interpolate(a.url, vars))
        if (url == null) return ActionResult.Failure("Secret \"$missingInUrl\" is not stored", "Add it in Settings › Secrets")
        if (!url.startsWith("https://") && !url.startsWith("http://")) return ActionResult.Failure("Only http(s) URLs are allowed")
        val headers = mutableMapOf<String, String>()
        for ((k, v) in a.headers) {
            val (resolved, missing) = secrets.resolve(v)
            if (resolved == null) return ActionResult.Failure("Secret \"$missing\" is not stored", "Add it in Settings › Secrets")
            headers[k] = resolved
        }
        val body = a.body?.let { secrets.resolve(interpolate(it, vars)).first }
        return withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = a.method.name
                    connectTimeout = a.timeoutSeconds.coerceIn(1, 60) * 1000
                    readTimeout = a.timeoutSeconds.coerceIn(1, 60) * 1000
                    instanceFollowRedirects = true
                    headers.forEach { (k, v) -> setRequestProperty(k, v) }
                    if (a.method == HttpMethod.POST) {
                        doOutput = true
                        if (headers.keys.none { it.equals("Content-Type", true) }) setRequestProperty("Content-Type", "application/json")
                        outputStream.use { it.write((body ?: "").toByteArray()) }
                    }
                }
                val code = conn.responseCode
                val text = (if (code >= 400) conn.errorStream else conn.inputStream)?.use { s ->
                    val buf = ByteArray(MAX_BODY); var n = 0
                    while (n < MAX_BODY) { val r = s.read(buf, n, MAX_BODY - n); if (r < 0) break; n += r }
                    String(buf, 0, n, Charsets.UTF_8)
                } ?: ""
                vars.set("http_status", code.toString())
                vars.set("http_body", text)
                when {
                    code in 200..399 -> ActionResult.Success("HTTP $code")
                    code >= 500 -> ActionResult.Failure("Server error HTTP $code", "Try again later", transient = true)
                    else -> ActionResult.Failure("HTTP $code", if (code == 401 || code == 403) "Check the credentials/secret used in headers" else null)
                }
            } catch (e: UnknownHostException) {
                ActionResult.Failure("No internet or unknown host", "Check your connection", transient = true)
            } catch (e: SocketTimeoutException) {
                ActionResult.Failure("Request timed out after ${a.timeoutSeconds}s", "Increase the timeout or check the server", transient = true)
            } catch (e: IOException) {
                ActionResult.Failure("Network error: ${e.message}", transient = true)
            } finally {
                conn?.disconnect()
            }
        }
    }

    companion object { private const val MAX_BODY = 4096 }
}
