package dn8245v.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dn8245v.AppState
import dn8245v.router.Device
import dn8245v.router.Link
import java.net.NetworkInterface

private enum class Show(val label: String) { Online("Online"), All("All"), Blocked("Blocked") }

/** The addresses of the device this app runs on, so nobody blocks themselves by accident. */
private fun ownAddresses(): Set<String> = runCatching {
    NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.mapNotNull { it.hostAddress }.toSet()
}.getOrDefault(emptySet())

@Composable
fun DevicesScreen(app: AppState) {
    var show by rememberSaveable { mutableStateOf(Show.Online) }
    var search by rememberSaveable { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    val all = app.devices.value
    val own = remember(all) { ownAddresses() }
    val shown = all.orEmpty().filter {
        (show == Show.All || show == Show.Online && it.online || show == Show.Blocked && it.blocked) &&
            (search.isBlank() || listOf(app.nameOf(it), it.ip, it.mac).any { s -> s.contains(search.trim(), true) })
    }.sortedWith(compareBy({ !it.online }, { app.nameOf(it).lowercase() }))
    Page(gap = 8.dp) {
        item(span = StaggeredGridItemSpan.FullLine) { SearchBox(search) { search = it } }
        item(span = StaggeredGridItemSpan.FullLine) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (s in Show.entries) Chip(s.label + if (all == null) "" else " ${when (s) { Show.Online -> all.count { it.online }; Show.All -> all.size; Show.Blocked -> all.count { it.blocked } }}", s == show) { show = s }
            }
        }
        app.devices.problem?.let { item(span = StaggeredGridItemSpan.FullLine) { Problem(it) { app.refresh(listOf(app.devices)) } } }
        if (all == null) { if (app.devices.problem == null) items(4) { Panel { Blank(); Blank() } } }
        else if (shown.isEmpty()) item(span = StaggeredGridItemSpan.FullLine) {
            Note(if (search.isNotBlank()) "No device matches your search." else if (show == Show.Blocked) "No device is blocked." else "No devices to show.", Modifier.padding(vertical = 24.dp))
        }
        items(shown, key = { it.mac }) { d -> DeviceRow(app, d, d.ip in own) { open = d.mac } }
    }
    all?.firstOrNull { it.mac == open }?.let { DeviceSheet(app, it, it.ip.isNotEmpty() && it.ip in own) { open = null } }
}

@Composable
private fun SearchBox(value: String, onChange: (String) -> Unit) = TextField(
    value, { onChange(it.replace("\n", "")) }, Modifier.fillMaxWidth(), placeholder = { Text("Search by name or address") }, singleLine = true, shape = CircleShape,
    leadingIcon = { Icon(AppIcons.Search, null, Modifier.padding(start = 6.dp)) },
    trailingIcon = if (value.isEmpty()) null else { { IconButton({ onChange("") }) { Icon(AppIcons.Close, "Clear the search") } } },
    colors = TextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
    ),
)

@Composable
private fun DeviceBadge(d: Device) {
    val c = MaterialTheme.colorScheme
    when {
        d.blocked -> Badge(AppIcons.Block, c.onErrorContainer, c.errorContainer, 40.dp)
        !d.online -> Badge(icon(d.link), c.onSurfaceVariant, c.surfaceVariant, 40.dp)
        else -> Badge(icon(d.link), size = 40.dp)
    }
}

private fun icon(l: Link) = when (l) { Link.Cable -> AppIcons.Cable; Link.Unknown -> AppIcons.Devices; else -> AppIcons.Wifi }

@Composable
private fun DeviceRow(app: AppState, d: Device, own: Boolean, onOpen: () -> Unit) =
    Surface(onOpen, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DeviceBadge(d)
            Column(Modifier.weight(1f)) {
                Text(app.nameOf(d), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Note(listOfNotNull(if (own) "This device" else null, d.ip.ifEmpty { null }, d.link.takeIf { it != Link.Unknown }?.label, d.signalDbm?.let(::signal)).joinToString(" · ").ifEmpty { d.mac })
                limitText(d)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
            }
            when {
                d.blocked -> Pill("Blocked", MaterialTheme.colorScheme.onErrorContainer, MaterialTheme.colorScheme.errorContainer)
                !d.online -> Pill("Offline", MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceVariant)
            }
            Icon(AppIcons.Next, null, tint = MaterialTheme.colorScheme.outline)
        }
    }

private fun signal(dbm: Int) = when { dbm >= -60 -> "Strong signal"; dbm >= -72 -> "Fair signal"; else -> "Weak signal" }
private fun limitText(d: Device): String? {
    val parts = listOfNotNull(d.downLimitMbps?.let { "${short(it)} down" }, d.upLimitMbps?.let { "${short(it)} up" })
    return if (parts.isEmpty()) null else "Limited to ${parts.joinToString(", ")} Mbps"
}
private fun short(x: Double) = if (x % 1 == 0.0) x.toInt().toString() else x.toString()

@Composable
private fun DeviceSheet(app: AppState, d: Device, own: Boolean, onClose: () -> Unit) {
    var name by remember { mutableStateOf(app.nameOf(d)) }
    var down by remember { mutableStateOf(d.downLimitMbps?.let(::short).orEmpty()) }
    var up by remember { mutableStateOf(d.upLimitMbps?.let(::short).orEmpty()) }
    LaunchedEffect(Unit) { app.show(app.sites) }
    val idle = app.working == null
    val quiet = MaterialTheme.colorScheme.outlineVariant
    fun parse(s: String): Double? = if (s.isBlank()) 0.0 else s.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.1..1000.0 }
    Sheet(app.nameOf(d), onClose, if (own) "This device" else if (d.blocked) "Blocked" else if (d.online) "Online" else "Offline", icon = { DeviceBadge(d) }) {
        app.working?.let { LinearProgressIndicator(Modifier.fillMaxWidth()); Note(it) }
        app.notice?.let { Text(it.text, color = if (it.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) }
        SwitchRow("Block from the network", d.blocked, idle && (!own || d.blocked), if (own) "You are using this device now, so it can't block itself." else null) { on ->
            app.change(if (on) "Blocking ${app.nameOf(d)}…" else "Unblocking ${app.nameOf(d)}…", if (on) "${app.nameOf(d)} is blocked." else "${app.nameOf(d)} can connect again.", app.devices) { it.setBlocked(d.mac, on, d.hostname) }
        }
        Show(app.sites, { app.refresh(listOf(app.sites)) }) { s ->
            SwitchRow("Apply the blocked websites list", d.mac in s.macs, idle, "The list has ${s.sites.size} ${if (s.sites.size == 1) "site" else "sites"}. Edit it under Network.") { on ->
                app.change("Changing the website filter…", if (on) "The website list applies to this device." else "The website list no longer applies to this device.", app.sites) { it.setSitesBlockedFor(d.mac, on, d.hostname) }
            }
        }
        HorizontalDivider(color = quiet)
        Text("Speed limit", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Field("Down, Mbps", down, Modifier.weight(1f), number = true) { down = it }
            Field("Up, Mbps", up, Modifier.weight(1f), number = true) { up = it }
        }
        val (a, b) = parse(down) to parse(up)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Note(if (a == null || b == null) "Enter speeds from 0.1 to 1000." else "Leave a box empty for no limit.", Modifier.weight(1f))
            Button({ app.change("Setting the speed limit…", "Speed limit saved.", app.devices) { it.setSpeedLimit(d.mac, a, b) } },
                enabled = idle && a != null && b != null && (a != (d.downLimitMbps ?: 0.0) || b != (d.upLimitMbps ?: 0.0))) { Text("Apply") }
        }
        HorizontalDivider(color = quiet)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Name in this app", name, Modifier.weight(1f)) { name = it }
            TextButton({ app.rename(d, if (name == d.hostname) "" else name) }, enabled = name != app.nameOf(d)) { Text("Rename") }
        }
        if (d.ip.isNotEmpty()) Fact("Address", d.ip)
        Fact("Hardware address", d.mac)
        if (d.link != Link.Unknown) Fact("Connected by", d.link.label)
        d.signalDbm?.let { Fact("Signal", "${signal(it)} ($it dBm)") }
        d.linkMbps?.let { Fact("Wi-Fi link speed", "$it Mbps") }
        d.connectedSeconds?.let { Fact("Connected for", duration(it)) }
    }
}
