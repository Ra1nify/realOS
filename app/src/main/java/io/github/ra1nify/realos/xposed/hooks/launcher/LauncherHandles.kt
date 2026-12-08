package io.github.ra1nify.realos.xposed.hooks.launcher

import io.github.ra1nify.realos.xposed.symbol.ConstructorDescriptor
import io.github.ra1nify.realos.xposed.symbol.FieldDescriptor
import io.github.ra1nify.realos.xposed.symbol.MethodDescriptor
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method

/** Reflection handles for drawer color filtering. */
data class ColorFilterHandles(
    val themeGateMethod: Method? = null,
    val baseGateMethod: Method? = null,
    val nightIconMethod: Method? = null,
    val darkIconFlagMethod: Method? = null,
    val parseColorDataMethod: Method? = null,
    val bitmapField: Field? = null,
    val iconField: Field? = null,
    val bucketMethod: Method? = null,
    val colorInfoConstructor: Constructor<*>? = null,
    val arrangeColorClass: Class<*>? = null,
    val parseAllColorDatasMethod: Method? = null,
    val colorDatasField: Field? = null,
    val iconTypesField: Field? = null,
    val pkgToComponentKeyField: Field? = null,
    val iconConfigFactoryMethod: Method? = null,
    val iconConfigField: Field? = null,
    val iconConfigCopyMethod: Method? = null,
    val iconConfigHasChangedMethod: Method? = null
)

/** Reflection handles for the launcher combination mode. */
data class CategoryModeHandles(
    val recentInstallGateMethod: Method? = null,
    val categoryTitleMethod: Method? = null,
    val categoryOrderMethod: Method? = null,
    val categoryEnumClass: Class<*>? = null,
    val suggestionAliasField: Field? = null,
    val predictionAliasField: Field? = null,
    val categoryAliasMethod: Method? = null,
    val otherCategoryMethod: Method? = null,
    val setCategoryTypeMethod: Method? = null,
    val targetComponentMethod: Method? = null,
    val targetUserMethod: Method? = null,
    val appInfoClass: Class<*>? = null,
    val resourcesGetStringMethod: Method? = null,
    val categoryTabStringId: Int = 0,
    val recentRefillMethod: Method? = null,
    val categoryItemsField: Field? = null,
    val categoryPageField: Field? = null,
    val categoryItemConstructor: Constructor<*>? = null,
    val categoryItemTypeField: Field? = null,
    val categoryItemViewTypeField: Field? = null,
    val appsField: Field? = null,
    val categoryItemAppsField: Field? = null,
    val categoryTabClass: Class<*>? = null,
    val categoryTabPositionMethod: Method? = null,
    val launcherContainerClass: Class<*>? = null,
    val activeAdapterMethod: Method? = null,
    val selectedViewsMethod: Method? = null,
    val gridAdapterClass: Class<*>? = null,
    val showSelectedViewsMethod: Method? = null,
    val updateSelectionButtonsMethod: Method? = null,
    val clearSelectedViewsMethod: Method? = null,
    val adapterContextField: Field? = null,
    val launcherClass: Class<*>? = null,
    val appsViewMethod: Method? = null,
    val pageDrawerButtonClass: Class<*>? = null,
    val pageDrawerInflatedMethod: Method? = null,
    val categoryMenuItemsField: Field? = null,
    val categoryMenuDataMethod: Method? = null,
    val categoryMenuPopupField: Field? = null,
    val categoryBindMethod: Method? = null,
    val categoryProviderAppsField: Field? = null,
    val categoryProviderAppsForCategoryMethod: Method? = null,
    val categoryAppsListAdapterField: Field? = null,
    val categoryGetLayoutManagerMethod: Method? = null,
    val categorySpanLookupField: Field? = null,
    val categorySpanCountMethod: Method? = null,
    val launcherResumeMethod: Method? = null,
    val activityContextField: Field? = null,
    val widgetCellLayoutId: Int = 0,
    val widgetCellApplyMethod: Method? = null,
    val widgetCatalogSetMethod: Method? = null,
    val widgetCatalogLauncherProviderMethod: Method? = null,
    val widgetCatalogAllWidgetsMethod: Method? = null,
    val widgetCatalogRowPackageField: Field? = null,
    val widgetCatalogRowWidgetsField: Field? = null,
    val widgetCatalogPackageNameField: Field? = null,
    val widgetCatalogWidgetLabelField: Field? = null,
    val widgetCatalogWidgetSpanXField: Field? = null,
    val widgetCatalogWidgetSpanYField: Field? = null,
    val widgetCatalogWidgetInfoField: Field? = null,
    val widgetCatalogWidgetCardField: Field? = null,
    val widgetCatalogProviderField: Field? = null,
    val categoryItemOrderField: Field? = null,
    val categorySaveOrderMethod: Method? = null,
    val categoryTouchOnMoveMethod: Method? = null,
    val categoryFolderInflateMethod: Method? = null,
    val categoryFolderBindMethod: Method? = null,
    val categoryFolderInterceptTouchMethod: Method? = null,
    val categoryFolderNameField: Field? = null,
    val categoryFolderContentRootField: Field? = null,
    val categoryFolderInfoField: Field? = null,
    val categoryFolderGroupMethod: Method? = null,
    val categoryFolderSetNameParamMethod: Method? = null,
    val categoryFolderSetNamePaddingMethod: Method? = null,
    val categoryFolderAnimateOpenMethod: Method? = null,
    val categoryFolderCloseMethod: Method? = null,
    val categoryFolderHandleCloseMethod: Method? = null,
    val categoryFolderCloseCompleteMethod: Method? = null,
    val categoryFolderIsOpenField: Field? = null,
    val categoryFolderIsAnimatingClosedField: Field? = null,
    val categoryFolderGetOpenMethod: Method? = null,
    val categoryFolderGetIconMethod: Method? = null,
    val categoryFolderUpdateInfoMethod: Method? = null,
    val categoryIconBoundEnumMethod: Method? = null,
    val categoryLayoutClass: Class<*>? = null,
    val categoryLayoutTypeField: Field? = null,
    val categoryDiffContentsSameMethod: Method? = null,
    val categoryDiffNewListField: Field? = null,
    val categoryAdapterRecyclerViewField: Field? = null,
    val categoryTitleId: Int = 0,
    val folderInfoContentsField: Field? = null,
    val folderInfoTitleField: Field? = null,
    val moveCategoryOnClickMethod: Method? = null,
    val shortcutTargetField: Field? = null,
    val shortcutItemInfoField: Field? = null,
    val alertPopupSingleChoiceMethod: Method? = null,
    val moveAdapterCtor: Constructor<*>? = null,
    val moveListenerOnClickMethod: Method? = null,
    val moveListenerIdsField: Field? = null,
    val categorySingleChoiceLayoutId: Int = 0,
    val categoryMoveHelperMethod: Method? = null,
    val categoryMoveResolveContactsMethod: Method? = null,
    val invalidateCategoryFingerprintMethod: Method? = null,
    val getAppsStoreMethod: Method? = null,
    val appsStoreNotifyUpdateMethod: Method? = null,
    val categoryTabId: Int = 0,
    val pageDrawerLayoutId: Int = 0,
    val formButtonId: Int = 0,
    val removeButtonId: Int = 0,
    val categoryPopupThemeId: Int = 0,
    val couiPopupWindowClass: Class<*>? = null,
    val couiPopupSetItemListMethod: Method? = null,
    val couiPopupSetItemClickMethod: Method? = null,
    val couiPopupShowMethod: Method? = null,
    val couiPopupItemClass: Class<*>? = null,
    val couiPopupItemCtor: Constructor<*>? = null,
    val couiPopupItemTitleField: Field? = null,
    val couiPopupItemCheckedField: Field? = null,
    val couiPopupItemEnabledField: Field? = null,
    val couiPopupItemTypeField: Field? = null,
    val couiPopupItemIconDrawableField: Field? = null,
    val couiPopupContainerFields: List<Field> = emptyList(),
    val couiRoundLayoutBlurBuilderField: Field? = null,
    val couiBlurBuilderEnableMethod: Method? = null,
    val couiAnimLevelMidEnd: Any? = null,
    val couiRoundLayoutClass: Class<*>? = null,
    val gridSetAppsPerRowMethod: Method? = null,
    val gridLayoutSetSpanCountMethod: Method? = null,
    val gridAdapterAppsField: Field? = null,
    val categoryIconBindMethod: Method? = null,
    val categoryIconGetColumnMethod: Method? = null,
    val categoryIconGetMaxChildMethod: Method? = null,
    val categoryIconOnMeasureMethod: Method? = null,
    val categoryIconOnLayoutMethod: Method? = null,
    val categoryIconDisplayField: Field? = null,
    val categoryIconWidthField: Field? = null,
    val categoryIconNeedsBlurField: Field? = null,
    val categoryIconOldItemField: Field? = null,
    val categoryIconTabletLayoutField: Field? = null,
    val categoryDimenFolderPaddingMethod: Method? = null,
    val drawerPoolObtainPreviewChildMethod: Method? = null,
    val categoryStackedTextViewClass: Class<*>? = null,
    val gridSpanSizerGetSpanSizeMethod: Method? = null,
    val gridSpanSizerAdapterField: Field? = null,
    val categoryTouchGetMovementFlagsMethod: Method? = null,
    val appsGridLayoutManagerClass: Class<*>? = null,
    val appsGridIsCategoryField: Field? = null,
    val appsGridInDragStateField: Field? = null,
    val appsGridAdapterField: Field? = null,
    val gridOnLayoutChildrenMethod: Method? = null,
    val gridScrollVerticallyByMethod: Method? = null,
    val gridSupportsPredictiveAnimMethod: Method? = null,
    val linearComputeVerticalOffsetMethod: Method? = null,
    val linearComputeVerticalExtentMethod: Method? = null,
    val linearComputeVerticalRangeMethod: Method? = null,
    val linearScrollToPositionMethod: Method? = null,
    val linearScrollToPositionWithOffsetMethod: Method? = null,
    val recyclerGetViewForPositionMethod: Method? = null,
    val stateGetItemCountMethod: Method? = null,
    val layoutMgrDetachAndScrapMethod: Method? = null,
    val layoutMgrRemoveAndRecycleMethod: Method? = null,
    val layoutMgrAddViewMethod: Method? = null,
    val layoutMgrLayoutDecoratedMethod: Method? = null,
    val layoutMgrOffsetChildrenVerticalMethod: Method? = null,
    val layoutMgrGetPositionMethod: Method? = null,
    val layoutMgrGetChildCountMethod: Method? = null,
    val layoutMgrGetChildAtMethod: Method? = null,
    val layoutMgrGetWidthMethod: Method? = null,
    val layoutMgrGetHeightMethod: Method? = null,
    val layoutMgrGetPaddingLeftMethod: Method? = null,
    val layoutMgrGetPaddingTopMethod: Method? = null,
    val layoutMgrGetPaddingRightMethod: Method? = null,
    val layoutMgrGetPaddingBottomMethod: Method? = null,
    val itemTouchHelperClass: Class<*>? = null,
    val itemTouchRecyclerViewField: Field? = null,
    val itemTouchGestureOnLongPressMethod: Method? = null,
    val itemTouchGestureOuterField: Field? = null,
    val itemTouchListenerInterceptMethod: Method? = null,
    val itemTouchListenerTouchMethod: Method? = null,
    val launcherPauseMethod: Method? = null,
    val launcherStopMethod: Method? = null,
    val launcherBackPressedMethod: Method? = null,
    val launcherGetDragLayerMethod: Method? = null,
    val allAppsShowFolderBlurMethod: Method? = null,
    val allAppsHideFolderBlurMethod: Method? = null,
    val customWidgetHostViewClass: Class<*>? = null,
    val customWidgetOnMeasureMethod: Method? = null,
    val customWidgetOnLayoutMethod: Method? = null,
    val customWidgetCornerRectField: Field? = null,
    val customWidgetChildScaleXField: Field? = null,
    val customWidgetChildScaleYField: Field? = null,
) {
    val isCategory2DLayoutReady: Boolean
        get() = appsGridLayoutManagerClass != null &&
            appsGridIsCategoryField != null &&
            appsGridAdapterField != null &&
            gridAdapterAppsField != null &&
            categoryItemsField != null &&
            categoryItemTypeField != null &&
            categoryItemViewTypeField != null &&
            gridOnLayoutChildrenMethod != null &&
            gridScrollVerticallyByMethod != null &&
            gridSupportsPredictiveAnimMethod != null &&
            linearComputeVerticalOffsetMethod != null &&
            linearComputeVerticalExtentMethod != null &&
            linearComputeVerticalRangeMethod != null &&
            linearScrollToPositionMethod != null &&
            linearScrollToPositionWithOffsetMethod != null &&
            recyclerGetViewForPositionMethod != null &&
            stateGetItemCountMethod != null &&
            layoutMgrDetachAndScrapMethod != null &&
            layoutMgrRemoveAndRecycleMethod != null &&
            layoutMgrAddViewMethod != null &&
            layoutMgrLayoutDecoratedMethod != null &&
            layoutMgrOffsetChildrenVerticalMethod != null &&
            layoutMgrGetPositionMethod != null &&
            layoutMgrGetChildCountMethod != null &&
            layoutMgrGetChildAtMethod != null &&
            layoutMgrGetWidthMethod != null &&
            layoutMgrGetHeightMethod != null &&
            layoutMgrGetPaddingLeftMethod != null &&
            layoutMgrGetPaddingTopMethod != null &&
            layoutMgrGetPaddingRightMethod != null &&
            layoutMgrGetPaddingBottomMethod != null
}

/** Reflection handles for the hotseat background layer. */
data class DockerBgHandles(
    val hotseatClass: Class<*>? = null,
    val onMeasureMethod: Method? = null,
    val setDockerBackgroundMethod: Method? = null,
    val bgDrawableField: Field? = null,
    val blurPropField: Field? = null,
    val shortcutsField: Field? = null,
    val updateBlurParamsMethod: Method? = null,
    val updateBoundsMethod: Method? = null,
    val prepareBlurBaseMethod: Method? = null,
    val isSupportNewBlurMethod: Method? = null,
    val setBlurParamsPropsMethod: Method? = null,
    val setBlurParamsRenderMethod: Method? = null,
    val normalizerMethod: Method? = null,
    val radiusFactorField: Field? = null
)

/**
 * Reflection handles restored from [LauncherSymbols].
 *
 * Kept apart from the descriptor layer: descriptors serialize to cache, handles do not and bind
 * to a specific `ClassLoader`. Each process start restores descriptors into handles and records
 * failed hook points in [failedKeys]; the business layer short-circuits per hook point.
 */
data class LauncherHandles(
    /** `com.oplus.quickstep.views.OplusClearAllPanelView` */
    val clearAllPanelClass: Class<*>? = null,

    /** Memory panel refresh entry `(boolean) -> void` */
    val refreshMemoryMethod: Method? = null,

    /** Memory text TextView field */
    val memoryTextViewField: Field? = null,

    /** Frame animation ValueAnimator field */
    val memoryAnimatorField: Field? = null,

    /** All no-arg boolean methods of the memory manager (show allowed / detail needed) */
    val memoryGateMethods: List<Method> = emptyList(),

    /** Memory manager update method `() -> void` */
    val memoryManagerUpdateMethod: Method? = null,

    /** Memory manager display-allowed field (final boolean) */
    val memoryAllowField: Field? = null,

    /** `LockSettingFragment` */
    val lockSettingFragmentClass: Class<*>? = null,
    val lockSettingOnCreateViewMethod: Method? = null,
    val lockSettingOnResumeMethod: Method? = null,
    val lockSettingOnPreferenceChangeMethod: Method? = null,
    val lockSettingUpdateMemorySwitchMethod: Method? = null,

    /** `androidx.preference.Preference` */
    val preferenceClass: Class<*>? = null,
    val preferenceSetVisibleMethod: Method? = null,
    val preferenceGroupAddMethod: Method? = null,
    val preferenceGroupFindMethod: Method? = null,
    val twoStateSetCheckedMethod: Method? = null,

    /** `COUISwitchPreference` */
    val couiSwitchPreferenceClass: Class<*>? = null,

    /** Recent task style */
    val recentStyleOnBindViewHolderMethod: Method? = null,
    val recentStyleReaderMethod: Method? = null,

    /** `OplusRecentsViewImpl#currentDelegate()` */
    val recentsCurrentDelegateMethod: Method? = null,

    /** Drawer color filter; null means the feature switch was off at this start. */
    val colorFilter: ColorFilterHandles? = null,

    /** Combination mode; null means the feature switch was off at this start. */
    val categoryMode: CategoryModeHandles? = null,

    /** Hotseat background; null means the master switch was off at this start */
    val dockerBg: DockerBgHandles? = null,

    /** Hook point keys whose restore failed (state is ERROR in [LauncherSymbols.statusMap]) */
    val failedKeys: Set<String> = emptySet()
) {

    /** Whether the memory panel hooks can be installed */
    val canHookMemoryPanel: Boolean
        get() = clearAllPanelClass != null &&
            refreshMemoryMethod != null &&
            memoryTextViewField != null

    /** Whether the settings page injection can be installed */
    val canInjectSettings: Boolean
        get() = lockSettingFragmentClass != null &&
            lockSettingOnCreateViewMethod != null &&
            preferenceClass != null &&
            preferenceSetVisibleMethod != null &&
            couiSwitchPreferenceClass != null &&
            preferenceGroupAddMethod != null

    companion object {

        /**
         * Restores descriptors into handles.
         *
         * A failed descriptor affects only its own hook point: the key goes into [failedKeys]
         * and the other restored handles stay usable.
         */
        fun restore(symbols: LauncherSymbols, classLoader: ClassLoader): LauncherHandles {
            val failed = mutableSetOf<String>()

            /** Restores non-null descriptors; a null result adds [failed] */
            fun <D : Any, T : Any> track(key: String, descriptor: D?, restore: (D) -> T?): T? {
                if (descriptor == null) return null
                val value = runCatching { restore(descriptor) }.getOrNull()
                if (value == null) failed += key
                return value
            }

            val panelClass = track(KEY_PANEL_CLASS, symbols.clearAllPanel) {
                it.restore(classLoader)
            }
            val lockSettingClass = track(KEY_LOCK_SETTING_FRAGMENT, symbols.lockSettingFragment) {
                it.restore(classLoader)
            }
            val preferenceClass = track(KEY_PREFERENCE_SET_VISIBLE, symbols.preference) {
                it.restore(classLoader)
            }
            val couiSwitchClass = track(KEY_COUI_SWITCH_PREFERENCE, symbols.couiSwitchPreference) {
                it.restore(classLoader)
            }

            return LauncherHandles(
                clearAllPanelClass = panelClass,
                refreshMemoryMethod = track(KEY_REFRESH_ENTRY, symbols.refreshMemory) {
                    it.restore(classLoader)
                },
                memoryTextViewField = track(KEY_MEMORY_TEXT_VIEW, symbols.memoryTextView) {
                    it.restore(classLoader)
                },
                memoryAnimatorField = track(KEY_MEMORY_ANIMATOR, symbols.memoryAnimator) {
                    it.restore(classLoader)
                },
                memoryGateMethods = restoreGates(symbols, classLoader, failed),
                memoryManagerUpdateMethod =
                    track(KEY_MEMORY_MANAGER_UPDATE, symbols.memoryManagerUpdate) {
                        it.restore(classLoader)
                    },
                memoryAllowField = track(KEY_MEMORY_ALLOW_FIELD, symbols.memoryAllowField) {
                    it.restore(classLoader)
                },
                lockSettingFragmentClass = lockSettingClass,
                lockSettingOnCreateViewMethod =
                    track(KEY_LOCK_SETTING_ON_CREATE_VIEW, symbols.lockSettingOnCreateView) {
                        it.restore(classLoader)
                    },
                lockSettingOnResumeMethod =
                    track(KEY_LOCK_SETTING_ON_RESUME, symbols.lockSettingOnResume) {
                        it.restore(classLoader)
                    },
                lockSettingOnPreferenceChangeMethod =
                    track(KEY_LOCK_SETTING_ON_PREF_CHANGE, symbols.lockSettingOnPreferenceChange) {
                        it.restore(classLoader)
                    },
                lockSettingUpdateMemorySwitchMethod =
                    track(KEY_LOCK_SETTING_UPDATE_MEMORY_SWITCH, symbols.lockSettingUpdateMemorySwitch) {
                        it.restore(classLoader)
                    },
                preferenceClass = preferenceClass,
                preferenceSetVisibleMethod = track(KEY_PREFERENCE_SET_VISIBLE, symbols.preferenceSetVisible) {
                    it.restore(classLoader)
                },
                preferenceGroupAddMethod = track(KEY_PREFERENCE_GROUP_ADD, symbols.preferenceGroupAdd) {
                    it.restore(classLoader)
                },
                preferenceGroupFindMethod = track(KEY_PREFERENCE_GROUP_FIND, symbols.preferenceGroupFind) {
                    it.restore(classLoader)
                },
                twoStateSetCheckedMethod = track(KEY_TWO_STATE_SET_CHECKED, symbols.twoStateSetChecked) {
                    it.restore(classLoader)
                },
                couiSwitchPreferenceClass = couiSwitchClass,
                recentStyleOnBindViewHolderMethod =
                    track(KEY_RECENT_STYLE_PREFERENCE, symbols.recentStyleOnBindViewHolder) {
                        it.restore(classLoader)
                    },
                recentStyleReaderMethod = track(KEY_RECENT_STYLE_READER, symbols.recentStyleReader) {
                        it.restore(classLoader)
                    },
                recentsCurrentDelegateMethod =
                    track(KEY_RECENTS_CURRENT_DELEGATE, symbols.recentsCurrentDelegate) {
                        it.restore(classLoader)
                    },
                colorFilter = symbols.colorFilter?.let { restoreColorFilter(it, classLoader, failed) },
                categoryMode = symbols.categoryMode?.let { restoreCategoryMode(it, classLoader, failed) },
                dockerBg = symbols.dockerBg?.let { restoreDockerBg(it, classLoader, failed) },
                failedKeys = failed
            )
        }

        /** Restores each color-filter handle; a missing member only drops its own hook point. */
        private fun restoreColorFilter(
            symbols: ColorFilterSymbols,
            classLoader: ClassLoader,
            failed: MutableSet<String>
        ): ColorFilterHandles {
            fun <D : Any, T : Any> restore(
                key: String,
                descriptor: D?,
                resolve: (D) -> T?
            ): T? {
                if (descriptor == null) return null
                val value = runCatching { resolve(descriptor) }.getOrNull()
                if (value == null) failed += key
                return value
            }
            fun method(key: String, descriptor: MethodDescriptor?): Method? =
                restore(key, descriptor) { it.restore(classLoader) }
            fun field(key: String, descriptor: FieldDescriptor?): Field? =
                restore(key, descriptor) { it.restore(classLoader) }

            return ColorFilterHandles(
                themeGateMethod = method(KEY_COLOR_FILTER_THEME_GATE, symbols.themeGate),
                baseGateMethod = method(KEY_COLOR_FILTER_BASE_GATE, symbols.baseGate),
                nightIconMethod = method(KEY_COLOR_FILTER_NIGHT_ICON, symbols.nightIcon),
                darkIconFlagMethod = method(KEY_COLOR_FILTER_DARK_ICON_FLAG, symbols.darkIconFlag),
                parseColorDataMethod = method(KEY_COLOR_FILTER_PARSE_COLOR_DATA, symbols.parseColorData),
                bitmapField = field(KEY_COLOR_FILTER_BITMAP_FIELD, symbols.bitmapField),
                iconField = field(KEY_COLOR_FILTER_ICON_FIELD, symbols.iconField),
                bucketMethod = method(KEY_COLOR_FILTER_BUCKET_METHOD, symbols.bucketMethod),
                colorInfoConstructor = restore(
                    KEY_COLOR_FILTER_COLOR_INFO_CTOR,
                    symbols.colorInfoConstructor
                ) { it.restore(classLoader) },
                arrangeColorClass = restore(KEY_COLOR_FILTER_ARRANGE_COLOR, symbols.arrangeColorClass) {
                    it.restore(classLoader)
                },
                parseAllColorDatasMethod = method(KEY_COLOR_FILTER_PARSE_ALL, symbols.parseAllColorDatas),
                colorDatasField = field(KEY_COLOR_FILTER_COLOR_DATAS, symbols.colorDatasField),
                iconTypesField = field(KEY_COLOR_FILTER_ICON_TYPES, symbols.iconTypesField),
                pkgToComponentKeyField = field(KEY_COLOR_FILTER_PKG_KEYS, symbols.pkgToComponentKeyField),
                iconConfigFactoryMethod = method(
                    KEY_COLOR_FILTER_ICON_CONFIG_FACTORY,
                    symbols.iconConfigFactory
                ),
                iconConfigField = field(KEY_COLOR_FILTER_ICON_CONFIG_FIELD, symbols.iconConfigField),
                iconConfigCopyMethod = method(KEY_COLOR_FILTER_ICON_CONFIG_COPY, symbols.iconConfigCopy),
                iconConfigHasChangedMethod = method(
                    KEY_COLOR_FILTER_ICON_CONFIG_CHANGED,
                    symbols.iconConfigHasChanged
                )
            )
        }

        /** Restores each combination-mode handle; a missing member only drops its own hook point. */
        private fun restoreCategoryMode(
            symbols: CategoryModeSymbols,
            classLoader: ClassLoader,
            failed: MutableSet<String>
        ): CategoryModeHandles {
            fun <D : Any, T : Any> restore(
                key: String,
                descriptor: D?,
                resolve: (D) -> T?
            ): T? {
                if (descriptor == null) return null
                val value = runCatching { resolve(descriptor) }.getOrNull()
                if (value == null) failed += key
                return value
            }
            fun method(key: String, descriptor: MethodDescriptor?): Method? =
                restore(key, descriptor) { it.restore(classLoader) }
            fun field(key: String, descriptor: FieldDescriptor?): Field? =
                restore(key, descriptor) { it.restore(classLoader) }

            return CategoryModeHandles(
                recentInstallGateMethod = method(KEY_CATEGORY_RECENT_GATE, symbols.recentInstallGate),
                categoryTitleMethod = method(KEY_CATEGORY_TITLE, symbols.categoryTitle),
                categoryOrderMethod = method(KEY_CATEGORY_ORDER, symbols.categoryOrder),
                categoryEnumClass = restore(KEY_CATEGORY_ENUM_CLASS, symbols.categoryEnumClass) {
                    it.restore(classLoader)
                },
                suggestionAliasField = field(
                    KEY_CATEGORY_SUGGESTION_ALIAS,
                    symbols.suggestionAliasField
                ),
                predictionAliasField = field(
                    KEY_CATEGORY_PREDICTION_ALIAS,
                    symbols.predictionAliasField
                ),
                categoryAliasMethod = method(
                    KEY_CATEGORY_ALIAS_METHOD,
                    symbols.categoryAliasMethod
                ),
                otherCategoryMethod = method(
                    KEY_CATEGORY_OTHER_RESOLVER,
                    symbols.otherCategoryMethod
                ),
                setCategoryTypeMethod = method(KEY_CATEGORY_SET_TYPE, symbols.setCategoryType),
                targetComponentMethod = method(KEY_CATEGORY_TARGET_COMPONENT, symbols.targetComponent),
                targetUserMethod = method(KEY_CATEGORY_TARGET_USER, symbols.targetUser),
                appInfoClass = restore(KEY_CATEGORY_APP_INFO, symbols.appInfoClass) {
                    it.restore(classLoader)
                },
                resourcesGetStringMethod = method(
                    KEY_CATEGORY_RESOURCES_GET_STRING,
                    symbols.resourcesGetString
                ),
                categoryTabStringId = symbols.categoryTabStringId,
                recentRefillMethod = method(KEY_CATEGORY_REFILL, symbols.recentRefill),
                categoryItemsField = field(KEY_CATEGORY_ITEMS, symbols.categoryItemsField),
                categoryPageField = field(KEY_CATEGORY_PAGE, symbols.categoryPageField),
                categoryItemConstructor = restore(
                    KEY_CATEGORY_ITEM_CTOR,
                    symbols.categoryItemConstructor
                ) { it.restore(classLoader) },
                categoryItemTypeField = field(KEY_CATEGORY_ITEM_TYPE, symbols.categoryItemTypeField),
                categoryItemViewTypeField = field(
                    KEY_CATEGORY_ITEM_VIEW_TYPE,
                    symbols.categoryItemViewTypeField
                ),
                appsField = field(KEY_CATEGORY_APPS_FIELD, symbols.appsField),
                categoryItemAppsField = field(
                    KEY_CATEGORY_ITEM_APPS_FIELD,
                    symbols.categoryItemAppsField
                ),
                categoryTabClass = restore(
                    KEY_CATEGORY_TAB_CLASS,
                    symbols.categoryTabClass
                ) { it.restore(classLoader) },
                categoryTabPositionMethod = method(
                    KEY_CATEGORY_TAB_POSITION,
                    symbols.categoryTabPositionMethod
                ),
                launcherContainerClass = restore(
                    KEY_CATEGORY_CONTAINER_CLASS,
                    symbols.launcherContainerClass
                ) { it.restore(classLoader) },
                activeAdapterMethod = method(
                    KEY_CATEGORY_ACTIVE_ADAPTER,
                    symbols.activeAdapterMethod
                ),
                selectedViewsMethod = method(
                    KEY_CATEGORY_SELECTED_VIEWS,
                    symbols.selectedViewsMethod
                ),
                gridAdapterClass = restore(
                    KEY_CATEGORY_GRID_ADAPTER_CLASS,
                    symbols.gridAdapterClass
                ) { it.restore(classLoader) },
                showSelectedViewsMethod = method(
                    KEY_CATEGORY_SHOW_SELECTED,
                    symbols.showSelectedViewsMethod
                ),
                updateSelectionButtonsMethod = method(
                    KEY_CATEGORY_UPDATE_SELECTION,
                    symbols.updateSelectionButtonsMethod
                ),
                clearSelectedViewsMethod = method(
                    KEY_CATEGORY_CLEAR_SELECTED,
                    symbols.clearSelectedViewsMethod
                ),
                adapterContextField = field(
                    KEY_CATEGORY_ADAPTER_CONTEXT,
                    symbols.adapterContextField
                ),
                launcherClass = restore(
                    KEY_CATEGORY_LAUNCHER_CLASS,
                    symbols.launcherClass
                ) { it.restore(classLoader) },
                appsViewMethod = method(KEY_CATEGORY_APPS_VIEW, symbols.appsViewMethod),
                pageDrawerButtonClass = restore(
                    KEY_CATEGORY_DRAWER_BUTTON_CLASS,
                    symbols.pageDrawerButtonClass
                ) { it.restore(classLoader) },
                pageDrawerInflatedMethod = method(
                    KEY_CATEGORY_DRAWER_INFLATED,
                    symbols.pageDrawerInflatedMethod
                ),
                categoryMenuItemsField = field(
                    KEY_CATEGORY_MENU_ITEMS,
                    symbols.categoryMenuItemsField
                ),
                categoryMenuDataMethod = method(
                    KEY_CATEGORY_MENU_DATA,
                    symbols.categoryMenuDataMethod
                ),
                categoryMenuPopupField = field(
                    KEY_CATEGORY_MENU_POPUP,
                    symbols.categoryMenuPopupField
                ),
                categoryBindMethod = method(
                    KEY_CATEGORY_PROVIDER_BIND,
                    symbols.categoryBindMethod
                ),
                categoryProviderAppsField = field(
                    KEY_CATEGORY_PROVIDER_APPS,
                    symbols.categoryProviderAppsField
                ),
                categoryProviderAppsForCategoryMethod = method(
                    KEY_CATEGORY_PROVIDER_APPS_FOR_CATEGORY,
                    symbols.categoryProviderAppsForCategoryMethod
                ),
                categoryAppsListAdapterField = field(
                    KEY_CATEGORY_APPS_LIST_ADAPTER,
                    symbols.categoryAppsListAdapterField
                ),
                categoryGetLayoutManagerMethod = method(
                    KEY_CATEGORY_GET_LAYOUT_MANAGER,
                    symbols.categoryGetLayoutManagerMethod
                ),
                categorySpanLookupField = field(
                    KEY_CATEGORY_SPAN_LOOKUP_FIELD,
                    symbols.categorySpanLookupField
                ),
                categorySpanCountMethod = method(
                    KEY_CATEGORY_SPAN_COUNT_METHOD,
                    symbols.categorySpanCountMethod
                ),
                launcherResumeMethod = method(
                    KEY_CATEGORY_LAUNCHER_RESUME,
                    symbols.launcherResumeMethod
                ),
                activityContextField = field(
                    KEY_CATEGORY_ACTIVITY_CONTEXT,
                    symbols.activityContextField
                ),
                widgetCellLayoutId = symbols.widgetCellLayoutId,
                widgetCellApplyMethod = method(
                    KEY_CATEGORY_WIDGET_CELL_APPLY,
                    symbols.widgetCellApplyMethod
                ),
                widgetCatalogSetMethod = method(
                    KEY_CATEGORY_WIDGET_CATALOG_SET,
                    symbols.widgetCatalogSetMethod
                ),
                widgetCatalogLauncherProviderMethod = method(
                    KEY_CATEGORY_WIDGET_CATALOG_LAUNCHER_PROVIDER,
                    symbols.widgetCatalogLauncherProviderMethod
                ),
                widgetCatalogAllWidgetsMethod = method(
                    KEY_CATEGORY_WIDGET_CATALOG_ALL_WIDGETS,
                    symbols.widgetCatalogAllWidgetsMethod
                ),
                widgetCatalogRowPackageField = field(
                    KEY_CATEGORY_WIDGET_CATALOG_ROW_PACKAGE,
                    symbols.widgetCatalogRowPackageField
                ),
                widgetCatalogRowWidgetsField = field(
                    KEY_CATEGORY_WIDGET_CATALOG_ROW_WIDGETS,
                    symbols.widgetCatalogRowWidgetsField
                ),
                widgetCatalogPackageNameField = field(
                    KEY_CATEGORY_WIDGET_CATALOG_PACKAGE_NAME,
                    symbols.widgetCatalogPackageNameField
                ),
                widgetCatalogWidgetLabelField = field(
                    KEY_CATEGORY_WIDGET_CATALOG_WIDGET_LABEL,
                    symbols.widgetCatalogWidgetLabelField
                ),
                widgetCatalogWidgetSpanXField = field(
                    KEY_CATEGORY_WIDGET_CATALOG_WIDGET_SPAN_X,
                    symbols.widgetCatalogWidgetSpanXField
                ),
                widgetCatalogWidgetSpanYField = field(
                    KEY_CATEGORY_WIDGET_CATALOG_WIDGET_SPAN_Y,
                    symbols.widgetCatalogWidgetSpanYField
                ),
                widgetCatalogWidgetInfoField = field(
                    KEY_CATEGORY_WIDGET_CATALOG_WIDGET_INFO,
                    symbols.widgetCatalogWidgetInfoField
                ),
                widgetCatalogWidgetCardField = field(
                    KEY_CATEGORY_WIDGET_CATALOG_WIDGET_CARD,
                    symbols.widgetCatalogWidgetCardField
                ),
                widgetCatalogProviderField = field(
                    KEY_CATEGORY_WIDGET_CATALOG_PROVIDER,
                    symbols.widgetCatalogProviderField
                ),
                categoryItemOrderField = field(
                    KEY_CATEGORY_ITEM_ORDER_FIELD,
                    symbols.categoryItemOrderField
                ),
                categorySaveOrderMethod = method(
                    KEY_CATEGORY_SAVE_ORDER,
                    symbols.categorySaveOrderMethod
                ),
                categoryTouchOnMoveMethod = method(
                    KEY_CATEGORY_TOUCH_ON_MOVE,
                    symbols.categoryTouchOnMoveMethod
                ),
                categoryFolderInflateMethod = method(
                    KEY_CATEGORY_FOLDER_INFLATE,
                    symbols.categoryFolderInflateMethod
                ),
                categoryFolderBindMethod = method(
                    KEY_CATEGORY_FOLDER_BIND,
                    symbols.categoryFolderBindMethod
                ),
                categoryFolderInterceptTouchMethod = method(
                    KEY_CATEGORY_FOLDER_INTERCEPT_TOUCH,
                    symbols.categoryFolderInterceptTouchMethod
                ),
                categoryFolderNameField = field(
                    KEY_CATEGORY_FOLDER_NAME,
                    symbols.categoryFolderNameField
                ),
                categoryFolderContentRootField = field(
                    KEY_CATEGORY_FOLDER_CONTENT_ROOT,
                    symbols.categoryFolderContentRootField
                ),
                categoryFolderInfoField = field(
                    KEY_CATEGORY_FOLDER_INFO,
                    symbols.categoryFolderInfoField
                ),
                categoryFolderGroupMethod = method(
                    KEY_CATEGORY_FOLDER_GROUP,
                    symbols.categoryFolderGroupMethod
                ),
                categoryFolderSetNameParamMethod = method(
                    KEY_CATEGORY_FOLDER_SET_NAME_PARAM,
                    symbols.categoryFolderSetNameParamMethod
                ),
                categoryFolderSetNamePaddingMethod = method(
                    KEY_CATEGORY_FOLDER_SET_NAME_PADDING,
                    symbols.categoryFolderSetNamePaddingMethod
                ),
                categoryFolderAnimateOpenMethod = method(
                    KEY_CATEGORY_FOLDER_ANIMATE_OPEN,
                    symbols.categoryFolderAnimateOpenMethod
                ),
                categoryFolderCloseMethod = method(
                    KEY_CATEGORY_FOLDER_CLOSE,
                    symbols.categoryFolderCloseMethod
                ),
                categoryFolderHandleCloseMethod = method(
                    KEY_CATEGORY_FOLDER_HANDLE_CLOSE,
                    symbols.categoryFolderHandleCloseMethod
                ),
                categoryFolderCloseCompleteMethod = method(
                    KEY_CATEGORY_FOLDER_CLOSE_COMPLETE,
                    symbols.categoryFolderCloseCompleteMethod
                ),
                categoryFolderIsOpenField = field(
                    KEY_CATEGORY_FOLDER_IS_OPEN,
                    symbols.categoryFolderIsOpenField
                ),
                categoryFolderIsAnimatingClosedField = field(
                    KEY_CATEGORY_FOLDER_IS_ANIMATING_CLOSED,
                    symbols.categoryFolderIsAnimatingClosedField
                ),
                categoryFolderGetOpenMethod = method(
                    KEY_CATEGORY_FOLDER_GET_OPEN,
                    symbols.categoryFolderGetOpenMethod
                ),
                categoryFolderGetIconMethod = method(
                    KEY_CATEGORY_FOLDER_GET_ICON,
                    symbols.categoryFolderGetIconMethod
                ),
                categoryFolderUpdateInfoMethod = method(
                    KEY_CATEGORY_FOLDER_UPDATE_INFO,
                    symbols.categoryFolderUpdateInfoMethod
                ),
                categoryIconBoundEnumMethod = method(
                    KEY_CATEGORY_ICON_BOUND_ENUM,
                    symbols.categoryIconBoundEnumMethod
                ),
                categoryLayoutClass = restore(
                    KEY_CATEGORY_LAYOUT_CLASS,
                    symbols.categoryLayoutClass
                ) { it.restore(classLoader) },
                categoryLayoutTypeField = field(
                    KEY_CATEGORY_LAYOUT_TYPE,
                    symbols.categoryLayoutTypeField
                ),
                categoryDiffContentsSameMethod = method(
                    KEY_CATEGORY_DIFF_CONTENTS_SAME,
                    symbols.categoryDiffContentsSameMethod
                ),
                categoryDiffNewListField = field(
                    KEY_CATEGORY_DIFF_NEW_LIST,
                    symbols.categoryDiffNewListField
                ),
                categoryAdapterRecyclerViewField = field(
                    KEY_CATEGORY_ADAPTER_RV,
                    symbols.categoryAdapterRecyclerViewField
                ),
                categoryTitleId = symbols.categoryTitleId,
                folderInfoContentsField = field(
                    KEY_CATEGORY_FOLDER_CONTENTS,
                    symbols.folderInfoContentsField
                ),
                folderInfoTitleField = field(
                    KEY_CATEGORY_FOLDER_INFO_TITLE,
                    symbols.folderInfoTitleField
                ),
                moveCategoryOnClickMethod = method(
                    KEY_CATEGORY_MOVE_SHORTCUT_ON_CLICK,
                    symbols.moveCategoryOnClickMethod
                ),
                shortcutTargetField = field(
                    KEY_CATEGORY_SHORTCUT_TARGET,
                    symbols.shortcutTargetField
                ),
                shortcutItemInfoField = field(
                    KEY_CATEGORY_SHORTCUT_ITEM_INFO,
                    symbols.shortcutItemInfoField
                ),
                alertPopupSingleChoiceMethod = method(
                    KEY_CATEGORY_ALERT_SINGLE_CHOICE,
                    symbols.alertPopupSingleChoiceMethod
                ),
                moveAdapterCtor = symbols.moveAdapterCtor?.let {
                    restore(KEY_CATEGORY_MOVE_ADAPTER_CTOR, it) { ctor ->
                        ctor.restore(classLoader)
                    }
                },
                moveListenerOnClickMethod = method(
                    KEY_CATEGORY_MOVE_LISTENER_ON_CLICK,
                    symbols.moveListenerOnClickMethod
                ),
                moveListenerIdsField = field(
                    KEY_CATEGORY_MOVE_LISTENER_IDS,
                    symbols.moveListenerIdsField
                ),
                categorySingleChoiceLayoutId = symbols.categorySingleChoiceLayoutId,
                categoryMoveHelperMethod = method(
                    KEY_CATEGORY_MOVE_HELPER_PERFORM,
                    symbols.categoryMoveHelperMethod
                ),
                categoryMoveResolveContactsMethod = method(
                    KEY_CATEGORY_MOVE_CONTACTS,
                    symbols.categoryMoveResolveContactsMethod
                ),
                invalidateCategoryFingerprintMethod = method(
                    KEY_CATEGORY_INVALIDATE_FINGERPRINT,
                    symbols.invalidateCategoryFingerprintMethod
                ),
                getAppsStoreMethod = method(
                    KEY_CATEGORY_GET_APPS_STORE,
                    symbols.getAppsStoreMethod
                ),
                appsStoreNotifyUpdateMethod = method(
                    KEY_CATEGORY_NOTIFY_UPDATE,
                    symbols.appsStoreNotifyUpdateMethod
                ),
                categoryTabId = symbols.categoryTabId,
                pageDrawerLayoutId = symbols.pageDrawerLayoutId,
                formButtonId = symbols.formButtonId,
                removeButtonId = symbols.removeButtonId,
                categoryPopupThemeId = symbols.categoryPopupThemeId,
                couiPopupWindowClass = restore(
                    KEY_CATEGORY_COUI_POPUP_WINDOW_CLASS,
                    symbols.couiPopupWindowClass
                ) { it.restore(classLoader) },
                couiPopupSetItemListMethod = method(
                    KEY_CATEGORY_COUI_POPUP_SET_ITEMS,
                    symbols.couiPopupSetItemListMethod
                ),
                couiPopupSetItemClickMethod = method(
                    KEY_CATEGORY_COUI_POPUP_SET_CLICK,
                    symbols.couiPopupSetItemClickMethod
                ),
                couiPopupShowMethod = method(
                    KEY_CATEGORY_COUI_POPUP_SHOW,
                    symbols.couiPopupShowMethod
                ),
                couiPopupItemClass = restore(
                    KEY_CATEGORY_COUI_POPUP_ITEM_CLASS,
                    symbols.couiPopupItemClass
                ) { it.restore(classLoader) },
                couiPopupItemCtor = symbols.couiPopupItemCtor?.let {
                    restore(KEY_CATEGORY_COUI_POPUP_ITEM_CTOR, it) { ctor ->
                        ctor.restore(classLoader)
                    }
                },
                couiPopupItemTitleField = field(
                    KEY_CATEGORY_COUI_POPUP_ITEM_TITLE,
                    symbols.couiPopupItemTitleField
                ),
                couiPopupItemCheckedField = field(
                    KEY_CATEGORY_COUI_POPUP_ITEM_CHECKED,
                    symbols.couiPopupItemCheckedField
                ),
                couiPopupItemEnabledField = field(
                    KEY_CATEGORY_COUI_POPUP_ITEM_ENABLED,
                    symbols.couiPopupItemEnabledField
                ),
                couiPopupItemTypeField = field(
                    KEY_CATEGORY_COUI_POPUP_ITEM_TYPE,
                    symbols.couiPopupItemTypeField
                ),
                couiPopupItemIconDrawableField = field(
                    KEY_CATEGORY_COUI_POPUP_ITEM_ICON,
                    symbols.couiPopupItemIconDrawableField
                ),
                couiPopupContainerFields = if (symbols.couiPopupContainerFields.isEmpty()) {
                    emptyList()
                } else {
                    val restored = symbols.couiPopupContainerFields.mapNotNull {
                        runCatching { it.restore(classLoader) }.getOrNull()
                    }
                    if (restored.isEmpty()) {
                        failed += KEY_CATEGORY_COUI_POPUP_CONTAINERS
                    }
                    restored
                },
                couiRoundLayoutBlurBuilderField = field(
                    KEY_CATEGORY_COUI_BLUR_BUILDER_FIELD,
                    symbols.couiRoundLayoutBlurBuilderField
                ),
                couiBlurBuilderEnableMethod = method(
                    KEY_CATEGORY_COUI_BLUR_ENABLE,
                    symbols.couiBlurBuilderEnableMethod
                ),
                couiAnimLevelMidEnd = restore(
                    KEY_CATEGORY_COUI_ANIM_LEVEL_CLASS,
                    symbols.couiAnimLevelClass
                ) { desc ->
                    desc.restore(classLoader)?.enumConstants?.firstOrNull {
                        (it as? Enum<*>)?.name == "MID_END"
                    }
                },
                couiRoundLayoutClass = restore(
                    KEY_CATEGORY_COUI_ROUND_LAYOUT_CLASS,
                    symbols.couiRoundLayoutClass
                ) { it.restore(classLoader) },
                gridSetAppsPerRowMethod = method(
                    KEY_CATEGORY_GRID_SET_APPS_PER_ROW,
                    symbols.gridSetAppsPerRowMethod
                ),
                gridLayoutSetSpanCountMethod = method(
                    KEY_CATEGORY_GRID_SET_SPAN_COUNT,
                    symbols.gridLayoutSetSpanCountMethod
                ),
                gridAdapterAppsField = field(
                    KEY_CATEGORY_GRID_ADAPTER_APPS,
                    symbols.gridAdapterAppsField
                ),
                categoryIconBindMethod = method(
                    KEY_CATEGORY_ICON_BIND,
                    symbols.categoryIconBindMethod
                ),
                categoryIconGetColumnMethod = method(
                    KEY_CATEGORY_ICON_GET_COLUMN,
                    symbols.categoryIconGetColumnMethod
                ),
                categoryIconGetMaxChildMethod = method(
                    KEY_CATEGORY_ICON_GET_MAX_CHILD,
                    symbols.categoryIconGetMaxChildMethod
                ),
                categoryIconOnMeasureMethod = method(
                    KEY_CATEGORY_ICON_ON_MEASURE,
                    symbols.categoryIconOnMeasureMethod
                ),
                categoryIconOnLayoutMethod = method(
                    KEY_CATEGORY_ICON_ON_LAYOUT,
                    symbols.categoryIconOnLayoutMethod
                ),
                categoryIconDisplayField = field(
                    KEY_CATEGORY_ICON_DISPLAY,
                    symbols.categoryIconDisplayField
                ),
                categoryIconWidthField = field(
                    KEY_CATEGORY_ICON_WIDTH,
                    symbols.categoryIconWidthField
                ),
                categoryIconNeedsBlurField = field(
                    KEY_CATEGORY_ICON_NEEDS_BLUR,
                    symbols.categoryIconNeedsBlurField
                ),
                categoryIconOldItemField = field(
                    KEY_CATEGORY_ICON_OLD_ITEM,
                    symbols.categoryIconOldItemField
                ),
                categoryIconTabletLayoutField = field(
                    KEY_CATEGORY_ICON_TABLET_LAYOUT,
                    symbols.categoryIconTabletLayoutField
                ),
                categoryDimenFolderPaddingMethod = method(
                    KEY_CATEGORY_DIMEN_FOLDER_PADDING,
                    symbols.categoryDimenFolderPaddingMethod
                ),
                drawerPoolObtainPreviewChildMethod = method(
                    KEY_CATEGORY_POOL_OBTAIN_PREVIEW_CHILD,
                    symbols.drawerPoolObtainPreviewChildMethod
                ),
                categoryStackedTextViewClass = restore(
                    KEY_CATEGORY_STACKED_TEXT_VIEW_CLASS,
                    symbols.categoryStackedTextViewClass
                ) { it.restore(classLoader) },
                gridSpanSizerGetSpanSizeMethod = method(
                    KEY_CATEGORY_GRID_SPAN_SIZER_GET,
                    symbols.gridSpanSizerGetSpanSizeMethod
                ),
                gridSpanSizerAdapterField = field(
                    KEY_CATEGORY_GRID_SPAN_SIZER_ADAPTER,
                    symbols.gridSpanSizerAdapterField
                ),
                categoryTouchGetMovementFlagsMethod = method(
                    KEY_CATEGORY_TOUCH_MOVEMENT_FLAGS,
                    symbols.categoryTouchGetMovementFlagsMethod
                ),
                appsGridLayoutManagerClass = restore(
                    KEY_CATEGORY_2D_LM_CLASS,
                    symbols.appsGridLayoutManagerClass
                ) { it.restore(classLoader) },
                appsGridIsCategoryField = field(
                    KEY_CATEGORY_2D_IS_CATEGORY,
                    symbols.appsGridIsCategoryField
                ),
                appsGridInDragStateField = field(
                    KEY_CATEGORY_2D_IN_DRAG_STATE,
                    symbols.appsGridInDragStateField
                ),
                appsGridAdapterField = field(
                    KEY_CATEGORY_2D_ADAPTER_FIELD,
                    symbols.appsGridAdapterField
                ),
                gridOnLayoutChildrenMethod = method(
                    KEY_CATEGORY_2D_ON_LAYOUT_CHILDREN,
                    symbols.gridOnLayoutChildrenMethod
                ),
                gridScrollVerticallyByMethod = method(
                    KEY_CATEGORY_2D_SCROLL_VERTICALLY,
                    symbols.gridScrollVerticallyByMethod
                ),
                gridSupportsPredictiveAnimMethod = method(
                    KEY_CATEGORY_2D_PREDICTIVE_ANIM,
                    symbols.gridSupportsPredictiveAnimMethod
                ),
                linearComputeVerticalOffsetMethod = method(
                    KEY_CATEGORY_2D_COMPUTE_OFFSET,
                    symbols.linearComputeVerticalOffsetMethod
                ),
                linearComputeVerticalExtentMethod = method(
                    KEY_CATEGORY_2D_COMPUTE_EXTENT,
                    symbols.linearComputeVerticalExtentMethod
                ),
                linearComputeVerticalRangeMethod = method(
                    KEY_CATEGORY_2D_COMPUTE_RANGE,
                    symbols.linearComputeVerticalRangeMethod
                ),
                linearScrollToPositionMethod = method(
                    KEY_CATEGORY_2D_SCROLL_TO_POS,
                    symbols.linearScrollToPositionMethod
                ),
                linearScrollToPositionWithOffsetMethod = method(
                    KEY_CATEGORY_2D_SCROLL_TO_POS_OFFSET,
                    symbols.linearScrollToPositionWithOffsetMethod
                ),
                recyclerGetViewForPositionMethod = method(
                    KEY_CATEGORY_2D_RECYCLER_GET_VIEW,
                    symbols.recyclerGetViewForPositionMethod
                ),
                stateGetItemCountMethod = method(
                    KEY_CATEGORY_2D_STATE_GET_COUNT,
                    symbols.stateGetItemCountMethod
                ),
                layoutMgrDetachAndScrapMethod = method(
                    KEY_CATEGORY_2D_DETACH_AND_SCRAP,
                    symbols.layoutMgrDetachAndScrapMethod
                ),
                layoutMgrRemoveAndRecycleMethod = method(
                    KEY_CATEGORY_2D_REMOVE_AND_RECYCLE,
                    symbols.layoutMgrRemoveAndRecycleMethod
                ),
                layoutMgrAddViewMethod = method(
                    KEY_CATEGORY_2D_ADD_VIEW,
                    symbols.layoutMgrAddViewMethod
                ),
                layoutMgrLayoutDecoratedMethod = method(
                    KEY_CATEGORY_2D_LAYOUT_DECORATED,
                    symbols.layoutMgrLayoutDecoratedMethod
                ),
                layoutMgrOffsetChildrenVerticalMethod = method(
                    KEY_CATEGORY_2D_OFFSET_VERTICAL,
                    symbols.layoutMgrOffsetChildrenVerticalMethod
                ),
                layoutMgrGetPositionMethod = method(
                    KEY_CATEGORY_2D_GET_POSITION,
                    symbols.layoutMgrGetPositionMethod
                ),
                layoutMgrGetChildCountMethod = method(
                    KEY_CATEGORY_2D_GET_CHILD_COUNT,
                    symbols.layoutMgrGetChildCountMethod
                ),
                layoutMgrGetChildAtMethod = method(
                    KEY_CATEGORY_2D_GET_CHILD_AT,
                    symbols.layoutMgrGetChildAtMethod
                ),
                layoutMgrGetWidthMethod = method(
                    KEY_CATEGORY_2D_GET_WIDTH,
                    symbols.layoutMgrGetWidthMethod
                ),
                layoutMgrGetHeightMethod = method(
                    KEY_CATEGORY_2D_GET_HEIGHT,
                    symbols.layoutMgrGetHeightMethod
                ),
                layoutMgrGetPaddingLeftMethod = method(
                    KEY_CATEGORY_2D_GET_PADDING_LEFT,
                    symbols.layoutMgrGetPaddingLeftMethod
                ),
                layoutMgrGetPaddingTopMethod = method(
                    KEY_CATEGORY_2D_GET_PADDING_TOP,
                    symbols.layoutMgrGetPaddingTopMethod
                ),
                layoutMgrGetPaddingRightMethod = method(
                    KEY_CATEGORY_2D_GET_PADDING_RIGHT,
                    symbols.layoutMgrGetPaddingRightMethod
                ),
                layoutMgrGetPaddingBottomMethod = method(
                    KEY_CATEGORY_2D_GET_PADDING_BOTTOM,
                    symbols.layoutMgrGetPaddingBottomMethod
                ),
                itemTouchHelperClass = restore(
                    KEY_CATEGORY_TOUCH_HELPER_CLASS,
                    symbols.itemTouchHelperClass
                ) { it.restore(classLoader) },
                itemTouchRecyclerViewField = field(
                    KEY_CATEGORY_TOUCH_HELPER_RV,
                    symbols.itemTouchRecyclerViewField
                ),
                itemTouchGestureOnLongPressMethod = method(
                    KEY_CATEGORY_TOUCH_GESTURE_LONG_PRESS,
                    symbols.itemTouchGestureOnLongPressMethod
                ),
                itemTouchGestureOuterField = field(
                    KEY_CATEGORY_TOUCH_GESTURE_OUTER,
                    symbols.itemTouchGestureOuterField
                ),
                itemTouchListenerInterceptMethod = method(
                    KEY_CATEGORY_TOUCH_LISTENER_INTERCEPT,
                    symbols.itemTouchListenerInterceptMethod
                ),
                itemTouchListenerTouchMethod = method(
                    KEY_CATEGORY_TOUCH_LISTENER_TOUCH,
                    symbols.itemTouchListenerTouchMethod
                ),
                launcherPauseMethod = method(
                    KEY_CATEGORY_LAUNCHER_PAUSE,
                    symbols.launcherPauseMethod
                ),
                launcherStopMethod = method(
                    KEY_CATEGORY_LAUNCHER_STOP,
                    symbols.launcherStopMethod
                ),
                launcherBackPressedMethod = method(
                    KEY_CATEGORY_LAUNCHER_BACK_PRESSED,
                    symbols.launcherBackPressedMethod
                ),
                launcherGetDragLayerMethod = method(
                    KEY_CATEGORY_LAUNCHER_GET_DRAG_LAYER,
                    symbols.launcherGetDragLayerMethod
                ),
                allAppsShowFolderBlurMethod = method(
                    KEY_CATEGORY_ALLAPPS_SHOW_FOLDER_BLUR,
                    symbols.allAppsShowFolderBlurMethod
                ),
                allAppsHideFolderBlurMethod = method(
                    KEY_CATEGORY_ALLAPPS_HIDE_FOLDER_BLUR,
                    symbols.allAppsHideFolderBlurMethod
                ),
                customWidgetHostViewClass = restore(
                    KEY_CATEGORY_CUSTOM_WIDGET_CLASS,
                    symbols.customWidgetHostViewClass
                ) { it.restore(classLoader) },
                customWidgetOnMeasureMethod = method(
                    KEY_CATEGORY_CUSTOM_WIDGET_ON_MEASURE,
                    symbols.customWidgetOnMeasureMethod
                ),
                customWidgetOnLayoutMethod = method(
                    KEY_CATEGORY_CUSTOM_WIDGET_ON_LAYOUT,
                    symbols.customWidgetOnLayoutMethod
                ),
                customWidgetCornerRectField = field(
                    KEY_CATEGORY_CUSTOM_WIDGET_CORNER_RECT,
                    symbols.customWidgetCornerRectField
                ),
                customWidgetChildScaleXField = field(
                    KEY_CATEGORY_CUSTOM_WIDGET_SCALE_X,
                    symbols.customWidgetChildScaleXField
                ),
                customWidgetChildScaleYField = field(
                    KEY_CATEGORY_CUSTOM_WIDGET_SCALE_Y,
                    symbols.customWidgetChildScaleYField
                ),
            )
        }

        /** Restores each hotseat background handle; a missing member only drops its own hook point. */
        private fun restoreDockerBg(
            symbols: DockerBgSymbols,
            classLoader: ClassLoader,
            failed: MutableSet<String>
        ): DockerBgHandles {
            fun <D : Any, T : Any> restore(
                key: String,
                descriptor: D?,
                resolve: (D) -> T?
            ): T? {
                if (descriptor == null) return null
                val value = runCatching { resolve(descriptor) }.getOrNull()
                if (value == null) failed += key
                return value
            }
            fun method(key: String, descriptor: MethodDescriptor?): Method? =
                restore(key, descriptor) { it.restore(classLoader) }
            fun field(key: String, descriptor: FieldDescriptor?): Field? =
                restore(key, descriptor) { it.restore(classLoader) }

            return DockerBgHandles(
                hotseatClass = restore(KEY_DOCKER_BG_HOTSEAT, symbols.hotseatClass) {
                    it.restore(classLoader)
                },
                onMeasureMethod = method(KEY_DOCKER_BG_ON_MEASURE, symbols.onMeasure),
                setDockerBackgroundMethod = method(
                    KEY_DOCKER_BG_SET_BACKGROUND,
                    symbols.setDockerBackground
                ),
                bgDrawableField = field(KEY_DOCKER_BG_DRAWABLE_FIELD, symbols.bgDrawableField),
                blurPropField = field(KEY_DOCKER_BG_BLUR_PROP_FIELD, symbols.blurPropField),
                shortcutsField = field(KEY_DOCKER_BG_SHORTCUTS_FIELD, symbols.shortcutsField),
                updateBlurParamsMethod = method(KEY_DOCKER_BG_UPDATE_BLUR, symbols.updateBlurParams),
                updateBoundsMethod = method(KEY_DOCKER_BG_UPDATE_BOUNDS, symbols.updateBounds),
                prepareBlurBaseMethod = method(KEY_DOCKER_BG_PREPARE_BLUR, symbols.prepareBlurBase),
                isSupportNewBlurMethod = method(
                    KEY_DOCKER_BG_SUPPORT_BLUR,
                    symbols.isSupportNewBlur
                ),
                setBlurParamsPropsMethod = method(
                    KEY_DOCKER_BG_SET_BLUR_PARAMS_PROPS,
                    symbols.setBlurParamsProps
                ),
                setBlurParamsRenderMethod = method(
                    KEY_DOCKER_BG_SET_BLUR_PARAMS_RENDER,
                    symbols.setBlurParamsRender
                ),
                normalizerMethod = method(KEY_DOCKER_BG_NORMALIZER, symbols.normalizer),
                radiusFactorField = field(KEY_DOCKER_BG_RADIUS_FACTOR, symbols.radiusFactorField)
            )
        }

        /**
         * Restores the memory gate method list.
         *
         * Only an all-or-nothing result is accepted: a partial list leaves the gate semantics
         * incomplete, so any failure clears the whole list.
         */
        private fun restoreGates(
            symbols: LauncherSymbols,
            classLoader: ClassLoader,
            failed: MutableSet<String>
        ): List<Method> {
            if (symbols.memoryGates.isEmpty()) return emptyList()
            val restored = symbols.memoryGates.map { it.restore(classLoader) }
            if (restored.any { it == null }) {
                failed += KEY_MEMORY_GATES
                return emptyList()
            }
            @Suppress("UNCHECKED_CAST")
            return restored as List<Method>
        }
    }
}
