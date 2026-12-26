package dn8245v

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dn8245v.ui.App

fun main() = application {
    val scope = rememberCoroutineScope()
    val app = remember { AppState(DesktopPlatform(), scope) }
    Window(::exitApplication, rememberWindowState(size = DpSize(980.dp, 760.dp)), title = "Router Control", icon = painterResource("icon.png")) { App(app) }
}
