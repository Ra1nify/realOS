package io.github.ra1nify.realos.xposed.hooks.launcher

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.os.UserHandle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.BuildConfig
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.launcher.LauncherCategoryConfig
import io.github.ra1nify.realos.launcher.LauncherCategoryContract
import io.github.ra1nify.realos.launcher.LauncherCategoryKeys
import io.github.ra1nify.realos.launcher.LauncherCategoryPageActivity
import io.github.ra1nify.realos.launcher.LauncherConfig
import io.github.ra1nify.realos.util.ModuleResources
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Applies combination-mode naming, recent-install visibility and custom group membership. */
object LauncherCategoryModeHook {

    private const val TAG = "RealOS-LauncherCategory"
    private const val DEFAULT_CATEGORY_ORDER = 200
    private const val WIDGET_ROW_PREFIX =
        io.github.ra1nify.realos.launcher.LauncherCategoryContract.WIDGET_ROW_PREFIX
    private const val WIDGET_CELL_TAG = "realos_widget_cell"

    private data class CategoryAliases(
        val other: String,
        val protectedAliases: Set<String>,
    )

    @Volatile
    private var installed = false

    @Volatile
    private var recentInstallEnabled = LauncherConfig.DEFAULT_CATEGORY_RECENT_INSTALL_ENABLED

    @Volatile
    private var groupNames: Map<String, String> = emptyMap()

    @Volatile
    private var groupOrders: Map<String, Int> = emptyMap()

    @Volatile
    private var memberGroups: Map<String, String> = emptyMap()

    @Volatile
    private var widgetCount = 0

    @Volatile
    private var widgetKeys: Set<String> = emptySet()

    @Volatile
    private var widgetSpans: Map<String, String> = emptyMap()

    @Volatile
    private var hiddenGroups: Set<String> = emptySet()

    @Volatile
    private var groupTitleOverrides: Map<String, String> = emptyMap()

    @Volatile
    private var groupSpans: Map<String, Pair<Int, Int>> = emptyMap()

    @Volatile
    private var layoutOrder: List<String> = emptyList()

    @Volatile
    private var layoutPositions: Map<String, LauncherCategory2DLayoutEngine.GridPos> = emptyMap()

    private val scaleToFitMethodCache =
        java.util.concurrent.ConcurrentHashMap<Class<*>, java.util.Optional<java.lang.reflect.Method>>()

    private val clearMethodCache =
        java.util.concurrent.ConcurrentHashMap<Class<*>, java.util.Optional<java.lang.reflect.Method>>()

    private val notifyDataSetChangedCache =
        java.util.concurrent.ConcurrentHashMap<Class<*>, java.util.Optional<java.lang.reflect.Method>>()

    private val appWidgetHostFieldCache =
        java.util.concurrent.ConcurrentHashMap<Class<*>, java.util.Optional<java.lang.reflect.Field>>()

    /** Live AppWidgetHostView instances owned by combination mode; scoped so desktop widgets stay untouched. */
    private val managedWidgetHostViews = Collections.synchronizedSet(
        Collections.newSetFromMap(java.util.WeakHashMap<View, Boolean>())
    )

    @Volatile
    private var activeHandles: CategoryModeHandles? = null

    @Volatile
    private var activeModule: XposedModule? = null

    @Volatile
    private var secondaryExecutor: java.util.concurrent.ExecutorService? = null

    @Volatile
    private var categoryRefillObserved = false

    private val prewarmScheduled = AtomicBoolean(false)

    private val prewarmAttemptedKeys = Collections.synchronizedSet(HashSet<String>())

    @Volatile
    private var unifiedCategoryDragActive = false

    @Volatile
    private var lastCategoryRecyclerRef: java.lang.ref.WeakReference<ViewGroup>? = null

    @Volatile
    private var titleEpoch: Long = 0L

    private val boundCategoryEpochs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Resolved span-size context per sizer instance; the sizer runs per item per layout pass. */
    private class SpanContext(val adapter: Any, val appsList: Any, val layoutManager: Any)

    private val spanContextBySizer = Collections.synchronizedMap(WeakHashMap<Any, SpanContext>())
    private val nonCategorySizers = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Any, Boolean>()))
    private val columnsInitializedProviders = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Any, Boolean>()))
    private val registeredCategoryAdapterByRv = Collections.synchronizedMap(WeakHashMap<ViewGroup, Any>())

    private val bypassTitleOverride = ThreadLocal<Boolean>()

    @Volatile
    private var lastConfigSnapshot: io.github.ra1nify.realos.launcher.LauncherCategoryConfig? = null

    @Volatile
    private var otherCategoryAlias: String? = null

    @Volatile
    private var protectedCategoryAliases: Set<String> = emptySet()

    @Volatile
    private var pendingConfigOverride: io.github.ra1nify.realos.launcher.LauncherCategoryConfig? = null

    @Volatile
    private var pendingOverrideUntilMs: Long = 0L

    /**
     * Host widget object per widget row type id. The row app list stays AppInfo-only because the
     * host casts every entry of it to AppInfo.
     */
    private val widgetRowObjects = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /** Experimental desktop-style live widgets bound in combination rows. */
    private val liveWidgetBindings = java.util.concurrent.ConcurrentHashMap<String, LiveWidgetBinding>()

    /** Persisted `typeId -> appWidgetId` map synced to host preferences. */
    private val persistedWidgetIds = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** Widgets whose `bindAppWidgetIdIfAllowed` was denied; clicking fallback can trigger bind flow. */
    private val bindBlockedProviders = java.util.concurrent.ConcurrentHashMap<String, ComponentName>()

    @Volatile
    private var appContext: Application? = null

    @Volatile
    private var hostVersionCode: Long = 0L

    @Volatile
    private var lastKnownHost: Any? = null

    /** Apps list whose rows currently contain our widget rows; used by the span hook. */
    @Volatile
    private var widgetAppsListRef: java.lang.ref.WeakReference<Any>? = null

    /** Saved original paddings of recycled category itemViews modified for widget rows. */
    private val savedItemPaddings = Collections.synchronizedMap(java.util.WeakHashMap<ViewGroup, IntArray>())

    /** Intercepts short tap (expand secondary page) and long press (pure drag move) without disturbing RecyclerView vertical scroll. */
    private class WidgetDragWrapper(
        context: android.content.Context,
        private val onTap: (WidgetDragWrapper) -> Unit,
        private val onLongPress: (WidgetDragWrapper, Float, Float) -> Boolean,
    ) : android.widget.FrameLayout(context) {

        private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        private val longPressTimeoutMs =
            (android.view.ViewConfiguration.getLongPressTimeout() * 0.85f).toLong().coerceAtLeast(300L)
        private var downX = 0f
        private var downY = 0f
        private var lastRawX = 0f
        private var lastRawY = 0f
        private var pendingLongPress: Runnable? = null
        private var dragIntercepted = false
        private var tapCandidate = false

        private fun cancelPending() {
            pendingLongPress?.let(::removeCallbacks)
            pendingLongPress = null
        }

        private fun scheduleLongPress(ev: android.view.MotionEvent) {
            downX = ev.x
            downY = ev.y
            lastRawX = ev.rawX
            lastRawY = ev.rawY
            dragIntercepted = false
            tapCandidate = true
            cancelPending()
            val trigger = Runnable {
                pendingLongPress = null
                if (!isAttachedToWindow) return@Runnable
                tapCandidate = false
                if (onLongPress(this, lastRawX, lastRawY)) {
                    dragIntercepted = true
                    if (!unifiedCategoryDragActive) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
            }
            pendingLongPress = trigger
            postDelayed(trigger, longPressTimeoutMs)
        }

        private fun checkMoveCancel(ev: android.view.MotionEvent) {
            lastRawX = ev.rawX
            lastRawY = ev.rawY
            val dx = ev.x - downX
            val dy = ev.y - downY
            if (dx * dx + dy * dy > touchSlop * touchSlop) {
                tapCandidate = false
                cancelPending()
            }
        }

        override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean = true

        override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    scheduleLongPress(ev)
                    return true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (dragIntercepted) {
                        if (!unifiedCategoryDragActive) {
                            LauncherCategoryDragController.onTouch(ev.rawX, ev.rawY, ev.actionMasked)
                        }
                        return true
                    }
                    checkMoveCancel(ev)
                    return true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    cancelPending()
                    val intercepted = dragIntercepted
                    val shouldTap = tapCandidate && !intercepted
                    dragIntercepted = false
                    tapCandidate = false
                    if (intercepted) {
                        if (!unifiedCategoryDragActive) {
                            LauncherCategoryDragController.onTouch(ev.rawX, ev.rawY, ev.actionMasked)
                        }
                    } else if (shouldTap) {
                        onTap(this)
                    }
                    return true
                }
                android.view.MotionEvent.ACTION_CANCEL -> {
                    cancelPending()
                    val intercepted = dragIntercepted
                    dragIntercepted = false
                    tapCandidate = false
                    if (intercepted && !unifiedCategoryDragActive) {
                        LauncherCategoryDragController.onTouch(ev.rawX, ev.rawY, ev.actionMasked)
                    }
                    return true
                }
            }
            return super.onTouchEvent(ev)
        }

        override fun onDetachedFromWindow() {
            cancelPending()
            tapCandidate = false
            // Never cancel an active drag synchronously from onDetachedFromWindow: RecyclerView
            // detaches recycled rows during DecorView.onLayout, and removing overlayRoot there
            // crashes FrameLayout.layoutChildren. Active drags are driven by OnItemTouchListener.
            dragIntercepted = false
            super.onDetachedFromWindow()
        }
    }

    /** Marker for a widget that the official catalog does not expose; rendered from a static preview. */
    private class StaticWidgetPreview(val info: android.appwidget.AppWidgetProviderInfo)

    private class StaticCardPreview(val packageName: String, val label: String)

    private data class LiveWidgetBinding(
        val typeId: String,
        val appWidgetId: Int,
        val host: Any,
        val hostView: android.appwidget.AppWidgetHostView,
        val provider: android.content.ComponentName,
        @Volatile var effectiveSpanX: Int,
        @Volatile var spanY: Int,
        @Volatile var widthPx: Int,
        @Volatile var heightPx: Int,
    )

    private val runtimeFailureLogged = AtomicBoolean(false)

    fun install(module: XposedModule, handles: LauncherHandles, app: Application) {
        if (installed) {
            module.log(Log.INFO, TAG, "already installed, skip")
            return
        }
        val category = handles.categoryMode ?: run {
            module.log(Log.WARN, TAG, "fail closed: combination-mode symbols were not resolved")
            return
        }

        installed = true
        runtimeFailureLogged.set(false)
        categoryRefillObserved = false
        prewarmScheduled.set(false)
        prewarmAttemptedKeys.clear()
        appContext = app
        activeModule = module
        hostVersionCode = runCatching {
            app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode
        }.getOrDefault(0L)
        activeHandles = category
        loadPersistedWidgetIds(app)
        loadSnapshot()
        installRenameHook(module, category, app)
        installRecentInstallHook(module, category)
        val metadataReady = installMetadataHooks(module, category)
        if (metadataReady) {
            val aliases = resolveCategoryAliases(category)
            otherCategoryAlias = aliases?.other
            protectedCategoryAliases = aliases?.protectedAliases.orEmpty()
            if (aliases != null) {
                installMembershipHook(module, category, aliases)
            } else {
                module.log(Log.WARN, TAG, "fail closed: category alias symbols unavailable")
            }
            // Stage 1: install core data, 2D layout, and widget rendering hooks first.
            installCategoryRefreshHook(module, category, aliases)
            installWidgetRowBindHook(module, category)
            installCustomWidgetLayoutHooks(module, category)
            installCategoryGridSpanHook(module, category)
            LauncherCategoryCardLayoutHelper.install(module, category)
            LauncherCategory2DGridController.install(module, category)
            installCategoryTitleSyncHooks(module, category)
            installResumeRefreshHook(module, category)
            installLifecycleHooks(module, category)
            LauncherWidgetCatalogHook.install(module, category, app)

            schedulePostInstallRefreshIfNeeded(category)
            scheduleWidgetPrewarm(app)

            // Stage 2: install edit menus, add-group/widget entry, and drag hooks asynchronously.
            scheduleSecondaryHooks(module, category)
        } else {
            module.log(Log.WARN, TAG, "fail closed: category metadata hooks unavailable")
        }

        module.log(
            Log.INFO, TAG,
            "Combination mode core installed: recentInstall=$recentInstallEnabled, " +
                "groups=${groupNames.size}, members=${memberGroups.size}, widgets=$widgetCount"
        )
    }

    private fun scheduleSecondaryHooks(module: XposedModule, category: CategoryModeHandles) {
        val executor = secondaryExecutor?.takeIf { !it.isShutdown }
            ?: java.util.concurrent.Executors.newSingleThreadExecutor { r ->
                Thread(r, "realOS-launcher-category-stage2").apply { isDaemon = true }
            }.also { secondaryExecutor = it }
        executor.execute {
            if (!installed) return@execute
            runCatching {
                LauncherCategoryPageHook.install(module, category)
                LauncherCategoryMenuHook.install(module, category)
                LauncherCategoryEditHook.install(module, category)
                installStockDragHooks(module, category)
                installUnifiedTouchDragHooks(module, category)
                module.log(Log.INFO, TAG, "Combination mode secondary hooks installed")
            }.onFailure {
                module.log(Log.WARN, TAG, "Combination mode secondary hook install failed", it)
            }
        }
    }

    private fun schedulePostInstallRefreshIfNeeded(handles: CategoryModeHandles) {
        val app = appContext ?: return
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (!installed || categoryRefillObserved) return@post
            val launcher = getLauncher(app) as? android.app.Activity ?: return@post
            if (launcher.isFinishing || launcher.isDestroyed) return@post
            val appsView = runCatching { handles.appsViewMethod?.invoke(launcher) }.getOrNull() ?: return@post
            val appsList = runCatching {
                handles.categoryProviderAppsForCategoryMethod?.invoke(appsView)
            }.getOrNull() ?: return@post
            val items = runCatching { handles.categoryItemsField?.get(appsList) as? List<*> }.getOrNull()
            if (!items.isNullOrEmpty()) {
                moduleLogInfo("Post-install category reload triggered (${items.size} items)")
                triggerCategoryReload(launcher, handles)
            }
        }
    }

    private fun moduleLogInfo(message: String) {
        activeModule?.log(Log.INFO, TAG, message) ?: Log.i(TAG, message)
    }

    internal fun onWidgetCatalogReady(app: Application) {
        if (!installed) return
        scheduleWidgetPrewarm(app)
    }

    private fun scheduleWidgetPrewarm(app: Application) {
        if (!installed || widgetKeys.isEmpty()) return
        val hasPending = widgetKeys.any { key ->
            !key.startsWith("card:") &&
                key !in prewarmAttemptedKeys &&
                liveWidgetBindings[WIDGET_ROW_PREFIX + key] == null &&
                !bindBlockedProviders.containsKey(WIDGET_ROW_PREFIX + key)
        }
        if (!hasPending) return
        if (!prewarmScheduled.compareAndSet(false, true)) return

        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.os.Looper.myQueue().addIdleHandler {
                val handles = activeHandles
                val module = activeModule
                if (!installed || handles == null || module == null) {
                    prewarmScheduled.set(false)
                    return@addIdleHandler false
                }
                val launcher = getLauncher(app) as? android.app.Activity
                if (launcher == null || launcher.isFinishing || launcher.isDestroyed) {
                    prewarmScheduled.set(false)
                    return@addIdleHandler false
                }
                val nextKey = widgetKeys.firstOrNull { key ->
                    !key.startsWith("card:") &&
                        key !in prewarmAttemptedKeys &&
                        liveWidgetBindings[WIDGET_ROW_PREFIX + key] == null &&
                        !bindBlockedProviders.containsKey(WIDGET_ROW_PREFIX + key)
                }
                if (nextKey == null) {
                    prewarmScheduled.set(false)
                    return@addIdleHandler false
                }
                prewarmAttemptedKeys.add(nextKey)
                val typeId = WIDGET_ROW_PREFIX + nextKey
                val provider = ComponentName.unflattenFromString(nextKey)
                if (provider != null) {
                    runCatching {
                        val binding = bindLiveWidgetForProvider(
                            typeId = typeId,
                            context = launcher,
                            provider = provider,
                            widgetItem = widgetRowObjects[typeId],
                            presetInfo = null,
                            handles = handles,
                            module = module,
                        )
                        if (binding != null) {
                            liveWidgetBindings[typeId] = binding
                            module.log(Log.INFO, TAG, "Prewarmed live widget: $provider")
                        }
                    }.onFailure {
                        logRuntimeFailureOnce(module, "widget prewarm failed for $provider", it)
                    }
                }
                val morePending = widgetKeys.any { key ->
                    !key.startsWith("card:") &&
                        key !in prewarmAttemptedKeys &&
                        liveWidgetBindings[WIDGET_ROW_PREFIX + key] == null &&
                        !bindBlockedProviders.containsKey(WIDGET_ROW_PREFIX + key)
                }
                if (!morePending) {
                    prewarmScheduled.set(false)
                }
                morePending
            }
        }
    }

    fun reset() {
        installed = false
        recentInstallEnabled = LauncherConfig.DEFAULT_CATEGORY_RECENT_INSTALL_ENABLED
        groupNames = emptyMap()
        groupOrders = emptyMap()
        memberGroups = emptyMap()
        widgetCount = 0
        widgetKeys = emptySet()
        widgetSpans = emptyMap()
        hiddenGroups = emptySet()
        groupTitleOverrides = emptyMap()
        groupSpans = emptyMap()
        layoutOrder = emptyList()
        layoutPositions = emptyMap()
        scaleToFitMethodCache.clear()
        clearMethodCache.clear()
        notifyDataSetChangedCache.clear()
        appWidgetHostFieldCache.clear()
        managedWidgetHostViews.clear()
        activeHandles = null
        activeModule = null
        secondaryExecutor?.shutdownNow()
        secondaryExecutor = null
        categoryRefillObserved = false
        prewarmScheduled.set(false)
        prewarmAttemptedKeys.clear()
        unifiedCategoryDragActive = false
        lastCategoryRecyclerRef = null
        titleEpoch = 0L
        boundCategoryEpochs.clear()
        synchronized(spanContextBySizer) { spanContextBySizer.clear() }
        nonCategorySizers.clear()
        columnsInitializedProviders.clear()
        synchronized(registeredCategoryAdapterByRv) { registeredCategoryAdapterByRv.clear() }
        bypassTitleOverride.remove()
        lastConfigSnapshot = null
        otherCategoryAlias = null
        protectedCategoryAliases = emptySet()
        pendingConfigOverride = null
        pendingOverrideUntilMs = 0L
        LauncherCategoryDragController.reset()
        LauncherWidgetExpandController.reset()
        liveWidgetBindings.values.forEach { binding ->
            (binding.hostView.parent as? ViewGroup)?.removeView(binding.hostView)
        }
        liveWidgetBindings.clear()
        persistedWidgetIds.clear()
        bindBlockedProviders.clear()
        savedItemPaddings.clear()
        appContext = null
        hostVersionCode = 0L
        lastKnownHost = null
        widgetRowObjects.clear()
        widgetAppsListRef = null
        LauncherCategoryCardLayoutHelper.reset()
        LauncherCategory2DGridController.reset()
        LauncherCategoryPageHook.reset()
        LauncherCategoryMenuHook.reset()
        LauncherCategoryEditHook.reset()
        LauncherWidgetCatalogHook.reset()
    }

    private fun loadSnapshot(): Boolean {
        val remote = LauncherConfig.categoryConfig()
        val pending = pendingConfigOverride
        val config = if (pending != null) {
            if (remote == pending || android.os.SystemClock.uptimeMillis() > pendingOverrideUntilMs) {
                pendingConfigOverride = null
                remote
            } else {
                pending
            }
        } else {
            remote
        }
        val changed = config != lastConfigSnapshot
        lastConfigSnapshot = config
        recentInstallEnabled = config.recentInstallEnabled
        widgetCount = config.widgets.size
        val prevGroupNames = groupNames
        val prevOverrides = groupTitleOverrides
        val prevGroupSpans = groupSpans
        val prevLayoutOrder = layoutOrder
        val prevLayoutPositions = layoutPositions
        widgetKeys = config.widgets
        widgetSpans = config.widgetSpans
        hiddenGroups = config.hiddenGroups
        groupTitleOverrides = config.groupTitleOverrides
        layoutOrder = config.layoutOrder
        layoutPositions = buildMap {
            config.layoutPositions.forEach { (id, raw) ->
                LauncherCategoryConfig.parseGridPosition(raw)?.let { (col, row) ->
                    put(id, LauncherCategory2DLayoutEngine.GridPos(col, row))
                }
            }
        }
        val enabledGroups = config.groups
            .filter { it.enabled }
            .sortedBy { it.order }

        groupNames = enabledGroups.associate { it.id to it.name }
        groupSpans = buildMap {
            config.groupSpans.forEach { (id, raw) ->
                LauncherCategoryConfig.parseGroupSpan(raw)?.let { put(id, it) }
            }
            enabledGroups.forEach { group ->
                put(
                    group.id,
                    group.spanX.coerceIn(
                        LauncherCategoryConfig.MIN_GROUP_SPAN,
                        LauncherCategoryConfig.MAX_GROUP_SPAN,
                    ) to group.spanY.coerceIn(
                        LauncherCategoryConfig.MIN_GROUP_SPAN,
                        LauncherCategoryConfig.MAX_GROUP_SPAN,
                    ),
                )
            }
        }
        if (groupNames != prevGroupNames ||
            groupTitleOverrides != prevOverrides ||
            groupSpans != prevGroupSpans ||
            layoutOrder != prevLayoutOrder ||
            layoutPositions != prevLayoutPositions
        ) {
            titleEpoch++
        }
        groupOrders = enabledGroups.associate { it.id to (DEFAULT_CATEGORY_ORDER + 1 + it.order) }
        memberGroups = buildMap {
            enabledGroups.forEach { group ->
                group.members.forEach { member ->
                    if (member.isNotBlank()) putIfAbsent(member, group.id)
                }
            }
        }
        return changed
    }

    private fun installRenameHook(
        module: XposedModule,
        handles: CategoryModeHandles,
        app: Application
    ) {
        val method = handles.resourcesGetStringMethod
        val resourceId = handles.categoryTabStringId
        if (method == null || resourceId == 0) {
            module.log(Log.WARN, TAG, "fail closed: category tab resource hook unavailable")
            return
        }
        val label = ModuleResources.string(app, R.string.launcher_category_mode_title)
        runCatching {
            module.hook(method).intercept { chain ->
                val id = chain.args.getOrNull(0) as? Int
                if (id == resourceId) label else chain.proceed()
            }
            module.log(Log.INFO, TAG, "Installed category tab rename")
        }.onFailure {
            module.log(Log.WARN, TAG, "fail closed: category tab rename install failed", it)
        }
    }

    private fun installRecentInstallHook(module: XposedModule, handles: CategoryModeHandles) {
        val method = handles.recentInstallGateMethod ?: run {
            module.log(Log.WARN, TAG, "fail closed: recent-install gate unavailable")
            return
        }
        runCatching {
            module.hook(method).intercept { chain ->
                val original = chain.proceed() as? Boolean ?: false
                original && recentInstallEnabled
            }
            module.log(Log.INFO, TAG, "Installed recent-install gate")
        }.onFailure {
            module.log(Log.WARN, TAG, "fail closed: recent-install gate install failed", it)
        }
    }

    private fun installMetadataHooks(module: XposedModule, handles: CategoryModeHandles): Boolean {
        var titleInstalled = false
        var orderInstalled = false
        handles.categoryTitleMethod?.let { method ->
            runCatching {
                module.hook(method).intercept { chain ->
                    val id = chain.args.getOrNull(1) as? String
                    if (bypassTitleOverride.get() == true || id == null) {
                        chain.proceed()
                    } else {
                        groupTitleOverrides[id]?.takeIf { it.isNotBlank() }
                            ?: groupNames[id]
                            ?: chain.proceed()
                    }
                }
                titleInstalled = true
                module.log(Log.INFO, TAG, "Installed custom category title hook")
            }.onFailure {
                module.log(Log.WARN, TAG, "fail closed: custom category title install failed", it)
            }
        }
        handles.categoryOrderMethod?.let { method ->
            runCatching {
                module.hook(method).intercept { chain ->
                    val id = chain.args.getOrNull(0) as? String
                    val fallback = id?.let(groupOrders::get)
                    if (fallback == null) {
                        chain.proceed()
                    } else {
                        val stored = chain.proceed() as? Int ?: DEFAULT_CATEGORY_ORDER
                        if (stored != DEFAULT_CATEGORY_ORDER) stored else fallback
                    }
                }
                orderInstalled = true
                module.log(Log.INFO, TAG, "Installed custom category order hook")
            }.onFailure {
                module.log(Log.WARN, TAG, "fail closed: custom category order install failed", it)
            }
        }
        return titleInstalled && orderInstalled
    }

    private fun resolveCategoryAliases(handles: CategoryModeHandles): CategoryAliases? {
        val enumClass = handles.categoryEnumClass ?: return null
        val aliasMethod = handles.categoryAliasMethod ?: return null
        val otherMethod = handles.otherCategoryMethod ?: return null
        val suggestionField = handles.suggestionAliasField ?: return null
        val predictionField = handles.predictionAliasField ?: return null
        return runCatching {
            fun alias(field: java.lang.reflect.Field): String? {
                val value = field.get(null) ?: return null
                return aliasMethod.invoke(value) as? String
            }
            val suggestion = alias(suggestionField)?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val prediction = alias(predictionField)?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val other = otherMethod.invoke(null, -1) as? String
                ?: return@runCatching null
            if (other.isBlank()) {
                return@runCatching null
            }
            CategoryAliases(
                other = other,
                protectedAliases = setOf(suggestion, prediction),
            )
        }.getOrNull()
    }

    private fun installMembershipHook(
        module: XposedModule,
        handles: CategoryModeHandles,
        aliases: CategoryAliases,
    ) {
        val setter = handles.setCategoryTypeMethod
        val appInfoClass = handles.appInfoClass
        val componentMethod = handles.targetComponentMethod
        val userMethod = handles.targetUserMethod
        if (setter == null || appInfoClass == null || componentMethod == null || userMethod == null) {
            module.log(Log.WARN, TAG, "fail closed: custom group membership hook unavailable")
            return
        }

        runCatching {
            module.hook(setter).intercept { chain ->
                val item = chain.thisObject
                if (item == null || !appInfoClass.isInstance(item)) {
                    return@intercept chain.proceed()
                }
                val incoming = chain.args.getOrNull(0) as? String
                if (incoming != null && incoming in aliases.protectedAliases) {
                    return@intercept chain.proceed()
                }
                val groupId = runCatching {
                    val component = componentMethod.invoke(item) as? ComponentName
                    val user = userMethod.invoke(item) as? UserHandle
                    val key = LauncherCategoryKeys.appKey(component, user)
                    key?.let(memberGroups::get)
                }.onFailure {
                    logRuntimeFailureOnce(module, "custom group membership lookup failed", it)
                }.getOrNull()
                val resolved = when {
                    groupId != null -> groupId
                    incoming != null && incoming in hiddenGroups -> aliases.other
                    else -> incoming
                }
                if (resolved != null && resolved != incoming) {
                    chain.proceed(arrayOf<Any?>(resolved))
                } else {
                    chain.proceed()
                }
            }
            module.log(Log.INFO, TAG, "Installed custom group membership hook")
        }.onFailure {
            module.log(Log.WARN, TAG, "fail closed: custom group membership install failed", it)
        }
    }

    private fun installCategoryRefreshHook(
        module: XposedModule,
        handles: CategoryModeHandles,
        aliases: CategoryAliases?,
    ) {
        val refill = handles.recentRefillMethod
        if (refill == null || !categoryRefreshSymbolsAvailable(handles)) {
            module.log(
                Log.WARN,
                TAG,
                "fail closed: category refresh symbols unavailable; check category_* statuses"
            )
            return
        }
        runCatching {
            module.hook(refill).intercept { chain ->
                categoryRefillObserved = true
                val previousWidgets = widgetCount
                runCatching { loadSnapshot() }
                    .onFailure { logRuntimeFailureOnce(module, "category config reload failed", it) }
                if (widgetCount != previousWidgets) {
                    module.log(Log.INFO, TAG, "combination widgets=$widgetCount")
                }
                val result = chain.proceed()
                if (aliases != null) {
                    runCatching { normalizeCategories(chain.thisObject, handles, aliases, module) }
                        .onFailure {
                            logRuntimeFailureOnce(module, "category row refresh failed", it)
                        }
                }
                runCatching { updateWidgetRows(chain.thisObject, handles) }
                    .onFailure {
                        logRuntimeFailureOnce(module, "widget row refresh failed", it)
                    }
                result
            }
            module.log(Log.INFO, TAG, "Installed category row refresh")
        }.onFailure {
            module.log(Log.WARN, TAG, "fail closed: category refresh hook install failed", it)
        }
    }

    private fun categoryRefreshSymbolsAvailable(handles: CategoryModeHandles): Boolean =
        handles.categoryItemsField != null &&
            handles.categoryPageField != null &&
            handles.categoryOrderMethod != null &&
            handles.categoryItemConstructor != null &&
            handles.categoryItemTypeField != null &&
            handles.categoryItemViewTypeField != null &&
            handles.categoryItemAppsField != null &&
            handles.appsField != null &&
            handles.appInfoClass != null &&
            handles.targetComponentMethod != null &&
            handles.targetUserMethod != null &&
            handles.setCategoryTypeMethod != null

    private fun normalizeCategories(
        source: Any,
        handles: CategoryModeHandles,
        aliases: CategoryAliases,
        module: XposedModule,
    ) {
        if (!handles.categoryPageField!!.getBoolean(source)) return
        @Suppress("UNCHECKED_CAST")
        val items = handles.categoryItemsField!!.get(source) as? MutableList<Any?> ?: return
        val apps = handles.appsField!!.get(source) as? List<*> ?: return
        val appsByIdentity = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        val targetApps = LinkedHashMap<String, ArrayList<Any>>()

        apps.forEach { app ->
            if (app == null || !handles.appInfoClass!!.isInstance(app)) return@forEach
            val component = handles.targetComponentMethod!!.invoke(app) as? ComponentName
            val user = handles.targetUserMethod!!.invoke(app) as? UserHandle
            val key = LauncherCategoryKeys.appKey(component, user)
            val customGroup = key?.let(memberGroups::get)
            val currentType = runCatching {
                handles.categoryFolderGroupMethod?.invoke(app) as? String
            }.getOrNull()
            val target = when {
                customGroup != null -> customGroup
                currentType == null ||
                    currentType.startsWith(LauncherCategoryConfig.GROUP_PREFIX) ||
                    currentType in hiddenGroups -> aliases.other
                else -> currentType
            }
            if (target != currentType) {
                runCatching { handles.setCategoryTypeMethod!!.invoke(app, target) }
                    .onFailure { logRuntimeFailureOnce(module, "category normalize failed", it) }
            }
            appsByIdentity += app
            targetApps.getOrPut(target) { ArrayList() } += app
        }

        items.forEach { item ->
            if (item == null || handles.categoryItemViewTypeField!!.getInt(item) != 1 ||
                isWidgetRow(item, handles)
            ) {
                return@forEach
            }
            @Suppress("UNCHECKED_CAST")
            val list = handles.categoryItemAppsField!!.get(item) as? MutableList<Any?>
            list?.removeAll(appsByIdentity)
        }
        val iterator = items.iterator()
        while (iterator.hasNext()) {
            val item = iterator.next()
            if (item == null || handles.categoryItemViewTypeField!!.getInt(item) != 1 ||
                isWidgetRow(item, handles)
            ) {
                continue
            }
            val id = handles.categoryItemTypeField!!.get(item) as? String
            @Suppress("UNCHECKED_CAST")
            val list = handles.categoryItemAppsField!!.get(item) as? MutableList<Any?>
            val keep = id == aliases.other ||
                ((id == null || id !in hiddenGroups) &&
                    ((id != null && id in aliases.protectedAliases) || !list.isNullOrEmpty()))
            if (!keep) iterator.remove()
        }

        targetApps[aliases.other] = targetApps[aliases.other] ?: ArrayList()
        targetApps.forEach { (id, list) ->
            if (list.isEmpty() && id != aliases.other) return@forEach
            if (id in hiddenGroups) return@forEach
            val item = items.firstOrNull { candidate ->
                candidate != null &&
                    handles.categoryItemViewTypeField!!.getInt(candidate) == 1 &&
                    handles.categoryItemTypeField!!.get(candidate) == id
            } ?: handles.categoryItemConstructor!!.newInstance(1, id).also { created ->
                val _ = runCatching {
                    handles.categoryItemOrderField?.setInt(created, categoryOrder(created, handles))
                }
                items.add(created)
            }
            @Suppress("UNCHECKED_CAST")
            val itemApps = handles.categoryItemAppsField!!.get(item) as? MutableList<Any?>
            itemApps?.addAll(list)
        }

        val positions = ArrayList<Int>()
        val rows = ArrayList<Any>()
        items.forEachIndexed { index, item ->
            if (item != null && handles.categoryItemViewTypeField!!.getInt(item) == 1 &&
                !isWidgetRow(item, handles)
            ) {
                positions += index
                rows += item
            }
        }
        val sorted = rows.sortedBy { categoryOrder(it, handles) }
        positions.forEachIndexed { index, position -> items[position] = sorted[index] }
    }

    private fun installStockDragHooks(module: XposedModule, handles: CategoryModeHandles) {
        handles.categoryTouchOnMoveMethod?.let { onMove ->
            runCatching {
                module.hook(onMove).intercept { chain ->
                    val fromHolder = chain.args.getOrNull(0)
                    val targetHolder = chain.args.getOrNull(1)
                    if (LauncherCategory2DGridController.ready ||
                        layoutOrder.isNotEmpty() ||
                        isWidgetHolder(fromHolder) ||
                        isWidgetHolder(targetHolder)
                    ) {
                        false
                    } else {
                        chain.proceed()
                    }
                }
                module.log(Log.INFO, TAG, "Installed stock category drag boundary guard")
            }.onFailure {
                module.log(Log.WARN, TAG, "fail closed: stock drag guard install failed", it)
            }
        }
        handles.categorySaveOrderMethod?.let { saveOrder ->
            runCatching {
                module.hook(saveOrder).intercept { chain ->
                    val list = chain.args.getOrNull(0) as? ArrayList<*>
                    if (list == null) {
                        chain.proceed()
                    } else {
                        val hasModuleEntry = list.any { entry ->
                            isWidgetRow(entry, handles) ||
                                isCustomGroup(
                                    runCatching { handles.categoryItemTypeField?.get(entry) as? String }
                                        .getOrNull(),
                                )
                        }
                        if (!hasModuleEntry) {
                            chain.proceed()
                        } else {
                            val filtered = ArrayList<Any?>(list.size)
                            list.forEach { entry ->
                                val typeId = runCatching {
                                    handles.categoryItemTypeField?.get(entry) as? String
                                }.getOrNull()
                                if (!isWidgetRow(entry, handles) && !isCustomGroup(typeId)) {
                                    filtered.add(entry)
                                }
                            }
                            chain.proceed(arrayOf<Any?>(filtered))
                        }
                    }
                }
                module.log(Log.INFO, TAG, "Installed stock category order filter")
            }.onFailure {
                module.log(Log.WARN, TAG, "fail closed: stock order filter install failed", it)
            }
        }
    }

    private fun isWidgetHolder(holder: Any?): Boolean =
        holder?.let { holderItemView(it)?.findViewWithTag<View>(WIDGET_CELL_TAG) != null } == true

    private fun installWidgetRowBindHook(module: XposedModule, handles: CategoryModeHandles) {
        val bind = handles.categoryBindMethod
        if (bind == null || handles.widgetCellApplyMethod == null ||
            handles.widgetCellLayoutId == 0 ||
            handles.categoryProviderAppsField == null ||
            handles.categoryProviderAppsForCategoryMethod == null ||
            handles.categoryItemsField == null ||
            handles.categoryItemTypeField == null ||
            handles.categoryItemConstructor == null
        ) {
            module.log(Log.WARN, TAG, "fail closed: widget row symbols unavailable")
            return
        }
        runCatching {
            module.hook(bind).intercept { chain ->
                val holder = chain.args.getOrNull(0)
                val position = chain.args.getOrNull(1) as? Int
                if (holder != null && position != null &&
                    bindWidgetRow(chain.thisObject, holder, position, handles, module)
                ) {
                    null
                } else {
                    ensureCategoryColumnsInitialized(chain.thisObject, handles)
                    if (holder != null) {
                        holderItemView(holder)?.let { restoreCategoryRow(it) }
                    }
                    val result = chain.proceed()
                    if (holder != null) {
                        val itemView = holderItemView(holder)
                        val enumType = if (itemView != null && handles.categoryLayoutClass?.isInstance(itemView) == true) {
                            runCatching { handles.categoryLayoutTypeField?.get(itemView) as? String }.getOrNull()
                        } else {
                            null
                        }
                        if (!enumType.isNullOrBlank()) {
                            boundCategoryEpochs[enumType] = titleEpoch
                        }
                    }
                    result
                }
            }
            val bindMethod = bind
            val payloadsMethod = runCatching {
                bindMethod.declaringClass.getMethod(
                    "onBindViewWithPayloads",
                    bindMethod.parameterTypes[0],
                    Int::class.javaPrimitiveType,
                    List::class.java,
                )
            }.getOrNull()
            payloadsMethod?.let { method ->
                runCatching {
                    module.hook(method).intercept { chain ->
                        val position = chain.args.getOrNull(1) as? Int
                        if (position != null &&
                            itemTypeAt(position, handles)?.startsWith(WIDGET_ROW_PREFIX) == true
                        ) {
                            true
                        } else {
                            chain.proceed()
                        }
                    }
                    module.log(Log.INFO, TAG, "Installed combination widget row payload guard")
                }.onFailure {
                    module.log(Log.WARN, TAG, "fail closed: widget row payload guard install failed", it)
                }
            }
            module.log(Log.INFO, TAG, "Installed combination widget rows")
        }.onFailure {
            module.log(Log.WARN, TAG, "fail closed: widget row hook install failed", it)
        }
    }

    /**
     * Hooks `AllAppsGridAdapter$GridSpanSizer#getSpanSize(int)` upfront at install time so widget
     * rows and custom 1x1..4x4 groups span across columns without mutating hooks during `onBind`.
     */
    private fun installCategoryGridSpanHook(
        module: XposedModule,
        handles: CategoryModeHandles,
    ) {
        val getSpanSize = handles.gridSpanSizerGetSpanSizeMethod
        val sizerAdapterField = handles.gridSpanSizerAdapterField
        val adapterAppsField = handles.gridAdapterAppsField
        val isCategoryPageField = handles.categoryPageField
        val getLayoutManager = handles.categoryGetLayoutManagerMethod
        val spanCountMethod = handles.categorySpanCountMethod
        val itemsField = handles.categoryItemsField
        val viewTypeField = handles.categoryItemViewTypeField
        val typeField = handles.categoryItemTypeField
        if (getSpanSize == null || sizerAdapterField == null || adapterAppsField == null ||
            isCategoryPageField == null || getLayoutManager == null || spanCountMethod == null ||
            itemsField == null || viewTypeField == null || typeField == null
        ) {
            module.log(Log.WARN, TAG, "fail closed: upfront category GridSpanSizer symbols unavailable")
            return
        }
        runCatching {
            module.hook(getSpanSize).intercept { chain ->
                val sizer = chain.thisObject
                if (sizer != null && nonCategorySizers.contains(sizer)) return@intercept chain.proceed()
                val cached = sizer?.let { synchronized(spanContextBySizer) { spanContextBySizer[it] } }
                val adapter: Any
                val appsList: Any
                val manager: Any
                if (cached != null) {
                    adapter = cached.adapter
                    appsList = cached.appsList
                    manager = cached.layoutManager
                } else {
                    val resolvedAdapter = runCatching { sizerAdapterField.get(sizer) }.getOrNull()
                        ?: return@intercept chain.proceed()
                    val resolvedApps = runCatching { adapterAppsField.get(resolvedAdapter) }.getOrNull()
                        ?: return@intercept chain.proceed()
                    if (runCatching { isCategoryPageField.getBoolean(resolvedApps) }.getOrDefault(false) != true) {
                        if (sizer != null) nonCategorySizers.add(sizer)
                        return@intercept chain.proceed()
                    }
                    val resolvedManager = runCatching { getLayoutManager.invoke(resolvedAdapter) }.getOrNull()
                        ?: return@intercept chain.proceed()
                    if (sizer != null) {
                        synchronized(spanContextBySizer) {
                            spanContextBySizer[sizer] = SpanContext(resolvedAdapter, resolvedApps, resolvedManager)
                        }
                    }
                    adapter = resolvedAdapter
                    appsList = resolvedApps
                    manager = resolvedManager
                }
                val position = chain.args.getOrNull(0) as? Int ?: return@intercept chain.proceed()
                @Suppress("UNCHECKED_CAST")
                val items = runCatching { itemsField.get(appsList) as? List<Any?> }.getOrNull()
                    ?: return@intercept chain.proceed()
                val item = items.getOrNull(position) ?: return@intercept chain.proceed()
                val viewType = runCatching { viewTypeField.getInt(item) }.getOrNull()
                    ?: return@intercept chain.proceed()
                val typeId = runCatching { typeField.get(item) as? String }.getOrNull()
                val spanCount = runCatching { spanCountMethod.invoke(manager) as? Int }.getOrNull()
                if (spanCount == null || spanCount <= 0) return@intercept chain.proceed()
                if (LauncherCategoryCardLayoutHelper.hostColumns(manager) == null) {
                    LauncherCategoryCardLayoutHelper.recordHostColumns(manager, spanCount)
                }
                val hostCols = LauncherCategoryCardLayoutHelper.hostColumns(manager) ?: spanCount

                when {
                    viewType == 1 && typeId != null && typeId.startsWith(WIDGET_ROW_PREFIX) -> {
                        val itemSpanX = effectiveWidgetSpan(typeId, widgetRowObjects[typeId], handles).first
                        if (spanCount == 4) {
                            itemSpanX.coerceIn(1, spanCount)
                        } else if (itemSpanX <= 2) {
                            (spanCount / 2).coerceAtLeast(1)
                        } else {
                            spanCount
                        }
                    }
                    viewType == 1 && typeId != null -> {
                        val hasCustomSpan = groupSpans[typeId] != null
                        when {
                            LauncherCategoryCardLayoutHelper.ready &&
                                ((spanCount == 4 && hostCols == 2) || hasCustomSpan) -> {
                                groupSpan(typeId).first.coerceIn(1, spanCount)
                            }
                            spanCount == 4 && hostCols == 2 -> 2
                            else -> chain.proceed()
                        }
                    }
                    spanCount == 4 && hostCols == 2 -> {
                        when (viewType) {
                            1 -> 2
                            32 -> {
                                val raw = chain.proceed() as? Int ?: 2
                                (raw * 2).coerceIn(2, spanCount)
                            }
                            else -> chain.proceed()
                        }
                    }
                    else -> chain.proceed()
                }
            }
            module.log(Log.INFO, TAG, "Installed upfront combination item row span")
        }.onFailure {
            module.log(Log.WARN, TAG, "fail closed: upfront category span install failed", it)
        }
    }

    private fun registerCategoryRecycler(rv: ViewGroup, adapter: Any, handles: CategoryModeHandles) {
        if (LauncherCategory2DGridController.ready) {
            synchronized(registeredCategoryAdapterByRv) {
                if (registeredCategoryAdapterByRv[rv] === adapter) return
                registeredCategoryAdapterByRv[rv] = adapter
            }
        }
        LauncherCategory2DGridController.registerRecyclerView(rv, adapter, handles)
    }

    private fun ensureCategoryColumnsInitialized(
        provider: Any,
        handles: CategoryModeHandles,
    ) {
        if (columnsInitializedProviders.contains(provider)) return
        val appsListAdapterField = handles.categoryAppsListAdapterField ?: return
        val getLayoutManager = handles.categoryGetLayoutManagerMethod ?: return
        val spanCountMethod = handles.categorySpanCountMethod ?: return
        val container = runCatching { handles.categoryProviderAppsField?.get(provider) }
            .getOrNull() ?: return
        val appsList = runCatching {
            handles.categoryProviderAppsForCategoryMethod?.invoke(container)
        }.getOrNull() ?: return
        val adapter = runCatching { appsListAdapterField.get(appsList) }.getOrNull() ?: return
        val layoutManager = runCatching { getLayoutManager.invoke(adapter) }.getOrNull() ?: return
        val recyclerView = runCatching {
            handles.categoryAdapterRecyclerViewField?.get(adapter) as? ViewGroup
        }.getOrNull()
        if (recyclerView != null) {
            lastCategoryRecyclerRef = java.lang.ref.WeakReference(recyclerView)
            registerCategoryRecycler(recyclerView, adapter, handles)
        }
        val initialSpanCount = runCatching { spanCountMethod.invoke(layoutManager) as? Int }.getOrNull()
        if (initialSpanCount != null && initialSpanCount > 0 &&
            LauncherCategoryCardLayoutHelper.hostColumns(layoutManager) == null
        ) {
            LauncherCategoryCardLayoutHelper.recordHostColumns(layoutManager, initialSpanCount)
            if (initialSpanCount == 2 && LauncherCategoryCardLayoutHelper.ready) {
                val _ = runCatching {
                    handles.gridLayoutSetSpanCountMethod?.invoke(layoutManager, 4)
                }
                LauncherCategoryCardLayoutHelper.invalidateSpanCache(layoutManager, handles)
            }
        }
        if (LauncherCategoryCardLayoutHelper.hostColumns(layoutManager) != null) {
            columnsInitializedProviders.add(provider)
        }
    }

    private fun categoryItemAt(
        position: Int,
        handles: CategoryModeHandles,
        fallbackAppsListRef: java.lang.ref.WeakReference<Any>? = null,
    ): Any? {
        val appsList = widgetAppsListRef?.get() ?: fallbackAppsListRef?.get() ?: return null
        @Suppress("UNCHECKED_CAST")
        val items = handles.categoryItemsField?.get(appsList) as? List<Any?> ?: return null
        return items.getOrNull(position)
    }

    private fun itemTypeAt(position: Int, handles: CategoryModeHandles): String? {
        val item = categoryItemAt(position, handles) ?: return null
        if (handles.categoryItemViewTypeField?.getInt(item) != 1) return null
        return handles.categoryItemTypeField?.get(item) as? String
    }

    private fun effectiveWidgetSpan(
        typeId: String,
        widget: Any?,
        handles: CategoryModeHandles,
    ): Pair<Int, Int> {
        val widgetKey = typeId.removePrefix(WIDGET_ROW_PREFIX)
        LauncherCategoryConfig.parseSpan(widgetSpans[widgetKey])?.let { return it }
        if (widget == null || widget is StaticWidgetPreview || widget is StaticCardPreview) {
            return 4 to 2
        }
        val rawSpanX = (handles.widgetCatalogWidgetSpanXField?.getInt(widget) ?: 4).coerceIn(1, 4)
        val rawSpanY = (handles.widgetCatalogWidgetSpanYField?.getInt(widget) ?: 1).coerceIn(1, 4)
        return rawSpanX to rawSpanY
    }

    private fun installResumeRefreshHook(module: XposedModule, handles: CategoryModeHandles) {
        val onResume = handles.launcherResumeMethod ?: return
        val refill = handles.recentRefillMethod ?: return
        val appsViewMethod = handles.appsViewMethod ?: return
        val appsForCategory = handles.categoryProviderAppsForCategoryMethod ?: return
        runCatching {
            module.hook(onResume).intercept { chain ->
                val result = chain.proceed()
                runCatching {
                    if (!loadSnapshot()) {
                        if (widgetKeys.isNotEmpty()) {
                            appContext?.let(::scheduleWidgetPrewarm)
                        }
                        return@runCatching
                    }
                    (chain.thisObject as? android.app.Activity)?.let { activity ->
                        invalidateCategorySpanCache(activity, handles)
                    }
                    // The apps view is created lazily; a null view means the drawer has never been
                    // opened, so there is nothing to refresh and the next open rebuilds from config.
                    val appsView = appsViewMethod.invoke(chain.thisObject) ?: return@runCatching
                    val appsList = appsForCategory.invoke(appsView) ?: return@runCatching
                    handles.invalidateCategoryFingerprintMethod?.invoke(appsList)
                    val store = handles.getAppsStoreMethod?.invoke(appsView)
                    val notifyUpdate = handles.appsStoreNotifyUpdateMethod
                    if (store != null && notifyUpdate != null) {
                        notifyUpdate.invoke(store)
                    } else {
                        refill.invoke(appsList)
                        val adapter = handles.activeAdapterMethod?.invoke(appsView)
                        adapter?.javaClass?.getMethod("notifyDataSetChanged")?.invoke(adapter)
                    }
                    (chain.thisObject as? android.app.Activity)?.let { activity ->
                        syncVisibleCategoryTitles(activity, handles)
                        LauncherCategoryEditHook.syncOpenFolderHeader(activity, handles)
                    }
                }.onFailure {
                    logRuntimeFailureOnce(module, "resume category refresh failed", it)
                }
                result
            }
            module.log(Log.INFO, TAG, "Installed resume category refresh")
        }.onFailure {
            module.log(Log.WARN, TAG, "fail closed: resume refresh install failed", it)
        }
    }

    private fun installLifecycleHooks(module: XposedModule, handles: CategoryModeHandles) {
        handles.launcherPauseMethod?.let { onPause ->
            runCatching {
                module.hook(onPause).intercept { chain ->
                    unifiedCategoryDragActive = false
                    LauncherCategoryDragController.cancelActiveDrag()
                    LauncherCategoryDragController.dismissOpenMenu()
                    LauncherCategoryLayoutPanel.dismiss()
                    chain.proceed()
                }
                module.log(Log.INFO, TAG, "Installed launcher onPause overlay cleanup")
            }.onFailure {
                module.log(Log.WARN, TAG, "fail closed: launcher onPause hook failed", it)
            }
        }
        handles.launcherStopMethod?.let { onStop ->
            runCatching {
                module.hook(onStop).intercept { chain ->
                    LauncherWidgetExpandController.dismissImmediate()
                    chain.proceed()
                }
                module.log(Log.INFO, TAG, "Installed launcher onStop widget overlay cleanup")
            }.onFailure {
                module.log(Log.WARN, TAG, "fail closed: launcher onStop hook failed", it)
            }
        }
        handles.launcherBackPressedMethod?.let { onBackPressed ->
            runCatching {
                module.hook(onBackPressed).intercept { chain ->
                    if (LauncherCategoryDragController.cancelActiveDrag()) {
                        unifiedCategoryDragActive = false
                        return@intercept null
                    }
                    if (LauncherWidgetExpandController.close(animate = true)) {
                        return@intercept null
                    }
                    chain.proceed()
                }
                module.log(Log.INFO, TAG, "Installed launcher onBackPressed widget overlay intercept")
            }.onFailure {
                module.log(Log.WARN, TAG, "fail closed: launcher onBackPressed hook failed", it)
            }
        }
    }

    private fun bindWidgetRow(
        provider: Any,
        holder: Any,
        position: Int,
        handles: CategoryModeHandles,
        module: XposedModule,
    ): Boolean {
        val allApps = runCatching { handles.categoryProviderAppsField!!.get(provider) }.getOrNull()
            ?: return false
        val appsList = runCatching {
            handles.categoryProviderAppsForCategoryMethod!!.invoke(allApps)
        }.getOrNull() ?: return false
        @Suppress("UNCHECKED_CAST")
        val items = handles.categoryItemsField!!.get(appsList) as? List<Any?> ?: return false
        val item = items.getOrNull(position) ?: return false
        val typeId = handles.categoryItemTypeField!!.get(item) as? String ?: return false
        if (!typeId.startsWith(WIDGET_ROW_PREFIX)) return false
        val itemView = holderItemView(holder) ?: return false
        itemView.alpha = if (LauncherCategoryDragController.activeTypeId() == typeId) 0f else 1f
        val widget = widgetRowObjects[typeId] ?: return false
        val cachedLive = liveWidgetBindings[typeId]
        if (cachedLive != null) {
            restoreCategoryRow(itemView)
            ensureCategoryColumnsInitialized(provider, handles)
            val attached = runCatching {
                attachLiveWidgetView(itemView, cachedLive, handles)
            }.onFailure {
                logRuntimeFailureOnce(module, "live widget attach failed", it)
                restoreCategoryRow(itemView)
            }.isSuccess
            if (attached) {
                module.log(Log.INFO, TAG, "Reused live widget row: ${cachedLive.provider}")
                return true
            }
        }

        // A recycled row may still carry the cell from the previous bind; clear it before
        // installing a new one so rows never accumulate duplicate widget cells.
        restoreCategoryRow(itemView)
        ensureCategoryColumnsInitialized(provider, handles)
        if (widget is StaticWidgetPreview) {
            return bindStaticWidgetRow(itemView, typeId, widget, handles, module)
        }
        if (widget is StaticCardPreview) {
            return bindStaticCardRow(itemView, typeId, widget, handles, module)
        }

        val liveBinding = tryBindLiveWidget(typeId, itemView.context, widget, handles, module)
        if (liveBinding != null) {
            val attached = runCatching {
                attachLiveWidgetView(itemView, liveBinding, handles)
            }.onFailure {
                logRuntimeFailureOnce(module, "live widget attach failed", it)
                deleteLiveWidget(liveBinding)
                restoreCategoryRow(itemView)
            }.isSuccess
            if (attached) {
                liveWidgetBindings[typeId] = liveBinding
                module.log(Log.INFO, TAG, "Installed live widget row: ${liveBinding.provider}")
                return true
            }
        }

        module.log(Log.INFO, TAG, "Falling back to WidgetCell preview for $typeId")
        // Inflate and bind before touching the row.
        val inflated = runCatching {
            LayoutInflater.from(itemView.context)
                .inflate(handles.widgetCellLayoutId, itemView, false)
        }.onFailure {
            logRuntimeFailureOnce(module, "widget cell inflate failed", it)
        }.getOrNull() ?: return false
        // widget_cell_oplus is a container whose WidgetCell child carries the id widget_cell_id.
        val cellClass = handles.widgetCellApplyMethod?.declaringClass
        val cell = findWidgetCell(inflated, cellClass) ?: inflated
        if (cell is android.widget.LinearLayout) {
            cell.gravity = android.view.Gravity.START
        }
        val applyPreviewMethod = runCatching {
            cell.javaClass.getMethod("applyPreview", android.graphics.Bitmap::class.java)
        }.getOrNull()
        val applied = runCatching {
            handles.widgetCellApplyMethod!!.invoke(
                cell,
                widget,
                java.util.function.Consumer<Any> { result ->
                    if (result is android.graphics.Bitmap && applyPreviewMethod != null) {
                        val _ = runCatching { applyPreviewMethod.invoke(cell, result) }
                    }
                },
            )
        }.onFailure {
            logRuntimeFailureOnce(module, "widget cell bind failed", it)
        }.isSuccess
        if (!applied) return false
        val widgetPackageName = widgetPackageName(widget, handles)
        val blockedProvider = bindBlockedProviders[typeId]
        cell.setOnClickListener { view ->
            if (blockedProvider != null && requestWidgetBind(view.context, blockedProvider)) {
                return@setOnClickListener
            }
            val intent = widgetPackageName?.let { view.context.packageManager.getLaunchIntentForPackage(it) }
            if (intent != null) {
                intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                view.context.startActivity(intent)
            }
        }
        runCatching {
            prepareWidgetItemView(itemView)
            ensureRecyclerBottomClearance(itemView)
            val wrapper = WidgetDragWrapper(
                context = itemView.context,
                onTap = { tapWrapper ->
                    openWidgetExpandOverlay(
                        itemView = itemView,
                        wrapper = tapWrapper,
                        contentView = cell,
                        typeId = typeId,
                        isLiveHostView = false,
                        handles = handles,
                    )
                },
                onLongPress = { dragView, rawX, rawY ->
                    startCombinationDrag(itemView, dragView, typeId, removable = true, rawX, rawY, handles)
                },
            ).apply {
                tag = WIDGET_CELL_TAG
                addView(
                    cell,
                    android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
            itemView.addView(
                wrapper,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            // Adds the widget cell and hides the original children; restoreCategoryRow() undoes both.
            for (index in 0 until itemView.childCount) {
                val child = itemView.getChildAt(index)
                if (child !== wrapper) child.visibility = View.GONE
            }
        }.onFailure {
            logRuntimeFailureOnce(module, "widget cell attach failed", it)
            restoreCategoryRow(itemView)
            return false
        }
        return true
    }

    private fun findWidgetCell(root: View, cellClass: Class<*>?): View? {
        if (cellClass != null && cellClass.isInstance(root)) return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                findWidgetCell(root.getChildAt(index), cellClass)?.let { return it }
            }
        }
        return null
    }


    private fun prepareWidgetItemView(itemView: ViewGroup) {
        if (!savedItemPaddings.containsKey(itemView)) {
            savedItemPaddings[itemView] = intArrayOf(
                itemView.paddingLeft,
                itemView.paddingTop,
                itemView.paddingRight,
                itemView.paddingBottom,
            )
        }
        // Recycled category_layout carries a 56px top padding; clear vertical padding here and
        // keep horizontal padding intact so widgets align with the category cards above.
        itemView.setPadding(itemView.paddingLeft, 0, itemView.paddingRight, 0)
        itemView.clipChildren = false
        itemView.clipToPadding = false
        itemView.layoutParams?.let { params ->
            if (params.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                itemView.layoutParams = params
            }
        }
    }

    private fun ensureRecyclerBottomClearance(itemView: ViewGroup) {
        val recycler = itemView.parent as? ViewGroup ?: return
        val density = itemView.resources.displayMetrics.density
        val minBottomPx = (96 * density).toInt()
        if (recycler.paddingBottom < minBottomPx || recycler.clipToPadding) {
            recycler.clipToPadding = false
            if (recycler.paddingBottom < minBottomPx) {
                recycler.setPadding(
                    recycler.paddingLeft,
                    recycler.paddingTop,
                    recycler.paddingRight,
                    minBottomPx,
                )
            }
        }
    }

    private fun attachLiveWidgetView(
        itemView: ViewGroup,
        binding: LiveWidgetBinding,
        handles: CategoryModeHandles,
    ) {
        val hostView = binding.hostView
        managedWidgetHostViews.add(hostView)
        val expandedNow = LauncherWidgetExpandController.activeTypeId() == binding.typeId
        if (!expandedNow) {
            (hostView.parent as? ViewGroup)?.removeView(hostView)
            hostView.tag = null
            resetHostWidgetScale(hostView)
        }
        val context = itemView.context
        val density = context.resources.displayMetrics.density
        val catPad = (handles.categoryDimenFolderPaddingMethod?.invoke(null, context.resources) as? Int)
            ?: (8 * density).toInt()
        val horizontalPadding = if (LauncherCategory2DGridController.ready) catPad / 2 else (4 * density).toInt()
        val verticalPadding = if (LauncherCategory2DGridController.ready) 0 else (6 * density).toInt()
        prepareWidgetItemView(itemView)
        ensureRecyclerBottomClearance(itemView)
        val container = WidgetDragWrapper(
            context = context,
            onTap = { tapWrapper ->
                openWidgetExpandOverlay(
                    itemView = itemView,
                    wrapper = tapWrapper,
                    contentView = hostView,
                    typeId = binding.typeId,
                    isLiveHostView = true,
                    handles = handles,
                )
            },
            onLongPress = { dragView, rawX, rawY ->
                startCombinationDrag(itemView, dragView, binding.typeId, removable = true, rawX, rawY, handles)
            },
        ).apply {
            tag = WIDGET_CELL_TAG
            clipChildren = false
            clipToPadding = false
            setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)
            if (!expandedNow) {
                addView(
                    hostView,
                    android.widget.FrameLayout.LayoutParams(
                        binding.widthPx,
                        binding.heightPx,
                        android.view.Gravity.CENTER,
                    ),
                )
            }
        }
        val containerHeight = if (LauncherCategory2DGridController.ready) {
            ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            ViewGroup.LayoutParams.WRAP_CONTENT
        }
        itemView.addView(
            container,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                containerHeight,
            ),
        )
        for (index in 0 until itemView.childCount) {
            val child = itemView.getChildAt(index)
            if (child !== container) child.visibility = View.GONE
        }
        if (!LauncherCategory2DGridController.ready) {
            itemView.post {
                if (container.parent !== itemView || hostView.parent !== container) return@post
                ensureRecyclerBottomClearance(itemView)
                resetHostWidgetScale(hostView)
                val availableWidth = (itemView.width - itemView.paddingLeft - itemView.paddingRight -
                    container.paddingLeft - container.paddingRight).coerceAtLeast(0)
                if (availableWidth > 0 && kotlin.math.abs(availableWidth - binding.widthPx) > 2) {
                    binding.widthPx = availableWidth
                    hostView.layoutParams = android.widget.FrameLayout.LayoutParams(
                        binding.widthPx,
                        binding.heightPx,
                        android.view.Gravity.CENTER,
                    )
                    val hostContext = (getLauncher(context) as? android.content.Context) ?: context
                    updateExactWidgetSizeOptions(
                        hostView,
                        hostContext,
                        binding.provider,
                        binding.widthPx,
                        binding.heightPx,
                    )
                }
            }
        }
    }

    private fun tryBindLiveWidget(
        typeId: String,
        context: android.content.Context,
        widget: Any,
        handles: CategoryModeHandles,
        module: XposedModule,
    ): LiveWidgetBinding? {
        val widgetInfo = handles.widgetCatalogWidgetInfoField?.get(widget)
        val providerField = handles.widgetCatalogProviderField
        val provider = providerField?.get(widgetInfo) as? android.content.ComponentName
            ?: return null
        return bindLiveWidgetForProvider(
            typeId = typeId,
            context = context,
            provider = provider,
            widgetItem = widget,
            presetInfo = widgetInfo as? android.appwidget.AppWidgetProviderInfo,
            handles = handles,
            module = module,
        )
    }

    private fun bindLiveWidgetForProvider(
        typeId: String,
        context: android.content.Context,
        provider: ComponentName,
        widgetItem: Any?,
        presetInfo: android.appwidget.AppWidgetProviderInfo?,
        handles: CategoryModeHandles,
        module: XposedModule,
    ): LiveWidgetBinding? {
        val hostContext = (getLauncher(context) as? android.content.Context) ?: context
        val host = getLauncherAppWidgetHost(context) ?: getLauncherAppWidgetHost(hostContext) ?: run {
            module.log(
                Log.WARN,
                TAG,
                "Phase0: app widget host unavailable, context=${context.javaClass.name}, base=${(context as? android.content.ContextWrapper)?.baseContext?.javaClass?.name}",
            )
            return null
        }
        lastKnownHost = host
        val appWidgetManager = android.appwidget.AppWidgetManager.getInstance(hostContext)
        val persistedId = persistedWidgetIds[typeId]
        var appWidgetId = -1
        var reusedPersisted = false
        if (persistedId != null) {
            val existingInfo = appWidgetManager.getAppWidgetInfo(persistedId)
            if (existingInfo != null && existingInfo.provider == provider) {
                appWidgetId = persistedId
                reusedPersisted = true
            } else {
                deleteAppWidgetId(host, persistedId)
                persistedWidgetIds.remove(typeId)
                savePersistedWidgetIds()
            }
        }
        if (appWidgetId <= 0) {
            appWidgetId = runCatching {
                host.javaClass.getMethod("allocateAppWidgetId").invoke(host) as Int
            }.getOrElse {
                module.log(Log.WARN, TAG, "Phase0: allocateAppWidgetId failed", it)
                return null
            }

            val bound = runCatching {
                appWidgetManager.bindAppWidgetIdIfAllowed(appWidgetId, provider)
            }.getOrElse {
                module.log(Log.WARN, TAG, "Phase0: bindAppWidgetIdIfAllowed failed", it)
                false
            }
            if (!bound) {
                module.log(Log.WARN, TAG, "Phase0: bind not allowed for $provider")
                bindBlockedProviders[typeId] = provider
                deleteAppWidgetId(host, appWidgetId)
                return null
            }
            bindBlockedProviders.remove(typeId)
            persistedWidgetIds[typeId] = appWidgetId
            savePersistedWidgetIds()
        }

        val info = appWidgetManager.getAppWidgetInfo(appWidgetId)
        if (info == null) {
            module.log(Log.WARN, TAG, "Phase0: getAppWidgetInfo null for $provider")
            deleteAppWidgetId(host, appWidgetId)
            persistedWidgetIds.remove(typeId)
            savePersistedWidgetIds()
            return null
        }
        if (info.configure != null && !reusedPersisted) {
            module.log(Log.INFO, TAG, "Phase3: widget has configure activity: ${info.configure}")
        }
        val launcherInfo = presetInfo
            ?.takeIf { it.javaClass.name.endsWith("LauncherAppWidgetProviderInfo") }
            ?: toLauncherProviderInfo(hostContext, info)
            ?: info
        ensureHostListening(host)
        val view = runCatching {
            val createView = host.javaClass.getMethod(
                "createView",
                android.content.Context::class.java,
                Int::class.javaPrimitiveType,
                android.appwidget.AppWidgetProviderInfo::class.java,
            )
            createView.invoke(host, hostContext, appWidgetId, launcherInfo) as? android.appwidget.AppWidgetHostView
        }.getOrElse {
            val cause = it.cause ?: it
            module.log(Log.WARN, TAG, "Phase0: createView failed for $provider: $cause", cause)
            null
        }
        if (view == null) {
            deleteAppWidgetId(host, appWidgetId)
            persistedWidgetIds.remove(typeId)
            savePersistedWidgetIds()
            return null
        }

        val (effectiveSpanX, spanY) = effectiveWidgetSpan(typeId, widgetItem, handles)
        val size = resolveLauncherWidgetSize(hostContext, widgetItem, launcherInfo, effectiveSpanX, spanY)
        val widthPx = size.width
        val heightPx = size.height
        managedWidgetHostViews.add(view)
        updateExactWidgetSizeOptions(view, hostContext, provider, widthPx, heightPx)

        module.log(
            Log.INFO,
            TAG,
            "Live widget bound: provider=$provider, id=$appWidgetId, span=${effectiveSpanX}x$spanY, size=${widthPx}x$heightPx, reused=$reusedPersisted",
        )
        return LiveWidgetBinding(
            typeId = typeId,
            appWidgetId = appWidgetId,
            host = host,
            hostView = view,
            provider = provider,
            effectiveSpanX = effectiveSpanX,
            spanY = spanY,
            widthPx = widthPx,
            heightPx = heightPx,
        )
    }

    private fun resolveLauncherWidgetSize(
        hostContext: android.content.Context,
        widgetItem: Any?,
        info: android.appwidget.AppWidgetProviderInfo,
        effectiveSpanX: Int,
        spanY: Int,
    ): android.util.Size {
        val _ = runCatching {
            val deviceProfile = hostContext.javaClass.getMethod("getDeviceProfile").invoke(hostContext)
            if (deviceProfile != null) {
                val widgetSizesClass = Class.forName(
                    "com.android.launcher3.widget.util.WidgetSizes",
                    false,
                    hostContext.classLoader,
                )
                val getWidgetSizePx = widgetSizesClass.getDeclaredMethod(
                    "getWidgetSizePx",
                    deviceProfile.javaClass,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    android.graphics.Point::class.java,
                ).apply { isAccessible = true }
                val baseSize = getWidgetSizePx.invoke(
                    null,
                    deviceProfile,
                    effectiveSpanX,
                    spanY,
                    null,
                ) as? android.util.Size
                if (baseSize != null && baseSize.width > 0 && baseSize.height > 0) {
                    val shouldInset = runCatching {
                        deviceProfile.javaClass.getMethod("shouldInsetWidgets").invoke(deviceProfile) as? Boolean
                    }.getOrNull() ?: false
                    if (!shouldInset) return baseSize
                    val rect = android.graphics.Rect()
                    android.appwidget.AppWidgetHostView.getDefaultPaddingForWidget(
                        hostContext,
                        info.provider,
                        rect,
                    )
                    return android.util.Size(
                        baseSize.width + rect.left + rect.right,
                        baseSize.height + rect.top + rect.bottom,
                    )
                }
                if (widgetItem != null) {
                    val itemSize = widgetSizesClass.getMethod(
                        "getWidgetItemSizePx",
                        android.content.Context::class.java,
                        deviceProfile.javaClass,
                        widgetItem.javaClass,
                    ).invoke(null, hostContext, deviceProfile, widgetItem) as? android.util.Size
                    if (itemSize != null && itemSize.width > 0 && itemSize.height > 0) {
                        return itemSize
                    }
                }
            }
        }
        val metrics = hostContext.resources.displayMetrics
        val sidePadding = (16 * metrics.density).toInt()
        val usableWidth = (metrics.widthPixels - sidePadding * 2).coerceAtLeast(metrics.widthPixels / 2)
        val cellWidth = (usableWidth / 4).coerceAtLeast(1)
        val cellHeight = (cellWidth * 1.15f).toInt().coerceAtLeast(cellWidth)
        val widthPx = (cellWidth * effectiveSpanX).coerceAtLeast(1)
        val heightPx = (cellHeight * spanY)
            .coerceAtLeast(info.minHeight)
            .coerceAtMost((cellHeight * spanY * 1.5f).toInt())
            .coerceAtLeast(1)
        return android.util.Size(widthPx, heightPx)
    }

    private fun installCustomWidgetLayoutHooks(
        module: XposedModule,
        handles: CategoryModeHandles,
    ) {
        val onMeasure = handles.customWidgetOnMeasureMethod
        val onLayout = handles.customWidgetOnLayoutMethod
        if (onMeasure == null || onLayout == null) {
            module.log(Log.WARN, TAG, "fail closed: custom widget measure/layout symbols unavailable")
            return
        }
        runCatching {
            module.hook(onMeasure).intercept { chain ->
                val view = chain.thisObject as? ViewGroup
                val result = chain.proceed()
                if (view == null || view !in managedWidgetHostViews) return@intercept result
                val _ = runCatching {
                    if (view.paddingLeft != 0 || view.paddingTop != 0 ||
                        view.paddingRight != 0 || view.paddingBottom != 0
                    ) {
                        view.setPadding(0, 0, 0, 0)
                    }
                    val w = view.measuredWidth
                    val h = view.measuredHeight
                    if (w > 0 && h > 0) {
                        (handles.customWidgetCornerRectField?.get(view) as? android.graphics.Rect)
                            ?.set(0, 0, w, h)
                        val child = if (view.childCount > 0) view.getChildAt(0) else null
                        if (child != null && child.visibility != View.GONE) {
                            child.measure(
                                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
                            )
                        }
                    }
                }
                result
            }
            module.hook(onLayout).intercept { chain ->
                val view = chain.thisObject as? ViewGroup
                val result = chain.proceed()
                if (view == null || view !in managedWidgetHostViews) return@intercept result
                val _ = runCatching {
                    val l = chain.args.getOrNull(1) as? Int ?: return@runCatching
                    val t = chain.args.getOrNull(2) as? Int ?: return@runCatching
                    val r = chain.args.getOrNull(3) as? Int ?: return@runCatching
                    val b = chain.args.getOrNull(4) as? Int ?: return@runCatching
                    val w = r - l
                    val h = b - t
                    if (w <= 0 || h <= 0) return@runCatching
                    handles.customWidgetChildScaleXField?.set(view, java.lang.Float.valueOf(1.0f))
                    handles.customWidgetChildScaleYField?.set(view, java.lang.Float.valueOf(1.0f))
                    (handles.customWidgetCornerRectField?.get(view) as? android.graphics.Rect)
                        ?.set(0, 0, w, h)
                    val child = if (view.childCount > 0) view.getChildAt(0) else null
                    if (child != null && child.visibility != View.GONE) {
                        if (child.scaleX != 1f) child.scaleX = 1f
                        if (child.scaleY != 1f) child.scaleY = 1f
                        if (child.translationX != 0f) child.translationX = 0f
                        if (child.translationY != 0f) child.translationY = 0f
                        if (child.left != 0 || child.top != 0 || child.right != w || child.bottom != h) {
                            child.layout(0, 0, w, h)
                        }
                    }
                }
                result
            }
            module.log(Log.INFO, TAG, "Installed combination custom widget measure/layout hooks")
        }.onFailure {
            module.log(Log.WARN, TAG, "fail closed: custom widget layout hooks failed", it)
        }
    }

    private fun resetHostWidgetScale(hostView: android.appwidget.AppWidgetHostView) {
        if (hostView.scaleX != 1f) hostView.scaleX = 1f
        if (hostView.scaleY != 1f) hostView.scaleY = 1f
        val clazz = hostView.javaClass
        val cached = scaleToFitMethodCache.computeIfAbsent(clazz) {
            val resolved = runCatching {
                clazz.getMethod("setScaleToFit", Float::class.javaPrimitiveType)
            }.getOrNull()
            java.util.Optional.ofNullable(resolved)
        }
        if (cached.isPresent) {
            val _ = runCatching { cached.get().invoke(hostView, 1.0f) }
        }
    }

    private fun updateExactWidgetSizeOptions(
        view: android.appwidget.AppWidgetHostView,
        hostContext: android.content.Context,
        provider: ComponentName,
        widthPx: Int,
        heightPx: Int,
    ) {
        val density = hostContext.resources.displayMetrics.density.coerceAtLeast(1f)
        val innerWidthDp = (widthPx / density).toInt().coerceAtLeast(1)
        val innerHeightDp = (heightPx / density).toInt().coerceAtLeast(1)
        val sizeList = arrayListOf(android.util.SizeF(innerWidthDp.toFloat(), innerHeightDp.toFloat()))
        val options = android.os.Bundle().apply {
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, innerWidthDp)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, innerWidthDp)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, innerHeightDp)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, innerHeightDp)
            putParcelableArrayList("appWidgetSizes", sizeList)
        }
        var updatedViaApi31 = false
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            updatedViaApi31 = runCatching {
                view.updateAppWidgetSize(options, sizeList)
                true
            }.getOrDefault(false)
        }
        val updatedManager = runCatching {
            val id = view.appWidgetId
            if (id > 0) {
                android.appwidget.AppWidgetManager.getInstance(hostContext)
                    .updateAppWidgetOptions(id, options)
                true
            } else {
                false
            }
        }.getOrDefault(false)
        if (!updatedViaApi31 && !updatedManager) {
            val _ = runCatching {
                @Suppress("DEPRECATION")
                view.updateAppWidgetSize(null, innerWidthDp, innerHeightDp, innerWidthDp, innerHeightDp)
            }
        }
        resetHostWidgetScale(view)
        view.forceLayout()
        view.requestLayout()
    }

    private fun requestWidgetBind(context: android.content.Context, provider: ComponentName): Boolean {
        val activity = (getLauncher(context) as? android.app.Activity)
            ?: (context as? android.app.Activity)
            ?: return false
        val host = getLauncherAppWidgetHost(activity) ?: return false
        val appWidgetId = runCatching {
            host.javaClass.getMethod("allocateAppWidgetId").invoke(host) as Int
        }.getOrNull() ?: return false
        val intent = android.content.Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
            putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider)
        }
        return runCatching {
            activity.startActivityForResult(intent, 0x5245)
            true
        }.onFailure {
            deleteAppWidgetId(host, appWidgetId)
        }.getOrDefault(false)
    }

    private fun loadPersistedWidgetIds(app: Application) {
        val (storedVersion, storedMap) = LauncherConfig.readPersistedWidgetBindings(app)
        persistedWidgetIds.clear()
        if (storedVersion != 0L && storedVersion != hostVersionCode && storedMap.isNotEmpty()) {
            val host = lastKnownHost ?: getLauncherAppWidgetHost(app)
            if (host != null) {
                storedMap.values.forEach { id -> deleteAppWidgetId(host, id) }
            }
            LauncherConfig.writePersistedWidgetBindings(app, hostVersionCode, emptyMap())
            return
        }
        persistedWidgetIds.putAll(storedMap)
    }

    private fun savePersistedWidgetIds() {
        val app = appContext ?: return
        LauncherConfig.writePersistedWidgetBindings(app, hostVersionCode, persistedWidgetIds)
    }

    private fun toLauncherProviderInfo(
        context: android.content.Context,
        info: android.appwidget.AppWidgetProviderInfo,
    ): android.appwidget.AppWidgetProviderInfo? = runCatching {
        val clazz = Class.forName(
            "com.android.launcher3.widget.LauncherAppWidgetProviderInfo",
            false,
            context.classLoader,
        )
        clazz.getMethod(
            "fromProviderInfo",
            android.content.Context::class.java,
            android.appwidget.AppWidgetProviderInfo::class.java,
        ).invoke(null, context, info) as? android.appwidget.AppWidgetProviderInfo
    }.getOrNull()

    private fun getLauncher(context: android.content.Context): Any? {
        var current: android.content.Context? = context
        while (current is android.content.ContextWrapper) {
            if (current.javaClass.name == "com.android.launcher3.Launcher") return current
            current = current.baseContext
        }
        if (current?.javaClass?.name == "com.android.launcher3.Launcher") return current
        return runCatching {
            val tracker = Class.forName("com.android.launcher3.Launcher")
                .getField("ACTIVITY_TRACKER").get(null)
            tracker?.javaClass?.getMethod("getCreatedActivity")?.invoke(tracker)
}.getOrNull()
    }

    private fun getLauncherAppWidgetHost(context: android.content.Context): Any? {
        var current: android.content.Context? = context
        while (current is android.content.ContextWrapper) {
            val host = findAppWidgetHostField(current)
            if (host != null) return host
            current = current.baseContext
        }
        return findAppWidgetHostField(current)
    }

    private fun invokeClearMethod(target: View) {
        val clazz = target.javaClass
        val cached = clearMethodCache.computeIfAbsent(clazz) {
            java.util.Optional.ofNullable(runCatching { clazz.getMethod("clear") }.getOrNull())
        }
        if (cached.isPresent) {
            val _ = runCatching { cached.get().invoke(target) }
        }
    }

    private fun invokeNotifyDataSetChanged(adapter: Any?) {
        if (adapter == null) return
        val clazz = adapter.javaClass
        val cached = notifyDataSetChangedCache.computeIfAbsent(clazz) {
            java.util.Optional.ofNullable(
                runCatching { clazz.getMethod("notifyDataSetChanged") }.getOrNull()
            )
        }
        if (cached.isPresent) {
            val _ = runCatching { cached.get().invoke(adapter) }
        }
    }

    private fun findAppWidgetHostField(owner: Any?): Any? {
        if (owner == null) return null
        val ownerClass = owner.javaClass
        val cached = appWidgetHostFieldCache.computeIfAbsent(ownerClass) {
            var clazz: Class<*>? = ownerClass
            var found: java.lang.reflect.Field? = null
            while (clazz != null && clazz != Any::class.java) {
                found = runCatching {
                    clazz.getDeclaredField("mAppWidgetHost").apply { isAccessible = true }
                }.getOrNull()
                if (found != null) break
                clazz = clazz.superclass
            }
            java.util.Optional.ofNullable(found)
        }
        return if (cached.isPresent) runCatching { cached.get().get(owner) }.getOrNull() else null
    }

    private fun ensureHostListening(host: Any) {
        val _ = runCatching {
            val isListening = host.javaClass.getMethod("isListening").invoke(host) as? Boolean ?: false
            if (!isListening) {
                host.javaClass.getMethod("startListening").invoke(host)
            }
        }
    }

    private fun deleteAppWidgetId(host: Any, appWidgetId: Int) {
        val _ = runCatching {
            host.javaClass.getMethod("deleteAppWidgetId", Int::class.javaPrimitiveType)
                .invoke(host, appWidgetId)
        }
    }

    private fun deleteLiveWidget(binding: LiveWidgetBinding) {
        if (binding.hostView.parent is ViewGroup) {
            (binding.hostView.parent as ViewGroup).removeView(binding.hostView)
        }
        deleteAppWidgetId(binding.host, binding.appWidgetId)
    }


    private fun widgetPackageName(widget: Any, handles: CategoryModeHandles): String? {
        val info = handles.widgetCatalogWidgetInfoField?.get(widget)
        val provider = handles.widgetCatalogProviderField?.get(info) as? android.content.ComponentName
        return provider?.packageName
    }

    private fun holderItemView(holder: Any): ViewGroup? = runCatching {
        holder.javaClass.getField("itemView").get(holder) as? ViewGroup
    }.getOrNull()

    /**
     * Renders a widget that the official catalog does not expose, using its static preview.
     *
     * The row is built from a plain container so it works without the host WidgetCell symbols.
     */
    private fun bindStaticWidgetRow(
        itemView: ViewGroup,
        typeId: String,
        preview: StaticWidgetPreview,
        handles: CategoryModeHandles,
        module: XposedModule,
    ): Boolean {
        val context = itemView.context ?: return false
        val container = runCatching {
            val density = context.resources.displayMetrics.density
            val padding = (8 * density).toInt()
            val row = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                setPadding(padding, padding, padding, padding)
            }
            val image = android.widget.ImageView(context).apply {
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                adjustViewBounds = true
            }
            val drawable = runCatching {
                preview.info.loadPreviewImage(
                    context,
                    context.resources.displayMetrics.densityDpi,
                )
            }.getOrNull()
            if (drawable != null) {
                image.setImageDrawable(drawable)
            } else {
                val _ = runCatching {
                    image.setImageDrawable(
                        context.packageManager.getApplicationIcon(preview.info.provider.packageName)
                    )
                }
            }
            row.addView(
                image,
                android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    previewHeightPx(context, preview.info),
                ),
            )
            val title = android.widget.TextView(context).apply {
                text = runCatching { preview.info.loadLabel(context.packageManager) }
                    .getOrNull()
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = android.view.Gravity.CENTER
            }
            row.addView(title, android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            row
        }.onFailure {
            logRuntimeFailureOnce(module, "static widget row build failed", it)
        }.getOrNull() ?: return false
        container.setOnClickListener { view ->
            val intent = view.context.packageManager.getLaunchIntentForPackage(preview.info.provider.packageName)
            if (intent != null) {
                intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                view.context.startActivity(intent)
            }
        }
        runCatching {
            restoreCategoryRow(itemView)
            prepareWidgetItemView(itemView)
            ensureRecyclerBottomClearance(itemView)
            val wrapper = WidgetDragWrapper(
                context = itemView.context,
                onTap = { tapWrapper ->
                    openWidgetExpandOverlay(
                        itemView = itemView,
                        wrapper = tapWrapper,
                        contentView = container,
                        typeId = typeId,
                        isLiveHostView = false,
                        handles = handles,
                    )
                },
                onLongPress = { dragView, rawX, rawY ->
                    startCombinationDrag(itemView, dragView, typeId, removable = true, rawX, rawY, handles)
                },
            ).apply {
                tag = WIDGET_CELL_TAG
                addView(
                    container,
                    android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
            itemView.addView(
                wrapper,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            for (index in 0 until itemView.childCount) {
                val child = itemView.getChildAt(index)
                if (child !== wrapper) child.visibility = View.GONE
            }
        }.onFailure {
            logRuntimeFailureOnce(module, "static widget row attach failed", it)
            restoreCategoryRow(itemView)
            return false
        }
        return true
    }

    /** Preview height derived from the provider cell spans, matching the drawer cell ratio. */
    private fun previewHeightPx(
        context: android.content.Context,
        info: android.appwidget.AppWidgetProviderInfo,
    ): Int {
        val metrics = context.resources.displayMetrics
        val sidePadding = (16 * metrics.density).toInt()
        val usable = (metrics.widthPixels - sidePadding * 2).coerceAtLeast(metrics.widthPixels / 2)
        val cell = (usable / 4).coerceAtLeast(1)
        val rows = if (info.minHeight <= 0) 1 else (info.minHeight + cell - 1) / cell
        return cell * rows.coerceIn(1, 4)
    }

    private fun bindStaticCardRow(
        itemView: ViewGroup,
        typeId: String,
        preview: StaticCardPreview,
        handles: CategoryModeHandles,
        module: XposedModule,
    ): Boolean {
        val context = itemView.context ?: return false
        val container = runCatching {
            val density = context.resources.displayMetrics.density
            val padding = (8 * density).toInt()
            val row = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                setPadding(padding, padding, padding, padding)
            }
            val image = android.widget.ImageView(context).apply {
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                adjustViewBounds = true
            }
            val _ = runCatching {
                image.setImageDrawable(context.packageManager.getApplicationIcon(preview.packageName))
            }
            row.addView(
                image,
                android.widget.LinearLayout.LayoutParams(
                    (48 * density).toInt(),
                    (48 * density).toInt(),
                ),
            )
            val title = android.widget.TextView(context).apply {
                text = preview.label
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = android.view.Gravity.CENTER
            }
            row.addView(title, android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            row
        }.onFailure {
            logRuntimeFailureOnce(module, "static card row build failed", it)
        }.getOrNull() ?: return false
        container.setOnClickListener { view ->
            val intent = view.context.packageManager.getLaunchIntentForPackage(preview.packageName)
            if (intent != null) {
                intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                view.context.startActivity(intent)
            }
        }
        runCatching {
            restoreCategoryRow(itemView)
            prepareWidgetItemView(itemView)
            ensureRecyclerBottomClearance(itemView)
            val wrapper = WidgetDragWrapper(
                context = itemView.context,
                onTap = { tapWrapper ->
                    openWidgetExpandOverlay(
                        itemView = itemView,
                        wrapper = tapWrapper,
                        contentView = container,
                        typeId = typeId,
                        isLiveHostView = false,
                        handles = handles,
                    )
                },
                onLongPress = { dragView, rawX, rawY ->
                    startCombinationDrag(itemView, dragView, typeId, removable = true, rawX, rawY, handles)
                },
            ).apply {
                tag = WIDGET_CELL_TAG
                addView(
                    container,
                    android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
            itemView.addView(
                wrapper,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            for (index in 0 until itemView.childCount) {
                val child = itemView.getChildAt(index)
                if (child !== wrapper) child.visibility = View.GONE
            }
        }.onFailure {
            logRuntimeFailureOnce(module, "static card row attach failed", it)
            restoreCategoryRow(itemView)
            return false
        }
        return true
    }

    private fun restoreCategoryRow(itemView: ViewGroup) {
        itemView.alpha = 1f
        // No widget cell: leave host child visibility untouched.
        val cell = itemView.findViewWithTag<android.view.View>(WIDGET_CELL_TAG) ?: return
        if (cell is WidgetDragWrapper) {
            for (i in 0 until cell.childCount) {
                val inner = cell.getChildAt(i)
                if (inner !is android.appwidget.AppWidgetHostView) {
                    invokeClearMethod(inner)
                }
            }
            // Detach the live AppWidgetHostView without clearing or deleting its appWidgetId so
            // RecyclerView recycling can reuse the binding when the row scrolls back in.
            cell.removeAllViews()
        } else {
            // WidgetCell#clear() cancels the pending preview request and detaches the host view; without
            // it a recycled row keeps loading into a view that is no longer on screen.
            invokeClearMethod(cell)
        }
        itemView.removeView(cell)
        savedItemPaddings.remove(itemView)?.let { saved ->
            itemView.setPadding(saved[0], saved[1], saved[2], saved[3])
        }
        for (index in 0 until itemView.childCount) {
            itemView.getChildAt(index).visibility = View.VISIBLE
        }
    }

    private fun startCombinationDrag(
        itemView: ViewGroup,
        snapshotTarget: View,
        typeId: String,
        removable: Boolean,
        rawX: Float,
        rawY: Float,
        handles: CategoryModeHandles,
    ): Boolean {
        if (!typeId.startsWith(WIDGET_ROW_PREFIX)) return false
        val activity = (getLauncher(itemView.context) as? android.app.Activity)
            ?: (itemView.context as? android.app.Activity)
            ?: return false
        val appsList = widgetAppsListRef?.get() ?: return false
        @Suppress("UNCHECKED_CAST")
        val items = handles.categoryItemsField?.get(appsList) as? MutableList<Any?> ?: return false
        val adapter = handles.categoryAppsListAdapterField?.get(appsList) ?: return false
        val started = LauncherCategoryDragController.startDrag(
            activity = activity,
            itemView = itemView,
            snapshotTarget = snapshotTarget,
            typeId = typeId,
            removable = removable,
            rawX = rawX,
            rawY = rawY,
            items = items,
            adapter = adapter,
            handles = handles,
            disallowItemParentIntercept = false,
            onReorder = { orderedIds, positions -> applyLayoutReorder(activity, orderedIds, positions) },
            onRemove = { removedId, removedPos ->
                handleWidgetRemove(activity, items, adapter, removedId, removedPos)
            },
        )
        if (started) {
            unifiedCategoryDragActive = true
        }
        return started
    }

    internal fun syncExpandedWidgetSize(typeId: String, widthPx: Int, heightPx: Int) {
        val binding = liveWidgetBindings[typeId] ?: return
        val hostView = binding.hostView
        val context = hostView.context ?: return
        val hostContext = (getLauncher(context) as? android.content.Context) ?: context
        resetHostWidgetScale(hostView)
        updateExactWidgetSizeOptions(hostView, hostContext, binding.provider, widthPx, heightPx)
    }

    private fun openWidgetExpandOverlay(
        itemView: ViewGroup,
        wrapper: ViewGroup,
        contentView: View,
        typeId: String,
        isLiveHostView: Boolean,
        handles: CategoryModeHandles,
    ) {
        if (LauncherCategoryDragController.isDragging()) return
        val activity = (getLauncher(itemView.context) as? android.app.Activity)
            ?: (itemView.context as? android.app.Activity)
            ?: return
        val appsList = widgetAppsListRef?.get() ?: return
        @Suppress("UNCHECKED_CAST")
        val items = handles.categoryItemsField?.get(appsList) as? MutableList<Any?> ?: return
        val adapter = handles.categoryAppsListAdapterField?.get(appsList) ?: return
        val recyclerView = (itemView.parent as? ViewGroup) ?: lastCategoryRecyclerRef?.get()
        val widget = widgetRowObjects[typeId]
        val (spanX, spanY) = effectiveWidgetSpan(typeId, widget, handles)
        val liveBinding = liveWidgetBindings[typeId]
        val appWidgetInfo = liveBinding?.let { binding ->
            binding.hostView.appWidgetInfo
                ?: runCatching {
                    android.appwidget.AppWidgetManager.getInstance(activity)
                        .getAppWidgetInfo(binding.appWidgetId)
                }.getOrNull()
        }
        val title = when {
            appWidgetInfo != null -> runCatching {
                appWidgetInfo.loadLabel(activity.packageManager)
            }.getOrNull()?.takeIf { it.isNotBlank() }
            widget is StaticWidgetPreview -> runCatching {
                widget.info.loadLabel(activity.packageManager)
            }.getOrNull()?.takeIf { it.isNotBlank() }
            widget is StaticCardPreview -> widget.label.takeIf { it.isNotBlank() }
            else -> runCatching {
                handles.widgetCatalogWidgetLabelField?.get(widget) as? String
            }.getOrNull()?.takeIf { it.isNotBlank() }
        } ?: ModuleResources.string(activity, R.string.launcher_widget_page_title)

        val configureComponent = appWidgetInfo?.configure
        val onConfigure: (() -> Unit)? = if (configureComponent != null) {
            { launchWidgetConfigure(activity, configureComponent, liveBinding.appWidgetId) }
        } else {
            null
        }

        val targetPackage = when {
            liveBinding != null -> liveBinding.provider.packageName
            widget is StaticWidgetPreview -> widget.info.provider.packageName
            widget is StaticCardPreview -> widget.packageName
            widget != null -> widgetPackageName(widget, handles)
            else -> null
        }
        val blockedProvider = bindBlockedProviders[typeId]
        val onOpenApp: (() -> Unit)? = if (blockedProvider != null || !targetPackage.isNullOrBlank()) {
            {
                if (blockedProvider == null || !requestWidgetBind(activity, blockedProvider)) {
                    val intent = targetPackage?.let {
                        activity.packageManager.getLaunchIntentForPackage(it)
                    }
                    if (intent != null) {
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        val _ = runCatching { activity.startActivity(intent) }
                    }
                }
            }
        } else {
            null
        }

        LauncherWidgetExpandController.open(
            LauncherWidgetExpandController.ExpandSpec(
                activity = activity,
                typeId = typeId,
                title = title,
                spanX = spanX,
                spanY = spanY,
                anchorWrapper = wrapper,
                contentView = contentView,
                isLiveHostView = isLiveHostView,
                recyclerView = recyclerView,
                handles = handles,
                onResize = { newX, newY ->
                    applyWidgetResize(activity, typeId, newX, newY, adapter, handles)
                },
                onConfigure = onConfigure,
                onOpenApp = onOpenApp,
                onRemove = {
                    val pos = currentItemIndex(items, typeId, handles)
                    if (pos >= 0) handleWidgetRemove(activity, items, adapter, typeId, pos)
                },
                onRestoreContent = { restoredView, resized ->
                    if (isLiveHostView && liveBinding != null) {
                        liveBinding.widthPx = 0
                        liveBinding.heightPx = 0
                    }
                    var attachedDirectly = false
                    if (wrapper.isAttachedToWindow && wrapper.parent === itemView) {
                        (restoredView.parent as? ViewGroup)?.removeView(restoredView)
                        wrapper.addView(
                            restoredView,
                            android.widget.FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                android.view.Gravity.CENTER,
                            ),
                        )
                        if (itemView.width > 0 && itemView.height > 0) {
                            syncWidgetSlotSize(itemView, typeId, itemView.width, itemView.height)
                        }
                        wrapper.requestLayout()
                        itemView.requestLayout()
                        attachedDirectly = restoredView.parent === wrapper
                    }
                    if (!attachedDirectly || resized) {
                        invokeNotifyDataSetChanged(adapter)
                    }
                },
            ),
        )
    }

    internal fun isCustomGroup(groupId: String?): Boolean =
        groupId != null && groupId.startsWith(LauncherCategoryConfig.GROUP_PREFIX)

    internal fun isRemovableGroup(groupId: String?): Boolean {
        if (groupId.isNullOrBlank()) return false
        if (groupId == otherCategoryAlias) return false
        if (groupId in protectedCategoryAliases) return false
        return true
    }

    internal fun isGroupHidden(groupId: String?): Boolean =
        groupId != null && groupId in hiddenGroups

    internal fun isGroupNameBlank(groupId: String?): Boolean =
        groupId != null && groupNames[groupId]?.isEmpty() == true

    internal fun customGroupTitle(groupId: String?): String? =
        groupId?.let(groupNames::get)

    internal fun groupSpan(groupId: String?): Pair<Int, Int> =
        groupId?.let(groupSpans::get)
            ?: (LauncherCategoryConfig.DEFAULT_GROUP_SPAN to LauncherCategoryConfig.DEFAULT_GROUP_SPAN)

    internal fun itemSpan(typeId: String): Pair<Int, Int> {
        if (typeId.startsWith(WIDGET_ROW_PREFIX)) {
            val handles = activeHandles ?: return 4 to 2
            return effectiveWidgetSpan(typeId, widgetRowObjects[typeId], handles)
        }
        return groupSpan(typeId)
    }

    internal fun itemPosition(typeId: String): LauncherCategory2DLayoutEngine.GridPos? =
        layoutPositions[typeId]

    internal fun syncWidgetSlotSize(
        itemView: ViewGroup,
        typeId: String,
        slotW: Int,
        slotH: Int,
    ) {
        if (LauncherWidgetExpandController.activeTypeId() == typeId) return
        val wrapper = itemView.findViewWithTag<ViewGroup>(WIDGET_CELL_TAG) ?: return
        val wLp = wrapper.layoutParams
        if (wLp != null && (wLp.width != slotW || wLp.height != slotH)) {
            wLp.width = slotW
            wLp.height = slotH
            wrapper.layoutParams = wLp
        }
        val targetW = (slotW - itemView.paddingLeft - itemView.paddingRight -
            wrapper.paddingLeft - wrapper.paddingRight).coerceAtLeast(1)
        val targetH = (slotH - itemView.paddingTop - itemView.paddingBottom -
            wrapper.paddingTop - wrapper.paddingBottom).coerceAtLeast(1)
        val binding = liveWidgetBindings[typeId]
        if (binding != null && binding.hostView.parent === wrapper) {
            val hostView = binding.hostView
            resetHostWidgetScale(hostView)
            val hLp = hostView.layoutParams
            val sizeMismatch = hLp == null ||
                hLp.width != targetW ||
                hLp.height != targetH ||
                kotlin.math.abs(targetW - binding.widthPx) > 2 ||
                kotlin.math.abs(targetH - binding.heightPx) > 2
            if (sizeMismatch) {
                binding.widthPx = targetW
                binding.heightPx = targetH
                hostView.layoutParams = android.widget.FrameLayout.LayoutParams(
                    targetW,
                    targetH,
                    android.view.Gravity.CENTER,
                )
                val hostContext = (getLauncher(itemView.context) as? android.content.Context) ?: itemView.context
                updateExactWidgetSizeOptions(
                    hostView,
                    hostContext,
                    binding.provider,
                    targetW,
                    targetH,
                )
            }
            return
        }
        val inner = if (wrapper.childCount > 0) wrapper.getChildAt(0) else null
        if (inner != null) {
            val iLp = inner.layoutParams
            if (iLp == null || iLp.width != targetW || iLp.height != targetH) {
                inner.layoutParams = android.widget.FrameLayout.LayoutParams(
                    targetW,
                    targetH,
                    android.view.Gravity.CENTER,
                )
            }
            if (inner is android.widget.LinearLayout && inner.childCount > 0) {
                val preview = inner.getChildAt(0)
                if (preview is android.widget.ImageView) {
                    val pLp = preview.layoutParams as? android.widget.LinearLayout.LayoutParams
                    if (pLp != null && (pLp.height != 0 || pLp.weight != 1f)) {
                        pLp.height = 0
                        pLp.weight = 1f
                        preview.layoutParams = pLp
                    }
                }
            }
        }
    }

    private fun installUnifiedTouchDragHooks(
        module: XposedModule,
        handles: CategoryModeHandles,
    ) {
        val longPressMethod = handles.itemTouchGestureOnLongPressMethod
        val interceptMethod = handles.itemTouchListenerInterceptMethod
        val touchMethod = handles.itemTouchListenerTouchMethod
        if (longPressMethod == null || interceptMethod == null || touchMethod == null) {
            module.log(Log.WARN, TAG, "fail closed: unified touch drag symbols unavailable")
            return
        }
        runCatching {
            module.hook(interceptMethod).intercept { chain ->
                val rv = chain.args.getOrNull(0) as? ViewGroup
                if (rv != null && rv !== lastCategoryRecyclerRef?.get()) {
                    val appsList = widgetAppsListRef?.get()
                    val adapter = appsList?.let {
                        runCatching { handles.categoryAppsListAdapterField?.get(it) }.getOrNull()
                    }
                    val categoryRv = adapter?.let {
                        runCatching { handles.categoryAdapterRecyclerViewField?.get(it) as? ViewGroup }
                            .getOrNull()
                    }
                    if (categoryRv === rv) {
                        lastCategoryRecyclerRef = java.lang.ref.WeakReference(rv)
                        registerCategoryRecycler(rv, adapter, handles)
                    }
                }
                val ev = chain.args.getOrNull(1) as? android.view.MotionEvent
                if (unifiedCategoryDragActive) {
                    if (!LauncherCategoryDragController.isDragging()) {
                        unifiedCategoryDragActive = false
                    } else if (ev != null) {
                        LauncherCategoryDragController.onTouch(ev.rawX, ev.rawY, ev.actionMasked)
                        if (ev.actionMasked == android.view.MotionEvent.ACTION_UP ||
                            ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL
                        ) {
                            unifiedCategoryDragActive = false
                        }
                        return@intercept true
                    }
                }
                chain.proceed()
            }

            module.hook(touchMethod).intercept { chain ->
                val ev = chain.args.getOrNull(1) as? android.view.MotionEvent
                if (unifiedCategoryDragActive) {
                    if (!LauncherCategoryDragController.isDragging()) {
                        unifiedCategoryDragActive = false
                    } else if (ev != null) {
                        LauncherCategoryDragController.onTouch(ev.rawX, ev.rawY, ev.actionMasked)
                        if (ev.actionMasked == android.view.MotionEvent.ACTION_UP ||
                            ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL
                        ) {
                            unifiedCategoryDragActive = false
                        }
                        return@intercept null
                    }
                }
                chain.proceed()
            }

            module.hook(longPressMethod).intercept { chain ->
                val ev = chain.args.getOrNull(0) as? android.view.MotionEvent
                    ?: return@intercept chain.proceed()
                if (LauncherCategoryDragController.isDragging() ||
                    LauncherWidgetExpandController.isOpen()
                ) {
                    return@intercept null
                }
                val outer = handles.itemTouchGestureOuterField?.get(chain.thisObject)
                val rv = (handles.itemTouchRecyclerViewField?.get(outer) as? ViewGroup)
                    ?: lastCategoryRecyclerRef?.get()
                    ?: return@intercept chain.proceed()
                val appsList = widgetAppsListRef?.get() ?: return@intercept chain.proceed()
                val adapter = runCatching { handles.categoryAppsListAdapterField?.get(appsList) }
                    .getOrNull() ?: return@intercept chain.proceed()
                val categoryRv = runCatching {
                    handles.categoryAdapterRecyclerViewField?.get(adapter) as? ViewGroup
                }.getOrNull()
                if (categoryRv !== rv) {
                    return@intercept chain.proceed()
                }
                val lm = runCatching { handles.categoryGetLayoutManagerMethod?.invoke(adapter) }
                    .getOrNull() ?: return@intercept chain.proceed()
                if (runCatching { handles.appsGridIsCategoryField?.getBoolean(lm) }.getOrDefault(false) != true) {
                    return@intercept chain.proceed()
                }
                val child = findChildViewAt(rv, ev.x, ev.y) ?: return@intercept chain.proceed()
                if (isWidgetHolder(child) || child !is ViewGroup) {
                    return@intercept null
                }
                val getPos = handles.layoutMgrGetPositionMethod
                val pos = if (getPos != null) {
                    runCatching { getPos.invoke(lm, child) as? Int }.getOrNull()
                } else {
                    runCatching {
                        rv.javaClass.getMethod("getChildAdapterPosition", View::class.java)
                            .invoke(rv, child) as? Int
                    }.getOrNull()
                } ?: return@intercept chain.proceed()
                @Suppress("UNCHECKED_CAST")
                val items = handles.categoryItemsField?.get(appsList) as? MutableList<Any?>
                    ?: return@intercept chain.proceed()
                val item = items.getOrNull(pos) ?: return@intercept chain.proceed()
                val viewType = handles.categoryItemViewTypeField?.getInt(item) ?: -1
                val typeId = handles.categoryItemTypeField?.get(item) as? String
                    ?: return@intercept chain.proceed()
                if (viewType != 1 || typeId.startsWith(WIDGET_ROW_PREFIX)) {
                    return@intercept null
                }
                val activity = (getLauncher(rv.context) as? android.app.Activity)
                    ?: (rv.context as? android.app.Activity)
                    ?: return@intercept chain.proceed()
                if (startCategoryCardDrag(activity, child, typeId, ev.rawX, ev.rawY, items, adapter, handles)) {
                    unifiedCategoryDragActive = true
                    null
                } else {
                    chain.proceed()
                }
            }
            module.log(Log.INFO, TAG, "Installed unified touch drag hooks")
        }.onFailure {
            module.log(Log.WARN, TAG, "fail closed: unified touch drag hooks failed", it)
        }
    }

    private fun findChildViewAt(parent: ViewGroup, x: Float, y: Float): View? {
        for (i in parent.childCount - 1 downTo 0) {
            val child = parent.getChildAt(i) ?: continue
            if (child.visibility == View.VISIBLE &&
                x >= child.left && x <= child.right &&
                y >= child.top && y <= child.bottom
            ) {
                return child
            }
        }
        return null
    }

    private fun startCategoryCardDrag(
        activity: android.app.Activity,
        itemView: ViewGroup,
        typeId: String,
        rawX: Float,
        rawY: Float,
        items: MutableList<Any?>,
        adapter: Any,
        handles: CategoryModeHandles,
    ): Boolean {
        return LauncherCategoryDragController.startDrag(
            activity = activity,
            itemView = itemView,
            snapshotTarget = itemView,
            typeId = typeId,
            removable = false,
            rawX = rawX,
            rawY = rawY,
            items = items,
            adapter = adapter,
            handles = handles,
            disallowItemParentIntercept = false,
            onReorder = { orderedIds, positions -> applyLayoutReorder(activity, orderedIds, positions) },
            onRemove = { _, _ -> },
        )
    }

    internal fun resizeGroup(
        activity: android.app.Activity,
        groupId: String,
        spanX: Int,
        spanY: Int,
        handles: CategoryModeHandles,
    ) {
        if (groupId.isBlank()) return
        val nx = spanX.coerceIn(
            LauncherCategoryConfig.MIN_GROUP_SPAN,
            LauncherCategoryConfig.MAX_GROUP_SPAN,
        )
        val ny = spanY.coerceIn(
            LauncherCategoryConfig.MIN_GROUP_SPAN,
            LauncherCategoryConfig.MAX_GROUP_SPAN,
        )
        groupSpans = if (nx == LauncherCategoryConfig.DEFAULT_GROUP_SPAN &&
            ny == LauncherCategoryConfig.DEFAULT_GROUP_SPAN &&
            !isCustomGroup(groupId)
        ) {
            groupSpans - groupId
        } else {
            groupSpans + (groupId to (nx to ny))
        }
        titleEpoch++
        lastConfigSnapshot?.let { current ->
            val updated = if (isCustomGroup(groupId)) {
                current.copy(
                    groups = current.groups.map { group ->
                        if (group.id == groupId) group.copy(spanX = nx, spanY = ny) else group
                    }
                )
            } else {
                val nextSpans = if (nx == LauncherCategoryConfig.DEFAULT_GROUP_SPAN &&
                    ny == LauncherCategoryConfig.DEFAULT_GROUP_SPAN
                ) {
                    current.groupSpans - groupId
                } else {
                    current.groupSpans + (groupId to "${nx}x${ny}")
                }
                current.copy(groupSpans = nextSpans)
            }
            recordPendingOverride(updated)
        }
        persistGroupRequest(
            activity,
            LauncherCategoryContract.REQUEST_RESIZE_GROUP,
            groupId,
            spanX = nx,
            spanY = ny,
        )
        invalidateCategorySpanCache(activity, handles)
        triggerCategoryReload(activity, handles)
        Log.i(TAG, "Resized category layout: $groupId -> ${nx}x$ny")
    }

    private fun invalidateCategorySpanCache(
        activity: android.app.Activity,
        handles: CategoryModeHandles,
    ) {
        val appsView = runCatching { handles.appsViewMethod?.invoke(activity) }.getOrNull() ?: return
        val appsList = runCatching {
            handles.categoryProviderAppsForCategoryMethod?.invoke(appsView)
        }.getOrNull() ?: return
        val adapter = runCatching { handles.categoryAppsListAdapterField?.get(appsList) }.getOrNull() ?: return
        val manager = runCatching { handles.categoryGetLayoutManagerMethod?.invoke(adapter) }.getOrNull() ?: return
        LauncherCategoryCardLayoutHelper.invalidateSpanCache(manager, handles)
    }

    internal fun hasGroupTitleOverride(groupId: String?): Boolean =
        groupId != null && !isCustomGroup(groupId) && !groupTitleOverrides[groupId].isNullOrBlank()

    internal fun resolveStockCategoryTitle(
        context: android.content.Context,
        categoryId: String,
        fallback: String,
        handles: CategoryModeHandles,
    ): String {
        if (isCustomGroup(categoryId)) return fallback
        bypassTitleOverride.set(true)
        return try {
            runCatching {
                handles.categoryTitleMethod?.invoke(null, context, categoryId) as? String
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallback
        } finally {
            bypassTitleOverride.remove()
        }
    }

    internal fun restoreOfficialCategoryName(
        activity: android.app.Activity,
        groupId: String,
        handles: CategoryModeHandles,
    ) {
        if (isCustomGroup(groupId) || !groupTitleOverrides.containsKey(groupId)) return
        groupTitleOverrides = groupTitleOverrides - groupId
        titleEpoch++
        lastConfigSnapshot?.let { current ->
            recordPendingOverride(
                current.copy(groupTitleOverrides = current.groupTitleOverrides - groupId)
            )
        }
        persistGroupRequest(activity, LauncherCategoryContract.REQUEST_RESTORE_NAME, groupId)
        triggerCategoryReload(activity, handles)
        syncVisibleCategoryTitles(activity, handles)
        LauncherCategoryEditHook.syncOpenFolderHeader(activity, handles)
        Log.i(TAG, "Restored official category name: $groupId")
    }

    internal fun renameGroup(
        activity: android.app.Activity,
        groupId: String,
        rawName: String,
        stockName: String,
        handles: CategoryModeHandles,
    ) {
        if (groupId.isBlank()) return
        val trimmed = rawName.trim().take(LauncherCategoryConfig.MAX_NAME_LENGTH)
        val isCustom = isCustomGroup(groupId)
        if (!isCustom && trimmed.isEmpty()) return

        if (isCustom) {
            groupNames = groupNames + (groupId to trimmed)
            lastConfigSnapshot?.let { current ->
                recordPendingOverride(
                    current.copy(
                        groups = current.groups.map { group ->
                            if (group.id == groupId) group.copy(name = trimmed) else group
                        }
                    )
                )
            }
        } else {
            groupTitleOverrides = groupTitleOverrides + (groupId to trimmed)
            val safeStock = stockName.trim().take(LauncherCategoryConfig.MAX_NAME_LENGTH)
            lastConfigSnapshot?.let { current ->
                val nextStockNames = if (safeStock.isNotEmpty() &&
                    !current.stockGroupNames.containsKey(groupId)
                ) {
                    current.stockGroupNames + (groupId to safeStock)
                } else {
                    current.stockGroupNames
                }
                recordPendingOverride(
                    current.copy(
                        groupTitleOverrides = current.groupTitleOverrides + (groupId to trimmed),
                        stockGroupNames = nextStockNames,
                    )
                )
            }
        }
        titleEpoch++
        persistGroupRequest(
            activity,
            LauncherCategoryContract.REQUEST_RENAME,
            groupId,
            groupName = trimmed,
            stockName = if (isCustom) null else stockName.takeIf { it.isNotBlank() },
        )
        triggerCategoryReload(activity, handles)
        syncVisibleCategoryTitles(activity, handles)
        LauncherCategoryEditHook.syncOpenFolderHeader(activity, handles)
        Log.i(TAG, "Renamed category group: $groupId -> $trimmed")
    }

    private fun installCategoryTitleSyncHooks(
        module: XposedModule,
        handles: CategoryModeHandles,
    ) {
        val diffSame = handles.categoryDiffContentsSameMethod ?: return
        val newListField = handles.categoryDiffNewListField ?: return
        val typeField = handles.categoryItemTypeField ?: return
        runCatching {
            module.hook(diffSame).intercept { chain ->
                val same = chain.proceed() as? Boolean ?: false
                if (!same) return@intercept false
                val newPos = chain.args.getOrNull(1) as? Int ?: return@intercept true
                val newList = runCatching { newListField.get(chain.thisObject) as? List<*> }
                    .getOrNull() ?: return@intercept true
                val item = newList.getOrNull(newPos) ?: return@intercept true
                val enumType = runCatching { typeField.get(item) as? String }.getOrNull()
                    ?: return@intercept true
                if (boundCategoryEpochs[enumType] != titleEpoch) {
                    false
                } else {
                    true
                }
            }
            module.log(Log.INFO, TAG, "Installed category diff title sync hook")
        }.onFailure {
            module.log(Log.WARN, TAG, "fail closed: category diff title sync install failed", it)
        }
    }

    private fun syncVisibleCategoryTitles(
        activity: android.app.Activity,
        handles: CategoryModeHandles,
    ) {
        val titleId = handles.categoryTitleId
        val layoutClass = handles.categoryLayoutClass
        val layoutTypeField = handles.categoryLayoutTypeField
        val appsListAdapterField = handles.categoryAppsListAdapterField
        val rvField = handles.categoryAdapterRecyclerViewField
        if (titleId == 0 || layoutClass == null || layoutTypeField == null ||
            appsListAdapterField == null || rvField == null
        ) {
            return
        }
        val appsView = runCatching { handles.appsViewMethod?.invoke(activity) }.getOrNull() ?: return
        val appsList = runCatching {
            handles.categoryProviderAppsForCategoryMethod?.invoke(appsView)
        }.getOrNull() ?: return
        val adapter = runCatching { appsListAdapterField.get(appsList) }.getOrNull() ?: return
        val recyclerView = runCatching { rvField.get(adapter) as? ViewGroup }.getOrNull() ?: return
        val unnamed = ModuleResources.string(activity, R.string.launcher_category_unnamed_group)
        for (i in 0 until recyclerView.childCount) {
            val child = recyclerView.getChildAt(i) ?: continue
            if (!layoutClass.isInstance(child)) continue
            val enumType = runCatching { layoutTypeField.get(child) as? String }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: continue
            val resolvedTitle = if (isCustomGroup(enumType) && isGroupNameBlank(enumType)) {
                ""
            } else {
                resolveCategoryTitle(activity, enumType, unnamed, handles)
            }
            val titleView = child.findViewById<android.widget.TextView>(titleId)
            if (titleView != null && titleView.text?.toString() != resolvedTitle) {
                titleView.text = resolvedTitle
                titleView.contentDescription = resolvedTitle
            }
        }
    }

    internal fun customGroupEntries(unnamedLabel: String): List<Pair<String, String>> =
        groupNames.entries
            .sortedBy { groupOrders[it.key] ?: Int.MAX_VALUE }
            .map { (id, name) -> id to name.ifBlank { unnamedLabel } }

    internal fun resolveCategoryTitle(
        context: android.content.Context,
        categoryId: String,
        unnamedLabel: String,
        handles: CategoryModeHandles,
    ): String {
        if (isCustomGroup(categoryId)) {
            return groupNames[categoryId]?.ifBlank { unnamedLabel } ?: unnamedLabel
        }
        return runCatching {
            handles.categoryTitleMethod?.invoke(null, context, categoryId) as? String
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: categoryId
    }

    internal fun appKeyForItem(item: Any?, handles: CategoryModeHandles): String? {
        if (item == null) return null
        val component = runCatching {
            handles.targetComponentMethod?.invoke(item) as? ComponentName
        }.getOrNull()
        val user = runCatching {
            handles.targetUserMethod?.invoke(item) as? UserHandle
        }.getOrNull()
        return LauncherCategoryKeys.appKey(component, user)
    }

    internal fun customGroupForAppKey(appKey: String?): String? =
        appKey?.let(memberGroups::get)

    internal fun hideOfficialCategory(
        activity: android.app.Activity,
        groupId: String,
        displayTitle: String,
        handles: CategoryModeHandles,
    ) {
        if (!isRemovableGroup(groupId) || isCustomGroup(groupId)) return
        val nextHidden = hiddenGroups + groupId
        hiddenGroups = nextHidden
        layoutPositions = layoutPositions - groupId
        lastConfigSnapshot?.let { current ->
            val nextNames = if (displayTitle.isNotBlank()) {
                current.hiddenGroupNames + (groupId to displayTitle)
            } else {
                current.hiddenGroupNames
            }
            recordPendingOverride(
                current.copy(
                    hiddenGroups = nextHidden,
                    hiddenGroupNames = nextNames,
                    layoutPositions = current.layoutPositions - groupId,
                )
            )
        }
        persistGroupRequest(
            activity,
            LauncherCategoryContract.REQUEST_HIDE_GROUP,
            groupId,
            groupName = displayTitle.takeIf { it.isNotBlank() },
        )
        triggerCategoryReload(activity, handles)
        Log.i(TAG, "Hid official category and merged apps to Other: $groupId")
    }

    internal fun deleteCustomGroup(
        activity: android.app.Activity,
        groupId: String,
        handles: CategoryModeHandles,
    ) {
        if (!isCustomGroup(groupId)) return
        groupNames = groupNames - groupId
        groupOrders = groupOrders - groupId
        memberGroups = memberGroups.filterValues { it != groupId }
        layoutPositions = layoutPositions - groupId
        lastConfigSnapshot?.let { current ->
            recordPendingOverride(
                current.copy(
                    groups = current.groups.filterNot { it.id == groupId },
                    layoutPositions = current.layoutPositions - groupId,
                )
            )
        }
        persistGroupRequest(activity, LauncherCategoryContract.REQUEST_DELETE, groupId)
        triggerCategoryReload(activity, handles)
        Log.i(TAG, "Deleted custom group: $groupId")
    }

    internal fun moveAppToCustomOrClear(
        activity: android.app.Activity,
        appKey: String,
        targetGroupId: String?,
        handles: CategoryModeHandles,
    ) {
        val nextMembers = if (targetGroupId != null && isCustomGroup(targetGroupId)) {
            memberGroups + (appKey to targetGroupId)
        } else {
            memberGroups - appKey
        }
        memberGroups = nextMembers
        lastConfigSnapshot?.let { current ->
            val nextGroups = current.groups.map { group ->
                if (targetGroupId != null && group.id == targetGroupId) {
                    group.copy(members = group.members + appKey)
                } else {
                    group.copy(members = group.members - appKey)
                }
            }
            recordPendingOverride(current.copy(groups = nextGroups))
        }
        val intent = Intent(LauncherCategoryContract.ACTION_MANAGE_GROUPS)
            .setClassName(BuildConfig.APPLICATION_ID, LauncherCategoryPageActivity::class.java.name)
            .putExtra(LauncherCategoryContract.EXTRA_REQUEST, LauncherCategoryContract.REQUEST_MOVE_APP_TO_GROUP)
            .putExtra(LauncherCategoryContract.EXTRA_APP_KEY, appKey)
            .putExtra(LauncherCategoryContract.EXTRA_GROUP_ID, targetGroupId.orEmpty())
            .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        runCatching { activity.startActivity(intent) }
            .onFailure { Log.w(TAG, "Failed to persist app group move", it) }
        if (targetGroupId != null && isCustomGroup(targetGroupId)) {
            triggerCategoryReload(activity, handles)
        }
    }

    internal fun triggerCategoryReload(
        activity: android.app.Activity,
        handles: CategoryModeHandles,
    ) {
        val appsView = runCatching { handles.appsViewMethod?.invoke(activity) }.getOrNull() ?: return
        val appsList = runCatching {
            handles.categoryProviderAppsForCategoryMethod?.invoke(appsView)
        }.getOrNull()
        if (appsList != null) {
            val _ = runCatching { handles.invalidateCategoryFingerprintMethod?.invoke(appsList) }
        }
        val store = runCatching { handles.getAppsStoreMethod?.invoke(appsView) }.getOrNull()
        val notifyUpdate = handles.appsStoreNotifyUpdateMethod
        if (store != null && notifyUpdate != null) {
            val _ = runCatching { notifyUpdate.invoke(store) }
            return
        }
        if (appsList != null) {
            val _ = runCatching { handles.recentRefillMethod?.invoke(appsList) }
            val adapter = runCatching { handles.activeAdapterMethod?.invoke(appsView) }.getOrNull()
            val _ = runCatching { adapter?.javaClass?.getMethod("notifyDataSetChanged")?.invoke(adapter) }
        }
    }

    private fun persistGroupRequest(
        context: android.content.Context,
        request: String,
        groupId: String,
        groupName: String? = null,
        stockName: String? = null,
        spanX: Int? = null,
        spanY: Int? = null,
    ) {
        val launchContext = (getLauncher(context) as? android.content.Context) ?: context
        val intent = Intent(LauncherCategoryContract.ACTION_MANAGE_GROUPS)
            .setClassName(BuildConfig.APPLICATION_ID, LauncherCategoryPageActivity::class.java.name)
            .putExtra(LauncherCategoryContract.EXTRA_REQUEST, request)
            .putExtra(LauncherCategoryContract.EXTRA_GROUP_ID, groupId)
            .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        if (groupName != null) {
            intent.putExtra(LauncherCategoryContract.EXTRA_GROUP_NAME, groupName)
        }
        if (stockName != null) {
            intent.putExtra(LauncherCategoryContract.EXTRA_STOCK_NAME, stockName)
        }
        if (spanX != null && spanY != null) {
            intent.putExtra(LauncherCategoryContract.EXTRA_SPAN_X, spanX)
            intent.putExtra(LauncherCategoryContract.EXTRA_SPAN_Y, spanY)
        }
        if (launchContext !is android.app.Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { launchContext.startActivity(intent) }
            .onFailure { Log.w(TAG, "Failed to persist group change ($request)", it) }
    }

    private fun currentItemIndex(
        items: List<Any?>,
        typeId: String,
        handles: CategoryModeHandles,
    ): Int {
        val typeField = handles.categoryItemTypeField ?: return -1
        return items.indexOfFirst { item -> item != null && typeField.get(item) == typeId }
    }

    private fun applyWidgetResize(
        activity: android.app.Activity,
        typeId: String,
        targetSpanX: Int,
        targetSpanY: Int,
        adapter: Any,
        handles: CategoryModeHandles,
    ) {
        val widgetKey = typeId.removePrefix(WIDGET_ROW_PREFIX)
        val encodedSpan = "${targetSpanX}x$targetSpanY"
        val nextSpans = widgetSpans + (widgetKey to encodedSpan)
        widgetSpans = nextSpans
        recordPendingOverride(lastConfigSnapshot?.copy(widgetSpans = nextSpans))
        requestResizeWidgetPersist(activity, widgetKey, encodedSpan)

        val binding = liveWidgetBindings[typeId]
        if (binding != null) {
            binding.effectiveSpanX = targetSpanX
            binding.spanY = targetSpanY
            if (LauncherCategory2DGridController.ready) {
                // Force the next 2D layout pass to apply exact slot dimensions and re-push options.
                binding.widthPx = 0
                binding.heightPx = 0
                resetHostWidgetScale(binding.hostView)
                binding.hostView.forceLayout()
                binding.hostView.requestLayout()
            } else {
                val hostContext = (getLauncher(activity) as? android.content.Context) ?: activity
                val info = binding.hostView.appWidgetInfo
                    ?: android.appwidget.AppWidgetManager.getInstance(hostContext).getAppWidgetInfo(binding.appWidgetId)
                if (info != null) {
                    val widgetItem = widgetRowObjects[typeId] ?: binding.hostView
                    val size = resolveLauncherWidgetSize(
                        hostContext = hostContext,
                        widgetItem = widgetItem,
                        info = info,
                        effectiveSpanX = targetSpanX,
                        spanY = targetSpanY,
                    )
                    binding.widthPx = size.width
                    binding.heightPx = size.height
                    binding.hostView.layoutParams = android.widget.FrameLayout.LayoutParams(
                        size.width,
                        size.height,
                        android.view.Gravity.CENTER,
                    )
                    updateExactWidgetSizeOptions(
                        binding.hostView,
                        hostContext,
                        binding.provider,
                        size.width,
                        size.height,
                    )
                }
            }
        }
        invalidateCategorySpanCache(activity, handles)
        val _ = runCatching {
            adapter.javaClass.getMethod("notifyDataSetChanged").invoke(adapter)
        }
        Log.i(TAG, "Resized widget $widgetKey -> $encodedSpan")
    }

    private fun launchWidgetConfigure(
        activity: android.app.Activity,
        configure: ComponentName,
        appWidgetId: Int,
    ) {
        val intent = Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
            .setComponent(configure)
            .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        runCatching { activity.startActivityForResult(intent, 0) }
            .recoverCatching { activity.startActivity(intent) }
            .onFailure { Log.w(TAG, "Failed to launch widget configure: $configure", it) }
    }

    private fun recordPendingOverride(next: io.github.ra1nify.realos.launcher.LauncherCategoryConfig?) {
        lastConfigSnapshot = next
        pendingConfigOverride = next
        pendingOverrideUntilMs = android.os.SystemClock.uptimeMillis() + 2500L
    }

    private fun applyLayoutReorder(
        context: android.content.Context,
        orderedIds: List<String>,
        positions: Map<String, LauncherCategory2DLayoutEngine.GridPos> = emptyMap(),
    ) {
        val cleanOrder = orderedIds.mapNotNull { it.trim().takeIf { id -> id.isNotEmpty() } }
            .distinct()
            .take(LauncherCategoryConfig.MAX_LAYOUT_ITEMS)
        val nextWidgets = LinkedHashSet<String>()
        cleanOrder.forEach { id ->
            if (id.startsWith(WIDGET_ROW_PREFIX)) {
                val key = id.removePrefix(WIDGET_ROW_PREFIX)
                if (key in widgetKeys) nextWidgets.add(key)
            }
        }
        nextWidgets.addAll(widgetKeys)
        val nextPositions = if (positions.isNotEmpty()) {
            LinkedHashMap(positions)
        } else {
            layoutPositions
        }
        val encodedPositions = nextPositions.mapValues { (_, pos) ->
            LauncherCategoryConfig.encodeGridPosition(pos.col, pos.row)
        }
        widgetKeys = nextWidgets
        layoutOrder = cleanOrder
        layoutPositions = nextPositions
        lastConfigSnapshot?.let { current ->
            recordPendingOverride(
                current.copy(
                    widgets = nextWidgets,
                    layoutOrder = cleanOrder,
                    layoutPositions = encodedPositions,
                )
            )
        }
        requestLayoutReorderPersist(context, cleanOrder, encodedPositions)
        Log.i(TAG, "Reordered combination items: ${cleanOrder.size} items, ${encodedPositions.size} positions")
    }

    private fun handleWidgetRemove(
        context: android.content.Context,
        items: MutableList<Any?>,
        adapter: Any,
        removedTypeId: String,
        removedPos: Int,
    ) {
        if (!removedTypeId.startsWith(WIDGET_ROW_PREFIX)) return
        val widgetKey = removedTypeId.removePrefix(WIDGET_ROW_PREFIX)
        if (removedPos in items.indices) {
            items.removeAt(removedPos)
            val _ = runCatching {
                adapter.javaClass.getMethod("notifyItemRemoved", Int::class.javaPrimitiveType)
                    .invoke(adapter, removedPos)
            }
        }
        widgetRowObjects.remove(removedTypeId)
        liveWidgetBindings.remove(removedTypeId)?.let(::deleteLiveWidget)
        val host = lastKnownHost ?: appContext?.let { getLauncherAppWidgetHost(it) }
        persistedWidgetIds.remove(removedTypeId)?.let { id ->
            if (host != null) deleteAppWidgetId(host, id)
            savePersistedWidgetIds()
        }
        bindBlockedProviders.remove(removedTypeId)
        val nextWidgets = widgetKeys.filterNot { it == widgetKey }.toCollection(LinkedHashSet())
        val nextSpans = widgetSpans - widgetKey
        val nextOrder = layoutOrder.filterNot { it == removedTypeId }
        val nextPositions = layoutPositions - removedTypeId
        widgetKeys = nextWidgets
        widgetSpans = nextSpans
        layoutOrder = nextOrder
        layoutPositions = nextPositions
        widgetCount = nextWidgets.size
        recordPendingOverride(
            lastConfigSnapshot?.copy(
                widgets = nextWidgets,
                widgetSpans = nextSpans,
                layoutOrder = nextOrder,
                layoutPositions = lastConfigSnapshot?.layoutPositions.orEmpty() - removedTypeId,
            )
        )
        requestRemoveWidgetPersist(context, widgetKey)
        Log.i(TAG, "Removed widget from combination page: $widgetKey")
    }

    private fun requestLayoutReorderPersist(
        context: android.content.Context,
        order: List<String>,
        positions: Map<String, String> = emptyMap(),
    ) {
        val launchContext = (getLauncher(context) as? android.content.Context) ?: context
        val intent = Intent(LauncherCategoryContract.ACTION_MANAGE_GROUPS)
            .setClassName(BuildConfig.APPLICATION_ID, LauncherCategoryPageActivity::class.java.name)
            .putExtra(LauncherCategoryContract.EXTRA_REQUEST, LauncherCategoryContract.REQUEST_REORDER_ITEMS)
            .putStringArrayListExtra(LauncherCategoryContract.EXTRA_LAYOUT_ORDER, ArrayList(order))
            .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        if (positions.isNotEmpty()) {
            val encoded = ArrayList<String>(positions.size)
            positions.forEach { (id, pos) -> encoded += "$id=$pos" }
            intent.putStringArrayListExtra(LauncherCategoryContract.EXTRA_LAYOUT_POSITIONS, encoded)
        }
        if (launchContext !is android.app.Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { launchContext.startActivity(intent) }
            .onFailure { Log.w(TAG, "Failed to persist unified layout order", it) }
    }

    private fun requestRemoveWidgetPersist(context: android.content.Context, widgetKey: String) {
        val launchContext = (getLauncher(context) as? android.content.Context) ?: context
        val intent = Intent(LauncherCategoryContract.ACTION_MANAGE_GROUPS)
            .setClassName(BuildConfig.APPLICATION_ID, LauncherCategoryPageActivity::class.java.name)
            .putExtra(LauncherCategoryContract.EXTRA_REQUEST, LauncherCategoryContract.REQUEST_REMOVE_WIDGET)
            .putExtra(LauncherCategoryContract.EXTRA_WIDGET_KEY, widgetKey)
            .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        if (launchContext !is android.app.Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { launchContext.startActivity(intent) }
            .onFailure { Log.w(TAG, "Failed to persist widget removal", it) }
    }

    private fun requestResizeWidgetPersist(
        context: android.content.Context,
        widgetKey: String,
        widgetSpan: String,
    ) {
        val launchContext = (getLauncher(context) as? android.content.Context) ?: context
        val intent = Intent(LauncherCategoryContract.ACTION_MANAGE_GROUPS)
            .setClassName(BuildConfig.APPLICATION_ID, LauncherCategoryPageActivity::class.java.name)
            .putExtra(LauncherCategoryContract.EXTRA_REQUEST, LauncherCategoryContract.REQUEST_RESIZE_WIDGET)
            .putExtra(LauncherCategoryContract.EXTRA_WIDGET_KEY, widgetKey)
            .putExtra(LauncherCategoryContract.EXTRA_WIDGET_SPAN, widgetSpan)
            .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        if (launchContext !is android.app.Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { launchContext.startActivity(intent) }
            .onFailure { Log.w(TAG, "Failed to persist widget resize", it) }
    }

    private fun updateWidgetRows(source: Any, handles: CategoryModeHandles) {
        if (!handles.categoryPageField!!.getBoolean(source)) return
        @Suppress("UNCHECKED_CAST")
        val items = handles.categoryItemsField!!.get(source) as? MutableList<Any?> ?: return
        // Host refills triggered on resume operate on an already-populated list that ends with
        // the footer spacer (viewType 512); keep trailing items out of headerItems.
        val footerViewType = 512
        val headerItems = ArrayList<Any?>()
        val footerItems = ArrayList<Any?>()
        val categoryRowsByTypeId = LinkedHashMap<String, Any>()
        var seenContentRow = false
        items.forEach { item ->
            if (item == null) return@forEach
            val viewType = handles.categoryItemViewTypeField?.getInt(item) ?: -1
            if (viewType != 1) {
                if (viewType == footerViewType || seenContentRow) {
                    footerItems += item
                } else {
                    headerItems += item
                }
            } else if (!isWidgetRow(item, handles)) {
                seenContentRow = true
                val id = handles.categoryItemTypeField?.get(item) as? String
                if (id != null) {
                    categoryRowsByTypeId[id] = item
                } else {
                    headerItems += item
                }
            } else {
                seenContentRow = true
            }
        }
        items.clear()
        items.addAll(headerItems)

        widgetRowObjects.clear()
        widgetAppsListRef = java.lang.ref.WeakReference(source)
        val widgets = collectSelectedWidgets(source, handles)
        val resolvedKeys = widgets.mapTo(HashSet()) { it.first }
        val missingKeys = widgetKeys - resolvedKeys
        val rowByKey = LinkedHashMap<String, Any>()
        widgets.forEach { (key, widget) -> rowByKey[key] = widget }
        if (missingKeys.isNotEmpty()) {
            collectStaticWidgets(source, handles, missingKeys).forEach { (key, widget) ->
                rowByKey[key] = widget
            }
        }
        val rows = widgetKeys.mapNotNull { key -> rowByKey[key]?.let { key to it } }
        val activeTypeIds = rows.mapTo(HashSet()) { WIDGET_ROW_PREFIX + it.first }
        liveWidgetBindings.entries.removeIf { entry ->
            if (entry.key !in activeTypeIds) {
                deleteLiveWidget(entry.value)
                true
            } else {
                false
            }
        }
        var persistedChanged = false
        val host = lastKnownHost ?: appContext?.let { getLauncherAppWidgetHost(it) }
        persistedWidgetIds.entries.removeIf { entry ->
            if (entry.key !in activeTypeIds) {
                if (host != null) deleteAppWidgetId(host, entry.value)
                persistedChanged = true
                true
            } else {
                false
            }
        }
        if (persistedChanged) savePersistedWidgetIds()
        bindBlockedProviders.keys.removeIf { it !in activeTypeIds }

        val widgetById = LinkedHashMap<String, Any>(rows.size)
        val widgetIds = ArrayList<String>(rows.size)
        rows.forEach { (key, widget) ->
            val typeId = WIDGET_ROW_PREFIX + key
            val item = handles.categoryItemConstructor!!.newInstance(1, typeId)
            widgetRowObjects[typeId] = widget
            widgetById[typeId] = item
            widgetIds += typeId
        }

        val mergedOrder = LauncherCategory2DLayoutEngine.mergeLayoutOrder(
            savedOrder = layoutOrder,
            widgetRowIds = widgetIds,
            categoryIds = categoryRowsByTypeId.keys.toList(),
        )
        mergedOrder.forEachIndexed { index, id ->
            val entry = widgetById[id] ?: categoryRowsByTypeId[id] ?: return@forEachIndexed
            val _ = runCatching { handles.categoryItemOrderField?.setInt(entry, index) }
            items.add(entry)
        }
        items.addAll(footerItems)

        val _ = runCatching {
            val adapter = handles.categoryAppsListAdapterField?.get(source)
            val rv = adapter?.let { handles.categoryAdapterRecyclerViewField?.get(it) as? ViewGroup }
            if (rv != null) {
                lastCategoryRecyclerRef = java.lang.ref.WeakReference(rv)
                LauncherCategory2DGridController.registerRecyclerView(rv, adapter, handles)
            }
        }

        Log.i(
            TAG,
            "Widget rows synced: total=${rows.size}, live=${liveWidgetBindings.size}, " +
                "persisted=${persistedWidgetIds.size}, bindBlocked=${bindBlockedProviders.size}",
        )
    }

    /**
     * Builds rows for selected widgets the official catalog does not expose, rendered from the
     * provider's static preview.
     */
    private fun collectStaticWidgets(
        source: Any,
        handles: CategoryModeHandles,
        keys: Set<String>,
    ): List<Pair<String, Any>> {
        val activity = handles.activityContextField?.get(source) as? android.content.Context
            ?: return emptyList()
        val providers = runCatching {
            android.appwidget.AppWidgetManager.getInstance(activity).getInstalledProviders()
        }.getOrNull() ?: return emptyList()
        val byKey = HashMap<String, android.appwidget.AppWidgetProviderInfo>()
        providers.forEach { info ->
            val component = info.provider ?: return@forEach
            byKey[component.flattenToString()] = info
        }
        return keys.mapNotNull { key ->
            if (key.startsWith("card:")) {
                val parts = key.split(":", limit = 3)
                val packageName = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val label = parts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: packageName
                key to StaticCardPreview(packageName, label)
            } else {
                val info = byKey[key] ?: return@mapNotNull null
                key to StaticWidgetPreview(info)
            }
        }
    }

    private fun collectSelectedWidgets(
        source: Any,
        handles: CategoryModeHandles,
    ): List<Pair<String, Any>> {
        val activity = handles.activityContextField?.get(source) ?: return emptyList()
        val provider = handles.widgetCatalogLauncherProviderMethod?.invoke(activity)
            ?: return emptyList()
        val rows = handles.widgetCatalogAllWidgetsMethod?.invoke(provider) as? List<*>
            ?: return emptyList()
        val result = ArrayList<Pair<String, Any>>()
        rows.forEach { row ->
            if (row == null) return@forEach
            val packageItem = handles.widgetCatalogRowPackageField?.get(row) ?: return@forEach
            val packageName = handles.widgetCatalogPackageNameField?.get(packageItem) as? String
                ?: return@forEach
            val widgets = handles.widgetCatalogRowWidgetsField?.get(row) as? List<*>
                ?: return@forEach
            widgets.forEach { widget ->
                if (widget == null) return@forEach
                val key = widgetKey(widget, packageName, handles) ?: return@forEach
                if (key in widgetKeys) result += key to widget
            }
        }
        return result
    }

    private fun widgetKey(
        widget: Any,
        packageName: String,
        handles: CategoryModeHandles,
    ): String? {
        val info = handles.widgetCatalogWidgetInfoField?.get(widget)
        if (info != null) {
            val provider = handles.widgetCatalogProviderField?.get(info) as? ComponentName
                ?: return null
            return provider.flattenToString()
        }
        handles.widgetCatalogWidgetCardField?.get(widget) ?: return null
        val label = (handles.widgetCatalogWidgetLabelField?.get(widget) as? String)
            ?.takeIf { it.isNotBlank() } ?: packageName
        return "card:$packageName:$label"
    }

    private fun isWidgetRow(item: Any?, handles: CategoryModeHandles): Boolean {
        if (item == null) return false
        val id = handles.categoryItemTypeField?.get(item) as? String ?: return false
        return id.startsWith(WIDGET_ROW_PREFIX)
    }

    private fun categoryOrder(item: Any, handles: CategoryModeHandles): Int {
        val id = handles.categoryItemTypeField!!.get(item) as? String ?: return Int.MAX_VALUE
        // Respect stock-persisted drag order; the metadata hook falls back to groupOrders when unranked.
        return (handles.categoryOrderMethod!!.invoke(null, id) as? Number)?.toInt() ?: Int.MAX_VALUE
    }

    private fun logRuntimeFailureOnce(
        module: XposedModule,
        message: String,
        error: Throwable,
    ) {
        if (runtimeFailureLogged.compareAndSet(false, true)) {
            module.log(Log.WARN, TAG, message, error)
        }
    }
}
