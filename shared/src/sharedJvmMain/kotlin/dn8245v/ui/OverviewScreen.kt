package dn8245v.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dn8245v.AppState
import dn8245v.router.LineStats

@Composable
fun OverviewScreen(app: AppState) = Page {
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SpeedTile("Download now", app.speed?.downMbps, app.speedHistory.map { it.downMbps }, Modifier.weight(1f))
            SpeedTile("Upload now", app.speed?.upMbps, app.speedHistory.map { it.upMbps }, Modifier.weight(1f))
        }
    }
    item {
        Section("Internet line", app.line?.let { if (it.up) quality(it) else "The line is down." }) {
            val l = app.line
            if (l == null) Waiting(app) else {
                Fact("Line speed", "${mbps(l.downKbps)} down, ${mbps(l.upKbps)} up")
                if (l.maxDownKbps != null) Fact("Most the line can carry", "${mbps(l.maxDownKbps)} down, ${mbps(l.maxUpKbps)} up")
                if (l.snrDownDb != null) Fact("Noise margin", "${l.snrDownDb} dB down, ${l.snrUpDb ?: "?"} dB up")
                if (l.attenuationDownDb != null) Fact("Signal lost on the way", "${l.attenuationDownDb} dB down, ${l.attenuationUpDb ?: "?"} dB up")
            }
        }
    }
    item {
        Section("Router") {
            val i = app.info
            if (i == null) Waiting(app) else {
                Fact("Model", i.model)
                Fact("Devices online", "${app.devices?.count { it.online } ?: "…"}")
                i.uptimeSeconds?.let { Fact("Running for", duration(it)) }
                i.cpuPercent?.let { Fact("Processor", "$it%") }
                i.memoryPercent?.let { Fact("Memory", "$it%") }
                Fact("Firmware", i.firmware)
            }
        }
    }
}

@Composable
private fun Waiting(app: AppState) = if (app.offline == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp)) else Note("Waiting for the router.")

@Composable
private fun SpeedTile(title: String, mbps: Double?, history: List<Double>, modifier: Modifier) =
    Surface(modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(16.dp)) {
            Note(title)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(mbps?.let(::oneDecimal) ?: "–", Modifier.alignByBaseline(), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
                Text(" Mbps", Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Sparkline(history, Color(0xFF338CED), Modifier.fillMaxWidth().height(48.dp).padding(top = 8.dp))
        }
    }

private fun quality(l: LineStats): String {
    val margin = listOfNotNull(l.snrDownDb, l.snrUpDb).minOrNull() ?: return "The line is up."
    return when {
        margin >= 9 -> "The line is up and stable."
        margin >= 6 -> "The line is up. Its noise margin is a little low."
        else -> "The line is up, but its noise margin is low, so it may drop."
    }
}

fun oneDecimal(x: Double) = String.format(java.util.Locale.US, if (x >= 100) "%.0f" else "%.1f", x)
fun mbps(kbps: Int?) = kbps?.let { oneDecimal(it / 1000.0) + " Mbps" } ?: "?"
fun duration(seconds: Long): String {
    val d = seconds / 86400; val h = seconds % 86400 / 3600; val m = seconds % 3600 / 60
    return when { d > 0 -> "$d d $h h"; h > 0 -> "$h h $m min"; else -> "$m min" }
}
