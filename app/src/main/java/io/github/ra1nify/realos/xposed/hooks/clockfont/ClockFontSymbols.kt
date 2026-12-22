package io.github.ra1nify.realos.xposed.hooks.clockfont

import io.github.ra1nify.realos.xposed.symbol.AntiTearingCache
import io.github.ra1nify.realos.xposed.symbol.ClassDescriptor
import io.github.ra1nify.realos.xposed.symbol.ClassSymbol
import io.github.ra1nify.realos.xposed.symbol.ConstructorDescriptor
import io.github.ra1nify.realos.xposed.symbol.ConstructorSymbol
import io.github.ra1nify.realos.xposed.symbol.FieldDescriptor
import io.github.ra1nify.realos.xposed.symbol.FieldSymbol
import io.github.ra1nify.realos.xposed.symbol.HookPointState
import io.github.ra1nify.realos.xposed.symbol.MethodDescriptor
import io.github.ra1nify.realos.xposed.symbol.MethodSymbol
import io.github.ra1nify.realos.xposed.symbol.SymbolDescriptor

/** Resolved symbols for the personality clock plugin. */
data class ClockFontPluginSymbols(
    val ruleVersion: Int = 0,
    val hostFingerprint: String = "",

    // Typeface builders.
    val contextTypefaceBuilders: List<MethodDescriptor> = emptyList(),
    val previewTypefaceBuilders: List<MethodDescriptor> = emptyList(),
    val assetTypefaceBuilders: List<MethodDescriptor> = emptyList(),
    val clockContainerBuildTypeface: MethodDescriptor? = null,

    // Font style checks: (String) -> boolean.
    val previewTunableChecks: List<MethodDescriptor> = emptyList(),
    val fontTypeChecks: List<MethodDescriptor> = emptyList(),

    // Font setting panel.
    val panelClass: ClassDescriptor? = null,
    val panelSetSeekBarEnable: MethodDescriptor? = null,
    val panelSetOnFontListListener: MethodDescriptor? = null,
    val panelFontListenerInterface: ClassDescriptor? = null,
    val panelFontListenerOnItemSelect: MethodDescriptor? = null,
    val panelListSetupMethod: MethodDescriptor? = null,
    val panelListSetupOwnerField: FieldDescriptor? = null,
    val legacyPanelSetFontData: MethodDescriptor? = null,
    val legacyPanelSetFontSelected: MethodDescriptor? = null,
    val legacyKStyleGetClockNumFont: MethodDescriptor? = null,

    // Clock layout selection panel.
    val clockLayoutPanelClass: ClassDescriptor? = null,
    val clockLayoutPanelGetTargetTypeFace: MethodDescriptor? = null,
    val clockLayoutPanelFontFamilyGetter: MethodDescriptor? = null,
    val clockLayoutPanelFontFamilyField: FieldDescriptor? = null,

    // Text clock style selection panel preview.
    val textPanelPreviewMethod: MethodDescriptor? = null,

    // Gallery single-clock views.
    val gallerySetFontStyleMethods: List<MethodDescriptor> = emptyList(),
    val galleryOldViewClass: ClassDescriptor? = null,
    val galleryStateClass: ClassDescriptor? = null,
    val galleryStateConfigField: FieldDescriptor? = null,
    val galleryStateConfigGetter: MethodDescriptor? = null,
    val galleryStateStyleTypeField: FieldDescriptor? = null,
    val galleryStateStyleTypeGetter: MethodDescriptor? = null,
    val galleryGetTimeFamilyName: MethodDescriptor? = null,
    val galleryGetTimeFontWeight: MethodDescriptor? = null,
    val galleryCreateNewTypeface: MethodDescriptor? = null,

    val statusMap: Map<String, HookPointState> = emptyMap(),
    val scanErrors: List<String> = emptyList()
) {

    /** Render contract. */
    val canRender: Boolean
        get() = contextTypefaceBuilders.isNotEmpty()

    /** Panel contract. */
    val canPanel: Boolean
        get() = panelClass != null &&
            panelSetSeekBarEnable != null &&
            panelSetOnFontListListener != null &&
            panelFontListenerInterface != null &&
            panelFontListenerOnItemSelect != null &&
            (
                (panelListSetupMethod != null && panelListSetupOwnerField != null) ||
                    (legacyPanelSetFontData != null && legacyPanelSetFontSelected != null)
                )

    fun toCachePayload(fingerprint: String): AntiTearingCache.CachePayload =
        AntiTearingCache.CachePayload(
            fingerprint = fingerprint,
            ruleVersion = ruleVersion,
            symbols = buildMap<String, SymbolDescriptor> {
                contextTypefaceBuilders.forEachIndexed { index, method ->
                    put("$KEY_CONTEXT_BUILDERS_PREFIX$index", MethodSymbol(method))
                }
                previewTypefaceBuilders.forEachIndexed { index, method ->
                    put("$KEY_PREVIEW_BUILDERS_PREFIX$index", MethodSymbol(method))
                }
                assetTypefaceBuilders.forEachIndexed { index, method ->
                    put("$KEY_ASSET_BUILDERS_PREFIX$index", MethodSymbol(method))
                }
                clockContainerBuildTypeface?.let {
                    put(KEY_CLOCK_CONTAINER_BUILD_TYPEFACE, MethodSymbol(it))
                }
                previewTunableChecks.forEachIndexed { index, method ->
                    put("$KEY_PREVIEW_TUNABLE_PREFIX$index", MethodSymbol(method))
                }
                fontTypeChecks.forEachIndexed { index, method ->
                    put("$KEY_FONT_TYPE_CHECK_PREFIX$index", MethodSymbol(method))
                }
                panelClass?.let { put(KEY_PANEL_CLASS, ClassSymbol(it)) }
                panelSetSeekBarEnable?.let { put(KEY_PANEL_SET_SEEK_BAR_ENABLE, MethodSymbol(it)) }
                panelSetOnFontListListener?.let {
                    put(KEY_PANEL_SET_FONT_LISTENER, MethodSymbol(it))
                }
                panelFontListenerInterface?.let { put(KEY_PANEL_FONT_LISTENER, ClassSymbol(it)) }
                panelFontListenerOnItemSelect?.let {
                    put(KEY_PANEL_ON_ITEM_SELECT, MethodSymbol(it))
                }
                panelListSetupMethod?.let { put(KEY_PANEL_LIST_SETUP, MethodSymbol(it)) }
                panelListSetupOwnerField?.let { put(KEY_PANEL_LIST_OWNER_FIELD, FieldSymbol(it)) }
                legacyPanelSetFontData?.let {
                    put(KEY_LEGACY_PANEL_SET_FONT_DATA, MethodSymbol(it))
                }
                legacyPanelSetFontSelected?.let {
                    put(KEY_LEGACY_PANEL_SET_FONT_SELECTED, MethodSymbol(it))
                }
                legacyKStyleGetClockNumFont?.let {
                    put(KEY_LEGACY_KSTYLE_GET_CLOCK_NUM_FONT, MethodSymbol(it))
                }
                clockLayoutPanelClass?.let { put(KEY_CLOCK_LAYOUT_PANEL_CLASS, ClassSymbol(it)) }
                clockLayoutPanelGetTargetTypeFace?.let {
                    put(KEY_CLOCK_LAYOUT_GET_TYPEFACE, MethodSymbol(it))
                }
                clockLayoutPanelFontFamilyGetter?.let {
                    put(KEY_CLOCK_LAYOUT_FONT_FAMILY_GETTER, MethodSymbol(it))
                }
                clockLayoutPanelFontFamilyField?.let {
                    put(KEY_CLOCK_LAYOUT_FONT_FAMILY_FIELD, FieldSymbol(it))
                }
                textPanelPreviewMethod?.let {
                    put(KEY_TEXT_PANEL_PREVIEW, MethodSymbol(it))
                }
                gallerySetFontStyleMethods.forEachIndexed { index, method ->
                    put("$GALLERY_SET_FONT_STYLE_PREFIX$index", MethodSymbol(method))
                }
                galleryOldViewClass?.let { put(KEY_GALLERY_OLD_VIEW_CLASS, ClassSymbol(it)) }
                galleryStateClass?.let { put(KEY_GALLERY_STATE_CLASS, ClassSymbol(it)) }
                galleryStateConfigField?.let {
                    put(KEY_GALLERY_STATE_CONFIG_FIELD, FieldSymbol(it))
                }
                galleryStateConfigGetter?.let {
                    put(KEY_GALLERY_STATE_CONFIG_GETTER, MethodSymbol(it))
                }
                galleryStateStyleTypeField?.let {
                    put(KEY_GALLERY_STATE_STYLE_TYPE_FIELD, FieldSymbol(it))
                }
                galleryStateStyleTypeGetter?.let {
                    put(KEY_GALLERY_STATE_STYLE_TYPE_GETTER, MethodSymbol(it))
                }
                galleryGetTimeFamilyName?.let {
                    put(KEY_GALLERY_TIME_FAMILY, MethodSymbol(it))
                }
                galleryGetTimeFontWeight?.let {
                    put(KEY_GALLERY_TIME_FONT_WEIGHT, MethodSymbol(it))
                }
                galleryCreateNewTypeface?.let {
                    put(KEY_GALLERY_CREATE_TYPEFACE, MethodSymbol(it))
                }
            }
        )

    companion object {
        const val KEY_CONTEXT_BUILDERS_PREFIX = "clockfont_plugin_context_builder_"
        const val KEY_PREVIEW_BUILDERS_PREFIX = "clockfont_plugin_preview_builder_"
        const val KEY_ASSET_BUILDERS_PREFIX = "clockfont_plugin_asset_builder_"
        const val KEY_PREVIEW_TUNABLE_PREFIX = "clockfont_plugin_preview_tunable_"
        const val KEY_FONT_TYPE_CHECK_PREFIX = "clockfont_plugin_font_type_check_"
        const val GALLERY_SET_FONT_STYLE_PREFIX = "clockfont_plugin_gallery_set_font_style_"

        const val KEY_CONTEXT_BUILDERS = "clockfont_plugin_font_typeface_builders"
        const val KEY_PREVIEW_BUILDERS = "clockfont_plugin_preview_typeface_builders"
        const val KEY_ASSET_BUILDERS = "clockfont_plugin_asset_typeface_builders"
        const val KEY_CLOCK_CONTAINER_BUILD_TYPEFACE =
            "clockfont_plugin_clock_container_build_typeface"
        const val KEY_PREVIEW_TUNABLE = "clockfont_plugin_preview_tunable_checks"
        const val KEY_FONT_TYPE_CHECKS = "clockfont_plugin_font_type_checks"
        const val KEY_PANEL_CLASS = "clockfont_plugin_panel_class"
        const val KEY_PANEL_SET_SEEK_BAR_ENABLE = "clockfont_plugin_panel_set_seek_bar_enable"
        const val KEY_PANEL_SET_FONT_LISTENER = "clockfont_plugin_panel_set_font_listener"
        const val KEY_PANEL_FONT_LISTENER = "clockfont_plugin_panel_font_listener"
        const val KEY_PANEL_ON_ITEM_SELECT = "clockfont_plugin_panel_on_item_select"
        const val KEY_PANEL_LIST_SETUP = "clockfont_plugin_panel_list_setup"
        const val KEY_PANEL_LIST_OWNER_FIELD = "clockfont_plugin_panel_list_owner_field"
        const val KEY_LEGACY_PANEL_SET_FONT_DATA = "clockfont_plugin_panel_set_font_data"
        const val KEY_LEGACY_PANEL_SET_FONT_SELECTED = "clockfont_plugin_panel_set_font_selected"
        const val KEY_LEGACY_KSTYLE_GET_CLOCK_NUM_FONT =
            "clockfont_plugin_kstyle_get_clock_num_font"
        const val KEY_CLOCK_LAYOUT_PANEL_CLASS = "clockfont_plugin_clock_layout_panel_class"
        const val KEY_CLOCK_LAYOUT_GET_TYPEFACE = "clockfont_plugin_clock_layout_get_typeface"
        const val KEY_CLOCK_LAYOUT_FONT_FAMILY = "clockfont_plugin_clock_layout_font_family"
        const val KEY_CLOCK_LAYOUT_FONT_FAMILY_GETTER =
            "clockfont_plugin_clock_layout_font_family_getter"
        const val KEY_CLOCK_LAYOUT_FONT_FAMILY_FIELD =
            "clockfont_plugin_clock_layout_font_family_field"
        const val KEY_TEXT_PANEL_PREVIEW = "clockfont_plugin_text_panel_preview"
        const val KEY_GALLERY_SET_FONT_STYLE = "clockfont_plugin_gallery_set_font_style"
        const val KEY_GALLERY_OLD_VIEW_CLASS = "clockfont_plugin_gallery_old_view_class"
        const val KEY_GALLERY_STATE_CLASS = "clockfont_plugin_gallery_state_class"
        const val KEY_GALLERY_STATE_CONFIG_FIELD = "clockfont_plugin_gallery_state_config_field"
        const val KEY_GALLERY_STATE_CONFIG_GETTER = "clockfont_plugin_gallery_state_config_getter"
        const val KEY_GALLERY_CONFIG_ACCESSOR = "clockfont_plugin_gallery_config_accessor"
        const val KEY_GALLERY_STATE_STYLE_TYPE_FIELD =
            "clockfont_plugin_gallery_state_style_type_field"
        const val KEY_GALLERY_STATE_STYLE_TYPE_GETTER =
            "clockfont_plugin_gallery_state_style_type_getter"
        const val KEY_GALLERY_STYLE_TYPE_ACCESSOR = "clockfont_plugin_gallery_style_type_accessor"
        const val KEY_GALLERY_TIME_FAMILY = "clockfont_plugin_gallery_time_family"
        const val KEY_GALLERY_TIME_FONT_WEIGHT = "clockfont_plugin_gallery_time_font_weight"
        const val KEY_GALLERY_CREATE_TYPEFACE = "clockfont_plugin_gallery_create_typeface"

        fun fromCachePayload(payload: AntiTearingCache.CachePayload): ClockFontPluginSymbols {
            val symbols = payload.symbols
            fun cls(key: String) = (symbols[key] as? ClassSymbol)?.descriptor
            fun method(key: String) = (symbols[key] as? MethodSymbol)?.descriptor
            fun field(key: String) = (symbols[key] as? FieldSymbol)?.descriptor
            fun methods(prefix: String): List<MethodDescriptor> = symbols.entries
                .filter { it.key.startsWith(prefix) }
                .sortedBy {
                    it.key.removePrefix(prefix).toIntOrNull() ?: Int.MAX_VALUE
                }
                .mapNotNull { (it.value as? MethodSymbol)?.descriptor }

            val result = ClockFontPluginSymbols(
                ruleVersion = payload.ruleVersion,
                hostFingerprint = payload.fingerprint,
                contextTypefaceBuilders = methods(KEY_CONTEXT_BUILDERS_PREFIX),
                previewTypefaceBuilders = methods(KEY_PREVIEW_BUILDERS_PREFIX),
                assetTypefaceBuilders = methods(KEY_ASSET_BUILDERS_PREFIX),
                clockContainerBuildTypeface = method(KEY_CLOCK_CONTAINER_BUILD_TYPEFACE),
                previewTunableChecks = methods(KEY_PREVIEW_TUNABLE_PREFIX),
                fontTypeChecks = methods(KEY_FONT_TYPE_CHECK_PREFIX),
                panelClass = cls(KEY_PANEL_CLASS),
                panelSetSeekBarEnable = method(KEY_PANEL_SET_SEEK_BAR_ENABLE),
                panelSetOnFontListListener = method(KEY_PANEL_SET_FONT_LISTENER),
                panelFontListenerInterface = cls(KEY_PANEL_FONT_LISTENER),
                panelFontListenerOnItemSelect = method(KEY_PANEL_ON_ITEM_SELECT),
                panelListSetupMethod = method(KEY_PANEL_LIST_SETUP),
                panelListSetupOwnerField = field(KEY_PANEL_LIST_OWNER_FIELD),
                legacyPanelSetFontData = method(KEY_LEGACY_PANEL_SET_FONT_DATA),
                legacyPanelSetFontSelected = method(KEY_LEGACY_PANEL_SET_FONT_SELECTED),
                legacyKStyleGetClockNumFont = method(KEY_LEGACY_KSTYLE_GET_CLOCK_NUM_FONT),
                clockLayoutPanelClass = cls(KEY_CLOCK_LAYOUT_PANEL_CLASS),
                clockLayoutPanelGetTargetTypeFace = method(KEY_CLOCK_LAYOUT_GET_TYPEFACE),
                clockLayoutPanelFontFamilyGetter = method(KEY_CLOCK_LAYOUT_FONT_FAMILY_GETTER),
                clockLayoutPanelFontFamilyField = field(KEY_CLOCK_LAYOUT_FONT_FAMILY_FIELD),
                textPanelPreviewMethod = method(KEY_TEXT_PANEL_PREVIEW),
                gallerySetFontStyleMethods = methods(GALLERY_SET_FONT_STYLE_PREFIX),
                galleryOldViewClass = cls(KEY_GALLERY_OLD_VIEW_CLASS),
                galleryStateClass = cls(KEY_GALLERY_STATE_CLASS),
                galleryStateConfigField = field(KEY_GALLERY_STATE_CONFIG_FIELD),
                galleryStateConfigGetter = method(KEY_GALLERY_STATE_CONFIG_GETTER),
                galleryStateStyleTypeField = field(KEY_GALLERY_STATE_STYLE_TYPE_FIELD),
                galleryStateStyleTypeGetter = method(KEY_GALLERY_STATE_STYLE_TYPE_GETTER),
                galleryGetTimeFamilyName = method(KEY_GALLERY_TIME_FAMILY),
                galleryGetTimeFontWeight = method(KEY_GALLERY_TIME_FONT_WEIGHT),
                galleryCreateNewTypeface = method(KEY_GALLERY_CREATE_TYPEFACE)
            )
            return result.copy(statusMap = result.derivedStatusMap())
        }
    }

    private fun derivedStatusMap(): Map<String, HookPointState> = buildMap {
        if (contextTypefaceBuilders.isNotEmpty()) put(KEY_CONTEXT_BUILDERS, HookPointState.FOUND)
        if (previewTypefaceBuilders.isNotEmpty()) put(KEY_PREVIEW_BUILDERS, HookPointState.FOUND)
        if (assetTypefaceBuilders.isNotEmpty()) put(KEY_ASSET_BUILDERS, HookPointState.FOUND)
        if (clockContainerBuildTypeface != null) {
            put(KEY_CLOCK_CONTAINER_BUILD_TYPEFACE, HookPointState.FOUND)
        }
        if (previewTunableChecks.isNotEmpty()) put(KEY_PREVIEW_TUNABLE, HookPointState.FOUND)
        if (fontTypeChecks.isNotEmpty()) put(KEY_FONT_TYPE_CHECKS, HookPointState.FOUND)
        if (panelClass != null) put(KEY_PANEL_CLASS, HookPointState.FOUND)
        if (panelSetSeekBarEnable != null) put(KEY_PANEL_SET_SEEK_BAR_ENABLE, HookPointState.FOUND)
        if (panelSetOnFontListListener != null) {
            put(KEY_PANEL_SET_FONT_LISTENER, HookPointState.FOUND)
        }
        if (panelFontListenerInterface != null) put(KEY_PANEL_FONT_LISTENER, HookPointState.FOUND)
        if (panelFontListenerOnItemSelect != null) put(KEY_PANEL_ON_ITEM_SELECT, HookPointState.FOUND)
        if (panelListSetupMethod != null) put(KEY_PANEL_LIST_SETUP, HookPointState.FOUND)
        if (panelListSetupOwnerField != null) put(KEY_PANEL_LIST_OWNER_FIELD, HookPointState.FOUND)
        if (legacyPanelSetFontData != null) {
            put(KEY_LEGACY_PANEL_SET_FONT_DATA, HookPointState.FOUND)
        }
        if (legacyPanelSetFontSelected != null) {
            put(KEY_LEGACY_PANEL_SET_FONT_SELECTED, HookPointState.FOUND)
        }
        if (legacyKStyleGetClockNumFont != null) {
            put(KEY_LEGACY_KSTYLE_GET_CLOCK_NUM_FONT, HookPointState.FOUND)
        }
        if (clockLayoutPanelClass != null) {
            put(KEY_CLOCK_LAYOUT_PANEL_CLASS, HookPointState.FOUND)
        }
        if (clockLayoutPanelGetTargetTypeFace != null) {
            put(KEY_CLOCK_LAYOUT_GET_TYPEFACE, HookPointState.FOUND)
        }
        if (clockLayoutPanelFontFamilyGetter != null) {
            put(KEY_CLOCK_LAYOUT_FONT_FAMILY_GETTER, HookPointState.FOUND)
        }
        if (clockLayoutPanelFontFamilyField != null) {
            put(KEY_CLOCK_LAYOUT_FONT_FAMILY_FIELD, HookPointState.FOUND)
        }
        if (clockLayoutPanelFontFamilyGetter != null || clockLayoutPanelFontFamilyField != null) {
            put(KEY_CLOCK_LAYOUT_FONT_FAMILY, HookPointState.FOUND)
        }
        if (textPanelPreviewMethod != null) put(KEY_TEXT_PANEL_PREVIEW, HookPointState.FOUND)
        if (gallerySetFontStyleMethods.isNotEmpty()) {
            put(KEY_GALLERY_SET_FONT_STYLE, HookPointState.FOUND)
        }
        if (galleryOldViewClass != null) put(KEY_GALLERY_OLD_VIEW_CLASS, HookPointState.FOUND)
        if (galleryStateClass != null) put(KEY_GALLERY_STATE_CLASS, HookPointState.FOUND)
        if (galleryStateConfigField != null) {
            put(KEY_GALLERY_STATE_CONFIG_FIELD, HookPointState.FOUND)
        }
        if (galleryStateConfigGetter != null) {
            put(KEY_GALLERY_STATE_CONFIG_GETTER, HookPointState.FOUND)
        }
        if (galleryStateStyleTypeField != null) {
            put(KEY_GALLERY_STATE_STYLE_TYPE_FIELD, HookPointState.FOUND)
        }
        if (galleryStateStyleTypeGetter != null) {
            put(KEY_GALLERY_STATE_STYLE_TYPE_GETTER, HookPointState.FOUND)
        }
        if (galleryStateConfigGetter != null || galleryStateConfigField != null) {
            put(KEY_GALLERY_CONFIG_ACCESSOR, HookPointState.FOUND)
        }
        if (galleryStateStyleTypeGetter != null || galleryStateStyleTypeField != null) {
            put(KEY_GALLERY_STYLE_TYPE_ACCESSOR, HookPointState.FOUND)
        }
        if (galleryGetTimeFamilyName != null) put(KEY_GALLERY_TIME_FAMILY, HookPointState.FOUND)
        if (galleryGetTimeFontWeight != null) {
            put(KEY_GALLERY_TIME_FONT_WEIGHT, HookPointState.FOUND)
        }
        if (galleryCreateNewTypeface != null) {
            put(KEY_GALLERY_CREATE_TYPEFACE, HookPointState.FOUND)
        }
    }
}

/** Resolved symbols for SystemUI clock hooks. */
data class ClockFontSystemSymbols(
    val ruleVersion: Int = 0,
    val hostFingerprint: String = "",

    val clockClass: ClassDescriptor? = null,
    val clockSetTypeface: MethodDescriptor? = null,
    val clockConstructor: ConstructorDescriptor? = null,
    val clockUpdateClock: MethodDescriptor? = null,

    val statClockClass: ClassDescriptor? = null,
    val simpleQsClockClass: ClassDescriptor? = null,
    val keyguardStatusBarClockClass: ClassDescriptor? = null,

    val styleRecordClass: ClassDescriptor? = null,
    val styleRecordInstance: FieldDescriptor? = null,
    val styleConfigGetter: MethodDescriptor? = null,
    val timeFamilyNameGetter: MethodDescriptor? = null,
    val styleChangeMethods: List<MethodDescriptor> = emptyList(),

    val statusMap: Map<String, HookPointState> = emptyMap(),
    val scanErrors: List<String> = emptyList()
) {

    /** Clock application contract. */
    val canApplyClocks: Boolean
        get() = clockClass != null && clockSetTypeface != null

    /** Target clock class names. */
    val targetClockClassNames: Set<String>
        get() = setOfNotNull(
            statClockClass?.className,
            simpleQsClockClass?.className,
            keyguardStatusBarClockClass?.className
        )

    fun toCachePayload(fingerprint: String): AntiTearingCache.CachePayload =
        AntiTearingCache.CachePayload(
            fingerprint = fingerprint,
            ruleVersion = ruleVersion,
            symbols = buildMap<String, SymbolDescriptor> {
                clockClass?.let { put(KEY_CLOCK_CLASS, ClassSymbol(it)) }
                clockSetTypeface?.let { put(KEY_CLOCK_SET_TYPEFACE, MethodSymbol(it)) }
                clockConstructor?.let { put(KEY_CLOCK_CTOR, ConstructorSymbol(it)) }
                clockUpdateClock?.let { put(KEY_CLOCK_UPDATE, MethodSymbol(it)) }
                statClockClass?.let { put(KEY_STAT_CLOCK_CLASS, ClassSymbol(it)) }
                simpleQsClockClass?.let { put(KEY_SIMPLE_QS_CLOCK_CLASS, ClassSymbol(it)) }
                keyguardStatusBarClockClass?.let {
                    put(KEY_KEYGUARD_STAT_CLOCK_CLASS, ClassSymbol(it))
                }
                styleRecordClass?.let { put(KEY_STYLE_RECORD_CLASS, ClassSymbol(it)) }
                styleRecordInstance?.let { put(KEY_STYLE_RECORD_INSTANCE, FieldSymbol(it)) }
                styleConfigGetter?.let { put(KEY_STYLE_CONFIG_GETTER, MethodSymbol(it)) }
                timeFamilyNameGetter?.let { put(KEY_TIME_FAMILY_GETTER, MethodSymbol(it)) }
                styleChangeMethods.forEachIndexed { index, method ->
                    put("$STYLE_CHANGE_METHOD_KEY_PREFIX$index", MethodSymbol(method))
                }
            }
        )

    companion object {
        const val KEY_CLOCK_CLASS = "clockfont_system_clock_class"
        const val KEY_CLOCK_SET_TYPEFACE = "clockfont_system_clock_set_typeface"
        const val KEY_CLOCK_CTOR = "clockfont_system_clock_ctor"
        const val KEY_CLOCK_UPDATE = "clockfont_system_clock_update"
        const val KEY_STAT_CLOCK_CLASS = "clockfont_system_stat_clock_class"
        const val KEY_SIMPLE_QS_CLOCK_CLASS = "clockfont_system_simple_qs_clock_class"
        const val KEY_KEYGUARD_STAT_CLOCK_CLASS = "clockfont_system_keyguard_stat_clock_class"
        const val KEY_STYLE_RECORD_CLASS = "clockfont_system_style_record_class"
        const val KEY_STYLE_RECORD_INSTANCE = "clockfont_system_style_record_instance"
        const val KEY_STYLE_CONFIG_GETTER = "clockfont_system_style_config_getter"
        const val KEY_TIME_FAMILY_GETTER = "clockfont_system_time_family_getter"
        const val KEY_STYLE_CHANGE_METHODS = "clockfont_system_style_change_methods"
        const val STYLE_CHANGE_METHOD_KEY_PREFIX = "clockfont_system_style_change_"

        fun fromCachePayload(payload: AntiTearingCache.CachePayload): ClockFontSystemSymbols {
            val symbols = payload.symbols
            fun cls(key: String) = (symbols[key] as? ClassSymbol)?.descriptor
            fun method(key: String) = (symbols[key] as? MethodSymbol)?.descriptor
            fun ctor(key: String) = (symbols[key] as? ConstructorSymbol)?.descriptor
            fun field(key: String) = (symbols[key] as? FieldSymbol)?.descriptor

            val styleMethods = symbols.entries
                .filter { it.key.startsWith(STYLE_CHANGE_METHOD_KEY_PREFIX) }
                .sortedBy {
                    it.key.removePrefix(STYLE_CHANGE_METHOD_KEY_PREFIX).toIntOrNull()
                        ?: Int.MAX_VALUE
                }
                .mapNotNull { (it.value as? MethodSymbol)?.descriptor }

            val result = ClockFontSystemSymbols(
                ruleVersion = payload.ruleVersion,
                hostFingerprint = payload.fingerprint,
                clockClass = cls(KEY_CLOCK_CLASS),
                clockSetTypeface = method(KEY_CLOCK_SET_TYPEFACE),
                clockConstructor = ctor(KEY_CLOCK_CTOR),
                clockUpdateClock = method(KEY_CLOCK_UPDATE),
                statClockClass = cls(KEY_STAT_CLOCK_CLASS),
                simpleQsClockClass = cls(KEY_SIMPLE_QS_CLOCK_CLASS),
                keyguardStatusBarClockClass = cls(KEY_KEYGUARD_STAT_CLOCK_CLASS),
                styleRecordClass = cls(KEY_STYLE_RECORD_CLASS),
                styleRecordInstance = field(KEY_STYLE_RECORD_INSTANCE),
                styleConfigGetter = method(KEY_STYLE_CONFIG_GETTER),
                timeFamilyNameGetter = method(KEY_TIME_FAMILY_GETTER),
                styleChangeMethods = styleMethods
            )
            return result.copy(statusMap = result.derivedStatusMap())
        }
    }

    private fun derivedStatusMap(): Map<String, HookPointState> = buildMap {
        put(KEY_CLOCK_CLASS, stateOf(clockClass != null))
        put(KEY_CLOCK_SET_TYPEFACE, stateOf(clockSetTypeface != null))
        put(KEY_CLOCK_CTOR, stateOf(clockConstructor != null))
        put(KEY_CLOCK_UPDATE, stateOf(clockUpdateClock != null))
        put(KEY_STAT_CLOCK_CLASS, stateOf(statClockClass != null))
        put(KEY_SIMPLE_QS_CLOCK_CLASS, stateOf(simpleQsClockClass != null))
        put(KEY_KEYGUARD_STAT_CLOCK_CLASS, stateOf(keyguardStatusBarClockClass != null))
        put(KEY_STYLE_RECORD_CLASS, stateOf(styleRecordClass != null))
        put(KEY_STYLE_RECORD_INSTANCE, stateOf(styleRecordInstance != null))
        put(KEY_STYLE_CONFIG_GETTER, stateOf(styleConfigGetter != null))
        put(KEY_TIME_FAMILY_GETTER, stateOf(timeFamilyNameGetter != null))
        put(KEY_STYLE_CHANGE_METHODS, stateOf(styleChangeMethods.isNotEmpty()))
    }

    private fun stateOf(found: Boolean): HookPointState =
        if (found) HookPointState.FOUND else HookPointState.MISSING
}
