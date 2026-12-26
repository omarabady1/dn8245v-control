package dn8245v.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import dn8245v.AppState
import dn8245v.ui.App
import dn8245v.ui.isDark
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel

class MainActivity : ComponentActivity() {
    private val scope = MainScope()
    private lateinit var platform: AndroidPlatform

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        platform = AndroidPlatform(applicationContext)
        val app = AppState(platform, scope)
        setContent {
            // The clock and battery icons have to match the app's colors, not the phone's setting.
            val dark = app.isDark()
            LaunchedEffect(dark) { SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }.let { enableEdgeToEdge(it, it) } }
            App(app)
        }
    }

    override fun onDestroy() {
        platform.close()
        scope.cancel()
        super.onDestroy()
    }
}
