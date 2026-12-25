package io.github.ra1nify.realos.launcher

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ra1nify.realos.service.XposedServiceManager
import io.github.ra1nify.realos.ui.screens.LauncherCategoryRenameDialogOverlay
import io.github.ra1nify.realos.ui.theme.RealOSTheme
import java.util.function.Consumer

/**
 * Translucent, IME-stationary overlay host for renaming launcher category groups. Declared
 * with `Theme.RealOS.TransparentOverlay`, which keeps the launcher visible behind it.
 */
class LauncherCategoryRenameActivity : ComponentActivity() {

    private var crossWindowBlurEnabled by mutableStateOf(false)
    private val blurEnabledListener = Consumer<Boolean> { enabled ->
        applyWindowBlur(enabled)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val groupId = intent.getStringExtra(LauncherCategoryContract.EXTRA_GROUP_ID)
        if (groupId.isNullOrBlank()) {
            finish()
            return
        }
        XposedServiceManager.initialize(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0f)
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        )
        applyWindowBlur(windowManager.isCrossWindowBlurEnabled)
        windowManager.addCrossWindowBlurEnabledListener(blurEnabledListener)
        val currentName = intent.getStringExtra(LauncherCategoryContract.EXTRA_GROUP_NAME).orEmpty()
        val stockName = intent.getStringExtra(LauncherCategoryContract.EXTRA_STOCK_NAME).orEmpty()
        setContent {
            RealOSTheme {
                LauncherCategoryRenameDialogOverlay(
                    groupId = groupId,
                    initialName = currentName,
                    stockName = stockName,
                    blurBackgroundActive = crossWindowBlurEnabled,
                    onDismiss = { finish() },
                )
            }
        }
    }

    override fun onDestroy() {
        val _ = runCatching { windowManager.removeCrossWindowBlurEnabledListener(blurEnabledListener) }
        super.onDestroy()
    }

    private fun applyWindowBlur(enabled: Boolean) {
        crossWindowBlurEnabled = enabled
        val radiusPx = if (enabled) (resources.displayMetrics.density * BLUR_BEHIND_DP).toInt() else 0
        if (enabled && radiusPx > 0) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        }
        window.attributes = window.attributes.apply {
            blurBehindRadius = radiusPx
        }
    }

    private companion object {
        const val BLUR_BEHIND_DP = 28f
    }
}
