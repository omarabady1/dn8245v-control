package dn8245v.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dn8245v.AppState
import dn8245v.AppTheme
import dn8245v.router.Problem

enum class Tab(val label: String, val icon: ImageVector) {
    Overview("Overview", Icons.Default.Home), Devices("Devices", AppIcons.Devices), Wifi("Wi-Fi", AppIcons.Wifi),
    Network("Network", AppIcons.Network), More("More", Icons.Default.Settings),
}

@Composable
fun App(app: AppState, startTab: Tab = Tab.Overview) = AppTheme {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (app.signedIn) Home(app, startTab) else SignIn(app)
    }
}

@Composable
private fun Home(app: AppState, startTab: Tab) {
    var tab by remember { mutableStateOf(startTab) }
    val messages = remember { SnackbarHostState() }
    val notice = app.notice
    LaunchedEffect(notice) {
        if (notice != null) {
            messages.showSnackbar(notice.text, withDismissAction = true, duration = if (notice.isError) SnackbarDuration.Long else SnackbarDuration.Short)
            app.notice = null
        }
    }
    BoxWithConstraints {
        val wide = maxWidth >= 720.dp
        Scaffold(
            snackbarHost = { SnackbarHost(messages) },
            bottomBar = {
                if (!wide) NavigationBar { for (t in Tab.entries) NavigationBarItem(t == tab, { tab = t }, { Icon(t.icon, null) }, label = { Text(t.label) }) }
            },
            containerColor = MaterialTheme.colorScheme.background,
        ) { edges ->
            Row(Modifier.padding(edges)) {
                if (wide) NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Spacer(Modifier.height(12.dp))
                    for (t in Tab.entries) NavigationRailItem(t == tab, { tab = t }, { Icon(t.icon, null) }, Modifier.padding(vertical = 4.dp), label = { Text(t.label) })
                }
                Column(Modifier.weight(1f)) {
                    app.working?.let {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Note(it, Modifier.padding(16.dp, 8.dp))
                    }
                    app.offline?.let {
                        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.errorContainer) { Text(it, Modifier.padding(16.dp, 10.dp), style = MaterialTheme.typography.bodyMedium) }
                    }
                    when (tab) {
                        Tab.Overview -> OverviewScreen(app)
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

@Composable
private fun SignIn(app: AppState) {
    var password by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { if (app.hasSavedPassword && app.signInProblem == null) app.signIn(null) }
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 400.dp).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Router Control", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Note("Sign in with the same username and password you use on the router's page. They stay on this device.")
            app.signInProblem?.let { p ->
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer) {
                    Column(Modifier.padding(16.dp)) {
                        Text(p.message)
                        if (p.problem == Problem.IdentityChanged) TextButton(app::trustNewRouter) { Text("I reset or replaced it") }
                    }
                }
            }
            Field("Router address", app.host, enabled = !app.signingIn) { app.host = it }
            Field("Username", app.username, enabled = !app.signingIn) { app.username = it }
            Field("Password", password, secret = true, enabled = !app.signingIn, hint = if (app.hasSavedPassword) "Leave empty to use the saved password" else null) { password = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(app.remember, { app.remember = it })
                Text("Remember the password")
            }
            Button({ app.signIn(password.ifEmpty { null }) }, Modifier.fillMaxWidth().height(48.dp), enabled = !app.signingIn && (password.isNotEmpty() || app.hasSavedPassword)) {
                Text(if (app.signingIn) "Signing in…" else "Sign in")
            }
        }
    }
}
