package dn8245v.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dn8245v.AppState
import dn8245v.LocalExtraColors
import dn8245v.router.LineStats
import dn8245v.router.Link

@Composable
fun OverviewScreen(app: AppState, openDevices: () -> Unit) = Page {
    item(span = StaggeredGridItemSpan.FullLine) { Hero(app) }
    item {
        Panel(onClick = openDevices) {
            val online = app.devices.value?.filter { it.online }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Badge(AppIcons.Devices)
                Column(Modifier.weight(1f)) {
                    Text(if (online == null) "Devices" else if (online.size == 1) "1 device online" else "${online.size} devices online", style = MaterialTheme.typography.titleMedium)
                    if (!online.isNullOrEmpty()) Note(Link.entries.mapNotNull { l -> online.count { it.link == l }.takeIf { it > 0 }?.let { n -> "$n ${where(l)}" } }.joinToString(", "))
                }
                Icon(AppIcons.Next, "Open Devices", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            app.devices.problem?.let { Problem(it) { app.refresh(listOf(app.devices)) } }
        }
    }
    item {
        Section("Internet line", AppIcons.Speed) {
            Show(app.line, { app.refresh(listOf(app.line)) }, lines = 4) { l ->
                Rate("Download", l.downKbps, l.maxDownKbps)
                Rate("Upload", l.upKbps, l.maxUpKbps)
                if (l.maxDownKbps != null) Note("Each bar shows the line's speed out of the most it can carry.")
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (l.snrDownDb != null) Fact("Noise margin", "${l.snrDownDb} dB down, ${l.snrUpDb ?: "?"} dB up")
                if (l.attenuationDownDb != null) Fact("Signal loss", "${l.attenuationDownDb} dB down, ${l.attenuationUpDb ?: "?"} dB up")
            }
        }
    }
    item {
        Section("Router", AppIcons.Router) {
            Show(app.info, { app.refresh(listOf(app.info)) }, lines = 4) { i ->
                i.cpuPercent?.let { Meter("Processor", "$it%", it / 100f) }
                i.memoryPercent?.let { Meter("Memory", "$it%", it / 100f) }
                i.uptimeSeconds?.let { Fact("Running for", duration(it)) }
                Fact("Model", i.model)
                Fact("Firmware", i.firmware)
            }
        }
    }
}

private fun where(l: Link) = when (l) { Link.Wifi24, Link.Wifi5 -> "on ${l.label}"; Link.Cable -> "on cable"; Link.Unknown -> "other" }

@Composable
private fun Rate(label: String, kbps: Int?, max: Int?) =
    if (max != null && max > 0) Meter(label, "${mbps(kbps)} of ${mbps(max)}", (kbps ?: 0).toFloat() / max) else Fact(label, mbps(kbps))

/** The one thing people open the app for: is it working, and how fast right now. */
@Composable
private fun Hero(app: AppState) = Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.extraLarge, LocalExtraColors.current.hero, Color.White) {
    val line = app.line.value
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val (icon, text) = when {
                app.offline != null -> AppIcons.Warning to "No answer from the router"
                line == null -> AppIcons.Clock to "Checking the line…"
                !line.up -> AppIcons.Warning to "The internet line is down"
                else -> quality(line)
            }
            Icon(icon, null, Modifier.size(22.dp))
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            LiveSpeed("Download", AppIcons.Down, app.speed?.downMbps, app.speedHistory.map { it.downMbps }, Modifier.weight(1f))
            LiveSpeed("Upload", AppIcons.Up, app.speed?.upMbps, app.speedHistory.map { it.upMbps }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun LiveSpeed(title: String, icon: ImageVector, mbps: Double?, history: List<Double>, modifier: Modifier) = Column(modifier) {
    val soft = Color.White.copy(alpha = 0.8f)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, null, Modifier.size(16.dp), soft)
        Text(title, style = MaterialTheme.typography.bodyMedium, color = soft)
    }
    Row {
        Text(mbps?.let(::oneDecimal) ?: "–", Modifier.alignByBaseline(), style = MaterialTheme.typography.displaySmall)
        Text(" Mbps", Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium, color = soft)
    }
    Sparkline(history, LocalExtraColors.current.heroLine, Modifier.fillMaxWidth().padding(top = 8.dp).height(56.dp))
    Text(if (history.isEmpty()) " " else "Peak ${oneDecimal(history.max())} in 3 min", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = soft)
}

private fun quality(l: LineStats): Pair<ImageVector, String> {
    val margin = listOfNotNull(l.snrDownDb, l.snrUpDb).minOrNull()
    return when {
        margin == null -> AppIcons.Check to "The line is up"
        margin >= 9 -> AppIcons.Check to "The line is up and stable"
        margin >= 6 -> AppIcons.Check to "The line is up, with a slightly low noise margin"
        else -> AppIcons.Warning to "The line is up, but noisy, so it may drop"
    }
}

fun oneDecimal(x: Double) = String.format(java.util.Locale.US, if (x >= 100) "%.0f" else "%.1f", x)
fun mbps(kbps: Int?) = kbps?.let { oneDecimal(it / 1000.0) + " Mbps" } ?: "?"
fun duration(seconds: Long): String {
    val d = seconds / 86400; val h = seconds % 86400 / 3600; val m = seconds % 3600 / 60
    return when { d > 0 -> "$d d $h h"; h > 0 -> "$h h $m min"; else -> "$m min" }
}
