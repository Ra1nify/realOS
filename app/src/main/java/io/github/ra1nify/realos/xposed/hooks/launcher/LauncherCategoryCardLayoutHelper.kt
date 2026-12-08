package io.github.ra1nify.realos.xposed.hooks.launcher

import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.lang.reflect.Method
import java.util.Collections
import io.github.ra1nify.realos.launcher.LauncherCategoryContract
import java.util.WeakHashMap

/**
 * Adapts category card slot count, measurement and child grid on the Combination page for
 * custom groups from 1x1 to 4x4. Official categories and 2x2 groups keep stock behavior.
 */
internal object LauncherCategoryCardLayoutHelper {

    private const val TAG = "RealOS-LauncherCardLayout"

    private data class CardSpan(val cols: Int, val rows: Int)

    @Volatile
    private var installed = false

    @Volatile
    var ready = false
        private set

    private val hostColumnCounts = Collections.synchronizedMap(WeakHashMap<Any, Int>())
    private val containerSpans = Collections.synchronizedMap(WeakHashMap<View, CardSpan>())
    private val containerChildSizes = Collections.synchronizedMap(WeakHashMap<View, Int>())
    private val stockMaxChildCounts = Collections.synchronizedMap(WeakHashMap<View, Int>())
    private val stackedChildren = Collections.synchronizedMap(WeakHashMap<View, View>())
    private val spareNormalChildren = Collections.synchronizedMap(WeakHashMap<View, MutableList<View>>())
    private val slotMaxHeights = Collections.synchronizedMap(WeakHashMap<View, Int>())

    private val setMeasuredDimensionMethod: Method? by lazy {
        runCatching {
            View::class.java.getDeclaredMethod(
                "setMeasuredDimension",
                Integer.TYPE,
                Integer.TYPE,
            ).apply { isAccessible = true }
        }.getOrNull()
    }

    fun install(module: XposedModule, handles: CategoryModeHandles) {
        if (installed) return
        val bindMethod = handles.categoryIconBindMethod
        val getColumnMethod = handles.categoryIconGetColumnMethod
        val getMaxChildMethod = handles.categoryIconGetMaxChildMethod
        val onMeasureMethod = handles.categoryIconOnMeasureMethod
        val onLayoutMethod = handles.categoryIconOnLayoutMethod
        val displayField = handles.categoryIconDisplayField
        val widthField = handles.categoryIconWidthField
        val needsBlurField = handles.categoryIconNeedsBlurField
        val oldItemField = handles.categoryIconOldItemField
        val dimenPadMethod = handles.categoryDimenFolderPaddingMethod
        val obtainChildMethod = handles.drawerPoolObtainPreviewChildMethod
        val itemTypeField = handles.categoryItemTypeField
        val setAppsPerRowMethod = handles.gridSetAppsPerRowMethod
        val setSpanCountMethod = handles.gridLayoutSetSpanCountMethod
        val adapterAppsField = handles.gridAdapterAppsField
        val getLayoutManagerMethod = handles.categoryGetLayoutManagerMethod
        val isCategoryPageField = handles.categoryPageField
        val spanCountMethod = handles.categorySpanCountMethod

        if (bindMethod == null || getColumnMethod == null || getMaxChildMethod == null ||
            onMeasureMethod == null || onLayoutMethod == null || displayField == null ||
            widthField == null || needsBlurField == null || oldItemField == null ||
            dimenPadMethod == null || obtainChildMethod == null || itemTypeField == null ||
            setMeasuredDimensionMethod == null ||
            setAppsPerRowMethod == null || setSpanCountMethod == null || adapterAppsField == null ||
            getLayoutManagerMethod == null || isCategoryPageField == null || spanCountMethod == null
        ) {
            module.log(Log.WARN, TAG, "fail closed: dynamic category card layout symbols unavailable")
            return
        }

        installed = true
        runCatching {
            module.hook(setAppsPerRowMethod).intercept { chain ->
                val result = chain.proceed()
                runCatching {
                    val apps = adapterAppsField.get(chain.thisObject) ?: return@runCatching
                    if (!isCategoryPageField.getBoolean(apps)) return@runCatching
                    val manager = getLayoutManagerMethod.invoke(chain.thisObject) ?: return@runCatching
                    val hostCols = spanCountMethod.invoke(manager) as? Int ?: return@runCatching
                    if (hostCols > 0) {
                        hostColumnCounts[manager] = hostCols
                        if (hostCols == 2) {
                            setSpanCountMethod.invoke(manager, 4)
                            invalidateSpanCache(manager, handles)
                        }
                    }
                }.onFailure {
                    Log.w(TAG, "Failed to scale category grid columns", it)
                }
                result
            }

            module.hook(bindMethod).intercept { chain ->
                val container = chain.thisObject as? ViewGroup
                val item = chain.args.getOrNull(1)
                if (container != null && item != null) {
                    runCatching {
                        prepareContainerForBind(container, item, handles)
                    }.onFailure {
                        Log.w(TAG, "Failed to prepare category container layout", it)
                    }
                }
                chain.proceed()
            }

            module.hook(getColumnMethod).intercept { chain ->
                val view = chain.thisObject as? View
                val spec = view?.let { containerSpans[it] }
                if (spec != null) {
                    spec.cols
                } else {
                    chain.proceed()
                }
            }

            module.hook(getMaxChildMethod).intercept { chain ->
                val view = chain.thisObject as? View
                val spec = view?.let { containerSpans[it] }
                if (spec != null) {
                    spec.cols * spec.rows
                } else {
                    chain.proceed()
                }
            }

            module.hook(onMeasureMethod).intercept { chain ->
                val result = chain.proceed()
                val container = chain.thisObject as? ViewGroup ?: return@intercept result
                val spec = containerSpans[container] ?: return@intercept result
                runCatching {
                    adjustMeasuredSize(container, spec, handles)
                }.onFailure {
                    Log.w(TAG, "Failed to adjust custom card measurement", it)
                }
                result
            }

            module.hook(onLayoutMethod).intercept { chain ->
                val container = chain.thisObject as? ViewGroup ?: return@intercept chain.proceed()
                val spec = containerSpans[container] ?: return@intercept chain.proceed()
                val left = chain.args.getOrNull(1) as? Int ?: return@intercept chain.proceed()
                val top = chain.args.getOrNull(2) as? Int ?: return@intercept chain.proceed()
                val right = chain.args.getOrNull(3) as? Int ?: return@intercept chain.proceed()
                val bottom = chain.args.getOrNull(4) as? Int ?: return@intercept chain.proceed()
                val laidOut = runCatching {
                    layoutCustomGrid(container, spec, left, top, right, bottom, handles)
                    true
                }.onFailure {
                    Log.w(TAG, "Failed to lay out custom card grid", it)
                }.getOrDefault(false)
                if (laidOut) null else chain.proceed()
            }

            ready = true
            module.log(Log.INFO, TAG, "Installed dynamic 1x1..4x4 custom card layout hooks")
        }.onFailure {
            installed = false
            ready = false
            module.log(Log.WARN, TAG, "fail closed: dynamic category card layout install failed", it)
        }
    }

    fun reset() {
        installed = false
        ready = false
        hostColumnCounts.clear()
        containerSpans.clear()
        containerChildSizes.clear()
        stockMaxChildCounts.clear()
        stackedChildren.clear()
        spareNormalChildren.clear()
        slotMaxHeights.clear()
    }

    /** Caps icon container height when a 2D grid allocates an exact slot height. */
    fun setSlotMaxHeight(iconContainer: View?, maxHeightPx: Int?) {
        if (iconContainer == null) return
        if (maxHeightPx == null || maxHeightPx <= 0) {
            slotMaxHeights.remove(iconContainer)
        } else {
            slotMaxHeights[iconContainer] = maxHeightPx
        }
    }

    fun recordHostColumns(layoutManager: Any, columns: Int) {
        if (columns > 0) {
            hostColumnCounts[layoutManager] = columns
        }
    }

    fun hostColumns(layoutManager: Any): Int? = hostColumnCounts[layoutManager]

    fun invalidateSpanCache(layoutManager: Any?, handles: CategoryModeHandles) {
        if (layoutManager == null) return
        val lookup = runCatching { handles.categorySpanLookupField?.get(layoutManager) }.getOrNull() ?: return
        runCatching {
            lookup.javaClass.getMethod("invalidateSpanIndexCache").invoke(lookup)
        }
    }

    private fun prepareContainerForBind(
        container: ViewGroup,
        item: Any,
        handles: CategoryModeHandles,
    ) {
        val display = handles.categoryIconDisplayField?.getInt(container) ?: return
        if (display != 1) return

        val enumType = handles.categoryItemTypeField?.get(item) as? String
        val desired = if (enumType != null && !enumType.startsWith(LauncherCategoryContract.WIDGET_ROW_PREFIX)) {
            val (sx, sy) = LauncherCategoryModeHook.groupSpan(enumType)
            if (sx != 2 || sy != 2) CardSpan(sx.coerceIn(1, 4), sy.coerceIn(1, 4)) else null
        } else {
            null
        }

        val prev = containerSpans[container]
        if (prev == null && !stockMaxChildCounts.containsKey(container)) {
            val stockMax = runCatching {
                handles.categoryIconGetMaxChildMethod?.invoke(container) as? Int
            }.getOrNull() ?: 4
            stockMaxChildCounts[container] = stockMax.coerceAtLeast(1)
        }
        if (prev == desired) return

        if (desired == null) {
            containerSpans.remove(container)
            containerChildSizes.remove(container)
        } else {
            containerSpans[container] = desired
        }

        val targetCount = if (desired == null) {
            stockMaxChildCounts[container] ?: 4
        } else {
            (desired.cols * desired.rows).coerceAtLeast(1)
        }

        reconcilePreviewChildren(container, targetCount, handles)
        // Clears mOldItem so a span-only change still rebinds icons.
        handles.categoryIconOldItemField?.set(container, null)
        handles.categoryIconNeedsBlurField?.setBoolean(container, true)
        container.requestLayout()
        container.invalidate()
    }

    private fun reconcilePreviewChildren(
        container: ViewGroup,
        targetCount: Int,
        handles: CategoryModeHandles,
    ) {
        val stackedClass = handles.categoryStackedTextViewClass
        var stacked = stackedChildren[container]
        if (stacked == null || stacked.parent !== container) {
            stacked = (0 until container.childCount)
                .mapNotNull { container.getChildAt(it) }
                .lastOrNull { child -> stackedClass?.isInstance(child) == true }
                ?: if (container.childCount > 0) container.getChildAt(container.childCount - 1) else null
            if (stacked != null) {
                stackedChildren[container] = stacked
            }
        }

        if (stacked != null) {
            stacked.tag = null
            val lastIdx = container.childCount - 1
            if (lastIdx >= 0 && container.getChildAt(lastIdx) !== stacked) {
                container.removeView(stacked)
                container.addView(stacked)
            }
        }

        val spares = spareNormalChildren.getOrPut(container) { ArrayList() }
        val obtainChild = handles.drawerPoolObtainPreviewChildMethod ?: return
        val hasStacked = stacked != null && stacked.parent === container
        val neededNormals = if (hasStacked) (targetCount - 1).coerceAtLeast(0) else targetCount

        fun currentNormalCount(): Int =
            if (hasStacked) (container.childCount - 1).coerceAtLeast(0) else container.childCount

        while (currentNormalCount() > neededNormals) {
            val idx = currentNormalCount() - 1
            val child = container.getChildAt(idx) ?: break
            child.clearAnimation()
            child.tag = null
            container.removeViewAt(idx)
            spares += child
        }

        while (currentNormalCount() < neededNormals) {
            val insertIndex = currentNormalCount()
            val reused = spares.removeLastOrNull()
                ?: runCatching {
                    obtainChild.invoke(null, container.context, container, false) as? View
                }.getOrNull()
                ?: break
            reused.tag = null
            reused.visibility = View.VISIBLE
            reused.alpha = 1f
            reused.scaleX = 1f
            reused.scaleY = 1f
            reused.translationX = 0f
            reused.translationY = 0f
            container.addView(reused, insertIndex)
        }
    }

    private fun adjustMeasuredSize(
        container: ViewGroup,
        spec: CardSpan,
        handles: CategoryModeHandles,
    ) {
        val iconWidth = handles.categoryIconWidthField?.getInt(container) ?: return
        if (iconWidth <= 0) return
        val widthPx = container.measuredWidth
        if (widthPx <= 0) return

        val isTablet = handles.categoryIconTabletLayoutField?.getBoolean(container) == true
        val catPad = (handles.categoryDimenFolderPaddingMethod?.invoke(null, container.resources) as? Int)
            ?: 0
        val bgWidth = if (isTablet) widthPx else (widthPx - catPad).coerceAtLeast(1)
        val naturalHeight = (iconWidth * spec.rows) + container.paddingTop + container.paddingBottom
        val slotCap = slotMaxHeights[container]
        val rowHeightLimit = if (slotCap != null && slotCap in 1 until naturalHeight) {
            ((slotCap - container.paddingTop - container.paddingBottom) / spec.rows.coerceAtLeast(1))
                .coerceAtLeast(1)
        } else {
            iconWidth
        }
        val rawChildSize = if (spec.cols == 1) {
            val minPad = minOf(container.paddingTop, container.paddingBottom).coerceAtLeast(0)
            minOf(iconWidth, (bgWidth - minPad).coerceAtLeast(1))
        } else {
            iconWidth
        }
        val childSize = minOf(rawChildSize, rowHeightLimit)
        containerChildSizes[container] = childSize

        val activeCount = minOf(spec.cols * spec.rows, container.childCount)
        if (childSize != iconWidth) {
            val exactSpec = View.MeasureSpec.makeMeasureSpec(childSize, View.MeasureSpec.EXACTLY)
            for (i in 0 until activeCount) {
                container.getChildAt(i)?.measure(exactSpec, exactSpec)
            }
        }

        val iconHeight = (childSize * spec.rows) + container.paddingTop + container.paddingBottom
        val targetHeight = if (slotCap != null && slotCap > 0) {
            slotCap
        } else if (spec.cols == 1 && spec.rows == 1) {
            maxOf(iconHeight, bgWidth)
        } else {
            iconHeight
        }
        setMeasuredDimensionMethod?.invoke(container, widthPx, targetHeight)
    }

    private fun layoutCustomGrid(
        container: ViewGroup,
        spec: CardSpan,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
        handles: CategoryModeHandles,
    ) {
        val iconWidth = handles.categoryIconWidthField?.getInt(container) ?: return
        if (iconWidth <= 0) return
        val childSize = containerChildSizes[container] ?: iconWidth
        val width = r - l
        val height = b - t
        if (width <= 0 || height <= 0) return

        val cols = spec.cols
        val maxChildren = minOf(cols * spec.rows, container.childCount)
        if (maxChildren <= 0) return

        val padStart = container.paddingStart
        val padEnd = container.paddingEnd
        val padTop = container.paddingTop
        val padBottom = container.paddingBottom
        val isTablet = handles.categoryIconTabletLayoutField?.getBoolean(container) == true
        val isRtl = container.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val catPad = (handles.categoryDimenFolderPaddingMethod?.invoke(null, container.resources) as? Int)
            ?: 0

        val bgLeft = if (isTablet) 0 else catPad / 2
        val bgRight = width - bgLeft
        val bgWidth = (bgRight - bgLeft).coerceAtLeast(1)

        val rowSlotH = ((height - padTop - padBottom) / spec.rows.coerceAtLeast(1)).coerceAtLeast(childSize)
        val rowYOffset = if (childSize < rowSlotH) (rowSlotH - childSize) / 2 else 0

        for (index in 0 until maxChildren) {
            val child = container.getChildAt(index) ?: continue
            val col = index % cols
            val row = index / cols

            val childLeft = when {
                cols == 1 -> bgLeft + (bgWidth - childSize) / 2
                else -> {
                    val innerLeft = bgLeft + padStart
                    val innerW = (bgWidth - padStart - padEnd).coerceAtLeast(cols * childSize)
                    val slotW = innerW.toFloat() / cols
                    val slotCenter = (slotW - childSize) / 2f
                    val offset = (col * slotW + slotCenter).toInt()
                    if (isRtl) {
                        bgRight - padEnd - childSize - offset
                    } else {
                        innerLeft + offset
                    }
                }
            }
            val childTop = padTop + (row * rowSlotH) + rowYOffset
            child.layout(childLeft, childTop, childLeft + childSize, childTop + childSize)
        }
    }
}
