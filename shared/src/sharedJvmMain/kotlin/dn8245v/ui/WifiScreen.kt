package dn8245v.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dn8245v.AppState
import dn8245v.router.*

@Composable
fun WifiScreen(app: AppState) {
    var editing by remember { mutableStateOf<WifiNetwork?>(null) }
    var turningOff by remember { mutableStateOf<WifiNetwork?>(null) }
    var editingHours by remember { mutableStateOf<WifiOffHours?>(null) }
    val idle = app.working == null
    fun turn(n: WifiNetwork, on: Boolean) = app.change("Turning ${n.ssid} ${if (on) "on" else "off"}…", "${n.ssid} is ${if (on) "on" else "off"}.", app.wifi) { it.setWifi(n.id, WifiChange(enabled = on)) }
    Page {
        val networks = app.wifi.value
        app.wifi.problem?.let { item(span = StaggeredGridItemSpan.FullLine) { Problem(it) { app.refresh(listOf(app.wifi)) } } }
        if (networks == null && app.wifi.problem == null) items(2) { Section("Wi-Fi", AppIcons.Wifi) { repeat(4) { Blank() } } }
        items(networks.orEmpty(), key = { it.id }) { n -> NetworkCard(n, idle, { on -> if (on) turn(n, true) else turningOff = n }) { editing = n } }
        item {
            Section("Off hours", AppIcons.Clock, "Turn both networks off at set times. Cable devices stay online.", { app.offHours.value?.let { h -> EditButton(idle) { editingHours = h } } }) {
                Show(app.offHours, { app.refresh(listOf(app.offHours)) }) { h -> Fact("Schedule", if (h.enabled) "${clock(h.start)} to ${clock(h.stop)}, ${days(h.days)}" else "Off") }
            }
        }
    }
    editing?.let { n -> WifiDialog(n, { editing = null }) { c -> app.change("Changing ${n.ssid}. This can take a minute…", "Wi-Fi settings saved.", app.wifi) { it.setWifi(n.id, c) } } }
    turningOff?.let { n -> ConfirmDialog("Turn off ${n.ssid}?", "Every device on this network disconnects. If this device uses it, turn it back on from the other network or a cable.", "Turn off", { turningOff = null }) { turn(n, false) } }
    editingHours?.let { h ->
        HoursDialog(h, { editingHours = null }) { want -> app.change("Changing the Wi-Fi schedule…", "Schedule saved.", app.offHours) { it.setWifiOffHours(want) } }
    }
}

@Composable
private fun NetworkCard(n: WifiNetwork, idle: Boolean, onTurn: (Boolean) -> Unit, onEdit: () -> Unit) = Panel {
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (n.enabled) Badge(AppIcons.Wifi) else Badge(AppIcons.Wifi, c.onSurfaceVariant, c.surfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(n.ssid, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Note(n.link.label + if (n.enabled) "" else ", off")
        }
        AppSwitch(n.enabled, idle, onTurn, Modifier.semantics { contentDescription = "${n.ssid} on or off" })
    }
    if (n.password != null) PasswordRow(n.password)
    Fact("Security", n.security)
    Fact("Channel", (if (n.channel == 0) "Automatic" else "${n.channel ?: "?"}") + (n.width?.let { ", $it MHz wide" } ?: ""))
    Fact("Name visible to others", if (n.hidden) "No" else "Yes")
    FilledTonalButton(onEdit, Modifier.fillMaxWidth(), enabled = idle) { Text("Change name, password and channel") }
}

@Composable
private fun PasswordRow(password: String) {
    var shown by remember { mutableStateOf(false) }
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text("Password", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (shown) password else "••••••••", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            }
            IconButton({ shown = !shown }) { Icon(if (shown) AppIcons.EyeOff else AppIcons.Eye, if (shown) "Hide the password" else "Show the password", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            IconButton({ clipboard.setText(AnnotatedString(password)) }) { Icon(AppIcons.Copy, "Copy the password", Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun WifiDialog(n: WifiNetwork, onClose: () -> Unit, onSave: (WifiChange) -> Unit) {
    var ssid by remember { mutableStateOf(n.ssid) }
    var password by remember { mutableStateOf(n.password.orEmpty()) }
    var security by remember { mutableStateOf(n.security) }
    var hidden by remember { mutableStateOf(n.hidden) }
    var channel by remember { mutableStateOf(n.channel) }
    var width by remember { mutableStateOf(n.width) }
    var wps by remember { mutableStateOf(n.wps) }
    val change = WifiChange(
        ssid = ssid.takeIf { it != n.ssid }, password = password.takeIf { it.isNotEmpty() && it != n.password }, security = security.takeIf { it != n.security },
        hidden = hidden.takeIf { it != n.hidden }, channel = channel.takeIf { it != n.channel }, width = width.takeIf { it != n.width }, wps = wps.takeIf { it != n.wps },
    )
    FormSheet("${n.link.label} network", onClose, save = if (change != WifiChange() && ssid.isNotBlank() && (change.password == null || password.length in 8..63)) ({ onSave(change) }) else null) {
        Field("Name", ssid) { ssid = it }
        if (security != "Open") Field("Password", password, secret = true, hint = "At least 8 characters") { password = it }
        Choices("Security", (listOf(n.security) + HuaweiRouter.SECURITY_FIELDS.keys).distinct(), security, { it }) { security = it }
        if (n.width != null) Choices("Channel width, MHz", HuaweiRouter.WIDTHS.keys.filter { it != "20/40/80" || n.link == Link.Wifi5 }, width, { it.orEmpty() }) { width = it; if (it != n.width) channel = 0 }
        if (n.channels.isNotEmpty()) Choices("Channel", if (width == n.width) n.channels else listOf(0), channel, { if (it == 0) "Automatic" else "$it" }) { channel = it }
        SwitchRow("Hide the network name", hidden) { hidden = it }
        wps?.let { on -> SwitchRow("WPS button", on, about = "Lets devices join without the password. Safer off.") { wps = it } }
        Note("Changing the name, password or security disconnects everyone on this network, and they need to join again.")
    }
}

private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private fun days(d: Set<Int>) = if (d.size == 7) "every day" else d.sorted().joinToString(", ") { DAYS[it - 1] }
fun clock(minutes: Int) = "%02d:%02d".format(java.util.Locale.US, minutes / 60, minutes % 60)
fun parseClock(s: String): Int? = Regex("""(\d{1,2}):(\d{2})""").matchEntire(s.trim())?.destructured?.let { (h, m) -> (h.toInt() * 60 + m.toInt()).takeIf { h.toInt() < 24 && m.toInt() < 60 } }

@Composable
private fun HoursDialog(h: WifiOffHours, onClose: () -> Unit, onSave: (WifiOffHours) -> Unit) {
    var enabled by remember { mutableStateOf(h.enabled) }
    var start by remember { mutableStateOf(clock(h.start)) }
    var stop by remember { mutableStateOf(clock(h.stop)) }
    var chosen by remember { mutableStateOf(h.days) }
    val a = parseClock(start)
    val b = parseClock(stop)
    val want = if (!enabled) h.copy(enabled = false) else if (a != null && b != null && a != b && chosen.isNotEmpty()) WifiOffHours(true, a, b, chosen) else null
    FormSheet("Wi-Fi off hours", onClose, save = want?.takeIf { it != h }?.let { { onSave(it) } }) {
        SwitchRow("Use a schedule", enabled) { enabled = it }
        if (enabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Off at", start, Modifier.weight(1f), hint = "24-hour, like 23:30") { start = it }
                Field("On again at", stop, Modifier.weight(1f)) { stop = it }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (d in 1..7) FilterChip(d in chosen, { chosen = if (d in chosen) chosen - d else chosen + d }, { Text(DAYS[d - 1]) })
            }
            Note("While Wi-Fi is off, a phone can't reach the router. Only a computer on a cable can.")
        }
    }
}
