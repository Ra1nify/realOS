package io.github.ra1nify.realos.launcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.ra1nify.realos.service.XposedServiceManager
import io.github.ra1nify.realos.ui.screens.LauncherWidgetPage
import io.github.ra1nify.realos.ui.theme.RealOSTheme

/** Widget selection page for combination mode. */
class LauncherWidgetPageActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        XposedServiceManager.initialize(this)
        setContent {
            RealOSTheme {
                LauncherWidgetPage(onBack = { finish() })
            }
        }
    }
}
