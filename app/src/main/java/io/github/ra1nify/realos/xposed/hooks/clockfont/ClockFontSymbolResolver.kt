package io.github.ra1nify.realos.xposed.hooks.clockfont

import android.content.Context
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.widget.ImageView
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.util.RealOSLog as Log
import io.github.ra1nify.realos.xposed.symbol.AntiTearingCache
import io.github.ra1nify.realos.xposed.symbol.ClassDescriptor
import io.github.ra1nify.realos.xposed.symbol.ConstructorDescriptor
import io.github.ra1nify.realos.xposed.symbol.DexKitRunner
import io.github.ra1nify.realos.xposed.symbol.FieldDescriptor
import io.github.ra1nify.realos.xposed.symbol.HookPointState
import io.github.ra1nify.realos.xposed.symbol.MethodDescriptor
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.FieldUsingType
import org.luckypray.dexkit.result.MethodData
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Resolves clock-plugin and SystemUI symbols with cache support. */
internal object ClockFontSymbolResolver {

    private const val TAG = "RealOS-ClockFontSymbols"

    /** Cache rule version. */
    const val PLUGIN_RULE_VERSION = 7
    const val SYSTEM_RULE_VERSION = 3

    private const val PLUGIN_CACHE_PREFS = "realos_clockfont_plugin_symbols"
    private const val SYSTEM_CACHE_PREFS = "realos_clockfont_system_symbols"

    /** Personality clock plugin package. */
    const val TARGET_PLUGIN = "com.oplus.keyguard.personality.clocks"

    // Stable class names used as structural anchors.
    private const val PANEL_CLASS =
        "com.oplus.keyguard.clock.common.view.font.OplusKeyguardStyleFontSettingPanel"
    private const val CLOCK_CONTAINER =
        "com.oplus.keyguard.clock.base.ui.view.ClockContainer"
    private const val CLOCK_LAYOUT_PANEL =
        "com.oplus.keyguard.clock.base.widget.stylepanel.ClockLayoutSelectionPanel"
    private const val GALLERY_OLD_VIEW =
        "com.oplus.keyguard.clock.gallery.view.OldSingleClockView"
    private const val GALLERY_DEFAULT_VIEW =
        "com.oplus.keyguard.clock.gallery.view.DefaultSingleClockView"
    private const val GALLERY_LEGACY_TYPEFACE_CACHE =
        "com.oplus.keyguard.clock.gallery.utils.TypefaceVariantCache"
    private const val TEXT_PANEL_CLASS =
        "com.oplus.keyguard.clock.text.widget.TextClockLayoutSelectionClockStylePanel"
    private const val LEGACY_COMMON_UTILS =
        "com.oplus.keyguard.clock.common.util.CommonUtils"
    private const val LEGACY_COMPAT_EX =
        "com.oplus.keyguard.clock.digital.util.ext.DigitalClockStyleConfigCompatEx"
    private const val LEGACY_KSTYLE_UTIL =
        "com.oplus.keyguard.clock.common.util.KStyleUtil"
    private const val CLOCK_TIME_VIEW =
        "com.oplus.keyguard.clock.digital.ui.view.ClockTimeView"
    private const val DIGITAL_TIME_VIEW =
        "com.oplus.keyguard.clock.digital.ui.view.DigitalTimeView"

    // SystemUI classes.
    private const val SYSTEM_CLOCK = "com.android.systemui.statusbar.policy.Clock"
    private const val STAT_CLOCK = "com.oplus.systemui.statusbar.widget.StatClock"
    private const val SIMPLE_QS_CLOCK = "com.oplus.systemui.qs.widget.SimpleQsClock"
    private const val KEYGUARD_STAT_CLOCK =
        "com.oplus.systemui.statusbar.widget.OplusKeyguardStatusBarClock"
    private const val STYLE_RECORD =
        "com.oplus.systemui.keyguard.clockstyle.KeyguardStyleClockConfigRecord"
    private const val DEEP_SCENERY_CONTROLLER =
        "com.oplus.systemui.keyguard.clockstyle.KeyguardStyleClockControllerImpl"

    private val STYLE_CHANGE_METHOD_NAMES = setOf(
        "recordKeyguardClockStyleData",
        "recordPersonalityData"
    )

    private data class GalleryEntry(val method: Method, val state: Class<*>)

    private data class DexLocated(
        val contextBuilders: List<MethodDescriptor>,
        val previewBuilders: List<MethodDescriptor>,
        val assetBuilders: List<MethodDescriptor>,
        val previewTunableChecks: List<MethodDescriptor>,
        val fontTypeChecks: List<MethodDescriptor>,
        val panelListSetupMethod: MethodDescriptor?,
        val clockTimeViewSetExpectedFontHeight: MethodDescriptor?,
        val digitalTimeViewMeasuredHeightField: FieldDescriptor?
    )

    // Plugin symbols.

    fun resolvePlugin(
        module: XposedModule,
        context: Context?,
        includePanel: Boolean,
        pluginContext: Context,
        pluginLoader: ClassLoader
    ): ClockFontPluginSymbols {
        val fingerprint = pluginFingerprint(pluginContext)
        val cache = AntiTearingCache(
            context,
            PLUGIN_CACHE_PREFS,
            PLUGIN_RULE_VERSION,
            tag = TAG
        )

        if (fingerprint.isNotBlank()) {
            val payload = cache.read(fingerprint)
            val cached = payload?.let {
                runCatching { ClockFontPluginSymbols.fromCachePayload(it) }.getOrNull()
            }
            if (cached != null && verifyPluginCached(cached, pluginLoader, includePanel)) {
                module.log(
                    Log.INFO,
                    TAG,
                    "HookPoint[clockfont_plugin_symbols] state=FOUND " +
                        "source=cache panel=$includePanel"
                )
                return cached
            }
            if (payload != null) {
                module.log(Log.WARN, TAG, "clockfont plugin symbol cache verification failed; rescanning")
            }
        }

        val symbols = scanPlugin(module, pluginContext, pluginLoader, fingerprint)
        logStates(module, "clockfont_plugin_symbols", symbols.statusMap, symbols.scanErrors)

        if (fingerprint.isNotBlank() && symbols.canRender && (!includePanel || symbols.canPanel)) {
            if (cache.write(symbols.toCachePayload(fingerprint))) {
                module.log(
                    Log.INFO,
                    TAG,
                    "persisted clockfont plugin symbols (ruleVersion=$PLUGIN_RULE_VERSION, panel=$includePanel)"
                )
            }
        }
        return symbols
    }

    private fun scanPlugin(
        module: XposedModule,
        pluginContext: Context,
        loader: ClassLoader,
        fingerprint: String
    ): ClockFontPluginSymbols {
        val states = LinkedHashMap<String, HookPointState>()
        val errors = mutableListOf<String>()

        fun report(key: String, found: Boolean, detail: String) {
            states[key] = if (found) HookPointState.FOUND else HookPointState.MISSING
            if (!found) errors += "$key: $detail"
        }

        fun loadClass(name: String): Class<*>? =
            runCatching { loader.loadClass(name) }.getOrNull()

        // 1. Structural scan of the plugin APK (DexKit).
        val apkPath = runCatching { pluginContext.applicationInfo.sourceDir }.getOrNull()
        val located = if (apkPath.isNullOrBlank()) {
            errors += "plugin_apk: empty plugin APK path"
            null
        } else {
            DexKitRunner.withBridge(module, apkPath) { bridge ->
                locateWithDexKit(bridge)
            }.also { if (it == null) errors += "plugin_dexkit: structural scan failed" }
        }

        val contextBuilders = located?.contextBuilders.orEmpty()
        val previewBuilders = located?.previewBuilders.orEmpty()
        val assetBuilders = located?.assetBuilders.orEmpty()
        val panelListSetupMethod = located?.panelListSetupMethod
        val textPanelClassObj = loadClass(TEXT_PANEL_CLASS)
        val textPanelPreviewMethod = textPanelClassObj?.declaredMethods?.firstOrNull { method ->
            method.returnType == Void.TYPE &&
                method.parameterTypes.size == 3 &&
                method.parameterTypes[0] == View::class.java &&
                (method.parameterTypes[1] == Long::class.javaPrimitiveType ||
                    method.parameterTypes[1] == Long::class.javaObjectType) &&
                method.parameterTypes[2] == String::class.java
        }?.let { MethodDescriptor.of(it) }

        // 1b. Legacy predicate method names (pre-17.00.070 plugins).
        fun legacyCheck(className: String, methodName: String): MethodDescriptor? {
            val clazz = loadClass(className) ?: return null
            return findDeclaredMethod(
                clazz,
                methodName,
                Boolean::class.javaPrimitiveType,
                String::class.java
            )?.let { MethodDescriptor.of(it) }
        }
        val previewTunableChecks = (
            located?.previewTunableChecks.orEmpty() +
                listOfNotNull(legacyCheck(LEGACY_COMMON_UTILS, "isTunableFont"))
            ).distinct()
        val fontTypeChecks = (
            located?.fontTypeChecks.orEmpty() +
                listOfNotNull(
                    legacyCheck(LEGACY_COMPAT_EX, "isTunableFont"),
                    legacyCheck(LEGACY_COMPAT_EX, "isVariableFont")
                )
            ).distinct()

        // 2. ClockContainer Typeface builder (stable class, any arg order).
        val clockContainerClass = loadClass(CLOCK_CONTAINER)
        val clockContainerBuild = clockContainerClass?.declaredMethods?.firstOrNull { method ->
            method.returnType == Typeface::class.java &&
                method.parameterTypes.size == 3 &&
                method.parameterTypes.any { it == String::class.java } &&
                method.parameterTypes.any { it == Int::class.javaPrimitiveType } &&
                method.parameterTypes.any { it == Boolean::class.javaPrimitiveType }
        }?.let { MethodDescriptor.of(it) }

        // 3. Font setting panel and its listener.
        val panelClassObj = loadClass(PANEL_CLASS)
        val panelClass = panelClassObj?.let { ClassDescriptor(it.name) }
        val panelSetSeekBarEnable = findDeclaredMethod(
            panelClassObj,
            "setSeekBarEnable",
            Void.TYPE,
            Boolean::class.javaPrimitiveType!!
        )?.let { MethodDescriptor.of(it) }
        val panelSetOnFontListListener = panelClassObj?.declaredMethods?.firstOrNull {
            it.name == "setOnFontListListener" && it.parameterTypes.size == 1
        }?.let { MethodDescriptor.of(it) }
        val listenerType = panelClassObj?.declaredMethods
            ?.firstOrNull { it.name == "setOnFontListListener" && it.parameterTypes.size == 1 }
            ?.parameterTypes?.firstOrNull()
            ?.takeIf { it.isInterface }
        val panelFontListenerInterface = listenerType?.let { ClassDescriptor(it.name) }
        val listenerSelectionMethod = listenerType?.declaredMethods?.firstOrNull { candidate ->
            candidate.name == "onItemSelect" &&
                candidate.returnType == Void.TYPE &&
                candidate.parameterTypes.firstOrNull() == String::class.java
        } ?: listenerType?.declaredMethods?.firstOrNull { candidate ->
            candidate.returnType == Void.TYPE &&
                candidate.parameterTypes.size == 2 &&
                candidate.parameterTypes.any { it == String::class.java } &&
                candidate.parameterTypes.any {
                    it == Int::class.javaPrimitiveType || it == Int::class.javaObjectType
                }
        }
        val panelFontListenerOnItemSelect = listenerSelectionMethod?.let { MethodDescriptor.of(it) }

        val legacyPanelSetFontData = findDeclaredMethod(
            panelClassObj,
            "setFontData",
            Void.TYPE,
            String::class.java,
            Int::class.javaPrimitiveType!!,
            Array<String>::class.java,
            Boolean::class.javaPrimitiveType!!
        )?.let { MethodDescriptor.of(it) }
        val legacyPanelSetFontSelected = findDeclaredMethod(
            panelClassObj,
            "setFontSelected",
            Void.TYPE,
            String::class.java,
            Array<String>::class.java
        )?.let { MethodDescriptor.of(it) }
        val legacyKStyle = findDeclaredMethod(
            loadClass(LEGACY_KSTYLE_UTIL),
            "getClockNumFont",
            Typeface::class.java,
            Context::class.java,
            String::class.java
        )?.let { MethodDescriptor.of(it) }

        val panelListSetupOwnerField = if (panelListSetupMethod != null && panelClassObj != null) {
            val ownerClass = loadClass(panelListSetupMethod.className)
            ownerClass?.declaredFields?.firstOrNull { it.type == panelClassObj }
                ?.let { FieldDescriptor.of(it) }
        } else {
            null
        }

        // 4. Clock layout selection panel preview.
        val layoutPanelClassObj = loadClass(CLOCK_LAYOUT_PANEL)
        val layoutPanelClass = layoutPanelClassObj?.let { ClassDescriptor(it.name) }
        val layoutPanelGetTarget = layoutPanelClassObj?.declaredMethods?.firstOrNull {
            it.name == "getTargetTypeFace" &&
                it.returnType == Typeface::class.java &&
                it.parameterTypes.isEmpty()
        } ?: layoutPanelClassObj?.declaredMethods?.firstOrNull {
            it.returnType == Typeface::class.java && it.parameterTypes.isEmpty()
        }
        val layoutPanelFontFamilyGetter = layoutPanelClassObj?.declaredMethods?.firstOrNull {
            it.name == "getFontFamily" &&
                it.parameterTypes.isEmpty() &&
                it.returnType == String::class.java
        } ?: layoutPanelClassObj?.methods?.firstOrNull {
            it.name == "getFontFamily" &&
                it.parameterTypes.isEmpty() &&
                it.returnType == String::class.java
        }
        val layoutPanelFontFamilyField = layoutPanelClassObj?.declaredFields?.firstOrNull {
            it.name == "fontFamily" && it.type == String::class.java
        }

        // 5. Gallery single clock views and state accessors.
        val oldViewClassObj = loadClass(GALLERY_OLD_VIEW)
        val galleryViewClasses = listOfNotNull(
            loadClass(GALLERY_DEFAULT_VIEW),
            oldViewClassObj
        )
        val galleryEntries = galleryViewClasses.flatMap { clazz ->
            clazz.declaredMethods.mapNotNull { method ->
                if (method.returnType == Void.TYPE &&
                    method.parameterTypes.size == 3 &&
                    method.parameterTypes[1] == Typeface::class.java &&
                    method.parameterTypes[2] == Typeface::class.java &&
                    method.parameterTypes[0] != Typeface::class.java
                ) {
                    GalleryEntry(method, method.parameterTypes[0])
                } else {
                    null
                }
            }
        }
        val gallerySetFontStyleMethods = galleryEntries.map { MethodDescriptor.of(it.method) }
        val galleryStateClassObj = galleryEntries.firstOrNull()?.state
        val galleryStateClass = galleryStateClassObj?.let { ClassDescriptor(it.name) }

        fun hasClockConfigAccessors(type: Class<*>): Boolean =
            runCatching { type.getMethod("getTimeFamilyName") }.isSuccess &&
                runCatching { type.getMethod("getTimeFontWeight") }.isSuccess

        val galleryStateConfigGetter = galleryStateClassObj?.declaredMethods?.firstOrNull {
            it.parameterTypes.isEmpty() && hasClockConfigAccessors(it.returnType)
        }
        val galleryStateConfigField = if (galleryStateConfigGetter == null) {
            galleryStateClassObj?.declaredFields?.firstOrNull {
                hasClockConfigAccessors(it.type)
            }
        } else {
            null
        }
        val galleryConfigType =
            galleryStateConfigGetter?.returnType ?: galleryStateConfigField?.type
        val galleryTimeFamilyGetter = galleryConfigType?.methods?.firstOrNull {
            it.name == "getTimeFamilyName" &&
                it.parameterTypes.isEmpty() &&
                it.returnType == String::class.java
        }
        val galleryTimeFontWeightGetter = galleryConfigType?.methods?.firstOrNull {
            it.name == "getTimeFontWeight" &&
                it.parameterTypes.isEmpty() &&
                (it.returnType == Int::class.javaPrimitiveType ||
                    it.returnType == Int::class.javaObjectType)
        }
        val galleryStateStyleGetter = galleryStateClassObj?.declaredMethods?.firstOrNull {
            it.name == "getGalleryStyleType" &&
                it.parameterTypes.isEmpty() &&
                (it.returnType == Int::class.javaPrimitiveType ||
                    it.returnType == Int::class.javaObjectType)
        }
        val galleryStateStyleField = if (galleryStateStyleGetter == null) {
            galleryStateClassObj?.declaredFields?.filter {
                it.type == Int::class.javaPrimitiveType ||
                    it.type == Int::class.javaObjectType
            }?.singleOrNull()
        } else {
            null
        }

        val galleryLegacyCreate = findDeclaredMethod(
            loadClass(GALLERY_LEGACY_TYPEFACE_CACHE),
            "createNewTypeFace",
            Typeface::class.java,
            Context::class.java,
            String::class.java
        )?.let { MethodDescriptor.of(it) }

        // 5b. Digital ClockTimeView font-height setters (foreground avoidance).
        val clockTimeViewClassObj = loadClass(CLOCK_TIME_VIEW)
        val clockTimeViewClass = clockTimeViewClassObj?.let { ClassDescriptor(it.name) }
        val clockTimeViewSetFontHeight = findDeclaredMethod(
            clockTimeViewClassObj,
            "setFontHeight",
            Void.TYPE,
            Float::class.javaPrimitiveType!!
        )?.let { MethodDescriptor.of(it) }
        val clockTimeViewGetFontHeight = findDeclaredMethod(
            clockTimeViewClassObj,
            "getFontHeight",
            Float::class.javaPrimitiveType!!
        )?.let { MethodDescriptor.of(it) }
        val clockTimeViewGetFamily = findDeclaredMethod(
            clockTimeViewClassObj,
            "getConfigFamilyName",
            String::class.java
        )?.let { MethodDescriptor.of(it) }
        val clockTimeViewGetDigitalViews = findDeclaredMethod(
            clockTimeViewClassObj,
            "getDigitalTimeViews",
            List::class.java
        )?.let { MethodDescriptor.of(it) }
        val clockTimeViewSetExpected = located?.clockTimeViewSetExpectedFontHeight
        val digitalTimeViewClassObj = loadClass(DIGITAL_TIME_VIEW)
        val digitalTimeViewGetVisible = digitalTimeViewClassObj?.declaredMethods?.firstOrNull {
            it.name == "getVisibleTextView" &&
                it.parameterTypes.isEmpty() &&
                it.returnType.simpleName == "MyCustomizedTextView"
        }?.let { MethodDescriptor.of(it) }
        val digitalTimeViewApply = digitalTimeViewClassObj?.declaredMethods?.firstOrNull { method ->
            Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.size == 8 &&
                method.parameterTypes[0] == digitalTimeViewClassObj &&
                method.parameterTypes[1] == String::class.java &&
                sameType(method.parameterTypes[2], Int::class.javaPrimitiveType!!) &&
                sameType(method.parameterTypes[3], Int::class.javaPrimitiveType!!) &&
                method.parameterTypes[4] == Typeface::class.java &&
                sameType(method.parameterTypes[5], Boolean::class.javaPrimitiveType!!) &&
                sameType(method.parameterTypes[6], Boolean::class.javaPrimitiveType!!) &&
                sameType(method.parameterTypes[7], Int::class.javaPrimitiveType!!)
        }?.let { MethodDescriptor.of(it) }
        val digitalMeasuredHeightField = located?.digitalTimeViewMeasuredHeightField
        val digitalSetLayoutTypefaceOverride = findDeclaredMethod(
            digitalTimeViewClassObj,
            "setLayoutTypefaceOverride",
            Void.TYPE,
            Typeface::class.java
        )?.let { MethodDescriptor.of(it) }

        // 6. Status output.
        val modernPlugin = panelListSetupMethod != null ||
            previewBuilders.isNotEmpty() ||
            textPanelPreviewMethod != null

        report(
            ClockFontPluginSymbols.KEY_CONTEXT_BUILDERS,
            contextBuilders.isNotEmpty(),
            "no (Context,String,int,int)->Typeface method"
        )
        report(
            ClockFontPluginSymbols.KEY_ASSET_BUILDERS,
            assetBuilders.isNotEmpty(),
            "no (AssetManager,int,String)->Typeface method"
        )
        report(
            ClockFontPluginSymbols.KEY_CLOCK_CONTAINER_BUILD_TYPEFACE,
            clockContainerBuild != null,
            "no ClockContainer Typeface builder"
        )
        report(
            ClockFontPluginSymbols.KEY_PREVIEW_TUNABLE,
            previewTunableChecks.isNotEmpty(),
            "no (String)->boolean tunable check"
        )
        report(
            ClockFontPluginSymbols.KEY_FONT_TYPE_CHECKS,
            fontTypeChecks.isNotEmpty(),
            "no (String)->boolean font type check"
        )
        report(
            ClockFontPluginSymbols.KEY_PANEL_CLASS,
            panelClass != null,
            "class $PANEL_CLASS missing"
        )
        report(
            ClockFontPluginSymbols.KEY_PANEL_SET_SEEK_BAR_ENABLE,
            panelSetSeekBarEnable != null,
            "setSeekBarEnable missing"
        )
        report(
            ClockFontPluginSymbols.KEY_PANEL_SET_FONT_LISTENER,
            panelSetOnFontListListener != null,
            "setOnFontListListener missing"
        )
        report(
            ClockFontPluginSymbols.KEY_PANEL_FONT_LISTENER,
            panelFontListenerInterface != null,
            "font listener interface missing"
        )
        report(
            ClockFontPluginSymbols.KEY_PANEL_ON_ITEM_SELECT,
            panelFontListenerOnItemSelect != null,
            "font listener selection method missing"
        )
        report(
            ClockFontPluginSymbols.KEY_CLOCK_LAYOUT_PANEL_CLASS,
            layoutPanelClass != null,
            "class $CLOCK_LAYOUT_PANEL missing"
        )
        report(
            ClockFontPluginSymbols.KEY_CLOCK_LAYOUT_GET_TYPEFACE,
            layoutPanelGetTarget != null,
            "getTargetTypeFace missing"
        )
        report(
            ClockFontPluginSymbols.KEY_CLOCK_LAYOUT_FONT_FAMILY,
            layoutPanelFontFamilyGetter != null || layoutPanelFontFamilyField != null,
            "font family accessor missing"
        )
        if (modernPlugin) {
            report(
                ClockFontPluginSymbols.KEY_PREVIEW_BUILDERS,
                previewBuilders.isNotEmpty(),
                "no (Context,int,String)->Typeface method"
            )
            report(
                ClockFontPluginSymbols.KEY_PANEL_LIST_SETUP,
                panelListSetupMethod != null && panelListSetupOwnerField != null,
                "panel font list setup missing"
            )
            report(
                ClockFontPluginSymbols.KEY_TEXT_PANEL_PREVIEW,
                textPanelPreviewMethod != null,
                "text panel preview missing"
            )
        } else {
            report(
                ClockFontPluginSymbols.KEY_LEGACY_PANEL_SET_FONT_DATA,
                legacyPanelSetFontData != null,
                "setFontData missing"
            )
            report(
                ClockFontPluginSymbols.KEY_LEGACY_PANEL_SET_FONT_SELECTED,
                legacyPanelSetFontSelected != null,
                "setFontSelected missing"
            )
            report(
                ClockFontPluginSymbols.KEY_LEGACY_KSTYLE_GET_CLOCK_NUM_FONT,
                legacyKStyle != null,
                "KStyleUtil.getClockNumFont missing"
            )
        }
        report(
            ClockFontPluginSymbols.KEY_GALLERY_SET_FONT_STYLE,
            gallerySetFontStyleMethods.isNotEmpty(),
            "gallery view font style method missing"
        )
        report(
            ClockFontPluginSymbols.KEY_GALLERY_OLD_VIEW_CLASS,
            oldViewClassObj != null,
            "class $GALLERY_OLD_VIEW missing"
        )
        report(
            ClockFontPluginSymbols.KEY_GALLERY_STATE_CLASS,
            galleryStateClass != null,
            "gallery state class missing"
        )
        report(
            ClockFontPluginSymbols.KEY_GALLERY_CONFIG_ACCESSOR,
            galleryStateConfigGetter != null || galleryStateConfigField != null,
            "gallery state config accessor missing"
        )
        report(
            ClockFontPluginSymbols.KEY_GALLERY_STYLE_TYPE_ACCESSOR,
            galleryStateStyleGetter != null || galleryStateStyleField != null,
            "gallery style type accessor missing"
        )
        report(
            ClockFontPluginSymbols.KEY_GALLERY_TIME_FAMILY,
            galleryTimeFamilyGetter != null,
            "getTimeFamilyName missing"
        )
        report(
            ClockFontPluginSymbols.KEY_GALLERY_TIME_FONT_WEIGHT,
            galleryTimeFontWeightGetter != null,
            "getTimeFontWeight missing"
        )
        report(
            ClockFontPluginSymbols.KEY_CLOCK_TIME_VIEW_CLASS,
            clockTimeViewClassObj != null,
            "class $CLOCK_TIME_VIEW missing"
        )
        report(
            ClockFontPluginSymbols.KEY_CLOCK_TIME_VIEW_SET_FONT_HEIGHT,
            clockTimeViewSetFontHeight != null,
            "ClockTimeView.setFontHeight missing"
        )
        report(
            ClockFontPluginSymbols.KEY_CLOCK_TIME_VIEW_SET_EXPECTED_FONT_HEIGHT,
            clockTimeViewSetExpected != null,
            "ClockTimeView.setExpectedFontHeight missing"
        )
        report(
            ClockFontPluginSymbols.KEY_CLOCK_TIME_VIEW_GET_FONT_HEIGHT,
            clockTimeViewGetFontHeight != null,
            "ClockTimeView.getFontHeight missing"
        )
        report(
            ClockFontPluginSymbols.KEY_CLOCK_TIME_VIEW_GET_FAMILY,
            clockTimeViewGetFamily != null,
            "ClockTimeView.getConfigFamilyName missing"
        )
        report(
            ClockFontPluginSymbols.KEY_CLOCK_TIME_VIEW_GET_DIGITAL_VIEWS,
            clockTimeViewGetDigitalViews != null,
            "ClockTimeView.getDigitalTimeViews missing"
        )
        report(
            ClockFontPluginSymbols.KEY_DIGITAL_TIME_VIEW_GET_VISIBLE,
            digitalTimeViewGetVisible != null,
            "DigitalTimeView.getVisibleTextView missing"
        )
        report(
            ClockFontPluginSymbols.KEY_DIGITAL_TIME_VIEW_APPLY,
            digitalTimeViewApply != null,
            "DigitalTimeView apply typeface method missing"
        )
        report(
            ClockFontPluginSymbols.KEY_DIGITAL_TIME_VIEW_MEASURED_HEIGHT_FIELD,
            digitalMeasuredHeightField != null,
            "DigitalTimeView measured height field missing"
        )
        report(
            ClockFontPluginSymbols.KEY_DIGITAL_TIME_VIEW_SET_LAYOUT_TYPEFACE_OVERRIDE,
            digitalSetLayoutTypefaceOverride != null,
            "DigitalTimeView layout typeface override setter missing"
        )

        return ClockFontPluginSymbols(
            ruleVersion = PLUGIN_RULE_VERSION,
            hostFingerprint = fingerprint,
            contextTypefaceBuilders = contextBuilders,
            previewTypefaceBuilders = previewBuilders,
            assetTypefaceBuilders = assetBuilders,
            clockContainerBuildTypeface = clockContainerBuild,
            previewTunableChecks = previewTunableChecks,
            fontTypeChecks = fontTypeChecks,
            panelClass = panelClass,
            panelSetSeekBarEnable = panelSetSeekBarEnable,
            panelSetOnFontListListener = panelSetOnFontListListener,
            panelFontListenerInterface = panelFontListenerInterface,
            panelFontListenerOnItemSelect = panelFontListenerOnItemSelect,
            panelListSetupMethod = panelListSetupMethod,
            panelListSetupOwnerField = panelListSetupOwnerField,
            legacyPanelSetFontData = legacyPanelSetFontData,
            legacyPanelSetFontSelected = legacyPanelSetFontSelected,
            legacyKStyleGetClockNumFont = legacyKStyle,
            clockLayoutPanelClass = layoutPanelClass,
            clockLayoutPanelGetTargetTypeFace = layoutPanelGetTarget?.let {
                MethodDescriptor.of(it)
            },
            clockLayoutPanelFontFamilyGetter = layoutPanelFontFamilyGetter?.let {
                MethodDescriptor.of(it)
            },
            clockLayoutPanelFontFamilyField = layoutPanelFontFamilyField?.let {
                FieldDescriptor.of(it)
            },
            textPanelPreviewMethod = textPanelPreviewMethod,
            gallerySetFontStyleMethods = gallerySetFontStyleMethods,
            galleryOldViewClass = oldViewClassObj?.let { ClassDescriptor(it.name) },
            galleryStateClass = galleryStateClass,
            galleryStateConfigField = galleryStateConfigField?.let { FieldDescriptor.of(it) },
            galleryStateConfigGetter = galleryStateConfigGetter?.let {
                MethodDescriptor.of(it)
            },
            galleryStateStyleTypeField = galleryStateStyleField?.let { FieldDescriptor.of(it) },
            galleryStateStyleTypeGetter = galleryStateStyleGetter?.let {
                MethodDescriptor.of(it)
            },
            galleryGetTimeFamilyName = galleryTimeFamilyGetter?.let {
                MethodDescriptor.of(it)
            },
            galleryGetTimeFontWeight = galleryTimeFontWeightGetter?.let {
                MethodDescriptor.of(it)
            },
            galleryCreateNewTypeface = galleryLegacyCreate,
            clockTimeViewClass = clockTimeViewClass,
            clockTimeViewSetFontHeight = clockTimeViewSetFontHeight,
            clockTimeViewSetExpectedFontHeight = clockTimeViewSetExpected,
            clockTimeViewGetFontHeight = clockTimeViewGetFontHeight,
            clockTimeViewGetConfigFamilyName = clockTimeViewGetFamily,
            clockTimeViewGetDigitalTimeViews = clockTimeViewGetDigitalViews,
            digitalTimeViewGetVisibleTextView = digitalTimeViewGetVisible,
            digitalTimeViewApplyMethod = digitalTimeViewApply,
            digitalTimeViewMeasuredHeightField = digitalMeasuredHeightField,
            digitalTimeViewSetLayoutTypefaceOverride = digitalSetLayoutTypefaceOverride,
            statusMap = states,
            scanErrors = errors
        )
    }

    private fun locateWithDexKit(bridge: DexKitBridge): DexLocated {
        fun isPluginClass(rawName: String): Boolean {
            val name = normalizeClassName(rawName)
            return !name.startsWith("android.") &&
                !name.startsWith("androidx.") &&
                !name.startsWith("com.google.") &&
                !name.startsWith("com.itos.") &&
                !name.startsWith("com.coui.") &&
                !name.startsWith("com.bumptech.") &&
                !name.startsWith("com.airbnb.") &&
                !name.startsWith("kotlin.") &&
                !name.startsWith("kotlinx.") &&
                !name.startsWith("org.jetbrains.") &&
                !name.startsWith("org.json.") &&
                !name.startsWith("java.") &&
                !name.startsWith("javax.")
        }

        fun MethodData.toDescriptor(): MethodDescriptor = MethodDescriptor(
            className = normalizeClassName(className),
            methodName = name,
            returnType = normalizeTypeName(returnTypeName),
            parameterTypes = paramTypeNames.map(::normalizeTypeName)
        )

        val typefaceMethods = bridge.findMethod {
            matcher { returnType("android.graphics.Typeface") }
        }.filter { isPluginClass(it.className) }

        val contextBuilders = typefaceMethods.filter { method ->
            method.paramTypeNames.map(::normalizeTypeName) ==
                listOf("android.content.Context", "java.lang.String", "int", "int")
        }.map { it.toDescriptor() }.distinct()

        val previewBuilders = typefaceMethods.filter { method ->
            method.paramTypeNames.map(::normalizeTypeName) ==
                listOf("android.content.Context", "int", "java.lang.String")
        }.map { it.toDescriptor() }.distinct()

        val assetBuilders = typefaceMethods.filter { method ->
            method.paramTypeNames.map(::normalizeTypeName) ==
                listOf("android.content.res.AssetManager", "int", "java.lang.String")
        }.map { it.toDescriptor() }.distinct()

        val tunableCandidates = bridge.findMethod {
            matcher {
                paramTypes("java.lang.String")
                returnType("boolean")
                usingStrings("OPPODigit00.ttf")
            }
        }.filter { method ->
            isPluginClass(method.className) && run {
                val values = runCatching { method.usingStrings }.getOrDefault(emptyList())
                values.any { it.contains("OPPOSans4.0No.ttf") } &&
                    values.any { it.contains("OPPOSerif.ttf") } &&
                    values.any { it.contains("OPPODigit00.ttf") }
            }
        }
        val previewTunable = mutableListOf<MethodDescriptor>()
        val fontTypeChecks = mutableListOf<MethodDescriptor>()
        tunableCandidates.forEach { method ->
            val calledByContainer = runCatching {
                method.callers.any { normalizeClassName(it.className) == CLOCK_CONTAINER }
            }.getOrDefault(false)
            if (calledByContainer) {
                previewTunable += method.toDescriptor()
            } else {
                fontTypeChecks += method.toDescriptor()
            }
        }

        val panelSetupCandidates = bridge.findMethod {
            matcher { usingStrings("formatTimeFontPreviewText: invalid content=") }
        }.filter { method ->
            isPluginClass(method.className) &&
                Modifier.isStatic(method.modifiers) &&
                method.paramCount == 11 &&
                method.paramTypeNames.getOrNull(4) == "java.lang.String[]" &&
                normalizeTypeName(method.returnTypeName) == "void"
        }
        val panelListSetupMethod = panelSetupCandidates.singleOrNull()?.toDescriptor()

        val setExpectedCandidates = bridge.findMethod {
            matcher { usingStrings("setExpectedFontHeight: clamp") }
        }.filter { method ->
            isPluginClass(method.className) &&
                normalizeTypeName(method.returnTypeName) == "void" &&
                method.paramTypeNames.map(::normalizeTypeName) == listOf("int", "boolean")
        }
        val clockTimeViewSetExpected = setExpectedCandidates.singleOrNull()?.toDescriptor()

        val digitalApplyCandidates = bridge.findMethod {
            matcher {
                declaredClass(DIGITAL_TIME_VIEW)
                returnType("void")
                paramTypes(
                    DIGITAL_TIME_VIEW,
                    "java.lang.String",
                    "int",
                    "int",
                    "android.graphics.Typeface",
                    "boolean",
                    "boolean",
                    "int"
                )
            }
        }.filter { method ->
            Modifier.isStatic(method.modifiers) &&
                normalizeClassName(method.className) == DIGITAL_TIME_VIEW
        }
        val digitalMeasuredHeightField = digitalApplyCandidates.singleOrNull()?.let { apply ->
            runCatching {
                apply.usingFields
                    .filter { used ->
                        used.usingType == FieldUsingType.Write &&
                            normalizeClassName(used.field.className) == DIGITAL_TIME_VIEW &&
                            used.field.typeName == "int"
                    }
                    .map { it.field }
                    .distinctBy { it.descriptor }
                    .singleOrNull()
            }.getOrNull()
        }?.let { field ->
            FieldDescriptor(
                className = normalizeClassName(field.className),
                fieldName = field.name,
                fieldType = field.typeName
            )
        }

        return DexLocated(
            contextBuilders = contextBuilders,
            previewBuilders = previewBuilders,
            assetBuilders = assetBuilders,
            previewTunableChecks = previewTunable.distinct(),
            fontTypeChecks = fontTypeChecks.distinct(),
            panelListSetupMethod = panelListSetupMethod,
            clockTimeViewSetExpectedFontHeight = clockTimeViewSetExpected,
            digitalTimeViewMeasuredHeightField = digitalMeasuredHeightField
        )
    }

    private fun normalizeClassName(raw: String): String {
        var name = raw.trim()
        if (name.startsWith("L") && name.endsWith(";")) {
            name = name.substring(1, name.length - 1)
        }
        return name.replace('/', '.')
    }

    private fun normalizeTypeName(raw: String): String {
        val name = raw.trim()
        if (name.endsWith("[]")) {
            val component = normalizeTypeName(name.substring(0, name.length - 2))
            return "[" + arrayElementDescriptor(component)
        }
        if (name.startsWith("[")) {
            return name.replace('/', '.')
        }
        if (name.length == 1) {
            return when (name) {
                "V" -> "void"
                "Z" -> "boolean"
                "B" -> "byte"
                "S" -> "short"
                "I" -> "int"
                "J" -> "long"
                "F" -> "float"
                "D" -> "double"
                "C" -> "char"
                else -> name
            }
        }
        if (name.startsWith("L") && name.endsWith(";")) {
            return name.substring(1, name.length - 1).replace('/', '.')
        }
        return name.replace('/', '.')
    }

    private fun arrayElementDescriptor(component: String): String = when (component) {
        "boolean" -> "Z"
        "byte" -> "B"
        "short" -> "S"
        "int" -> "I"
        "long" -> "J"
        "float" -> "F"
        "double" -> "D"
        "char" -> "C"
        else -> "L$component;"
    }

    private fun verifyPluginCached(
        symbols: ClockFontPluginSymbols,
        loader: ClassLoader,
        includePanel: Boolean
    ): Boolean {
        if (!symbols.canRender) return false
        if (includePanel && !symbols.canPanel) return false

        fun methods(list: List<MethodDescriptor>): Boolean =
            list.all { it.restore(loader) != null }
        fun method(descriptor: MethodDescriptor?): Boolean =
            descriptor == null || descriptor.restore(loader) != null
        fun clazz(descriptor: ClassDescriptor?): Boolean =
            descriptor == null || descriptor.restore(loader) != null
        fun field(descriptor: FieldDescriptor?): Boolean =
            descriptor == null || descriptor.restore(loader) != null

        return methods(symbols.contextTypefaceBuilders) &&
            methods(symbols.previewTypefaceBuilders) &&
            methods(symbols.assetTypefaceBuilders) &&
            method(symbols.clockContainerBuildTypeface) &&
            methods(symbols.previewTunableChecks) &&
            methods(symbols.fontTypeChecks) &&
            clazz(symbols.panelClass) &&
            method(symbols.panelSetSeekBarEnable) &&
            method(symbols.panelSetOnFontListListener) &&
            clazz(symbols.panelFontListenerInterface) &&
            method(symbols.panelFontListenerOnItemSelect) &&
            method(symbols.panelListSetupMethod) &&
            field(symbols.panelListSetupOwnerField) &&
            method(symbols.legacyPanelSetFontData) &&
            method(symbols.legacyPanelSetFontSelected) &&
            method(symbols.legacyKStyleGetClockNumFont) &&
            clazz(symbols.clockLayoutPanelClass) &&
            method(symbols.clockLayoutPanelGetTargetTypeFace) &&
            method(symbols.clockLayoutPanelFontFamilyGetter) &&
            field(symbols.clockLayoutPanelFontFamilyField) &&
            method(symbols.textPanelPreviewMethod) &&
            methods(symbols.gallerySetFontStyleMethods) &&
            clazz(symbols.galleryOldViewClass) &&
            clazz(symbols.galleryStateClass) &&
            field(symbols.galleryStateConfigField) &&
            method(symbols.galleryStateConfigGetter) &&
            field(symbols.galleryStateStyleTypeField) &&
            method(symbols.galleryStateStyleTypeGetter) &&
            method(symbols.galleryGetTimeFamilyName) &&
            method(symbols.galleryGetTimeFontWeight) &&
            method(symbols.galleryCreateNewTypeface) &&
            clazz(symbols.clockTimeViewClass) &&
            method(symbols.clockTimeViewSetFontHeight) &&
            method(symbols.clockTimeViewSetExpectedFontHeight) &&
            method(symbols.clockTimeViewGetFontHeight) &&
            method(symbols.clockTimeViewGetConfigFamilyName) &&
            method(symbols.clockTimeViewGetDigitalTimeViews) &&
            method(symbols.digitalTimeViewGetVisibleTextView) &&
            method(symbols.digitalTimeViewApplyMethod) &&
            field(symbols.digitalTimeViewMeasuredHeightField)
    }

    // SystemUI symbols.

    fun resolveSystem(
        module: XposedModule,
        context: Context?,
        loader: ClassLoader,
        apkPath: String?
    ): ClockFontSystemSymbols {
        val fingerprint = fingerprintOf(apkPath)
        val cache = AntiTearingCache(
            context,
            SYSTEM_CACHE_PREFS,
            SYSTEM_RULE_VERSION,
            tag = TAG
        )

        if (fingerprint.isNotBlank()) {
            val payload = cache.read(fingerprint)
            val cached = payload?.let {
                runCatching { ClockFontSystemSymbols.fromCachePayload(it) }.getOrNull()
            }
            if (cached != null && verifySystemCached(cached, loader)) {
                module.log(
                    Log.INFO,
                    TAG,
                    "HookPoint[clockfont_system_symbols] state=FOUND source=cache"
                )
                return cached
            }
            if (payload != null) {
                module.log(Log.WARN, TAG, "clockfont system symbol cache verification failed; rescanning")
            }
        }

        val symbols = scanSystem(loader, fingerprint)
        logStates(module, "clockfont_system_symbols", symbols.statusMap, symbols.scanErrors)

        if (fingerprint.isNotBlank() && symbols.canApplyClocks) {
            if (cache.write(symbols.toCachePayload(fingerprint))) {
                module.log(
                    Log.INFO,
                    TAG,
                    "persisted clockfont system symbols (ruleVersion=$SYSTEM_RULE_VERSION)"
                )
            }
        }
        return symbols
    }

    private fun scanSystem(loader: ClassLoader, fingerprint: String): ClockFontSystemSymbols {
        val scan = ScanContext(loader)

        fun loadClass(name: String): Class<*>? = scan.loadClass(name)

        fun report(key: String, found: Boolean, detail: String) =
            scan.report(key, found, detail)

        fun methodPoint(
            key: String,
            clazz: Class<*>?,
            name: String,
            returnType: Class<*>?,
            vararg params: Class<*>
        ): MethodDescriptor? = scanMethod(scan, key, clazz, name, returnType, *params)

        val clockClass = loadClass(SYSTEM_CLOCK)
        val clockDesc = clockClass?.let { ClassDescriptor(it.name) }
        report(ClockFontSystemSymbols.KEY_CLOCK_CLASS, clockClass != null, "class $SYSTEM_CLOCK missing")

        val setTypeface = methodPoint(
            ClockFontSystemSymbols.KEY_CLOCK_SET_TYPEFACE,
            clockClass,
            "setTypeface",
            java.lang.Void.TYPE,
            Typeface::class.java
        )
        val updateClock = methodPoint(
            ClockFontSystemSymbols.KEY_CLOCK_UPDATE,
            clockClass,
            "updateClock",
            java.lang.Void.TYPE
        )

        val ctor = clockClass?.let {
            findConstructor(it, Context::class.java, AttributeSet::class.java, Integer.TYPE)
        }?.let { ConstructorDescriptor.of(it) }
        report(ClockFontSystemSymbols.KEY_CLOCK_CTOR, ctor != null, "constructor signature missing")

        val statClock = loadClass(STAT_CLOCK)
        val statClockDesc = statClock?.let { ClassDescriptor(it.name) }
        report(ClockFontSystemSymbols.KEY_STAT_CLOCK_CLASS, statClock != null, "class $STAT_CLOCK missing")

        val simpleQsClock = loadClass(SIMPLE_QS_CLOCK)
        val simpleQsDesc = simpleQsClock?.let { ClassDescriptor(it.name) }
        report(
            ClockFontSystemSymbols.KEY_SIMPLE_QS_CLOCK_CLASS,
            simpleQsClock != null,
            "class $SIMPLE_QS_CLOCK missing"
        )

        val keyguardStatClock = loadClass(KEYGUARD_STAT_CLOCK)
        val keyguardStatDesc = keyguardStatClock?.let { ClassDescriptor(it.name) }
        report(
            ClockFontSystemSymbols.KEY_KEYGUARD_STAT_CLOCK_CLASS,
            keyguardStatClock != null,
            "class $KEYGUARD_STAT_CLOCK missing"
        )

        val styleRecordClass = loadClass(STYLE_RECORD)
        val styleRecordDesc = styleRecordClass?.let { ClassDescriptor(it.name) }
        report(
            ClockFontSystemSymbols.KEY_STYLE_RECORD_CLASS,
            styleRecordClass != null,
            "class $STYLE_RECORD missing"
        )

        val instanceField = runCatching { styleRecordClass?.declaredFields }
            .getOrNull()
            .orEmpty()
            .firstOrNull { it.name == "INSTANCE" && it.type == styleRecordClass }
        val instanceDesc = instanceField?.let { FieldDescriptor.of(it) }
        report(
            ClockFontSystemSymbols.KEY_STYLE_RECORD_INSTANCE,
            instanceField != null,
            "field INSTANCE missing"
        )

        val configGetter = findMethodIncludingInherited(styleRecordClass, "getClockStyleConfig", null)
        val configGetterDesc = configGetter?.let { MethodDescriptor.of(it) }
        report(
            ClockFontSystemSymbols.KEY_STYLE_CONFIG_GETTER,
            configGetter != null,
            "getClockStyleConfig missing"
        )

        val familyGetter = findMethodIncludingInherited(
            configGetter?.returnType,
            "getTimeFamilyName",
            String::class.java
        )
        val familyGetterDesc = familyGetter?.let { MethodDescriptor.of(it) }
        report(
            ClockFontSystemSymbols.KEY_TIME_FAMILY_GETTER,
            familyGetter != null,
            "getTimeFamilyName missing"
        )

        // Both recorders take the style-data JSON as their first argument; unrelated overloads of
        // the same names do not.
        val styleChangeMethods = runCatching { styleRecordClass?.declaredMethods }
            .getOrNull()
            .orEmpty()
            .filter {
                it.name in STYLE_CHANGE_METHOD_NAMES &&
                    it.parameterTypes.firstOrNull() == String::class.java
            }
            .map { MethodDescriptor.of(it) }
        report(
            ClockFontSystemSymbols.KEY_STYLE_CHANGE_METHODS,
            styleChangeMethods.isNotEmpty(),
            "style change methods missing"
        )

        val deepController = loadClass(DEEP_SCENERY_CONTROLLER)
        val deepControllerDesc = deepController?.let { ClassDescriptor(it.name) }
        report(
            ClockFontSystemSymbols.KEY_DEEP_SCENERY_CONTROLLER_CLASS,
            deepController != null,
            "class $DEEP_SCENERY_CONTROLLER missing"
        )
        val deepAddMethod = deepController?.declaredMethods?.firstOrNull { method ->
            Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0] == deepController &&
                method.name.contains("addDeepSceneryImageView")
        }
        val deepAddDesc = deepAddMethod?.let { MethodDescriptor.of(it) }
        report(
            ClockFontSystemSymbols.KEY_DEEP_SCENERY_ADD_VIEW,
            deepAddMethod != null,
            "addDeepSceneryImageView missing"
        )
        val deepField = deepController?.declaredFields?.firstOrNull {
            it.name == "deepSceneryView" && it.type == ImageView::class.java
        } ?: deepController?.declaredFields?.filter {
            it.type == ImageView::class.java
        }?.singleOrNull()
        val deepFieldDesc = deepField?.let { FieldDescriptor.of(it) }
        report(
            ClockFontSystemSymbols.KEY_DEEP_SCENERY_VIEW_FIELD,
            deepField != null,
            "deepSceneryView field missing"
        )

        return ClockFontSystemSymbols(
            ruleVersion = SYSTEM_RULE_VERSION,
            hostFingerprint = fingerprint,
            clockClass = clockDesc,
            clockSetTypeface = setTypeface,
            clockConstructor = ctor,
            clockUpdateClock = updateClock,
            statClockClass = statClockDesc,
            simpleQsClockClass = simpleQsDesc,
            keyguardStatusBarClockClass = keyguardStatDesc,
            styleRecordClass = styleRecordDesc,
            styleRecordInstance = instanceDesc,
            styleConfigGetter = configGetterDesc,
            timeFamilyNameGetter = familyGetterDesc,
            styleChangeMethods = styleChangeMethods,
            deepSceneryControllerClass = deepControllerDesc,
            deepSceneryAddViewMethod = deepAddDesc,
            deepSceneryViewField = deepFieldDesc,
            statusMap = scan.states,
            scanErrors = scan.errors
        )
    }

    private fun verifySystemCached(
        symbols: ClockFontSystemSymbols,
        loader: ClassLoader
    ): Boolean {
        if (!symbols.canApplyClocks) return false
        if (symbols.clockClass?.restore(loader) == null) return false
        if (symbols.clockSetTypeface?.restore(loader) == null) return false
        return true
    }

    // Reflection helpers.

    private class ScanContext(val loader: ClassLoader) {
        val states = mutableMapOf<String, HookPointState>()
        val errors = mutableListOf<String>()

        fun loadClass(name: String): Class<*>? =
            runCatching { loader.loadClass(name) }.getOrNull()

        fun report(key: String, found: Boolean, detail: String) {
            states[key] = if (found) HookPointState.FOUND else HookPointState.MISSING
            if (!found) errors += "$key: $detail"
        }
    }

    private fun scanMethod(
        scan: ScanContext,
        key: String,
        clazz: Class<*>?,
        name: String,
        returnType: Class<*>?,
        vararg params: Class<*>
    ): MethodDescriptor? {
        if (clazz == null) {
            scan.report(key, false, "class missing")
            return null
        }
        val method = findDeclaredMethod(clazz, name, returnType, *params)
        scan.report(key, method != null, "$name signature missing")
        return method?.let { MethodDescriptor.of(it) }
    }

    /** Finds a declared method with an exact signature. */
    private fun findDeclaredMethod(
        clazz: Class<*>?,
        name: String,
        returnType: Class<*>?,
        vararg params: Class<*>
    ): Method? {
        if (clazz == null) return null
        return runCatching { clazz.declaredMethods }.getOrNull().orEmpty()
            .firstOrNull {
                it.name == name &&
                    it.parameterTypes.size == params.size &&
                    params.indices.all { index -> sameType(it.parameterTypes[index], params[index]) } &&
                    returnMatches(it.returnType, returnType)
            }
    }

    /** Finds a declared or inherited public method. */
    private fun findMethodIncludingInherited(
        clazz: Class<*>?,
        name: String,
        returnType: Class<*>?,
        vararg params: Class<*>
    ): Method? {
        if (clazz == null) return null
        findDeclaredMethod(clazz, name, returnType, *params)?.let { return it }
        return runCatching { clazz.getMethod(name, *params) }.getOrNull()
            ?.takeIf { returnMatches(it.returnType, returnType) }
    }

    private fun findConstructor(
        clazz: Class<*>,
        vararg params: Class<*>
    ): java.lang.reflect.Constructor<*>? =
        runCatching { clazz.declaredConstructors }.getOrNull().orEmpty().firstOrNull {
            it.parameterTypes.size == params.size &&
                params.indices.all { index -> sameType(it.parameterTypes[index], params[index]) }
        }

    private fun returnMatches(actual: Class<*>, expected: Class<*>?): Boolean =
        expected == null || sameType(actual, expected)

    /** Compares primitive and wrapper types. */
    private fun sameType(actual: Class<*>, expected: Class<*>): Boolean {
        if (actual == expected) return true
        return wrapperOf(actual) == wrapperOf(expected)
    }

    private fun wrapperOf(type: Class<*>): Class<*>? = when (type) {
        Boolean::class.javaPrimitiveType -> Boolean::class.javaObjectType
        Byte::class.javaPrimitiveType -> Byte::class.javaObjectType
        Char::class.javaPrimitiveType -> Char::class.javaObjectType
        Short::class.javaPrimitiveType -> Short::class.javaObjectType
        Int::class.javaPrimitiveType -> Int::class.javaObjectType
        Long::class.javaPrimitiveType -> Long::class.javaObjectType
        Float::class.javaPrimitiveType -> Float::class.javaObjectType
        Double::class.javaPrimitiveType -> Double::class.javaObjectType
        else -> type
    }

    // Fingerprint and logging.

    private fun pluginFingerprint(pluginContext: Context): String {
        val path = runCatching { pluginContext.applicationInfo.sourceDir }.getOrNull()
        return fingerprintOf(path)
    }

    private fun fingerprintOf(path: String?): String {
        if (path.isNullOrBlank()) return ""
        val file = File(path)
        return if (file.exists()) {
            AntiTearingCache.fingerprintOf(file.absolutePath, file.lastModified(), file.length())
        } else {
            path
        }
    }

    private fun logStates(
        module: XposedModule,
        summaryKey: String,
        states: Map<String, HookPointState>,
        errors: List<String>
    ) {
        val missing = states.filterValues { it != HookPointState.FOUND }.keys.toList()
        val ok = missing.isEmpty() && errors.isEmpty()
        val summary = buildString {
            append("HookPoint[").append(summaryKey).append("] state=")
            append(if (ok) "FOUND" else "MISSING")
            append(" found=").append(states.size - missing.size)
            append(" missing=").append(missing.size)
            if (missing.isNotEmpty()) {
                append(" missingPoints=").append(missing.joinToString(","))
            }
        }
        module.log(if (ok) Log.INFO else Log.WARN, TAG, summary)
        if (errors.isNotEmpty()) {
            module.log(Log.WARN, TAG, "$summaryKey scan errors: ${errors.joinToString("; ")}")
        }
    }
}
