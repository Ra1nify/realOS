package io.github.ra1nify.realos.xposed.hooks.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.util.ModuleResources
import io.github.ra1nify.realos.util.RealOSLog as Log

/**
 * Full-screen zoom-and-blur secondary page for combination-mode widgets.
 *
 * Mounts inside Launcher's DragLayer, reuses the host's native folder Gaussian blur when
 * available, places the header/three-dot menu inside the top padding breathing room above the
 * widget (matching stock CategoryFolder) so no widget controls are occluded, and dynamically fits
 * the widget's span ratio to the maximum unclipped viewport across portrait and landscape.
 */
internal object LauncherWidgetExpandController {

    private const val TAG = "RealOS-LauncherWidgetExpand"
    private const val PLACEHOLDER_TAG = "realos.widget.expand.placeholder"
    private const val HOST_MORE_ICON_NAME = "coui_toolbar_menu_icon_more"
    private const val OPEN_DURATION_MS = 240L
    private const val CLOSE_DURATION_MS = 190L
    private val SPRING_EASE = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    data class ExpandSpec(
        val activity: Activity,
        val typeId: String,
        val title: String,
        val spanX: Int,
        val spanY: Int,
        val anchorWrapper: ViewGroup,
        val contentView: View,
        val isLiveHostView: Boolean,
        val recyclerView: ViewGroup?,
        val handles: CategoryModeHandles,
        val onResize: (newSpanX: Int, newSpanY: Int) -> Unit,
        val onConfigure: (() -> Unit)?,
        val onOpenApp: (() -> Unit)?,
        val onRemove: () -> Unit,
        val onRestoreContent: (contentView: View, resized: Boolean) -> Unit,
    )

    private data class FittedLayout(
        val fitW: Int,
        val fitH: Int,
        val widgetTop: Int,
        val headerW: Int,
        val headerH: Int,
        val headerTop: Int,
    )

    private class ActiveOverlay(
        val spec: ExpandSpec,
        val hostLayer: ViewGroup,
        val rootView: FrameLayout,
        val headerRow: LinearLayout,
        val widgetBox: FrameLayout,
        val moreButton: ImageButton,
        val placeholderView: ImageView?,
        val placeholderBitmap: Bitmap?,
        val appsView: Any?,
        val usedNativeBlur: Boolean,
        var currentSpanX: Int,
        var currentSpanY: Int,
        var currentLayout: FittedLayout,
        var resized: Boolean = false,
        var removed: Boolean = false,
        var closing: Boolean = false,
        var cleanedUp: Boolean = false,
    )

    @Volatile
    private var active: ActiveOverlay? = null

    fun isOpen(): Boolean = active?.cleanedUp == false

    fun activeTypeId(): String? = active?.takeIf { !it.cleanedUp }?.spec?.typeId

    fun open(spec: ExpandSpec): Boolean {
        if (spec.activity.isFinishing || spec.activity.isDestroyed) return false
        if (!spec.anchorWrapper.isAttachedToWindow) return false
        if (LauncherCategoryDragController.isDragging()) return false
        dismissImmediate()

        val hostLayer = resolveHostLayer(spec.activity, spec.handles) ?: return false
        val hostW = hostLayer.width.takeIf { it > 0 }
            ?: spec.activity.resources.displayMetrics.widthPixels
        val hostH = hostLayer.height.takeIf { it > 0 }
            ?: spec.activity.resources.displayMetrics.heightPixels
        if (hostW <= 0 || hostH <= 0) return false

        val hostLoc = IntArray(2)
        val anchorLoc = IntArray(2)
        hostLayer.getLocationOnScreen(hostLoc)
        spec.anchorWrapper.getLocationOnScreen(anchorLoc)
        val originRect = Rect(
            anchorLoc[0] - hostLoc[0],
            anchorLoc[1] - hostLoc[1],
            anchorLoc[0] - hostLoc[0] + spec.anchorWrapper.width,
            anchorLoc[1] - hostLoc[1] + spec.anchorWrapper.height,
        )

        val density = spec.activity.resources.displayMetrics.density
        val insets = resolveSystemInsets(hostLayer, spec.activity)
        val unitCell = LauncherCategory2DGridController.unitCellSize(spec.recyclerView)
        val fitted = computeFittedLayout(
            containerW = hostW,
            containerH = hostH,
            insets = insets,
            density = density,
            spanX = spec.spanX,
            spanY = spec.spanY,
            unitCell = unitCell,
            fallbackW = spec.contentView.width.takeIf { it > 0 } ?: spec.anchorWrapper.width,
            fallbackH = spec.contentView.height.takeIf { it > 0 } ?: spec.anchorWrapper.height,
        )

        val placeholderBitmap = captureSnapshot(spec.anchorWrapper)
        val placeholderView = if (placeholderBitmap != null) {
            ImageView(spec.anchorWrapper.context).apply {
                tag = PLACEHOLDER_TAG
                setImageBitmap(placeholderBitmap)
                scaleType = ImageView.ScaleType.FIT_XY
            }
        } else {
            null
        }

        (spec.contentView.parent as? ViewGroup)?.removeView(spec.contentView)
        if (placeholderView != null) {
            spec.anchorWrapper.addView(
                placeholderView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        val appsView = runCatching { spec.handles.appsViewMethod?.invoke(spec.activity) }.getOrNull()
        val usedNativeBlur = if (appsView != null && spec.handles.allAppsShowFolderBlurMethod != null) {
            runCatching {
                spec.handles.allAppsShowFolderBlurMethod.invoke(appsView)
                true
            }.getOrDefault(false)
        } else {
            false
        }

        val scrimColor = if (usedNativeBlur) {
            Color.argb(0x28, 0, 0, 0)
        } else {
            Color.argb(0xB8, 0, 0, 0)
        }
        val buttonSizePx = (36 * density).toInt().coerceAtLeast(36)

        val rootView = object : FrameLayout(spec.activity) {
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                if (oldw > 0 && oldh > 0 && (w != oldw || h != oldh)) {
                    post { dismissImmediate() }
                }
            }
        }.apply {
            setBackgroundColor(scrimColor)
            alpha = 0f
            isClickable = true
            isFocusable = true
            clipChildren = false
            clipToPadding = false
            setPadding(insets.left, insets.top, insets.right, insets.bottom)
            setOnClickListener { close(animate = true) }
        }

        val titleView = TextView(spec.activity).apply {
            text = spec.title
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setShadowLayer(4f * density, 0f, 1f * density, Color.argb(0x55, 0, 0, 0))
        }

        val moreButton = ImageButton(spec.activity).apply {
            setImageDrawable(resolveMoreDrawable(spec.activity, Color.WHITE, density))
            scaleType = ImageView.ScaleType.CENTER
            background = null
            contentDescription = ModuleResources.string(
                spec.activity,
                R.string.launcher_category_menu_description,
            )
        }

        val headerRow = LinearLayout(spec.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            alpha = 0f
            addView(
                titleView,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    marginEnd = (8 * density).toInt()
                },
            )
            addView(
                moreButton,
                LinearLayout.LayoutParams(buttonSizePx, buttonSizePx),
            )
        }

        val widgetBox = FrameLayout(spec.activity).apply {
            isClickable = true
            clipChildren = false
            clipToPadding = false
            addView(
                spec.contentView,
                FrameLayout.LayoutParams(fitted.fitW, fitted.fitH, Gravity.CENTER),
            )
        }

        rootView.addView(
            headerRow,
            FrameLayout.LayoutParams(fitted.headerW, fitted.headerH, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = fitted.headerTop
            },
        )
        rootView.addView(
            widgetBox,
            FrameLayout.LayoutParams(fitted.fitW, fitted.fitH, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = fitted.widgetTop
            },
        )

        val overlay = ActiveOverlay(
            spec = spec,
            hostLayer = hostLayer,
            rootView = rootView,
            headerRow = headerRow,
            widgetBox = widgetBox,
            moreButton = moreButton,
            placeholderView = placeholderView,
            placeholderBitmap = placeholderBitmap,
            appsView = appsView,
            usedNativeBlur = usedNativeBlur,
            currentSpanX = spec.spanX,
            currentSpanY = spec.spanY,
            currentLayout = fitted,
        )
        active = overlay

        moreButton.setOnClickListener { btn ->
            showWidgetHeaderMenu(overlay, btn)
        }

        if (spec.isLiveHostView) {
            LauncherCategoryModeHook.syncExpandedWidgetSize(spec.typeId, fitted.fitW, fitted.fitH)
        } else {
            syncStaticContentSize(spec.contentView, fitted.fitW, fitted.fitH)
        }

        hostLayer.addView(
            rootView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val startScaleX = if (fitted.fitW > 0 && originRect.width() > 0) {
            (originRect.width().toFloat() / fitted.fitW).coerceIn(0.25f, 1.2f)
        } else {
            0.85f
        }
        val startScaleY = if (fitted.fitH > 0 && originRect.height() > 0) {
            (originRect.height().toFloat() / fitted.fitH).coerceIn(0.25f, 1.2f)
        } else {
            0.85f
        }
        val targetCenterX = insets.left + (hostW - insets.left - insets.right) * 0.5f
        val targetCenterY = insets.top + fitted.widgetTop + fitted.fitH * 0.5f
        val startDx = if (originRect.width() > 0) originRect.exactCenterX() - targetCenterX else 0f
        val startDy = if (originRect.height() > 0) originRect.exactCenterY() - targetCenterY else 0f

        widgetBox.scaleX = startScaleX
        widgetBox.scaleY = startScaleY
        widgetBox.translationX = startDx
        widgetBox.translationY = startDy

        rootView.animate()
            .alpha(1f)
            .setDuration(OPEN_DURATION_MS)
            .setInterpolator(SPRING_EASE)
            .start()
        widgetBox.animate()
            .scaleX(1f)
            .scaleY(1f)
            .translationX(0f)
            .translationY(0f)
            .setDuration(OPEN_DURATION_MS)
            .setInterpolator(SPRING_EASE)
            .start()
        headerRow.animate()
            .alpha(1f)
            .setDuration(OPEN_DURATION_MS)
            .setInterpolator(SPRING_EASE)
            .start()
        return true
    }

    fun close(animate: Boolean = true): Boolean {
        val current = active ?: return false
        if (current.cleanedUp) {
            active = null
            return false
        }
        if (current.closing) return true
        current.closing = true
        LauncherCategoryDragController.dismissOpenMenu()
        LauncherCategoryLayoutPanel.dismiss()

        // Second parameter of hideGaussianBlurViewForFolder is isQuitAllApp (must be false while
        // staying in AllApps so BackgroundAnimationManager restores blur and mAllAppsContent).
        if (current.usedNativeBlur && current.appsView != null) {
            runCatching {
                current.spec.handles.allAppsHideFolderBlurMethod?.invoke(
                    current.appsView,
                    current.spec.anchorWrapper,
                    false,
                )
            }
        }

        if (!animate || !current.rootView.isAttachedToWindow) {
            finalizeClose(current)
            return true
        }

        val targetRect = resolveCloseTargetRect(current)
        val insets = resolveSystemInsets(current.hostLayer, current.spec.activity)
        val hostW = current.hostLayer.width.coerceAtLeast(1)
        val fitted = current.currentLayout
        val targetCenterX = insets.left + (hostW - insets.left - insets.right) * 0.5f
        val targetCenterY = insets.top + fitted.widgetTop + fitted.fitH * 0.5f

        val endScaleX: Float
        val endScaleY: Float
        val endDx: Float
        val endDy: Float
        if (targetRect != null && targetRect.width() > 0 && targetRect.height() > 0 &&
            fitted.fitW > 0 && fitted.fitH > 0
        ) {
            endScaleX = (targetRect.width().toFloat() / fitted.fitW).coerceIn(0.25f, 1.2f)
            endScaleY = (targetRect.height().toFloat() / fitted.fitH).coerceIn(0.25f, 1.2f)
            endDx = targetRect.exactCenterX() - targetCenterX
            endDy = targetRect.exactCenterY() - targetCenterY
        } else {
            endScaleX = 0.90f
            endScaleY = 0.90f
            endDx = 0f
            endDy = 0f
        }

        current.headerRow.animate()
            .alpha(0f)
            .setDuration(CLOSE_DURATION_MS / 2)
            .start()
        current.widgetBox.animate()
            .scaleX(endScaleX)
            .scaleY(endScaleY)
            .translationX(endDx)
            .translationY(endDy)
            .setDuration(CLOSE_DURATION_MS)
            .setInterpolator(SPRING_EASE)
            .start()
        current.rootView.animate()
            .alpha(0f)
            .setDuration(CLOSE_DURATION_MS)
            .setInterpolator(SPRING_EASE)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = finalizeClose(current)
                override fun onAnimationCancel(animation: Animator) = finalizeClose(current)
            })
            .start()
        return true
    }

    fun dismissImmediate() {
        val current = active ?: return
        if (current.cleanedUp) {
            active = null
            return
        }
        current.closing = true
        LauncherCategoryDragController.dismissOpenMenu()
        LauncherCategoryLayoutPanel.dismiss()
        if (current.usedNativeBlur && current.appsView != null) {
            runCatching {
                current.spec.handles.allAppsHideFolderBlurMethod?.invoke(
                    current.appsView,
                    current.spec.anchorWrapper,
                    false,
                )
            }
        }
        finalizeClose(current)
    }

    fun reset() {
        dismissImmediate()
    }

    private fun finalizeClose(current: ActiveOverlay) {
        if (current.cleanedUp) return
        current.cleanedUp = true
        if (active === current) active = null
        runCatching {
            current.rootView.animate().setListener(null).cancel()
            current.widgetBox.animate().setListener(null).cancel()
            current.headerRow.animate().setListener(null).cancel()
            current.rootView.visibility = View.GONE
            current.widgetBox.removeView(current.spec.contentView)
            if (current.hostLayer.isInLayout) {
                current.hostLayer.post {
                    runCatching { current.hostLayer.removeView(current.rootView) }
                }
            } else {
                current.hostLayer.removeView(current.rootView)
            }
            current.placeholderView?.let { ph ->
                (ph.parent as? ViewGroup)?.removeView(ph)
            }
            if (current.placeholderBitmap != null && !current.placeholderBitmap.isRecycled) {
                current.placeholderBitmap.recycle()
            }
            if (!current.removed) {
                val restored = current.spec.contentView
                restored.visibility = View.VISIBLE
                restored.alpha = 1f
                restored.scaleX = 1f
                restored.scaleY = 1f
                restored.translationX = 0f
                restored.translationY = 0f
                current.spec.onRestoreContent(restored, current.resized)
            }
        }.onFailure {
            Log.w(TAG, "Failed to finalize widget expand overlay", it)
        }
    }

    private fun showWidgetHeaderMenu(overlay: ActiveOverlay, anchor: View) {
        val activity = overlay.spec.activity
        val handles = overlay.spec.handles
        val actions = ArrayList<LauncherCategoryDragController.MenuAction>()

        actions += LauncherCategoryDragController.MenuAction(
            label = ModuleResources.string(
                activity,
                R.string.launcher_category_layout_size,
                overlay.currentSpanX,
                overlay.currentSpanY,
            ),
            iconDrawable = LauncherCategoryDragController.createLayoutGridDrawable(
                activity,
                overlay.currentSpanX,
                overlay.currentSpanY,
            ),
            onClick = {
                LauncherCategoryLayoutPanel.show(
                    activity = activity,
                    anchor = anchor,
                    initialSpanX = overlay.currentSpanX,
                    initialSpanY = overlay.currentSpanY,
                    handles = handles,
                ) { newX, newY ->
                    applyExpandedResize(overlay, newX, newY)
                }
            },
        )

        overlay.spec.onConfigure?.let { configure ->
            actions += LauncherCategoryDragController.MenuAction(
                label = ModuleResources.string(activity, R.string.launcher_widget_configure),
                iconName = "popup_item_setting",
                onClick = {
                    dismissImmediate()
                    configure()
                },
            )
        }

        overlay.spec.onOpenApp?.let { openApp ->
            actions += LauncherCategoryDragController.MenuAction(
                label = ModuleResources.string(activity, R.string.launcher_widget_open_app),
                iconName = "launcher_system_shortcut_ic_app_info",
                onClick = {
                    dismissImmediate()
                    openApp()
                },
            )
        }

        actions += LauncherCategoryDragController.MenuAction(
            label = ModuleResources.string(activity, R.string.launcher_category_remove),
            iconName = "launcher_system_shortcut_ic_remove",
            isDestructive = true,
            onClick = {
                overlay.removed = true
                close(animate = true)
                overlay.spec.onRemove()
            },
        )

        LauncherCategoryDragController.showStandaloneMenu(
            activity = activity,
            anchor = anchor,
            actions = actions,
            handles = handles,
        )
    }

    private fun applyExpandedResize(overlay: ActiveOverlay, newSpanX: Int, newSpanY: Int) {
        if (overlay.cleanedUp) return
        overlay.currentSpanX = newSpanX
        overlay.currentSpanY = newSpanY
        overlay.resized = true
        overlay.spec.onResize(newSpanX, newSpanY)

        val hostW = overlay.hostLayer.width.coerceAtLeast(1)
        val hostH = overlay.hostLayer.height.coerceAtLeast(1)
        val density = overlay.spec.activity.resources.displayMetrics.density
        val insets = resolveSystemInsets(overlay.hostLayer, overlay.spec.activity)
        val unitCell = LauncherCategory2DGridController.unitCellSize(overlay.spec.recyclerView)
        val fitted = computeFittedLayout(
            containerW = hostW,
            containerH = hostH,
            insets = insets,
            density = density,
            spanX = newSpanX,
            spanY = newSpanY,
            unitCell = unitCell,
            fallbackW = fitFallback(newSpanX, density),
            fallbackH = fitFallback(newSpanY, density),
        )
        overlay.currentLayout = fitted

        overlay.headerRow.layoutParams = (overlay.headerRow.layoutParams as FrameLayout.LayoutParams).apply {
            width = fitted.headerW
            height = fitted.headerH
            topMargin = fitted.headerTop
        }
        overlay.widgetBox.layoutParams = (overlay.widgetBox.layoutParams as FrameLayout.LayoutParams).apply {
            width = fitted.fitW
            height = fitted.fitH
            topMargin = fitted.widgetTop
        }
        overlay.spec.contentView.layoutParams = FrameLayout.LayoutParams(fitted.fitW, fitted.fitH, Gravity.CENTER)
        if (overlay.spec.isLiveHostView) {
            LauncherCategoryModeHook.syncExpandedWidgetSize(overlay.spec.typeId, fitted.fitW, fitted.fitH)
        } else {
            syncStaticContentSize(overlay.spec.contentView, fitted.fitW, fitted.fitH)
        }
        overlay.rootView.requestLayout()
    }

    private fun fitFallback(span: Int, density: Float): Int =
        (span.coerceAtLeast(1) * 90 * density).toInt().coerceAtLeast(1)

    private fun syncStaticContentSize(contentView: View, fitW: Int, fitH: Int) {
        contentView.layoutParams = FrameLayout.LayoutParams(fitW, fitH, Gravity.CENTER)
        if (contentView is LinearLayout && contentView.childCount > 0) {
            val preview = contentView.getChildAt(0)
            if (preview is ImageView) {
                val pLp = preview.layoutParams as? LinearLayout.LayoutParams
                if (pLp != null) {
                    pLp.height = 0
                    pLp.weight = 1f
                    preview.layoutParams = pLp
                }
            }
        }
    }

    /**
     * Fits the widget's aspect ratio to the largest unclipped viewport first, then places the
     * header/three-dot row inside the top padding breathing room (matching stock CategoryFolder).
     * Only shrinks the widget height when the centered top breathing room cannot fit the header.
     */
    private fun computeFittedLayout(
        containerW: Int,
        containerH: Int,
        insets: Rect,
        density: Float,
        spanX: Int,
        spanY: Int,
        unitCell: Pair<Int, Int>?,
        fallbackW: Int,
        fallbackH: Int,
    ): FittedLayout {
        val innerW = (containerW - insets.left - insets.right).coerceAtLeast(1)
        val innerH = (containerH - insets.top - insets.bottom).coerceAtLeast(1)
        val marginH = (24 * density).toInt()
        val marginV = (16 * density).toInt()
        val headerH = (44 * density).toInt()
        val headerGap = (10 * density).toInt()
        val headerTopPad = (8 * density).toInt()
        val neededTop = headerTopPad + headerH + headerGap

        val availW = (innerW - marginH * 2).coerceAtLeast(1)
        val fullAvailH = (innerH - marginV * 2).coerceAtLeast(1)

        val ratio = if (unitCell != null && unitCell.first > 0 && unitCell.second > 0) {
            (spanX.coerceAtLeast(1).toFloat() * unitCell.first) /
                (spanY.coerceAtLeast(1).toFloat() * unitCell.second)
        } else if (fallbackW > 0 && fallbackH > 0) {
            fallbackW.toFloat() / fallbackH.toFloat()
        } else {
            spanX.coerceAtLeast(1).toFloat() / spanY.coerceAtLeast(1).toFloat()
        }.coerceIn(0.2f, 5.0f)

        fun fitWithin(maxW: Int, maxH: Int): Pair<Int, Int> {
            val availRatio = maxW.toFloat() / maxH.toFloat()
            return if (availRatio > ratio) {
                val h = maxH
                val w = (h * ratio).toInt().coerceIn(1, maxW)
                w to h
            } else {
                val w = maxW
                val h = (w / ratio).toInt().coerceIn(1, maxH)
                w to h
            }
        }

        var (fitW, fitH) = fitWithin(availW, fullAvailH)
        var widgetTop = ((innerH - fitH) / 2).coerceAtLeast(0)
        if (widgetTop < neededTop) {
            val constrainedH = (innerH - neededTop - marginV).coerceAtLeast(1)
            val refit = fitWithin(availW, constrainedH)
            fitW = refit.first
            fitH = refit.second
            widgetTop = neededTop + ((constrainedH - fitH) / 2).coerceAtLeast(0)
        }

        val headerTop = (widgetTop - headerGap - headerH).coerceAtLeast(headerTopPad)
        val minHeaderW = (220 * density).toInt()
        val headerW = maxOf(fitW, minHeaderW).coerceAtMost(availW)
        return FittedLayout(
            fitW = fitW,
            fitH = fitH,
            widgetTop = widgetTop,
            headerW = headerW,
            headerH = headerH,
            headerTop = headerTop,
        )
    }

    private fun resolveCloseTargetRect(current: ActiveOverlay): Rect? {
        val hostLoc = IntArray(2)
        current.hostLayer.getLocationOnScreen(hostLoc)
        if (!current.resized && current.spec.anchorWrapper.isAttachedToWindow) {
            val loc = IntArray(2)
            current.spec.anchorWrapper.getLocationOnScreen(loc)
            if (current.spec.anchorWrapper.width > 0 && current.spec.anchorWrapper.height > 0) {
                return Rect(
                    loc[0] - hostLoc[0],
                    loc[1] - hostLoc[1],
                    loc[0] - hostLoc[0] + current.spec.anchorWrapper.width,
                    loc[1] - hostLoc[1] + current.spec.anchorWrapper.height,
                )
            }
        }
        val rv = current.spec.recyclerView
        if (rv != null && rv.isAttachedToWindow) {
            val placed = LauncherCategory2DGridController.findPlacedRectInRecycler(rv, current.spec.typeId)
            if (placed != null && placed.width() > 0 && placed.height() > 0) {
                val rvLoc = IntArray(2)
                rv.getLocationOnScreen(rvLoc)
                return Rect(
                    rvLoc[0] - hostLoc[0] + placed.left,
                    rvLoc[1] - hostLoc[1] + placed.top,
                    rvLoc[0] - hostLoc[0] + placed.right,
                    rvLoc[1] - hostLoc[1] + placed.bottom,
                )
            }
        }
        return null
    }

    private fun resolveHostLayer(activity: Activity, handles: CategoryModeHandles): ViewGroup? {
        val dragLayer = runCatching {
            handles.launcherGetDragLayerMethod?.invoke(activity) as? ViewGroup
        }.getOrNull()
        if (dragLayer != null && dragLayer.isAttachedToWindow) {
            return dragLayer
        }
        return activity.window?.decorView as? ViewGroup
    }

    private fun resolveSystemInsets(hostLayer: ViewGroup, activity: Activity): Rect {
        val insets = hostLayer.rootWindowInsets ?: activity.window?.decorView?.rootWindowInsets
        if (insets != null) {
            val sys = insets.getInsets(
                WindowInsets.Type.statusBars() or
                    WindowInsets.Type.navigationBars() or
                    WindowInsets.Type.displayCutout(),
            )
            return Rect(sys.left, sys.top, sys.right, sys.bottom)
        }
        val density = activity.resources.displayMetrics.density
        return Rect(0, (32 * density).toInt(), 0, (48 * density).toInt())
    }

    private fun captureSnapshot(view: View): Bitmap? {
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return null
        return runCatching {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmap ->
                val canvas = Canvas(bitmap)
                view.draw(canvas)
            }
        }.getOrNull()
    }

    private fun resolveMoreDrawable(context: Context, tintColor: Int, density: Float): Drawable {
        val resId = context.resources.getIdentifier(HOST_MORE_ICON_NAME, "drawable", context.packageName)
        if (resId != 0) {
            runCatching { context.getDrawable(resId)?.mutate() }.getOrNull()?.let { drawable ->
                drawable.setTint(tintColor)
                return drawable
            }
        }
        return ThreeDotsDrawable(tintColor, density)
    }

    private class ThreeDotsDrawable(
        color: Int,
        private val density: Float,
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            val radius = 2.0f * density
            val step = 6.2f * density
            canvas.drawCircle(cx - step, cy, radius, paint)
            canvas.drawCircle(cx, cy, radius, paint)
            canvas.drawCircle(cx + step, cy, radius, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
