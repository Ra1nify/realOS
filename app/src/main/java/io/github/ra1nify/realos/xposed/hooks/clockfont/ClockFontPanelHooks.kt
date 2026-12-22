package io.github.ra1nify.realos.xposed.hooks.clockfont

import android.content.Context
import android.view.View
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.clockfont.ClockFontContract
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.WeakHashMap

/** Wallpapers clock-font panel hooks. */
internal object ClockFontPanelHooks {

    private const val TAG = "RealOS-ClockFontPlugin"

    /** Preview weights the host hardcodes for panel thumbnails. */
    private const val PANEL_PREVIEW_WEIGHT = 600
    private const val LAYOUT_PREVIEW_WEIGHT = 500

    private val selectedFonts = Collections.synchronizedMap(WeakHashMap<Any, String>())
    private val panelFontLists = Collections.synchronizedMap(WeakHashMap<Any, List<String>>())
    private val panelLayoutTypes = Collections.synchronizedMap(WeakHashMap<Any, Int>())

    @Volatile
    private var seekBarEnableMethod: Method? = null

    fun install(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        hookFontPanelSeekBarEnable(module, loader, symbols)
        hookFontPanelListListener(module, loader, symbols)
        hookFontListSetup(module, loader, symbols)
        hookLegacyFontPanelData(module, loader, symbols)
        hookLegacyFontPanelSelected(module, loader, symbols)
        hookLegacyKStyleUtil(module, loader, symbols)
        hookClockLayoutSelectionPanel(module, loader, symbols)
    }

    fun reset() {
        selectedFonts.clear()
        panelFontLists.clear()
        panelLayoutTypes.clear()
        seekBarEnableMethod = null
    }

    private fun hookLegacyFontPanelData(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        val method = symbols.legacyPanelSetFontData?.restore(loader) ?: return
        ClockFontHookSupport.safeHook(
            module,
            method,
            "OplusKeyguardStyleFontSettingPanel.setFontData"
        ) { chain ->
            val panel = chain.thisObject
            val layoutType = (chain.args.getOrNull(1) as? Number)?.toInt() ?: -1
            if (panel != null) {
                panelLayoutTypes[panel] = layoutType
                if (layoutType != 0) panelFontLists.remove(panel)
            }
            // 0 = time font, 1 = week/date font.
            if (layoutType != 0) return@safeHook chain.proceed()

            val args = chain.args.toTypedArray()
            val original = (args.getOrNull(2) as? Array<*>)?.filterIsInstance<String>()
                ?: emptyList()
            val showLast = (args.getOrNull(3) as? Boolean) ?: true
            val custom = ClockFontHost.listValues()
            val augmented = ClockFontListAugmenter.augment(original, custom, showLast)
            if (panel != null) {
                // Mirror the visible list for setFontSelected.
                panelFontLists[panel] = if (showLast) augmented else augmented.dropLast(1)
            }
            if (custom.isEmpty()) return@safeHook chain.proceed()

            args[2] = augmented.toTypedArray()
            chain.proceed(args)
        }
    }

    private fun hookLegacyFontPanelSelected(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        val method = symbols.legacyPanelSetFontSelected?.restore(loader) ?: return
        ClockFontHookSupport.safeHook(
            module,
            method,
            "OplusKeyguardStyleFontSettingPanel.setFontSelected"
        ) { chain ->
            val panel = chain.thisObject
            val initialSelected = chain.args.getOrNull(0) as? String
            if (panel != null && initialSelected != null) {
                selectedFonts[panel] = initialSelected
            }

            val layout = panel?.let { panelLayoutTypes[it] }
            if (layout != null && layout != 0) return@safeHook chain.proceed()

            // Normalize variable:/fixed: prefixes.
            val normalized = normalizeCustomValue(initialSelected)
            val args = chain.args.toTypedArray()
            if (normalized != null) args[0] = normalized

            // Reuse the visible list from setFontData.
            val stored = panel?.let { panelFontLists[it] }
            if (stored != null) {
                args[1] = stored.toTypedArray()
                val result = chain.proceed(args)
                applyCustomFontSeekBarIfApplicable(panel, normalized ?: initialSelected)
                return@safeHook result
            }

            val custom = ClockFontHost.listValues()
            if (custom.isEmpty()) {
                val result = chain.proceed(args)
                applyCustomFontSeekBarIfApplicable(panel, normalized ?: initialSelected)
                return@safeHook result
            }

            val original = (args.getOrNull(1) as? Array<*>)?.filterIsInstance<String>()
                ?: emptyList()
            val additions = custom.distinct().filterNot { it in original }
            if (additions.isNotEmpty()) {
                args[1] = (original + additions).toTypedArray()
            }
            val result = chain.proceed(args)
            applyCustomFontSeekBarIfApplicable(panel, normalized ?: initialSelected)
            result
        }
    }

    /**
     * New controller entry point: jh0.n(owner, previewText, layoutType, currentFamily,
     * fontList, weight, rate, stateHolder, fontListener, weightListener, defaultMask).
     * Injects custom fonts into the time-font list and tracks the initial selection.
     */
    private fun hookFontListSetup(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        val method = symbols.panelListSetupMethod?.restore(loader) ?: return
        val panelField = symbols.panelListSetupOwnerField?.restore(loader) ?: return
        if (method.parameterTypes.size != 11) return

        ClockFontHookSupport.safeHook(
            module,
            method,
            "KeyguardStyleFontListSetup"
        ) { chain ->
            val args = chain.args.toTypedArray()
            val defaultMask = (args.getOrNull(10) as? Number)?.toInt() ?: 0
            val layoutType = if ((defaultMask and 2) != 0) {
                0
            } else {
                (args.getOrNull(2) as? Number)?.toInt() ?: 0
            }
            val rawSelected = args.getOrNull(3) as? String
            val selected = normalizeCustomValue(rawSelected)
            if (selected != rawSelected && selected != null) args[3] = selected

            var visibleList: List<String>? = null
            if (layoutType == 0) {
                val original = (args.getOrNull(4) as? Array<*>)?.filterIsInstance<String>()
                    ?: emptyList()
                val custom = ClockFontHost.listValues()
                val augmented = ClockFontListAugmenter.augment(original, custom, true)
                if (augmented.size != original.size) {
                    args[4] = augmented.toTypedArray()
                }
                visibleList = augmented
            }

            val result = chain.proceed(args)
            val owner = args.getOrNull(0)
            val panel = if (owner != null) {
                runCatching { panelField.get(owner) }.getOrNull()
            } else {
                null
            }
            if (panel != null) {
                panelLayoutTypes[panel] = layoutType
                if (selected != null) selectedFonts[panel] = selected
                if (visibleList != null) panelFontLists[panel] = visibleList
                applyCustomFontSeekBarIfApplicable(panel, selected)
            }
            result
        }
    }

    private fun hookFontPanelSeekBarEnable(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        val method = symbols.panelSetSeekBarEnable?.restore(loader)
            ?: return ClockFontHookSupport.logMissing(module, "panelSetSeekBarEnable")
        seekBarEnableMethod = method

        ClockFontHookSupport.safeHook(
            module,
            method,
            "OplusKeyguardStyleFontSettingPanel.setSeekBarEnable"
        ) { chain ->
            val panel = chain.thisObject
            val currentFont = panel?.let { selectedFonts[it] }
            if (ClockFontHost.isCustom(currentFont)) {
                val dynamic = ClockFontHost.isDynamicWeight(currentFont)
                val args = chain.args.toTypedArray()
                args[0] = dynamic
                return@safeHook chain.proceed(args)
            }
            // Leave stock fonts unchanged.
            chain.proceed()
        }
    }

    private fun hookFontPanelListListener(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        val listenerInterface = symbols.panelFontListenerInterface?.restore(loader)
        val method = symbols.panelSetOnFontListListener?.restore(loader)
        if (listenerInterface == null || method == null) {
            return ClockFontHookSupport.logMissing(module, "panelSetOnFontListListener")
        }
        val selectionMethod = symbols.panelFontListenerOnItemSelect?.restore(loader)
        val onItemSelectName = selectionMethod?.name
        val stringArgIndex = selectionMethod?.parameterTypes
            ?.indexOfFirst { it == String::class.java }
            ?.takeIf { it >= 0 } ?: 0
        if (onItemSelectName == null) {
            Log.w(TAG, "font selection listener method missing; tracking disabled")
        }

        ClockFontHookSupport.safeHook(
            module,
            method,
            "OplusKeyguardStyleFontSettingPanel.setOnFontListListener"
        ) { chain ->
            val panel = chain.thisObject ?: return@safeHook chain.proceed()
            val originalListener = chain.args.getOrNull(0) ?: return@safeHook chain.proceed()

            val proxy = Proxy.newProxyInstance(
                loader,
                arrayOf(listenerInterface)
            ) { _, invokedMethod, args ->
                fun invokeOriginal(): Any? =
                    if (args == null) {
                        invokedMethod.invoke(originalListener)
                    } else {
                        invokedMethod.invoke(originalListener, *args)
                    }

                if (onItemSelectName != null && invokedMethod.name == onItemSelectName) {
                    val selected = args?.getOrNull(stringArgIndex) as? String
                    if (selected != null) {
                        selectedFonts[panel] = selected
                    }
                    val result = runCatching { invokeOriginal() }.getOrNull()
                    applyCustomFontSeekBarIfApplicable(panel, selected)
                    result
                } else {
                    invokeOriginal()
                }
            }

            val newArgs = chain.args.toTypedArray()
            newArgs[0] = proxy
            chain.proceed(newArgs)
        }
    }

    private fun normalizeCustomValue(value: String?): String? {
        val id = ClockFontContract.idFromValue(value) ?: return value
        return ClockFontContract.valueFor(id)
    }

    private fun applyCustomFontSeekBarIfApplicable(panel: Any?, font: String?) {
        if (panel == null || font == null || !ClockFontHost.isCustom(font)) return
        val dynamic = ClockFontHost.isDynamicWeight(font)
        val method = seekBarEnableMethod ?: return
        runCatching {
            method.isAccessible = true
            method.invoke(panel, dynamic)
        }.onFailure {
            Log.w(TAG, "failed to update seek bar enable: ${it.message}")
        }
    }

    private fun hookLegacyKStyleUtil(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        val method = symbols.legacyKStyleGetClockNumFont?.restore(loader) ?: return
        ClockFontHookSupport.safeHook(module, method, "KStyleUtil.getClockNumFont") { chain ->
            val context = chain.args.getOrNull(0) as? Context
            val value = chain.args.getOrNull(1) as? String
            if (!ClockFontHost.isCustom(value)) return@safeHook chain.proceed()
            // The host uses Typeface.createFromAsset: weight and HGHT are font defaults.
            ClockFontHost.buildTypeface(
                context,
                value,
                PANEL_PREVIEW_WEIGHT,
                ClockFontTypefaceFactory.NO_HEIGHT,
                "KStyleUtil"
            ) ?: chain.proceed()
        }
    }

    private fun hookClockLayoutSelectionPanel(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        val method = symbols.clockLayoutPanelGetTargetTypeFace?.restore(loader)
        val fontFamilyGetter = symbols.clockLayoutPanelFontFamilyGetter?.restore(loader)
        val fontFamilyField = symbols.clockLayoutPanelFontFamilyField?.restore(loader)
        if (method == null || (fontFamilyGetter == null && fontFamilyField == null)) {
            return ClockFontHookSupport.logMissing(module, "clockLayoutPanel")
        }

        ClockFontHookSupport.safeHook(
            module,
            method,
            "ClockLayoutSelectionPanel.getTargetTypeFace"
        ) { chain ->
            val panel = chain.thisObject as? View ?: return@safeHook chain.proceed()
            val value = runCatching {
                (fontFamilyGetter?.invoke(panel) as? String)
                    ?: (fontFamilyField?.get(panel) as? String)
            }.getOrNull()
            if (!ClockFontHost.isCustom(value)) return@safeHook chain.proceed()
            // The host builds this one with wght only; HGHT stays at the font default.
            ClockFontHost.buildTypeface(
                panel.context,
                value,
                LAYOUT_PREVIEW_WEIGHT,
                ClockFontTypefaceFactory.NO_HEIGHT,
                "ClockLayoutSelectionPanel"
            ) ?: chain.proceed()
        }
    }
}
