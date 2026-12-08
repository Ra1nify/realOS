package io.github.ra1nify.realos.xposed.hooks.launcher

import android.content.Context
import android.graphics.Rect
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.TextView
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.launcher.LauncherCategoryContract
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Hooks the host AppsGridLayoutManager only when `mIsCategoryLM == true` to provide a true
 * desktop-grade 4-column 2D packed grid across mixed 1x1..4x4 widgets and app group cards,
 * including scroll tracking and 180ms push-away relayout animations during drag reorder.
 */
internal object LauncherCategory2DGridController {

    private const val TAG = "RealOS-Launcher2DGrid"
    private const val PUSH_ANIM_DURATION_MS = 180L
    private const val PRE_FETCH_BUFFER_DIVISOR = 2
    private val PUSH_INTERPOLATOR = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    private class GridState {
        var scrollOffsetPx: Int = 0
        var totalHeightPx: Int = 0
        var lastMeasuredWidth: Int = 0
        var cachedUnitH: Int = 0
        var cachedRowGap: Int = 0
        var pendingScrollPos: Int = -1
        var pendingScrollOffset: Int = 0
        var lastResult: LauncherCategory2DLayoutEngine.LayoutResult =
            LauncherCategory2DLayoutEngine.LayoutResult(emptyList(), 0)
        var lastSpecs: List<LauncherCategory2DLayoutEngine.ItemSpec> = emptyList()
        var lastGridConfig: LauncherCategory2DLayoutEngine.GridConfig? = null
        var lastSectionTopY: Int = 0
        var lastGridSpecs: List<LauncherCategory2DLayoutEngine.ItemSpec> = emptyList()
        var recyclerViewRef: WeakReference<ViewGroup>? = null
        var animateNextLayout: Boolean = false
        val previousChildScreenPositions = HashMap<String, Rect>()
        var activeDragPositions: Map<String, LauncherCategory2DLayoutEngine.GridPos>? = null
        var lastDragTargetCell: Pair<Int, Int>? = null
    }

    @Volatile
    private var installed = false

    @Volatile
    var ready = false
        private set

    private val states = Collections.synchronizedMap(WeakHashMap<Any, GridState>())
    private val rvToLm = Collections.synchronizedMap(WeakHashMap<ViewGroup, Any>())
    private val reentrantGuard = ThreadLocal<Boolean>()

    fun install(module: XposedModule, handles: CategoryModeHandles) {
        if (installed) return
        if (!handles.isCategory2DLayoutReady) {
            module.log(Log.WARN, TAG, "fail closed: 2D layout manager symbols incomplete")
            return
        }

        installed = true
        runCatching {
            val isCategoryField = handles.appsGridIsCategoryField!!
            val lmClass = handles.appsGridLayoutManagerClass!!

            fun isCategoryLm(instance: Any?): Boolean =
                instance != null &&
                    lmClass.isInstance(instance) &&
                    runCatching { isCategoryField.getBoolean(instance) }.getOrDefault(false)

            module.hook(handles.gridOnLayoutChildrenMethod!!).intercept { chain ->
                val lm = chain.thisObject
                if (!isCategoryLm(lm) || reentrantGuard.get() == true) {
                    return@intercept chain.proceed()
                }
                val recycler = chain.args.getOrNull(0) ?: return@intercept chain.proceed()
                val stateObj = chain.args.getOrNull(1) ?: return@intercept chain.proceed()
                reentrantGuard.set(true)
                try {
                    val handled = runCatching {
                        performLayoutChildren(lm, recycler, stateObj, handles)
                    }.onFailure {
                        Log.w(TAG, "fail closed: 2D onLayoutChildren failed, falling back for pass", it)
                    }.getOrDefault(false)
                    if (handled) null else chain.proceed()
                } finally {
                    reentrantGuard.remove()
                }
            }

            module.hook(handles.gridScrollVerticallyByMethod!!).intercept { chain ->
                val lm = chain.thisObject
                if (!isCategoryLm(lm) || reentrantGuard.get() == true) {
                    return@intercept chain.proceed()
                }
                val dy = chain.args.getOrNull(0) as? Int ?: return@intercept chain.proceed()
                val recycler = chain.args.getOrNull(1) ?: return@intercept chain.proceed()
                val stateObj = chain.args.getOrNull(2) ?: return@intercept chain.proceed()
                reentrantGuard.set(true)
                try {
                    val scrolled = runCatching {
                        performScrollVertically(lm, dy, recycler, stateObj, handles)
                    }.onFailure {
                        Log.w(TAG, "2D scrollVerticallyBy failed", it)
                    }.getOrNull()
                    scrolled ?: chain.proceed()
                } finally {
                    reentrantGuard.remove()
                }
            }

            module.hook(handles.gridSupportsPredictiveAnimMethod!!).intercept { chain ->
                if (isCategoryLm(chain.thisObject)) false else chain.proceed()
            }

            module.hook(handles.linearComputeVerticalOffsetMethod!!).intercept { chain ->
                if (isCategoryLm(chain.thisObject)) {
                    stateFor(chain.thisObject).scrollOffsetPx
                } else {
                    chain.proceed()
                }
            }

            module.hook(handles.linearComputeVerticalExtentMethod!!).intercept { chain ->
                if (isCategoryLm(chain.thisObject)) {
                    computeViewportHeight(chain.thisObject, handles)
                } else {
                    chain.proceed()
                }
            }

            module.hook(handles.linearComputeVerticalRangeMethod!!).intercept { chain ->
                if (isCategoryLm(chain.thisObject)) {
                    val extent = computeViewportHeight(chain.thisObject, handles)
                    max(stateFor(chain.thisObject).totalHeightPx, extent)
                } else {
                    chain.proceed()
                }
            }

            module.hook(handles.linearScrollToPositionMethod!!).intercept { chain ->
                val lm = chain.thisObject
                if (isCategoryLm(lm)) {
                    val pos = chain.args.getOrNull(0) as? Int ?: 0
                    queueScrollToPosition(lm, pos, 0, handles)
                    null
                } else {
                    chain.proceed()
                }
            }

            module.hook(handles.linearScrollToPositionWithOffsetMethod!!).intercept { chain ->
                val lm = chain.thisObject
                if (isCategoryLm(lm)) {
                    val pos = chain.args.getOrNull(0) as? Int ?: 0
                    val offset = chain.args.getOrNull(1) as? Int ?: 0
                    queueScrollToPosition(lm, pos, offset, handles)
                    null
                } else {
                    chain.proceed()
                }
            }

            ready = true
            module.log(Log.INFO, TAG, "Installed 2D AppsGridLayoutManager controller")
        }.onFailure {
            installed = false
            ready = false
            module.log(Log.WARN, TAG, "fail closed: 2D controller install failed", it)
        }
    }

    fun reset() {
        installed = false
        ready = false
        states.clear()
        rvToLm.clear()
    }

    fun isActiveForRecyclerView(recyclerView: ViewGroup?): Boolean {
        if (!ready || recyclerView == null) return false
        return rvToLm.containsKey(recyclerView)
    }

    fun registerRecyclerView(recyclerView: ViewGroup, adapter: Any?, handles: CategoryModeHandles) {
        if (!ready || adapter == null) return
        val lm = runCatching { handles.categoryGetLayoutManagerMethod?.invoke(adapter) }.getOrNull()
            ?: return
        val isCat = runCatching { handles.appsGridIsCategoryField?.getBoolean(lm) }.getOrNull() == true
        if (!isCat) return
        rvToLm[recyclerView] = lm
        stateFor(lm).recyclerViewRef = WeakReference(recyclerView)
    }

    fun findPlacedRectInRecycler(recyclerView: ViewGroup, key: String): Rect? {
        val lm = rvToLm[recyclerView] ?: return null
        val state = states[lm] ?: return null
        val placed = state.lastResult.findByKey(key) ?: return null
        return Rect(
            placed.left,
            placed.top - state.scrollOffsetPx,
            placed.right,
            placed.bottom - state.scrollOffsetPx,
        )
    }

    fun unitCellSize(recyclerView: ViewGroup?): Pair<Int, Int>? {
        if (recyclerView == null) return null
        val lm = rvToLm[recyclerView] ?: return null
        val state = states[lm] ?: return null
        val config = state.lastGridConfig ?: return null
        val unitW = (config.contentWidth / config.columns.coerceAtLeast(1)).coerceAtLeast(1)
        val unitH = config.unitHeightPx.coerceAtLeast(1)
        return unitW to unitH
    }

    fun beginFreeDrag(recyclerView: ViewGroup) {
        val lm = rvToLm[recyclerView] ?: return
        val state = states[lm] ?: return
        state.activeDragPositions = extractCurrentPositions(state)
        state.lastDragTargetCell = null
    }

    fun endFreeDrag(
        recyclerView: ViewGroup,
        commit: Boolean,
    ): Map<String, LauncherCategory2DLayoutEngine.GridPos>? {
        val lm = rvToLm[recyclerView] ?: return null
        val state = states[lm] ?: return null
        val settled = if (commit) {
            state.activeDragPositions ?: extractCurrentPositions(state)
        } else {
            null
        }
        state.activeDragPositions = null
        state.lastDragTargetCell = null
        return settled
    }

    fun currentPositions(recyclerView: ViewGroup): Map<String, LauncherCategory2DLayoutEngine.GridPos> {
        val lm = rvToLm[recyclerView] ?: return emptyMap()
        val state = states[lm] ?: return emptyMap()
        return state.activeDragPositions ?: extractCurrentPositions(state)
    }

    fun updateFreeDragTarget(
        recyclerView: ViewGroup,
        draggedKey: String,
        dragLeftLocalX: Float,
        dragTopLocalY: Float,
    ): LauncherCategory2DLayoutEngine.FreeDragResult? {
        val lm = rvToLm[recyclerView] ?: return null
        val state = states[lm] ?: return null
        val config = state.lastGridConfig ?: return null
        val placements = state.lastResult.placements
        if (placements.isEmpty()) return null
        val unitW = config.contentWidth.toFloat() / config.columns.coerceAtLeast(1)
        val stepY = (config.unitHeightPx + config.verticalGapPx).coerceAtLeast(1).toFloat()
        val targetCol = ((dragLeftLocalX - config.contentLeft) / unitW).roundToInt()
        val targetRow = ((dragTopLocalY + state.scrollOffsetPx - state.lastSectionTopY) / stepY)
            .roundToInt()
            .coerceAtLeast(0)
        val cell = targetCol to targetRow
        if (state.lastDragTargetCell == cell) return null
        val result = LauncherCategory2DLayoutEngine.computeFreeDragLayout(
            currentPlacements = placements,
            draggedKey = draggedKey,
            targetCol = targetCol,
            targetRow = targetRow,
            columns = config.columns,
        ) ?: return null
        state.activeDragPositions = result.positions
        state.lastDragTargetCell = cell
        return result
    }

    private fun extractCurrentPositions(state: GridState): Map<String, LauncherCategory2DLayoutEngine.GridPos> {
        val out = LinkedHashMap<String, LauncherCategory2DLayoutEngine.GridPos>()
        state.lastResult.placements.forEach { placed ->
            if (placed.isGridCard) {
                out[placed.key] = LauncherCategory2DLayoutEngine.GridPos(placed.col, placed.row)
            }
        }
        return out
    }

    fun snapshotForAnimatedRelayout(
        recyclerView: ViewGroup,
        items: List<Any?>,
        handles: CategoryModeHandles,
    ) {
        val lm = rvToLm[recyclerView] ?: return
        val state = states[lm] ?: return
        val typeField = handles.categoryItemTypeField ?: return
        val getPos = handles.layoutMgrGetPositionMethod ?: return
        state.previousChildScreenPositions.clear()
        for (i in 0 until recyclerView.childCount) {
            val child = recyclerView.getChildAt(i) ?: continue
            val pos = runCatching { getPos.invoke(lm, child) as? Int }.getOrNull() ?: continue
            val item = items.getOrNull(pos) ?: continue
            val key = runCatching { typeField.get(item) as? String }.getOrNull() ?: continue
            state.previousChildScreenPositions[key] = Rect(
                child.left,
                child.top,
                child.right,
                child.bottom,
            )
        }
        state.animateNextLayout = state.previousChildScreenPositions.isNotEmpty()
    }

    private fun stateFor(lm: Any): GridState =
        states[lm] ?: GridState().also { states[lm] = it }

    private fun computeViewportHeight(lm: Any, handles: CategoryModeHandles): Int {
        val h = (handles.layoutMgrGetHeightMethod?.invoke(lm) as? Int) ?: 0
        val top = (handles.layoutMgrGetPaddingTopMethod?.invoke(lm) as? Int) ?: 0
        val bottom = (handles.layoutMgrGetPaddingBottomMethod?.invoke(lm) as? Int) ?: 0
        return (h - top - bottom).coerceAtLeast(0)
    }

    private fun queueScrollToPosition(
        lm: Any,
        pos: Int,
        offset: Int,
        handles: CategoryModeHandles,
    ) {
        val state = stateFor(lm)
        state.pendingScrollPos = pos
        state.pendingScrollOffset = offset
        val rv = state.recyclerViewRef?.get()
            ?: run {
                val adapter = runCatching { handles.appsGridAdapterField?.get(lm) }.getOrNull()
                runCatching { handles.categoryAdapterRecyclerViewField?.get(adapter) as? ViewGroup }
                    .getOrNull()
            }
        rv?.requestLayout()
    }

    private fun performLayoutChildren(
        lm: Any,
        recycler: Any,
        stateObj: Any,
        handles: CategoryModeHandles,
    ): Boolean {
        val adapter = handles.appsGridAdapterField?.get(lm) ?: return false
        val appsList = handles.gridAdapterAppsField?.get(adapter) ?: return false
        @Suppress("UNCHECKED_CAST")
        val items = handles.categoryItemsField?.get(appsList) as? List<Any?> ?: return false
        val itemCount = handles.stateGetItemCountMethod?.invoke(stateObj) as? Int ?: return false
        if (items.size != itemCount) {
            return false
        }

        val recyclerView = runCatching {
            handles.categoryAdapterRecyclerViewField?.get(adapter) as? ViewGroup
        }.getOrNull()
        val state = stateFor(lm)
        if (recyclerView != null) {
            rvToLm[recyclerView] = lm
            state.recyclerViewRef = WeakReference(recyclerView)
        }

        val width = handles.layoutMgrGetWidthMethod!!.invoke(lm) as Int
        val height = handles.layoutMgrGetHeightMethod!!.invoke(lm) as Int
        val padLeft = handles.layoutMgrGetPaddingLeftMethod!!.invoke(lm) as Int
        val padTop = handles.layoutMgrGetPaddingTopMethod!!.invoke(lm) as Int
        val padRight = handles.layoutMgrGetPaddingRightMethod!!.invoke(lm) as Int
        val padBottom = handles.layoutMgrGetPaddingBottomMethod!!.invoke(lm) as Int
        if (width <= 0 || height <= 0) return false

        val contentWidth = (width - padLeft - padRight).coerceAtLeast(LauncherCategory2DLayoutEngine.DEFAULT_COLUMNS)
        val viewportHeight = (height - padTop - padBottom).coerceAtLeast(1)

        if (!state.animateNextLayout) {
            state.previousChildScreenPositions.clear()
        }

        handles.layoutMgrDetachAndScrapMethod!!.invoke(lm, recycler)

        val obtainedCache = HashMap<Int, View>()
        try {
            if (state.cachedUnitH <= 0 || state.lastMeasuredWidth != width) {
                state.lastMeasuredWidth = width
                val ctx = recyclerView?.context ?: obtainedCache.values.firstOrNull()?.context
                val (unitHVal, rowGapVal) = calibrateUnitMetrics(
                    context = ctx,
                    contentWidth = contentWidth,
                    handles = handles,
                )
                state.cachedUnitH = unitHVal
                state.cachedRowGap = rowGapVal
            }
            val unitH = state.cachedUnitH
            val rowGap = state.cachedRowGap

            val specs = ArrayList<LauncherCategory2DLayoutEngine.ItemSpec>(itemCount)
            val gridSpecs = ArrayList<LauncherCategory2DLayoutEngine.ItemSpec>(itemCount)
            var firstGridSectionTopY = padTop
            var seenGrid = false

            for (pos in 0 until itemCount) {
                val item = items[pos] ?: continue
                val viewType = handles.categoryItemViewTypeField!!.getInt(item)
                val typeId = handles.categoryItemTypeField?.get(item) as? String
                if (viewType != 1 || typeId.isNullOrBlank()) {
                    val view = obtainView(pos, recycler, handles, obtainedCache)
                    val fullH = if (view != null) {
                        measureFullWidthItem(view, contentWidth)
                    } else {
                        0
                    }
                    if (!seenGrid) {
                        firstGridSectionTopY += fullH
                    }
                    specs += LauncherCategory2DLayoutEngine.ItemSpec(
                        adapterPosition = pos,
                        key = "non_grid_${pos}_$viewType",
                        isGridCard = false,
                        fullWidthHeightPx = fullH,
                    )
                } else {
                    seenGrid = true
                    val (sx, sy) = LauncherCategoryModeHook.itemSpan(typeId)
                    val preferredPos = state.activeDragPositions?.get(typeId)
                        ?: LauncherCategoryModeHook.itemPosition(typeId)
                    val spec = LauncherCategory2DLayoutEngine.ItemSpec(
                        adapterPosition = pos,
                        key = typeId,
                        isGridCard = true,
                        spanX = sx,
                        spanY = sy,
                        preferredPos = preferredPos,
                    )
                    specs += spec
                    gridSpecs += spec
                }
            }

            val config = LauncherCategory2DLayoutEngine.GridConfig(
                columns = LauncherCategory2DLayoutEngine.DEFAULT_COLUMNS,
                contentLeft = padLeft,
                contentWidth = contentWidth,
                topOffset = padTop,
                unitHeightPx = unitH,
                horizontalGapPx = 0,
                verticalGapPx = rowGap,
            )
            val result = LauncherCategory2DLayoutEngine.computeLayout(specs, config)
            state.lastResult = result
            state.lastSpecs = specs
            state.lastGridConfig = config
            state.lastGridSpecs = gridSpecs
            state.lastSectionTopY = firstGridSectionTopY
            val extraDragSpace = if (state.activeDragPositions != null) unitH + rowGap else 0
            state.totalHeightPx = (result.totalHeightPx - padTop + rowGap + extraDragSpace).coerceAtLeast(0)

            if (state.pendingScrollPos >= 0) {
                val target = result.findByPosition(state.pendingScrollPos)
                if (target != null) {
                    state.scrollOffsetPx = target.top - padTop - state.pendingScrollOffset
                }
                state.pendingScrollPos = -1
                state.pendingScrollOffset = 0
            }

            val maxScroll = max(0, state.totalHeightPx - viewportHeight)
            state.scrollOffsetPx = state.scrollOffsetPx.coerceIn(0, maxScroll)

            val visibleTop = padTop + state.scrollOffsetPx
            val visibleBottom = visibleTop + viewportHeight
            val buffer = unitH / PRE_FETCH_BUFFER_DIVISOR

            result.placements.forEach { placed ->
                if (placed.bottom < visibleTop - buffer || placed.top > visibleBottom + buffer) {
                    return@forEach
                }
                val view = obtainView(placed.adapterPosition, recycler, handles, obtainedCache)
                    ?: return@forEach
                obtainedCache.remove(placed.adapterPosition)
                attachMeasureAndLayoutChild(
                    lm = lm,
                    view = view,
                    placed = placed,
                    rowGap = rowGap,
                    scrollOffsetPx = state.scrollOffsetPx,
                    previousPositions = if (state.animateNextLayout) state.previousChildScreenPositions else null,
                    handles = handles,
                )
            }

            obtainedCache.values.forEach { unused ->
                runCatching {
                    handles.layoutMgrAddViewMethod!!.invoke(lm, unused)
                    handles.layoutMgrRemoveAndRecycleMethod!!.invoke(lm, unused, recycler)
                }
            }
            obtainedCache.clear()
            state.animateNextLayout = false
            state.previousChildScreenPositions.clear()
            return true
        } finally {
            obtainedCache.values.forEach { leftover ->
                runCatching {
                    handles.layoutMgrAddViewMethod!!.invoke(lm, leftover)
                    handles.layoutMgrRemoveAndRecycleMethod!!.invoke(lm, leftover, recycler)
                }
            }
        }
    }

    private fun performScrollVertically(
        lm: Any,
        dy: Int,
        recycler: Any,
        stateObj: Any,
        handles: CategoryModeHandles,
    ): Int {
        if (dy == 0) return 0
        val state = stateFor(lm)
        val viewportH = computeViewportHeight(lm, handles)
        val maxScroll = max(0, state.totalHeightPx - viewportH)
        val targetOffset = (state.scrollOffsetPx + dy).coerceIn(0, maxScroll)
        val traveled = targetOffset - state.scrollOffsetPx
        if (traveled == 0) return 0

        state.scrollOffsetPx = targetOffset
        handles.layoutMgrOffsetChildrenVerticalMethod!!.invoke(lm, -traveled)

        val padTop = handles.layoutMgrGetPaddingTopMethod!!.invoke(lm) as Int
        val height = handles.layoutMgrGetHeightMethod!!.invoke(lm) as Int
        val padBottom = handles.layoutMgrGetPaddingBottomMethod!!.invoke(lm) as Int
        val unitH = state.cachedUnitH.coerceAtLeast(100)
        val buffer = unitH / PRE_FETCH_BUFFER_DIVISOR

        val getChildCount = handles.layoutMgrGetChildCountMethod!!
        val getChildAt = handles.layoutMgrGetChildAtMethod!!
        val getPos = handles.layoutMgrGetPositionMethod!!

        val attachedPositions = HashSet<Int>()
        val count = getChildCount.invoke(lm) as Int
        for (index in count - 1 downTo 0) {
            val child = getChildAt.invoke(lm, index) as? View ?: continue
            if (child.bottom < padTop - buffer || child.top > height - padBottom + buffer) {
                handles.layoutMgrRemoveAndRecycleMethod!!.invoke(lm, child, recycler)
            } else {
                val pos = runCatching { getPos.invoke(lm, child) as? Int }.getOrNull()
                if (pos != null && pos >= 0) attachedPositions += pos
            }
        }

        val itemCount = handles.stateGetItemCountMethod?.invoke(stateObj) as? Int ?: 0
        val visibleTop = padTop + state.scrollOffsetPx
        val visibleBottom = visibleTop + viewportH

        state.lastResult.placements.forEach { placed ->
            if (placed.adapterPosition !in 0 until itemCount) return@forEach
            if (placed.adapterPosition in attachedPositions) return@forEach
            if (placed.bottom < visibleTop - buffer || placed.top > visibleBottom + buffer) {
                return@forEach
            }
            val view = runCatching {
                handles.recyclerGetViewForPositionMethod!!.invoke(recycler, placed.adapterPosition) as? View
            }.getOrNull() ?: return@forEach
            attachMeasureAndLayoutChild(
                lm = lm,
                view = view,
                placed = placed,
                rowGap = state.cachedRowGap,
                scrollOffsetPx = state.scrollOffsetPx,
                previousPositions = null,
                handles = handles,
            )
        }

        return traveled
    }

    private fun calibrateUnitMetrics(
        context: Context?,
        contentWidth: Int,
        handles: CategoryModeHandles,
    ): Pair<Int, Int> {
        val res = context?.resources
        val density = res?.displayMetrics?.density ?: 3f
        val unitW = contentWidth.toFloat() / LauncherCategory2DLayoutEngine.DEFAULT_COLUMNS
        val catPad = if (res != null) {
            (handles.categoryDimenFolderPaddingMethod?.invoke(null, res) as? Int)
                ?: (contentWidth * 0.025f).roundToInt()
        } else {
            (contentWidth * 0.025f).roundToInt()
        }
        val unitH = (unitW - catPad).roundToInt().coerceAtLeast(1)
        val minGap = (16f * density).roundToInt()
        val maxGap = (26f * density).roundToInt().coerceAtLeast(minGap)
        val rowGap = (unitH * 0.25f).roundToInt().coerceIn(minGap, maxGap)
        return unitH to rowGap
    }

    private fun obtainView(
        position: Int,
        recycler: Any,
        handles: CategoryModeHandles,
        cache: MutableMap<Int, View>,
    ): View? {
        cache[position]?.let { return it }
        val view = runCatching {
            handles.recyclerGetViewForPositionMethod!!.invoke(recycler, position) as? View
        }.getOrNull() ?: return null
        cache[position] = view
        return view
    }

    private fun measureFullWidthItem(view: View, width: Int): Int {
        val lp = view.layoutParams
        val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val heightSpec = if (lp != null && lp.height > 0) {
            View.MeasureSpec.makeMeasureSpec(lp.height, View.MeasureSpec.EXACTLY)
        } else {
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        }
        view.measure(widthSpec, heightSpec)
        return view.measuredHeight.coerceAtLeast(0)
    }

    private fun attachMeasureAndLayoutChild(
        lm: Any,
        view: View,
        placed: LauncherCategory2DLayoutEngine.PlacedItem,
        rowGap: Int,
        scrollOffsetPx: Int,
        previousPositions: Map<String, Rect>?,
        handles: CategoryModeHandles,
    ) {
        handles.layoutMgrAddViewMethod!!.invoke(lm, view)

        val slotW = placed.width.coerceAtLeast(1)
        val slotH = placed.height.coerceAtLeast(1)
        var layoutBottomExtra = 0
        if (!placed.isGridCard) {
            measureFullWidthItem(view, slotW)
        } else if (placed.key.startsWith(LauncherCategoryContract.WIDGET_ROW_PREFIX)) {
            if (view is ViewGroup) {
                LauncherCategoryModeHook.syncWidgetSlotSize(view, placed.key, slotW, slotH)
            }
            view.measure(
                View.MeasureSpec.makeMeasureSpec(slotW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(slotH, View.MeasureSpec.EXACTLY),
            )
        } else {
            fitCategoryCardIntoSlot(view, slotH, rowGap, handles)
            layoutBottomExtra = rowGap
            view.measure(
                View.MeasureSpec.makeMeasureSpec(slotW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(slotH + rowGap, View.MeasureSpec.EXACTLY),
            )
        }

        val screenLeft = placed.left
        val screenTop = placed.top - scrollOffsetPx
        val screenRight = placed.right
        val screenBottom = placed.bottom - scrollOffsetPx + layoutBottomExtra

        handles.layoutMgrLayoutDecoratedMethod!!.invoke(
            lm,
            view,
            screenLeft,
            screenTop,
            screenRight,
            screenBottom,
        )

        val activeDrag = LauncherCategoryDragController.activeTypeId()
        if (placed.isGridCard && placed.key == activeDrag) {
            view.alpha = 0f
            view.animate().cancel()
            view.translationX = 0f
            view.translationY = 0f
        } else if (previousPositions != null && placed.isGridCard) {
            view.alpha = 1f
            val prev = previousPositions[placed.key]
            if (prev != null && (prev.left != screenLeft || prev.top != screenTop)) {
                view.animate().cancel()
                view.translationX = (prev.left - screenLeft).toFloat()
                view.translationY = (prev.top - screenTop).toFloat()
                view.animate()
                    .translationX(0f)
                    .translationY(0f)
                    .setDuration(PUSH_ANIM_DURATION_MS)
                    .setInterpolator(PUSH_INTERPOLATOR)
                    .start()
            } else {
                view.translationX = 0f
                view.translationY = 0f
            }
        } else {
            view.alpha = 1f
            view.translationX = 0f
            view.translationY = 0f
        }
    }

    private fun fitCategoryCardIntoSlot(
        cardView: View,
        slotH: Int,
        rowGap: Int,
        handles: CategoryModeHandles,
    ) {
        if (cardView is ViewGroup) {
            if (cardView.paddingTop != 0 || cardView.paddingBottom != 0) {
                cardView.setPadding(cardView.paddingLeft, 0, cardView.paddingRight, 0)
            }
            cardView.clipChildren = false
            cardView.clipToPadding = false
        }
        val iconContainer = findIconContainerChild(cardView, handles) ?: return
        val iconLp = iconContainer.layoutParams as? ViewGroup.MarginLayoutParams
        val iconMargins = (iconLp?.topMargin ?: 0) + (iconLp?.bottomMargin ?: 0)
        val availIconH = (slotH - iconMargins).coerceAtLeast(min(slotH, 1))
        LauncherCategoryCardLayoutHelper.setSlotMaxHeight(iconContainer, availIconH)

        if (handles.categoryTitleId != 0 && rowGap > 0) {
            val titleView = cardView.findViewById<View>(handles.categoryTitleId)
            if (titleView != null && titleView.visibility != View.GONE) {
                val density = cardView.resources.displayMetrics.density
                val topMargin = (rowGap * 0.14f).roundToInt().coerceAtLeast(0)
                val titleHeight = (rowGap - topMargin).coerceAtLeast(1)
                if (titleView is TextView) {
                    val textSizePx = (rowGap * 0.48f).coerceIn(9f * density, 13f * density)
                    titleView.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx)
                    titleView.maxLines = 1
                    titleView.ellipsize = TextUtils.TruncateAt.END
                    titleView.includeFontPadding = false
                    titleView.gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
                    if (titleView.paddingTop != 0 || titleView.paddingBottom != 0) {
                        titleView.setPadding(titleView.paddingLeft, 0, titleView.paddingRight, 0)
                    }
                }
                val lp = titleView.layoutParams as? ViewGroup.MarginLayoutParams
                if (lp != null &&
                    (lp.topMargin != topMargin || lp.bottomMargin != 0 || lp.height != titleHeight)
                ) {
                    lp.topMargin = topMargin
                    lp.bottomMargin = 0
                    lp.height = titleHeight
                    titleView.layoutParams = lp
                }
            }
        }
    }

    private fun findIconContainerChild(view: View, handles: CategoryModeHandles): View? {
        val iconBindClass = handles.categoryIconBindMethod?.declaringClass ?: return null
        if (iconBindClass.isInstance(view)) return view
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) {
            val child = view.getChildAt(i) ?: continue
            if (iconBindClass.isInstance(child)) return child
        }
        return null
    }
}
