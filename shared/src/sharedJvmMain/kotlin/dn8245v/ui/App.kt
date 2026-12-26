package dn8245v.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dn8245v.AppState
import dn8245v.AppTheme
import dn8245v.Loaded
import dn8245v.Look
import dn8245v.router.Problem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Tab(val label: String, val icon: ImageVector) {
    Overview("Overview", AppIcons.Home), Devices("Devices", AppIcons.Devices), Wifi("Wi-Fi", AppIcons.Wifi),
    Network("Network", AppIcons.Network), More("More", AppIcons.Settings),
}

/** What each screen shows, in the order it is read. */
private fun AppState.shownOn(tab: Tab): List<Loaded<*>> = when (tab) {
    Tab.Overview -> listOf(line, info, devices)
    Tab.Devices -> listOf(devices)
    Tab.Wifi -> listOf(wifi, offHours)
    Tab.Network -> listOf(lan, sites, forwards, dmz, ddns)
    Tab.More -> listOf(toggles)
}

@Composable
fun AppState.isDark() = when (look) { Look.Automatic -> isSystemInDarkTheme(); Look.Light -> false; Look.Dark -> true }

@Composable
fun App(app: AppState, startTab: Tab = Tab.Overview) = AppTheme(app.isDark()) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (app.signedIn) Home(app, startTab) else SignIn(app)
    }
}

@Composable
private fun Home(app: AppState, startTab: Tab) {
    var tab by rememberSaveable { mutableStateOf(startTab) }
    val screens = rememberSaveableStateHolder()
    val messages = remember { SnackbarHostState() }
    val notice = app.notice
    LaunchedEffect(notice) {
        if (notice != null) {
            messages.showSnackbar(notice.text, withDismissAction = true, duration = if (notice.isError) SnackbarDuration.Long else SnackbarDuration.Short)
            app.notice = null
        }
    }
    // Leaving a screen takes its waiting reads out of the queue, so the next one goes first.
    LaunchedEffect(tab) { for (l in app.shownOn(tab)) launch { app.show(l) } }
    BoxWithConstraints {
        val wide = maxWidth >= 720.dp
        Scaffold(
            snackbarHost = { SnackbarHost(messages) },
            bottomBar = {
                if (!wide) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    for (t in Tab.entries) NavigationBarItem(t == tab, { tab = t }, { Icon(t.icon, null) }, label = { Text(t.label, maxLines = 1) })
                }
            },
            containerColor = MaterialTheme.colorScheme.background,
        ) { edges ->
            Row(Modifier.padding(edges).consumeWindowInsets(edges)) {
                if (wide) NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer, header = { Box(Modifier.padding(vertical = 12.dp)) { AppMark(44) } }) {
                    for (t in Tab.entries) NavigationRailItem(t == tab, { tab = t }, { Icon(t.icon, null) }, Modifier.padding(vertical = 4.dp), label = { Text(t.label) })
                }
                Column(Modifier.weight(1f)) {
                    TitleBar(app, tab)
                    app.offline?.let { Banner(it) }
                    screens.SaveableStateProvider(tab.name) {
                        when (tab) {
                            Tab.Overview -> OverviewScreen(app) { tab = Tab.Devices }
                            Tab.Devices -> DevicesScreen(app)
                            Tab.Wifi -> WifiScreen(app)
                            Tab.Network -> NetworkScreen(app)
                            Tab.More -> MoreScreen(app)
                        }
                    }
                }
            }
        }
    }
}

/** The screen's name, how fresh it is, and a way to ask again. */
@Composable
private fun TitleBar(app: AppState, tab: Tab) = Column {
    val shown = app.shownOn(tab)
    val busy = app.working != null || shown.any { it.loading }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Row(Modifier.widthIn(max = PAGE_WIDTH).fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tab.label, style = MaterialTheme.typography.headlineSmall)
                Text(app.working ?: freshness(shown), style = MaterialTheme.typography.bodySmall, color = if (app.working != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (busy) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp) }
            else IconButton({ app.refresh(shown) }) { Icon(AppIcons.Refresh, "Refresh", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun freshness(shown: List<Loaded<*>>): String {
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(5_000); value = System.currentTimeMillis() } }
    val oldest = shown.mapNotNull { it.readAt }.minOrNull()
    val minutes = oldest?.let { (now - it) / 60_000 } ?: 0
    return when {
        oldest == null -> if (shown.any { it.problem != null }) "Not loaded" else "Reading from the router…"
        shown.any { it.loading } -> "Updating…"
        minutes < 1 -> "Updated just now"
        else -> "Updated $minutes min ago"
    }
}

@Composable
private fun Banner(text: String, more: @Composable () -> Unit = {}) = Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
    Surface(Modifier.widthIn(max = PAGE_WIDTH).fillMaxWidth().padding(16.dp, 0.dp, 16.dp, 12.dp), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.errorContainer) {
        Row(Modifier.padding(14.dp, 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(AppIcons.Warning, null, Modifier.size(20.dp))
            Column { Text(text, style = MaterialTheme.typography.bodyMedium); more() }
        }
    }
}

@Composable
private fun AppMark(size: Int) = Badge(AppIcons.Router, MaterialTheme.colorScheme.onPrimary, MaterialTheme.colorScheme.primary, size.dp)

@Composable
private fun SignIn(app: AppState) {
    var password by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { if (app.signsInByItself) app.signIn(null) }
    // With a saved password there is nothing to fill in, so the form only shows when that fails.
    if (app.signsInByItself) return Column(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        AppMark(72)
        Text("Signing in to the router…", style = MaterialTheme.typography.titleMedium)
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
    }
    val ready = !app.signingIn && (password.isNotEmpty() || app.hasSavedPassword)
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            AppMark(72)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Router Control", style = MaterialTheme.typography.headlineMedium)
                Text("Use the username and password from the router's own page. They stay on this device.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            app.signInProblem?.let { p -> Banner(p.message) { if (p.problem == Problem.IdentityChanged) TextButton(app::trustNewRouter) { Text("I reset or replaced it") } } }
            Panel {
                Field("Username", app.username, enabled = !app.signingIn) { app.username = it }
                Field("Password", password, secret = true, enabled = !app.signingIn, hint = if (app.hasSavedPassword) "Leave empty to use the saved password" else null) { password = it }
                Field("Router address", app.host, enabled = !app.signingIn) { app.host = it }
                SwitchRow("Remember the password", app.remember, !app.signingIn) { app.remember = it }
                Button({ app.signIn(password.ifEmpty { null }) }, Modifier.fillMaxWidth().height(52.dp), enabled = ready) {
                    if (app.signingIn) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)) }
                    Text(if (app.signingIn) "Signing in…" else "Sign in")
                }
            }
        }
    }
}
