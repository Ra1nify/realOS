package io.github.ra1nify.realos.xposed.hooks.launcher

import android.animation.ValueAnimator
import android.app.Application
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.view.View
import io.github.ra1nify.realos.util.RealOSLog as Log
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.xposed.symbol.AntiTearingCache
import io.github.ra1nify.realos.xposed.symbol.ClassDescriptor
import io.github.ra1nify.realos.xposed.symbol.ClassSymbol
import io.github.ra1nify.realos.xposed.symbol.ConstructorDescriptor
import io.github.ra1nify.realos.xposed.symbol.ConstructorSymbol
import io.github.ra1nify.realos.xposed.symbol.DexKitRunner
import io.github.ra1nify.realos.xposed.symbol.FieldDescriptor
import io.github.ra1nify.realos.xposed.symbol.FieldSymbol
import io.github.ra1nify.realos.xposed.symbol.HookPointState
import io.github.ra1nify.realos.xposed.symbol.JsonSymbol
import io.github.ra1nify.realos.xposed.symbol.MethodDescriptor
import io.github.ra1nify.realos.xposed.symbol.MethodSymbol
import io.github.ra1nify.realos.xposed.symbol.SymbolDescriptor
import java.lang.reflect.Modifier
import org.luckypray.dexkit.query.enums.MatchType

/**
 * ColorOS launcher symbol resolver (Layer 1: the only layer that uses DexKit and structure scans).
 *
 * Rules:
 * - unobfuscated public host classes load by full name (AGENTS.md §3.1) with structure checks;
 * - obfuscated methods and fields resolve by structure (method signature, caller relations,
 *   unique field type); single-letter names from decompiled samples stay out of business logic;
 * - output is serializable descriptors persisted through [AntiTearingCache] (fingerprint + ruleVersion);
 * - a non-unique or missing critical symbol only marks its state; the business layer fails closed.
 */
object LauncherSymbolResolver {

    private const val TAG = "RealOS-LauncherResolver"

    /**
     * Resolution rule version.
     *
     * Any change that affects resolution output (anchors, structure criteria, feature priority)
     * increments this value, so stale caches do not mask new rules.
     */
    const val RULE_VERSION = 23

    private const val CACHE_PREFS = "realos_launcher_symbols"
    private const val COLOR_CACHE_PREFS = "realos_launcher_color_symbols"
    private const val COLOR_RULE_VERSION = 1

    // ── Unobfuscated public host types (AGENTS.md §3.1) ──
    private const val PANEL_CLASS = "com.oplus.quickstep.views.OplusClearAllPanelView"
    private const val LOCK_SETTING_FRAGMENT = "com.oplus.quickstep.locksetting.ui.LockSettingFragment"
    private const val COUI_SWITCH_PREFERENCE = "com.coui.appcompat.preference.COUISwitchPreference"
    private const val PREFERENCE_CLASS = "androidx.preference.Preference"
    private const val PREFERENCE_GROUP_CLASS = "androidx.preference.PreferenceGroup"
    private const val PREFERENCE_VIEW_HOLDER = "androidx.preference.PreferenceViewHolder"
    private const val TWO_STATE_PREFERENCE_CLASS = "androidx.preference.TwoStatePreference"
    private const val RECENT_STYLE_PREFERENCE =
        "com.oplus.quickstep.locksetting.ui.RecentStyleLayoutPreference"
    private const val RECENTS_VIEW_CLASS = "com.android.quickstep.views.OplusRecentsViewImpl"

    // ── Drawer color filter ──
    private const val DRAWER_PALETTE_CLASS = "com.android.launcher3.allapps.colorfilter.DrawerIconPalette"
    private const val APP_INFO_CLASS = "com.android.launcher3.model.data.AppInfo"
    private const val ITEM_INFO_CLASS = "com.android.launcher3.model.data.ItemInfo"
    private const val BITMAP_INFO_CLASS = "com.android.launcher3.icons.BitmapInfo"
    private const val ARRANGE_COLOR_CLASS = "com.android.launcher.togglebar.arrange.color.ArrangeColor"
    private const val ICON_CONFIG_CLASS = "com.oplus.uxicon.helper.IconConfig"
    private const val LAUNCHER_SHARED_PREFS_CLASS = "com.android.common.util.LauncherSharedPrefs"
    private const val UI_ENGINE_CLASS = "com.android.launcher.theme.OplusUIEngine"
    private const val DARK_ICON_FLAG_KEY = "icon_dark_flag"

    // ── Combination mode ──
    private const val ALL_APPS_UTILS_CLASS = "com.android.launcher3.allapps.AllAppsUtils"
    private const val APP_CATEGORY_TYPE_CLASS = "com.android.launcher3.allapps.appcategory.AppCategoryType"
    private const val CATEGORY_TYPE_CLASS = "com.android.launcher3.allapps.appcategory.CategoryType"
    private const val OPLUS_CATEGORY_TAB_CLASS = "com.android.launcher3.allapps.OplusAllAppCategoryTabView"
    private const val OPLUS_LAUNCHER_CONTAINER_CLASS =
        "com.android.launcher3.allapps.OplusLauncherAllAppsContainerView"
    private const val LAUNCHER_GRID_ADAPTER_CLASS = "com.android.launcher3.allapps.LauncherAllAppsGridAdapter"
    private const val LAUNCHER_CLASS = "com.android.launcher3.Launcher"
    private const val PAGE_DRAWER_BUTTON_CLASS = "com.android.launcher3.allapps.PageDrawerButtonContainer"
    private const val POPUP_DATA_PROVIDER_CLASS = "com.android.launcher3.popup.PopupDataProvider"
    private const val WIDGET_ROW_ENTRY_CLASS =
        "com.android.launcher3.widget.picker.OplusWidgetListRowEntry"
    private const val PACKAGE_ITEM_INFO_CLASS = "com.android.launcher3.model.data.PackageItemInfo"
    private const val WIDGET_ITEM_CLASS = "com.android.launcher3.model.WidgetItem"
    private const val APP_WIDGET_PROVIDER_INFO_CLASS = "android.appwidget.AppWidgetProviderInfo"
    private const val CATEGORY_ADAPTER_PROVIDER_CLASS =
        "com.android.launcher3.allapps.CategoryAdapterProvider"
    private const val WIDGET_CELL_CLASS = "com.android.launcher3.widget.WidgetCell"
    private const val WIDGET_CELL_LAYOUT_NAME = "widget_cell_oplus"
    private const val CATEGORY_FOLDER_CLASS =
        "com.android.launcher3.allapps.categoryfolder.CategoryFolder"
    private const val CATEGORY_ICON_CONTAINER_CLASS =
        "com.android.launcher3.allapps.OplusCategoryIconContainer"
    private const val CATEGORY_LAYOUT_CLASS =
        "com.android.launcher3.allapps.OplusCategoryLayout"
    private const val CATEGORY_DIFF_CALLBACK_CLASS =
        "com.android.launcher3.allapps.AlphabeticalAppsList\$CategoryDiffCallback"
    private const val FOLDER_INFO_CLASS = "com.android.launcher3.model.data.FolderInfo"
    private const val CATEGORY_TITLE_ID_NAME = "category_title"
    private const val ACTIVITY_CONTEXT_CLASS = "com.android.launcher3.views.ActivityContext"
    private const val CATEGORY_TOUCH_CALLBACK_CLASS =
        "com.android.launcher3.allapps.OplusCategoryItemTouchHelperCallback"
    private const val ALPHABETICAL_APPS_LIST_CLASS = "com.android.launcher3.allapps.AlphabeticalAppsList"
    private const val OPLUS_ALPHABETICAL_APPS_LIST_CLASS =
        "com.android.launcher3.allapps.OplusAlphabeticalAppsList"
    private const val LAUNCHER_ALPHABETICAL_APPS_LIST_CLASS =
        "com.android.launcher3.allapps.LauncherAlphabeticalAppsList"
    private const val OPLUS_ALL_APPS_STORE_CLASS = "com.android.launcher3.allapps.OplusAllAppsStore"
    private const val BASE_ALL_APPS_ADAPTER_CLASS = "com.android.launcher3.allapps.BaseAllAppsAdapter"
    private const val OPLUS_ALL_APPS_GRID_ADAPTER_CLASS =
        "com.android.launcher3.allapps.OplusAllAppsGridAdapter"
    private const val CATEGORY_ICON_DIMEN_MANAGER_CLASS =
        "com.android.launcher3.allapps.CategoryIconDimenManager"
    private const val DRAWER_VIEW_POOL_COORDINATOR_CLASS =
        "com.android.launcher3.allapps.DrawerViewPoolCoordinator"
    private const val STACKED_BUBBLE_TEXT_VIEW_CLASS =
        "com.android.launcher3.OplusStackedBubbleTextView"
    private const val BASE_ALL_APPS_CONTAINER_CLASS = "com.android.launcher3.allapps.BaseAllAppsContainerView"
    private const val CATEGORY_TAB_STRING_NAME = "floating_tab_category"
    private const val CATEGORY_TAB_ID_NAME = "category_tab"
    private const val PAGE_DRAWER_LAYOUT_NAME = "page_drawer_button"
    private const val FORM_BUTTON_ID_NAME = "btn_form_folder"
    private const val REMOVE_BUTTON_ID_NAME = "btn_remove"
    private const val MOVE_CATEGORY_SHORTCUT_CLASS =
        "com.android.launcher3.popup.OplusBaseSystemShortcut\$MoveCategory"
    private const val SYSTEM_SHORTCUT_CLASS = "com.android.launcher3.popup.SystemShortcut"
    private const val OPLUS_ALERT_POPUP_CLASS = "com.android.launcher3.popup.OplusAlertPopup"
    private const val CATEGORY_MOVE_HELPER_CLASS =
        "com.android.launcher3.allapps.categoryfolder.CategoryMoveHelper"
    private const val SINGLE_CHOICE_LAYOUT_NAME = "coui_select_dialog_singlechoice"
    private const val POPUP_LIST_ITEM_CONVERTER_CLASS =
        "com.android.launcher3.popup.model.PopupListItemConverter"
    private const val BASE_POPUP_CONTAINER_CLASS =
        "com.android.launcher3.popup.view.BasePopupListWindowContainer"
    private const val ROUND_FRAME_LAYOUT_CLASS = "com.coui.appcompat.poplist.RoundFrameLayout"
    private const val ANIM_LEVEL_CLASS = "com.coui.appcompat.uiutil.AnimLevel"
    private const val LAUNCHER_THEME_STYLE_NAME = "LauncherActivityTheme"
    private const val COUI_CACHE_PREFS = "realos_launcher_coui_symbols"
    private const val COUI_RULE_VERSION = 1
    private const val CK_COUI_SET_CLICK = "coui_set_click"
    private const val CK_COUI_ITEM_TYPE = "coui_item_type"
    private const val CK_COUI_ITEM_ICON = "coui_item_icon"

    // ── Hotseat background ──
    private const val HOTSEAT_CLASS = "com.android.launcher3.OplusHotseat"
    private const val BLUR_FACTORY_CLASS =
        "com.android.launcher3.uioverrides.states.blurdrawable.BlurBaseFactory"
    private const val BLUR_PROPERTIES_COMPANION =
        "com.android.launcher3.uioverrides.states.blurdrawable.OplusBlurProperties\$Companion"
    private const val BLUR_PROPERTIES_CLASS =
        "com.android.launcher3.uioverrides.states.blurdrawable.OplusBlurProperties"
    private const val RENDER_EFFECT_MANAGER_CLASS =
        "com.android.launcher3.uioverrides.states.blurdrawable.RenderEffectManager"
    private const val EXPAND_UTILS_CLASS =
        "com.android.launcher3.hotseat.expand.ExpandUtils"


    /**
     * Unique anchor of the memory manager: a Settings.Secure key read and written only by the
     * memory manager. A caller relation from the memory panel narrows it to the refresh entry.
     */
    private const val MEMORY_MANAGER_ANCHOR = "allow_memory_info_display"

    /**
     * Unique anchor of the recent task card style: a Settings.Secure key that selects the card layout.
     */
    private const val RECENT_STYLE_ANCHOR = "key_recent_style"

    /**
     * Unique anchor of the lock setting fragment in ColorOS recents settings.
     */
    private const val LOCK_SETTING_ANCHOR = "category_display_information_recent_task"

    fun resolve(
        module: XposedModule,
        app: Application,
        classLoader: ClassLoader,
        memoryEnabled: Boolean,
        recentsExtraEnabled: Boolean,
        colorFilterEnabled: Boolean,
        categoryModeEnabled: Boolean,
        dockerBgEnabled: Boolean
    ): LauncherSymbols {
        val states = mutableMapOf<String, HookPointState>()
        val apkPath = app.applicationInfo?.sourceDir

        if (!memoryEnabled) MEMORY_HOOK_KEYS.forEach { states[it] = HookPointState.DISABLED }
        if (!recentsExtraEnabled) RECENTS_HOOK_KEYS.forEach { states[it] = HookPointState.DISABLED }
        if (!colorFilterEnabled) COLOR_FILTER_HOOK_KEYS.forEach { states[it] = HookPointState.DISABLED }
        if (!categoryModeEnabled) CATEGORY_MODE_HOOK_KEYS.forEach { states[it] = HookPointState.DISABLED }
        if (!dockerBgEnabled) DOCKER_BG_HOOK_KEYS.forEach { states[it] = HookPointState.DISABLED }

        val panelClass = if (memoryEnabled) classOrNull(classLoader, PANEL_CLASS) else null
        if (memoryEnabled) states[KEY_PANEL_CLASS] = panelClass.state()

        val structural = if (memoryEnabled || recentsExtraEnabled) {
            val cache = AntiTearingCache(
                context = app,
                prefsName = CACHE_PREFS,
                ruleVersion = RULE_VERSION,
                tag = TAG
            )
            resolveStructural(
                module, cache, fingerprintOf(apkPath), apkPath, classLoader,
                panelClass, states, memoryEnabled, recentsExtraEnabled
            )
        } else {
            Structural()
        }

        val lockSettingClass = if (memoryEnabled) {
            classOrNull(classLoader, LOCK_SETTING_FRAGMENT)
                ?: structural.lockSettingFragment?.restore(classLoader)
        } else null
        if (memoryEnabled) states[KEY_LOCK_SETTING_FRAGMENT] = lockSettingClass.state()

        val preferenceClass = if (memoryEnabled) classOrNull(classLoader, PREFERENCE_CLASS) else null
        val twoStateClass = if (memoryEnabled) classOrNull(classLoader, TWO_STATE_PREFERENCE_CLASS) else null
        val groupClass = if (memoryEnabled) classOrNull(classLoader, PREFERENCE_GROUP_CLASS) else null
        val couiSwitchClass = if (memoryEnabled) classOrNull(classLoader, COUI_SWITCH_PREFERENCE) else null
        if (memoryEnabled) {
            states[KEY_COUI_SWITCH_PREFERENCE] = when {
                couiSwitchClass == null -> HookPointState.MISSING
                runCatching { couiSwitchClass.getConstructor(android.content.Context::class.java) }.isSuccess ->
                    HookPointState.FOUND
                else -> HookPointState.ERROR
            }
        }

        val textViewField = if (memoryEnabled) singleFieldOfType(panelClass, TextView::class.java) else null
        if (memoryEnabled) states[KEY_MEMORY_TEXT_VIEW] = textViewField.state()

        val animatorField = if (memoryEnabled) singleFieldOfType(panelClass, ValueAnimator::class.java) else null
        if (memoryEnabled) {
            states[KEY_MEMORY_ANIMATOR] = when {
                animatorField != null -> HookPointState.FOUND
                panelClass == null -> HookPointState.MISSING
                else -> HookPointState.DISABLED
            }
        }

        val onCreateView = if (memoryEnabled) {
            lockSettingClass?.methodOrNull(
                "onCreateView",
                LayoutInflater::class.java,
                ViewGroup::class.java,
                android.os.Bundle::class.java
            ) ?: lockSettingClass?.declaredMethods?.firstOrNull {
                it.name == "onCreateView" && it.parameterCount == 3
            }?.apply { isAccessible = true }
        } else null
        if (memoryEnabled) states[KEY_LOCK_SETTING_ON_CREATE_VIEW] = onCreateView.state()

        val onResume = if (memoryEnabled) {
            lockSettingClass?.methodOrNull("onResume")
                ?: lockSettingClass?.declaredMethods?.firstOrNull {
                    it.name == "onResume" && it.parameterCount == 0
                }?.apply { isAccessible = true }
        } else null
        if (memoryEnabled) states[KEY_LOCK_SETTING_ON_RESUME] = onResume.state()

        val onPreferenceChange = if (memoryEnabled && lockSettingClass != null && preferenceClass != null) {
            lockSettingClass.methodOrNull("onPreferenceChange", preferenceClass, Any::class.java)
                ?: lockSettingClass.declaredMethods.firstOrNull { m ->
                    m.parameterCount == 2 &&
                        m.returnType == java.lang.Boolean.TYPE &&
                        preferenceClass.isAssignableFrom(m.parameterTypes[0])
                }?.apply { isAccessible = true }
        } else null
        if (memoryEnabled) states[KEY_LOCK_SETTING_ON_PREF_CHANGE] = onPreferenceChange.state()

        val updateMemorySwitch = if (memoryEnabled) {
            lockSettingClass?.methodOrNull("updateMemoryInfoSwitch", java.lang.Boolean.TYPE)
                ?: lockSettingClass?.declaredMethods?.firstOrNull { m ->
                    m.parameterCount == 1 &&
                        m.parameterTypes[0] == java.lang.Boolean.TYPE &&
                        m.returnType == java.lang.Void.TYPE
                }?.apply { isAccessible = true }
        } else null
        if (memoryEnabled) states[KEY_LOCK_SETTING_UPDATE_MEMORY_SWITCH] = updateMemorySwitch.state()

        val setVisible = if (memoryEnabled) preferenceClass?.methodOrNull("setVisible", java.lang.Boolean.TYPE) else null
        if (memoryEnabled) states[KEY_PREFERENCE_SET_VISIBLE] = setVisible.state()

        val twoStateSetChecked = if (memoryEnabled) twoStateClass?.methodOrNull("setChecked", java.lang.Boolean.TYPE) else null
        if (memoryEnabled) states[KEY_TWO_STATE_SET_CHECKED] = twoStateSetChecked.state()

        val groupAdd = if (memoryEnabled) resolveGroupAdd(groupClass, preferenceClass) else null
        if (memoryEnabled) {
            states[KEY_PREFERENCE_GROUP_ADD] = when {
                groupAdd != null -> HookPointState.FOUND
                groupClass == null || preferenceClass == null -> HookPointState.MISSING
                else -> HookPointState.ERROR
            }
        }
        val groupFind = if (memoryEnabled) resolveGroupFind(groupClass, preferenceClass) else null
        if (memoryEnabled) {
            states[KEY_PREFERENCE_GROUP_FIND] = when {
                groupFind != null -> HookPointState.FOUND
                groupClass == null || preferenceClass == null -> HookPointState.MISSING
                else -> HookPointState.ERROR
            }
        }

        val preferenceViewHolder = if (recentsExtraEnabled) classOrNull(classLoader, PREFERENCE_VIEW_HOLDER) else null
        val recentStyleClass = if (recentsExtraEnabled) classOrNull(classLoader, RECENT_STYLE_PREFERENCE) else null
        val recentStyleOnBind = if (recentsExtraEnabled) {
            if (recentStyleClass != null && preferenceViewHolder != null) {
                recentStyleClass.methodOrNull("onBindViewHolder", preferenceViewHolder)
            } else {
                recentStyleClass?.declaredMethods?.firstOrNull {
                    it.name == "onBindViewHolder" && it.parameterCount == 1
                }?.apply { isAccessible = true }
            }
        } else null
        if (recentsExtraEnabled) {
            states[KEY_RECENT_STYLE_PREFERENCE] = when {
                recentStyleOnBind != null -> HookPointState.FOUND
                recentStyleClass == null -> HookPointState.MISSING
                else -> HookPointState.ERROR
            }
        }

        val recentsClass = if (recentsExtraEnabled) {
            classOrNull(classLoader, RECENTS_VIEW_CLASS)
                ?: classOrNull(classLoader, "com.android.quickstep.views.LauncherRecentsView")
                ?: classOrNull(classLoader, "com.android.quickstep.views.RecentsView")
        } else null
        val currentDelegate = recentsClass?.let { clazz ->
            runCatching { clazz.getMethod("currentDelegate") }.getOrNull()
        }
        if (recentsExtraEnabled) {
            states[KEY_RECENTS_CURRENT_DELEGATE] = when {
                currentDelegate == null -> HookPointState.MISSING
                currentDelegate.returnType.isInterface -> HookPointState.FOUND
                else -> HookPointState.ERROR
            }
        }

        val managerClass = if (memoryEnabled) structural.memoryManager?.restore(classLoader) else null
        val managerGates = managerClass?.declaredMethods?.filter {
            it.parameterCount == 0 &&
                it.returnType == java.lang.Boolean.TYPE &&
                Modifier.isPublic(it.modifiers)
        }.orEmpty()

        val memoryManagerUpdate = managerClass?.declaredMethods?.firstOrNull { m ->
            m.parameterCount == 0 &&
                (m.returnType == java.lang.Void.TYPE || m.returnType.name == "void") &&
                !Modifier.isStatic(m.modifiers)
        }?.apply { isAccessible = true }
        if (memoryEnabled) states[KEY_MEMORY_MANAGER_UPDATE] = memoryManagerUpdate.state()


        val panelIsMem = if (memoryEnabled) panelClass?.methodOrNull("getIsMem") else null
        val gates = if (memoryEnabled) {
            when {
                managerGates.size == GATE_COUNT -> {
                    states[KEY_MEMORY_GATES] = HookPointState.FOUND
                    managerGates.map { MethodDescriptor.of(it) }
                }
                panelIsMem != null -> {
                    states[KEY_MEMORY_GATES] = HookPointState.FOUND
                    (managerGates + panelIsMem).map { MethodDescriptor.of(it) }
                }
                managerGates.isNotEmpty() -> {
                    states[KEY_MEMORY_GATES] = HookPointState.FOUND
                    managerGates.map { MethodDescriptor.of(it) }
                }
                else -> {
                    states[KEY_MEMORY_GATES] = HookPointState.ERROR
                    emptyList()
                }
            }
        } else emptyList()

        val colorFilter = if (colorFilterEnabled) {
            resolveColorFilter(module, app, classLoader, states)
        } else null

        val categoryMode = if (categoryModeEnabled) {
            resolveCategoryMode(module, app, classLoader, states)
        } else null

        val dockerBg = if (dockerBgEnabled) {
            resolveDockerBg(classLoader, states)
        } else null

        logStates(module, states)

        return LauncherSymbols(
            clearAllPanel = panelClass?.let { ClassDescriptor(it.name) },
            refreshMemory = structural.refreshEntry,
            memoryTextView = textViewField?.let { FieldDescriptor.of(it) },
            memoryAnimator = animatorField?.let { FieldDescriptor.of(it) },
            memoryGates = gates,
            memoryManager = structural.memoryManager,
            memoryManagerUpdate = memoryManagerUpdate?.let { MethodDescriptor.of(it) },
            memoryAllowField = structural.memoryAllowField,
            lockSettingFragment = lockSettingClass?.let { ClassDescriptor(it.name) },
            lockSettingOnCreateView = onCreateView?.let { MethodDescriptor.of(it) },
            lockSettingOnResume = onResume?.let { MethodDescriptor.of(it) },
            lockSettingOnPreferenceChange = onPreferenceChange?.let { MethodDescriptor.of(it) },
            lockSettingUpdateMemorySwitch = updateMemorySwitch?.let { MethodDescriptor.of(it) },
            preference = preferenceClass?.let { ClassDescriptor(it.name) },
            preferenceSetVisible = setVisible?.let { MethodDescriptor.of(it) },
            preferenceGroupAdd = groupAdd?.let { MethodDescriptor.of(it) },
            preferenceGroupFind = groupFind?.let { MethodDescriptor.of(it) },
            twoStateSetChecked = twoStateSetChecked?.let { MethodDescriptor.of(it) },
            couiSwitchPreference = couiSwitchClass?.let { ClassDescriptor(it.name) },
            recentStyleOnBindViewHolder = recentStyleOnBind?.let { MethodDescriptor.of(it) },
            recentStyleReader = structural.recentStyleReader,
            recentsCurrentDelegate = currentDelegate?.let { MethodDescriptor.of(it) },
            colorFilter = colorFilter,
            categoryMode = categoryMode,
            dockerBg = dockerBg,
            statusMap = states.toMap()
        )
    }

    /** Expected memory gate method count (show allowed / detail needed) */
    private const val GATE_COUNT = 2

    // ── Structural symbols (DexKit required) ───────────────────────────────────────────

    private data class Structural(
        val memoryManager: ClassDescriptor? = null,
        val memoryAllowField: FieldDescriptor? = null,
        val refreshEntry: MethodDescriptor? = null,
        val recentStyleReader: MethodDescriptor? = null,
        val lockSettingFragment: ClassDescriptor? = null
    )

    /**
     * Resolves obfuscated symbols that need DexKit, preferring the cache.
     *
     * A cache hit performs reflection restore validation without touching DexKit; a miss scans and writes back.
     */
    private fun resolveStructural(
        module: XposedModule,
        cache: AntiTearingCache,
        fingerprint: String,
        apkPath: String?,
        classLoader: ClassLoader,
        panelClass: Class<*>?,
        states: MutableMap<String, HookPointState>,
        memoryEnabled: Boolean,
        recentsExtraEnabled: Boolean
    ): Structural {
        val requestedScope = structuralScope(memoryEnabled, recentsExtraEnabled)

        cache.read(fingerprint)?.let { payload ->
            val cachedScope = (payload.symbols[CK_SCOPE] as? JsonSymbol)?.raw
                ?.split(',')?.filter { it.isNotBlank() }?.toSet().orEmpty()
            val scopeOk = (!memoryEnabled || SCOPE_MEMORY in cachedScope) &&
                (!recentsExtraEnabled || SCOPE_RECENTS in cachedScope)

            if (scopeOk) {
                val managerDescriptor = (payload.symbols[CK_MEMORY_MANAGER] as? ClassSymbol)?.descriptor
                val allowDescriptor = (payload.symbols[CK_MEMORY_ALLOW_FIELD] as? FieldSymbol)?.descriptor
                val refreshDescriptor = (payload.symbols[CK_REFRESH_ENTRY] as? MethodSymbol)?.descriptor
                val styleDescriptor = (payload.symbols[CK_RECENT_STYLE_READER] as? MethodSymbol)?.descriptor
                val fragmentDescriptor = (payload.symbols[CK_LOCK_SETTING_FRAGMENT] as? ClassSymbol)?.descriptor

                val managerOk = !memoryEnabled || managerDescriptor == null ||
                    managerDescriptor.restore(classLoader) != null
                val allowOk = !memoryEnabled || allowDescriptor == null ||
                    allowDescriptor.restore(classLoader) != null
                val refreshOk = !memoryEnabled || refreshDescriptor == null ||
                    refreshDescriptor.restore(classLoader) != null
                val styleOk = !recentsExtraEnabled || styleDescriptor == null ||
                    styleDescriptor.restore(classLoader) != null
                val fragmentOk = !memoryEnabled || fragmentDescriptor == null ||
                    fragmentDescriptor.restore(classLoader) != null

                if (managerOk && allowOk && refreshOk && styleOk && fragmentOk) {
                    if (memoryEnabled) {
                        states[KEY_MEMORY_MANAGER] = managerDescriptor.state()
                        states[KEY_MEMORY_ALLOW_FIELD] = allowDescriptor.state()
                        states[KEY_REFRESH_ENTRY] = refreshDescriptor.state()
                        states[KEY_LOCK_SETTING_FRAGMENT] = fragmentDescriptor.state()
                    }
                    if (recentsExtraEnabled) {
                        states[KEY_RECENT_STYLE_READER] = styleDescriptor.state()
                    }
                    module.log(
                        Log.INFO, TAG,
                        "Symbol cache hit (ruleVersion=$RULE_VERSION, scope=$requestedScope): " +
                            "manager=${managerDescriptor?.className ?: "null"} " +
                            "allow=${allowDescriptor?.fieldName ?: "null"} " +
                            "refresh=${refreshDescriptor?.methodName ?: "null"} " +
                            "styleReader=${styleDescriptor?.methodName ?: "null"} " +
                            "lockSetting=${fragmentDescriptor?.className ?: "null"}"
                    )
                    return Structural(
                        memoryManager = managerDescriptor.takeIf { memoryEnabled },
                        memoryAllowField = allowDescriptor.takeIf { memoryEnabled },
                        refreshEntry = refreshDescriptor.takeIf { memoryEnabled },
                        recentStyleReader = styleDescriptor.takeIf { recentsExtraEnabled },
                        lockSettingFragment = fragmentDescriptor.takeIf { memoryEnabled }
                    )
                }
                module.log(Log.WARN, TAG, "Symbol cache restore verification failed; rescanning")
            } else {
                module.log(Log.INFO, TAG, "Symbol cache scope miss; rescanning for $requestedScope")
            }
        }

        if (apkPath.isNullOrBlank()) {
            if (memoryEnabled) {
                states[KEY_MEMORY_MANAGER] = HookPointState.MISSING
                states[KEY_REFRESH_ENTRY] = HookPointState.MISSING
                states[KEY_LOCK_SETTING_FRAGMENT] = HookPointState.MISSING
            }
            if (recentsExtraEnabled) states[KEY_RECENT_STYLE_READER] = HookPointState.MISSING
            module.log(Log.WARN, TAG, "Host APK path is empty; skipping the DexKit structural scan")
            return Structural()
        }

        val scanned = DexKitRunner.withBridge(module, apkPath) { bridge ->
            scanWithDexKit(module, bridge, panelClass, classLoader, memoryEnabled, recentsExtraEnabled)
        }
        if (scanned == null) {
            if (memoryEnabled) {
                states[KEY_MEMORY_MANAGER] = HookPointState.ERROR
                states[KEY_REFRESH_ENTRY] = HookPointState.ERROR
                states[KEY_LOCK_SETTING_FRAGMENT] = HookPointState.ERROR
            }
            if (recentsExtraEnabled) states[KEY_RECENT_STYLE_READER] = HookPointState.ERROR
            return Structural()
        }

        if (memoryEnabled) {
            states[KEY_MEMORY_MANAGER] = scanned.memoryManager.state()
            states[KEY_MEMORY_ALLOW_FIELD] = scanned.memoryAllowField.state()
            states[KEY_REFRESH_ENTRY] = scanned.refreshEntry.state()
            states[KEY_LOCK_SETTING_FRAGMENT] = scanned.lockSettingFragment.state()
        }
        if (recentsExtraEnabled) states[KEY_RECENT_STYLE_READER] = scanned.recentStyleReader.state()

        val toCache = buildMap<String, SymbolDescriptor> {
            put(CK_SCOPE, JsonSymbol(requestedScope))
            if (memoryEnabled) {
                scanned.memoryManager?.let { put(CK_MEMORY_MANAGER, ClassSymbol(it)) }
                scanned.memoryAllowField?.let { put(CK_MEMORY_ALLOW_FIELD, FieldSymbol(it)) }
                scanned.refreshEntry?.let { put(CK_REFRESH_ENTRY, MethodSymbol(it)) }
                scanned.lockSettingFragment?.let { put(CK_LOCK_SETTING_FRAGMENT, ClassSymbol(it)) }
            }
            if (recentsExtraEnabled) {
                scanned.recentStyleReader?.let { put(CK_RECENT_STYLE_READER, MethodSymbol(it)) }
            }
        }
        cache.write(AntiTearingCache.CachePayload(fingerprint, RULE_VERSION, toCache))

        return scanned
    }

    /** Cache key names */
    private const val CK_SCOPE = "scope"
    private const val SCOPE_MEMORY = "memory"
    private const val SCOPE_RECENTS = "recents"
    private const val CK_MEMORY_MANAGER = "memory_manager"
    private const val CK_MEMORY_ALLOW_FIELD = "memory_allow_field"
    private const val CK_REFRESH_ENTRY = "refresh_entry"
    private const val CK_RECENT_STYLE_READER = "recent_style_reader"
    private const val CK_LOCK_SETTING_FRAGMENT = "lock_setting_fragment"

    private fun structuralScope(memoryEnabled: Boolean, recentsExtraEnabled: Boolean): String =
        buildList {
            if (memoryEnabled) add(SCOPE_MEMORY)
            if (recentsExtraEnabled) add(SCOPE_RECENTS)
        }.joinToString(",")

    /**
     * One DexKit scan resolves the structural symbols with a single bridge.
     *
     * The sub-chains are independent: a memory manager failure affects only the memory
     * panel hook points, and the recent task style reader and settings fragment still resolve.
     */
    private fun scanWithDexKit(
        module: XposedModule,
        bridge: org.luckypray.dexkit.DexKitBridge,
        panelClass: Class<*>?,
        classLoader: ClassLoader,
        memoryEnabled: Boolean,
        recentsExtraEnabled: Boolean
    ): Structural {
        var memoryManager: ClassDescriptor? = null
        var memoryAllowField: FieldDescriptor? = null
        var refreshEntry: MethodDescriptor? = null
        var lockSetting: ClassDescriptor? = null

        val styleReader = if (recentsExtraEnabled) resolveStyleReader(bridge, classLoader) else null

        if (memoryEnabled) {
            val managerClasses = bridge.findClass {
                matcher { usingStrings(MEMORY_MANAGER_ANCHOR) }
            }
            if (managerClasses.size != 1) {
                module.log(
                    Log.WARN, TAG,
                    "HookPoint[$KEY_MEMORY_MANAGER] state=ERROR anchor candidates=${managerClasses.size}; cannot converge on the refresh entry"
                )
            } else {
                val managerName = managerClasses.first().name
                memoryManager = ClassDescriptor(managerName)
                memoryAllowField = resolveMemoryAllowField(
                    module, bridge, managerClasses.first(), classLoader
                )

                val refreshCandidate = panelClass?.let { panel ->
                    bridge.findMethod {
                        matcher {
                            declaredClass(panel.name)
                            addInvoke { declaredClass(managerName) }
                        }
                    }.filter { m ->
                        m.paramCount == 1 &&
                            (m.paramTypeNames.getOrNull(0) == "boolean" || m.paramTypeNames.getOrNull(0) == "Z") &&
                            (m.returnTypeName == "void" || m.returnTypeName == "V")
                    }.singleOrNull()
                }

                if (refreshCandidate == null) {
                    module.log(Log.WARN, TAG, "HookPoint[$KEY_REFRESH_ENTRY] state=ERROR candidates are not unique")
                } else {
                    val refreshMethod = panelClass.methodOrNull(
                        refreshCandidate.name,
                        java.lang.Boolean.TYPE
                    )
                    if (refreshMethod == null) {
                        module.log(
                            Log.WARN, TAG,
                            "HookPoint[$KEY_REFRESH_ENTRY] state=ERROR reflective restore failed: ${refreshCandidate.name}"
                        )
                    } else {
                        refreshEntry = MethodDescriptor.of(refreshMethod)
                    }
                }
            }

            val fragmentCandidates = bridge.findClass {
                matcher { usingStrings(LOCK_SETTING_ANCHOR) }
            }
            lockSetting = if (fragmentCandidates.size == 1) {
                ClassDescriptor(fragmentCandidates.first().name)
            } else {
                if (fragmentCandidates.isEmpty()) {
                    module.log(Log.WARN, TAG, "HookPoint[$KEY_LOCK_SETTING_FRAGMENT] anchor not found")
                } else {
                    module.log(Log.WARN, TAG, "HookPoint[$KEY_LOCK_SETTING_FRAGMENT] candidates are not unique (${fragmentCandidates.size})")
                }
                null
            }
        }

        module.log(
            Log.INFO, TAG,
            "Structural symbols: manager=${memoryManager?.className ?: "null"} " +
                "allow=${memoryAllowField?.fieldName ?: "null"} " +
                "refresh=${refreshEntry?.methodName ?: "null"} " +
                "styleReader=${styleReader?.methodName ?: "null"} " +
                "lockSetting=${lockSetting?.className ?: "null"}"
        )

        return Structural(
            memoryManager = memoryManager,
            memoryAllowField = memoryAllowField,
            refreshEntry = refreshEntry,
            recentStyleReader = styleReader,
            lockSettingFragment = lockSetting
        )
    }

    /** Locates the memory manager display-allowed field: the only non-static final boolean. */
    private fun resolveMemoryAllowField(
        module: XposedModule,
        bridge: org.luckypray.dexkit.DexKitBridge,
        managerClass: org.luckypray.dexkit.result.ClassData,
        classLoader: ClassLoader
    ): FieldDescriptor? {
        val candidates = bridge.findField {
            searchInClass(listOf(managerClass))
            matcher {
                declaredClass(managerClass.name)
                type("boolean")
                modifiers(Modifier.FINAL, MatchType.Contains)
            }
        }.filter { !Modifier.isStatic(it.modifiers) }
        val target = candidates.singleOrNull()
        if (target == null) {
            module.log(
                Log.WARN, TAG,
                "HookPoint[$KEY_MEMORY_ALLOW_FIELD] state=ERROR candidates=${candidates.size}"
            )
            return null
        }
        val field = runCatching { target.getFieldInstance(classLoader) }.getOrNull()
        if (field == null) {
            module.log(
                Log.WARN, TAG,
                "HookPoint[$KEY_MEMORY_ALLOW_FIELD] state=ERROR reflective restore failed: ${target.fieldName}"
            )
            return null
        }
        field.isAccessible = true
        return FieldDescriptor.of(field)
    }

    /**
     * Locates the recent task card style read entry.
     *
     * Two-stage narrowing: the `key_recent_style` anchor plus signature narrows to one method,
     * then `declaredClassName` reflection restores it and a static + (Context) → String check
     * rejects overloads under the same anchor.
     */
    private fun resolveStyleReader(
        bridge: org.luckypray.dexkit.DexKitBridge,
        classLoader: ClassLoader
    ): MethodDescriptor? {
        val candidates = bridge.findMethod {
            matcher {
                usingStrings(RECENT_STYLE_ANCHOR)
                paramTypes("android.content.Context")
                returnType("java.lang.String")
            }
        }
        val target = candidates.singleOrNull() ?: return null

        val clazz = runCatching { classLoader.loadClass(target.declaredClassName) }.getOrNull()
            ?: return null

        val method = runCatching {
            clazz.methods.firstOrNull {
                it.name == target.name &&
                    Modifier.isStatic(it.modifiers) &&
                    it.parameterTypes.contentEquals(arrayOf(android.content.Context::class.java)) &&
                    it.returnType == String::class.java
            }?.apply { isAccessible = true }
        }.getOrNull() ?: return null

        return MethodDescriptor.of(method)
    }

    // ── Drawer color filter ──────────────────────────────────────────────────────────────

    private fun resolveColorFilter(
        module: XposedModule,
        app: Application,
        classLoader: ClassLoader,
        states: MutableMap<String, HookPointState>
    ): ColorFilterSymbols {
        val apkPath = app.applicationInfo?.sourceDir
        val cache = AntiTearingCache(
            context = app,
            prefsName = COLOR_CACHE_PREFS,
            ruleVersion = COLOR_RULE_VERSION,
            tag = TAG
        )
        val fingerprint = fingerprintOf(apkPath)

        cache.read(fingerprint)?.let { payload ->
            val cached = colorFilterFromCache(payload.symbols)
            if (colorFilterRestores(cached, classLoader)) {
                applyColorFilterStates(cached, states)
                module.log(
                    Log.INFO, TAG,
                    "Color filter symbol cache hit: " +
                        "theme=${cached.themeGate?.methodName ?: "null"}, " +
                        "bucket=${cached.bucketMethod?.methodName ?: "null"}, " +
                        "iconConfig=${cached.iconConfigFactory?.methodName ?: "null"}"
                )
                return cached
            }
            module.log(Log.WARN, TAG, "Color filter symbol cache restore failed; rescanning")
        }

        val direct = resolveColorFilterDirect(classLoader)
        val structural = if (!apkPath.isNullOrBlank()) {
            DexKitRunner.withBridge(module, apkPath) { bridge ->
                resolveColorFilterStructural(module, bridge, classLoader, direct)
            }
        } else {
            module.log(Log.WARN, TAG, "Host APK path is empty; color filter structural symbols unavailable")
            null
        }

        val symbols = structural?.copy(
            nightIcon = direct.nightIcon,
            darkIconFlag = direct.darkIconFlag,
            parseColorData = direct.parseColorData,
            bitmapField = direct.bitmapField,
            iconField = direct.iconField,
            arrangeColorClass = direct.arrangeColorClass,
            parseAllColorDatas = direct.parseAllColorDatas,
            colorDatasField = direct.colorDatasField,
            iconTypesField = direct.iconTypesField,
            pkgToComponentKeyField = direct.pkgToComponentKeyField,
            iconConfigCopy = direct.iconConfigCopy,
            iconConfigHasChanged = direct.iconConfigHasChanged
        ) ?: direct

        applyColorFilterStates(symbols, states)
        if (structural != null) {
            cache.write(
                AntiTearingCache.CachePayload(
                    fingerprint,
                    COLOR_RULE_VERSION,
                    colorFilterCacheEntries(symbols)
                )
            )
        }
        return symbols
    }

    private fun resolveColorFilterDirect(classLoader: ClassLoader): ColorFilterSymbols {
        val paletteClass = classOrNull(classLoader, DRAWER_PALETTE_CLASS)
        val appInfoClass = classOrNull(classLoader, APP_INFO_CLASS)
        val bitmapInfoClass = classOrNull(classLoader, BITMAP_INFO_CLASS)
        val arrangeColorClass = classOrNull(classLoader, ARRANGE_COLOR_CLASS)
            ?.takeIf { it.isEnum }
        val iconConfigClass = classOrNull(classLoader, ICON_CONFIG_CLASS)
        val sharedPrefsClass = classOrNull(classLoader, LAUNCHER_SHARED_PREFS_CLASS)
        val uiEngineClass = classOrNull(classLoader, UI_ENGINE_CLASS)

        return ColorFilterSymbols(
            nightIcon = uiEngineClass?.methodOrNull("isNightIcon")?.let { MethodDescriptor.of(it) },
            darkIconFlag = sharedPrefsClass?.methodOrNull(
                "getInt",
                Context::class.java,
                String::class.java,
                Integer.TYPE
            )?.let { MethodDescriptor.of(it) },
            parseColorData = appInfoClass?.let { infoClass ->
                paletteClass?.methodOrNull("parseColorData", infoClass)
            }?.let { MethodDescriptor.of(it) },
            bitmapField = findFieldHierarchy(appInfoClass, "bitmap", bitmapInfoClass)
                ?.let { FieldDescriptor.of(it) },
            iconField = bitmapInfoClass?.declaredFields?.singleOrNull {
                it.name == "icon" && it.type == Bitmap::class.java
            }?.apply { isAccessible = true }?.let { FieldDescriptor.of(it) },
            arrangeColorClass = arrangeColorClass?.let { ClassDescriptor(it.name) },
            parseAllColorDatas = paletteClass?.methodOrNull("parseAllColorDatas")
                ?.let { MethodDescriptor.of(it) },
            colorDatasField = paletteClass?.declaredFields?.singleOrNull {
                it.name == "colorDatas" && it.type == java.util.Hashtable::class.java
            }?.apply { isAccessible = true }?.let { FieldDescriptor.of(it) },
            iconTypesField = paletteClass?.declaredFields?.singleOrNull {
                it.name == "iconTypes" && it.type == java.util.Hashtable::class.java
            }?.apply { isAccessible = true }?.let { FieldDescriptor.of(it) },
            pkgToComponentKeyField = paletteClass?.declaredFields?.singleOrNull {
                it.name == "pkgToComponentKey" && it.type == java.util.Hashtable::class.java
            }?.apply { isAccessible = true }?.let { FieldDescriptor.of(it) },
            iconConfigCopy = iconConfigClass?.methodOrNull("copy")?.let { MethodDescriptor.of(it) },
            iconConfigHasChanged = iconConfigClass?.let { configClass ->
                configClass.methodOrNull("hasChanged", configClass)
            }?.let { MethodDescriptor.of(it) }
        )
    }

    private fun resolveColorFilterStructural(
        module: XposedModule,
        bridge: org.luckypray.dexkit.DexKitBridge,
        classLoader: ClassLoader,
        direct: ColorFilterSymbols
    ): ColorFilterSymbols {
        val arrangeColorClass = direct.arrangeColorClass?.restore(classLoader)
        val iconConfigClass = classOrNull(classLoader, ICON_CONFIG_CLASS)
        val itemInfoClass = classOrNull(classLoader, ITEM_INFO_CLASS)

        val themeCandidates = bridge.findMethod {
            matcher {
                usingStrings(DARK_ICON_FLAG_KEY)
                paramTypes()
                returnType("boolean")
                addCaller {
                    declaredClass(DRAWER_PALETTE_CLASS)
                    name("parseAllColorDatas")
                }
            }
        }
        val themeData = themeCandidates.singleOrNull()
        if (themeData == null) {
            module.log(
                Log.WARN, TAG,
                "HookPoint[$KEY_COLOR_FILTER_THEME_GATE] state=ERROR candidates=${themeCandidates.size}"
            )
        }
        val themeGate = themeData?.toMethodDescriptor()?.takeIf { descriptor ->
            descriptor.restore(classLoader)?.let { method ->
                Modifier.isStatic(method.modifiers) &&
                    method.parameterCount == 0 &&
                    method.returnType == java.lang.Boolean.TYPE
            } == true
        }

        val baseCandidates = if (themeData != null) {
            bridge.findMethod {
                matcher {
                    declaredClass(themeData.className)
                    paramTypes()
                    returnType("boolean")
                    addCaller(themeData.descriptor)
                }
            }
        } else emptyList()
        val baseData = baseCandidates.singleOrNull()
        if (themeData != null && baseData == null) {
            module.log(
                Log.WARN, TAG,
                "HookPoint[$KEY_COLOR_FILTER_BASE_GATE] state=ERROR candidates=${baseCandidates.size}"
            )
        }
        val baseGate = baseData?.toMethodDescriptor()?.takeIf { descriptor ->
            descriptor.restore(classLoader)?.let { method ->
                Modifier.isStatic(method.modifiers) &&
                    method.parameterCount == 0 &&
                    method.returnType == java.lang.Boolean.TYPE
            } == true
        }

        val bucketCandidates = bridge.findMethod {
            matcher {
                paramTypes(ITEM_INFO_CLASS, "android.graphics.Bitmap")
                addCaller {
                    declaredClass(DRAWER_PALETTE_CLASS)
                    name("parseColorWithBitmap")
                }
            }
        }
        val bucketData = bucketCandidates.singleOrNull()
        if (bucketData == null) {
            module.log(
                Log.WARN, TAG,
                "HookPoint[$KEY_COLOR_FILTER_BUCKET_METHOD] state=ERROR candidates=${bucketCandidates.size}"
            )
        }
        val bucketMethod = bucketData?.toMethodDescriptor()?.restore(classLoader)
        val bucketDescriptor = bucketMethod?.takeIf {
            Modifier.isStatic(it.modifiers) &&
                it.parameterTypes.size == 2 &&
                it.parameterTypes[0] == itemInfoClass &&
                it.parameterTypes[1] == Bitmap::class.java
        }?.let { MethodDescriptor.of(it) }
        val colorInfoConstructor = bucketMethod?.returnType?.declaredConstructors?.singleOrNull { ctor ->
            arrangeColorClass != null &&
                ctor.parameterTypes.contentEquals(
                    arrayOf(arrangeColorClass, java.util.ArrayList::class.java, Integer.TYPE)
                )
        }?.apply { isAccessible = true }?.let { ConstructorDescriptor.of(it) }
        if (bucketDescriptor != null && colorInfoConstructor == null) {
            module.log(
                Log.WARN, TAG,
                "HookPoint[$KEY_COLOR_FILTER_COLOR_INFO_CTOR] state=ERROR constructor not unique or missing"
            )
        }

        val factoryCandidates = bridge.findMethod {
            matcher {
                paramTypes()
                addCaller {
                    declaredClass(DRAWER_PALETTE_CLASS)
                    name("parseAllColorDatas")
                }
            }
        }
        val factoryMatches = factoryCandidates.mapNotNull { data ->
            val descriptor = data.toMethodDescriptor()
            val method = descriptor.restore(classLoader) ?: return@mapNotNull null
            if (!Modifier.isStatic(method.modifiers) || method.parameterCount != 0 ||
                iconConfigClass == null
            ) {
                return@mapNotNull null
            }
            val field = method.returnType.declaredFields.singleOrNull { it.type == iconConfigClass }
                ?: return@mapNotNull null
            descriptor to field.apply { isAccessible = true }
        }
        val factoryMatch = factoryMatches.singleOrNull()
        if (factoryMatch == null) {
            module.log(
                Log.WARN, TAG,
                "HookPoint[$KEY_COLOR_FILTER_ICON_CONFIG_FACTORY] state=ERROR candidates=${factoryMatches.size}"
            )
        }

        module.log(
            Log.INFO, TAG,
            "Color filter structural symbols: " +
                "theme=${themeGate?.methodName ?: "null"}, base=${baseGate?.methodName ?: "null"}, " +
                "bucket=${bucketDescriptor?.methodName ?: "null"}, " +
                "iconConfig=${factoryMatch?.first?.methodName ?: "null"}"
        )

        return ColorFilterSymbols(
            themeGate = themeGate,
            baseGate = baseGate,
            bucketMethod = bucketDescriptor,
            colorInfoConstructor = colorInfoConstructor,
            iconConfigFactory = factoryMatch?.first,
            iconConfigField = factoryMatch?.second?.let { FieldDescriptor.of(it) }
        )
    }

    private fun applyColorFilterStates(
        symbols: ColorFilterSymbols,
        states: MutableMap<String, HookPointState>
    ) {
        fun structural(key: String, descriptor: Any?) {
            states[key] = if (descriptor != null) HookPointState.FOUND else HookPointState.ERROR
        }
        fun direct(key: String, descriptor: Any?) {
            states[key] = if (descriptor != null) HookPointState.FOUND else HookPointState.MISSING
        }

        structural(KEY_COLOR_FILTER_THEME_GATE, symbols.themeGate)
        structural(KEY_COLOR_FILTER_BASE_GATE, symbols.baseGate)
        direct(KEY_COLOR_FILTER_NIGHT_ICON, symbols.nightIcon)
        direct(KEY_COLOR_FILTER_DARK_ICON_FLAG, symbols.darkIconFlag)
        direct(KEY_COLOR_FILTER_PARSE_COLOR_DATA, symbols.parseColorData)
        direct(KEY_COLOR_FILTER_BITMAP_FIELD, symbols.bitmapField)
        direct(KEY_COLOR_FILTER_ICON_FIELD, symbols.iconField)
        structural(KEY_COLOR_FILTER_BUCKET_METHOD, symbols.bucketMethod)
        structural(KEY_COLOR_FILTER_COLOR_INFO_CTOR, symbols.colorInfoConstructor)
        direct(KEY_COLOR_FILTER_ARRANGE_COLOR, symbols.arrangeColorClass)
        direct(KEY_COLOR_FILTER_PARSE_ALL, symbols.parseAllColorDatas)
        direct(KEY_COLOR_FILTER_COLOR_DATAS, symbols.colorDatasField)
        direct(KEY_COLOR_FILTER_ICON_TYPES, symbols.iconTypesField)
        direct(KEY_COLOR_FILTER_PKG_KEYS, symbols.pkgToComponentKeyField)
        structural(KEY_COLOR_FILTER_ICON_CONFIG_FACTORY, symbols.iconConfigFactory)
        structural(KEY_COLOR_FILTER_ICON_CONFIG_FIELD, symbols.iconConfigField)
        direct(KEY_COLOR_FILTER_ICON_CONFIG_COPY, symbols.iconConfigCopy)
        direct(KEY_COLOR_FILTER_ICON_CONFIG_CHANGED, symbols.iconConfigHasChanged)
    }

    private fun colorFilterCacheEntries(symbols: ColorFilterSymbols): Map<String, SymbolDescriptor> =
        buildMap {
            symbols.themeGate?.let { put(CK_COLOR_THEME_GATE, MethodSymbol(it)) }
            symbols.baseGate?.let { put(CK_COLOR_BASE_GATE, MethodSymbol(it)) }
            symbols.nightIcon?.let { put(CK_COLOR_NIGHT_ICON, MethodSymbol(it)) }
            symbols.darkIconFlag?.let { put(CK_COLOR_DARK_ICON_FLAG, MethodSymbol(it)) }
            symbols.parseColorData?.let { put(CK_COLOR_PARSE_COLOR_DATA, MethodSymbol(it)) }
            symbols.bitmapField?.let { put(CK_COLOR_BITMAP_FIELD, FieldSymbol(it)) }
            symbols.iconField?.let { put(CK_COLOR_ICON_FIELD, FieldSymbol(it)) }
            symbols.bucketMethod?.let { put(CK_COLOR_BUCKET_METHOD, MethodSymbol(it)) }
            symbols.colorInfoConstructor?.let { put(CK_COLOR_INFO_CTOR, ConstructorSymbol(it)) }
            symbols.arrangeColorClass?.let { put(CK_COLOR_ARRANGE_COLOR, ClassSymbol(it)) }
            symbols.parseAllColorDatas?.let { put(CK_COLOR_PARSE_ALL, MethodSymbol(it)) }
            symbols.colorDatasField?.let { put(CK_COLOR_DATAS_FIELD, FieldSymbol(it)) }
            symbols.iconTypesField?.let { put(CK_COLOR_TYPES_FIELD, FieldSymbol(it)) }
            symbols.pkgToComponentKeyField?.let { put(CK_COLOR_PKG_FIELD, FieldSymbol(it)) }
            symbols.iconConfigFactory?.let { put(CK_COLOR_CONFIG_FACTORY, MethodSymbol(it)) }
            symbols.iconConfigField?.let { put(CK_COLOR_CONFIG_FIELD, FieldSymbol(it)) }
            symbols.iconConfigCopy?.let { put(CK_COLOR_CONFIG_COPY, MethodSymbol(it)) }
            symbols.iconConfigHasChanged?.let { put(CK_COLOR_CONFIG_CHANGED, MethodSymbol(it)) }
        }

    private fun colorFilterFromCache(symbols: Map<String, SymbolDescriptor>): ColorFilterSymbols =
        ColorFilterSymbols(
            themeGate = (symbols[CK_COLOR_THEME_GATE] as? MethodSymbol)?.descriptor,
            baseGate = (symbols[CK_COLOR_BASE_GATE] as? MethodSymbol)?.descriptor,
            nightIcon = (symbols[CK_COLOR_NIGHT_ICON] as? MethodSymbol)?.descriptor,
            darkIconFlag = (symbols[CK_COLOR_DARK_ICON_FLAG] as? MethodSymbol)?.descriptor,
            parseColorData = (symbols[CK_COLOR_PARSE_COLOR_DATA] as? MethodSymbol)?.descriptor,
            bitmapField = (symbols[CK_COLOR_BITMAP_FIELD] as? FieldSymbol)?.descriptor,
            iconField = (symbols[CK_COLOR_ICON_FIELD] as? FieldSymbol)?.descriptor,
            bucketMethod = (symbols[CK_COLOR_BUCKET_METHOD] as? MethodSymbol)?.descriptor,
            colorInfoConstructor = (symbols[CK_COLOR_INFO_CTOR] as? ConstructorSymbol)?.descriptor,
            arrangeColorClass = (symbols[CK_COLOR_ARRANGE_COLOR] as? ClassSymbol)?.descriptor,
            parseAllColorDatas = (symbols[CK_COLOR_PARSE_ALL] as? MethodSymbol)?.descriptor,
            colorDatasField = (symbols[CK_COLOR_DATAS_FIELD] as? FieldSymbol)?.descriptor,
            iconTypesField = (symbols[CK_COLOR_TYPES_FIELD] as? FieldSymbol)?.descriptor,
            pkgToComponentKeyField = (symbols[CK_COLOR_PKG_FIELD] as? FieldSymbol)?.descriptor,
            iconConfigFactory = (symbols[CK_COLOR_CONFIG_FACTORY] as? MethodSymbol)?.descriptor,
            iconConfigField = (symbols[CK_COLOR_CONFIG_FIELD] as? FieldSymbol)?.descriptor,
            iconConfigCopy = (symbols[CK_COLOR_CONFIG_COPY] as? MethodSymbol)?.descriptor,
            iconConfigHasChanged = (symbols[CK_COLOR_CONFIG_CHANGED] as? MethodSymbol)?.descriptor
        )

    private fun colorFilterRestores(symbols: ColorFilterSymbols, classLoader: ClassLoader): Boolean =
        colorFilterCacheEntries(symbols).values.all { symbol ->
            when (symbol) {
                is ClassSymbol -> symbol.descriptor.restore(classLoader) != null
                is MethodSymbol -> symbol.descriptor.restore(classLoader) != null
                is FieldSymbol -> symbol.descriptor.restore(classLoader) != null
                is ConstructorSymbol -> symbol.descriptor.restore(classLoader) != null
                is JsonSymbol -> true
            }
        }

    private fun org.luckypray.dexkit.result.MethodData.toMethodDescriptor(): MethodDescriptor =
        MethodDescriptor(declaredClassName, name, returnTypeName, paramTypeNames)

    private const val CK_COLOR_THEME_GATE = "color_theme_gate"
    private const val CK_COLOR_BASE_GATE = "color_base_gate"
    private const val CK_COLOR_NIGHT_ICON = "color_night_icon"
    private const val CK_COLOR_DARK_ICON_FLAG = "color_dark_icon_flag"
    private const val CK_COLOR_PARSE_COLOR_DATA = "color_parse_color_data"
    private const val CK_COLOR_BITMAP_FIELD = "color_bitmap_field"
    private const val CK_COLOR_ICON_FIELD = "color_icon_field"
    private const val CK_COLOR_BUCKET_METHOD = "color_bucket_method"
    private const val CK_COLOR_INFO_CTOR = "color_info_ctor"
    private const val CK_COLOR_ARRANGE_COLOR = "color_arrange_color"
    private const val CK_COLOR_PARSE_ALL = "color_parse_all"
    private const val CK_COLOR_DATAS_FIELD = "color_datas_field"
    private const val CK_COLOR_TYPES_FIELD = "color_types_field"
    private const val CK_COLOR_PKG_FIELD = "color_pkg_field"
    private const val CK_COLOR_CONFIG_FACTORY = "color_config_factory"
    private const val CK_COLOR_CONFIG_FIELD = "color_config_field"
    private const val CK_COLOR_CONFIG_COPY = "color_config_copy"
    private const val CK_COLOR_CONFIG_CHANGED = "color_config_changed"

    // ── Combination mode ─────────────────────────────────────────────────────────────────

    private fun resolveCategoryMode(
        module: XposedModule,
        app: Application,
        classLoader: ClassLoader,
        states: MutableMap<String, HookPointState>
    ): CategoryModeSymbols {
        fun <T : Any> mark(key: String, value: T?): T? {
            states[key] = if (value != null) HookPointState.FOUND else HookPointState.MISSING
            return value
        }
        fun clazz(key: String, name: String): Class<*>? = mark(key, classOrNull(classLoader, name))
        fun method(
            key: String,
            owner: Class<*>?,
            name: String,
            vararg params: Class<*>
        ): java.lang.reflect.Method? = mark(key, owner.methodOrNull(name, *params))
        fun inheritedMethod(
            key: String,
            owner: Class<*>?,
            name: String,
            vararg params: Class<*>
        ): java.lang.reflect.Method? {
            var current = owner
            while (current != null && current != Any::class.java) {
                val value = runCatching {
                    current.getDeclaredMethod(name, *params).apply { isAccessible = true }
                }.getOrNull()
                if (value != null) {
                    states[key] = HookPointState.FOUND
                    return value
                }
                current = current.superclass
            }
            states[key] = if (owner == null) HookPointState.MISSING else HookPointState.ERROR
            return null
        }
        fun field(key: String, owner: Class<*>?, name: String): java.lang.reflect.Field? =
            mark(key, findFieldHierarchy(owner, name, null))
        fun resource(key: String, name: String, type: String): Int = mark(
            key,
            app.resources.getIdentifier(name, type, app.packageName).takeIf { it != 0 }
        ) ?: 0

        val allAppsUtils = clazz(KEY_CATEGORY_RECENT_GATE, ALL_APPS_UTILS_CLASS)
        val categoryType = clazz(KEY_CATEGORY_TITLE, APP_CATEGORY_TYPE_CLASS)
        val itemInfo = classOrNull(classLoader, ITEM_INFO_CLASS)
        val appInfo = clazz(KEY_CATEGORY_APP_INFO, APP_INFO_CLASS)
        val resourcesGetString = mark(
            KEY_CATEGORY_RESOURCES_GET_STRING,
            runCatching {
                Resources::class.java.getMethod("getString", Integer.TYPE)
            }.getOrNull()
        )
        val categoryTabStringId = resource(
            KEY_CATEGORY_TAB_STRING,
            CATEGORY_TAB_STRING_NAME,
            "string"
        )

        val recentGate = method(
            KEY_CATEGORY_RECENT_GATE,
            allAppsUtils,
            "isNeedRefillRecentAppsWhenCategoryPage",
            java.lang.Boolean.TYPE
        )
        val categoryTitle = method(
            KEY_CATEGORY_TITLE,
            categoryType,
            "getCategoryTitle",
            Context::class.java,
            String::class.java
        )
        val categoryOrder = method(
            KEY_CATEGORY_ORDER,
            categoryType,
            "getCategoryFolderOrder",
            String::class.java
        )
        val categoryEnumClass = clazz(KEY_CATEGORY_ENUM_CLASS, CATEGORY_TYPE_CLASS)
        val suggestionAliasField = field(
            KEY_CATEGORY_SUGGESTION_ALIAS,
            categoryEnumClass,
            "TYPE_SUGGESTION"
        )
        val predictionAliasField = field(
            KEY_CATEGORY_PREDICTION_ALIAS,
            categoryEnumClass,
            "TYPE_PREDICTION"
        )
        val categoryAliasMethod = method(
            KEY_CATEGORY_ALIAS_METHOD,
            categoryEnumClass,
            "getAliasName"
        )
        val otherCategoryMethod = method(
            KEY_CATEGORY_OTHER_RESOLVER,
            categoryType,
            "folderTypeToEnumCategoryType",
            Integer.TYPE
        )
        val setCategoryType = method(
            KEY_CATEGORY_SET_TYPE,
            itemInfo,
            "setCategoryType",
            String::class.java
        )
        val targetComponent = method(KEY_CATEGORY_TARGET_COMPONENT, itemInfo, "getTargetComponent")
        val targetUser = method(KEY_CATEGORY_TARGET_USER, itemInfo, "getUser")

        val alphabeticalAppsList = classOrNull(classLoader, ALPHABETICAL_APPS_LIST_CLASS)
        val launcherAlphabeticalAppsList = clazz(
            KEY_CATEGORY_LAUNCHER_APPS_LIST,
            LAUNCHER_ALPHABETICAL_APPS_LIST_CLASS
        )
        val categoryAdapterItem = classOrNull(
            classLoader,
            "$BASE_ALL_APPS_ADAPTER_CLASS\$CategoryAdapterItem"
        )

        val recentRefill = method(
            KEY_CATEGORY_REFILL,
            launcherAlphabeticalAppsList,
            "refillCategoryAdapterItemsRecentAddApps"
        )
        val categoryItemsField = field(
            KEY_CATEGORY_ITEMS,
            alphabeticalAppsList,
            "mCategoryAdapterItems"
        )
        val categoryPageField = field(
            KEY_CATEGORY_PAGE,
            alphabeticalAppsList,
            "mIsCategoryPage"
        )
        val appsField = field(
            KEY_CATEGORY_APPS_FIELD,
            alphabeticalAppsList,
            "mApps"
        )
        val categoryItemConstructor = mark(
            KEY_CATEGORY_ITEM_CTOR,
            runCatching {
                categoryAdapterItem?.getConstructor(Integer.TYPE, String::class.java)
            }.getOrNull()
        )
        val categoryItemTypeField = field(
            KEY_CATEGORY_ITEM_TYPE,
            categoryAdapterItem,
            "enumType"
        )
        val categoryItemViewTypeField = field(
            KEY_CATEGORY_ITEM_VIEW_TYPE,
            categoryAdapterItem,
            "viewType"
        )
        val categoryItemAppsField = field(
            KEY_CATEGORY_ITEM_APPS_FIELD,
            categoryAdapterItem,
            "itemInfoList"
        )

        val categoryTab = clazz(KEY_CATEGORY_TAB_CLASS, OPLUS_CATEGORY_TAB_CLASS)
        val launcherContainer = clazz(
            KEY_CATEGORY_CONTAINER_CLASS,
            OPLUS_LAUNCHER_CONTAINER_CLASS
        )
        val gridAdapter = clazz(KEY_CATEGORY_GRID_ADAPTER_CLASS, LAUNCHER_GRID_ADAPTER_CLASS)
        val launcher = clazz(KEY_CATEGORY_LAUNCHER_CLASS, LAUNCHER_CLASS)
        val pageDrawerButton = clazz(
            KEY_CATEGORY_DRAWER_BUTTON_CLASS,
            PAGE_DRAWER_BUTTON_CLASS
        )
        val categoryTabPositionMethod = inheritedMethod(
            KEY_CATEGORY_TAB_POSITION,
            categoryTab,
            "getSelectedSegmentPosition"
        )
        val activeAdapterMethod = method(
            KEY_CATEGORY_ACTIVE_ADAPTER,
            launcherContainer,
            "getActiveAdapter"
        )
        val selectedViewsMethod = method(
            KEY_CATEGORY_SELECTED_VIEWS,
            launcherContainer,
            "getSelectedViewList"
        )
        val showSelectedViewsMethod = method(
            KEY_CATEGORY_SHOW_SELECTED,
            gridAdapter,
            "showSelectedViews",
            List::class.java
        )
        val updateSelectionButtonsMethod = method(
            KEY_CATEGORY_UPDATE_SELECTION,
            gridAdapter,
            "updateEnableUninstallBtn",
            java.lang.Boolean.TYPE
        )
        val clearSelectedViewsMethod = method(
            KEY_CATEGORY_CLEAR_SELECTED,
            gridAdapter,
            "clearSelectedViews"
        )
        val adapterContextField = field(
            KEY_CATEGORY_ADAPTER_CONTEXT,
            gridAdapter,
            "mActivityContext"
        )
        val appsViewMethod = method(
            KEY_CATEGORY_APPS_VIEW,
            launcher,
            "getAppsView"
        )
        val pageDrawerInflatedMethod = method(
            KEY_CATEGORY_DRAWER_INFLATED,
            pageDrawerButton,
            "onButtonLayoutInflateFinished"
        )
        val categoryMenuItemsField = field(
            KEY_CATEGORY_MENU_ITEMS,
            launcherContainer,
            "mItemList"
        )
        val categoryMenuDataMethod = method(
            KEY_CATEGORY_MENU_DATA,
            launcherContainer,
            "initColorPopListWindowData"
        )
        val categoryMenuPopupField = field(
            KEY_CATEGORY_MENU_POPUP,
            launcherContainer,
            "mPopupWindow"
        )
        val popupDataProvider = classOrNull(classLoader, POPUP_DATA_PROVIDER_CLASS)
        val widgetCatalogSetMethod = method(
            KEY_CATEGORY_WIDGET_CATALOG_SET,
            popupDataProvider,
            "setAllWidgets",
            java.util.ArrayList::class.java
        )
        val widgetCatalogLauncherProviderMethod = method(
            KEY_CATEGORY_WIDGET_CATALOG_LAUNCHER_PROVIDER,
            launcher,
            "getPopupDataProvider"
        )
        val widgetCatalogAllWidgetsMethod = method(
            KEY_CATEGORY_WIDGET_CATALOG_ALL_WIDGETS,
            popupDataProvider,
            "getAllWidgets"
        )
        val launcherResumeMethod = method(
            KEY_CATEGORY_LAUNCHER_RESUME,
            launcher,
            "onResume"
        )
        val launcherPauseMethod = method(
            KEY_CATEGORY_LAUNCHER_PAUSE,
            launcher,
            "onPause"
        )
        val launcherStopMethod = method(
            KEY_CATEGORY_LAUNCHER_STOP,
            launcher,
            "onStop"
        )
        val launcherBackPressedMethod = method(
            KEY_CATEGORY_LAUNCHER_BACK_PRESSED,
            launcher,
            "onBackPressed"
        )
        val launcherGetDragLayerMethod = method(
            KEY_CATEGORY_LAUNCHER_GET_DRAG_LAYER,
            launcher,
            "getDragLayer"
        )
        val allAppsShowFolderBlurMethod = method(
            KEY_CATEGORY_ALLAPPS_SHOW_FOLDER_BLUR,
            launcherContainer,
            "showGaussianBlurViewForFolder"
        )
        val allAppsHideFolderBlurMethod = method(
            KEY_CATEGORY_ALLAPPS_HIDE_FOLDER_BLUR,
            launcherContainer,
            "hideGaussianBlurViewForFolder",
            android.view.View::class.java,
            java.lang.Boolean.TYPE
        )
        val customWidgetHostViewClass = mark(
            KEY_CATEGORY_CUSTOM_WIDGET_CLASS,
            classOrNull(classLoader, "com.android.launcher3.widget.CustomLauncherAppWidgetHostView")
        )
        val customWidgetOnMeasureMethod = method(
            KEY_CATEGORY_CUSTOM_WIDGET_ON_MEASURE,
            customWidgetHostViewClass,
            "onMeasure",
            Integer.TYPE,
            Integer.TYPE
        )
        val customWidgetOnLayoutMethod = method(
            KEY_CATEGORY_CUSTOM_WIDGET_ON_LAYOUT,
            customWidgetHostViewClass,
            "onLayout",
            java.lang.Boolean.TYPE,
            Integer.TYPE,
            Integer.TYPE,
            Integer.TYPE,
            Integer.TYPE
        )
        val customWidgetCornerRectField = field(
            KEY_CATEGORY_CUSTOM_WIDGET_CORNER_RECT,
            customWidgetHostViewClass,
            "mWidgetCornerRect"
        )
        val customWidgetChildScaleXField = field(
            KEY_CATEGORY_CUSTOM_WIDGET_SCALE_X,
            customWidgetHostViewClass,
            "mChildScaleX"
        )
        val customWidgetChildScaleYField = field(
            KEY_CATEGORY_CUSTOM_WIDGET_SCALE_Y,
            customWidgetHostViewClass,
            "mChildScaleY"
        )
        val widgetRowClass = classOrNull(classLoader, WIDGET_ROW_ENTRY_CLASS)
        val widgetCatalogRowPackageField = field(
            KEY_CATEGORY_WIDGET_CATALOG_ROW_PACKAGE,
            widgetRowClass,
            "mPkgItem"
        )
        val widgetCatalogRowWidgetsField = field(
            KEY_CATEGORY_WIDGET_CATALOG_ROW_WIDGETS,
            widgetRowClass,
            "mWidgets"
        )
        val packageItemClass = classOrNull(classLoader, PACKAGE_ITEM_INFO_CLASS)
        val widgetCatalogPackageNameField = field(
            KEY_CATEGORY_WIDGET_CATALOG_PACKAGE_NAME,
            packageItemClass,
            "packageName"
        )
        val widgetItemClass = classOrNull(classLoader, WIDGET_ITEM_CLASS)
        val widgetCatalogWidgetLabelField = field(
            KEY_CATEGORY_WIDGET_CATALOG_WIDGET_LABEL,
            widgetItemClass,
            "label"
        )
        val widgetCatalogWidgetSpanXField = field(
            KEY_CATEGORY_WIDGET_CATALOG_WIDGET_SPAN_X,
            widgetItemClass,
            "spanX"
        )
        val widgetCatalogWidgetSpanYField = field(
            KEY_CATEGORY_WIDGET_CATALOG_WIDGET_SPAN_Y,
            widgetItemClass,
            "spanY"
        )
        val widgetCatalogWidgetInfoField = field(
            KEY_CATEGORY_WIDGET_CATALOG_WIDGET_INFO,
            widgetItemClass,
            "widgetInfo"
        )
        val widgetCatalogWidgetCardField = field(
            KEY_CATEGORY_WIDGET_CATALOG_WIDGET_CARD,
            widgetItemClass,
            "cardConfigInfo"
        )
        val appWidgetProviderInfoClass = classOrNull(classLoader, APP_WIDGET_PROVIDER_INFO_CLASS)
        val widgetCatalogProviderField = field(
            KEY_CATEGORY_WIDGET_CATALOG_PROVIDER,
            appWidgetProviderInfoClass,
            "provider"
        )
        val categoryAdapterProvider = classOrNull(classLoader, CATEGORY_ADAPTER_PROVIDER_CLASS)
        val categoryViewHolder = classOrNull(
            classLoader,
            "$BASE_ALL_APPS_ADAPTER_CLASS\$ViewHolder"
        )
        val categoryBindMethod = if (categoryViewHolder != null) {
            method(
                KEY_CATEGORY_PROVIDER_BIND,
                categoryAdapterProvider,
                "onBindView",
                categoryViewHolder,
                Integer.TYPE
            )
        } else {
            states[KEY_CATEGORY_PROVIDER_BIND] = HookPointState.MISSING
            null
        }
        val categoryProviderAppsField = field(
            KEY_CATEGORY_PROVIDER_APPS,
            categoryAdapterProvider,
            "allApps"
        )
        val activityAllAppsContainer = classOrNull(classLoader, BASE_ALL_APPS_CONTAINER_CLASS)
        val categoryProviderAppsForCategoryMethod = method(
            KEY_CATEGORY_PROVIDER_APPS_FOR_CATEGORY,
            activityAllAppsContainer,
            "getAppsForCategory"
        )
        val activityContextField = field(
            KEY_CATEGORY_ACTIVITY_CONTEXT,
            alphabeticalAppsList,
            "mActivityContext"
        )
        val baseAllAppsAdapter = classOrNull(classLoader, BASE_ALL_APPS_ADAPTER_CLASS)
        // mAdapter lives on AlphabeticalAppsList; BaseAllAppsAdapter has no such field.
        val categoryAppsListAdapterField = field(
            KEY_CATEGORY_APPS_LIST_ADAPTER,
            alphabeticalAppsList,
            "mAdapter"
        )
        val categoryGetLayoutManagerMethod = method(
            KEY_CATEGORY_GET_LAYOUT_MANAGER,
            baseAllAppsAdapter,
            "getLayoutManager"
        )
        val gridLayoutManager = classOrNull(
            classLoader,
            "androidx.recyclerview.widget.GridLayoutManager"
        )
        val categorySpanLookupField = field(
            KEY_CATEGORY_SPAN_LOOKUP_FIELD,
            gridLayoutManager,
            "mSpanSizeLookup"
        )
        val categorySpanCountMethod = method(
            KEY_CATEGORY_SPAN_COUNT_METHOD,
            gridLayoutManager,
            "getSpanCount"
        )
        val oplusAllAppsGridAdapter = classOrNull(classLoader, OPLUS_ALL_APPS_GRID_ADAPTER_CLASS)
        val gridSetAppsPerRowMethod = method(
            KEY_CATEGORY_GRID_SET_APPS_PER_ROW,
            oplusAllAppsGridAdapter,
            "setAppsPerRow",
            Integer.TYPE
        )
        val gridLayoutSetSpanCountMethod = method(
            KEY_CATEGORY_GRID_SET_SPAN_COUNT,
            gridLayoutManager,
            "setSpanCount",
            Integer.TYPE
        )
        val gridAdapterAppsField = field(
            KEY_CATEGORY_GRID_ADAPTER_APPS,
            baseAllAppsAdapter,
            "mApps"
        )
        val widgetCell = classOrNull(classLoader, WIDGET_CELL_CLASS)
        val widgetCellApplyMethod = if (widgetItemClass != null) {
            method(
                KEY_CATEGORY_WIDGET_CELL_APPLY,
                widgetCell,
                "applyFromCellItem",
                widgetItemClass,
                java.util.function.Consumer::class.java
            )
        } else {
            states[KEY_CATEGORY_WIDGET_CELL_APPLY] = HookPointState.MISSING
            null
        }
        val widgetCellLayoutId = resource(
            KEY_CATEGORY_WIDGET_CELL_LAYOUT,
            WIDGET_CELL_LAYOUT_NAME,
            "layout"
        )
        val categoryItemOrderField = field(
            KEY_CATEGORY_ITEM_ORDER_FIELD,
            categoryAdapterItem,
            "categoryFolderOrder"
        )
        val categorySaveOrderMethod = method(
            KEY_CATEGORY_SAVE_ORDER,
            categoryType,
            "saveItemsOrder",
            java.util.ArrayList::class.java
        )
        val touchCallbackClass = classOrNull(classLoader, CATEGORY_TOUCH_CALLBACK_CLASS)
        val categoryTouchOnMoveMethod = mark(
            KEY_CATEGORY_TOUCH_ON_MOVE,
            touchCallbackClass?.declaredMethods?.singleOrNull { m ->
                m.name == "onMove" &&
                    m.parameterCount == 2 &&
                    m.parameterTypes[0] == m.parameterTypes[1] &&
                    m.returnType == java.lang.Boolean.TYPE
            }?.apply { isAccessible = true }
        )

        val categoryFolder = classOrNull(classLoader, CATEGORY_FOLDER_CLASS)
        val folderInfoClass = classOrNull(classLoader, FOLDER_INFO_CLASS)
        val activityContextClass = classOrNull(classLoader, ACTIVITY_CONTEXT_CLASS)
        val categoryFolderInflateMethod = method(
            KEY_CATEGORY_FOLDER_INFLATE,
            categoryFolder,
            "onFinishInflate"
        )
        val categoryFolderBindMethod = mark(
            KEY_CATEGORY_FOLDER_BIND,
            folderInfoClass?.let { categoryFolder.methodOrNull("bind", it) }
        )
        val categoryFolderInterceptTouchMethod = method(
            KEY_CATEGORY_FOLDER_INTERCEPT_TOUCH,
            categoryFolder,
            "onInterceptTouchEvent",
            android.view.MotionEvent::class.java
        )
        val categoryFolderNameField = field(
            KEY_CATEGORY_FOLDER_NAME,
            categoryFolder,
            "mFolderName"
        )
        val categoryFolderContentRootField = field(
            KEY_CATEGORY_FOLDER_CONTENT_ROOT,
            categoryFolder,
            "mFolderContentRoot"
        )
        val categoryFolderInfoField = field(KEY_CATEGORY_FOLDER_INFO, categoryFolder, "mInfo")
        val categoryFolderGroupMethod = method(
            KEY_CATEGORY_FOLDER_GROUP,
            itemInfo,
            "getRealEnumCategoryType"
        )
        val categoryFolderSetNameParamMethod = method(
            KEY_CATEGORY_FOLDER_SET_NAME_PARAM,
            categoryFolder,
            "setNameParam"
        )
        val categoryFolderSetNamePaddingMethod = method(
            KEY_CATEGORY_FOLDER_SET_NAME_PADDING,
            categoryFolder,
            "setNamePadding",
            Integer.TYPE
        )
        val categoryFolderAnimateOpenMethod = method(
            KEY_CATEGORY_FOLDER_ANIMATE_OPEN,
            categoryFolder,
            "animateOpen"
        )
        val categoryFolderCloseMethod = inheritedMethod(
            KEY_CATEGORY_FOLDER_CLOSE,
            categoryFolder,
            "close",
            java.lang.Boolean.TYPE
        )
        val categoryFolderHandleCloseMethod = method(
            KEY_CATEGORY_FOLDER_HANDLE_CLOSE,
            categoryFolder,
            "handleClose",
            java.lang.Boolean.TYPE,
            java.lang.Boolean.TYPE
        )
        val categoryFolderCloseCompleteMethod = method(
            KEY_CATEGORY_FOLDER_CLOSE_COMPLETE,
            categoryFolder,
            "closeComplete",
            java.lang.Boolean.TYPE
        )
        val categoryFolderIsOpenField = field(
            KEY_CATEGORY_FOLDER_IS_OPEN,
            categoryFolder,
            "mIsOpen"
        )
        val categoryFolderIsAnimatingClosedField = field(
            KEY_CATEGORY_FOLDER_IS_ANIMATING_CLOSED,
            categoryFolder,
            "mIsAnimatingClosed"
        )
        val categoryFolderGetOpenMethod = mark(
            KEY_CATEGORY_FOLDER_GET_OPEN,
            activityContextClass?.let { categoryFolder.methodOrNull("getOpen", it) }
        )
        val categoryFolderGetIconMethod = method(
            KEY_CATEGORY_FOLDER_GET_ICON,
            categoryFolder,
            "getCategoryFolderIcon"
        )
        val categoryFolderUpdateInfoMethod = method(
            KEY_CATEGORY_FOLDER_UPDATE_INFO,
            categoryFolder,
            "updateFolderInfo",
            String::class.java,
            String::class.java
        )
        val categoryIconContainer = classOrNull(classLoader, CATEGORY_ICON_CONTAINER_CLASS)
        val categoryIconBoundEnumMethod = method(
            KEY_CATEGORY_ICON_BOUND_ENUM,
            categoryIconContainer,
            "getBoundEnumType"
        )
        val categoryIconBindMethod = if (categoryAdapterItem != null && categoryViewHolder != null && baseAllAppsAdapter != null) {
            method(
                KEY_CATEGORY_ICON_BIND,
                categoryIconContainer,
                "bind",
                CharSequence::class.java,
                categoryAdapterItem,
                categoryViewHolder,
                baseAllAppsAdapter
            )
        } else {
            states[KEY_CATEGORY_ICON_BIND] = HookPointState.MISSING
            null
        }
        val categoryIconGetColumnMethod = method(
            KEY_CATEGORY_ICON_GET_COLUMN,
            categoryIconContainer,
            "getColumn"
        )
        val categoryIconGetMaxChildMethod = method(
            KEY_CATEGORY_ICON_GET_MAX_CHILD,
            categoryIconContainer,
            "getMaxChildCount"
        )
        val categoryIconOnMeasureMethod = method(
            KEY_CATEGORY_ICON_ON_MEASURE,
            categoryIconContainer,
            "onMeasure",
            Integer.TYPE,
            Integer.TYPE
        )
        val categoryIconOnLayoutMethod = method(
            KEY_CATEGORY_ICON_ON_LAYOUT,
            categoryIconContainer,
            "onLayout",
            java.lang.Boolean.TYPE,
            Integer.TYPE,
            Integer.TYPE,
            Integer.TYPE,
            Integer.TYPE
        )
        val categoryIconDisplayField = field(
            KEY_CATEGORY_ICON_DISPLAY,
            categoryIconContainer,
            "mDisplay"
        )
        val categoryIconWidthField = field(
            KEY_CATEGORY_ICON_WIDTH,
            categoryIconContainer,
            "mIconWidth"
        )
        val categoryIconNeedsBlurField = field(
            KEY_CATEGORY_ICON_NEEDS_BLUR,
            categoryIconContainer,
            "mNeedsBlurUpdate"
        )
        val categoryIconOldItemField = field(
            KEY_CATEGORY_ICON_OLD_ITEM,
            categoryIconContainer,
            "mOldItem"
        )
        val categoryIconTabletLayoutField = field(
            KEY_CATEGORY_ICON_TABLET_LAYOUT,
            categoryIconContainer,
            "mIsSupportNewTabletLayout"
        )
        val categoryDimenManager = classOrNull(classLoader, CATEGORY_ICON_DIMEN_MANAGER_CLASS)
        val categoryDimenFolderPaddingMethod = method(
            KEY_CATEGORY_DIMEN_FOLDER_PADDING,
            categoryDimenManager,
            "getCategoryFolderPaddingStart",
            Resources::class.java
        )
        val drawerViewPoolCoordinator = classOrNull(classLoader, DRAWER_VIEW_POOL_COORDINATOR_CLASS)
        val drawerPoolObtainPreviewChildMethod = if (categoryIconContainer != null) {
            method(
                KEY_CATEGORY_POOL_OBTAIN_PREVIEW_CHILD,
                drawerViewPoolCoordinator,
                "obtainPreviewChild",
                Context::class.java,
                categoryIconContainer,
                java.lang.Boolean.TYPE
            )
        } else {
            states[KEY_CATEGORY_POOL_OBTAIN_PREVIEW_CHILD] = HookPointState.MISSING
            null
        }
        val categoryStackedTextViewClass = clazz(
            KEY_CATEGORY_STACKED_TEXT_VIEW_CLASS,
            STACKED_BUBBLE_TEXT_VIEW_CLASS
        )
        val categoryLayoutClass = clazz(KEY_CATEGORY_LAYOUT_CLASS, CATEGORY_LAYOUT_CLASS)

        val allAppsGridAdapterClassName = "com.android.launcher3.allapps.AllAppsGridAdapter"
        val gridSpanSizerClass = classOrNull(classLoader, "$allAppsGridAdapterClassName\$GridSpanSizer")
        val gridSpanSizerGetSpanSizeMethod = method(
            KEY_CATEGORY_GRID_SPAN_SIZER_GET,
            gridSpanSizerClass,
            "getSpanSize",
            Integer.TYPE,
        )
        val gridSpanSizerAdapterField = mark(
            KEY_CATEGORY_GRID_SPAN_SIZER_ADAPTER,
            gridSpanSizerClass?.declaredFields
                ?.filter { field ->
                    baseAllAppsAdapter != null && baseAllAppsAdapter.isAssignableFrom(field.type)
                }
                ?.singleOrNull()
                ?.apply { isAccessible = true },
        )

        val categoryTouchGetMovementFlagsMethod = mark(
            KEY_CATEGORY_TOUCH_MOVEMENT_FLAGS,
            touchCallbackClass?.declaredMethods?.singleOrNull { m ->
                m.name == "getMovementFlags" && m.parameterCount == 1
            }?.apply { isAccessible = true },
        )

        val appsGridLayoutManagerClass = clazz(
            KEY_CATEGORY_2D_LM_CLASS,
            "$allAppsGridAdapterClassName\$AppsGridLayoutManager",
        )
        val appsGridIsCategoryField = field(
            KEY_CATEGORY_2D_IS_CATEGORY,
            appsGridLayoutManagerClass,
            "mIsCategoryLM",
        )
        val appsGridInDragStateField = field(
            KEY_CATEGORY_2D_IN_DRAG_STATE,
            appsGridLayoutManagerClass,
            "mIsInDragState",
        )
        val appsGridAdapterField = mark(
            KEY_CATEGORY_2D_ADAPTER_FIELD,
            appsGridLayoutManagerClass?.declaredFields
                ?.filter { field ->
                    baseAllAppsAdapter != null && baseAllAppsAdapter.isAssignableFrom(field.type)
                }
                ?.singleOrNull()
                ?.apply { isAccessible = true },
        )
        val onLayoutSignature = gridLayoutManager?.declaredMethods
            ?.filter { it.name == "onLayoutChildren" && it.parameterCount == 2 }
            ?.singleOrNull()
        val recyclerClass = onLayoutSignature?.parameterTypes?.getOrNull(0)
        val stateClass = onLayoutSignature?.parameterTypes?.getOrNull(1)
        val linearLayoutManager = gridLayoutManager?.superclass
        val rvLayoutManager = linearLayoutManager?.superclass

        val gridOnLayoutChildrenMethod = if (recyclerClass != null && stateClass != null) {
            inheritedMethod(
                KEY_CATEGORY_2D_ON_LAYOUT_CHILDREN,
                appsGridLayoutManagerClass ?: gridLayoutManager,
                "onLayoutChildren",
                recyclerClass,
                stateClass,
            )
        } else {
            mark(KEY_CATEGORY_2D_ON_LAYOUT_CHILDREN, null)
        }
        val gridScrollVerticallyByMethod = if (recyclerClass != null && stateClass != null) {
            inheritedMethod(
                KEY_CATEGORY_2D_SCROLL_VERTICALLY,
                appsGridLayoutManagerClass ?: gridLayoutManager,
                "scrollVerticallyBy",
                Integer.TYPE,
                recyclerClass,
                stateClass,
            )
        } else {
            mark(KEY_CATEGORY_2D_SCROLL_VERTICALLY, null)
        }
        val gridSupportsPredictiveAnimMethod = inheritedMethod(
            KEY_CATEGORY_2D_PREDICTIVE_ANIM,
            appsGridLayoutManagerClass ?: gridLayoutManager,
            "supportsPredictiveItemAnimations",
        )
        val linearComputeVerticalOffsetMethod = if (stateClass != null) {
            inheritedMethod(
                KEY_CATEGORY_2D_COMPUTE_OFFSET,
                linearLayoutManager,
                "computeVerticalScrollOffset",
                stateClass,
            )
        } else {
            mark(KEY_CATEGORY_2D_COMPUTE_OFFSET, null)
        }
        val linearComputeVerticalExtentMethod = if (stateClass != null) {
            inheritedMethod(
                KEY_CATEGORY_2D_COMPUTE_EXTENT,
                linearLayoutManager,
                "computeVerticalScrollExtent",
                stateClass,
            )
        } else {
            mark(KEY_CATEGORY_2D_COMPUTE_EXTENT, null)
        }
        val linearComputeVerticalRangeMethod = if (stateClass != null) {
            inheritedMethod(
                KEY_CATEGORY_2D_COMPUTE_RANGE,
                linearLayoutManager,
                "computeVerticalScrollRange",
                stateClass,
            )
        } else {
            mark(KEY_CATEGORY_2D_COMPUTE_RANGE, null)
        }
        val linearScrollToPositionMethod = inheritedMethod(
            KEY_CATEGORY_2D_SCROLL_TO_POS,
            linearLayoutManager,
            "scrollToPosition",
            Integer.TYPE,
        )
        val linearScrollToPositionWithOffsetMethod = inheritedMethod(
            KEY_CATEGORY_2D_SCROLL_TO_POS_OFFSET,
            linearLayoutManager,
            "scrollToPositionWithOffset",
            Integer.TYPE,
            Integer.TYPE,
        )
        val recyclerGetViewForPositionMethod = mark(
            KEY_CATEGORY_2D_RECYCLER_GET_VIEW,
            recyclerClass?.declaredMethods
                ?.filter { m ->
                    java.lang.reflect.Modifier.isPublic(m.modifiers) &&
                        !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                        m.parameterCount == 1 &&
                        m.parameterTypes[0] == Integer.TYPE &&
                        m.returnType == android.view.View::class.java
                }
                ?.singleOrNull()
                ?.apply { isAccessible = true },
        )
        val stateGetItemCountMethod = mark(
            KEY_CATEGORY_2D_STATE_GET_COUNT,
            stateClass?.declaredMethods
                ?.filter { m ->
                    java.lang.reflect.Modifier.isPublic(m.modifiers) &&
                        !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                        !m.isSynthetic &&
                        m.parameterCount == 0 &&
                        m.returnType == Integer.TYPE
                }
                ?.singleOrNull()
                ?.apply { isAccessible = true },
        )
        val layoutMgrDetachAndScrapMethod = if (recyclerClass != null) {
            inheritedMethod(
                KEY_CATEGORY_2D_DETACH_AND_SCRAP,
                rvLayoutManager,
                "detachAndScrapAttachedViews",
                recyclerClass,
            )
        } else {
            mark(KEY_CATEGORY_2D_DETACH_AND_SCRAP, null)
        }
        val layoutMgrRemoveAndRecycleMethod = if (recyclerClass != null) {
            inheritedMethod(
                KEY_CATEGORY_2D_REMOVE_AND_RECYCLE,
                rvLayoutManager,
                "removeAndRecycleView",
                android.view.View::class.java,
                recyclerClass,
            )
        } else {
            mark(KEY_CATEGORY_2D_REMOVE_AND_RECYCLE, null)
        }
        val layoutMgrAddViewMethod = inheritedMethod(
            KEY_CATEGORY_2D_ADD_VIEW,
            rvLayoutManager,
            "addView",
            android.view.View::class.java,
        )
        val layoutMgrLayoutDecoratedMethod = inheritedMethod(
            KEY_CATEGORY_2D_LAYOUT_DECORATED,
            rvLayoutManager,
            "layoutDecoratedWithMargins",
            android.view.View::class.java,
            Integer.TYPE,
            Integer.TYPE,
            Integer.TYPE,
            Integer.TYPE,
        )
        val layoutMgrOffsetChildrenVerticalMethod = inheritedMethod(
            KEY_CATEGORY_2D_OFFSET_VERTICAL,
            rvLayoutManager,
            "offsetChildrenVertical",
            Integer.TYPE,
        )
        val layoutMgrGetPositionMethod = inheritedMethod(
            KEY_CATEGORY_2D_GET_POSITION,
            rvLayoutManager,
            "getPosition",
            android.view.View::class.java,
        )
        val layoutMgrGetChildCountMethod = inheritedMethod(
            KEY_CATEGORY_2D_GET_CHILD_COUNT,
            rvLayoutManager,
            "getChildCount",
        )
        val layoutMgrGetChildAtMethod = inheritedMethod(
            KEY_CATEGORY_2D_GET_CHILD_AT,
            rvLayoutManager,
            "getChildAt",
            Integer.TYPE,
        )
        val layoutMgrGetWidthMethod = inheritedMethod(
            KEY_CATEGORY_2D_GET_WIDTH,
            rvLayoutManager,
            "getWidth",
        )
        val layoutMgrGetHeightMethod = inheritedMethod(
            KEY_CATEGORY_2D_GET_HEIGHT,
            rvLayoutManager,
            "getHeight",
        )
        val layoutMgrGetPaddingLeftMethod = inheritedMethod(
            KEY_CATEGORY_2D_GET_PADDING_LEFT,
            rvLayoutManager,
            "getPaddingLeft",
        )
        val layoutMgrGetPaddingTopMethod = inheritedMethod(
            KEY_CATEGORY_2D_GET_PADDING_TOP,
            rvLayoutManager,
            "getPaddingTop",
        )
        val layoutMgrGetPaddingRightMethod = inheritedMethod(
            KEY_CATEGORY_2D_GET_PADDING_RIGHT,
            rvLayoutManager,
            "getPaddingRight",
        )
        val layoutMgrGetPaddingBottomMethod = inheritedMethod(
            KEY_CATEGORY_2D_GET_PADDING_BOTTOM,
            rvLayoutManager,
            "getPaddingBottom",
        )

        val itemTouchHelperClass = clazz(
            KEY_CATEGORY_TOUCH_HELPER_CLASS,
            "com.android.launcher3.allapps.OplusItemTouchHelper",
        )
        val itemTouchRecyclerViewField = field(
            KEY_CATEGORY_TOUCH_HELPER_RV,
            itemTouchHelperClass,
            "mRecyclerView",
        )
        val touchGestureListenerClass = itemTouchHelperClass?.declaredFields
            ?.firstOrNull { it.name == "mItemTouchHelperGestureListener" }
            ?.type
        val itemTouchGestureOnLongPressMethod = method(
            KEY_CATEGORY_TOUCH_GESTURE_LONG_PRESS,
            touchGestureListenerClass,
            "onLongPress",
            android.view.MotionEvent::class.java,
        )
        val itemTouchGestureOuterField = mark(
            KEY_CATEGORY_TOUCH_GESTURE_OUTER,
            touchGestureListenerClass?.declaredFields
                ?.filter { it.type == itemTouchHelperClass }
                ?.singleOrNull()
                ?.apply { isAccessible = true },
        )
        val touchListenerInterface = itemTouchHelperClass?.declaredFields
            ?.firstOrNull { it.name == "mOnItemTouchListener" }
            ?.type
        val touchListenerCandidates = if (itemTouchHelperClass != null) {
            (itemTouchHelperClass.declaredClasses.toList() +
                (1..8).mapNotNull { index ->
                    classOrNull(classLoader, "${itemTouchHelperClass.name}\$$index")
                }).distinct()
        } else {
            emptyList()
        }
        val touchListenerImplClass = touchListenerCandidates
            .filter { cls ->
                (touchListenerInterface == null || touchListenerInterface.isAssignableFrom(cls)) &&
                    cls.declaredMethods.any {
                        it.name == "onInterceptTouchEvent" && it.parameterCount == 2
                    } &&
                    cls.declaredMethods.any {
                        it.name == "onTouchEvent" && it.parameterCount == 2
                    }
            }
            .singleOrNull()
        val itemTouchListenerInterceptMethod = mark(
            KEY_CATEGORY_TOUCH_LISTENER_INTERCEPT,
            touchListenerImplClass?.declaredMethods
                ?.filter { it.name == "onInterceptTouchEvent" && it.parameterCount == 2 }
                ?.singleOrNull()
                ?.apply { isAccessible = true },
        )
        val itemTouchListenerTouchMethod = mark(
            KEY_CATEGORY_TOUCH_LISTENER_TOUCH,
            touchListenerImplClass?.declaredMethods
                ?.filter { it.name == "onTouchEvent" && it.parameterCount == 2 }
                ?.singleOrNull()
                ?.apply { isAccessible = true },
        )
        val categoryLayoutTypeField = field(
            KEY_CATEGORY_LAYOUT_TYPE,
            categoryLayoutClass,
            "categoryType"
        )
        val categoryDiffClass = classOrNull(classLoader, CATEGORY_DIFF_CALLBACK_CLASS)
        val categoryDiffContentsSameMethod = method(
            KEY_CATEGORY_DIFF_CONTENTS_SAME,
            categoryDiffClass,
            "areContentsTheSame",
            Integer.TYPE,
            Integer.TYPE
        )
        val categoryDiffNewListField = field(
            KEY_CATEGORY_DIFF_NEW_LIST,
            categoryDiffClass,
            "mNewList"
        )
        val categoryAdapterRecyclerViewField = field(
            KEY_CATEGORY_ADAPTER_RV,
            baseAllAppsAdapter,
            "mRecyclerView"
        )
        val categoryTitleId = resource(
            KEY_CATEGORY_TITLE_ID,
            CATEGORY_TITLE_ID_NAME,
            "id"
        )
        val folderInfoContentsField = field(
            KEY_CATEGORY_FOLDER_CONTENTS,
            folderInfoClass,
            "contents"
        )
        val folderInfoTitleField = field(
            KEY_CATEGORY_FOLDER_INFO_TITLE,
            folderInfoClass,
            "title"
        )

        val moveCategoryShortcut = classOrNull(classLoader, MOVE_CATEGORY_SHORTCUT_CLASS)
        val systemShortcut = classOrNull(classLoader, SYSTEM_SHORTCUT_CLASS)
        val moveCategoryOnClickMethod = method(
            KEY_CATEGORY_MOVE_SHORTCUT_ON_CLICK,
            moveCategoryShortcut,
            "onClick",
            View::class.java
        )
        val shortcutTargetField = field(
            KEY_CATEGORY_SHORTCUT_TARGET,
            systemShortcut,
            "mTarget"
        )
        val shortcutItemInfoField = field(
            KEY_CATEGORY_SHORTCUT_ITEM_INFO,
            systemShortcut,
            "mItemInfo"
        )
        val alertPopupClass = classOrNull(classLoader, OPLUS_ALERT_POPUP_CLASS)
        val alertPopupSingleChoiceMethod = mark(
            KEY_CATEGORY_ALERT_SINGLE_CHOICE,
            alertPopupClass?.declaredMethods?.singleOrNull { m ->
                m.name == "createSingleChoiceDialog" &&
                    m.parameterCount == 4 &&
                    android.widget.BaseAdapter::class.java.isAssignableFrom(m.parameterTypes[0]) &&
                    m.parameterTypes[1] == Array<String>::class.java &&
                    m.parameterTypes[2] == Integer.TYPE &&
                    android.content.DialogInterface.OnClickListener::class.java.isAssignableFrom(m.parameterTypes[3])
            }?.apply { isAccessible = true }
        )
        val moveAdapterCtor = mark(
            KEY_CATEGORY_MOVE_ADAPTER_CTOR,
            alertPopupSingleChoiceMethod?.parameterTypes?.getOrNull(0)?.let { adapterCls ->
                runCatching {
                    adapterCls.getConstructor(
                        Context::class.java,
                        Integer.TYPE,
                        Array<CharSequence>::class.java,
                        Array<CharSequence>::class.java,
                        BooleanArray::class.java,
                        java.lang.Boolean.TYPE
                    ).apply { isAccessible = true }
                }.getOrNull()
            }
        )
        val moveListenerClass = alertPopupSingleChoiceMethod?.parameterTypes?.getOrNull(3)
        val moveListenerOnClickMethod = method(
            KEY_CATEGORY_MOVE_LISTENER_ON_CLICK,
            moveListenerClass,
            "onClick",
            android.content.DialogInterface::class.java,
            Integer.TYPE
        )
        val moveListenerIdsField = mark(
            KEY_CATEGORY_MOVE_LISTENER_IDS,
            moveListenerClass?.declaredFields?.singleOrNull { f ->
                !Modifier.isStatic(f.modifiers) && f.type == Array<String>::class.java
            }?.apply { isAccessible = true }
        )
        val categorySingleChoiceLayoutId = resource(
            KEY_CATEGORY_SINGLE_CHOICE_LAYOUT,
            SINGLE_CHOICE_LAYOUT_NAME,
            "layout"
        )
        val categoryMoveHelper = classOrNull(classLoader, CATEGORY_MOVE_HELPER_CLASS)
        val categoryMoveHelperMethod = mark(
            KEY_CATEGORY_MOVE_HELPER_PERFORM,
            if (categoryMoveHelper != null && itemInfo != null) {
                categoryMoveHelper.declaredMethods.singleOrNull { m ->
                    Modifier.isStatic(m.modifiers) &&
                        m.parameterCount == 3 &&
                        m.parameterTypes[0] == itemInfo &&
                        m.parameterTypes[1] == Context::class.java &&
                        m.parameterTypes[2] == String::class.java &&
                        m.returnType == Void.TYPE
                }?.apply { isAccessible = true }
            } else {
                null
            }
        )
        val categoryMoveResolveContactsMethod = mark(
            KEY_CATEGORY_MOVE_CONTACTS,
            itemInfo?.let { infoCls ->
                categoryMoveHelper.methodOrNull(
                    "resolveContactsComponentName",
                    infoCls,
                    String::class.java
                )
            }
        )
        val oplusAlphabeticalAppsList = classOrNull(classLoader, OPLUS_ALPHABETICAL_APPS_LIST_CLASS)
        val invalidateCategoryFingerprintMethod = method(
            KEY_CATEGORY_INVALIDATE_FINGERPRINT,
            oplusAlphabeticalAppsList,
            "invalidateCategoryDataFingerprint"
        )
        val getAppsStoreMethod = method(
            KEY_CATEGORY_GET_APPS_STORE,
            activityAllAppsContainer,
            "getAppsStore"
        )
        val oplusAllAppsStore = classOrNull(classLoader, OPLUS_ALL_APPS_STORE_CLASS)
        val appsStoreNotifyUpdateMethod = method(
            KEY_CATEGORY_NOTIFY_UPDATE,
            oplusAllAppsStore,
            "notifyUpdate"
        )

        val categoryTabId = resource(KEY_CATEGORY_TAB_ID, CATEGORY_TAB_ID_NAME, "id")
        val pageDrawerLayoutId = resource(
            KEY_CATEGORY_DRAWER_LAYOUT_ID,
            PAGE_DRAWER_LAYOUT_NAME,
            "layout"
        )
        val formButtonId = resource(KEY_CATEGORY_FORM_BUTTON_ID, FORM_BUTTON_ID_NAME, "id")
        val removeButtonId = resource(KEY_CATEGORY_REMOVE_BUTTON_ID, REMOVE_BUTTON_ID_NAME, "id")
        val categoryPopupThemeId =
            resource(KEY_CATEGORY_POPUP_THEME_ID, LAUNCHER_THEME_STYLE_NAME, "style")

        val couiPopupWindowClass = mark(
            KEY_CATEGORY_COUI_POPUP_WINDOW_CLASS,
            categoryMenuPopupField?.type?.takeIf { cls ->
                android.widget.PopupWindow::class.java.isAssignableFrom(cls) &&
                    runCatching { cls.getConstructor(Context::class.java) }.isSuccess
            }
        )
        val couiPopupSetItemListMethod = mark(
            KEY_CATEGORY_COUI_POPUP_SET_ITEMS,
            couiPopupWindowClass?.declaredMethods?.singleOrNull { m ->
                Modifier.isPublic(m.modifiers) &&
                    m.parameterCount == 1 &&
                    m.parameterTypes[0] == List::class.java &&
                    m.returnType == Void.TYPE
            }?.apply { isAccessible = true }
        )
        val couiPopupShowMethod = mark(
            KEY_CATEGORY_COUI_POPUP_SHOW,
            couiPopupWindowClass?.declaredMethods?.singleOrNull { m ->
                Modifier.isPublic(m.modifiers) &&
                    m.parameterCount == 1 &&
                    m.parameterTypes[0] == View::class.java &&
                    m.returnType == Void.TYPE
            }?.apply { isAccessible = true }
        )
        val itemConverterClass = classOrNull(classLoader, POPUP_LIST_ITEM_CONVERTER_CLASS)
        val convertAppShortcut = itemConverterClass?.declaredMethods?.firstOrNull {
            it.name == "convertAppShortcut" && Modifier.isStatic(it.modifiers)
        }
        val couiPopupItemClass = mark(
            KEY_CATEGORY_COUI_POPUP_ITEM_CLASS,
            convertAppShortcut?.returnType?.takeIf { !it.isPrimitive && it != Any::class.java }
        )
        val couiPopupItemCtor = mark(
            KEY_CATEGORY_COUI_POPUP_ITEM_CTOR,
            runCatching {
                couiPopupItemClass?.getConstructor(
                    String::class.java,
                    java.lang.Boolean.TYPE,
                    java.lang.Boolean.TYPE
                )
            }.getOrNull()
        )
        var couiTitleField: java.lang.reflect.Field? = null
        var couiCheckedField: java.lang.reflect.Field? = null
        var couiEnabledField: java.lang.reflect.Field? = null
        if (couiPopupItemClass != null && couiPopupItemCtor != null) {
            runCatching {
                val probeTrueFalse = couiPopupItemCtor.newInstance("__REALOS_TITLE_1__", true, false)
                val probeFalseTrue = couiPopupItemCtor.newInstance("__REALOS_TITLE_2__", false, true)
                val itemFields = couiPopupItemClass.declaredFields
                    .filter { !Modifier.isStatic(it.modifiers) }
                    .onEach { it.isAccessible = true }
                couiTitleField = itemFields.singleOrNull {
                    it.type == String::class.java &&
                        it.get(probeTrueFalse) == "__REALOS_TITLE_1__" &&
                        it.get(probeFalseTrue) == "__REALOS_TITLE_2__"
                }
                couiCheckedField = itemFields.singleOrNull {
                    it.type == java.lang.Boolean.TYPE &&
                        it.getBoolean(probeTrueFalse) &&
                        !it.getBoolean(probeFalseTrue)
                }
                couiEnabledField = itemFields.singleOrNull {
                    it.type == java.lang.Boolean.TYPE &&
                        !it.getBoolean(probeTrueFalse) &&
                        it.getBoolean(probeFalseTrue)
                }
            }
        }
        mark(KEY_CATEGORY_COUI_POPUP_ITEM_TITLE, couiTitleField)
        mark(KEY_CATEGORY_COUI_POPUP_ITEM_CHECKED, couiCheckedField)
        mark(KEY_CATEGORY_COUI_POPUP_ITEM_ENABLED, couiEnabledField)

        val couiStructural = resolveCouiPopupStructural(
            module = module,
            app = app,
            classLoader = classLoader,
            popupClass = couiPopupWindowClass,
            popupItemClass = couiPopupItemClass,
        )
        val couiPopupSetItemClickMethod = mark(
            KEY_CATEGORY_COUI_POPUP_SET_CLICK,
            couiStructural.setItemClickMethod
        )
        val couiPopupItemTypeField = mark(
            KEY_CATEGORY_COUI_POPUP_ITEM_TYPE,
            couiStructural.itemTypeField
        )
        val couiPopupItemIconDrawableField = mark(
            KEY_CATEGORY_COUI_POPUP_ITEM_ICON,
            couiStructural.itemIconField
        )
        val roundLayoutClass = clazz(KEY_CATEGORY_COUI_ROUND_LAYOUT_CLASS, ROUND_FRAME_LAYOUT_CLASS)
        val couiAnimLevelClass = mark(
            KEY_CATEGORY_COUI_ANIM_LEVEL_CLASS,
            classOrNull(classLoader, ANIM_LEVEL_CLASS)?.takeIf { cls ->
                cls.isEnum && cls.enumConstants?.any { (it as? Enum<*>)?.name == "MID_END" } == true
            }
        )
        val couiPopupContainerFields = mark(
            KEY_CATEGORY_COUI_POPUP_CONTAINERS,
            if (couiPopupWindowClass != null && roundLayoutClass != null) {
                couiPopupWindowClass.declaredFields
                    .filter { !Modifier.isStatic(it.modifiers) && it.type == roundLayoutClass }
                    .onEach { it.isAccessible = true }
                    .takeIf { it.isNotEmpty() }
            } else {
                null
            }
        ).orEmpty()
        val blurBuilderPair = if (roundLayoutClass != null && couiAnimLevelClass != null) {
            roundLayoutClass.declaredFields
                .filter { !Modifier.isStatic(it.modifiers) && !it.type.isPrimitive && it.type != Any::class.java }
                .flatMap { fld ->
                    fld.type.declaredMethods
                        .filter { m ->
                            Modifier.isPublic(m.modifiers) &&
                                !Modifier.isStatic(m.modifiers) &&
                                m.parameterCount == 2 &&
                                m.parameterTypes[0] == java.lang.Boolean.TYPE &&
                                m.parameterTypes[1] == couiAnimLevelClass &&
                                m.returnType == Void.TYPE
                        }
                        .map { m -> fld to m }
                }
                .singleOrNull()
                ?.let { (fld, m) ->
                    fld.isAccessible = true
                    m.isAccessible = true
                    fld to m
                }
        } else {
            null
        }
        val couiRoundLayoutBlurBuilderField = mark(
            KEY_CATEGORY_COUI_BLUR_BUILDER_FIELD,
            blurBuilderPair?.first
        )
        val couiBlurBuilderEnableMethod = mark(
            KEY_CATEGORY_COUI_BLUR_ENABLE,
            blurBuilderPair?.second
        )

        return CategoryModeSymbols(
            recentInstallGate = recentGate?.let { MethodDescriptor.of(it) },
            categoryTitle = categoryTitle?.let { MethodDescriptor.of(it) },
            categoryOrder = categoryOrder?.let { MethodDescriptor.of(it) },
            categoryEnumClass = categoryEnumClass?.let { ClassDescriptor(it.name) },
            suggestionAliasField = suggestionAliasField?.let { FieldDescriptor.of(it) },
            predictionAliasField = predictionAliasField?.let { FieldDescriptor.of(it) },
            categoryAliasMethod = categoryAliasMethod?.let { MethodDescriptor.of(it) },
            otherCategoryMethod = otherCategoryMethod?.let { MethodDescriptor.of(it) },
            setCategoryType = setCategoryType?.let { MethodDescriptor.of(it) },
            targetComponent = targetComponent?.let { MethodDescriptor.of(it) },
            targetUser = targetUser?.let { MethodDescriptor.of(it) },
            appInfoClass = appInfo?.let { ClassDescriptor(it.name) },
            resourcesGetString = resourcesGetString?.let { MethodDescriptor.of(it) },
            categoryTabStringId = categoryTabStringId,
            recentRefill = recentRefill?.let { MethodDescriptor.of(it) },
            categoryItemsField = categoryItemsField?.let { FieldDescriptor.of(it) },
            categoryPageField = categoryPageField?.let { FieldDescriptor.of(it) },
            categoryItemConstructor = categoryItemConstructor?.let { ConstructorDescriptor.of(it) },
            categoryItemTypeField = categoryItemTypeField?.let { FieldDescriptor.of(it) },
            categoryItemViewTypeField = categoryItemViewTypeField?.let { FieldDescriptor.of(it) },
            appsField = appsField?.let { FieldDescriptor.of(it) },
            categoryItemAppsField = categoryItemAppsField?.let { FieldDescriptor.of(it) },
            categoryTabClass = categoryTab?.let { ClassDescriptor(it.name) },
            categoryTabPositionMethod = categoryTabPositionMethod?.let { MethodDescriptor.of(it) },
            launcherContainerClass = launcherContainer?.let { ClassDescriptor(it.name) },
            activeAdapterMethod = activeAdapterMethod?.let { MethodDescriptor.of(it) },
            selectedViewsMethod = selectedViewsMethod?.let { MethodDescriptor.of(it) },
            gridAdapterClass = gridAdapter?.let { ClassDescriptor(it.name) },
            showSelectedViewsMethod = showSelectedViewsMethod?.let { MethodDescriptor.of(it) },
            updateSelectionButtonsMethod = updateSelectionButtonsMethod?.let { MethodDescriptor.of(it) },
            clearSelectedViewsMethod = clearSelectedViewsMethod?.let { MethodDescriptor.of(it) },
            adapterContextField = adapterContextField?.let { FieldDescriptor.of(it) },
            launcherClass = launcher?.let { ClassDescriptor(it.name) },
            appsViewMethod = appsViewMethod?.let { MethodDescriptor.of(it) },
            pageDrawerButtonClass = pageDrawerButton?.let { ClassDescriptor(it.name) },
            pageDrawerInflatedMethod = pageDrawerInflatedMethod?.let { MethodDescriptor.of(it) },
            categoryMenuItemsField = categoryMenuItemsField?.let { FieldDescriptor.of(it) },
            categoryMenuDataMethod = categoryMenuDataMethod?.let { MethodDescriptor.of(it) },
            categoryMenuPopupField = categoryMenuPopupField?.let { FieldDescriptor.of(it) },
            widgetCatalogSetMethod = widgetCatalogSetMethod?.let { MethodDescriptor.of(it) },
            widgetCatalogLauncherProviderMethod = widgetCatalogLauncherProviderMethod?.let { MethodDescriptor.of(it) },
            widgetCatalogAllWidgetsMethod = widgetCatalogAllWidgetsMethod?.let { MethodDescriptor.of(it) },
            launcherResumeMethod = launcherResumeMethod?.let { MethodDescriptor.of(it) },
            widgetCatalogRowPackageField = widgetCatalogRowPackageField?.let { FieldDescriptor.of(it) },
            widgetCatalogRowWidgetsField = widgetCatalogRowWidgetsField?.let { FieldDescriptor.of(it) },
            widgetCatalogPackageNameField = widgetCatalogPackageNameField?.let { FieldDescriptor.of(it) },
            widgetCatalogWidgetLabelField = widgetCatalogWidgetLabelField?.let { FieldDescriptor.of(it) },
            widgetCatalogWidgetSpanXField = widgetCatalogWidgetSpanXField?.let { FieldDescriptor.of(it) },
            widgetCatalogWidgetSpanYField = widgetCatalogWidgetSpanYField?.let { FieldDescriptor.of(it) },
            widgetCatalogWidgetInfoField = widgetCatalogWidgetInfoField?.let { FieldDescriptor.of(it) },
            widgetCatalogWidgetCardField = widgetCatalogWidgetCardField?.let { FieldDescriptor.of(it) },
            widgetCatalogProviderField = widgetCatalogProviderField?.let { FieldDescriptor.of(it) },
            categoryBindMethod = categoryBindMethod?.let { MethodDescriptor.of(it) },
            categoryProviderAppsField = categoryProviderAppsField?.let { FieldDescriptor.of(it) },
            categoryProviderAppsForCategoryMethod =
                categoryProviderAppsForCategoryMethod?.let { MethodDescriptor.of(it) },
            activityContextField = activityContextField?.let { FieldDescriptor.of(it) },
            categoryAppsListAdapterField = categoryAppsListAdapterField?.let { FieldDescriptor.of(it) },
            categoryGetLayoutManagerMethod = categoryGetLayoutManagerMethod?.let { MethodDescriptor.of(it) },
            categorySpanLookupField = categorySpanLookupField?.let { FieldDescriptor.of(it) },
            categorySpanCountMethod = categorySpanCountMethod?.let { MethodDescriptor.of(it) },
            widgetCellLayoutId = widgetCellLayoutId,
            widgetCellApplyMethod = widgetCellApplyMethod?.let { MethodDescriptor.of(it) },
            categoryItemOrderField = categoryItemOrderField?.let { FieldDescriptor.of(it) },
            categorySaveOrderMethod = categorySaveOrderMethod?.let { MethodDescriptor.of(it) },
            categoryTouchOnMoveMethod = categoryTouchOnMoveMethod?.let { MethodDescriptor.of(it) },
            categoryFolderInflateMethod = categoryFolderInflateMethod?.let { MethodDescriptor.of(it) },
            categoryFolderBindMethod = categoryFolderBindMethod?.let { MethodDescriptor.of(it) },
            categoryFolderInterceptTouchMethod =
                categoryFolderInterceptTouchMethod?.let { MethodDescriptor.of(it) },
            categoryFolderNameField = categoryFolderNameField?.let { FieldDescriptor.of(it) },
            categoryFolderContentRootField =
                categoryFolderContentRootField?.let { FieldDescriptor.of(it) },
            categoryFolderInfoField = categoryFolderInfoField?.let { FieldDescriptor.of(it) },
            categoryFolderGroupMethod = categoryFolderGroupMethod?.let { MethodDescriptor.of(it) },
            categoryFolderSetNameParamMethod =
                categoryFolderSetNameParamMethod?.let { MethodDescriptor.of(it) },
            categoryFolderSetNamePaddingMethod =
                categoryFolderSetNamePaddingMethod?.let { MethodDescriptor.of(it) },
            categoryFolderAnimateOpenMethod =
                categoryFolderAnimateOpenMethod?.let { MethodDescriptor.of(it) },
            categoryFolderCloseMethod =
                categoryFolderCloseMethod?.let { MethodDescriptor.of(it) },
            categoryFolderHandleCloseMethod =
                categoryFolderHandleCloseMethod?.let { MethodDescriptor.of(it) },
            categoryFolderCloseCompleteMethod =
                categoryFolderCloseCompleteMethod?.let { MethodDescriptor.of(it) },
            categoryFolderIsOpenField =
                categoryFolderIsOpenField?.let { FieldDescriptor.of(it) },
            categoryFolderIsAnimatingClosedField =
                categoryFolderIsAnimatingClosedField?.let { FieldDescriptor.of(it) },
            categoryFolderGetOpenMethod =
                categoryFolderGetOpenMethod?.let { MethodDescriptor.of(it) },
            categoryFolderGetIconMethod =
                categoryFolderGetIconMethod?.let { MethodDescriptor.of(it) },
            categoryFolderUpdateInfoMethod =
                categoryFolderUpdateInfoMethod?.let { MethodDescriptor.of(it) },
            categoryIconBoundEnumMethod =
                categoryIconBoundEnumMethod?.let { MethodDescriptor.of(it) },
            categoryLayoutClass = categoryLayoutClass?.let { ClassDescriptor(it.name) },
            categoryLayoutTypeField =
                categoryLayoutTypeField?.let { FieldDescriptor.of(it) },
            categoryDiffContentsSameMethod =
                categoryDiffContentsSameMethod?.let { MethodDescriptor.of(it) },
            categoryDiffNewListField =
                categoryDiffNewListField?.let { FieldDescriptor.of(it) },
            categoryAdapterRecyclerViewField =
                categoryAdapterRecyclerViewField?.let { FieldDescriptor.of(it) },
            categoryTitleId = categoryTitleId,
            folderInfoContentsField = folderInfoContentsField?.let { FieldDescriptor.of(it) },
            folderInfoTitleField = folderInfoTitleField?.let { FieldDescriptor.of(it) },
            moveCategoryOnClickMethod = moveCategoryOnClickMethod?.let { MethodDescriptor.of(it) },
            shortcutTargetField = shortcutTargetField?.let { FieldDescriptor.of(it) },
            shortcutItemInfoField = shortcutItemInfoField?.let { FieldDescriptor.of(it) },
            alertPopupSingleChoiceMethod =
                alertPopupSingleChoiceMethod?.let { MethodDescriptor.of(it) },
            moveAdapterCtor = moveAdapterCtor?.let { ConstructorDescriptor.of(it) },
            moveListenerOnClickMethod = moveListenerOnClickMethod?.let { MethodDescriptor.of(it) },
            moveListenerIdsField = moveListenerIdsField?.let { FieldDescriptor.of(it) },
            categorySingleChoiceLayoutId = categorySingleChoiceLayoutId,
            categoryMoveHelperMethod = categoryMoveHelperMethod?.let { MethodDescriptor.of(it) },
            categoryMoveResolveContactsMethod =
                categoryMoveResolveContactsMethod?.let { MethodDescriptor.of(it) },
            invalidateCategoryFingerprintMethod =
                invalidateCategoryFingerprintMethod?.let { MethodDescriptor.of(it) },
            getAppsStoreMethod = getAppsStoreMethod?.let { MethodDescriptor.of(it) },
            appsStoreNotifyUpdateMethod = appsStoreNotifyUpdateMethod?.let { MethodDescriptor.of(it) },
            categoryTabId = categoryTabId,
            pageDrawerLayoutId = pageDrawerLayoutId,
            formButtonId = formButtonId,
            removeButtonId = removeButtonId,
            categoryPopupThemeId = categoryPopupThemeId,
            couiPopupWindowClass = couiPopupWindowClass?.let { ClassDescriptor(it.name) },
            couiPopupSetItemListMethod =
                couiPopupSetItemListMethod?.let { MethodDescriptor.of(it) },
            couiPopupSetItemClickMethod =
                couiPopupSetItemClickMethod?.let { MethodDescriptor.of(it) },
            couiPopupShowMethod = couiPopupShowMethod?.let { MethodDescriptor.of(it) },
            couiPopupItemClass = couiPopupItemClass?.let { ClassDescriptor(it.name) },
            couiPopupItemCtor = couiPopupItemCtor?.let { ConstructorDescriptor.of(it) },
            couiPopupItemTitleField = couiTitleField?.let { FieldDescriptor.of(it) },
            couiPopupItemCheckedField = couiCheckedField?.let { FieldDescriptor.of(it) },
            couiPopupItemEnabledField = couiEnabledField?.let { FieldDescriptor.of(it) },
            couiPopupItemTypeField = couiPopupItemTypeField?.let { FieldDescriptor.of(it) },
            couiPopupItemIconDrawableField =
                couiPopupItemIconDrawableField?.let { FieldDescriptor.of(it) },
            couiPopupContainerFields =
                couiPopupContainerFields.map { FieldDescriptor.of(it) },
            couiRoundLayoutBlurBuilderField =
                couiRoundLayoutBlurBuilderField?.let { FieldDescriptor.of(it) },
            couiBlurBuilderEnableMethod =
                couiBlurBuilderEnableMethod?.let { MethodDescriptor.of(it) },
            couiAnimLevelClass = couiAnimLevelClass?.let { ClassDescriptor(it.name) },
            couiRoundLayoutClass = roundLayoutClass?.let { ClassDescriptor(it.name) },
            gridSetAppsPerRowMethod = gridSetAppsPerRowMethod?.let { MethodDescriptor.of(it) },
            gridLayoutSetSpanCountMethod =
                gridLayoutSetSpanCountMethod?.let { MethodDescriptor.of(it) },
            gridAdapterAppsField = gridAdapterAppsField?.let { FieldDescriptor.of(it) },
            categoryIconBindMethod = categoryIconBindMethod?.let { MethodDescriptor.of(it) },
            categoryIconGetColumnMethod =
                categoryIconGetColumnMethod?.let { MethodDescriptor.of(it) },
            categoryIconGetMaxChildMethod =
                categoryIconGetMaxChildMethod?.let { MethodDescriptor.of(it) },
            categoryIconOnMeasureMethod =
                categoryIconOnMeasureMethod?.let { MethodDescriptor.of(it) },
            categoryIconOnLayoutMethod =
                categoryIconOnLayoutMethod?.let { MethodDescriptor.of(it) },
            categoryIconDisplayField = categoryIconDisplayField?.let { FieldDescriptor.of(it) },
            categoryIconWidthField = categoryIconWidthField?.let { FieldDescriptor.of(it) },
            categoryIconNeedsBlurField = categoryIconNeedsBlurField?.let { FieldDescriptor.of(it) },
            categoryIconOldItemField = categoryIconOldItemField?.let { FieldDescriptor.of(it) },
            categoryIconTabletLayoutField =
                categoryIconTabletLayoutField?.let { FieldDescriptor.of(it) },
            categoryDimenFolderPaddingMethod =
                categoryDimenFolderPaddingMethod?.let { MethodDescriptor.of(it) },
            drawerPoolObtainPreviewChildMethod =
                drawerPoolObtainPreviewChildMethod?.let { MethodDescriptor.of(it) },
            categoryStackedTextViewClass =
                categoryStackedTextViewClass?.let { ClassDescriptor(it.name) },
            gridSpanSizerGetSpanSizeMethod =
                gridSpanSizerGetSpanSizeMethod?.let { MethodDescriptor.of(it) },
            gridSpanSizerAdapterField =
                gridSpanSizerAdapterField?.let { FieldDescriptor.of(it) },
            categoryTouchGetMovementFlagsMethod =
                categoryTouchGetMovementFlagsMethod?.let { MethodDescriptor.of(it) },
            appsGridLayoutManagerClass =
                appsGridLayoutManagerClass?.let { ClassDescriptor(it.name) },
            appsGridIsCategoryField =
                appsGridIsCategoryField?.let { FieldDescriptor.of(it) },
            appsGridInDragStateField =
                appsGridInDragStateField?.let { FieldDescriptor.of(it) },
            appsGridAdapterField =
                appsGridAdapterField?.let { FieldDescriptor.of(it) },
            gridOnLayoutChildrenMethod =
                gridOnLayoutChildrenMethod?.let { MethodDescriptor.of(it) },
            gridScrollVerticallyByMethod =
                gridScrollVerticallyByMethod?.let { MethodDescriptor.of(it) },
            gridSupportsPredictiveAnimMethod =
                gridSupportsPredictiveAnimMethod?.let { MethodDescriptor.of(it) },
            linearComputeVerticalOffsetMethod =
                linearComputeVerticalOffsetMethod?.let { MethodDescriptor.of(it) },
            linearComputeVerticalExtentMethod =
                linearComputeVerticalExtentMethod?.let { MethodDescriptor.of(it) },
            linearComputeVerticalRangeMethod =
                linearComputeVerticalRangeMethod?.let { MethodDescriptor.of(it) },
            linearScrollToPositionMethod =
                linearScrollToPositionMethod?.let { MethodDescriptor.of(it) },
            linearScrollToPositionWithOffsetMethod =
                linearScrollToPositionWithOffsetMethod?.let { MethodDescriptor.of(it) },
            recyclerGetViewForPositionMethod =
                recyclerGetViewForPositionMethod?.let { MethodDescriptor.of(it) },
            stateGetItemCountMethod =
                stateGetItemCountMethod?.let { MethodDescriptor.of(it) },
            layoutMgrDetachAndScrapMethod =
                layoutMgrDetachAndScrapMethod?.let { MethodDescriptor.of(it) },
            layoutMgrRemoveAndRecycleMethod =
                layoutMgrRemoveAndRecycleMethod?.let { MethodDescriptor.of(it) },
            layoutMgrAddViewMethod =
                layoutMgrAddViewMethod?.let { MethodDescriptor.of(it) },
            layoutMgrLayoutDecoratedMethod =
                layoutMgrLayoutDecoratedMethod?.let { MethodDescriptor.of(it) },
            layoutMgrOffsetChildrenVerticalMethod =
                layoutMgrOffsetChildrenVerticalMethod?.let { MethodDescriptor.of(it) },
            layoutMgrGetPositionMethod =
                layoutMgrGetPositionMethod?.let { MethodDescriptor.of(it) },
            layoutMgrGetChildCountMethod =
                layoutMgrGetChildCountMethod?.let { MethodDescriptor.of(it) },
            layoutMgrGetChildAtMethod =
                layoutMgrGetChildAtMethod?.let { MethodDescriptor.of(it) },
            layoutMgrGetWidthMethod =
                layoutMgrGetWidthMethod?.let { MethodDescriptor.of(it) },
            layoutMgrGetHeightMethod =
                layoutMgrGetHeightMethod?.let { MethodDescriptor.of(it) },
            layoutMgrGetPaddingLeftMethod =
                layoutMgrGetPaddingLeftMethod?.let { MethodDescriptor.of(it) },
            layoutMgrGetPaddingTopMethod =
                layoutMgrGetPaddingTopMethod?.let { MethodDescriptor.of(it) },
            layoutMgrGetPaddingRightMethod =
                layoutMgrGetPaddingRightMethod?.let { MethodDescriptor.of(it) },
            layoutMgrGetPaddingBottomMethod =
                layoutMgrGetPaddingBottomMethod?.let { MethodDescriptor.of(it) },
            itemTouchHelperClass =
                itemTouchHelperClass?.let { ClassDescriptor(it.name) },
            itemTouchRecyclerViewField =
                itemTouchRecyclerViewField?.let { FieldDescriptor.of(it) },
            itemTouchGestureOnLongPressMethod =
                itemTouchGestureOnLongPressMethod?.let { MethodDescriptor.of(it) },
            itemTouchGestureOuterField =
                itemTouchGestureOuterField?.let { FieldDescriptor.of(it) },
            itemTouchListenerInterceptMethod =
                itemTouchListenerInterceptMethod?.let { MethodDescriptor.of(it) },
            itemTouchListenerTouchMethod =
                itemTouchListenerTouchMethod?.let { MethodDescriptor.of(it) },
            launcherPauseMethod =
                launcherPauseMethod?.let { MethodDescriptor.of(it) },
            launcherStopMethod =
                launcherStopMethod?.let { MethodDescriptor.of(it) },
            launcherBackPressedMethod =
                launcherBackPressedMethod?.let { MethodDescriptor.of(it) },
            launcherGetDragLayerMethod =
                launcherGetDragLayerMethod?.let { MethodDescriptor.of(it) },
            allAppsShowFolderBlurMethod =
                allAppsShowFolderBlurMethod?.let { MethodDescriptor.of(it) },
            allAppsHideFolderBlurMethod =
                allAppsHideFolderBlurMethod?.let { MethodDescriptor.of(it) },
            customWidgetHostViewClass =
                customWidgetHostViewClass?.let { ClassDescriptor(it.name) },
            customWidgetOnMeasureMethod =
                customWidgetOnMeasureMethod?.let { MethodDescriptor.of(it) },
            customWidgetOnLayoutMethod =
                customWidgetOnLayoutMethod?.let { MethodDescriptor.of(it) },
            customWidgetCornerRectField =
                customWidgetCornerRectField?.let { FieldDescriptor.of(it) },
            customWidgetChildScaleXField =
                customWidgetChildScaleXField?.let { FieldDescriptor.of(it) },
            customWidgetChildScaleYField =
                customWidgetChildScaleYField?.let { FieldDescriptor.of(it) },
        )
    }

    private data class CouiPopupStructural(
        val setItemClickMethod: java.lang.reflect.Method? = null,
        val itemTypeField: java.lang.reflect.Field? = null,
        val itemIconField: java.lang.reflect.Field? = null,
    )

    private fun resolveCouiPopupStructural(
        module: XposedModule,
        app: Application,
        classLoader: ClassLoader,
        popupClass: Class<*>?,
        popupItemClass: Class<*>?,
    ): CouiPopupStructural {
        if (popupClass == null || popupItemClass == null) return CouiPopupStructural()
        val apkPath = app.applicationInfo?.sourceDir
        val cache = AntiTearingCache(
            context = app,
            prefsName = COUI_CACHE_PREFS,
            ruleVersion = COUI_RULE_VERSION,
            tag = TAG,
        )
        val fingerprint = fingerprintOf(apkPath)

        cache.read(fingerprint)?.let { payload ->
            val setClick = (payload.symbols[CK_COUI_SET_CLICK] as? MethodSymbol)?.descriptor
                ?.restore(classLoader)
            val typeField = (payload.symbols[CK_COUI_ITEM_TYPE] as? FieldSymbol)?.descriptor
                ?.restore(classLoader)
            val iconField = (payload.symbols[CK_COUI_ITEM_ICON] as? FieldSymbol)?.descriptor
                ?.restore(classLoader)
            if (setClick != null && typeField != null && iconField != null) {
                module.log(
                    Log.INFO, TAG,
                    "COUI popup symbol cache hit: click=${setClick.name}, type=${typeField.name}, icon=${iconField.name}",
                )
                return CouiPopupStructural(setClick, typeField, iconField)
            }
            module.log(Log.WARN, TAG, "COUI popup symbol cache restore incomplete; rescanning")
        }

        if (apkPath.isNullOrBlank()) {
            module.log(Log.WARN, TAG, "Host APK path is empty; COUI popup structural symbols unavailable")
            return CouiPopupStructural()
        }

        val scanned = DexKitRunner.withBridge(module, apkPath) { bridge ->
            val setClickMethod = bridge.findMethod {
                matcher {
                    paramTypes(android.widget.AdapterView.OnItemClickListener::class.java.name)
                    returnType("void")
                    addCaller {
                        declaredClass(BASE_POPUP_CONTAINER_CLASS)
                        name("reorderAndShow")
                    }
                }
            }.mapNotNull { data ->
                popupClass.methodOrNull(
                    data.name,
                    android.widget.AdapterView.OnItemClickListener::class.java,
                )
            }.distinctBy { it.name }.singleOrNull()

            val adapterClassNames = popupClass.declaredFields
                .filter { !Modifier.isStatic(it.modifiers) && !it.type.isPrimitive }
                .map { it.type.name }
                .distinct()
            val horizontalPred = adapterClassNames.flatMap { clsName ->
                bridge.findMethod {
                    matcher {
                        declaredClass(clsName)
                        modifiers = Modifier.STATIC
                        paramTypes(popupItemClass.name)
                        returnType("boolean")
                    }
                }
            }.singleOrNull()
            val typeField = horizontalPred?.let { pred ->
                bridge.findField {
                    matcher {
                        declaredClass(popupItemClass.name)
                        type("int")
                        addReadMethod(
                            org.luckypray.dexkit.query.matchers.MethodMatcher().apply {
                                declaredClass(pred.declaredClassName)
                                name(pred.name)
                            }
                        )
                    }
                }.singleOrNull()?.let { fData ->
                    runCatching {
                        fData.getFieldInstance(classLoader).apply { isAccessible = true }
                    }.getOrNull()
                }
            }

            val iconField = bridge.findField {
                matcher {
                    declaredClass(popupItemClass.name)
                    type(android.graphics.drawable.Drawable::class.java.name)
                    addWriteMethod(
                        org.luckypray.dexkit.query.matchers.MethodMatcher().apply {
                            declaredClass(BASE_POPUP_CONTAINER_CLASS)
                            name("applyShortcutInfoCompat")
                        }
                    )
                }
            }.singleOrNull()?.let { fData ->
                runCatching {
                    fData.getFieldInstance(classLoader).apply { isAccessible = true }
                }.getOrNull()
            }

            CouiPopupStructural(setClickMethod, typeField, iconField)
        } ?: CouiPopupStructural()

        val cacheMap = buildMap<String, SymbolDescriptor> {
            scanned.setItemClickMethod?.let { put(CK_COUI_SET_CLICK, MethodSymbol(MethodDescriptor.of(it))) }
            scanned.itemTypeField?.let { put(CK_COUI_ITEM_TYPE, FieldSymbol(FieldDescriptor.of(it))) }
            scanned.itemIconField?.let { put(CK_COUI_ITEM_ICON, FieldSymbol(FieldDescriptor.of(it))) }
        }
        if (cacheMap.size == 3) {
            cache.write(AntiTearingCache.CachePayload(fingerprint, COUI_RULE_VERSION, cacheMap))
        }
        module.log(
            Log.INFO, TAG,
            "COUI popup structural scan: click=${scanned.setItemClickMethod?.name}, " +
                "type=${scanned.itemTypeField?.name}, icon=${scanned.itemIconField?.name}",
        )
        return scanned
    }

    // ── Structure resolution helpers ─────────────────────────────────────────────────────

    /**
     * Resolves the hotseat background symbols by unobfuscated class/member names.
     *
     * Blur-related members are resolved even when the blur sub-switch is off: their absence then
     * only disables the blur variant and the plain background still installs.
     */
    private fun resolveDockerBg(
        classLoader: ClassLoader,
        states: MutableMap<String, HookPointState>
    ): DockerBgSymbols {
        fun <T : Any> mark(key: String, value: T?): T? {
            states[key] = if (value != null) HookPointState.FOUND else HookPointState.MISSING
            return value
        }
        fun clazz(key: String, name: String): Class<*>? = mark(key, classOrNull(classLoader, name))
        fun method(
            key: String,
            owner: Class<*>?,
            name: String,
            vararg params: Class<*>
        ): java.lang.reflect.Method? = mark(key, owner.methodOrNull(name, *params))
        fun field(key: String, owner: Class<*>?, name: String): java.lang.reflect.Field? {
            var clazz = owner
            while (clazz != null && clazz != Any::class.java) {
                val found = runCatching {
                    clazz.getDeclaredField(name).apply { isAccessible = true }
                }.getOrNull()
                if (found != null) {
                    states[key] = HookPointState.FOUND
                    return found
                }
                clazz = clazz.superclass
            }
            states[key] = if (owner == null) HookPointState.MISSING else HookPointState.ERROR
            return null
        }

        val hotseat = clazz(KEY_DOCKER_BG_HOTSEAT, HOTSEAT_CLASS)
        val factory = classOrNull(classLoader, BLUR_FACTORY_CLASS)
        val companion = classOrNull(classLoader, BLUR_PROPERTIES_COMPANION)
        val blurProps = classOrNull(classLoader, BLUR_PROPERTIES_CLASS)
        val renderManager = classOrNull(classLoader, RENDER_EFFECT_MANAGER_CLASS)
        val utils = classOrNull(classLoader, EXPAND_UTILS_CLASS)

        return DockerBgSymbols(
            hotseatClass = hotseat?.let { ClassDescriptor(it.name) },
            onMeasure = method(
                KEY_DOCKER_BG_ON_MEASURE, hotseat, "onMeasure",
                Integer.TYPE, Integer.TYPE
            )?.let { MethodDescriptor.of(it) },
            setDockerBackground = method(
                KEY_DOCKER_BG_SET_BACKGROUND, hotseat, "setDockerBackground"
            )?.let { MethodDescriptor.of(it) },
            bgDrawableField = field(
                KEY_DOCKER_BG_DRAWABLE_FIELD, hotseat, "mDockerBackgroundDrawable"
            )?.let { FieldDescriptor.of(it) },
            blurPropField = field(KEY_DOCKER_BG_BLUR_PROP_FIELD, hotseat, "mBlurProp")
                ?.let { FieldDescriptor.of(it) },
            shortcutsField = field(
                KEY_DOCKER_BG_SHORTCUTS_FIELD, hotseat, "mShortcutsAndWidgets"
            )?.let { FieldDescriptor.of(it) },
            updateBlurParams = method(
                KEY_DOCKER_BG_UPDATE_BLUR, hotseat, "updateBlurParams", java.lang.Float.TYPE
            )?.let { MethodDescriptor.of(it) },
            updateBounds = method(
                KEY_DOCKER_BG_UPDATE_BOUNDS, hotseat, "updateDockerBackgroundBounds"
            )?.let { MethodDescriptor.of(it) },
            prepareBlurBase = method(
                KEY_DOCKER_BG_PREPARE_BLUR,
                factory,
                "prepareBlurBase",
                View::class.java,
                Context::class.java,
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
                Integer.TYPE,
                java.lang.Boolean.TYPE
            )?.let { MethodDescriptor.of(it) },
            isSupportNewBlur = method(
                KEY_DOCKER_BG_SUPPORT_BLUR, companion, "isSupportNewBlur", Context::class.java
            )?.let { MethodDescriptor.of(it) },
            setBlurParamsProps = method(
                KEY_DOCKER_BG_SET_BLUR_PARAMS_PROPS, blurProps, "setBlurParams",
                Integer.TYPE, Integer.TYPE, Integer.TYPE
            )?.let { MethodDescriptor.of(it) },
            setBlurParamsRender = method(
                KEY_DOCKER_BG_SET_BLUR_PARAMS_RENDER, renderManager, "setBlurParams",
                Integer.TYPE, Integer.TYPE, Integer.TYPE
            )?.let { MethodDescriptor.of(it) },
            normalizer = method(
                KEY_DOCKER_BG_NORMALIZER,
                utils,
                "getHotseatNormalBgDrawable",
                Context::class.java,
                java.lang.Float.TYPE
            )?.let { MethodDescriptor.of(it) },
            radiusFactorField = field(
                KEY_DOCKER_BG_RADIUS_FACTOR,
                hotseat,
                "BACKGROUND_SMOOTH_CORNER_RADIUS_FACTOR"
            )?.let { FieldDescriptor.of(it) }
        )
    }

    /**
     * `PreferenceGroup#addPreference(Preference)`.
     *
     * The type test assigns in both directions; a one-way `isAssignableFrom` also selects
     * `setDefaultValue(Object)` and `onSetInitialValue(Object)`.
     */
    private fun resolveGroupAdd(
        groupClass: Class<*>?,
        preferenceClass: Class<*>?
    ): java.lang.reflect.Method? {
        if (groupClass == null || preferenceClass == null) return null
        return groupClass.methods.filter {
            it.parameterCount == 1 &&
                it.returnType == Void.TYPE &&
                it.parameterTypes[0].isAssignableFrom(preferenceClass) &&
                preferenceClass.isAssignableFrom(it.parameterTypes[0])
        }.singleOrNull()?.apply { isAccessible = true }
    }

    /** `PreferenceGroup#findPreference(CharSequence) : Preference` */
    private fun resolveGroupFind(
        groupClass: Class<*>?,
        preferenceClass: Class<*>?
    ): java.lang.reflect.Method? {
        if (groupClass == null || preferenceClass == null) return null
        return groupClass.methods.filter {
            it.parameterCount == 1 &&
                it.parameterTypes[0].isAssignableFrom(CharSequence::class.java) &&
                preferenceClass.isAssignableFrom(it.returnType)
        }.singleOrNull()?.apply { isAccessible = true }
    }

    private fun singleFieldOfType(clazz: Class<*>?, type: Class<*>): java.lang.reflect.Field? {
        if (clazz == null) return null
        return clazz.declaredFields.filter { it.type == type }
            .singleOrNull()?.apply { isAccessible = true }
    }

    private fun findFieldHierarchy(
        clazz: Class<*>?,
        name: String,
        type: Class<*>?
    ): java.lang.reflect.Field? {
        var current = clazz
        while (current != null && current != Any::class.java) {
            val found = current.declaredFields.singleOrNull {
                it.name == name && (type == null || it.type == type)
            }
            if (found != null) return found.apply { isAccessible = true }
            current = current.superclass
        }
        return null
    }

    private fun classOrNull(classLoader: ClassLoader, name: String): Class<*>? =
        runCatching { classLoader.loadClass(name) }.getOrNull()


    private fun Class<*>?.methodOrNull(name: String): java.lang.reflect.Method? {
        if (this == null) return null
        return runCatching { getDeclaredMethod(name).apply { isAccessible = true } }.getOrNull()
    }

    private fun Class<*>?.methodOrNull(name: String, vararg params: Class<*>): java.lang.reflect.Method? {
        if (this == null) return null
        return runCatching { getDeclaredMethod(name, *params).apply { isAccessible = true } }.getOrNull()
    }

    /** A non-null value means the hook point is resolved; applies to restored Class / Method / Field handles */
    private fun Any?.state(): HookPointState =
        if (this != null) HookPointState.FOUND else HookPointState.MISSING

    /** Host fingerprint: APK path + modification time + size, covering an in-place reinstall */
    private fun fingerprintOf(apkPath: String?): String {
        val file = apkPath?.let { runCatching { java.io.File(it) }.getOrNull() }
        return AntiTearingCache.fingerprintOf(
            apkPath = apkPath,
            lastModified = file?.lastModified() ?: 0L,
            length = file?.length() ?: 0L
        )
    }

    private fun logStates(module: XposedModule, states: Map<String, HookPointState>) {
        val summary = ALL_LAUNCHER_HOOK_KEYS.joinToString(", ") { key ->
            "$key=${states[key] ?: HookPointState.MISSING}"
        }
        module.log(Log.INFO, TAG, "Launcher symbol resolution finished (ruleVersion=$RULE_VERSION): $summary")
    }

    /** Diagnostic one-line descriptor summary */
    fun describe(symbols: LauncherSymbols): String = buildString {
        append("panel=")
        append(symbols.clearAllPanel?.className?.substringAfterLast('.') ?: "null")
        append(", refresh=")
        append(symbols.refreshMemory?.methodName ?: "null")
        append(", tv=")
        append(symbols.memoryTextView?.fieldName ?: "null")
        append(", gates=")
        append(symbols.memoryGates.size)
        append(", allow=")
        append(symbols.memoryAllowField?.fieldName ?: "null")
        append(", styleReader=")
        append(symbols.recentStyleReader?.methodName ?: "null")
        append(", colorBucket=")
        append(symbols.colorFilter?.bucketMethod?.methodName ?: "disabled")
        append(", category=")
        append(if (symbols.categoryMode != null) "enabled" else "disabled")
        append(", states=")
        append(symbols.statusMap.count { it.value == HookPointState.FOUND })
        append("/")
        append(symbols.statusMap.size)
    }
}
