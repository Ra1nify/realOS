package io.github.ra1nify.realos.xposed.hooks.mydevices

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.Toast
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.mydevices.ControlsProviderClient
import io.github.ra1nify.realos.mydevices.MyDevicesContract
import io.github.ra1nify.realos.mydevices.MyDevicesStatusFormatter
import io.github.ra1nify.realos.mydevices.SmartActionType
import io.github.ra1nify.realos.mydevices.SmartDevice
import io.github.ra1nify.realos.mydevices.SmartDeviceDomain
import io.github.ra1nify.realos.mydevices.SmartRelatedEntity
import io.github.ra1nify.realos.mydevices.SmartRelatedKind
import io.github.ra1nify.realos.util.ModuleResources
import io.github.ra1nify.realos.util.ModuleTeardown
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Integrates Home Assistant device controls into ColorOS Device Space's official
 * PluginPanelHostActivity and COUI Preference bottom-sheet panel via resolved host handles.
 */
internal object MyDevicesDetailPanelHook {

    private const val TAG = "RealOS-MyDevicesPanel"

    private const val VIRTUAL_ID_PREFIX = MyDevicesContract.VIRTUAL_ID_PREFIX
    private const val MY_DEVICES_PACKAGE = MyDevicesContract.MY_DEVICES_PACKAGE
    private const val HA_DETAIL_DEVICE_TYPE = MyDevicesContract.HA_DETAIL_DEVICE_TYPE
    private const val EXTRA_HOST_DEVICE_ID = MyDevicesContract.EXTRA_HOST_DEVICE_ID
    private const val EXTRA_HOST_DEVICE_TYPE = MyDevicesContract.EXTRA_HOST_DEVICE_TYPE
    private const val EXTRA_HOST_PLUGIN_DEVICE_TYPE = MyDevicesContract.EXTRA_HOST_PLUGIN_DEVICE_TYPE
    private const val EXTRA_HOST_DEVICE_TITLE = MyDevicesContract.EXTRA_HOST_DEVICE_TITLE
    private const val EXTRA_HOST_PLUGIN_DEVICE_NAME = MyDevicesContract.EXTRA_HOST_PLUGIN_DEVICE_NAME
    private const val EXTRA_HOST_PLUGIN_DEVICE_ICON_RES = MyDevicesContract.EXTRA_HOST_PLUGIN_DEVICE_ICON_RES
    private const val EXTRA_ENTITY_ID = MyDevicesContract.EXTRA_ENTITY_ID
    private const val EXTRA_DEVICE_JSON = MyDevicesContract.EXTRA_DEVICE_JSON

    private val installed = AtomicBoolean(false)
    private val installedKeys = ConcurrentHashMap.newKeySet<String>()

    private val haHostFragments: MutableSet<Any> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))
    private val linksToHost: MutableMap<Any, Any> =
        Collections.synchronizedMap(WeakHashMap())
    private val activeControllers: MutableMap<Any, HaPanelController> =
        Collections.synchronizedMap(WeakHashMap())

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var active = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var handles: MyDevicesHandles? = null

    @Volatile
    private var detailHandles: DetailPanelHandles? = null

    @Volatile
    private var haProviderProxy: Any? = null

    private val refreshRunnable = Runnable {
        val snapshotControllers = synchronized(activeControllers) {
            activeControllers.values.toList()
        }
        snapshotControllers.forEach { controller ->
            runCatching { controller.refreshFromSnapshot() }
                .onFailure { Log.w(TAG, "panel refresh failed: ${it.message}") }
        }
    }

    fun install(
        module: XposedModule,
        context: Context,
        resolvedHandles: MyDevicesHandles,
        isCoreProcess: Boolean,
    ) {
        val dp = resolvedHandles.detailPanelHandles
        if (dp == null) {
            Log.w(TAG, "HookPoint[mydevices_detail_panel] state=MISSING (fail closed)")
            return
        }
        if (!installed.compareAndSet(false, true)) return

        ModuleTeardown.register("mydevices.detail_panel") { reset() }
        appContext = context.applicationContext ?: context
        handles = resolvedHandles
        detailHandles = dp
        active = true

        // Rewrites QuickCard launch URIs built in Core or Cards so cards target com.heytap.mydevices directly.
        dp.quickCardBuildDetailUri?.let { uriMethod ->
            safeHook(module, uriMethod, MyDevicesSymbols.KEY_DETAIL_QUICK_CARD) { chain ->
                onQuickCardBuildDetailUri(chain)
            }
        }

        // Rewrites Control Center ClickEvent targets built in Core so tapping a card opens PluginPanelHostActivity.
        dp.clickEventBuildDetailPanel?.let { clickMethod ->
            safeHook(module, clickMethod, MyDevicesSymbols.KEY_DETAIL_CLICK_EVENT) { chain ->
                onClickEventBuildDetailPanel(dp, chain)
            }
        }

        if (isCoreProcess) {
            Log.i(TAG, "HookPoint[mydevices_detail_panel] state=FOUND process=core (quickcard rewrite only)")
            return
        }

        safeHook(module, dp.panelCheckBtPerms, "${MyDevicesSymbols.KEY_DETAIL_PANEL_HOST}_perm") { chain ->
            onCheckBtPerms(chain)
        }
        safeHook(module, dp.panelResolveProvider, "${MyDevicesSymbols.KEY_DETAIL_PANEL_HOST}_provider") { chain ->
            onResolveProvider(chain)
        }
        safeHook(module, dp.pluginFragCreateLinksPref, "${MyDevicesSymbols.KEY_DETAIL_PREFERENCES}_create") { chain ->
            onCreateLinksFragment(chain)
        }
        safeHook(module, dp.prefOnCreatePrefs, "${MyDevicesSymbols.KEY_DETAIL_PREFERENCES}_build") { chain ->
            onCreatePreferences(chain)
        }
        safeHook(module, dp.prefOnCreateView, "${MyDevicesSymbols.KEY_DETAIL_PREFERENCES}_view") { chain ->
            onCreatePreferencesView(chain)
        }
        safeHook(module, dp.pluginFragInitView, "${MyDevicesSymbols.KEY_DETAIL_PREFERENCES}_init") { chain ->
            onInitPluginView(chain)
        }
        safeHook(module, dp.pluginFragOnRemoveClick, "${MyDevicesSymbols.KEY_DETAIL_PREFERENCES}_remove") { chain ->
            onToolbarRemoveClick(chain)
        }
        safeHook(module, dp.pluginFragOnDestroyView, "${MyDevicesSymbols.KEY_DETAIL_PREFERENCES}_destroy") { chain ->
            onDestroyPluginView(chain)
        }
        safeHook(module, dp.couiPrefOnBindViewHolder, "${MyDevicesSymbols.KEY_DETAIL_PREFERENCES}_bind") { chain ->
            val res = chain.proceed()
            onCouiPrefBindViewHolder(dp, chain.thisObject, chain.args.getOrNull(0))
            res
        }

        MyDevicesBridgeClient.onDetailPanelSnapshotUpdated = {
            if (active) {
                mainHandler.removeCallbacks(refreshRunnable)
                mainHandler.post(refreshRunnable)
            }
        }

        Log.i(TAG, "HookPoint[mydevices_detail_panel] state=FOUND process=cards")
    }

    fun setRuntimeActive(enabled: Boolean) {
        active = enabled
    }

    fun reset() {
        active = false
        mainHandler.removeCallbacks(refreshRunnable)
        MyDevicesBridgeClient.onDetailPanelSnapshotUpdated = null
        haHostFragments.clear()
        linksToHost.clear()
        activeControllers.clear()
        haProviderProxy = null
        installedKeys.clear()
        detailHandles = null
        handles = null
        appContext = null
        installed.set(false)
    }

    private fun onQuickCardBuildDetailUri(chain: XposedInterface.Chain): Any? {
        val rawUri = chain.proceed() as? String ?: return null
        if (!active) return rawUri
        val h = handles ?: return rawUri
        val iDevice = chain.args.getOrNull(0) ?: return rawUri
        val rawId = runCatching { h.deviceIdGetter?.invoke(iDevice) as? String }.getOrNull()
        if (rawId.isNullOrBlank() || !rawId.startsWith(VIRTUAL_ID_PREFIX)) return rawUri

        return runCatching {
            val intent = Intent.parseUri(rawUri, Intent.URI_INTENT_SCHEME)
            val entityId = rawId.removePrefix(VIRTUAL_ID_PREFIX)
            val device = MyDevicesBridgeClient.getDeviceById(entityId)
            val title = intent.getStringExtra(EXTRA_HOST_DEVICE_TITLE)
                ?.takeIf { it.isNotBlank() }
                ?: device?.name
                ?: entityId
            intent.setPackage(MY_DEVICES_PACKAGE)
            intent.putExtra(EXTRA_ENTITY_ID, entityId)
            intent.putExtra(EXTRA_HOST_DEVICE_TYPE, HA_DETAIL_DEVICE_TYPE)
            intent.putExtra(EXTRA_HOST_PLUGIN_DEVICE_TYPE, HA_DETAIL_DEVICE_TYPE)
            intent.putExtra(EXTRA_HOST_PLUGIN_DEVICE_NAME, title)
            val iconRes = MyDevicesModelMapper.drawableForDomain(h, device?.domain, device?.isActive == true)
            if (iconRes != 0) {
                intent.putExtra(EXTRA_HOST_PLUGIN_DEVICE_ICON_RES, iconRes)
            }
            if (device != null) {
                intent.putExtra(EXTRA_DEVICE_JSON, device.toJson().toString())
            }
            intent.toUri(Intent.URI_INTENT_SCHEME)
        }.onFailure {
            Log.w(TAG, "failed to rewrite quick card detail URI: ${it.message}")
        }.getOrDefault(rawUri)
    }

    private fun onClickEventBuildDetailPanel(
        dp: DetailPanelHandles,
        chain: XposedInterface.Chain,
    ): Any? {
        val events = chain.proceed() as? List<*> ?: return null
        if (!active) return events
        val h = handles ?: return events
        val iDevice = chain.args.getOrNull(0) ?: return events
        val rawId = runCatching { h.deviceIdGetter?.invoke(iDevice) as? String }.getOrNull()
        if (rawId.isNullOrBlank() || !rawId.startsWith(VIRTUAL_ID_PREFIX)) return events
        val eventCtor = dp.clickEventCtor ?: return events
        val paramCtor = dp.clickParamCtor ?: return events
        val paramFormatString = dp.paramFormatString ?: return events

        return runCatching {
            val entityId = rawId.removePrefix(VIRTUAL_ID_PREFIX)
            val device = MyDevicesBridgeClient.getDeviceById(entityId)
            val title = device?.name?.takeIf { it.isNotBlank() } ?: entityId
            events.map { event ->
                if (event == null) return@map null
                val cls = event.javaClass
                val type = cls.getMethod("getType").invoke(event) as? String ?: ""
                val pkg = cls.getMethod("getPackageName").invoke(event) as? String ?: ""
                if (type != "activity" || pkg == MY_DEVICES_PACKAGE) {
                    return@map event
                }
                val action = cls.getMethod("getAction").invoke(event) as? String ?: ""
                val flags = (cls.getMethod("getFlags").invoke(event) as? Int) ?: 0
                val dataUri = cls.getMethod("getDataUri").invoke(event) as? String ?: ""
                val uri = cls.getMethod("getUri").invoke(event) as? String ?: ""
                val method = cls.getMethod("getMethod").invoke(event) as? String ?: ""
                val origParams = (cls.getMethod("getParams").invoke(event) as? List<*>)
                    ?.filterNotNull()
                    .orEmpty()
                val newParams = ArrayList<Any>(origParams.size + 5).apply {
                    addAll(origParams)
                    add(paramCtor.newInstance(EXTRA_ENTITY_ID, entityId, paramFormatString))
                    add(paramCtor.newInstance(EXTRA_HOST_DEVICE_TYPE, HA_DETAIL_DEVICE_TYPE, paramFormatString))
                    add(paramCtor.newInstance(EXTRA_HOST_PLUGIN_DEVICE_TYPE, HA_DETAIL_DEVICE_TYPE, paramFormatString))
                    add(paramCtor.newInstance(EXTRA_HOST_PLUGIN_DEVICE_NAME, title, paramFormatString))
                    if (device != null) {
                        add(paramCtor.newInstance(EXTRA_DEVICE_JSON, device.toJson().toString(), paramFormatString))
                    }
                }
                eventCtor.newInstance(
                    type,
                    MY_DEVICES_PACKAGE,
                    action,
                    flags,
                    dataUri,
                    uri,
                    method,
                    newParams,
                )
            }
        }.onFailure {
            Log.w(TAG, "failed to rewrite control center click event: ${it.message}")
        }.getOrDefault(events)
    }

    private val sliderBindings = WeakHashMap<Any, SliderBinding>()

    private fun onCouiPrefBindViewHolder(
        dp: DetailPanelHandles,
        pref: Any?,
        holder: Any?,
    ) {
        if (!active || pref == null || holder == null) return
        val itemView = runCatching { dp.rvHolderItemViewField.get(holder) as? ViewGroup }.getOrNull() ?: return
        val binding = sliderBindings[pref]
        val existing = itemView.findViewWithTag<View>(SLIDER_VIEW_TAG) as? CouiSliderBarView
        if (binding == null) {
            if (existing != null) {
                existing.detachBinding()
                existing.visibility = View.GONE
            }
            return
        }
        val textContainer = (itemView.findViewById<View>(android.R.id.summary)?.parent as? ViewGroup)
            ?: (itemView.findViewById<View>(android.R.id.title)?.parent as? ViewGroup)
            ?: itemView
        val sliderView = if (existing != null && existing.parent === textContainer) {
            existing
        } else {
            (existing?.parent as? ViewGroup)?.removeView(existing)
            CouiSliderBarView(itemView.context).also { view ->
                view.tag = SLIDER_VIEW_TAG
                textContainer.addView(view)
            }
        }
        val heightPx = dpToPx(itemView.context, 48)
        val topMarginPx = dpToPx(itemView.context, 4)
        val lp = if (textContainer is RelativeLayout) {
            val summaryView = itemView.findViewById<View>(android.R.id.summary)
            val anchorId = if (summaryView != null && summaryView.visibility == View.VISIBLE) {
                android.R.id.summary
            } else {
                android.R.id.title
            }
            (sliderView.layoutParams as? RelativeLayout.LayoutParams
                ?: RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx)).apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = heightPx
                topMargin = topMarginPx
                addRule(RelativeLayout.BELOW, anchorId)
            }
        } else {
            (sliderView.layoutParams as? ViewGroup.MarginLayoutParams
                ?: ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx)).apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = heightPx
                topMargin = topMarginPx
            }
        }
        sliderView.layoutParams = lp
        sliderView.visibility = View.VISIBLE
        sliderView.bind(binding)
    }

    private fun showCouiConfirmDialog(
        dp: DetailPanelHandles,
        activity: Activity,
        title: CharSequence?,
        message: CharSequence,
        positiveText: CharSequence,
        negativeText: CharSequence,
        onPositive: () -> Unit,
    ) {
        runCatching {
            val builder = dp.couiDialogBuilderCtor.newInstance(activity)
            if (title != null) {
                dp.couiDialogSetTitle.invoke(builder, title)
            }
            dp.couiDialogSetMessage.invoke(builder, message)
            val listener = DialogInterface.OnClickListener { _, _ -> onPositive() }
            dp.couiDialogSetPositiveButton.invoke(builder, positiveText, listener)
            dp.couiDialogSetNegativeButton.invoke(builder, negativeText, null)
            dp.couiDialogShow.invoke(builder)
        }.onFailure {
            Log.w(TAG, "failed to show COUI dialog: ${it.message}")
        }
    }

    private fun dpToPx(context: Context, dp: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            context.resources.displayMetrics,
        ).roundToInt()

    private class SliderBinding(
        val pref: Any,
        val dp: DetailPanelHandles,
        val min: Int,
        val max: Int,
        val step: Int,
        var current: Int,
        var enabled: Boolean,
        val formatSummary: (Int) -> CharSequence,
        val onSlide: (Int) -> Unit,
    ) {
        var isDragging: Boolean = false
        var sliderView: WeakReference<CouiSliderBarView>? = null

        fun syncFromSnapshot(nextValue: Int, nextEnabled: Boolean) {
            enabled = nextEnabled
            if (!isDragging) {
                current = nextValue.coerceIn(min, max)
                dp.prefSetSummary.invoke(pref, formatSummary(current))
                sliderView?.get()?.bind(this)
            }
            dp.prefSetEnabled.invoke(pref, nextEnabled)
            sliderView?.get()?.isEnabled = nextEnabled
        }
    }

    /** Native View port of COUI-Kit CouiSliderRenderer + CouiSliderDefaults for injected Preference rows. */
    private class CouiSliderBarView(context: Context) : View(context) {

        private var binding: SliderBinding? = null
        private val density = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val backgroundRect = RectF()
        private val progressRect = RectF()
        private val textureRect = RectF()
        private val bitmapRect = RectF()
        private val matrix = Matrix()
        private val layerA = LinearGradient(
            0f, 1f, 0f, 0f,
            intArrayOf(0xe6ffffff.toInt(), 0xe6ffffff.toInt(), 0x8cffffff.toInt()),
            floatArrayOf(0f, 0.2f, 1f),
            Shader.TileMode.CLAMP,
        )
        private var layerB: Bitmap? = null
        private var layerBRadius = 0f
        private val primaryColor = resolvePrimaryColor(context)

        private var pressFraction = 0f
        private var pressAnimator: ValueAnimator? = null
        private val pressInterpolator = PathInterpolator(0.3f, 0f, 0.1f, 1f)

        init {
            isClickable = true
            isFocusable = true
        }

        fun bind(next: SliderBinding) {
            binding = next
            next.sliderView = WeakReference(this)
            isEnabled = next.enabled
            invalidate()
        }

        fun detachBinding() {
            binding = null
            pressAnimator?.cancel()
            pressFraction = 0f
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            pressAnimator?.cancel()
            layerB?.recycle()
            layerB = null
            layerBRadius = 0f
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val b = binding ?: return
            val start = 14f * density
            val length = (width - 28f * density).coerceAtLeast(1f)
            val centerY = (height / 2).toFloat()
            val span = (b.max - b.min).coerceAtLeast(1)
            val fraction = ((b.current - b.min).toFloat() / span.toFloat()).coerceIn(0f, 1f)
            val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL
            val thumbX = start + length * if (isRtl) 1f - fraction else fraction

            val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val inactiveColor = if (isDark) 0x33ffffff else 0x1f000000
            val activeColor = if (b.enabled) primaryColor else inactiveColor

            val backgroundHeight = (20f + 8f * pressFraction) * density
            val backgroundRadius = backgroundHeight / 2f
            backgroundRect.set(
                start - backgroundRadius,
                centerY - backgroundRadius,
                start + length + backgroundRadius,
                centerY + backgroundRadius,
            )
            paint.color = inactiveColor
            canvas.drawRoundRect(backgroundRect, backgroundRadius, backgroundRadius, paint)

            val trackRadius = 10f * density
            val originX = if (isRtl) start + length else start
            progressRect.set(
                minOf(originX, thumbX) - trackRadius,
                centerY - trackRadius,
                maxOf(originX, thumbX) + trackRadius,
                centerY + trackRadius,
            )
            paint.color = activeColor
            canvas.drawRoundRect(progressRect, trackRadius, trackRadius, paint)

            val thumbRadius = (6f + 2f * pressFraction) * density
            drawThumb(canvas, thumbX, centerY, thumbRadius, b.enabled, isDark)
        }

        private fun drawThumb(
            canvas: Canvas,
            x: Float,
            y: Float,
            radius: Float,
            enabled: Boolean,
            isDark: Boolean,
        ) {
            if (!enabled || pressFraction <= 0.01f) {
                paint.color = if (enabled) {
                    Color.WHITE
                } else if (isDark) {
                    0x29ffffff
                } else {
                    0x8affffff.toInt()
                }
                if (enabled) {
                    val shadowColor = if (isDark) 0x40000000 else 0x1a000000
                    paint.setShadowLayer(4f * density, 0f, 2f * density, shadowColor)
                }
                canvas.drawCircle(x, y, radius, paint)
                paint.clearShadowLayer()
                return
            }

            val textureAlpha = (pressFraction * 255f).toInt().coerceIn(0, 255)
            textureRect.set(x - radius, y - radius, x + radius, y + radius)
            val checkpoint = canvas.saveLayerAlpha(
                textureRect.left,
                textureRect.top,
                textureRect.right,
                textureRect.bottom,
                textureAlpha,
            )
            matrix.setScale(1f, radius * 2f)
            matrix.postTranslate(textureRect.left, textureRect.top)
            layerA.setLocalMatrix(matrix)
            paint.color = Color.WHITE
            paint.shader = layerA
            canvas.drawRoundRect(textureRect, radius, radius, paint)
            paint.shader = null

            val bitmap = ensureLayerB(radius)
            bitmapRect.set(
                textureRect.left - 12f,
                textureRect.top - 12f,
                textureRect.right + 12f,
                textureRect.bottom + 12f,
            )
            canvas.drawBitmap(bitmap, null, bitmapRect, bitmapPaint)
            canvas.restoreToCount(checkpoint)

            val coverAlpha = ((1f - pressFraction) * 255f).toInt().coerceIn(0, 255)
            if (coverAlpha > 0) {
                paint.color = Color.WHITE
                paint.alpha = coverAlpha
                canvas.drawCircle(x, y, radius, paint)
                paint.alpha = 255
            }
        }

        private fun ensureLayerB(radius: Float): Bitmap {
            val existing = layerB
            if (existing != null && !existing.isRecycled && kotlin.math.abs(layerBRadius - radius) < 0.5f) {
                return existing
            }
            existing?.recycle()
            val diameter = radius * 2f
            val size = ceil(diameter + 24f).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val bounds = RectF(12f, 12f, diameter + 12f, diameter + 12f)
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x77ffffff }
            canvas.drawRoundRect(bounds, radius, radius, fill)
            val outline = Path().apply { addOval(bounds, Path.Direction.CCW) }
            canvas.clipPath(outline)
            fill.style = Paint.Style.STROKE
            fill.strokeWidth = 10f
            fill.color = Color.TRANSPARENT
            fill.setShadowLayer(5f, 0f, 0.4f, Color.WHITE)
            canvas.drawOval(bounds, fill)
            layerB = bitmap
            layerBRadius = radius
            return bitmap
        }

        private fun animatePress(pressed: Boolean) {
            val target = if (pressed) 1f else 0f
            pressAnimator?.cancel()
            pressAnimator = ValueAnimator.ofFloat(pressFraction, target).apply {
                duration = if (pressed) 180L else 240L
                interpolator = pressInterpolator
                addUpdateListener {
                    pressFraction = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val b = binding ?: return false
            if (!b.enabled) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    b.isDragging = true
                    animatePress(true)
                    updateFromTouch(b, event.x)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (b.isDragging) {
                        updateFromTouch(b, event.x)
                        invalidate()
                        return true
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (b.isDragging) {
                        updateFromTouch(b, event.x)
                        b.isDragging = false
                        animatePress(false)
                        parent?.requestDisallowInterceptTouchEvent(false)
                        invalidate()
                        b.onSlide(b.current)
                        return true
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    b.isDragging = false
                    animatePress(false)
                    parent?.requestDisallowInterceptTouchEvent(false)
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        private fun updateFromTouch(b: SliderBinding, x: Float) {
            val start = 14f * density
            val length = (width - 28f * density).coerceAtLeast(1f)
            val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL
            val rawFraction = ((x - start) / length).coerceIn(0f, 1f)
            val fraction = if (isRtl) 1f - rawFraction else rawFraction
            val raw = b.min + (b.max - b.min) * fraction
            val step = b.step.coerceAtLeast(1)
            val snapped = (b.min + ((raw - b.min) / step).roundToInt() * step).coerceIn(b.min, b.max)
            if (snapped != b.current) {
                b.current = snapped
                b.dp.prefSetSummary.invoke(b.pref, b.formatSummary(snapped))
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }

        private fun resolvePrimaryColor(context: Context): Int {
            val tv = TypedValue()
            val couiAttr = context.resources.getIdentifier("couiColorPrimary", "attr", context.packageName)
            if (couiAttr != 0 && context.theme.resolveAttribute(couiAttr, tv, true) && tv.type != TypedValue.TYPE_NULL) {
                return tv.data
            }
            if (context.theme.resolveAttribute(android.R.attr.colorAccent, tv, true) && tv.type != TypedValue.TYPE_NULL) {
                return tv.data
            }
            return 0xFF2E6BFF.toInt()
        }
    }

    private const val SLIDER_VIEW_TAG = "realos_coui_slider"

    private fun onCheckBtPerms(chain: XposedInterface.Chain): Any? {
        if (!active) return chain.proceed()
        val activity = chain.thisObject as? Activity
        if (isHaPanelIntent(activity?.intent)) {
            return true
        }
        return chain.proceed()
    }

    private fun onResolveProvider(chain: XposedInterface.Chain): Any? {
        if (!active) return chain.proceed()
        val dp = detailHandles ?: return chain.proceed()
        val h = handles ?: return chain.proceed()
        val activity = chain.thisObject as? Activity ?: return chain.proceed()
        val intent = activity.intent ?: return chain.proceed()
        if (!isHaPanelIntent(intent)) return chain.proceed()

        enrichHostIntent(h, intent)
        return getOrCreateProviderProxy(activity.classLoader, dp)
    }

    private fun onCreateLinksFragment(chain: XposedInterface.Chain): Any? {
        val hostFrag = chain.thisObject ?: return chain.proceed()
        if (!active || !haHostFragments.contains(hostFrag)) return chain.proceed()
        val dp = detailHandles ?: return chain.proceed()

        val linksFrag = dp.couiPrefFragmentCtor.newInstance()
        linksToHost[linksFrag] = hostFrag
        return linksFrag
    }

    private fun onCreatePreferences(chain: XposedInterface.Chain): Any? {
        chain.proceed()
        val prefFrag = chain.thisObject ?: return null
        if (!active) return null
        val dp = detailHandles ?: return null
        val h = handles ?: return null

        val parentFrag = runCatching { dp.fragGetParentFragment.invoke(prefFrag) }.getOrNull()
            ?: linksToHost[prefFrag]
            ?: return null
        if (!haHostFragments.contains(parentFrag)) return null

        val controller = getOrCreateController(dp, h, parentFrag) ?: return null
        runCatching {
            controller.bindPreferenceFragment(prefFrag)
        }.onFailure {
            Log.w(TAG, "bindPreferenceFragment failed: ${it.message}", it)
        }
        return null
    }

    private fun onCreatePreferencesView(chain: XposedInterface.Chain): Any? {
        val rootView = chain.proceed() as? View ?: return null
        val prefFrag = chain.thisObject ?: return rootView
        if (!active) return rootView
        val dp = detailHandles ?: return rootView

        val parentFrag = runCatching { dp.fragGetParentFragment.invoke(prefFrag) }.getOrNull()
            ?: linksToHost[prefFrag]
            ?: return rootView
        if (!haHostFragments.contains(parentFrag)) return rootView

        runCatching {
            // Strip COUI preference AppBarLayout and blur overlay so the RecyclerView expands inside COUINestedScrollView.
            if (rootView is ViewGroup) {
                for (i in rootView.childCount - 1 downTo 0) {
                    val child = rootView.getChildAt(i)
                    if (child.id != android.R.id.list_container && child.id != android.R.id.empty) {
                        rootView.removeViewAt(i)
                    }
                }
            }
            rootView.setBackgroundColor(0)
            rootView.layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )

            val listContainer = rootView.findViewById<View>(android.R.id.list_container)
            if (listContainer != null) {
                val lp = listContainer.layoutParams
                if (lp != null) {
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                    runCatching {
                        lp.javaClass.methods
                            .firstOrNull { it.name == "setBehavior" && it.parameterCount == 1 }
                            ?.invoke(lp, null)
                    }
                    listContainer.layoutParams = lp
                }
            }

            val listView = runCatching { dp.prefGetListView.invoke(prefFrag) as? ViewGroup }.getOrNull()
            if (listView != null) {
                listView.layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                listView.clipToPadding = false
                listView.setPadding(0, 0, 0, 0)
                listView.setBackgroundColor(0)
                listView.isNestedScrollingEnabled = false
                listView.isVerticalScrollBarEnabled = false
                dp.couiPanelLinearLayoutMgrCtor?.let { ctor ->
                    runCatching { dp.rvSetLayoutManager?.invoke(listView, ctor.newInstance(listView.context)) }
                }
                runCatching { dp.rvSetItemAnimator?.invoke(listView, null) }
            }
        }.onFailure {
            Log.w(TAG, "failed to adapt preference fragment view: ${it.message}", it)
        }
        return rootView
    }

    private fun onInitPluginView(chain: XposedInterface.Chain): Any? {
        chain.proceed()
        val hostFrag = chain.thisObject ?: return null
        if (!active || !haHostFragments.contains(hostFrag)) return null
        val dp = detailHandles ?: return null
        val h = handles ?: return null

        runCatching { dp.pluginFragSetConnectStripVisible.invoke(hostFrag, false) }
        runCatching {
            (dp.pluginFragGetConnectStripLayout.invoke(hostFrag) as? View)?.visibility = View.GONE
        }

        val controller = getOrCreateController(dp, h, hostFrag) ?: return null
        controller.bindHostViews()
        return null
    }

    private fun onToolbarRemoveClick(chain: XposedInterface.Chain): Any? {
        val hostFrag = chain.thisObject ?: return chain.proceed()
        if (!active || !haHostFragments.contains(hostFrag)) return chain.proceed()
        val dp = detailHandles ?: return null
        val controller = activeControllers[hostFrag] ?: return null
        controller.promptRemoveDevice(dp)
        return null
    }

    private fun onDestroyPluginView(chain: XposedInterface.Chain): Any? {
        val hostFrag = chain.thisObject
        if (hostFrag != null) {
            activeControllers.remove(hostFrag)?.unbindViews()
        }
        return chain.proceed()
    }

    private fun isHaPanelIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        if (intent.getStringExtra(EXTRA_HOST_DEVICE_TYPE) == HA_DETAIL_DEVICE_TYPE) return true
        if (intent.getStringExtra(EXTRA_HOST_PLUGIN_DEVICE_TYPE) == HA_DETAIL_DEVICE_TYPE) return true
        val deviceId = intent.getStringExtra(EXTRA_HOST_DEVICE_ID)
        return deviceId != null && deviceId.startsWith(VIRTUAL_ID_PREFIX)
    }

    private fun enrichHostIntent(h: MyDevicesHandles, intent: Intent) {
        val rawId = intent.getStringExtra(EXTRA_HOST_DEVICE_ID)
        val entityId = intent.getStringExtra(EXTRA_ENTITY_ID)
            ?.takeIf { it.isNotBlank() }
            ?: rawId?.takeIf { it.startsWith(VIRTUAL_ID_PREFIX) }?.removePrefix(VIRTUAL_ID_PREFIX)
        val device = entityId?.let { MyDevicesBridgeClient.getDeviceById(it) }
            ?: intent.getStringExtra(EXTRA_DEVICE_JSON)?.let { SmartDevice.fromJsonArray("[$it]").firstOrNull() }

        val title = intent.getStringExtra(EXTRA_HOST_PLUGIN_DEVICE_NAME)?.takeIf { it.isNotBlank() }
            ?: intent.getStringExtra(EXTRA_HOST_DEVICE_TITLE)?.takeIf { it.isNotBlank() }
            ?: device?.name
            ?: entityId
            ?: MyDevicesContract.VIRTUAL_APP_LABEL

        intent.putExtra(EXTRA_HOST_DEVICE_TYPE, HA_DETAIL_DEVICE_TYPE)
        intent.putExtra(EXTRA_HOST_PLUGIN_DEVICE_NAME, title)
        val currentIcon = intent.getIntExtra(EXTRA_HOST_PLUGIN_DEVICE_ICON_RES, 0)
        if (currentIcon == 0) {
            val iconRes = MyDevicesModelMapper.drawableForDomain(h, device?.domain, device?.isActive == true)
            if (iconRes != 0) {
                intent.putExtra(EXTRA_HOST_PLUGIN_DEVICE_ICON_RES, iconRes)
            }
        }
    }

    private fun getOrCreateProviderProxy(classLoader: ClassLoader, dp: DetailPanelHandles): Any {
        haProviderProxy?.let { return it }
        val iface = dp.panelProviderInterface
        val created = Proxy.newProxyInstance(
            iface.classLoader ?: classLoader,
            arrayOf(iface),
        ) { proxy, method, args ->
            when (method.name) {
                dp.panelProviderCreateFragment.name -> {
                    val fragment = dp.pluginBaseFragmentCtor.newInstance()
                    haHostFragments.add(fragment)
                    fragment
                }
                "equals" -> proxy === args?.getOrNull(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "RealOSHaPanelProvider@${Integer.toHexString(System.identityHashCode(proxy))}"
                else -> null
            }
        }
        haProviderProxy = created
        return created
    }

    private fun getOrCreateController(
        dp: DetailPanelHandles,
        h: MyDevicesHandles,
        hostFrag: Any,
    ): HaPanelController? {
        activeControllers[hostFrag]?.let { return it }
        val args = runCatching { dp.fragGetArguments.invoke(hostFrag) as? Bundle }.getOrNull() ?: return null
        val rawHostId = args.getString(EXTRA_HOST_DEVICE_ID)
        val entityId = args.getString(EXTRA_ENTITY_ID)
            ?.takeIf { it.isNotBlank() }
            ?: rawHostId?.takeIf { it.startsWith(VIRTUAL_ID_PREFIX) }?.removePrefix(VIRTUAL_ID_PREFIX)
            ?: return null
        val fallbackDevice = args.getString(EXTRA_DEVICE_JSON)
            ?.let { SmartDevice.fromJsonArray("[$it]").firstOrNull() }
        val controller = HaPanelController(dp, h, hostFrag, entityId, fallbackDevice)
        activeControllers[hostFrag] = controller
        return controller
    }

    private fun safeHook(
        module: XposedModule,
        method: Method,
        key: String,
        handler: (XposedInterface.Chain) -> Any?,
    ) {
        if (!installedKeys.add(key)) return
        runCatching {
            method.isAccessible = true
            module.hook(method).intercept(handler)
            Log.i(TAG, "HookPoint[$key] state=FOUND")
        }.onFailure {
            installedKeys.remove(key)
            Log.w(TAG, "HookPoint[$key] state=ERROR (${it.message})")
        }
    }

    /** Manages header views, COUI preference bindings, commands, and live updates for one open panel. */
    private class HaPanelController(
        private val dp: DetailPanelHandles,
        private val h: MyDevicesHandles,
        private val hostFrag: Any,
        private val entityId: String,
        private val fallbackDevice: SmartDevice?,
    ) {
        private var stateTextView: TextView? = null
        private var powerSwitchPref: Any? = null
        private var stepperPref: Any? = null
        private val hvacModePrefs = linkedMapOf<String, Any>()
        private val actionJumpPrefs = mutableListOf<Any>()
        private val relatedSwitchPrefs = linkedMapOf<String, Any>()
        private val relatedNumberPrefs = linkedMapOf<String, Any>()
        private val relatedSelectPrefs = linkedMapOf<String, LinkedHashMap<String, Any>>()
        private val relatedButtonPrefs = linkedMapOf<String, Any>()
        private val relatedSensorPrefs = linkedMapOf<String, Any>()
        private var readonlyPref: Any? = null
        private var infoPref: Any? = null
        private var isBinding = false

        fun bindHostViews() {
            val ctx = resolveContext() ?: return
            val container = runCatching {
                dp.pluginFragGetStateContainer.invoke(hostFrag) as? FrameLayout
            }.getOrNull() ?: return

            container.removeAllViews()
            val statusTv = TextView(ctx).apply {
                textSize = 13f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                setTextColor(resolveSecondaryTextColor(ctx))
                val topPad = dpToPx(ctx, 2)
                val bottomPad = dpToPx(ctx, 6)
                setPadding(0, topPad, 0, bottomPad)
            }
            container.addView(
                statusTv,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            stateTextView = statusTv
            refreshFromSnapshot()
        }

        fun bindPreferenceFragment(prefFrag: Any) {
            val ctx = runCatching { dp.fragRequireContext.invoke(prefFrag) as? Context }.getOrNull()
                ?: resolveContext()
                ?: return
            val modRes = runCatching { ModuleResources.get(ctx) }.getOrNull()
            val device = currentDevice()

            val screen = dp.prefScreenCtor.newInstance(ctx, null)
            val prefMgr = dp.prefGetPreferenceManager.invoke(prefFrag)
            dp.prefAttachToHierarchy.invoke(screen, prefMgr)

            powerSwitchPref = null
            stepperPref = null
            hvacModePrefs.clear()
            actionJumpPrefs.clear()
            relatedSwitchPrefs.clear()
            relatedNumberPrefs.clear()
            relatedSelectPrefs.clear()
            relatedButtonPrefs.clear()
            relatedSensorPrefs.clear()
            readonlyPref = null

            if (device != null && device.isControllable) {
                populateDomainControls(ctx, modRes, screen, device)
            } else {
                populateReadonlyControls(ctx, modRes, screen, device)
            }

            if (device != null && device.relatedEntities.isNotEmpty()) {
                populateRelatedControls(ctx, modRes, screen, device)
            }

            populateDeviceInfoSection(ctx, modRes, screen, device)

            dp.prefSetPreferenceScreen.invoke(prefFrag, screen)
            refreshFromSnapshot()
        }

        fun refreshFromSnapshot() {
            val ctx = resolveContext() ?: return
            val modRes = runCatching { ModuleResources.get(ctx) }.getOrNull()
            val device = currentDevice() ?: return

            val statusText = MyDevicesStatusFormatter.formatStatus(modRes, device)
            val subtitle = if (device.areaName.isNotBlank()) {
                "$statusText · ${device.areaName}"
            } else {
                statusText
            }
            stateTextView?.text = subtitle

            val iconView = runCatching { dp.pluginFragGetIconView.invoke(hostFrag) as? ImageView }.getOrNull()
            val iconRes = MyDevicesModelMapper.drawableForDomain(h, device.domain, device.isActive)
            if (iconView != null && iconRes != 0) {
                iconView.setImageResource(iconRes)
                iconView.visibility = View.VISIBLE
            }

            isBinding = true
            try {
                powerSwitchPref?.let { sw ->
                    dp.twoStateSetChecked.invoke(sw, device.isActive)
                    dp.prefSetEnabled.invoke(sw, device.isOnline)
                    if (device.domain == SmartDeviceDomain.CLIMATE) {
                        val summary = device.currentTemp?.let { t ->
                            modRes?.getString(
                                R.string.mydevices_panel_current_temp,
                                MyDevicesStatusFormatter.formatDecimal(t),
                            )
                        } ?: device.entityId
                        dp.prefSetSummary.invoke(sw, summary)
                    } else {
                        dp.prefSetSummary.invoke(sw, statusText)
                    }
                }

                stepperPref?.let { st ->
                    val targetStep = stepperValueFor(device)
                    sliderBindings[st]?.syncFromSnapshot(targetStep, device.isOnline)
                }

                hvacModePrefs.forEach { (mode, pref) ->
                    val selected = mode.equals(device.state, ignoreCase = true)
                    dp.twoStateSetChecked.invoke(pref, selected)
                    dp.prefSetEnabled.invoke(pref, device.isOnline)
                }

                actionJumpPrefs.forEach { pref ->
                    dp.prefSetEnabled.invoke(pref, device.isOnline)
                }

                readonlyPref?.let { ro ->
                    dp.prefSetTitle.invoke(ro, statusText)
                }

                if (device.relatedEntities.isNotEmpty()) {
                    val byId = device.relatedEntities.associateBy { it.entityId }
                    relatedSwitchPrefs.forEach { (relId, pref) ->
                        val rel = byId[relId] ?: return@forEach
                        dp.twoStateSetChecked.invoke(pref, rel.isActive)
                        dp.prefSetEnabled.invoke(pref, rel.isOnline)
                        dp.prefSetSummary.invoke(pref, formatRelatedState(modRes, rel))
                    }
                    relatedNumberPrefs.forEach { (relId, pref) ->
                        val rel = byId[relId] ?: return@forEach
                        val stepVal = (rel.numericValue ?: rel.minValue ?: 0.0).roundToInt()
                        sliderBindings[pref]?.syncFromSnapshot(stepVal, rel.isOnline)
                    }
                    relatedSelectPrefs.forEach { (relId, optMap) ->
                        val rel = byId[relId] ?: return@forEach
                        optMap.forEach { (opt, pref) ->
                            dp.twoStateSetChecked.invoke(pref, opt.equals(rel.state, ignoreCase = true))
                            dp.prefSetEnabled.invoke(pref, rel.isOnline)
                        }
                    }
                    relatedButtonPrefs.forEach { (relId, pref) ->
                        val rel = byId[relId] ?: return@forEach
                        dp.prefSetEnabled.invoke(pref, rel.isOnline)
                    }
                    relatedSensorPrefs.forEach { (relId, pref) ->
                        val rel = byId[relId] ?: return@forEach
                        dp.prefSetSummary.invoke(pref, formatRelatedState(modRes, rel))
                    }
                }

                infoPref?.let { info ->
                    val domainText = modRes?.let { MyDevicesStatusFormatter.formatDomainLabel(it, device.domain) }
                        ?: device.domain.wireName
                    val summary = if (device.areaName.isNotBlank()) {
                        "${device.entityId} · $domainText · ${device.areaName}"
                    } else {
                        "${device.entityId} · $domainText"
                    }
                    dp.prefSetSummary.invoke(info, summary)
                }
            } finally {
                isBinding = false
            }
        }

        fun promptRemoveDevice(dp: DetailPanelHandles) {
            val activity = runCatching { dp.fragRequireActivity.invoke(hostFrag) as? Activity }.getOrNull()
                ?: return
            val modRes = runCatching { ModuleResources.get(activity) }.getOrNull() ?: return
            val name = currentDevice()?.name ?: entityId
            showCouiConfirmDialog(
                dp = dp,
                activity = activity,
                title = null,
                message = modRes.getString(R.string.mydevices_panel_remove_confirm_msg, name),
                positiveText = modRes.getString(R.string.mydevices_panel_remove_action),
                negativeText = activity.getString(android.R.string.cancel),
            ) {
                MyDevicesBridgeClient.unselectDeviceAsync(entityId)
                runCatching { dp.pluginFragDismissPanel.invoke(hostFrag) }
            }
        }

        fun unbindViews() {
            stateTextView = null
        }

        private fun populateDomainControls(
            ctx: Context,
            modRes: android.content.res.Resources?,
            screen: Any,
            device: SmartDevice,
        ) {
            val controlCat = createCategory(ctx, screen, "ha_controls_cat", title = null)
            when (device.domain) {
                SmartDeviceDomain.LIGHT -> {
                    powerSwitchPref = addSwitchPref(
                        ctx = ctx,
                        category = controlCat,
                        key = "ha_power",
                        title = modRes?.getString(R.string.mydevices_domain_light) ?: "Light",
                        summary = MyDevicesStatusFormatter.formatStatus(modRes, device),
                        checked = device.isActive,
                        enabled = device.isOnline,
                    ) { checked ->
                        dispatch(if (checked) SmartActionType.TURN_ON else SmartActionType.TURN_OFF)
                    }
                    val initPct = stepperValueFor(device)
                    stepperPref = addSliderPref(
                        ctx = ctx,
                        category = controlCat,
                        key = "ha_brightness",
                        title = modRes?.getString(R.string.mydevices_panel_brightness) ?: "Brightness",
                        min = 0,
                        max = 100,
                        step = 1,
                        current = initPct,
                        enabled = device.isOnline,
                        formatSummary = { v -> "$v%" },
                    ) { nextStep ->
                        dispatch(SmartActionType.SET_BRIGHTNESS, value = nextStep.toString())
                    }
                }

                SmartDeviceDomain.SWITCH -> {
                    powerSwitchPref = addSwitchPref(
                        ctx = ctx,
                        category = controlCat,
                        key = "ha_power",
                        title = modRes?.getString(R.string.mydevices_domain_switch) ?: "Switch",
                        summary = MyDevicesStatusFormatter.formatStatus(modRes, device),
                        checked = device.isActive,
                        enabled = device.isOnline,
                    ) { checked ->
                        dispatch(if (checked) SmartActionType.TURN_ON else SmartActionType.TURN_OFF)
                    }
                }

                SmartDeviceDomain.CLIMATE -> {
                    val tempSummary = device.currentTemp?.let {
                        modRes?.getString(
                            R.string.mydevices_panel_current_temp,
                            MyDevicesStatusFormatter.formatDecimal(it),
                        )
                    } ?: device.entityId
                    powerSwitchPref = addSwitchPref(
                        ctx = ctx,
                        category = controlCat,
                        key = "ha_power",
                        title = modRes?.getString(R.string.mydevices_domain_climate) ?: "Climate",
                        summary = tempSummary,
                        checked = device.isActive,
                        enabled = device.isOnline,
                    ) { checked ->
                        dispatch(if (checked) SmartActionType.TURN_ON else SmartActionType.TURN_OFF)
                    }
                    val minT = (device.minTemp ?: 16.0).roundToInt()
                    val maxT = (device.maxTemp ?: 30.0).roundToInt().coerceAtLeast(minT + 1)
                    val curT = stepperValueFor(device).coerceIn(minT, maxT)
                    stepperPref = addSliderPref(
                        ctx = ctx,
                        category = controlCat,
                        key = "ha_target_temp",
                        title = modRes?.getString(R.string.mydevices_panel_target_temp) ?: "Target Temperature",
                        min = minT,
                        max = maxT,
                        step = 1,
                        current = curT,
                        enabled = device.isOnline,
                        formatSummary = { v -> "${v}°C" },
                    ) { nextTemp ->
                        dispatch(SmartActionType.SET_TEMPERATURE, value = nextTemp.toString())
                    }

                    if (device.hvacModes.isNotEmpty()) {
                        val modeCat = createCategory(
                            ctx,
                            screen,
                            "ha_hvac_modes_cat",
                            modRes?.getString(R.string.mydevices_panel_mode) ?: "Mode",
                        )
                        device.hvacModes.forEachIndexed { idx, rawMode ->
                            val label = modRes?.let { MyDevicesStatusFormatter.formatHvacMode(it, rawMode) }
                                ?: rawMode
                            val markPref = addMarkPref(
                                ctx = ctx,
                                category = modeCat,
                                key = "ha_hvac_mode_$idx",
                                title = label,
                                checked = rawMode.equals(device.state, ignoreCase = true),
                                enabled = device.isOnline,
                            ) {
                                isBinding = true
                                try {
                                    hvacModePrefs.forEach { (m, p) ->
                                        dp.twoStateSetChecked.invoke(p, m == rawMode)
                                    }
                                } finally {
                                    isBinding = false
                                }
                                dispatch(SmartActionType.SET_HVAC_MODE, mode = rawMode)
                            }
                            hvacModePrefs[rawMode] = markPref
                        }
                    }
                }

                SmartDeviceDomain.COVER -> {
                    val curPos = stepperValueFor(device)
                    stepperPref = addSliderPref(
                        ctx = ctx,
                        category = controlCat,
                        key = "ha_cover_pos",
                        title = modRes?.getString(R.string.mydevices_panel_cover_pos) ?: "Position",
                        min = 0,
                        max = 100,
                        step = 1,
                        current = curPos,
                        enabled = device.isOnline,
                        formatSummary = { v -> "$v%" },
                    ) { nextPos ->
                        dispatch(SmartActionType.SET_POSITION, value = nextPos.toString())
                    }
                    actionJumpPrefs += addJumpPref(
                        ctx = ctx,
                        category = controlCat,
                        key = "ha_cover_open",
                        title = modRes?.getString(R.string.mydevices_panel_cover_open) ?: "Open",
                        enabled = device.isOnline,
                    ) {
                        dispatch(SmartActionType.OPEN_COVER)
                    }
                    actionJumpPrefs += addJumpPref(
                        ctx = ctx,
                        category = controlCat,
                        key = "ha_cover_stop",
                        title = modRes?.getString(R.string.mydevices_panel_cover_stop) ?: "Stop",
                        enabled = device.isOnline,
                    ) {
                        dispatch(SmartActionType.STOP_COVER)
                    }
                    actionJumpPrefs += addJumpPref(
                        ctx = ctx,
                        category = controlCat,
                        key = "ha_cover_close",
                        title = modRes?.getString(R.string.mydevices_panel_cover_close) ?: "Close",
                        enabled = device.isOnline,
                    ) {
                        dispatch(SmartActionType.CLOSE_COVER)
                    }
                }

                SmartDeviceDomain.LOCK -> {
                    actionJumpPrefs += addJumpPref(
                        ctx = ctx,
                        category = controlCat,
                        key = "ha_lock_action",
                        title = modRes?.getString(R.string.mydevices_panel_lock_action) ?: "Lock",
                        enabled = device.isOnline,
                    ) {
                        dispatch(SmartActionType.LOCK)
                    }
                    actionJumpPrefs += addJumpPref(
                        ctx = ctx,
                        category = controlCat,
                        key = "ha_unlock_action",
                        title = modRes?.getString(R.string.mydevices_panel_unlock_action) ?: "Unlock",
                        enabled = device.isOnline,
                    ) {
                        confirmUnlock(device)
                    }
                }

                SmartDeviceDomain.SENSOR -> {
                    populateReadonlyRow(ctx, modRes, controlCat, device)
                }
            }
        }

        private fun populateReadonlyControls(
            ctx: Context,
            modRes: android.content.res.Resources?,
            screen: Any,
            device: SmartDevice?,
        ) {
            val cat = createCategory(ctx, screen, "ha_readonly_cat", title = null)
            populateReadonlyRow(ctx, modRes, cat, device)
        }

        private fun populateReadonlyRow(
            ctx: Context,
            modRes: android.content.res.Resources?,
            category: Any,
            device: SmartDevice?,
        ) {
            val title = if (device != null) {
                MyDevicesStatusFormatter.formatStatus(modRes, device)
            } else {
                modRes?.getString(R.string.mydevices_panel_device_unavailable) ?: "Device unavailable"
            }
            val summary = "$entityId · ${modRes?.getString(R.string.mydevices_panel_readonly) ?: "Read-only sensor"}"
            val infoRow = dp.couiPrefCtor.newInstance(ctx)
            dp.prefSetKey.invoke(infoRow, "ha_readonly_state")
            dp.prefSetTitle.invoke(infoRow, title)
            dp.prefSetSummary.invoke(infoRow, summary)
            dp.prefGroupAdd.invoke(category, infoRow)
            readonlyPref = infoRow
        }

        private fun populateRelatedControls(
            ctx: Context,
            modRes: android.content.res.Resources?,
            screen: Any,
            device: SmartDevice,
        ) {
            val interactive = device.relatedEntities.filter {
                it.kind == SmartRelatedKind.SWITCH ||
                    it.kind == SmartRelatedKind.NUMBER ||
                    it.kind == SmartRelatedKind.BUTTON
            }
            if (interactive.isNotEmpty()) {
                val moreCat = createCategory(
                    ctx,
                    screen,
                    "ha_related_controls_cat",
                    modRes?.getString(R.string.mydevices_panel_more_controls) ?: "More controls",
                )
                interactive.forEachIndexed { idx, rel ->
                    when (rel.kind) {
                        SmartRelatedKind.SWITCH -> {
                            relatedSwitchPrefs[rel.entityId] = addSwitchPref(
                                ctx = ctx,
                                category = moreCat,
                                key = "ha_rel_sw_$idx",
                                title = rel.name,
                                summary = formatRelatedState(modRes, rel),
                                checked = rel.isActive,
                                enabled = rel.isOnline,
                            ) { checked ->
                                dispatchEntity(
                                    rel.entityId,
                                    if (checked) SmartActionType.TURN_ON else SmartActionType.TURN_OFF,
                                )
                            }
                        }

                        SmartRelatedKind.NUMBER -> {
                            val minV = (rel.minValue ?: 0.0).roundToInt()
                            val maxV = (rel.maxValue ?: 100.0).roundToInt().coerceAtLeast(minV + 1)
                            val unitV = (rel.step ?: 1.0).roundToInt().coerceAtLeast(1)
                            val curV = (rel.numericValue ?: minV.toDouble()).roundToInt().coerceIn(minV, maxV)
                            relatedNumberPrefs[rel.entityId] = addSliderPref(
                                ctx = ctx,
                                category = moreCat,
                                key = "ha_rel_num_$idx",
                                title = rel.name,
                                min = minV,
                                max = maxV,
                                step = unitV,
                                current = curV,
                                enabled = rel.isOnline,
                                formatSummary = { v -> formatRelatedNumber(rel, v) },
                            ) { nextStep ->
                                dispatchEntity(
                                    rel.entityId,
                                    SmartActionType.SET_NUMBER,
                                    value = nextStep.toString(),
                                )
                            }
                        }

                        SmartRelatedKind.BUTTON -> {
                            relatedButtonPrefs[rel.entityId] = addJumpPref(
                                ctx = ctx,
                                category = moreCat,
                                key = "ha_rel_btn_$idx",
                                title = rel.name,
                                enabled = rel.isOnline,
                            ) {
                                dispatchEntity(rel.entityId, SmartActionType.PRESS)
                            }
                        }

                        else -> Unit
                    }
                }
            }

            device.relatedEntities
                .filter { it.kind == SmartRelatedKind.SELECT && it.options.isNotEmpty() }
                .forEachIndexed { selIdx, rel ->
                    val selectCat = createCategory(ctx, screen, "ha_rel_sel_cat_$selIdx", rel.name)
                    val optMap = linkedMapOf<String, Any>()
                    rel.options.forEachIndexed { optIdx, opt ->
                        optMap[opt] = addMarkPref(
                            ctx = ctx,
                            category = selectCat,
                            key = "ha_rel_sel_${selIdx}_$optIdx",
                            title = opt,
                            checked = opt.equals(rel.state, ignoreCase = true),
                            enabled = rel.isOnline,
                        ) {
                            isBinding = true
                            try {
                                optMap.forEach { (candidate, p) ->
                                    dp.twoStateSetChecked.invoke(p, candidate == opt)
                                }
                            } finally {
                                isBinding = false
                            }
                            dispatchEntity(rel.entityId, SmartActionType.SELECT_OPTION, mode = opt)
                        }
                    }
                    relatedSelectPrefs[rel.entityId] = optMap
                }

            val sensors = device.relatedEntities.filter { it.kind == SmartRelatedKind.SENSOR }
            if (sensors.isNotEmpty()) {
                val sensorCat = createCategory(
                    ctx,
                    screen,
                    "ha_related_sensors_cat",
                    modRes?.getString(R.string.mydevices_panel_device_status) ?: "Device status",
                )
                sensors.forEachIndexed { idx, rel ->
                    val row = dp.couiPrefCtor.newInstance(ctx)
                    dp.prefSetKey.invoke(row, "ha_rel_sensor_$idx")
                    dp.prefSetTitle.invoke(row, rel.name)
                    dp.prefSetSummary.invoke(row, formatRelatedState(modRes, rel))
                    dp.prefGroupAdd.invoke(sensorCat, row)
                    relatedSensorPrefs[rel.entityId] = row
                }
            }
        }

        private fun populateDeviceInfoSection(
            ctx: Context,
            modRes: android.content.res.Resources?,
            screen: Any,
            device: SmartDevice?,
        ) {
            val infoCat = createCategory(
                ctx,
                screen,
                "ha_device_info_cat",
                modRes?.getString(R.string.mydevices_panel_device_info) ?: "Device info",
            )
            val sourceLabel = resolveSourceAppLabel(ctx)
            val infoRow = dp.couiPrefCtor.newInstance(ctx)
            dp.prefSetKey.invoke(infoRow, "ha_device_meta")
            dp.prefSetTitle.invoke(infoRow, sourceLabel)
            val domainLabel = if (device != null && modRes != null) {
                MyDevicesStatusFormatter.formatDomainLabel(modRes, device.domain)
            } else {
                device?.domain?.wireName ?: ""
            }
            val summary = buildString {
                if (domainLabel.isNotBlank()) {
                    append(domainLabel)
                }
                if (!device?.areaName.isNullOrBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(device?.areaName)
                }
                val relCount = device?.relatedEntities?.size ?: 0
                if (relCount > 0 && modRes != null) {
                    if (isNotEmpty()) append(" · ")
                    append(modRes.getString(R.string.mydevices_device_related_count, relCount))
                }
            }
            dp.prefSetSummary.invoke(infoRow, summary)
            dp.prefGroupAdd.invoke(infoCat, infoRow)
            infoPref = infoRow

            addJumpPref(
                ctx = ctx,
                category = infoCat,
                key = "ha_open_in_app",
                title = modRes?.getString(R.string.mydevices_panel_open_in_app, sourceLabel)
                    ?: "Open in $sourceLabel",
                enabled = true,
            ) {
                openInSourceApp()
            }
        }

        private fun createCategory(ctx: Context, screen: Any, key: String, title: CharSequence?): Any {
            val cat = dp.couiPrefCatCtor.newInstance(ctx, null)
            dp.prefSetKey.invoke(cat, key)
            if (!title.isNullOrBlank()) {
                dp.prefSetTitle.invoke(cat, title)
            }
            // Attach category to attached PreferenceScreen before adding child preferences.
            dp.prefGroupAdd.invoke(screen, cat)
            return cat
        }

        private fun addSwitchPref(
            ctx: Context,
            category: Any,
            key: String,
            title: CharSequence,
            summary: CharSequence,
            checked: Boolean,
            enabled: Boolean,
            onChanged: (Boolean) -> Unit,
        ): Any {
            val pref = dp.couiSwitchPrefCtor.newInstance(ctx)
            dp.prefSetKey.invoke(pref, key)
            dp.prefSetTitle.invoke(pref, title)
            dp.prefSetSummary.invoke(pref, summary)
            dp.twoStateSetChecked.invoke(pref, checked)
            dp.prefSetEnabled.invoke(pref, enabled)
            dp.prefSetOnChangeListener.invoke(
                pref,
                newChangeListener(ctx) { _, newValue ->
                    if (isBinding) return@newChangeListener true
                    val target = newValue as? Boolean ?: return@newChangeListener false
                    onChanged(target)
                    true
                },
            )
            dp.prefGroupAdd.invoke(category, pref)
            return pref
        }

        private fun addSliderPref(
            ctx: Context,
            category: Any,
            key: String,
            title: CharSequence,
            min: Int,
            max: Int,
            step: Int,
            current: Int,
            enabled: Boolean,
            formatSummary: (Int) -> CharSequence,
            onSlide: (Int) -> Unit,
        ): Any {
            val pref = dp.couiPrefCtor.newInstance(ctx)
            val clamped = current.coerceIn(min, max)
            dp.prefSetKey.invoke(pref, key)
            dp.prefSetTitle.invoke(pref, title)
            dp.prefSetSummary.invoke(pref, formatSummary(clamped))
            dp.prefSetEnabled.invoke(pref, enabled)
            sliderBindings[pref] = SliderBinding(
                pref = pref,
                dp = dp,
                min = min,
                max = max,
                step = step.coerceAtLeast(1),
                current = clamped,
                enabled = enabled,
                formatSummary = formatSummary,
                onSlide = onSlide,
            )
            dp.prefGroupAdd.invoke(category, pref)
            return pref
        }

        private fun addMarkPref(
            ctx: Context,
            category: Any,
            key: String,
            title: CharSequence,
            checked: Boolean,
            enabled: Boolean,
            onSelect: () -> Unit,
        ): Any {
            val pref = dp.couiMarkPrefCtor.newInstance(ctx)
            dp.prefSetKey.invoke(pref, key)
            dp.prefSetTitle.invoke(pref, title)
            dp.twoStateSetChecked.invoke(pref, checked)
            dp.prefSetEnabled.invoke(pref, enabled)
            dp.prefSetOnChangeListener.invoke(
                pref,
                newChangeListener(ctx) { _, _ ->
                    if (!isBinding) {
                        onSelect()
                    }
                    // Suppress TwoStatePreference auto-toggle; selection state is synced explicitly.
                    false
                },
            )
            dp.prefGroupAdd.invoke(category, pref)
            return pref
        }

        private fun addJumpPref(
            ctx: Context,
            category: Any,
            key: String,
            title: CharSequence,
            enabled: Boolean,
            onClick: () -> Unit,
        ): Any {
            val pref = dp.couiJumpPrefCtor.newInstance(ctx)
            dp.prefSetKey.invoke(pref, key)
            dp.prefSetTitle.invoke(pref, title)
            dp.prefSetEnabled.invoke(pref, enabled)
            dp.prefSetOnClickListener.invoke(
                pref,
                newClickListener(ctx) {
                    onClick()
                    true
                },
            )
            dp.prefGroupAdd.invoke(category, pref)
            return pref
        }

        private fun newChangeListener(
            ctx: Context,
            handler: (Any?, Any?) -> Boolean,
        ): Any {
            val iface = dp.prefChangeListenerInterface
            return Proxy.newProxyInstance(
                iface.classLoader ?: ctx.classLoader,
                arrayOf(iface),
            ) { proxy, method, args ->
                when (method.name) {
                    dp.prefChangeListenerMethodName -> handler(args?.getOrNull(0), args?.getOrNull(1))
                    "equals" -> proxy === args?.getOrNull(0)
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "RealOSPrefChangeListener@${Integer.toHexString(System.identityHashCode(proxy))}"
                    else -> false
                }
            }
        }

        private fun newClickListener(
            ctx: Context,
            handler: (Any?) -> Boolean,
        ): Any {
            val iface = dp.prefClickListenerInterface
            return Proxy.newProxyInstance(
                iface.classLoader ?: ctx.classLoader,
                arrayOf(iface),
            ) { proxy, method, args ->
                when (method.name) {
                    dp.prefClickListenerMethodName -> handler(args?.getOrNull(0))
                    "equals" -> proxy === args?.getOrNull(0)
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "RealOSPrefClickListener@${Integer.toHexString(System.identityHashCode(proxy))}"
                    else -> false
                }
            }
        }

        private fun dispatch(
            action: SmartActionType,
            value: String? = null,
            mode: String? = null,
        ) {
            dispatchEntity(entityId, action, value, mode)
        }

        private fun dispatchEntity(
            targetEntityId: String,
            action: SmartActionType,
            value: String? = null,
            mode: String? = null,
        ) {
            MyDevicesBridgeClient.executeActionAsync(
                entityId = targetEntityId,
                action = action,
                value = value,
                mode = mode,
            ) { ok ->
                if (!ok) {
                    val ctx = appContext ?: return@executeActionAsync
                    val msg = runCatching {
                        ModuleResources.get(ctx)?.getString(R.string.mydevices_panel_action_failed)
                    }.getOrNull() ?: return@executeActionAsync
                    mainHandler.post {
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        private fun openInSourceApp() {
            MyDevicesBridgeClient.openSourceAppAsync(entityId)
            runCatching { dp.pluginFragDismissPanel.invoke(hostFrag) }
        }

        private fun resolveSourceAppLabel(ctx: Context): String {
            val pkg = ControlsProviderClient.parseControlId(entityId)?.first?.packageName
            if (!pkg.isNullOrBlank()) {
                val label = runCatching {
                    val info = ctx.packageManager.getApplicationInfo(pkg, 0)
                    ctx.packageManager.getApplicationLabel(info).toString().trim()
                }.getOrNull()
                if (!label.isNullOrEmpty()) return label
            }
            return MyDevicesContract.VIRTUAL_APP_LABEL
        }

        private fun formatRelatedState(
            modRes: android.content.res.Resources?,
            rel: SmartRelatedEntity,
        ): String {
            if (!rel.isOnline) {
                return modRes?.getString(R.string.mydevices_state_offline) ?: "Offline"
            }
            return when (rel.kind) {
                SmartRelatedKind.SWITCH ->
                    if (rel.isActive) modRes?.getString(R.string.mydevices_state_on) ?: "On"
                    else modRes?.getString(R.string.mydevices_state_off) ?: "Off"
                SmartRelatedKind.NUMBER -> {
                    val v = rel.numericValue?.let { MyDevicesStatusFormatter.formatDecimal(it) } ?: rel.state
                    if (rel.unit.isNotEmpty()) "$v ${rel.unit}" else v
                }
                SmartRelatedKind.SENSOR -> {
                    if (rel.haDomain == "binary_sensor") {
                        if (rel.isActive) modRes?.getString(R.string.mydevices_state_on) ?: "On"
                        else modRes?.getString(R.string.mydevices_state_off) ?: "Off"
                    } else if (rel.unit.isNotEmpty()) {
                        "${rel.state} ${rel.unit}"
                    } else {
                        rel.state
                    }
                }
                else -> rel.state
            }
        }

        private fun formatRelatedNumber(rel: SmartRelatedEntity, stepValue: Int): String =
            if (rel.unit.isNotEmpty()) "$stepValue ${rel.unit}" else stepValue.toString()

        private fun confirmUnlock(device: SmartDevice) {
            val activity = runCatching { dp.fragRequireActivity.invoke(hostFrag) as? Activity }.getOrNull()
                ?: return
            val modRes = runCatching { ModuleResources.get(activity) }.getOrNull() ?: return
            showCouiConfirmDialog(
                dp = dp,
                activity = activity,
                title = modRes.getString(R.string.mydevices_panel_unlock_confirm_title, device.name),
                message = modRes.getString(R.string.mydevices_panel_unlock_confirm_msg),
                positiveText = modRes.getString(R.string.mydevices_panel_unlock_action),
                negativeText = activity.getString(android.R.string.cancel),
            ) {
                dispatch(SmartActionType.UNLOCK)
            }
        }

        private fun currentDevice(): SmartDevice? =
            MyDevicesBridgeClient.getDeviceById(entityId) ?: fallbackDevice

        private fun stepperValueFor(device: SmartDevice): Int = when (device.domain) {
            SmartDeviceDomain.LIGHT -> (device.brightnessPct ?: if (device.isActive) 100 else 0).coerceIn(0, 100)
            SmartDeviceDomain.CLIMATE -> (device.targetTemp ?: 24.0).roundToInt()
            SmartDeviceDomain.COVER -> (device.coverPosition ?: if (device.isActive) 100 else 0).coerceIn(0, 100)
            else -> 0
        }

        private fun resolveContext(): Context? =
            runCatching { dp.fragRequireContext.invoke(hostFrag) as? Context }.getOrNull() ?: appContext

        private fun resolveSecondaryTextColor(ctx: Context): Int {
            val tv = TypedValue()
            val attrId = ctx.resources.getIdentifier("couiColorLabelSecondary", "attr", ctx.packageName)
            if (attrId != 0 && ctx.theme.resolveAttribute(attrId, tv, true) && tv.data != 0) {
                return tv.data
            }
            return 0xFF8E8E93.toInt()
        }

        private fun dpToPx(ctx: Context, dp: Int): Int =
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                dp.toFloat(),
                ctx.resources.displayMetrics,
            ).roundToInt()
    }
}
