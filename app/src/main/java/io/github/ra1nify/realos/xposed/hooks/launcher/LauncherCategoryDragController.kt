package io.github.ra1nify.realos.xposed.hooks.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.view.animation.DecelerateInterpolator
import android.widget.AdapterView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.PopupWindow
import android.widget.TextView
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.util.ModuleResources
import io.github.ra1nify.realos.util.RealOSLog as Log
import kotlin.math.abs

/**
 * Pure drag-and-drop controller for combination-page cards and widgets, plus shared COUI
 * popup menu helpers used by expanded folder and widget header menus.
 */
internal object LauncherCategoryDragController {

    private const val TAG = "RealOS-LauncherCategoryDrag"
    private const val WIDGET_ROW_PREFIX =
        io.github.ra1nify.realos.launcher.LauncherCategoryContract.WIDGET_ROW_PREFIX
    private const val SWAP_COOLDOWN_MS = 180L
    private const val DROP_SETTLE_DURATION_MS = 140L
    private const val EDGE_SCROLL_INTERVAL_MS = 16L
    private const val COUP_ITEM_TYPE_NORMAL = 0
    private const val COUP_ITEM_TYPE_DESTRUCTIVE = 1
    private const val COUP_ITEM_TYPE_HORIZONTAL = 4
    private val REMOVE_BAR_REST_TOP = Color.argb(0xCC, 0x1E, 0x20, 0x24)
    private val REMOVE_BAR_REST_BOTTOM = Color.argb(0x00, 0x1E, 0x20, 0x24)
    private val REMOVE_BAR_HOT_TOP = Color.argb(0xE6, 0xE5, 0x39, 0x35)
    private val REMOVE_BAR_HOT_BOTTOM = Color.argb(0x00, 0xE5, 0x39, 0x35)

    data class SizeOption(
        val spanX: Int,
        val spanY: Int,
        val selected: Boolean,
    )

    data class MenuAction(
        val label: String,
        val iconName: String? = null,
        val iconDrawable: Drawable? = null,
        val isDestructive: Boolean = false,
        val onClick: () -> Unit,
    )

    data class EditMenuSpec(
        val sizeOptions: List<SizeOption> = emptyList(),
        val onSelectSize: ((Int, Int) -> Unit)? = null,
        val actions: List<MenuAction> = emptyList(),
    )

    private class DragSession(
        val typeId: String,
        val removable: Boolean,
        val disallowItemParentIntercept: Boolean,
        val itemView: ViewGroup,
        val snapshotTarget: View,
        val recyclerView: ViewGroup,
        val items: MutableList<Any?>,
        val adapter: Any,
        val decorView: ViewGroup,
        val overlayRoot: FrameLayout,
        val dropPreviewView: View,
        val dragView: ImageView,
        val dragBitmap: Bitmap,
        val removeBar: FrameLayout?,
        val removeLabel: TextView?,
        val removeZoneTopPx: Int,
        val startRawX: Float,
        val startRawY: Float,
        val touchOffsetX: Float,
        val touchOffsetY: Float,
        val initialOrder: List<String>,
        val initialPositions: Map<String, LauncherCategory2DLayoutEngine.GridPos>,
        val handles: CategoryModeHandles,
        val notifyDataSetChanged: java.lang.reflect.Method?,
        val getChildAdapterPosition: java.lang.reflect.Method,
        val notifyItemMoved: java.lang.reflect.Method,
        val typeField: java.lang.reflect.Field,
        val viewTypeField: java.lang.reflect.Field,
        val onReorder: (List<String>, Map<String, LauncherCategory2DLayoutEngine.GridPos>) -> Unit,
        val onRemove: (String, Int) -> Unit,
    ) {
        val decorLocScratch = IntArray(2)
        val recyclerLocScratch = IntArray(2)
        var lastRawX = startRawX
        var lastRawY = startRawY
        var lastSwapAt = 0L
        var inRemoveZone = false
        var edgeScrollDelta = 0
        var finished = false
        var cleanedUp = false
    }

    @Volatile
    private var session: DragSession? = null

    @Volatile
    private var activeCouiPopup: PopupWindow? = null

    @Volatile
    private var settlingSession: DragSession? = null

    @Volatile
    private var couiMissingLogged = false

    private val edgeScrollTask = object : Runnable {
        override fun run() {
            val current = session ?: return
            if (current.finished || current.edgeScrollDelta == 0) return
            current.recyclerView.scrollBy(0, current.edgeScrollDelta)
            handleDragMove(current, current.lastRawX, current.lastRawY)
            current.overlayRoot.postDelayed(this, EDGE_SCROLL_INTERVAL_MS)
        }
    }

    fun isDragging(): Boolean = session?.finished == false

    fun activeTypeId(): String? = session?.takeIf { !it.finished }?.typeId

    fun dismissOpenMenu() {
        val popup = activeCouiPopup ?: return
        activeCouiPopup = null
        dismissCouiPopup(popup)
    }

    fun showStandaloneMenu(
        activity: Activity,
        anchor: View,
        actions: List<MenuAction>,
        handles: CategoryModeHandles,
    ): PopupWindow? {
        dismissOpenMenu()
        val spec = EditMenuSpec(actions = actions)
        val popup = showCouiPopupMenu(
            activity = activity,
            anchor = anchor,
            spec = spec,
            handles = handles,
            interactiveImmediately = true,
        )
        return popup
    }

    fun startDrag(
        activity: Activity,
        itemView: ViewGroup,
        snapshotTarget: View,
        typeId: String,
        removable: Boolean,
        rawX: Float,
        rawY: Float,
        items: MutableList<Any?>,
        adapter: Any,
        handles: CategoryModeHandles,
        disallowItemParentIntercept: Boolean = true,
        onReorder: (List<String>, Map<String, LauncherCategory2DLayoutEngine.GridPos>) -> Unit,
        onRemove: (String, Int) -> Unit,
    ): Boolean {
        if (activity.isFinishing || activity.isDestroyed || !itemView.isAttachedToWindow) {
            return false
        }
        session?.let { existing ->
            if (existing.finished || !existing.decorView.isAttachedToWindow || !existing.itemView.isAttachedToWindow) {
                forceClearSession(existing)
            } else {
                return false
            }
        }
        clearSettlingOverlay()
        dismissOpenMenu()
        val recyclerView = itemView.parent as? ViewGroup ?: return false
        val decorView = activity.window?.decorView as? ViewGroup ?: return false
        val typeField = handles.categoryItemTypeField ?: return false
        val viewTypeField = handles.categoryItemViewTypeField ?: return false
        val getChildAdapterPosition = runCatching {
            recyclerView.javaClass.getMethod("getChildAdapterPosition", View::class.java)
        }.getOrNull() ?: return false
        val notifyItemMoved = runCatching {
            adapter.javaClass.getMethod(
                "notifyItemMoved",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
        }.getOrNull() ?: return false
        val notifyDataSetChanged = runCatching {
            adapter.javaClass.getMethod("notifyDataSetChanged")
        }.getOrNull()
        LauncherCategory2DGridController.registerRecyclerView(recyclerView, adapter, handles)

        val bitmap = captureSnapshot(snapshotTarget, handles) ?: return false
        val decorLoc = IntArray(2)
        val targetLoc = IntArray(2)
        decorView.getLocationOnScreen(decorLoc)
        snapshotTarget.getLocationOnScreen(targetLoc)
        val initialX = (targetLoc[0] - decorLoc[0]).toFloat()
        val initialY = (targetLoc[1] - decorLoc[1]).toFloat()
        val touchOffsetX = rawX - targetLoc[0]
        val touchOffsetY = rawY - targetLoc[1]

        val density = activity.resources.displayMetrics.density
        val navBarHeight = navigationBarHeightPx(activity)
        val removeBarHeight = navBarHeight + (72 * density).toInt()
        val decorHeight = decorView.height.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.heightPixels
        val removeZoneTopPx = decorLoc[1] + decorHeight - removeBarHeight - (24 * density).toInt()

        val overlayRoot = FrameLayout(activity).apply {
            clipChildren = false
            clipToPadding = false
        }

        var removeBar: FrameLayout? = null
        var removeLabel: TextView? = null
        if (removable) {
            val label = TextView(activity).apply {
                text = ModuleResources.string(activity, R.string.launcher_category_remove)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                gravity = Gravity.CENTER
            }
            val bar = FrameLayout(activity).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.BOTTOM_TOP,
                    intArrayOf(REMOVE_BAR_REST_TOP, REMOVE_BAR_REST_BOTTOM),
                )
                setPadding(0, (12 * density).toInt(), 0, navBarHeight)
                alpha = 0f
                visibility = View.GONE
                addView(
                    label,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER,
                    ),
                )
            }
            overlayRoot.addView(
                bar,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    removeBarHeight,
                    Gravity.BOTTOM,
                ),
            )
            removeBar = bar
            removeLabel = label
        }

        val dropPreviewView = View(activity).apply {
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 18f * density
                setColor(Color.argb(0x1C, 0xFF, 0xFF, 0xFF))
                setStroke((1.5f * density).toInt().coerceAtLeast(1), Color.argb(0x55, 0xFF, 0xFF, 0xFF))
            }
        }
        overlayRoot.addView(
            dropPreviewView,
            FrameLayout.LayoutParams(snapshotTarget.width, snapshotTarget.height),
        )
        val dragView = ImageView(activity).apply {
            setImageBitmap(bitmap)
            x = initialX
            y = initialY
            scaleX = 1.04f
            scaleY = 1.04f
            alpha = 0.96f
        }
        overlayRoot.addView(
            dragView,
            FrameLayout.LayoutParams(snapshotTarget.width, snapshotTarget.height),
        )

        decorView.addView(
            overlayRoot,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        itemView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        itemView.setHasTransientState(true)
        itemView.alpha = 0f
        // Interception anchors on the item view; blocking the RecyclerView swallows MOVE/UP.
        val interceptAnchor: View = if (disallowItemParentIntercept) itemView else recyclerView
        setAncestorsDisallowIntercept(interceptAnchor, true)

        val initialOrder = extractUnifiedOrder(items, typeField, viewTypeField)
        val initialPositions = LauncherCategory2DGridController.currentPositions(recyclerView)
        val newSession = DragSession(
            typeId = typeId,
            removable = removable,
            disallowItemParentIntercept = disallowItemParentIntercept,
            itemView = itemView,
            snapshotTarget = snapshotTarget,
            recyclerView = recyclerView,
            items = items,
            adapter = adapter,
            decorView = decorView,
            overlayRoot = overlayRoot,
            dropPreviewView = dropPreviewView,
            dragView = dragView,
            dragBitmap = bitmap,
            removeBar = removeBar,
            removeLabel = removeLabel,
            removeZoneTopPx = removeZoneTopPx,
            startRawX = rawX,
            startRawY = rawY,
            touchOffsetX = touchOffsetX,
            touchOffsetY = touchOffsetY,
            initialOrder = initialOrder,
            initialPositions = initialPositions,
            handles = handles,
            notifyDataSetChanged = notifyDataSetChanged,
            getChildAdapterPosition = getChildAdapterPosition,
            notifyItemMoved = notifyItemMoved,
            typeField = typeField,
            viewTypeField = viewTypeField,
            onReorder = onReorder,
            onRemove = onRemove,
        )
        session = newSession
        removeBar?.let { bar ->
            bar.visibility = View.VISIBLE
            bar.animate().alpha(1f).setDuration(140L).start()
        }
        LauncherCategory2DGridController.beginFreeDrag(recyclerView)
        updateDropPreview(newSession)
        return true
    }

    fun onTouch(rawX: Float, rawY: Float, actionMasked: Int) {
        val current = session ?: return
        if (current.finished) return
        when (actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                handleDragMove(current, rawX, rawY)
            }
            MotionEvent.ACTION_UP -> finishDrag(current, cancelled = false)
            MotionEvent.ACTION_CANCEL -> finishDrag(current, cancelled = true)
        }
    }

    fun cancelActiveDrag(): Boolean {
        val current = session
        if (current != null && !current.finished) {
            finishDrag(current, cancelled = true)
            return true
        }
        clearSettlingOverlay()
        return false
    }

    fun reset() {
        dismissOpenMenu()
        clearSettlingOverlay()
        val current = session ?: return
        session = null
        current.finished = true
        current.overlayRoot.removeCallbacks(edgeScrollTask)
        LauncherCategory2DGridController.endFreeDrag(current.recyclerView, commit = false)
        cleanupDragVisuals(current)
    }

    private fun handleDragMove(current: DragSession, rawX: Float, rawY: Float) {
        current.lastRawX = rawX
        current.lastRawY = rawY

        val decorLoc = current.decorLocScratch
        current.decorView.getLocationOnScreen(decorLoc)
        current.dragView.x = rawX - current.touchOffsetX - decorLoc[0]
        current.dragView.y = rawY - current.touchOffsetY - decorLoc[1]

        val densityDrag = current.recyclerView.resources.displayMetrics.density
        val cardBottomScreenY = decorLoc[1] + current.dragView.y + current.dragView.height
        val inRemove = current.removable &&
            (rawY >= current.removeZoneTopPx || cardBottomScreenY >= current.removeZoneTopPx + 18f * densityDrag)
        if (inRemove != current.inRemoveZone) {
            current.inRemoveZone = inRemove
            updateRemoveZoneVisual(current, inRemove)
        }
        if (inRemove) {
            current.dropPreviewView.visibility = View.GONE
            updateEdgeScroll(current, 0)
            return
        }

        val recyclerLoc = current.recyclerLocScratch
        current.recyclerView.getLocationOnScreen(recyclerLoc)
        val localX = rawX - recyclerLoc[0]
        val localY = rawY - recyclerLoc[1]
        val recyclerHeight = current.recyclerView.height
        val density = current.recyclerView.resources.displayMetrics.density
        val scrollStep = (14 * density).toInt().coerceAtLeast(8)
        val nextScrollDelta = when {
            recyclerHeight <= 0 -> 0
            localY < recyclerHeight * 0.14f -> -scrollStep
            localY > recyclerHeight * 0.86f -> scrollStep
            else -> 0
        }
        updateEdgeScroll(current, nextScrollDelta)

        val now = SystemClock.uptimeMillis()
        if (handleDragMove2D(current, decorLoc, recyclerLoc, now)) return
        if (now - current.lastSwapAt < SWAP_COOLDOWN_MS) return
        val targetChild = findChildAt(current.recyclerView, localX, localY) ?: return
        if (targetChild === current.itemView) return
        val targetPos = runCatching {
            current.getChildAdapterPosition.invoke(current.recyclerView, targetChild) as? Int
        }.getOrNull() ?: return
        if (targetPos !in current.items.indices) return
        val targetItem = current.items[targetPos] ?: return
        val targetViewType = runCatching { current.viewTypeField.getInt(targetItem) }.getOrDefault(-1)
        if (targetViewType != 1) return
        val targetTypeId = runCatching { current.typeField.get(targetItem) as? String }.getOrNull()
            ?: return
        // Unified 1D fallback allows swapping across both widget rows and category cards.

        val fromPos = findPositionByTypeId(current.items, current.typeField, current.typeId)
        if (fromPos in current.items.indices && fromPos != targetPos) {
            val moved = current.items.removeAt(fromPos)
            current.items.add(targetPos, moved)
            runCatching { current.notifyItemMoved.invoke(current.adapter, fromPos, targetPos) }
            current.lastSwapAt = now
        }
    }

    private fun finishDrag(current: DragSession, cancelled: Boolean) {
        if (current.finished) return
        current.finished = true
        current.overlayRoot.removeCallbacks(edgeScrollTask)

        if (cancelled) {
            LauncherCategory2DGridController.endFreeDrag(current.recyclerView, commit = false)
            runCatching { current.notifyDataSetChanged?.invoke(current.adapter) }
            cleanupDragVisuals(current)
            if (session === current) session = null
            return
        }

        if (current.inRemoveZone && current.removable) {
            LauncherCategory2DGridController.endFreeDrag(current.recyclerView, commit = false)
            current.dropPreviewView.visibility = View.GONE
            val pos = findPositionByTypeId(current.items, current.typeField, current.typeId)
            cleanupDragVisuals(current)
            runCatching { current.onRemove(current.typeId, pos) }
                .onFailure { Log.w(TAG, "Failed to handle drag remove", it) }
            if (session === current) session = null
            return
        }

        current.dropPreviewView.visibility = View.GONE
        val finalOrder = extractUnifiedOrder(current.items, current.typeField, current.viewTypeField)
        val finalPositions = LauncherCategory2DGridController.endFreeDrag(
            current.recyclerView,
            commit = true,
        ).orEmpty()
        if (finalOrder != current.initialOrder ||
            (finalPositions.isNotEmpty() && finalPositions != current.initialPositions)
        ) {
            runCatching { current.onReorder(finalOrder, finalPositions) }
                .onFailure { Log.w(TAG, "Failed to persist widget order", it) }
        }

        val (targetX, targetY) = resolveLiveTargetScreenPosition(current)
        if (abs(current.dragView.x - targetX) < 2f && abs(current.dragView.y - targetY) < 2f) {
            cleanupDragVisuals(current)
            if (session === current) session = null
            return
        }
        settlingSession = current
        current.dragView.animate()
            .x(targetX)
            .y(targetY)
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(DROP_SETTLE_DURATION_MS)
            .setInterpolator(DecelerateInterpolator())
            .setListener(object : AnimatorListenerAdapter() {
                private fun finishDrop() {
                    if (settlingSession === current) {
                        settlingSession = null
                    }
                    cleanupDragVisuals(current)
                    if (session === current) session = null
                }

                override fun onAnimationEnd(animation: Animator) = finishDrop()
                override fun onAnimationCancel(animation: Animator) = finishDrop()
            })
            .start()
    }

    private fun showCouiPopupMenu(
        activity: Activity,
        anchor: View,
        spec: EditMenuSpec,
        handles: CategoryModeHandles,
        interactiveImmediately: Boolean = false,
    ): PopupWindow? {
        if (activity.isFinishing || activity.isDestroyed || !anchor.isAttachedToWindow) {
            return null
        }
        val popupClass = handles.couiPopupWindowClass
        val setItems = handles.couiPopupSetItemListMethod
        val setClick = handles.couiPopupSetItemClickMethod
        val showMethod = handles.couiPopupShowMethod
        val itemCtor = handles.couiPopupItemCtor
        val titleField = handles.couiPopupItemTitleField
        val checkedField = handles.couiPopupItemCheckedField
        val enabledField = handles.couiPopupItemEnabledField
        val typeField = handles.couiPopupItemTypeField
        val iconField = handles.couiPopupItemIconDrawableField
        if (popupClass == null || setItems == null || setClick == null || showMethod == null ||
            itemCtor == null || titleField == null || checkedField == null ||
            enabledField == null || typeField == null || iconField == null
        ) {
            if (!couiMissingLogged) {
                couiMissingLogged = true
                Log.w(TAG, "fail closed: COUI popup symbols unavailable")
            }
            return null
        }

        return runCatching {
            val themedContext = if (handles.categoryPopupThemeId != 0) {
                ContextThemeWrapper(activity, handles.categoryPopupThemeId)
            } else {
                activity
            }
            val popup = popupClass.getConstructor(Context::class.java)
                .newInstance(themedContext) as PopupWindow
            // Keep non-focusable and non-touchable during PRE_DRAG so the originating pointer stays
            // live if the user slides straight into drag mode.
            popup.isFocusable = interactiveImmediately
            popup.isTouchable = interactiveImmediately
            popup.isOutsideTouchable = true

            val items = ArrayList<Any>()
            val callbacks = ArrayList<() -> Unit>()

            if (spec.onSelectSize != null) {
                // COUI icon-only horizontal mode (title = null) supports up to 5 items cleanly.
                spec.sizeOptions.take(5).forEach { option ->
                    val item = itemCtor.newInstance(null, option.selected, true)
                    typeField.setInt(item, COUP_ITEM_TYPE_HORIZONTAL)
                    iconField.set(item, createSizeGridDrawable(themedContext, option.spanX, option.spanY))
                    items += item
                    callbacks += { spec.onSelectSize.invoke(option.spanX, option.spanY) }
                }
            }

            spec.actions.forEach { action ->
                val item = itemCtor.newInstance(action.label, false, true)
                typeField.setInt(
                    item,
                    if (action.isDestructive) COUP_ITEM_TYPE_DESTRUCTIVE else COUP_ITEM_TYPE_NORMAL,
                )
                (action.iconDrawable ?: resolveActionDrawable(themedContext, action.iconName))?.let { drawable ->
                    iconField.set(item, drawable)
                }
                items += item
                callbacks += action.onClick
            }

            if (items.isEmpty()) return null

            setItems.invoke(popup, items)
            setClick.invoke(
                popup,
                AdapterView.OnItemClickListener { _, _, position, _ ->
                    dismissCouiPopup(popup)
                    callbacks.getOrNull(position)?.invoke()
                },
            )
            popup.setOnDismissListener {
                if (activeCouiPopup === popup) activeCouiPopup = null
            }
            enablePopupSystemMaterial(popup, handles)
            activeCouiPopup = popup
            showMethod.invoke(popup, anchor)
            popup
        }.onFailure {
            Log.w(TAG, "Failed to show COUI edit popup", it)
        }.getOrNull()
    }

    private fun enablePopupSystemMaterial(popup: PopupWindow, handles: CategoryModeHandles) {
        val builderField = handles.couiRoundLayoutBlurBuilderField ?: return
        val enableMethod = handles.couiBlurBuilderEnableMethod ?: return
        val midEnd = handles.couiAnimLevelMidEnd ?: return
        handles.couiPopupContainerFields.forEach { containerField ->
            runCatching {
                val container = containerField.get(popup) ?: return@forEach
                val builder = builderField.get(container) ?: return@forEach
                enableMethod.invoke(builder, true, midEnd)
            }.onFailure {
                Log.w(TAG, "Failed to enable COUI popup system material", it)
            }
        }
    }

    private fun dismissCouiPopup(popup: PopupWindow?) {
        if (popup == null) return
        runCatching {
            if (popup.isShowing) popup.dismiss()
        }
    }

    private fun resolveActionDrawable(context: Context, resName: String?): Drawable? {
        if (resName.isNullOrBlank()) return null
        val id = context.resources.getIdentifier(resName, "drawable", context.packageName)
        if (id == 0) return null
        return runCatching { context.resources.getDrawable(id, context.theme)?.mutate() }.getOrNull()
    }

    /** Generates an alpha-mask grid icon tinted dynamically by COUI's popup item selector. */
    private fun createSizeGridDrawable(context: Context, spanX: Int, spanY: Int): Drawable =
        createLayoutGridDrawable(context, spanX, spanY, cols = 4, rows = 3)

    internal fun createLayoutGridDrawable(
        context: Context,
        spanX: Int,
        spanY: Int,
        cols: Int = 4,
        rows: Int = 4,
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val sizePx = (24 * density).toInt().coerceAtLeast(24)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val margin = 2.5f * density
        val gap = 1.6f * density
        val cellW = (sizePx - margin * 2f - gap * (cols - 1)) / cols
        val cellH = (sizePx - margin * 2f - gap * (rows - 1)) / rows
        val radius = 1.8f * density

        val inactivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(0x48, 0xFF, 0xFF, 0xFF)
            style = Paint.Style.FILL
        }
        val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        val activeCols = spanX.coerceIn(1, cols)
        val activeRows = spanY.coerceIn(1, rows)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val left = margin + c * (cellW + gap)
                val top = margin + r * (cellH + gap)
                val isInactiveCell = r >= activeRows || c >= activeCols
                if (isInactiveCell) {
                    canvas.drawRoundRect(
                        RectF(left, top, left + cellW, top + cellH),
                        radius,
                        radius,
                        inactivePaint,
                    )
                }
            }
        }
        val activeRight = margin + activeCols * cellW + (activeCols - 1) * gap
        val activeBottom = margin + activeRows * cellH + (activeRows - 1) * gap
        canvas.drawRoundRect(
            RectF(margin, margin, activeRight, activeBottom),
            radius * 1.4f,
            radius * 1.4f,
            activePaint,
        )
        return BitmapDrawable(context.resources, bitmap)
    }

    private fun forceClearSession(existing: DragSession) {
        if (session === existing) session = null
        existing.finished = true
        existing.overlayRoot.removeCallbacks(edgeScrollTask)
        LauncherCategory2DGridController.endFreeDrag(existing.recyclerView, commit = false)
        existing.dragView.animate().setListener(null).cancel()
        cleanupDragVisuals(existing)
    }

    private fun clearSettlingOverlay() {
        val settling = settlingSession ?: return
        settlingSession = null
        settling.dragView.animate().setListener(null).cancel()
        cleanupDragVisuals(settling)
    }

    private fun setAncestorsDisallowIntercept(view: View, disallow: Boolean) {
        var parent: ViewParent? = view.parent
        while (parent != null) {
            parent.requestDisallowInterceptTouchEvent(disallow)
            parent = parent.parent
        }
    }

    private fun cleanupDragVisuals(current: DragSession) {
        if (current.cleanedUp) return
        current.cleanedUp = true
        runCatching {
            val interceptAnchor: View =
                if (current.disallowItemParentIntercept) current.itemView else current.recyclerView
            setAncestorsDisallowIntercept(interceptAnchor, false)
            current.itemView.alpha = 1f
            current.itemView.setHasTransientState(false)
            revealDraggedChildren(current)
            current.dropPreviewView.visibility = View.GONE
            current.overlayRoot.visibility = View.GONE
            current.overlayRoot.removeView(current.dropPreviewView)
            current.dragView.animate().setListener(null).cancel()
            current.overlayRoot.removeView(current.dragView)
            if (current.decorView.isInLayout) {
                current.decorView.post {
                    runCatching { current.decorView.removeView(current.overlayRoot) }
                }
            } else {
                current.decorView.removeView(current.overlayRoot)
            }
            if (!current.dragBitmap.isRecycled) current.dragBitmap.recycle()
        }
    }

    private fun updateRemoveZoneVisual(current: DragSession, active: Boolean) {
        val bar = current.removeBar ?: return
        val label = current.removeLabel
        bar.background = GradientDrawable(
            GradientDrawable.Orientation.BOTTOM_TOP,
            if (active) {
                intArrayOf(REMOVE_BAR_HOT_TOP, REMOVE_BAR_HOT_BOTTOM)
            } else {
                intArrayOf(REMOVE_BAR_REST_TOP, REMOVE_BAR_REST_BOTTOM)
            },
        )
        if (active) {
            bar.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            label?.animate()?.scaleX(1.18f)?.scaleY(1.18f)?.setDuration(110L)?.start()
            current.dragView.animate().scaleX(0.84f).scaleY(0.84f).alpha(0.72f).setDuration(110L).start()
        } else {
            label?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(110L)?.start()
            current.dragView.animate().scaleX(1.03f).scaleY(1.03f).alpha(0.94f).setDuration(110L).start()
        }
    }

    private fun updateEdgeScroll(current: DragSession, delta: Int) {
        val wasActive = current.edgeScrollDelta != 0
        current.edgeScrollDelta = delta
        if (delta != 0 && !wasActive) {
            current.overlayRoot.postDelayed(edgeScrollTask, EDGE_SCROLL_INTERVAL_MS)
        } else if (delta == 0 && wasActive) {
            current.overlayRoot.removeCallbacks(edgeScrollTask)
        }
    }

    @Volatile
    private var cachedCategoryCornerRadius: Float? = null

    private fun resolveCategoryCornerRadius(container: View): Float {
        cachedCategoryCornerRadius?.let { return it }
        val res = container.resources
        val resId = res.getIdentifier("category_bg_radius_corner", "dimen", container.context.packageName)
        val radius = if (resId != 0) {
            runCatching { res.getDimension(resId) }.getOrNull()
        } else {
            null
        } ?: (20f * res.displayMetrics.density)
        cachedCategoryCornerRadius = radius
        return radius
    }

    private fun captureSnapshot(view: View, handles: CategoryModeHandles): Bitmap? {
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return null
        val iconBindClass = handles.categoryIconBindMethod?.declaringClass
        return runCatching {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmap ->
                val canvas = Canvas(bitmap)
                if (view is ViewGroup && iconBindClass != null &&
                    (0 until view.childCount).any { iconBindClass.isInstance(view.getChildAt(it)) }
                ) {
                    view.background?.draw(canvas)
                    val clipPath = Path()
                    for (i in 0 until view.childCount) {
                        val child = view.getChildAt(i) ?: continue
                        if (child.visibility != View.VISIBLE || child.width <= 0 || child.height <= 0) {
                            continue
                        }
                        val save = canvas.save()
                        canvas.translate(child.left.toFloat(), child.top.toFloat())
                        if (iconBindClass.isInstance(child)) {
                            val isTablet = runCatching {
                                handles.categoryIconTabletLayoutField?.getBoolean(child) == true
                            }.getOrDefault(false)
                            val catPad = runCatching {
                                handles.categoryDimenFolderPaddingMethod?.invoke(null, child.resources) as? Int
                            }.getOrNull() ?: 0
                            val insetX = if (isTablet) 0f else catPad / 2f
                            val cardRect = RectF(
                                insetX,
                                0f,
                                (child.width - insetX).coerceAtLeast(insetX + 1f),
                                child.height.toFloat(),
                            )
                            val radius = resolveCategoryCornerRadius(child)
                            clipPath.reset()
                            clipPath.addRoundRect(cardRect, radius, radius, Path.Direction.CW)
                            canvas.clipPath(clipPath)
                        }
                        child.draw(canvas)
                        canvas.restoreToCount(save)
                    }
                } else {
                    view.draw(canvas)
                }
            }
        }.getOrNull()
    }

    private fun navigationBarHeightPx(activity: Activity): Int {
        val insets = activity.window?.decorView?.rootWindowInsets
            ?: return (48 * activity.resources.displayMetrics.density).toInt()
        return insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
    }

    private fun findChildAt(parent: ViewGroup, x: Float, y: Float): View? {
        for (index in parent.childCount - 1 downTo 0) {
            val child = parent.getChildAt(index)
            if (child.visibility == View.VISIBLE &&
                x >= child.left && x <= child.right &&
                y >= child.top && y <= child.bottom
            ) {
                return child
            }
        }
        return null
    }

    private fun findPositionByTypeId(
        items: List<Any?>,
        typeField: java.lang.reflect.Field,
        typeId: String,
    ): Int = items.indexOfFirst { item ->
        item != null && runCatching { typeField.get(item) == typeId }.getOrDefault(false)
    }

    private fun handleDragMove2D(
        current: DragSession,
        decorLoc: IntArray,
        recyclerLoc: IntArray,
        now: Long,
    ): Boolean {
        if (!LauncherCategory2DGridController.isActiveForRecyclerView(current.recyclerView)) {
            return false
        }
        if (now - current.lastSwapAt >= 90L) {
            val dragLeftLocalX = (decorLoc[0] + current.dragView.x) - recyclerLoc[0]
            val dragTopLocalY = (decorLoc[1] + current.dragView.y) - recyclerLoc[1]
            val freeResult = LauncherCategory2DGridController.updateFreeDragTarget(
                recyclerView = current.recyclerView,
                draggedKey = current.typeId,
                dragLeftLocalX = dragLeftLocalX,
                dragTopLocalY = dragTopLocalY,
            )
            if (freeResult != null) {
                applyGridOrderToItems(
                    current.items,
                    freeResult.orderedKeys,
                    current.typeField,
                    current.viewTypeField,
                )
                LauncherCategory2DGridController.snapshotForAnimatedRelayout(
                    current.recyclerView,
                    current.items,
                    current.handles,
                )
                runCatching { current.notifyDataSetChanged?.invoke(current.adapter) }
                current.lastSwapAt = now
            }
        }
        updateDropPreview(current)
        return true
    }

    private fun updateDropPreview(current: DragSession) {
        if (!LauncherCategory2DGridController.isActiveForRecyclerView(current.recyclerView)) {
            current.dropPreviewView.visibility = View.GONE
            return
        }
        val placedRect = LauncherCategory2DGridController.findPlacedRectInRecycler(
            current.recyclerView,
            current.typeId,
        )
        if (placedRect == null || placedRect.width() <= 0 || placedRect.height() <= 0) {
            current.dropPreviewView.visibility = View.GONE
            return
        }
        val decorLoc = current.decorLocScratch
        val recyclerLoc = current.recyclerLocScratch
        current.decorView.getLocationOnScreen(decorLoc)
        current.recyclerView.getLocationOnScreen(recyclerLoc)
        val x = (recyclerLoc[0] - decorLoc[0] + placedRect.left).toFloat()
        val y = (recyclerLoc[1] - decorLoc[1] + placedRect.top).toFloat()
        val lp = current.dropPreviewView.layoutParams
        if (lp != null && (lp.width != placedRect.width() || lp.height != placedRect.height())) {
            lp.width = placedRect.width()
            lp.height = placedRect.height()
            current.dropPreviewView.layoutParams = lp
        }
        current.dropPreviewView.x = x
        current.dropPreviewView.y = y
        if (current.dropPreviewView.visibility != View.VISIBLE) {
            current.dropPreviewView.visibility = View.VISIBLE
        }
    }

    private fun resolveLiveTargetScreenPosition(current: DragSession): Pair<Float, Float> {
        val decorLoc = IntArray(2)
        current.decorView.getLocationOnScreen(decorLoc)
        if (LauncherCategory2DGridController.isActiveForRecyclerView(current.recyclerView)) {
            val placed = LauncherCategory2DGridController.findPlacedRectInRecycler(
                current.recyclerView,
                current.typeId,
            )
            if (placed != null) {
                val recyclerLoc = IntArray(2)
                current.recyclerView.getLocationOnScreen(recyclerLoc)
                return (recyclerLoc[0] - decorLoc[0] + placed.left).toFloat() to
                    (recyclerLoc[1] - decorLoc[1] + placed.top).toFloat()
            }
        }
        val targetPos = findPositionByTypeId(current.items, current.typeField, current.typeId)
        for (i in 0 until current.recyclerView.childCount) {
            val child = current.recyclerView.getChildAt(i) ?: continue
            val childPos = runCatching {
                current.getChildAdapterPosition.invoke(current.recyclerView, child) as? Int
            }.getOrNull()
            if (childPos == targetPos) {
                val childLoc = IntArray(2)
                child.getLocationOnScreen(childLoc)
                return (childLoc[0] - decorLoc[0]).toFloat() to (childLoc[1] - decorLoc[1]).toFloat()
            }
        }
        val targetLoc = IntArray(2)
        current.snapshotTarget.getLocationOnScreen(targetLoc)
        return (targetLoc[0] - decorLoc[0]).toFloat() to (targetLoc[1] - decorLoc[1]).toFloat()
    }

    private fun revealDraggedChildren(current: DragSession) {
        val targetPos = findPositionByTypeId(current.items, current.typeField, current.typeId)
        for (i in 0 until current.recyclerView.childCount) {
            val child = current.recyclerView.getChildAt(i) ?: continue
            val childPos = runCatching {
                current.getChildAdapterPosition.invoke(current.recyclerView, child) as? Int
            }.getOrNull()
            if (childPos == targetPos) {
                child.alpha = 1f
            }
        }
    }

    private fun applyGridOrderToItems(
        items: MutableList<Any?>,
        orderedKeys: List<String>,
        typeField: java.lang.reflect.Field,
        viewTypeField: java.lang.reflect.Field,
    ): Boolean {
        val slotIndices = ArrayList<Int>(orderedKeys.size)
        val byKey = HashMap<String, Any>(orderedKeys.size)
        items.forEachIndexed { index, item ->
            if (item == null) return@forEachIndexed
            val vt = runCatching { viewTypeField.getInt(item) }.getOrDefault(-1)
            val key = runCatching { typeField.get(item) as? String }.getOrNull()
            if (vt == 1 && !key.isNullOrBlank()) {
                slotIndices += index
                byKey[key] = item
            }
        }
        if (slotIndices.size != orderedKeys.size) return false
        var changed = false
        for (i in orderedKeys.indices) {
            val item = byKey[orderedKeys[i]] ?: return false
            val slot = slotIndices[i]
            if (items[slot] !== item) {
                items[slot] = item
                changed = true
            }
        }
        return changed
    }

    private fun extractUnifiedOrder(
        items: List<Any?>,
        typeField: java.lang.reflect.Field,
        viewTypeField: java.lang.reflect.Field,
    ): List<String> = items.mapNotNull { item ->
        if (item == null) return@mapNotNull null
        val viewType = runCatching { viewTypeField.getInt(item) }.getOrDefault(-1)
        if (viewType != 1) return@mapNotNull null
        runCatching { typeField.get(item) as? String }.getOrNull()?.takeIf { it.isNotBlank() }
    }

}
