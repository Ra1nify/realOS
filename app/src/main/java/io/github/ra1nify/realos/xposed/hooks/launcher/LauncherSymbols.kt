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

/** Symbols for the launcher combination mode. */
data class CategoryModeSymbols(
    val recentInstallGate: MethodDescriptor? = null,
    val categoryTitle: MethodDescriptor? = null,
    val categoryOrder: MethodDescriptor? = null,
    val categoryEnumClass: ClassDescriptor? = null,
    val suggestionAliasField: FieldDescriptor? = null,
    val predictionAliasField: FieldDescriptor? = null,
    val categoryAliasMethod: MethodDescriptor? = null,
    val otherCategoryMethod: MethodDescriptor? = null,
    val setCategoryType: MethodDescriptor? = null,
    val targetComponent: MethodDescriptor? = null,
    val targetUser: MethodDescriptor? = null,
    val appInfoClass: ClassDescriptor? = null,
    val resourcesGetString: MethodDescriptor? = null,
    val categoryTabStringId: Int = 0,
    val recentRefill: MethodDescriptor? = null,
    val categoryItemsField: FieldDescriptor? = null,
    val categoryPageField: FieldDescriptor? = null,
    val categoryItemConstructor: ConstructorDescriptor? = null,
    val categoryItemTypeField: FieldDescriptor? = null,
    val categoryItemViewTypeField: FieldDescriptor? = null,
    val appsField: FieldDescriptor? = null,
    val categoryItemAppsField: FieldDescriptor? = null,
    val categoryTabClass: ClassDescriptor? = null,
    val categoryTabPositionMethod: MethodDescriptor? = null,
    val launcherContainerClass: ClassDescriptor? = null,
    val activeAdapterMethod: MethodDescriptor? = null,
    val selectedViewsMethod: MethodDescriptor? = null,
    val gridAdapterClass: ClassDescriptor? = null,
    val showSelectedViewsMethod: MethodDescriptor? = null,
    val updateSelectionButtonsMethod: MethodDescriptor? = null,
    val clearSelectedViewsMethod: MethodDescriptor? = null,
    val adapterContextField: FieldDescriptor? = null,
    val launcherClass: ClassDescriptor? = null,
    val appsViewMethod: MethodDescriptor? = null,
    val pageDrawerButtonClass: ClassDescriptor? = null,
    val pageDrawerInflatedMethod: MethodDescriptor? = null,
    val categoryMenuItemsField: FieldDescriptor? = null,
    val categoryMenuDataMethod: MethodDescriptor? = null,
    val categoryMenuPopupField: FieldDescriptor? = null,
    val categoryBindMethod: MethodDescriptor? = null,
    val categoryProviderAppsField: FieldDescriptor? = null,
    val categoryProviderAppsForCategoryMethod: MethodDescriptor? = null,
    val categoryAppsListAdapterField: FieldDescriptor? = null,
    val categoryGetLayoutManagerMethod: MethodDescriptor? = null,
    val categorySpanLookupField: FieldDescriptor? = null,
    val categorySpanCountMethod: MethodDescriptor? = null,
    val launcherResumeMethod: MethodDescriptor? = null,
    val activityContextField: FieldDescriptor? = null,
    val widgetCellLayoutId: Int = 0,
    val widgetCellApplyMethod: MethodDescriptor? = null,
    val widgetCatalogSetMethod: MethodDescriptor? = null,
    val widgetCatalogLauncherProviderMethod: MethodDescriptor? = null,
    val widgetCatalogAllWidgetsMethod: MethodDescriptor? = null,
    val widgetCatalogRowPackageField: FieldDescriptor? = null,
    val widgetCatalogRowWidgetsField: FieldDescriptor? = null,
    val widgetCatalogPackageNameField: FieldDescriptor? = null,
    val widgetCatalogWidgetLabelField: FieldDescriptor? = null,
    val widgetCatalogWidgetSpanXField: FieldDescriptor? = null,
    val widgetCatalogWidgetSpanYField: FieldDescriptor? = null,
    val widgetCatalogWidgetInfoField: FieldDescriptor? = null,
    val widgetCatalogWidgetCardField: FieldDescriptor? = null,
    val widgetCatalogProviderField: FieldDescriptor? = null,
    val categoryItemOrderField: FieldDescriptor? = null,
    val categorySaveOrderMethod: MethodDescriptor? = null,
    val categoryTouchOnMoveMethod: MethodDescriptor? = null,
    val categoryFolderInflateMethod: MethodDescriptor? = null,
    val categoryFolderBindMethod: MethodDescriptor? = null,
    val categoryFolderInterceptTouchMethod: MethodDescriptor? = null,
    val categoryFolderNameField: FieldDescriptor? = null,
    val categoryFolderContentRootField: FieldDescriptor? = null,
    val categoryFolderInfoField: FieldDescriptor? = null,
    val categoryFolderGroupMethod: MethodDescriptor? = null,
    val categoryFolderSetNameParamMethod: MethodDescriptor? = null,
    val categoryFolderSetNamePaddingMethod: MethodDescriptor? = null,
    val categoryFolderAnimateOpenMethod: MethodDescriptor? = null,
    val categoryFolderCloseMethod: MethodDescriptor? = null,
    val categoryFolderHandleCloseMethod: MethodDescriptor? = null,
    val categoryFolderCloseCompleteMethod: MethodDescriptor? = null,
    val categoryFolderIsOpenField: FieldDescriptor? = null,
    val categoryFolderIsAnimatingClosedField: FieldDescriptor? = null,
    val categoryFolderGetOpenMethod: MethodDescriptor? = null,
    val categoryFolderGetIconMethod: MethodDescriptor? = null,
    val categoryFolderUpdateInfoMethod: MethodDescriptor? = null,
    val categoryIconBoundEnumMethod: MethodDescriptor? = null,
    val categoryLayoutClass: ClassDescriptor? = null,
    val categoryLayoutTypeField: FieldDescriptor? = null,
    val categoryDiffContentsSameMethod: MethodDescriptor? = null,
    val categoryDiffNewListField: FieldDescriptor? = null,
    val categoryAdapterRecyclerViewField: FieldDescriptor? = null,
    val categoryTitleId: Int = 0,
    val folderInfoContentsField: FieldDescriptor? = null,
    val folderInfoTitleField: FieldDescriptor? = null,
    val moveCategoryOnClickMethod: MethodDescriptor? = null,
    val shortcutTargetField: FieldDescriptor? = null,
    val shortcutItemInfoField: FieldDescriptor? = null,
    val alertPopupSingleChoiceMethod: MethodDescriptor? = null,
    val moveAdapterCtor: ConstructorDescriptor? = null,
    val moveListenerOnClickMethod: MethodDescriptor? = null,
    val moveListenerIdsField: FieldDescriptor? = null,
    val categorySingleChoiceLayoutId: Int = 0,
    val categoryMoveHelperMethod: MethodDescriptor? = null,
    val categoryMoveResolveContactsMethod: MethodDescriptor? = null,
    val invalidateCategoryFingerprintMethod: MethodDescriptor? = null,
    val getAppsStoreMethod: MethodDescriptor? = null,
    val appsStoreNotifyUpdateMethod: MethodDescriptor? = null,
    val categoryTabId: Int = 0,
    val pageDrawerLayoutId: Int = 0,
    val formButtonId: Int = 0,
    val removeButtonId: Int = 0,
    val categoryPopupThemeId: Int = 0,
    val couiPopupWindowClass: ClassDescriptor? = null,
    val couiPopupSetItemListMethod: MethodDescriptor? = null,
    val couiPopupSetItemClickMethod: MethodDescriptor? = null,
    val couiPopupShowMethod: MethodDescriptor? = null,
    val couiPopupItemClass: ClassDescriptor? = null,
    val couiPopupItemCtor: ConstructorDescriptor? = null,
    val couiPopupItemTitleField: FieldDescriptor? = null,
    val couiPopupItemCheckedField: FieldDescriptor? = null,
    val couiPopupItemEnabledField: FieldDescriptor? = null,
    val couiPopupItemTypeField: FieldDescriptor? = null,
    val couiPopupItemIconDrawableField: FieldDescriptor? = null,
    val couiPopupContainerFields: List<FieldDescriptor> = emptyList(),
    val couiRoundLayoutBlurBuilderField: FieldDescriptor? = null,
    val couiBlurBuilderEnableMethod: MethodDescriptor? = null,
    val couiAnimLevelClass: ClassDescriptor? = null,
    val couiRoundLayoutClass: ClassDescriptor? = null,
    val gridSetAppsPerRowMethod: MethodDescriptor? = null,
    val gridLayoutSetSpanCountMethod: MethodDescriptor? = null,
    val gridAdapterAppsField: FieldDescriptor? = null,
    val categoryIconBindMethod: MethodDescriptor? = null,
    val categoryIconGetColumnMethod: MethodDescriptor? = null,
    val categoryIconGetMaxChildMethod: MethodDescriptor? = null,
    val categoryIconOnMeasureMethod: MethodDescriptor? = null,
    val categoryIconOnLayoutMethod: MethodDescriptor? = null,
    val categoryIconDisplayField: FieldDescriptor? = null,
    val categoryIconWidthField: FieldDescriptor? = null,
    val categoryIconNeedsBlurField: FieldDescriptor? = null,
    val categoryIconOldItemField: FieldDescriptor? = null,
    val categoryIconTabletLayoutField: FieldDescriptor? = null,
    val categoryDimenFolderPaddingMethod: MethodDescriptor? = null,
    val drawerPoolObtainPreviewChildMethod: MethodDescriptor? = null,
    val categoryStackedTextViewClass: ClassDescriptor? = null,
    val gridSpanSizerGetSpanSizeMethod: MethodDescriptor? = null,
    val gridSpanSizerAdapterField: FieldDescriptor? = null,
    val categoryTouchGetMovementFlagsMethod: MethodDescriptor? = null,
    val appsGridLayoutManagerClass: ClassDescriptor? = null,
    val appsGridIsCategoryField: FieldDescriptor? = null,
    val appsGridInDragStateField: FieldDescriptor? = null,
    val appsGridAdapterField: FieldDescriptor? = null,
    val gridOnLayoutChildrenMethod: MethodDescriptor? = null,
    val gridScrollVerticallyByMethod: MethodDescriptor? = null,
    val gridSupportsPredictiveAnimMethod: MethodDescriptor? = null,
    val linearComputeVerticalOffsetMethod: MethodDescriptor? = null,
    val linearComputeVerticalExtentMethod: MethodDescriptor? = null,
    val linearComputeVerticalRangeMethod: MethodDescriptor? = null,
    val linearScrollToPositionMethod: MethodDescriptor? = null,
    val linearScrollToPositionWithOffsetMethod: MethodDescriptor? = null,
    val recyclerGetViewForPositionMethod: MethodDescriptor? = null,
    val stateGetItemCountMethod: MethodDescriptor? = null,
    val layoutMgrDetachAndScrapMethod: MethodDescriptor? = null,
    val layoutMgrRemoveAndRecycleMethod: MethodDescriptor? = null,
    val layoutMgrAddViewMethod: MethodDescriptor? = null,
    val layoutMgrLayoutDecoratedMethod: MethodDescriptor? = null,
    val layoutMgrOffsetChildrenVerticalMethod: MethodDescriptor? = null,
    val layoutMgrGetPositionMethod: MethodDescriptor? = null,
    val layoutMgrGetChildCountMethod: MethodDescriptor? = null,
    val layoutMgrGetChildAtMethod: MethodDescriptor? = null,
    val layoutMgrGetWidthMethod: MethodDescriptor? = null,
    val layoutMgrGetHeightMethod: MethodDescriptor? = null,
    val layoutMgrGetPaddingLeftMethod: MethodDescriptor? = null,
    val layoutMgrGetPaddingTopMethod: MethodDescriptor? = null,
    val layoutMgrGetPaddingRightMethod: MethodDescriptor? = null,
    val layoutMgrGetPaddingBottomMethod: MethodDescriptor? = null,
    val itemTouchHelperClass: ClassDescriptor? = null,
    val itemTouchRecyclerViewField: FieldDescriptor? = null,
    val itemTouchGestureOnLongPressMethod: MethodDescriptor? = null,
    val itemTouchGestureOuterField: FieldDescriptor? = null,
    val itemTouchListenerInterceptMethod: MethodDescriptor? = null,
    val itemTouchListenerTouchMethod: MethodDescriptor? = null,
    val launcherPauseMethod: MethodDescriptor? = null,
    val launcherStopMethod: MethodDescriptor? = null,
    val launcherBackPressedMethod: MethodDescriptor? = null,
    val launcherGetDragLayerMethod: MethodDescriptor? = null,
    val allAppsShowFolderBlurMethod: MethodDescriptor? = null,
    val allAppsHideFolderBlurMethod: MethodDescriptor? = null,
    val customWidgetHostViewClass: ClassDescriptor? = null,
    val customWidgetOnMeasureMethod: MethodDescriptor? = null,
    val customWidgetOnLayoutMethod: MethodDescriptor? = null,
    val customWidgetCornerRectField: FieldDescriptor? = null,
    val customWidgetChildScaleXField: FieldDescriptor? = null,
    val customWidgetChildScaleYField: FieldDescriptor? = null,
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

    /** Combination-mode symbols; null means the feature switch was off at this start. */
    val categoryMode: CategoryModeSymbols? = null,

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

const val KEY_CATEGORY_RECENT_GATE = "category_recent_gate"
const val KEY_CATEGORY_TITLE = "category_title"
const val KEY_CATEGORY_ORDER = "category_order"
const val KEY_CATEGORY_ENUM_CLASS = "category_enum_class"
const val KEY_CATEGORY_SUGGESTION_ALIAS = "category_suggestion_alias"
const val KEY_CATEGORY_PREDICTION_ALIAS = "category_prediction_alias"
const val KEY_CATEGORY_ALIAS_METHOD = "category_alias_method"
const val KEY_CATEGORY_OTHER_RESOLVER = "category_other_resolver"
const val KEY_CATEGORY_SET_TYPE = "category_set_type"
const val KEY_CATEGORY_TARGET_COMPONENT = "category_target_component"
const val KEY_CATEGORY_TARGET_USER = "category_target_user"
const val KEY_CATEGORY_APP_INFO = "category_app_info"
const val KEY_CATEGORY_RESOURCES_GET_STRING = "category_resources_get_string"
const val KEY_CATEGORY_TAB_STRING = "category_tab_string"
const val KEY_CATEGORY_REFILL = "category_refill"
const val KEY_CATEGORY_LAUNCHER_APPS_LIST = "category_launcher_apps_list"
const val KEY_CATEGORY_ITEMS = "category_items"
const val KEY_CATEGORY_PAGE = "category_page"
const val KEY_CATEGORY_ITEM_CTOR = "category_item_ctor"
const val KEY_CATEGORY_ITEM_TYPE = "category_item_type"
const val KEY_CATEGORY_ITEM_VIEW_TYPE = "category_item_view_type"
const val KEY_CATEGORY_APPS_FIELD = "category_apps_field"
const val KEY_CATEGORY_ITEM_APPS_FIELD = "category_item_apps_field"
const val KEY_CATEGORY_TAB_CLASS = "category_tab_class"
const val KEY_CATEGORY_TAB_POSITION = "category_tab_position"
const val KEY_CATEGORY_CONTAINER_CLASS = "category_container_class"
const val KEY_CATEGORY_ACTIVE_ADAPTER = "category_active_adapter"
const val KEY_CATEGORY_SELECTED_VIEWS = "category_selected_views"
const val KEY_CATEGORY_GRID_ADAPTER_CLASS = "category_grid_adapter_class"
const val KEY_CATEGORY_SHOW_SELECTED = "category_show_selected"
const val KEY_CATEGORY_UPDATE_SELECTION = "category_update_selection"
const val KEY_CATEGORY_CLEAR_SELECTED = "category_clear_selected"
const val KEY_CATEGORY_ADAPTER_CONTEXT = "category_adapter_context"
const val KEY_CATEGORY_LAUNCHER_CLASS = "category_launcher_class"
const val KEY_CATEGORY_APPS_VIEW = "category_apps_view"
const val KEY_CATEGORY_DRAWER_BUTTON_CLASS = "category_drawer_button_class"
const val KEY_CATEGORY_DRAWER_INFLATED = "category_drawer_inflated"
const val KEY_CATEGORY_MENU_ITEMS = "category_menu_items"
const val KEY_CATEGORY_MENU_DATA = "category_menu_data"
const val KEY_CATEGORY_MENU_POPUP = "category_menu_popup"
const val KEY_CATEGORY_PROVIDER_BIND = "category_provider_bind"
const val KEY_CATEGORY_PROVIDER_APPS = "category_provider_apps"
const val KEY_CATEGORY_PROVIDER_APPS_FOR_CATEGORY = "category_provider_apps_for_category"
const val KEY_CATEGORY_APPS_LIST_ADAPTER = "category_apps_list_adapter"
const val KEY_CATEGORY_GET_LAYOUT_MANAGER = "category_get_layout_manager"
const val KEY_CATEGORY_SPAN_LOOKUP_FIELD = "category_span_lookup_field"
const val KEY_CATEGORY_SPAN_COUNT_METHOD = "category_span_count_method"
const val KEY_CATEGORY_LAUNCHER_RESUME = "category_launcher_resume"
const val KEY_CATEGORY_ACTIVITY_CONTEXT = "category_activity_context"
const val KEY_CATEGORY_WIDGET_CELL_LAYOUT = "category_widget_cell_layout"
const val KEY_CATEGORY_WIDGET_CELL_APPLY = "category_widget_cell_apply"
const val KEY_CATEGORY_WIDGET_CATALOG_SET = "category_widget_catalog_set"
const val KEY_CATEGORY_WIDGET_CATALOG_LAUNCHER_PROVIDER = "category_widget_catalog_launcher_provider"
const val KEY_CATEGORY_WIDGET_CATALOG_ALL_WIDGETS = "category_widget_catalog_all_widgets"
const val KEY_CATEGORY_WIDGET_CATALOG_ROW_PACKAGE = "category_widget_catalog_row_package"
const val KEY_CATEGORY_WIDGET_CATALOG_ROW_WIDGETS = "category_widget_catalog_row_widgets"
const val KEY_CATEGORY_WIDGET_CATALOG_PACKAGE_NAME = "category_widget_catalog_package_name"
const val KEY_CATEGORY_WIDGET_CATALOG_WIDGET_LABEL = "category_widget_catalog_widget_label"
const val KEY_CATEGORY_WIDGET_CATALOG_WIDGET_SPAN_X = "category_widget_catalog_widget_span_x"
const val KEY_CATEGORY_WIDGET_CATALOG_WIDGET_SPAN_Y = "category_widget_catalog_widget_span_y"
const val KEY_CATEGORY_WIDGET_CATALOG_WIDGET_INFO = "category_widget_catalog_widget_info"
const val KEY_CATEGORY_WIDGET_CATALOG_WIDGET_CARD = "category_widget_catalog_widget_card"
const val KEY_CATEGORY_WIDGET_CATALOG_PROVIDER = "category_widget_catalog_provider"
const val KEY_CATEGORY_ITEM_ORDER_FIELD = "category_item_order_field"
const val KEY_CATEGORY_SAVE_ORDER = "category_save_order"
const val KEY_CATEGORY_TOUCH_ON_MOVE = "category_touch_on_move"
const val KEY_CATEGORY_FOLDER_INFLATE = "category_folder_inflate"
const val KEY_CATEGORY_FOLDER_BIND = "category_folder_bind"
const val KEY_CATEGORY_FOLDER_INTERCEPT_TOUCH = "category_folder_intercept_touch"
const val KEY_CATEGORY_FOLDER_NAME = "category_folder_name"
const val KEY_CATEGORY_FOLDER_CONTENT_ROOT = "category_folder_content_root"
const val KEY_CATEGORY_FOLDER_INFO = "category_folder_info"
const val KEY_CATEGORY_FOLDER_GROUP = "category_folder_group"
const val KEY_CATEGORY_FOLDER_SET_NAME_PARAM = "category_folder_set_name_param"
const val KEY_CATEGORY_FOLDER_SET_NAME_PADDING = "category_folder_set_name_padding"
const val KEY_CATEGORY_FOLDER_ANIMATE_OPEN = "category_folder_animate_open"
const val KEY_CATEGORY_FOLDER_CLOSE = "category_folder_close"
const val KEY_CATEGORY_FOLDER_HANDLE_CLOSE = "category_folder_handle_close"
const val KEY_CATEGORY_FOLDER_CLOSE_COMPLETE = "category_folder_close_complete"
const val KEY_CATEGORY_FOLDER_IS_OPEN = "category_folder_is_open"
const val KEY_CATEGORY_FOLDER_IS_ANIMATING_CLOSED = "category_folder_is_animating_closed"
const val KEY_CATEGORY_FOLDER_GET_OPEN = "category_folder_get_open"
const val KEY_CATEGORY_FOLDER_GET_ICON = "category_folder_get_icon"
const val KEY_CATEGORY_FOLDER_UPDATE_INFO = "category_folder_update_info"
const val KEY_CATEGORY_ICON_BOUND_ENUM = "category_icon_bound_enum"
const val KEY_CATEGORY_LAYOUT_CLASS = "category_layout_class"
const val KEY_CATEGORY_LAYOUT_TYPE = "category_layout_type"
const val KEY_CATEGORY_DIFF_CONTENTS_SAME = "category_diff_contents_same"
const val KEY_CATEGORY_DIFF_NEW_LIST = "category_diff_new_list"
const val KEY_CATEGORY_ADAPTER_RV = "category_adapter_rv"
const val KEY_CATEGORY_TITLE_ID = "category_title_id"
const val KEY_CATEGORY_FOLDER_CONTENTS = "category_folder_contents"
const val KEY_CATEGORY_FOLDER_INFO_TITLE = "category_folder_info_title"
const val KEY_CATEGORY_MOVE_SHORTCUT_ON_CLICK = "category_move_shortcut_on_click"
const val KEY_CATEGORY_SHORTCUT_TARGET = "category_shortcut_target"
const val KEY_CATEGORY_SHORTCUT_ITEM_INFO = "category_shortcut_item_info"
const val KEY_CATEGORY_ALERT_SINGLE_CHOICE = "category_alert_single_choice"
const val KEY_CATEGORY_MOVE_ADAPTER_CTOR = "category_move_adapter_ctor"
const val KEY_CATEGORY_MOVE_LISTENER_ON_CLICK = "category_move_listener_on_click"
const val KEY_CATEGORY_MOVE_LISTENER_IDS = "category_move_listener_ids"
const val KEY_CATEGORY_SINGLE_CHOICE_LAYOUT = "category_single_choice_layout"
const val KEY_CATEGORY_MOVE_HELPER_PERFORM = "category_move_helper_perform"
const val KEY_CATEGORY_MOVE_CONTACTS = "category_move_contacts"
const val KEY_CATEGORY_INVALIDATE_FINGERPRINT = "category_invalidate_fingerprint"
const val KEY_CATEGORY_GET_APPS_STORE = "category_get_apps_store"
const val KEY_CATEGORY_NOTIFY_UPDATE = "category_notify_update"
const val KEY_CATEGORY_TAB_ID = "category_tab_id"
const val KEY_CATEGORY_DRAWER_LAYOUT_ID = "category_drawer_layout_id"
const val KEY_CATEGORY_FORM_BUTTON_ID = "category_form_button_id"
const val KEY_CATEGORY_REMOVE_BUTTON_ID = "category_remove_button_id"
const val KEY_CATEGORY_POPUP_THEME_ID = "category_popup_theme_id"
const val KEY_CATEGORY_COUI_POPUP_WINDOW_CLASS = "category_coui_popup_window_class"
const val KEY_CATEGORY_COUI_POPUP_SET_ITEMS = "category_coui_popup_set_items"
const val KEY_CATEGORY_COUI_POPUP_SET_CLICK = "category_coui_popup_set_click"
const val KEY_CATEGORY_COUI_POPUP_SHOW = "category_coui_popup_show"
const val KEY_CATEGORY_COUI_POPUP_ITEM_CLASS = "category_coui_popup_item_class"
const val KEY_CATEGORY_COUI_POPUP_ITEM_CTOR = "category_coui_popup_item_ctor"
const val KEY_CATEGORY_COUI_POPUP_ITEM_TITLE = "category_coui_popup_item_title"
const val KEY_CATEGORY_COUI_POPUP_ITEM_CHECKED = "category_coui_popup_item_checked"
const val KEY_CATEGORY_COUI_POPUP_ITEM_ENABLED = "category_coui_popup_item_enabled"
const val KEY_CATEGORY_COUI_POPUP_ITEM_TYPE = "category_coui_popup_item_type"
const val KEY_CATEGORY_COUI_POPUP_ITEM_ICON = "category_coui_popup_item_icon"
const val KEY_CATEGORY_COUI_POPUP_CONTAINERS = "category_coui_popup_containers"
const val KEY_CATEGORY_COUI_BLUR_BUILDER_FIELD = "category_coui_blur_builder_field"
const val KEY_CATEGORY_COUI_BLUR_ENABLE = "category_coui_blur_enable"
const val KEY_CATEGORY_COUI_ANIM_LEVEL_CLASS = "category_coui_anim_level_class"
const val KEY_CATEGORY_COUI_ROUND_LAYOUT_CLASS = "category_coui_round_layout_class"
const val KEY_CATEGORY_GRID_SET_APPS_PER_ROW = "category_grid_set_apps_per_row"
const val KEY_CATEGORY_GRID_SET_SPAN_COUNT = "category_grid_set_span_count"
const val KEY_CATEGORY_GRID_ADAPTER_APPS = "category_grid_adapter_apps"
const val KEY_CATEGORY_ICON_BIND = "category_icon_bind"
const val KEY_CATEGORY_ICON_GET_COLUMN = "category_icon_get_column"
const val KEY_CATEGORY_ICON_GET_MAX_CHILD = "category_icon_get_max_child"
const val KEY_CATEGORY_ICON_ON_MEASURE = "category_icon_on_measure"
const val KEY_CATEGORY_ICON_ON_LAYOUT = "category_icon_on_layout"
const val KEY_CATEGORY_ICON_DISPLAY = "category_icon_display"
const val KEY_CATEGORY_ICON_WIDTH = "category_icon_width"
const val KEY_CATEGORY_ICON_NEEDS_BLUR = "category_icon_needs_blur"
const val KEY_CATEGORY_ICON_OLD_ITEM = "category_icon_old_item"
const val KEY_CATEGORY_ICON_TABLET_LAYOUT = "category_icon_tablet_layout"
const val KEY_CATEGORY_DIMEN_FOLDER_PADDING = "category_dimen_folder_padding"
const val KEY_CATEGORY_POOL_OBTAIN_PREVIEW_CHILD = "category_pool_obtain_preview_child"
const val KEY_CATEGORY_STACKED_TEXT_VIEW_CLASS = "category_stacked_text_view_class"
const val KEY_CATEGORY_GRID_SPAN_SIZER_GET = "category_grid_span_sizer_get"
const val KEY_CATEGORY_GRID_SPAN_SIZER_ADAPTER = "category_grid_span_sizer_adapter"
const val KEY_CATEGORY_TOUCH_MOVEMENT_FLAGS = "category_touch_movement_flags"
const val KEY_CATEGORY_2D_LM_CLASS = "category_2d_lm_class"
const val KEY_CATEGORY_2D_IS_CATEGORY = "category_2d_is_category"
const val KEY_CATEGORY_2D_IN_DRAG_STATE = "category_2d_in_drag_state"
const val KEY_CATEGORY_2D_ADAPTER_FIELD = "category_2d_adapter_field"
const val KEY_CATEGORY_2D_ON_LAYOUT_CHILDREN = "category_2d_on_layout_children"
const val KEY_CATEGORY_2D_SCROLL_VERTICALLY = "category_2d_scroll_vertically"
const val KEY_CATEGORY_2D_PREDICTIVE_ANIM = "category_2d_predictive_anim"
const val KEY_CATEGORY_2D_COMPUTE_OFFSET = "category_2d_compute_offset"
const val KEY_CATEGORY_2D_COMPUTE_EXTENT = "category_2d_compute_extent"
const val KEY_CATEGORY_2D_COMPUTE_RANGE = "category_2d_compute_range"
const val KEY_CATEGORY_2D_SCROLL_TO_POS = "category_2d_scroll_to_pos"
const val KEY_CATEGORY_2D_SCROLL_TO_POS_OFFSET = "category_2d_scroll_to_pos_offset"
const val KEY_CATEGORY_2D_RECYCLER_GET_VIEW = "category_2d_recycler_get_view"
const val KEY_CATEGORY_2D_STATE_GET_COUNT = "category_2d_state_get_count"
const val KEY_CATEGORY_2D_DETACH_AND_SCRAP = "category_2d_detach_and_scrap"
const val KEY_CATEGORY_2D_REMOVE_AND_RECYCLE = "category_2d_remove_and_recycle"
const val KEY_CATEGORY_2D_ADD_VIEW = "category_2d_add_view"
const val KEY_CATEGORY_2D_LAYOUT_DECORATED = "category_2d_layout_decorated"
const val KEY_CATEGORY_2D_OFFSET_VERTICAL = "category_2d_offset_vertical"
const val KEY_CATEGORY_2D_GET_POSITION = "category_2d_get_position"
const val KEY_CATEGORY_2D_GET_CHILD_COUNT = "category_2d_get_child_count"
const val KEY_CATEGORY_2D_GET_CHILD_AT = "category_2d_get_child_at"
const val KEY_CATEGORY_2D_GET_WIDTH = "category_2d_get_width"
const val KEY_CATEGORY_2D_GET_HEIGHT = "category_2d_get_height"
const val KEY_CATEGORY_2D_GET_PADDING_LEFT = "category_2d_get_padding_left"
const val KEY_CATEGORY_2D_GET_PADDING_TOP = "category_2d_get_padding_top"
const val KEY_CATEGORY_2D_GET_PADDING_RIGHT = "category_2d_get_padding_right"
const val KEY_CATEGORY_2D_GET_PADDING_BOTTOM = "category_2d_get_padding_bottom"
const val KEY_CATEGORY_TOUCH_HELPER_CLASS = "category_touch_helper_class"
const val KEY_CATEGORY_TOUCH_HELPER_RV = "category_touch_helper_rv"
const val KEY_CATEGORY_TOUCH_GESTURE_LONG_PRESS = "category_touch_gesture_long_press"
const val KEY_CATEGORY_TOUCH_GESTURE_OUTER = "category_touch_gesture_outer"
const val KEY_CATEGORY_TOUCH_LISTENER_INTERCEPT = "category_touch_listener_intercept"
const val KEY_CATEGORY_TOUCH_LISTENER_TOUCH = "category_touch_listener_touch"
const val KEY_CATEGORY_LAUNCHER_PAUSE = "category_launcher_pause"
const val KEY_CATEGORY_LAUNCHER_STOP = "category_launcher_stop"
const val KEY_CATEGORY_LAUNCHER_BACK_PRESSED = "category_launcher_back_pressed"
const val KEY_CATEGORY_LAUNCHER_GET_DRAG_LAYER = "category_launcher_get_drag_layer"
const val KEY_CATEGORY_ALLAPPS_SHOW_FOLDER_BLUR = "category_allapps_show_folder_blur"
const val KEY_CATEGORY_ALLAPPS_HIDE_FOLDER_BLUR = "category_allapps_hide_folder_blur"
const val KEY_CATEGORY_CUSTOM_WIDGET_CLASS = "category_custom_widget_class"
const val KEY_CATEGORY_CUSTOM_WIDGET_ON_MEASURE = "category_custom_widget_on_measure"
const val KEY_CATEGORY_CUSTOM_WIDGET_ON_LAYOUT = "category_custom_widget_on_layout"
const val KEY_CATEGORY_CUSTOM_WIDGET_CORNER_RECT = "category_custom_widget_corner_rect"
const val KEY_CATEGORY_CUSTOM_WIDGET_SCALE_X = "category_custom_widget_scale_x"
const val KEY_CATEGORY_CUSTOM_WIDGET_SCALE_Y = "category_custom_widget_scale_y"

val CATEGORY_MODE_HOOK_KEYS: List<String> = listOf(
    KEY_CATEGORY_RECENT_GATE,
    KEY_CATEGORY_TITLE,
    KEY_CATEGORY_ORDER,
    KEY_CATEGORY_ENUM_CLASS,
    KEY_CATEGORY_SUGGESTION_ALIAS,
    KEY_CATEGORY_PREDICTION_ALIAS,
    KEY_CATEGORY_ALIAS_METHOD,
    KEY_CATEGORY_OTHER_RESOLVER,
    KEY_CATEGORY_SET_TYPE,
    KEY_CATEGORY_TARGET_COMPONENT,
    KEY_CATEGORY_TARGET_USER,
    KEY_CATEGORY_APP_INFO,
    KEY_CATEGORY_RESOURCES_GET_STRING,
    KEY_CATEGORY_TAB_STRING,
    KEY_CATEGORY_REFILL,
    KEY_CATEGORY_LAUNCHER_APPS_LIST,
    KEY_CATEGORY_ITEMS,
    KEY_CATEGORY_PAGE,
    KEY_CATEGORY_ITEM_CTOR,
    KEY_CATEGORY_ITEM_TYPE,
    KEY_CATEGORY_ITEM_VIEW_TYPE,
    KEY_CATEGORY_APPS_FIELD,
    KEY_CATEGORY_ITEM_APPS_FIELD,
    KEY_CATEGORY_TAB_CLASS,
    KEY_CATEGORY_TAB_POSITION,
    KEY_CATEGORY_CONTAINER_CLASS,
    KEY_CATEGORY_ACTIVE_ADAPTER,
    KEY_CATEGORY_SELECTED_VIEWS,
    KEY_CATEGORY_GRID_ADAPTER_CLASS,
    KEY_CATEGORY_SHOW_SELECTED,
    KEY_CATEGORY_UPDATE_SELECTION,
    KEY_CATEGORY_CLEAR_SELECTED,
    KEY_CATEGORY_ADAPTER_CONTEXT,
    KEY_CATEGORY_LAUNCHER_CLASS,
    KEY_CATEGORY_APPS_VIEW,
    KEY_CATEGORY_DRAWER_BUTTON_CLASS,
    KEY_CATEGORY_DRAWER_INFLATED,
    KEY_CATEGORY_MENU_ITEMS,
    KEY_CATEGORY_MENU_DATA,
    KEY_CATEGORY_MENU_POPUP,
    KEY_CATEGORY_PROVIDER_BIND,
    KEY_CATEGORY_PROVIDER_APPS,
    KEY_CATEGORY_PROVIDER_APPS_FOR_CATEGORY,
    KEY_CATEGORY_APPS_LIST_ADAPTER,
    KEY_CATEGORY_GET_LAYOUT_MANAGER,
    KEY_CATEGORY_SPAN_LOOKUP_FIELD,
    KEY_CATEGORY_SPAN_COUNT_METHOD,
    KEY_CATEGORY_LAUNCHER_RESUME,
    KEY_CATEGORY_ACTIVITY_CONTEXT,
    KEY_CATEGORY_WIDGET_CELL_LAYOUT,
    KEY_CATEGORY_WIDGET_CELL_APPLY,
    KEY_CATEGORY_WIDGET_CATALOG_SET,
    KEY_CATEGORY_WIDGET_CATALOG_LAUNCHER_PROVIDER,
    KEY_CATEGORY_WIDGET_CATALOG_ALL_WIDGETS,
    KEY_CATEGORY_WIDGET_CATALOG_ROW_PACKAGE,
    KEY_CATEGORY_WIDGET_CATALOG_ROW_WIDGETS,
    KEY_CATEGORY_WIDGET_CATALOG_PACKAGE_NAME,
    KEY_CATEGORY_WIDGET_CATALOG_WIDGET_LABEL,
    KEY_CATEGORY_WIDGET_CATALOG_WIDGET_SPAN_X,
    KEY_CATEGORY_WIDGET_CATALOG_WIDGET_SPAN_Y,
    KEY_CATEGORY_WIDGET_CATALOG_WIDGET_INFO,
    KEY_CATEGORY_WIDGET_CATALOG_WIDGET_CARD,
    KEY_CATEGORY_WIDGET_CATALOG_PROVIDER,
    KEY_CATEGORY_ITEM_ORDER_FIELD,
    KEY_CATEGORY_SAVE_ORDER,
    KEY_CATEGORY_TOUCH_ON_MOVE,
    KEY_CATEGORY_FOLDER_INFLATE,
    KEY_CATEGORY_FOLDER_BIND,
    KEY_CATEGORY_FOLDER_INTERCEPT_TOUCH,
    KEY_CATEGORY_FOLDER_NAME,
    KEY_CATEGORY_FOLDER_CONTENT_ROOT,
    KEY_CATEGORY_FOLDER_INFO,
    KEY_CATEGORY_FOLDER_GROUP,
    KEY_CATEGORY_FOLDER_SET_NAME_PARAM,
    KEY_CATEGORY_FOLDER_SET_NAME_PADDING,
    KEY_CATEGORY_FOLDER_ANIMATE_OPEN,
    KEY_CATEGORY_FOLDER_CLOSE,
    KEY_CATEGORY_FOLDER_HANDLE_CLOSE,
    KEY_CATEGORY_FOLDER_CLOSE_COMPLETE,
    KEY_CATEGORY_FOLDER_IS_OPEN,
    KEY_CATEGORY_FOLDER_IS_ANIMATING_CLOSED,
    KEY_CATEGORY_FOLDER_GET_OPEN,
    KEY_CATEGORY_FOLDER_GET_ICON,
    KEY_CATEGORY_FOLDER_UPDATE_INFO,
    KEY_CATEGORY_ICON_BOUND_ENUM,
    KEY_CATEGORY_LAYOUT_CLASS,
    KEY_CATEGORY_LAYOUT_TYPE,
    KEY_CATEGORY_DIFF_CONTENTS_SAME,
    KEY_CATEGORY_DIFF_NEW_LIST,
    KEY_CATEGORY_ADAPTER_RV,
    KEY_CATEGORY_TITLE_ID,
    KEY_CATEGORY_FOLDER_CONTENTS,
    KEY_CATEGORY_FOLDER_INFO_TITLE,
    KEY_CATEGORY_MOVE_SHORTCUT_ON_CLICK,
    KEY_CATEGORY_SHORTCUT_TARGET,
    KEY_CATEGORY_SHORTCUT_ITEM_INFO,
    KEY_CATEGORY_ALERT_SINGLE_CHOICE,
    KEY_CATEGORY_MOVE_ADAPTER_CTOR,
    KEY_CATEGORY_MOVE_LISTENER_ON_CLICK,
    KEY_CATEGORY_MOVE_LISTENER_IDS,
    KEY_CATEGORY_SINGLE_CHOICE_LAYOUT,
    KEY_CATEGORY_MOVE_HELPER_PERFORM,
    KEY_CATEGORY_MOVE_CONTACTS,
    KEY_CATEGORY_INVALIDATE_FINGERPRINT,
    KEY_CATEGORY_GET_APPS_STORE,
    KEY_CATEGORY_NOTIFY_UPDATE,
    KEY_CATEGORY_TAB_ID,
    KEY_CATEGORY_DRAWER_LAYOUT_ID,
    KEY_CATEGORY_FORM_BUTTON_ID,
    KEY_CATEGORY_REMOVE_BUTTON_ID,
    KEY_CATEGORY_POPUP_THEME_ID,
    KEY_CATEGORY_COUI_POPUP_WINDOW_CLASS,
    KEY_CATEGORY_COUI_POPUP_SET_ITEMS,
    KEY_CATEGORY_COUI_POPUP_SET_CLICK,
    KEY_CATEGORY_COUI_POPUP_SHOW,
    KEY_CATEGORY_COUI_POPUP_ITEM_CLASS,
    KEY_CATEGORY_COUI_POPUP_ITEM_CTOR,
    KEY_CATEGORY_COUI_POPUP_ITEM_TITLE,
    KEY_CATEGORY_COUI_POPUP_ITEM_CHECKED,
    KEY_CATEGORY_COUI_POPUP_ITEM_ENABLED,
    KEY_CATEGORY_COUI_POPUP_ITEM_TYPE,
    KEY_CATEGORY_COUI_POPUP_ITEM_ICON,
    KEY_CATEGORY_COUI_POPUP_CONTAINERS,
    KEY_CATEGORY_COUI_BLUR_BUILDER_FIELD,
    KEY_CATEGORY_COUI_BLUR_ENABLE,
    KEY_CATEGORY_COUI_ANIM_LEVEL_CLASS,
    KEY_CATEGORY_COUI_ROUND_LAYOUT_CLASS,
    KEY_CATEGORY_GRID_SET_APPS_PER_ROW,
    KEY_CATEGORY_GRID_SET_SPAN_COUNT,
    KEY_CATEGORY_GRID_ADAPTER_APPS,
    KEY_CATEGORY_ICON_BIND,
    KEY_CATEGORY_ICON_GET_COLUMN,
    KEY_CATEGORY_ICON_GET_MAX_CHILD,
    KEY_CATEGORY_ICON_ON_MEASURE,
    KEY_CATEGORY_ICON_ON_LAYOUT,
    KEY_CATEGORY_ICON_DISPLAY,
    KEY_CATEGORY_ICON_WIDTH,
    KEY_CATEGORY_ICON_NEEDS_BLUR,
    KEY_CATEGORY_ICON_OLD_ITEM,
    KEY_CATEGORY_ICON_TABLET_LAYOUT,
    KEY_CATEGORY_DIMEN_FOLDER_PADDING,
    KEY_CATEGORY_POOL_OBTAIN_PREVIEW_CHILD,
    KEY_CATEGORY_STACKED_TEXT_VIEW_CLASS,
    KEY_CATEGORY_GRID_SPAN_SIZER_GET,
    KEY_CATEGORY_GRID_SPAN_SIZER_ADAPTER,
    KEY_CATEGORY_TOUCH_MOVEMENT_FLAGS,
    KEY_CATEGORY_2D_LM_CLASS,
    KEY_CATEGORY_2D_IS_CATEGORY,
    KEY_CATEGORY_2D_IN_DRAG_STATE,
    KEY_CATEGORY_2D_ADAPTER_FIELD,
    KEY_CATEGORY_2D_ON_LAYOUT_CHILDREN,
    KEY_CATEGORY_2D_SCROLL_VERTICALLY,
    KEY_CATEGORY_2D_PREDICTIVE_ANIM,
    KEY_CATEGORY_2D_COMPUTE_OFFSET,
    KEY_CATEGORY_2D_COMPUTE_EXTENT,
    KEY_CATEGORY_2D_COMPUTE_RANGE,
    KEY_CATEGORY_2D_SCROLL_TO_POS,
    KEY_CATEGORY_2D_SCROLL_TO_POS_OFFSET,
    KEY_CATEGORY_2D_RECYCLER_GET_VIEW,
    KEY_CATEGORY_2D_STATE_GET_COUNT,
    KEY_CATEGORY_2D_DETACH_AND_SCRAP,
    KEY_CATEGORY_2D_REMOVE_AND_RECYCLE,
    KEY_CATEGORY_2D_ADD_VIEW,
    KEY_CATEGORY_2D_LAYOUT_DECORATED,
    KEY_CATEGORY_2D_OFFSET_VERTICAL,
    KEY_CATEGORY_2D_GET_POSITION,
    KEY_CATEGORY_2D_GET_CHILD_COUNT,
    KEY_CATEGORY_2D_GET_CHILD_AT,
    KEY_CATEGORY_2D_GET_WIDTH,
    KEY_CATEGORY_2D_GET_HEIGHT,
    KEY_CATEGORY_2D_GET_PADDING_LEFT,
    KEY_CATEGORY_2D_GET_PADDING_TOP,
    KEY_CATEGORY_2D_GET_PADDING_RIGHT,
    KEY_CATEGORY_2D_GET_PADDING_BOTTOM,
    KEY_CATEGORY_TOUCH_HELPER_CLASS,
    KEY_CATEGORY_TOUCH_HELPER_RV,
    KEY_CATEGORY_TOUCH_GESTURE_LONG_PRESS,
    KEY_CATEGORY_TOUCH_GESTURE_OUTER,
    KEY_CATEGORY_TOUCH_LISTENER_INTERCEPT,
    KEY_CATEGORY_TOUCH_LISTENER_TOUCH,
    KEY_CATEGORY_LAUNCHER_PAUSE,
    KEY_CATEGORY_LAUNCHER_STOP,
    KEY_CATEGORY_LAUNCHER_BACK_PRESSED,
    KEY_CATEGORY_LAUNCHER_GET_DRAG_LAYER,
    KEY_CATEGORY_ALLAPPS_SHOW_FOLDER_BLUR,
    KEY_CATEGORY_ALLAPPS_HIDE_FOLDER_BLUR,
    KEY_CATEGORY_CUSTOM_WIDGET_CLASS,
    KEY_CATEGORY_CUSTOM_WIDGET_ON_MEASURE,
    KEY_CATEGORY_CUSTOM_WIDGET_ON_LAYOUT,
    KEY_CATEGORY_CUSTOM_WIDGET_CORNER_RECT,
    KEY_CATEGORY_CUSTOM_WIDGET_SCALE_X,
    KEY_CATEGORY_CUSTOM_WIDGET_SCALE_Y,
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
    MEMORY_HOOK_KEYS + RECENTS_HOOK_KEYS + COLOR_FILTER_HOOK_KEYS +
        CATEGORY_MODE_HOOK_KEYS + DOCKER_BG_HOOK_KEYS
