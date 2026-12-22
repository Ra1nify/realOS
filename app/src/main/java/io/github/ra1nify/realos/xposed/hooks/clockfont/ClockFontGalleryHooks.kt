package io.github.ra1nify.realos.xposed.hooks.clockfont

import android.content.Context
import android.view.View
import io.github.libxposed.api.XposedModule

/** Gallery clock hooks. */
internal object ClockFontGalleryHooks {

    /** Weight the host hardcodes in the legacy preview typeface builder. */
    private const val GALLERY_PREVIEW_WEIGHT = 500

    fun install(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        hookGalleryLegacyTypeface(module, loader, symbols)
        hookGallerySetFontStyle(module, loader, symbols)
    }

    private fun hookGalleryLegacyTypeface(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        val method = symbols.galleryCreateNewTypeface?.restore(loader) ?: return

        ClockFontHookSupport.safeHook(
            module,
            method,
            "TypefaceVariantCache.createNewTypeFace"
        ) { chain ->
            val context = chain.args.getOrNull(0) as? Context
            val value = chain.args.getOrNull(1) as? String
            if (!ClockFontHost.isCustom(value)) return@safeHook chain.proceed()
            ClockFontHost.buildTypeface(
                context,
                value,
                GALLERY_PREVIEW_WEIGHT,
                ClockFontTypefaceFactory.NO_HEIGHT,
                "GalleryTypefaceVariantCache"
            ) ?: chain.proceed()
        }
    }

    private fun hookGallerySetFontStyle(
        module: XposedModule,
        loader: ClassLoader,
        symbols: ClockFontPluginSymbols
    ) {
        val configGetter = symbols.galleryStateConfigGetter?.restore(loader)
        val configField = symbols.galleryStateConfigField?.restore(loader)
        val styleGetter = symbols.galleryStateStyleTypeGetter?.restore(loader)
        val styleField = symbols.galleryStateStyleTypeField?.restore(loader)
        val familyGetter = symbols.galleryGetTimeFamilyName?.restore(loader)
        val weightGetter = symbols.galleryGetTimeFontWeight?.restore(loader)

        if ((configGetter == null && configField == null) ||
            familyGetter == null ||
            weightGetter == null ||
            symbols.gallerySetFontStyleMethods.isEmpty() ||
            (styleGetter == null && styleField == null)
        ) {
            return ClockFontHookSupport.logMissing(module, "gallerySetFontStyle")
        }

        val oldViewName = symbols.galleryOldViewClass?.className
        symbols.gallerySetFontStyleMethods.forEachIndexed { index, descriptor ->
            val method = descriptor.restore(loader) ?: return@forEachIndexed
            val isOldView = descriptor.className == oldViewName
            val hookKey = "GalleryClockView.setFontStyle#" +
                "${descriptor.className.substringAfterLast('.')}#$index"

            ClockFontHookSupport.safeHook(module, method, hookKey) { chain ->
                val state = chain.args.getOrNull(0) ?: return@safeHook chain.proceed()
                val config = runCatching {
                    configGetter?.invoke(state) ?: configField?.get(state)
                }.getOrNull() ?: return@safeHook chain.proceed()
                val family = runCatching {
                    familyGetter.invoke(config) as? String
                }.getOrNull()
                if (!ClockFontHost.isCustom(family)) return@safeHook chain.proceed()

                val weight = runCatching {
                    weightGetter.invoke(config) as? Int
                }.getOrNull() ?: 600
                val view = chain.thisObject as? View
                val custom = ClockFontHost.buildTypeface(
                    view?.context ?: ClockFontHost.context(),
                    family,
                    weight,
                    ClockFontTypefaceFactory.NO_HEIGHT,
                    "GalleryClockView"
                ) ?: return@safeHook chain.proceed()

                val args = chain.args.toTypedArray()
                if (isOldView) {
                    // Old view: arg 1 applies to time/date/week.
                    args[1] = custom
                } else {
                    val style = runCatching {
                        styleGetter?.invoke(state) as? Int ?: styleField?.getInt(state)
                    }.getOrNull() ?: return@safeHook chain.proceed()
                    // Default view: style 0 uses arg 1, otherwise arg 2.
                    if (style == 0) args[1] = custom else args[2] = custom
                }
                chain.proceed(args)
            }
        }
    }
}
