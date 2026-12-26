package dn8245v.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dn8245v.AppState
import dn8245v.Look
import dn8245v.router.Toggle

private val NAMES = mapOf(
    "upnp" to ("UPnP" to "Lets apps and consoles open ports by themselves. Handy for games, safer off."),
    "led" to ("Lights on the router" to null),
    "dos_syn" to ("SYN flood" to null), "dos_ping" to ("Ping flood" to null), "dos_icmp_redirect" to ("ICMP redirect" to null),
    "dos_land" to ("LAND" to null), "dos_smurf" to ("Smurf" to null), "dos_winnuke" to ("WinNuke" to null),
    "alg_ftp" to ("FTP" to null), "alg_tftp" to ("TFTP" to null), "alg_h323" to ("H.323 video calls" to null), "alg_sip" to ("SIP internet calls" to null),
    "alg_rtsp" to ("RTSP streaming" to null), "alg_pptp" to ("PPTP VPN" to null), "alg_l2tp" to ("L2TP VPN" to null), "alg_ipsec" to ("IPsec VPN" to null),
)

@Composable
fun MoreScreen(app: AppState) {
    var restarting by remember { mutableStateOf(false) }
    val idle = app.working == null
    val toggles = app.toggles.value

    @Composable fun switches(all: List<Toggle>) {
        for (t in all) {
            val (title, about) = NAMES[t.id] ?: (t.id to null)
            SwitchRow(title, t.value == "1", idle, about) { on -> app.change("Changing $title…", "$title is ${if (on) "on" else "off"}.", app.toggles) { it.setToggle(t.id, if (on) "1" else "0") } }
        }
    }

    Page {
        item {
            Section("Router", AppIcons.Router) {
                Show(app.toggles, { app.refresh(listOf(app.toggles)) }, lines = 3) { all ->
                    switches(all.filter { it.id == "led" || it.id == "upnp" })
                    all.firstOrNull { it.id == "firewall" }?.let { f ->
                        Choices("Firewall", f.options, f.value, { it.replaceFirstChar(Char::uppercase) }) { v ->
                            if (v != f.value && idle) app.change("Changing the firewall…", "The firewall is set to $v.", app.toggles) { it.setToggle("firewall", v) }
                        }
                    }
                }
                OutlinedButton({ restarting = true }, Modifier.fillMaxWidth(), enabled = idle, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Icon(AppIcons.Restart, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Restart the router")
                }
            }
        }
        item {
            Section("Appearance", AppIcons.Contrast) {
                Choices("Colors", Look.entries, app.look, { it.label }, app::choose)
                if (app.look == Look.Automatic) Note("Follows this device's light or dark setting.")
            }
        }
        item {
            Section("All settings", AppIcons.Settings, "The router's own pages, already signed in, for anything this app doesn't cover.") {
                FilledTonalButton(app::openRouterPages, Modifier.fillMaxWidth()) { Icon(AppIcons.Open, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Open the router's pages") }
            }
        }
        toggles?.filter { it.id.startsWith("dos_") }?.takeIf { it.isNotEmpty() }?.let { item { Section("Attack protection", AppIcons.Shield, "Drops these known attacks from the internet.") { Column { switches(it) } } } }
        toggles?.filter { it.id.startsWith("alg_") }?.takeIf { it.isNotEmpty() }?.let { item { Section("Helpers for older apps", AppIcons.Puzzle, "Turn one off only if that kind of app has trouble.") { Column { switches(it) } } } }
        item {
            Section("Account", AppIcons.Account, "Signed in as ${app.username} at ${app.host}.") {
                OutlinedButton(app::signOut, Modifier.fillMaxWidth()) { Text("Sign out") }
                if (app.hasSavedPassword) TextButton(app::forgetPassword, Modifier.fillMaxWidth()) { Text("Forget the saved password") }
            }
        }
    }
    if (restarting) ConfirmDialog("Restart the router?", "Everyone goes offline for about three minutes.", "Restart", { restarting = false }) {
        app.change("Restarting the router…", "The router is restarting. The app reconnects by itself.", null) { it.restart() }
    }
}
