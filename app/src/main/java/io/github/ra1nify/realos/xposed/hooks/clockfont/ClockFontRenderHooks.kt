package io.github.ra1nify.realos.xposed.hooks.clockfont

import android.content.Context
import android.view.View
import io.github.libxposed.api.XposedModule

/** Clock render hooks. */
internal object ClockFontRenderHooks {

    /** HGHT the host hardcodes for tunable single-clock previews. */
    private const val TUNABLE_FIXED_HEIGHT = 50

    fun install(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        hookContextTypefaceBuilders(module, loader, symbols)
        hookPreviewTypefaceBuilders(module, loader, symbols)
        hookClockContainer(module, loader, symbols)
        hookPreviewTunableChecks(module, loader, symbols)
        hookFontTypeChecks(module, loader, symbols)
    }

    private fun hookContextTypefaceBuilders(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        symbols.contextTypefaceBuilders.forEachIndexed { index, descriptor ->
            val method = descriptor.restore(loader) ?: return@forEachIndexed
            ClockFontHookSupport.safeHook(
                module,
                method,
                "ContextTypefaceBuilder#$index"
            ) { chain ->
                val context = chain.args.getOrNull(0) as? Context
                val value = chain.args.getOrNull(1) as? String
                if (!ClockFontHost.isCustom(value)) return@safeHook chain.proceed()
                val weight = (chain.args.getOrNull(2) as? Number)?.toInt() ?: 600
                val height = (chain.args.getOrNull(3) as? Number)?.toInt() ?: 50
                ClockFontHost.buildTypeface(
                    context,
                    value,
                    weight,
                    height,
                    "PluginTypefaceBuilder"
                ) ?: chain.proceed()
            }
        }
    }

    private fun hookPreviewTypefaceBuilders(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        symbols.previewTypefaceBuilders.forEachIndexed { index, descriptor ->
            val method = descriptor.restore(loader) ?: return@forEachIndexed
            ClockFontHookSupport.safeHook(
                module,
                method,
                "PreviewTypefaceBuilder#$index"
            ) { chain ->
                val context = chain.args.getOrNull(0) as? Context
                val weight = (chain.args.getOrNull(1) as? Number)?.toInt() ?: 600
                val value = chain.args.getOrNull(2) as? String
                if (!ClockFontHost.isCustom(value)) return@safeHook chain.proceed()
                val height = if (ClockFontHost.isFlex(value)) {
                    TUNABLE_FIXED_HEIGHT
                } else {
                    ClockFontTypefaceFactory.NO_HEIGHT
                }
                ClockFontHost.buildTypeface(
                    context,
                    value,
                    weight,
                    height,
                    "PluginPreviewTypefaceBuilder"
                ) ?: chain.proceed()
            }
        }
    }

    private fun hookClockContainer(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        val method = symbols.clockContainerBuildTypeface?.restore(loader)
            ?: return ClockFontHookSupport.logMissing(module, "clockContainerBuildTypeface")
        val paramTypes = method.parameterTypes
        val valueIndex = paramTypes.indexOfFirst { it == String::class.java }
        val weightIndex = paramTypes.indexOfFirst {
            it == Int::class.javaPrimitiveType || it == Int::class.javaObjectType
        }
        val tunableIndex = paramTypes.indexOfFirst {
            it == Boolean::class.javaPrimitiveType || it == Boolean::class.javaObjectType
        }
        if (valueIndex < 0 || weightIndex < 0 || tunableIndex < 0) {
            return ClockFontHookSupport.logMissing(module, "clockContainerBuildTypeface")
        }

        ClockFontHookSupport.safeHook(
            module,
            method,
            "ClockContainer.buildTypeface"
        ) { chain ->
            val value = chain.args.getOrNull(valueIndex) as? String
            if (!ClockFontHost.isCustom(value)) return@safeHook chain.proceed()
            val weight = (chain.args.getOrNull(weightIndex) as? Number)?.toInt() ?: 600
            // The host writes a fixed HGHT=50 only when the caller asks for tunable metrics.
            val tunable = chain.args.getOrNull(tunableIndex) as? Boolean ?: false
            val height = if (tunable) {
                TUNABLE_FIXED_HEIGHT
            } else {
                ClockFontTypefaceFactory.NO_HEIGHT
            }
            val view = chain.thisObject as? View
            ClockFontHost.buildTypeface(
                view?.context,
                value,
                weight,
                height,
                "ClockContainer"
            ) ?: chain.proceed()
        }
    }

    private fun hookPreviewTunableChecks(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        symbols.previewTunableChecks.forEachIndexed { index, descriptor ->
            val method = descriptor.restore(loader) ?: return@forEachIndexed
            ClockFontHookSupport.safeHook(
                module,
                method,
                "PreviewTunableCheck#$index"
            ) { chain ->
                val value = chain.args.getOrNull(0) as? String
                if (!ClockFontHost.isCustom(value)) return@safeHook chain.proceed()
                ClockFontHost.isCustom(value)
            }
        }
    }

    private fun hookFontTypeChecks(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        symbols.fontTypeChecks.forEachIndexed { index, descriptor ->
            val method = descriptor.restore(loader) ?: return@forEachIndexed
            ClockFontHookSupport.safeHook(
                module,
                method,
                "FontTypeCheck#$index"
            ) { chain ->
                val value = chain.args.getOrNull(0) as? String
                if (!ClockFontHost.isCustom(value)) return@safeHook chain.proceed()
                ClockFontHost.isFlex(value)
            }
        }
    }
}
