package io.github.ra1nify.realos.xposed.hooks.clockfont

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.libxposed.api.XposedModule

/** Text clock hooks. */
internal object ClockFontTextHooks {

    private const val TEXT_PANEL_PREVIEW_WEIGHT = 700

    private val TIME_TEXT = Regex("""\d{1,2}[:：]\d{2}""")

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
        ClockFontHookSupport.safeHook(
            module,
            method,
            "TextClockLayoutSelectionPanel.preview"
        ) { chain ->
            val value = chain.args.getOrNull(2) as? String
            if (!ClockFontHost.isCustom(value)) return@safeHook chain.proceed()
            val result = chain.proceed()
            val itemView = chain.args.getOrNull(0) as? View
            val panelView = chain.thisObject as? View
            val typeface = ClockFontHost.buildTypeface(
                itemView?.context ?: panelView?.context ?: ClockFontHost.context(),
                value,
                TEXT_PANEL_PREVIEW_WEIGHT,
                ClockFontTypefaceFactory.NO_HEIGHT,
                "TextPanelPreview"
            ) ?: return@safeHook result
            if (itemView != null) {
                findTimeTextViews(itemView).forEach { it.typeface = typeface }
            }
            result
        }
    }

    private fun findTimeTextViews(view: View): List<TextView> {
        val matches = mutableListOf<TextView>()
        fun walk(current: View) {
            if (current is TextView) {
                val text = current.text?.toString()?.trim().orEmpty()
                if (text.isNotEmpty() && TIME_TEXT.matches(text)) matches += current
                return
            }
            if (current is ViewGroup) {
                for (index in 0 until current.childCount) {
                    walk(current.getChildAt(index))
                }
            }
        }
        walk(view)
        return matches
    }
}
