package dn8245v.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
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
    var show by remember { mutableStateOf(Show.Online) }
    var search by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    val own = remember(app.devices) { ownAddresses() }
    val all = app.devices
    val shown = all.orEmpty().filter {
        (show == Show.All || show == Show.Online && it.online || show == Show.Blocked && it.blocked) &&
            (search.isBlank() || listOf(app.nameOf(it), it.ip, it.mac).any { s -> s.contains(search.trim(), true) })
    }.sortedWith(compareBy({ !it.online }, { app.nameOf(it).lowercase() }))
    Page {
        item { Field("Search by name or address", search) { search = it } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (s in Show.entries) FilterChip(s == show, { show = s }, {
                    Text(s.label + if (all == null) "" else " (${when (s) { Show.Online -> all.count { it.online }; Show.All -> all.size; Show.Blocked -> all.count { it.blocked } }})")
                })
            }
        }
        if (all == null) item { if (app.offline == null) LinearProgressIndicator(Modifier.fillMaxWidth()) }
        else if (shown.isEmpty()) item { Note(if (search.isNotBlank()) "No device matches your search." else if (show == Show.Blocked) "No device is blocked." else "No devices to show.") }
        items(shown, key = { it.mac }) { d -> DeviceRow(app, d, d.ip in own) { open = d.mac } }
    }
    all?.firstOrNull { it.mac == open }?.let { DeviceDialog(app, it, it.ip.isNotEmpty() && it.ip in own) { open = null } }
}

@Composable
private fun DeviceRow(app: AppState, d: Device, own: Boolean, onOpen: () -> Unit) =
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.clickable(onClick = onOpen).padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(app.nameOf(d) + if (own) " (this device)" else "", fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Note(listOfNotNull(d.ip.ifEmpty { null }, d.link.takeIf { it != Link.Unknown }?.label, d.signalDbm?.let(::signal), limitText(d)).joinToString(" · ").ifEmpty { d.mac })
            }
            when {
                d.blocked -> Text("Blocked", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                !d.online -> Text("Offline", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            }
        }
    }

private fun signal(dbm: Int) = when { dbm >= -60 -> "Strong signal"; dbm >= -72 -> "Fair signal"; else -> "Weak signal" }
private fun limitText(d: Device): String? {
    val parts = listOfNotNull(d.downLimitMbps?.let { "${short(it)} down" }, d.upLimitMbps?.let { "${short(it)} up" })
    return if (parts.isEmpty()) null else "Limited to ${parts.joinToString(", ")} Mbps"
}
private fun short(x: Double) = if (x % 1 == 0.0) x.toInt().toString() else x.toString()

@Composable
private fun DeviceDialog(app: AppState, d: Device, own: Boolean, onClose: () -> Unit) {
    var name by remember { mutableStateOf(app.nameOf(d)) }
    var down by remember { mutableStateOf(d.downLimitMbps?.let(::short).orEmpty()) }
    var up by remember { mutableStateOf(d.upLimitMbps?.let(::short).orEmpty()) }
    val sites = rememberLoaded(app) { it.siteBlocking() }
    val idle = app.working == null
    fun parse(s: String): Double? = if (s.isBlank()) 0.0 else s.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.1..1000.0 }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(app.nameOf(d)) },
        text = {
            Column(Modifier.verticalScrollable(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                app.working?.let { LinearProgressIndicator(Modifier.fillMaxWidth()); Note(it) }
                app.notice?.let { Text(it.text, color = if (it.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) }
                Column {
                    if (d.ip.isNotEmpty()) Fact("Address", d.ip)
                    Fact("Hardware address", d.mac)
                    if (d.link != Link.Unknown) Fact("Connected by", d.link.label)
                    d.signalDbm?.let { Fact("Signal", "${signal(it)} ($it dBm)") }
                    d.linkMbps?.let { Fact("Wi-Fi link speed", "$it Mbps") }
                    d.connectedSeconds?.let { Fact("Connected for", duration(it)) }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Name in this app", name, Modifier.weight(1f)) { name = it }
                    TextButton({ app.rename(d, if (name == d.hostname) "" else name) }, enabled = name != app.nameOf(d)) { Text("Rename") }
                }
                HorizontalDivider()
                SwitchRow("Block from the network", d.blocked, idle && (!own || d.blocked), if (own) "You are using this device now, so it can't block itself." else null) { on ->
                    app.change(if (on) "Blocking ${app.nameOf(d)}…" else "Unblocking ${app.nameOf(d)}…", if (on) "${app.nameOf(d)} is blocked." else "${app.nameOf(d)} can connect again.") { it.setBlocked(d.mac, on, d.hostname) }
                }
                HorizontalDivider()
                Text("Speed limit", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Download, Mbps", down, Modifier.weight(1f), number = true) { down = it }
                    Field("Upload, Mbps", up, Modifier.weight(1f), number = true) { up = it }
                }
                val (a, b) = parse(down) to parse(up)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Note(if (a == null || b == null) "Enter speeds from 0.1 to 1000." else "Leave a box empty for no limit.", Modifier.weight(1f))
                    Button({ app.change("Setting the speed limit…", "Speed limit saved.") { it.setSpeedLimit(d.mac, a, b) } },
                        enabled = idle && a != null && b != null && (a != (d.downLimitMbps ?: 0.0) || b != (d.upLimitMbps ?: 0.0))) { Text("Apply") }
                }
                HorizontalDivider()
                Show(sites) { s ->
                    SwitchRow("Apply the blocked websites list", d.mac in s.macs, idle, "The list has ${s.sites.size} ${if (s.sites.size == 1) "site" else "sites"}. Edit it under Network.") { on ->
                        app.change("Changing the website filter…", if (on) "The website list applies to this device." else "The website list no longer applies to this device.", sites::reload) { it.setSitesBlockedFor(d.mac, on, d.hostname) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text("Close") } },
    )
}
