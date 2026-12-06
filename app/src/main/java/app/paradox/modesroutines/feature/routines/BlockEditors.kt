@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.paradox.modesroutines.feature.routines

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.rounded.DoNotDisturbAlt
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.paradox.modesroutines.core.automation.*
import app.paradox.modesroutines.core.common.*
import app.paradox.modesroutines.ui.*
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

// ------------------------------------------------------------------ Triggers

private val triggerKinds: List<Pair<String, () -> Trigger>> = listOf(
    "Time of day" to { TimeTrigger(8, 0) },
    "Specific date & time" to { DateTimeTrigger(System.currentTimeMillis() + 3_600_000) },
    "Every few minutes" to { IntervalTrigger(60) },
    "Battery level" to { BatteryLevelTrigger(20, true) },
    "Charger" to { PowerTrigger(true) },
    "Battery full" to { BatteryFullTrigger },
    "Wi-Fi" to { WifiTrigger(true) },
    "Bluetooth" to { BluetoothTrigger(true) },
    "Screen" to { ScreenTrigger(true) },
    "Phone unlocked" to { UnlockTrigger },
    "Phone restarts" to { BootTrigger },
    "Wired headset" to { HeadsetTrigger(true) },
    "Notification received" to { NotificationTrigger() },
    "A mode turns on or off" to { ModeChangeTrigger(0, true) },
)

private fun triggerKindOf(t: Trigger) = triggerKinds.indexOfFirst { it.second()::class == t::class }.coerceAtLeast(0)

@Composable
fun TriggerEditorDialog(initial: Trigger?, modes: List<ModeDef>, onDismiss: () -> Unit, onSave: (Trigger) -> Unit) {
    var t by remember { mutableStateOf(initial ?: TimeTrigger(8, 0)) }
    EditorDialog(if (initial == null) "When should it start?" else "Edit when it starts", onDismiss, onSave = { onSave(t) }) {
        DropdownField("When", triggerKinds, triggerKinds[triggerKindOf(t)], { it.first }, { t = it.second() })
        Spacer(Modifier.height(12.dp))
        when (val v = t) {
            is TimeTrigger -> {
                TimeFields(v.hour, v.minute) { h, m -> t = v.copy(hour = h, minute = m) }
                DaysPicker(v.days) { t = v.copy(days = it) }
            }
            is DateTimeTrigger -> {
                val dt = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(v.epochMillis), ZoneId.systemDefault())
                DateField(dt.toLocalDate()) { d -> t = v.copy(epochMillis = d.atTime(dt.toLocalTime()).toMillis()) }
                TimeFields(dt.hour, dt.minute) { h, m -> t = v.copy(epochMillis = dt.withHour(h).withMinute(m).toMillis()) }
            }
            is IntervalTrigger -> NumberField("Minutes (min 15 recommended)", v.minutes, { t = v.copy(minutes = it.coerceAtLeast(1)) })
            is BatteryLevelTrigger -> {
                Choice(listOf(true to "Drops below", false to "Rises to"), v.below) { t = v.copy(below = it) }
                LabeledSlider("Battery", v.percent, 1..99, "%") { t = v.copy(percent = it) }
            }
            is PowerTrigger -> Choice(listOf(true to "Connected", false to "Disconnected"), v.connected) { t = v.copy(connected = it) }
            is WifiTrigger -> {
                Choice(listOf(true to "Connects", false to "Disconnects"), v.connected) { t = v.copy(connected = it) }
                TextInput("Network name (blank = any)", v.ssid ?: "") { t = v.copy(ssid = it.ifBlank { null }) }
                Hint("Android reveals the network name only with location permission (\"Allow all the time\" for background).")
            }
            is BluetoothTrigger -> {
                Choice(listOf(true to "Connects", false to "Disconnects"), v.connected) { t = v.copy(connected = it) }
                TextInput("Device name contains (blank = any)", v.deviceName ?: "") { t = v.copy(deviceName = it.ifBlank { null }) }
            }
            is ScreenTrigger -> Choice(listOf(true to "Turns on", false to "Turns off"), v.on) { t = v.copy(on = it) }
            is HeadsetTrigger -> Choice(listOf(true to "Plugged in", false to "Unplugged"), v.connected) { t = v.copy(connected = it) }
            is NotificationTrigger -> {
                var pick by remember { mutableStateOf(false) }
                ListRow("From app", v.packageName ?: "Any app", onClick = { pick = true },
                    trailing = { if (v.packageName != null) TextButton(onClick = { t = v.copy(packageName = null) }) { Text("Clear") } })
                if (pick) AppPickerDialog({ pick = false }) { app -> t = v.copy(packageName = app.packageName); pick = false }
                TextInput("Contains keyword (optional)", v.keyword ?: "") { t = v.copy(keyword = it.ifBlank { null }) }
                Hint("Matched on the device only. Notification text is never stored or uploaded.")
            }
            is ModeChangeTrigger -> {
                ModePicker(modes, v.modeId) { t = v.copy(modeId = it) }
                Choice(listOf(true to "Turns on", false to "Turns off"), v.activated) { t = v.copy(activated = it) }
            }
            BatteryFullTrigger, UnlockTrigger, BootTrigger -> Hint(t.describe())
        }
        if (t.mechanism() == TriggerMechanism.LISTENER_SERVICE) {
            Hint("Keeps a silent notification showing while this is on, so Android lets the app notice it.")
        }
    }
}

private fun LocalDateTime.toMillis() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

// ------------------------------------------------------------------ Conditions

private val conditionKinds: List<Pair<String, () -> Condition>> = listOf(
    "Time range" to { TimeRangeCondition(8 * 60, 17 * 60) },
    "Days of week" to { DaysCondition(WEEKDAYS) },
    "Battery level" to { BatteryCondition(Compare.LESS, 30) },
    "Charging" to { ChargingCondition(true) },
    "Wi-Fi" to { WifiCondition(true) },
    "Bluetooth device" to { BluetoothCondition(true) },
    "Headphones" to { HeadphonesCondition(true) },
    "Mobile data" to { MobileDataCondition(true) },
    "A mode is on or off" to { ModeCondition(0, true) },
    "Variable" to { VariableCondition("counter", Compare.GREATER, "0") },
    "Group of conditions" to { ConditionGroup(LogicOp.OR) },
)

@Composable
fun ConditionEditorDialog(initial: Condition?, modes: List<ModeDef>, onDismiss: () -> Unit, onSave: (Condition) -> Unit) {
    var c by remember { mutableStateOf(initial ?: TimeRangeCondition(8 * 60, 17 * 60)) }
    val kind = conditionKinds.indexOfFirst { it.second()::class == c::class }.coerceAtLeast(0)
    EditorDialog(if (initial == null) "Add condition" else "Edit condition", onDismiss, onSave = { onSave(c) }) {
        DropdownField("If", conditionKinds, conditionKinds[kind], { it.first }, { c = it.second() })
        Spacer(Modifier.height(12.dp))
        when (val v = c) {
            is TimeRangeCondition -> {
                Text("From", style = MaterialTheme.typography.labelLarge)
                TimeFields(v.startMinute / 60, v.startMinute % 60) { h, m -> c = v.copy(startMinute = h * 60 + m) }
                Text("Until", style = MaterialTheme.typography.labelLarge)
                TimeFields(v.endMinute / 60, v.endMinute % 60) { h, m -> c = v.copy(endMinute = h * 60 + m) }
                Hint("Can go past midnight, for example 10 PM to 7 AM.")
            }
            is DaysCondition -> DaysPicker(v.days) { c = v.copy(days = it) }
            is BatteryCondition -> {
                Choice(listOf(Compare.LESS to "Below", Compare.GREATER to "Above"), v.op) { c = v.copy(op = it) }
                LabeledSlider("Battery", v.percent, 1..100, "%") { c = v.copy(percent = it) }
            }
            is ChargingCondition -> Choice(listOf(true to "Charging", false to "Not charging"), v.charging) { c = v.copy(charging = it) }
            is WifiCondition -> {
                Choice(listOf(true to "Connected", false to "Not connected"), v.connected) { c = v.copy(connected = it) }
                TextInput("Network name (blank = any)", v.ssid ?: "") { c = v.copy(ssid = it.ifBlank { null }) }
            }
            is BluetoothCondition -> {
                Choice(listOf(true to "Connected", false to "Not connected"), v.connected) { c = v.copy(connected = it) }
                TextInput("Device name contains (blank = any)", v.deviceName ?: "") { c = v.copy(deviceName = it.ifBlank { null }) }
            }
            is HeadphonesCondition -> Choice(listOf(true to "Connected", false to "Not connected"), v.connected) { c = v.copy(connected = it) }
            is MobileDataCondition -> Choice(listOf(true to "On mobile data", false to "Not on mobile data"), v.connected) { c = v.copy(connected = it) }
            is ModeCondition -> {
                ModePicker(modes, v.modeId) { c = v.copy(modeId = it) }
                Choice(listOf(true to "Is on", false to "Is off"), v.active) { c = v.copy(active = it) }
            }
            is VariableCondition -> {
                TextInput("Variable name", v.name) { c = v.copy(name = it.filter { ch -> ch.isLetterOrDigit() || ch == '_' }) }
                Choice(Compare.entries.map { it to it.symbol }, v.op) { c = v.copy(op = it) }
                TextInput("Value", v.value) { c = v.copy(value = it) }
            }
            is ConditionGroup -> Hint("Adds an empty group. Add conditions inside it afterwards.")
        }
    }
}

// ------------------------------------------------------------------ Actions

@Composable
fun ActionPickerDialog(onDismiss: () -> Unit, onPick: (Action) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val perms = rememberPermissionState()
    val caps = remember(perms) { app.paradox.modesroutines.core.device.CapabilityDetector.actions(ctx).associateBy { it.name } }
    val tokens = LocalTokens.current
    AlertDialog(onDismissRequest = onDismiss, shape = MaterialTheme.shapes.extraLarge,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Add action") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ActionCategory.entries.forEach { cat ->
                    Text(cat.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
                    ActionRegistry.all.filter { it.category == cat }.forEach { d ->
                        val cap = caps[d.displayName]
                        val unsupported = cap?.status == CapabilityStatus.UNSUPPORTED
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                                .clickable(enabled = !unsupported) { onPick(d.template()) }.padding(vertical = 8.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconBadge(AppIcons.action(d.template()), if (unsupported) tokens.neutral else MaterialTheme.colorScheme.primary, 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(d.displayName, style = MaterialTheme.typography.bodyLarge,
                                    color = if (unsupported) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                                Text(d.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                when {
                                    unsupported -> Text("Not supported on this phone: ${cap?.detail}", style = MaterialTheme.typography.labelSmall, color = tokens.danger)
                                    cap != null && cap.missingPermissions.isNotEmpty() ->
                                        Text("Needs ${cap.missingPermissions.joinToString()}", style = MaterialTheme.typography.labelSmall, color = tokens.warning)
                                }
                            }
                        }
                    }
                }
                Text("Restricted by Android", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
                ActionRegistry.restricted.forEach { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(androidx.compose.material.icons.Icons.Rounded.DoNotDisturbAlt, tokens.neutral, 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(r.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        r.panel?.let { panel -> TextButton(onClick = { onPick(OpenSettingsAction(panel)) }) { Text("Open settings instead") } }
                    }
                }
            }
        })
}
@Composable
fun ActionEditorDialog(
    initial: Action, modes: List<ModeDef>, routines: List<Routine>, isNew: Boolean,
    onDismiss: () -> Unit, onSave: (Action) -> Unit,
) {
    var a by remember { mutableStateOf(initial) }
    var pickApp by remember { mutableStateOf(false) }
    val d = ActionRegistry.descriptorFor(a)
    EditorDialog(if (isNew) "Add: ${d?.displayName}" else "Edit: ${d?.displayName}", onDismiss, onSave = { onSave(a) },
        valid = when (val v = a) {
            is LaunchAppAction -> v.packageName.isNotBlank()
            is ActivateModeAction -> v.modeId > 0; is DeactivateModeAction -> v.modeId > 0; is ToggleModeAction -> v.modeId > 0
            is RunRoutineAction -> v.routineId > 0
            is HttpAction -> v.url.startsWith("http://") || v.url.startsWith("https://")
            is OpenUrlAction -> v.url.contains(":")
            is SetVariableAction -> v.name.isNotBlank(); is MathAction -> v.name.isNotBlank()
            else -> true
        }) {
        d?.let { Hint(it.description + if (it.oemNotes.isNotBlank()) "\n${it.oemNotes}" else "") }
        d?.let { desc -> MissingPermissionsBanner(desc.permissions) }
        Spacer(Modifier.height(8.dp))
        when (val v = a) {
            is SetSettingAction -> SettingValueEditor(v.key, v.value) { a = v.copy(value = it) }
            is LaunchAppAction -> {
                OutlinedButton(onClick = { pickApp = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (v.packageName.isBlank()) "Choose app" else (v.label ?: v.packageName))
                }
                if (pickApp) AppPickerDialog({ pickApp = false }) { app -> a = v.copy(packageName = app.packageName, label = app.label); pickApp = false }
            }
            is OpenUrlAction -> TextInput("URL", v.url) { a = v.copy(url = it.trim()) }
            is NavigateAction -> TextInput("Destination (address or place)", v.destination) { a = v.copy(destination = it) }
            is NotifyAction -> {
                TextInput("Title", v.title) { a = v.copy(title = it) }
                TextInput("Text (use {variable} to insert values)", v.text) { a = v.copy(text = it) }
            }
            is StartTimerAction -> {
                NumberField("Minutes", v.seconds / 60, { a = v.copy(seconds = it.coerceIn(1, 1439) * 60) })
                TextInput("Label", v.label) { a = v.copy(label = it) }
            }
            is OpenSettingsAction -> DropdownField("Settings screen", SettingsPanel.entries, v.panel, { it.label }, { a = v.copy(panel = it) })
            is ActivateModeAction -> ModePicker(modes, v.modeId) { a = v.copy(modeId = it) }
            is DeactivateModeAction -> ModePicker(modes, v.modeId) { a = v.copy(modeId = it) }
            is ToggleModeAction -> ModePicker(modes, v.modeId) { a = v.copy(modeId = it) }
            is WaitAction -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("Minutes", v.seconds / 60, { m -> a = v.copy(seconds = m * 60 + v.seconds % 60) }, Modifier.weight(1f))
                NumberField("Seconds", v.seconds % 60, { s -> a = v.copy(seconds = (v.seconds / 60) * 60 + s.coerceIn(0, 59)) }, Modifier.weight(1f))
            }
            is SetVariableAction -> {
                TextInput("Variable name", v.name) { a = v.copy(name = it.filter { ch -> ch.isLetterOrDigit() || ch == '_' }) }
                val stored = v.secret && Redactor.isSealed(v.value)
                TextInput(if (stored) "Value (stored; type to replace)" else "Value", if (stored) "" else v.value) { a = v.copy(value = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Secret", style = MaterialTheme.typography.bodyMedium)
                        Hint("Encrypted on this phone, hidden in history and left out of exports.")
                    }
                    SoftSwitch(v.secret, { a = v.copy(secret = it) })
                }
            }
            is MathAction -> {
                TextInput("Variable name", v.name) { a = v.copy(name = it.filter { ch -> ch.isLetterOrDigit() || ch == '_' }) }
                Choice(MathOp.entries.map { it to it.symbol }, v.op) { a = v.copy(op = it) }
                TextInput("Operand", v.operand.toString().removeSuffix(".0")) { s -> s.toDoubleOrNull()?.let { a = v.copy(operand = it) } }
            }
            is HttpAction -> {
                Choice(HttpMethod.entries.map { it to it.name }, v.method) { a = v.copy(method = it) }
                TextInput("URL", v.url) { a = v.copy(url = it.trim()) }
                TextInput("Headers (one per line, Name: value)", v.headers.entries.joinToString("\n") { "${it.key}: ${it.value}" }, singleLine = false) { s ->
                    a = v.copy(headers = s.lines().mapNotNull { l -> l.split(":", limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() } }
                        .filter { it.first.isNotBlank() }.toMap())
                }
                if (v.method == HttpMethod.POST) TextInput("JSON body", v.body ?: "", singleLine = false) { a = v.copy(body = it) }
                NumberField("Timeout (s)", v.timeoutSeconds, { a = v.copy(timeoutSeconds = it.coerceIn(1, 60)) })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Allow local network", style = MaterialTheme.typography.bodyMedium)
                        Hint("Only for your own devices, e.g. a home hub at 192.168.x.x. Loopback and cloud-metadata addresses stay blocked.")
                    }
                    SoftSwitch(v.allowLocalNetwork, { a = v.copy(allowLocalNetwork = it) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Save response", style = MaterialTheme.typography.bodyMedium)
                        Hint("Keep the first 4 KB in {http_body}. Off by default so responses with personal data are not stored.")
                    }
                    SoftSwitch(v.saveResponse, { a = v.copy(saveResponse = it) })
                }
                Hint("Put tokens in Settings › Secrets and reference them as {{secret:name}}. The result code is kept in {http_status}.")
            }
            is RunRoutineAction -> DropdownField("Routine", routines, routines.firstOrNull { it.id == v.routineId }, { it.name }, { a = v.copy(routineId = it.id) })
            is RepeatAction -> NumberField("Times (max 100)", v.times, { a = v.copy(times = it.coerceIn(1, 100)) })
            is BranchAction -> Hint("Edit the branch condition and its THEN/ELSE actions in the builder after adding it.")
            StopRoutineAction -> Hint("Stops the routine; remaining actions are skipped.")
        }
    }
}

// ------------------------------------------------------------------ Small building blocks

@Composable
fun EditorDialog(title: String, onDismiss: () -> Unit, onSave: () -> Unit, valid: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, shape = MaterialTheme.shapes.extraLarge,
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) },
        confirmButton = { TextButton(onClick = onSave, enabled = valid) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun <T> Choice(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (v, label) -> PillChip(v == selected, label, { onSelect(v) }) }
    }
}

@Composable
fun TextInput(label: String, value: String, singleLine: Boolean = true, onChange: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    SoftTextField(text, { text = it; onChange(it) }, label, singleLine = singleLine, minLines = if (singleLine) 1 else 3)
}

@Composable
fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun LabeledSlider(label: String, value: Int, range: IntRange, unit: String, onChange: (Int) -> Unit) {
    Text("$label: $value$unit", style = MaterialTheme.typography.labelLarge)
    Slider(value.toFloat(), { onChange(it.toInt()) }, valueRange = range.first.toFloat()..range.last.toFloat())
}

/** Shows the time; tapping opens Android's time picker in the phone's 12/24-hour format. */
@Composable
fun TimeFields(hour: Int, minute: Int, onChange: (Int, Int) -> Unit) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val text = android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date.from(
        LocalDateTime.now().withHour(hour).withMinute(minute).atZone(ZoneId.systemDefault()).toInstant()))
    OutlinedButton({ open = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(text) }
    if (open) {
        val state = rememberTimePickerState(hour, minute, android.text.format.DateFormat.is24HourFormat(ctx))
        // The dial doesn't fit short or zoomed screens; typing does.
        val typed = LocalConfiguration.current.screenHeightDp < 600
        AlertDialog(onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { onChange(state.hour, state.minute); open = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
            text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                if (typed) TimeInput(state) else TimePicker(state)
            } })
    }
}

@Composable
private fun DateField(date: java.time.LocalDate, onChange: (java.time.LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(date.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)))
    }
    if (open) {
        // The picker works in UTC days.
        val state = rememberDatePickerState(date.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = {
                state.selectedDateMillis?.let { onChange(java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneOffset.UTC).toLocalDate()) }; open = false
            }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } }) { DatePicker(state) }
    }
}

@Composable
fun DaysPicker(mask: Int, onChange: (Int) -> Unit) {
    Column {
        Choice(listOf(0 to "Every day", WEEKDAYS to "Weekdays", WEEKENDS to "Weekends"), if (mask in setOf(0, WEEKDAYS, WEEKENDS)) mask else -1) { onChange(it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DayOfWeek.entries.forEach { d ->
                val bit = 1 shl (d.value - 1)
                val on = mask == 0 || mask and bit != 0
                PillChip(on, d.getDisplayName(java.time.format.TextStyle.SHORT, LocalConfiguration.current.locales[0]), {
                    val base = if (mask == 0) 0b1111111 else mask
                    val next = base xor bit
                    onChange(if (next == 0b1111111) 0 else next)
                })
            }
        }
    }
}

@Composable
fun ModePicker(modes: List<ModeDef>, selected: Long, onSelect: (Long) -> Unit) {
    if (modes.isEmpty()) Hint("Create a mode first in the Modes tab.")
    else DropdownField("Mode", modes, modes.firstOrNull { it.id == selected }, { it.name }, { onSelect(it.id) })
}
