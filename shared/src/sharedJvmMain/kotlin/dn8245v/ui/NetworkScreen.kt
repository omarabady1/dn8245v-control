package dn8245v.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dn8245v.AppState
import dn8245v.router.*

private val DNS = linkedMapOf(
    "Automatic" to emptyList(), "Cloudflare" to listOf("1.1.1.1", "1.0.0.1"), "Google" to listOf("8.8.8.8", "8.8.4.4"),
    "Quad9 (blocks malware)" to listOf("9.9.9.9", "149.112.112.112"), "AdGuard (blocks ads)" to listOf("94.140.14.14", "94.140.15.15"),
)

@Composable
fun NetworkScreen(app: AppState) {
    val lan = rememberLoaded(app) { it.lan() }
    val sites = rememberLoaded(app) { it.siteBlocking() }
    val forwards = rememberLoaded(app) { it.forwards() }
    val dmz = rememberLoaded(app) { it.dmz() }
    val ddns = rememberLoaded(app) { it.ddns() }
    var dialog by remember { mutableStateOf("") }
    val close = { dialog = "" }
    val idle = app.working == null

    @Composable fun edit(id: String, ready: Boolean, label: String = "Edit") { if (ready) TextButton({ dialog = id }, enabled = idle) { Text(label) } }

    Page {
        item {
            Section("DNS", "Looks up every website for every device in your home.", { edit("dns", lan.value != null) }) {
                Show(lan) { l -> Fact("Server", DNS.entries.firstOrNull { it.value == l.dns }?.key ?: l.dns.joinToString(", ")) }
            }
        }
        item {
            Section("Blocked websites", "One list, for the devices you choose on the Devices screen.", { edit("site", sites.value != null, "Add") }) {
                Show(sites) { s ->
                    if (s.sites.isEmpty()) Note("No websites are blocked.")
                    for (site in s.sites) Removable(site, null, idle) { app.change("Removing $site…", "$site is no longer blocked.", sites::reload) { it.removeBlockedSite(site) } }
                    if (s.sites.isNotEmpty()) Fact("Devices it applies to", if ("FF:FF:FF:FF:FF:FF" in s.macs) "All" else "${s.macs.size}")
                }
            }
        }
        item {
            Section("Port forwarding", "Lets games and servers at home be reached from the internet.", { edit("forward", forwards.value != null, "Add") }) {
                Show(forwards) { all ->
                    if (all.isEmpty()) Note("No ports are forwarded.")
                    for (f in all) Removable(f.name.ifEmpty { "Rule" } + if (f.enabled) "" else " (off)", "${f.protocol} ${range(f.externalStart, f.externalEnd)} to ${f.internalIp}, port ${range(f.internalPort, f.internalPort + f.externalEnd - f.externalStart)}", idle) {
                        app.change("Removing the rule…", "Rule removed.", forwards::reload) { it.removeForward(f.id) }
                    }
                }
            }
        }
        item {
            Section("Addresses at home", action = { edit("lan", lan.value != null) }) {
                Show(lan) { l ->
                    Fact("Router address", l.routerIp)
                    Fact("Give devices an address automatically", if (l.dhcp) "On" else "Off")
                    Fact("Addresses it gives out", "${l.rangeStart} to ${l.rangeEnd}")
                }
            }
        }
        item {
            Section("DMZ", "Sends every unexpected connection from the internet to one device. Only use it when port forwarding is not enough.", { edit("dmz", dmz.value != null) }) {
                Show(dmz) { Fact("Device", if (it.enabled) it.ip else "Off") }
            }
        }
        item {
            Section("Dynamic DNS", "A fixed name for your home when your address changes.", { edit("ddns", ddns.value != null) }) {
                Show(ddns) { Fact("Name", if (it.enabled) it.host else "Off") }
            }
        }
    }

    when (dialog) {
        "dns" -> lan.value?.let { l -> DnsDialog(l, close) { want -> app.change("Changing DNS…", "DNS saved. Devices pick it up when they reconnect.", lan::reload) { it.setLan(want) } } }
        "lan" -> lan.value?.let { l -> LanDialog(l, close) { want -> app.change("Changing addresses…", "Addresses saved.", lan::reload) { it.setLan(want) } } }
        "site" -> {
            var site by remember { mutableStateOf("") }
            FormDialog("Block a website", close, "Block", HuaweiRouter.normalSite(site)?.let { s -> { app.change("Blocking $s…", "$s is on the list.", sites::reload) { it.addBlockedSite(s) } } }) {
                Field("Website", site, hint = "Like example.com") { site = it }
                Note("The router's filter can miss apps, and browsers that use their own secure DNS.")
            }
        }
        "forward" -> ForwardDialog(app, close) { f -> app.change("Adding the rule…", "Port rule saved.", forwards::reload) { it.addForward(f) } }
        "dmz" -> dmz.value?.let { d ->
            var on by remember { mutableStateOf(d.enabled) }
            var ip by remember { mutableStateOf(d.ip) }
            FormDialog("DMZ", close, save = if (!on || HuaweiRouter.ipNumber(ip) != null) ({ app.change("Changing the DMZ…", "DMZ setting saved.", dmz::reload) { it.setDmz(Dmz(on, ip.trim())) } }) else null) {
                SwitchRow("Use a DMZ", on) { on = it }
                if (on) { DevicePicker(app, ip) { ip = it }; Note("This device will be open to the whole internet.") }
            }
        }
        "ddns" -> ddns.value?.let { d -> DdnsDialog(d, close) { want, password -> app.change("Changing dynamic DNS…", "Dynamic DNS saved.", ddns::reload) { it.setDdns(want, password) } } }
    }
}

private fun range(a: Int, b: Int) = if (a == b) "$a" else "$a–$b"

@Composable
private fun Removable(title: String, about: String?, enabled: Boolean, onRemove: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title); if (about != null) Note(about) }
        IconButton({ asking = true }, enabled = enabled) { Icon(Icons.Default.Delete, "Remove $title") }
    }
    if (asking) ConfirmDialog("Remove $title?", "You can add it again later.", "Remove", { asking = false }, onRemove)
}

/** Type an address, or tap one of the devices that are online. */
@Composable
private fun DevicePicker(app: AppState, ip: String, onPick: (String) -> Unit) {
    Field("Device address", ip) { onPick(it) }
    val online = app.devices.orEmpty().filter { it.online && it.ip.isNotEmpty() }
    if (online.isNotEmpty()) Choices("Online now", online.map { it.ip }, ip, { a -> app.nameOf(online.first { it.ip == a }) }, onPick)
}

@Composable
private fun DnsDialog(l: LanSettings, onClose: () -> Unit, onSave: (LanSettings) -> Unit) {
    var choice by remember { mutableStateOf(DNS.entries.firstOrNull { it.value == l.dns }?.key ?: "Other") }
    var first by remember { mutableStateOf(l.dns.getOrElse(0) { "" }) }
    var second by remember { mutableStateOf(l.dns.getOrElse(1) { "" }) }
    val dns = DNS[choice] ?: listOf(first.trim(), second.trim()).filter { it.isNotEmpty() }
    val good = choice != "Other" || (dns.isNotEmpty() && dns.all { HuaweiRouter.ipNumber(it) != null })
    FormDialog("DNS", onClose, save = if (good && dns != l.dns) ({ onSave(l.copy(dns = dns)) }) else null) {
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
    FormDialog("Addresses at home", onClose, save = if (want != l && listOf(from, to).all { HuaweiRouter.ipNumber(it) != null }) ({ onSave(want) }) else null) {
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
    FormDialog("Forward a port", onClose, "Add", rule?.let { { onSave(it) } }) {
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
    FormDialog("Dynamic DNS", onClose, save = if (complete || (!on && d.host.isNotEmpty())) ({ onSave(Ddns(on, provider, host.trim(), user.trim()), password) }) else null) {
        SwitchRow("Use dynamic DNS", on) { on = it }
        Choices("Provider", (HuaweiRouter.DDNS_SERVERS.keys + provider).toList(), provider, { it }) { provider = it }
        Field("Your domain", host) { host = it }
        Field("Username at the provider", user) { user = it }
        Field("Password at the provider", password, secret = true, hint = if (provider == d.provider) "Leave empty to keep the saved one" else null) { password = it }
    }
}
