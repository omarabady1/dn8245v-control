package dn8245v.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dn8245v.AppState
import dn8245v.ui.App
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
        setContent { App(app) }
    }

    override fun onDestroy() {
        platform.close()
        scope.cancel()
        super.onDestroy()
    }
}
