package io.github.ra1nify.realos.xposed.hooks.launcher

import android.animation.ValueAnimator
import android.app.Application
import android.content.Context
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
    const val RULE_VERSION = 6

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
        dockerBgEnabled: Boolean
    ): LauncherSymbols {
        val states = mutableMapOf<String, HookPointState>()
        val apkPath = app.applicationInfo?.sourceDir

        if (!memoryEnabled) MEMORY_HOOK_KEYS.forEach { states[it] = HookPointState.DISABLED }
        if (!recentsExtraEnabled) RECENTS_HOOK_KEYS.forEach { states[it] = HookPointState.DISABLED }
        if (!colorFilterEnabled) COLOR_FILTER_HOOK_KEYS.forEach { states[it] = HookPointState.DISABLED }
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
        append(", states=")
        append(symbols.statusMap.count { it.value == HookPointState.FOUND })
        append("/")
        append(symbols.statusMap.size)
    }
}
