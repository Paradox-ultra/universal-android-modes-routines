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
        val usesSecrets = SecretStore.PLACEHOLDER.containsMatchIn(a.url) || a.headers.values.any { SecretStore.PLACEHOLDER.containsMatchIn(it) } ||
            (a.body?.let { SecretStore.PLACEHOLDER.containsMatchIn(it) } == true)
        val usesSecretVars = secrets.secretVariableNames().any { n -> "{$n}" in a.url || a.body?.contains("{$n}") == true }
        if ((usesSecrets || usesSecretVars) && !a.url.trim().startsWith("https://", ignoreCase = true)) {
            return ActionResult.Failure("Secrets are only sent over https; this request uses plain http", "Change the URL to https://")
        }
        val (url, missingInUrl) = secrets.resolve(interpolate(a.url, vars))
        if (url == null) return ActionResult.Failure("Secret \"$missingInUrl\" is not stored", "Add it in Settings › Secrets")
        val headers = mutableMapOf<String, String>()
        for ((k, v) in a.headers) {
            val (resolved, missing) = secrets.resolve(v)
            if (resolved == null) return ActionResult.Failure("Secret \"$missing\" is not stored", "Add it in Settings › Secrets")
            headers[k] = resolved
        }
        val (body, missingInBody) = a.body?.let { secrets.resolve(interpolate(it, vars)) } ?: (null to null)
        if (missingInBody != null) return ActionResult.Failure("Secret \"$missingInBody\" is not stored", "Add it in Settings › Secrets")
        // Only idempotent GET requests may be retried automatically; a POST/webhook is never repeated.
        val retryable = a.method == HttpMethod.GET
        val outcome = withContext(Dispatchers.IO) {
            http.execute(HttpRequestSpec(a.method.name, url, headers, body, a.timeoutSeconds.coerceIn(1, 60) * 1000L, a.allowLocalNetwork))
        }
        return when (outcome) {
            is HttpOutcome.Blocked -> ActionResult.Failure("Blocked: ${outcome.reason}", "Use a public https URL")
            is HttpOutcome.NetworkError -> ActionResult.Failure(outcome.reason + if (!retryable) " (not retried: POST may have side effects)" else "",
                "Check your connection", transient = retryable)
            is HttpOutcome.Response -> {
                vars.set("http_status", outcome.code.toString())
                if (a.saveResponse) vars.set("http_body", outcome.body)
                val via = if (outcome.redirects > 0) " after ${outcome.redirects} redirect(s)" else ""
                when {
                    outcome.code in 200..299 -> ActionResult.Success("HTTP ${outcome.code}$via")
                    outcome.code in 300..399 -> ActionResult.Failure("HTTP ${outcome.code} redirect without a usable Location")
                    outcome.code >= 500 -> ActionResult.Failure("Server error HTTP ${outcome.code}", "Try again later", transient = retryable)
                    else -> ActionResult.Failure("HTTP ${outcome.code}", if (outcome.code == 401 || outcome.code == 403) "Check the credentials/secret used in headers" else null)
                }
            }
        }
    }

    private val http = SafeHttpClient()
}