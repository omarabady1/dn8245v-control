package dn8245v.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dn8245v.AppState
import dn8245v.Loaded
import dn8245v.router.*

private val DNS = linkedMapOf(
    "Automatic" to emptyList(), "Cloudflare" to listOf("1.1.1.1", "1.0.0.1"), "Google" to listOf("8.8.8.8", "8.8.4.4"),
    "Quad9 (blocks malware)" to listOf("9.9.9.9", "149.112.112.112"), "AdGuard (blocks ads)" to listOf("94.140.14.14", "94.140.15.15"),
)

@Composable
fun NetworkScreen(app: AppState) {
    // The open dialog keeps the values it started with, so a refresh behind it can't change the form.
    var dialog by remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
    val close = { dialog = null }
    val idle = app.working == null
    fun again(l: Loaded<*>): () -> Unit = { app.refresh(listOf(l)) }

    Page {
        item {
            Section("DNS", AppIcons.Dns, "Looks up every website for every device in your home.", { app.lan.value?.let { l -> EditButton(idle) { dialog = { DnsDialog(l, close) { want -> app.change("Changing DNS…", "DNS saved. Devices pick it up when they reconnect.", app.lan) { it.setLan(want) } } } } } }) {
                Show(app.lan, again(app.lan)) { l -> Fact("Server", DNS.entries.firstOrNull { it.value == l.dns }?.key ?: l.dns.joinToString(", ")) }
            }
        }
        item {
            Section("Blocked websites", AppIcons.Web, "One list, for the devices you choose on the Devices screen.", { if (app.sites.value != null) AddButton(idle) { dialog = { SiteDialog(app, close) } } }) {
                Show(app.sites, again(app.sites)) { s ->
                    if (s.sites.isEmpty()) Note("No websites are blocked.")
                    for (site in s.sites) Removable(site, null, idle) { app.change("Removing $site…", "$site is no longer blocked.", app.sites) { it.removeBlockedSite(site) } }
                    if (s.sites.isNotEmpty()) Fact("Devices it applies to", if ("FF:FF:FF:FF:FF:FF" in s.macs) "All" else "${s.macs.size}")
                }
            }
        }
        item {
            Section("Port forwarding", AppIcons.Swap, "Lets games and servers at home be reached from the internet.", {
                if (app.forwards.value != null) AddButton(idle) { dialog = { ForwardDialog(app, close) { f -> app.change("Adding the rule…", "Port rule saved.", app.forwards) { it.addForward(f) } } } }
            }) {
                Show(app.forwards, again(app.forwards)) { all ->
                    if (all.isEmpty()) Note("No ports are forwarded.")
                    for (f in all) Removable(f.name.ifEmpty { "Rule" } + if (f.enabled) "" else " (off)", "${f.protocol} ${range(f.externalStart, f.externalEnd)} to ${f.internalIp}, port ${range(f.internalPort, f.internalPort + f.externalEnd - f.externalStart)}", idle) {
                        app.change("Removing the rule…", "Rule removed.", app.forwards) { it.removeForward(f.id) }
                    }
                }
            }
        }
        item {
            Section("Addresses at home", AppIcons.Pin, action = { app.lan.value?.let { l -> EditButton(idle) { dialog = { LanDialog(l, close) { want -> app.change("Changing addresses…", "Addresses saved.", app.lan) { it.setLan(want) } } } } } }) {
                Show(app.lan, again(app.lan), lines = 3) { l ->
                    Fact("Router address", l.routerIp)
                    Fact("Automatic addresses", if (l.dhcp) "On" else "Off")
                    Fact("Range", "${l.rangeStart} to ${l.rangeEnd}")
                }
            }
        }
        item {
            Section("DMZ", AppIcons.Shield, "Sends every unexpected connection from the internet to one device. Only use it when port forwarding is not enough.", { app.dmz.value?.let { d -> EditButton(idle) { dialog = { DmzDialog(app, d, close) } } } }) {
                Show(app.dmz, again(app.dmz)) { Fact("Device", if (it.enabled) it.ip else "Off") }
            }
        }
        item {
            Section("Dynamic DNS", AppIcons.Link, "A fixed name for your home when your address changes.", {
                app.ddns.value?.let { d -> EditButton(idle) { dialog = { DdnsDialog(d, close) { want, password -> app.change("Changing dynamic DNS…", "Dynamic DNS saved.", app.ddns) { it.setDdns(want, password) } } } } }
            }) {
                Show(app.ddns, again(app.ddns)) { Fact("Name", if (it.enabled) it.host else "Off") }
            }
        }
    }
    dialog?.invoke()
}

@Composable
fun EditButton(enabled: Boolean, onClick: () -> Unit) = IconButton(onClick, enabled = enabled) { Icon(AppIcons.Edit, "Edit", Modifier.size(20.dp), if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline) }

@Composable
private fun AddButton(enabled: Boolean, onClick: () -> Unit) = IconButton(onClick, enabled = enabled) { Icon(AppIcons.Add, "Add", tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline) }

@Composable
private fun SiteDialog(app: AppState, onClose: () -> Unit) {
    var site by remember { mutableStateOf("") }
    FormSheet("Block a website", onClose, "Block", HuaweiRouter.normalSite(site)?.let { s -> { app.change("Blocking $s…", "$s is on the list.", app.sites) { it.addBlockedSite(s) } } }) {
        Field("Website", site, hint = "Like example.com") { site = it }
        Note("The router's filter can miss apps, and browsers that use their own secure DNS.")
    }
}

@Composable
private fun DmzDialog(app: AppState, d: Dmz, onClose: () -> Unit) {
    var on by remember { mutableStateOf(d.enabled) }
    var ip by remember { mutableStateOf(d.ip) }
    FormSheet("DMZ", onClose, save = if (!on || HuaweiRouter.ipNumber(ip) != null) ({ app.change("Changing the DMZ…", "DMZ setting saved.", app.dmz) { it.setDmz(Dmz(on, ip.trim())) } }) else null) {
        SwitchRow("Use a DMZ", on) { on = it }
        if (on) { DevicePicker(app, ip) { ip = it }; Note("This device will be open to the whole internet.") }
    }
}

private fun range(a: Int, b: Int) = if (a == b) "$a" else "$a–$b"

@Composable
private fun Removable(title: String, about: String?, enabled: Boolean, onRemove: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title); if (about != null) Note(about) }
        IconButton({ asking = true }, Modifier.offset(x = 12.dp), enabled = enabled) { Icon(AppIcons.Delete, "Remove $title", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (asking) ConfirmDialog("Remove $title?", "You can add it again later.", "Remove", { asking = false }, onRemove)
}

/** Type an address, or tap one of the devices that are online. */
@Composable
private fun DevicePicker(app: AppState, ip: String, onPick: (String) -> Unit) {
    Field("Device address", ip) { onPick(it) }
    val online = app.devices.value.orEmpty().filter { it.online && it.ip.isNotEmpty() }
    if (online.isNotEmpty()) Choices("Online now", online.map { it.ip }, ip, { a -> app.nameOf(online.first { it.ip == a }) }, onPick)
}

@Composable
private fun DnsDialog(l: LanSettings, onClose: () -> Unit, onSave: (LanSettings) -> Unit) {
    var choice by remember { mutableStateOf(DNS.entries.firstOrNull { it.value == l.dns }?.key ?: "Other") }
    var first by remember { mutableStateOf(l.dns.getOrElse(0) { "" }) }
    var second by remember { mutableStateOf(l.dns.getOrElse(1) { "" }) }
    val dns = DNS[choice] ?: listOf(first.trim(), second.trim()).filter { it.isNotEmpty() }
    val good = choice != "Other" || (dns.isNotEmpty() && dns.all { HuaweiRouter.ipNumber(it) != null })
    FormSheet("DNS", onClose, save = if (good && dns != l.dns) ({ onSave(l.copy(dns = dns)) }) else null) {
        Choices("Server", DNS.keys.toList() + "Other", choice, { it }) { choice = it }
        if (choice == "Other") { Field("First server", first, number = true) { first = it }; Field("Second server (optional)", second, number = true) { second = it } }
        else if (dns.isNotEmpty()) Note(dns.joinToString(" and "))
        else Note("Uses the servers your internet company chooses.")
    }
}

@Composable
private fun LanDialog(l: LanSettings, onClose: () -> Unit, onSave: (LanSettings) -> Unit) {
    var dhcp by remember { mutableStateOf(l.dhcp) }
    var from by remember { mutableStateOf(l.rangeStart) }
    var to by remember { mutableStateOf(l.rangeEnd) }
    val want = l.copy(dhcp = dhcp, rangeStart = from.trim(), rangeEnd = to.trim())
    FormSheet("Addresses at home", onClose, save = if (want != l && listOf(from, to).all { HuaweiRouter.ipNumber(it) != null }) ({ onSave(want) }) else null) {
        SwitchRow("Give devices an address automatically", dhcp) { dhcp = it }
        if (!dhcp) Note("With this off, new devices can't get online unless you set their address by hand.")
        Field("First address", from, number = true) { from = it }
        Field("Last address", to, number = true) { to = it }
    }
}

@Composable
private fun ForwardDialog(app: AppState, onClose: () -> Unit, onSave: (PortForward) -> Unit) {
    var name by remember { mutableStateOf("") }
    var protocol by remember { mutableStateOf("TCP/UDP") }
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    var inside by remember { mutableStateOf("") }
    var ip by remember { mutableStateOf("") }
    fun port(s: String) = s.trim().toIntOrNull()?.takeIf { it in 1..65535 }
    val a = port(from)
    val b = if (to.isBlank()) a else port(to)
    val c = if (inside.isBlank()) a else port(inside)
    val rule = if (a != null && b != null && c != null && b >= a && HuaweiRouter.ipNumber(ip) != null) PortForward("", name.trim(), true, protocol, a, b, ip.trim(), c) else null
    FormSheet("Forward a port", onClose, "Add", rule?.let { { onSave(it) } }) {
        Field("Name", name) { name = it }
        Choices("Type", HuaweiRouter.PROTOCOLS, protocol, { if (it == "TCP/UDP") "Both" else it }) { protocol = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Port", from, Modifier.weight(1f), number = true) { from = it }
            Field("Last port", to, Modifier.weight(1f), number = true, hint = "For a range") { to = it }
        }
        Field("Port on the device", inside, number = true, hint = "Leave empty for the same port") { inside = it }
        DevicePicker(app, ip) { ip = it }
    }
}

@Composable
private fun DdnsDialog(d: Ddns, onClose: () -> Unit, onSave: (Ddns, String) -> Unit) {
    var on by remember { mutableStateOf(d.enabled) }
    var provider by remember { mutableStateOf(d.provider.ifEmpty { "no-ip" }) }
    var host by remember { mutableStateOf(d.host) }
    var user by remember { mutableStateOf(d.username) }
    var password by remember { mutableStateOf("") }
    val complete = host.isNotBlank() && user.isNotBlank() && (provider == d.provider || password.isNotEmpty())
    FormSheet("Dynamic DNS", onClose, save = if (complete || (!on && d.host.isNotEmpty())) ({ onSave(Ddns(on, provider, host.trim(), user.trim()), password) }) else null) {
        SwitchRow("Use dynamic DNS", on) { on = it }
        Choices("Provider", (HuaweiRouter.DDNS_SERVERS.keys + provider).toList(), provider, { it }) { provider = it }
        Field("Your domain", host) { host = it }
        Field("Username at the provider", user) { user = it }
        Field("Password at the provider", password, secret = true, hint = if (provider == d.provider) "Leave empty to keep the saved one" else null) { password = it }
    }
}
