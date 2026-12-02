package io.github.ra1nify.realos.xposed.hooks.launcher

import io.github.ra1nify.realos.xposed.symbol.ClassDescriptor
import io.github.ra1nify.realos.xposed.symbol.ConstructorDescriptor
import io.github.ra1nify.realos.xposed.symbol.FieldDescriptor
import io.github.ra1nify.realos.xposed.symbol.HookPointState
import io.github.ra1nify.realos.xposed.symbol.MethodDescriptor

/** Symbols for drawer color filtering and its icon-color cache. */
data class ColorFilterSymbols(
    val themeGate: MethodDescriptor? = null,
    val baseGate: MethodDescriptor? = null,
    val nightIcon: MethodDescriptor? = null,
    val darkIconFlag: MethodDescriptor? = null,
    val parseColorData: MethodDescriptor? = null,
    val bitmapField: FieldDescriptor? = null,
    val iconField: FieldDescriptor? = null,
    val bucketMethod: MethodDescriptor? = null,
    val colorInfoConstructor: ConstructorDescriptor? = null,
    val arrangeColorClass: ClassDescriptor? = null,
    val parseAllColorDatas: MethodDescriptor? = null,
    val colorDatasField: FieldDescriptor? = null,
    val iconTypesField: FieldDescriptor? = null,
    val pkgToComponentKeyField: FieldDescriptor? = null,
    val iconConfigFactory: MethodDescriptor? = null,
    val iconConfigField: FieldDescriptor? = null,
    val iconConfigCopy: MethodDescriptor? = null,
    val iconConfigHasChanged: MethodDescriptor? = null
)

/** Symbols that create the round background drawn behind the hotseat icons. */
data class DockerBgSymbols(
    val hotseatClass: ClassDescriptor? = null,
    val onMeasure: MethodDescriptor? = null,
    val setDockerBackground: MethodDescriptor? = null,
    val bgDrawableField: FieldDescriptor? = null,
    val blurPropField: FieldDescriptor? = null,
    val shortcutsField: FieldDescriptor? = null,
    val updateBlurParams: MethodDescriptor? = null,
    val updateBounds: MethodDescriptor? = null,
    val prepareBlurBase: MethodDescriptor? = null,
    val isSupportNewBlur: MethodDescriptor? = null,
    val setBlurParamsProps: MethodDescriptor? = null,
    val setBlurParamsRender: MethodDescriptor? = null,
    val normalizer: MethodDescriptor? = null,
    val radiusFactorField: FieldDescriptor? = null
)

/**
 * Resolved symbol data model for the launcher (descriptor layer).
 *
 * The class stores serializable descriptors only, with no `Class` / `Method` / `Field` handles:
 * - descriptors serialize to the disk cache; the next start restores them by reflection without a DexKit scan;
 * - [LauncherHandles] carries handles after restore, separate from the cache lifecycle;
 * - every hook point has a state in [statusMap]; a missing entry is [HookPointState.MISSING] and fails closed.
 */
data class LauncherSymbols(

    // ── Recents memory panel ──

    /** `com.oplus.quickstep.views.OplusClearAllPanelView` */
    val clearAllPanel: ClassDescriptor? = null,

    /** Memory panel refresh entry: `(boolean) -> void`, calls the memory manager inside */
    val refreshMemory: MethodDescriptor? = null,

    /** Memory text TextView field, located by unique type */
    val memoryTextView: FieldDescriptor? = null,

    /** Frame animation ValueAnimator field, located by exact type */
    val memoryAnimator: FieldDescriptor? = null,

    /**
     * Descriptors of all no-arg boolean methods in the memory manager.
     *
     * Both methods are released:
     * - show-allowed gate: the host `setOverviewStateEnabled` uses it to decide whether to
     *   call the refresh entry; while locked, the entry is never called;
     * - detail-needed gate: used only by the refresh entry, which this module already takes
     *   over; releasing it is a fallback only.
     */
    val memoryGates: List<MethodDescriptor> = emptyList(),

    /** Memory manager class, used to confirm gate candidates come from the same class */
    val memoryManager: ClassDescriptor? = null,

    /** Memory manager update method: `() -> void` (e.g. updateMemoDisplaySwitch) */
    val memoryManagerUpdate: MethodDescriptor? = null,

    /** Memory manager display-allowed field: final boolean, forced off above API 34 */
    val memoryAllowField: FieldDescriptor? = null,

    // ── Launcher settings page ──

    /** `com.oplus.quickstep.locksetting.ui.LockSettingFragment` */
    val lockSettingFragment: ClassDescriptor? = null,

    /** `LockSettingFragment#onCreateView(LayoutInflater, ViewGroup, Bundle)` */
    val lockSettingOnCreateView: MethodDescriptor? = null,

    /** `LockSettingFragment#onResume()`: resets checked state and visibility */
    val lockSettingOnResume: MethodDescriptor? = null,

    /** `LockSettingFragment#onPreferenceChange(Preference, Object)`: switch persistence fallback */
    val lockSettingOnPreferenceChange: MethodDescriptor? = null,

    /**
     * `LockSettingFragment#updateMemoryInfoSwitch(boolean)`.
     *
     * The host refreshes the checked state with a constant false field in onCreateView and
     * onResume, so the argument is replaced with the persisted value.
     */
    val lockSettingUpdateMemorySwitch: MethodDescriptor? = null,

    // ── androidx.preference public types ──

    /** `androidx.preference.Preference` */
    val preference: ClassDescriptor? = null,

    /** `Preference#setVisible(boolean)` */
    val preferenceSetVisible: MethodDescriptor? = null,

    /**
     * `PreferenceGroup#addPreference(Preference)`.
     *
     * The host obfuscates the method name, so the lookup matches argument and return types in
     * both directions: a one-way `isAssignableFrom` also selects `setDefaultValue(Object)` and
     * `onSetInitialValue(Object)`, leaving the candidate set non-unique.
     */
    val preferenceGroupAdd: MethodDescriptor? = null,

    /** `PreferenceGroup#findPreference(CharSequence)` */
    val preferenceGroupFind: MethodDescriptor? = null,

    /** `androidx.preference.TwoStatePreference#setChecked(boolean)` */
    val twoStateSetChecked: MethodDescriptor? = null,

    /** `com.coui.appcompat.preference.COUISwitchPreference` */
    val couiSwitchPreference: ClassDescriptor? = null,

    // ── Recent task style ──

    /** `RecentStyleLayoutPreference#onBindViewHolder(PreferenceViewHolder)` */
    val recentStyleOnBindViewHolder: MethodDescriptor? = null,

    /**
     * Recent task card style read entry: `static (Context) -> String`.
     *
     * The host treats `Settings.Secure[key_recent_style]` as the single source of truth; this
     * static method reads and backfills that key, and its return value selects the card layout.
     */
    val recentStyleReader: MethodDescriptor? = null,

    /**
     * `OplusRecentsViewImpl#currentDelegate()`.
     *
     * The host's single delegate dispatch point and the layout plugin entry: the return type
     * is the obfuscated delegate interface, and no interface name is hardcoded.
     */
    val recentsCurrentDelegate: MethodDescriptor? = null,

    /** Drawer color filter symbols; null means the feature switch was off at this start. */
    val colorFilter: ColorFilterSymbols? = null,

    /** Hotseat background symbols; null means the background switch was off at this start */
    val dockerBg: DockerBgSymbols? = null,

    /** Readiness state of each hook point */
    val statusMap: Map<String, HookPointState> = emptyMap()
) {

    /** Whether the memory panel hooks have installation conditions */
    val canHookMemoryPanel: Boolean
        get() = clearAllPanel != null &&
            refreshMemory != null &&
            memoryTextView != null &&
            statusMap[KEY_PANEL_CLASS] == HookPointState.FOUND &&
            statusMap[KEY_REFRESH_ENTRY] == HookPointState.FOUND

    /** Whether the settings page injection has installation conditions */
    val canInjectSettings: Boolean
        get() = lockSettingFragment != null &&
            lockSettingOnCreateView != null &&
            preference != null &&
            preferenceSetVisible != null &&
            couiSwitchPreference != null &&
            preferenceGroupAdd != null &&
            statusMap[KEY_LOCK_SETTING_FRAGMENT] == HookPointState.FOUND
}

// ── Hook point keys ──
// Declared in one place so parser, business layer, and logs share the strings.

const val KEY_PANEL_CLASS = "panel_class"
const val KEY_REFRESH_ENTRY = "memory_refresh_entry"
const val KEY_MEMORY_TEXT_VIEW = "memory_text_view"
const val KEY_MEMORY_ANIMATOR = "memory_animator"
const val KEY_MEMORY_MANAGER = "memory_manager"
const val KEY_MEMORY_MANAGER_UPDATE = "memory_manager_update"
const val KEY_MEMORY_ALLOW_FIELD = "memory_allow_field"
const val KEY_MEMORY_GATES = "memory_gates"
const val KEY_LOCK_SETTING_FRAGMENT = "lock_setting_fragment"
const val KEY_LOCK_SETTING_ON_CREATE_VIEW = "lock_setting_on_create_view"
const val KEY_LOCK_SETTING_ON_RESUME = "lock_setting_on_resume"
const val KEY_LOCK_SETTING_ON_PREF_CHANGE = "lock_setting_on_pref_change"
const val KEY_LOCK_SETTING_UPDATE_MEMORY_SWITCH = "lock_setting_update_memory_switch"
const val KEY_PREFERENCE_SET_VISIBLE = "preference_set_visible"
const val KEY_PREFERENCE_GROUP_ADD = "preference_group_add"
const val KEY_PREFERENCE_GROUP_FIND = "preference_group_find"
const val KEY_TWO_STATE_SET_CHECKED = "two_state_set_checked"
const val KEY_COUI_SWITCH_PREFERENCE = "coui_switch_preference"
const val KEY_RECENT_STYLE_PREFERENCE = "recent_style_preference"
const val KEY_RECENT_STYLE_READER = "recent_style_reader"
const val KEY_RECENTS_CURRENT_DELEGATE = "recents_current_delegate"

val MEMORY_HOOK_KEYS: List<String> = listOf(
    KEY_PANEL_CLASS,
    KEY_REFRESH_ENTRY,
    KEY_MEMORY_TEXT_VIEW,
    KEY_MEMORY_ANIMATOR,
    KEY_MEMORY_MANAGER,
    KEY_MEMORY_MANAGER_UPDATE,
    KEY_MEMORY_ALLOW_FIELD,
    KEY_MEMORY_GATES,
    KEY_LOCK_SETTING_FRAGMENT,
    KEY_LOCK_SETTING_ON_CREATE_VIEW,
    KEY_LOCK_SETTING_ON_RESUME,
    KEY_LOCK_SETTING_ON_PREF_CHANGE,
    KEY_LOCK_SETTING_UPDATE_MEMORY_SWITCH,
    KEY_PREFERENCE_SET_VISIBLE,
    KEY_PREFERENCE_GROUP_ADD,
    KEY_PREFERENCE_GROUP_FIND,
    KEY_TWO_STATE_SET_CHECKED,
    KEY_COUI_SWITCH_PREFERENCE
)

val RECENTS_HOOK_KEYS: List<String> = listOf(
    KEY_RECENT_STYLE_PREFERENCE,
    KEY_RECENT_STYLE_READER,
    KEY_RECENTS_CURRENT_DELEGATE
)

const val KEY_COLOR_FILTER_THEME_GATE = "color_filter_theme_gate"
const val KEY_COLOR_FILTER_BASE_GATE = "color_filter_base_gate"
const val KEY_COLOR_FILTER_NIGHT_ICON = "color_filter_night_icon"
const val KEY_COLOR_FILTER_DARK_ICON_FLAG = "color_filter_dark_icon_flag"
const val KEY_COLOR_FILTER_PARSE_COLOR_DATA = "color_filter_parse_color_data"
const val KEY_COLOR_FILTER_BITMAP_FIELD = "color_filter_bitmap_field"
const val KEY_COLOR_FILTER_ICON_FIELD = "color_filter_icon_field"
const val KEY_COLOR_FILTER_BUCKET_METHOD = "color_filter_bucket_method"
const val KEY_COLOR_FILTER_COLOR_INFO_CTOR = "color_filter_color_info_ctor"
const val KEY_COLOR_FILTER_ARRANGE_COLOR = "color_filter_arrange_color"
const val KEY_COLOR_FILTER_PARSE_ALL = "color_filter_parse_all"
const val KEY_COLOR_FILTER_COLOR_DATAS = "color_filter_color_datas"
const val KEY_COLOR_FILTER_ICON_TYPES = "color_filter_icon_types"
const val KEY_COLOR_FILTER_PKG_KEYS = "color_filter_pkg_keys"
const val KEY_COLOR_FILTER_ICON_CONFIG_FACTORY = "color_filter_icon_config_factory"
const val KEY_COLOR_FILTER_ICON_CONFIG_FIELD = "color_filter_icon_config_field"
const val KEY_COLOR_FILTER_ICON_CONFIG_COPY = "color_filter_icon_config_copy"
const val KEY_COLOR_FILTER_ICON_CONFIG_CHANGED = "color_filter_icon_config_changed"

val COLOR_FILTER_HOOK_KEYS: List<String> = listOf(
    KEY_COLOR_FILTER_THEME_GATE,
    KEY_COLOR_FILTER_BASE_GATE,
    KEY_COLOR_FILTER_NIGHT_ICON,
    KEY_COLOR_FILTER_DARK_ICON_FLAG,
    KEY_COLOR_FILTER_PARSE_COLOR_DATA,
    KEY_COLOR_FILTER_BITMAP_FIELD,
    KEY_COLOR_FILTER_ICON_FIELD,
    KEY_COLOR_FILTER_BUCKET_METHOD,
    KEY_COLOR_FILTER_COLOR_INFO_CTOR,
    KEY_COLOR_FILTER_ARRANGE_COLOR,
    KEY_COLOR_FILTER_PARSE_ALL,
    KEY_COLOR_FILTER_COLOR_DATAS,
    KEY_COLOR_FILTER_ICON_TYPES,
    KEY_COLOR_FILTER_PKG_KEYS,
    KEY_COLOR_FILTER_ICON_CONFIG_FACTORY,
    KEY_COLOR_FILTER_ICON_CONFIG_FIELD,
    KEY_COLOR_FILTER_ICON_CONFIG_COPY,
    KEY_COLOR_FILTER_ICON_CONFIG_CHANGED
)

const val KEY_DOCKER_BG_HOTSEAT = "docker_bg_hotseat"
const val KEY_DOCKER_BG_ON_MEASURE = "docker_bg_on_measure"
const val KEY_DOCKER_BG_SET_BACKGROUND = "docker_bg_set_background"
const val KEY_DOCKER_BG_DRAWABLE_FIELD = "docker_bg_drawable_field"
const val KEY_DOCKER_BG_BLUR_PROP_FIELD = "docker_bg_blur_prop_field"
const val KEY_DOCKER_BG_SHORTCUTS_FIELD = "docker_bg_shortcuts_field"
const val KEY_DOCKER_BG_UPDATE_BLUR = "docker_bg_update_blur"
const val KEY_DOCKER_BG_UPDATE_BOUNDS = "docker_bg_update_bounds"
const val KEY_DOCKER_BG_PREPARE_BLUR = "docker_bg_prepare_blur"
const val KEY_DOCKER_BG_SUPPORT_BLUR = "docker_bg_support_blur"
const val KEY_DOCKER_BG_SET_BLUR_PARAMS_PROPS = "docker_bg_set_blur_params_props"
const val KEY_DOCKER_BG_SET_BLUR_PARAMS_RENDER = "docker_bg_set_blur_params_render"
const val KEY_DOCKER_BG_NORMALIZER = "docker_bg_normalizer"
const val KEY_DOCKER_BG_RADIUS_FACTOR = "docker_bg_radius_factor"

val DOCKER_BG_HOOK_KEYS: List<String> = listOf(
    KEY_DOCKER_BG_HOTSEAT,
    KEY_DOCKER_BG_ON_MEASURE,
    KEY_DOCKER_BG_SET_BACKGROUND,
    KEY_DOCKER_BG_DRAWABLE_FIELD,
    KEY_DOCKER_BG_BLUR_PROP_FIELD,
    KEY_DOCKER_BG_SHORTCUTS_FIELD,
    KEY_DOCKER_BG_UPDATE_BLUR,
    KEY_DOCKER_BG_UPDATE_BOUNDS,
    KEY_DOCKER_BG_PREPARE_BLUR,
    KEY_DOCKER_BG_SUPPORT_BLUR,
    KEY_DOCKER_BG_SET_BLUR_PARAMS_PROPS,
    KEY_DOCKER_BG_SET_BLUR_PARAMS_RENDER,
    KEY_DOCKER_BG_NORMALIZER,
    KEY_DOCKER_BG_RADIUS_FACTOR
)

/** All hook point keys, iterated by log and status summaries */
val ALL_LAUNCHER_HOOK_KEYS: List<String> =
    MEMORY_HOOK_KEYS + RECENTS_HOOK_KEYS + COLOR_FILTER_HOOK_KEYS + DOCKER_BG_HOOK_KEYS
