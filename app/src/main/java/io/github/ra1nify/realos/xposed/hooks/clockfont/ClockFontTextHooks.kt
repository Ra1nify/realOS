package io.github.ra1nify.realos.xposed.hooks.clockfont

import android.view.View
import android.widget.TextView
import io.github.libxposed.api.XposedModule

/** Text clock hooks. */
internal object ClockFontTextHooks {

    private const val TEXT_PANEL_PREVIEW_WEIGHT = 700
    private const val TIME_VIEW_ID_CLASS = "com.oplus.keyguard.clock.text.R\$id"
    private const val TIME_VIEW_ID_FIELD = "item_clock_time"

    fun install(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        hookAssetTypefaceBuilders(module, loader, symbols)
        hookTextPanelPreview(module, loader, symbols)
    }

    private fun hookAssetTypefaceBuilders(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        symbols.assetTypefaceBuilders.forEachIndexed { index, descriptor ->
            val method = descriptor.restore(loader) ?: return@forEachIndexed
            ClockFontHookSupport.safeHook(
                module,
                method,
                "AssetTypefaceBuilder#$index"
            ) { chain ->
                val value = chain.args.getOrNull(2) as? String
                if (!ClockFontHost.isCustom(value)) return@safeHook chain.proceed()
                val weight = (chain.args.getOrNull(1) as? Number)?.toInt() ?: 600
                // The host only writes wght here; no HGHT axis is requested.
                ClockFontHost.buildTypeface(
                    ClockFontHost.context(),
                    value,
                    weight,
                    ClockFontTypefaceFactory.NO_HEIGHT,
                    "TextTypefaceBuilder"
                ) ?: chain.proceed()
            }
        }
    }

    private fun hookTextPanelPreview(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        val method = symbols.textPanelPreviewMethod?.restore(loader) ?: return
        val timeViewId = runCatching {
            loader.loadClass(TIME_VIEW_ID_CLASS)
                .getField(TIME_VIEW_ID_FIELD)
                .getInt(null)
        }.getOrNull() ?: return ClockFontHookSupport.logMissing(module, "textPanelTimeViewId")
        ClockFontHookSupport.safeHook(
            module,
            method,
            "TextClockLayoutSelectionPanel.preview"
        ) { chain ->
            val value = chain.args.getOrNull(2) as? String
            if (!ClockFontHost.isCustom(value)) return@safeHook chain.proceed()
            val result = chain.proceed()
            val itemView = chain.args.getOrNull(0) as? View
            if (itemView == null) return@safeHook result
            val typeface = ClockFontHost.buildTypeface(
                itemView.context,
                value,
                TEXT_PANEL_PREVIEW_WEIGHT,
                ClockFontTypefaceFactory.NO_HEIGHT,
                "TextPanelPreview"
            ) ?: return@safeHook result
            (itemView.findViewById(timeViewId) as? TextView)?.typeface = typeface
            result
        }
    }
}
