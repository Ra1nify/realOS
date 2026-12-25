package io.github.ra1nify.realos.xposed.hooks.clockfont

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Caps the digital clock font height so a Flex glyph bottom stays above the
 * static deep-scenery foreground. Fail-open: any missing geometry keeps the host height.
 */
internal object ClockFontForegroundAvoidance {

    private const val TAG = "RealOS-ClockFontForeground"
    private const val TOP_BUCKETS = 64
    private const val ALPHA_THRESHOLD = 25
    private const val MIN_FONT_HEIGHT = 50
    private const val MARGIN_DP = 12f
    private const val HEIGHT_INTERCEPT = 0.748f
    private const val HEIGHT_SLOPE = 0.003462f
    private const val MEASURED_EXTRA_PX = 18f
    private const val DEFERRED_LAYOUT_MS = 400L
    private const val DEFERRED_LAYOUT_MAX_RETRY = 6

    private val pluginInstalled = AtomicBoolean(false)
    private val systemInstalled = AtomicBoolean(false)
    private val failureLogged = AtomicBoolean(false)

    @Volatile
    private var moduleRef: XposedModule? = null

    @Volatile
    private var pluginMethods: PluginMethods? = null

    @Volatile
    private var deepField: Field? = null

    @Volatile
    private var deepViewRef: WeakReference<ImageView>? = null

    @Volatile
    private var profile: Profile? = null

    @Volatile
    private var profileLogKey: String? = null

    private val safeCache = ConcurrentHashMap<String, Int>()
    private val lastLogged = Collections.synchronizedMap(WeakHashMap<View, Int>())
    private val reapplyPending =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    private val layoutOverrideLast =
        Collections.synchronizedMap(WeakHashMap<View, Typeface>())
    private val diagLast = Collections.synchronizedMap(WeakHashMap<View, String>())
    private val diagSetterFailed = AtomicBoolean(false)
    private val deferredLayoutRuns = Collections.synchronizedMap(WeakHashMap<View, Runnable>())
    private val deferredLayoutAttempts = Collections.synchronizedMap(WeakHashMap<View, Int>())

    private data class PluginMethods(
        val setFontHeight: Method,
        val setExpectedFontHeight: Method?,
        val getFontHeight: Method?,
        val getFamily: Method,
        val getDigitalViews: Method,
        val getVisible: Method,
        val clockClass: Class<*>?,
        val applyMethod: Method?,
        val measuredHeightField: Field?,
        val setLayoutTypefaceOverride: Method?
    )

    private class Profile(
        val bitmapRef: WeakReference<Bitmap>,
        val width: Int,
        val height: Int,
        val tops: IntArray,
        val globalTop: Int,
        val key: String
    )

    private data class RectPx(val left: Int, val top: Int, val right: Int, val bottom: Int)

    fun installPlugin(module: XposedModule, loader: ClassLoader, symbols: ClockFontPluginSymbols) {
        if (!pluginInstalled.compareAndSet(false, true)) return
        moduleRef = module

        val setFontHeight = symbols.clockTimeViewSetFontHeight?.restore(loader)
        val getFamily = symbols.clockTimeViewGetConfigFamilyName?.restore(loader)
        val getDigitalViews = symbols.clockTimeViewGetDigitalTimeViews?.restore(loader)
        val getVisible = symbols.digitalTimeViewGetVisibleTextView?.restore(loader)
        val clockClass = symbols.clockTimeViewClass?.restore(loader)
        if (setFontHeight == null || getFamily == null || getDigitalViews == null || getVisible == null ||
            clockClass == null
        ) {
            pluginInstalled.set(false)
            logStatus(module, "clockfont_fgavoid_set_font_height", "MISSING", "ClockTimeView setters")
            return
        }

        val applyMethod = symbols.digitalTimeViewApplyMethod?.restore(loader)
        val measuredField = symbols.digitalTimeViewMeasuredHeightField?.restore(loader)
        val methods = PluginMethods(
            setFontHeight = setFontHeight,
            setExpectedFontHeight = symbols.clockTimeViewSetExpectedFontHeight?.restore(loader),
            getFontHeight = symbols.clockTimeViewGetFontHeight?.restore(loader),
            getFamily = getFamily,
            getDigitalViews = getDigitalViews,
            getVisible = getVisible,
            clockClass = clockClass,
            applyMethod = applyMethod,
            measuredHeightField = measuredField,
            setLayoutTypefaceOverride =
                symbols.digitalTimeViewSetLayoutTypefaceOverride?.restore(loader)
        )
        pluginMethods = methods

        ClockFontHookSupport.safeHook(module, setFontHeight, "clockfont_fgavoid_set_font_height") { chain ->
            onSetFontHeight(chain, methods)
        }
        methods.setExpectedFontHeight?.let { expected ->
            ClockFontHookSupport.safeHook(
                module,
                expected,
                "clockfont_fgavoid_set_expected_font_height"
            ) { chain ->
                onSetExpected(chain, methods)
            }
        }
        if (applyMethod != null) {
            ClockFontHookSupport.safeHook(module, applyMethod, "clockfont_fgavoid_apply_typeface") { chain ->
                onDigitalApply(chain, methods)
            }
        } else {
            logStatus(module, "clockfont_fgavoid_apply_typeface", "MISSING", "DigitalTimeView apply")
        }
        logStatus(module, "clockfont_fgavoid_set_font_height", "FOUND", null)
    }

    fun installSystem(module: XposedModule, loader: ClassLoader, symbols: ClockFontSystemSymbols) {
        if (!systemInstalled.compareAndSet(false, true)) return
        moduleRef = module

        val addMethod = symbols.deepSceneryAddViewMethod?.restore(loader)
        val field = symbols.deepSceneryViewField?.restore(loader)
        if (addMethod == null || field == null) {
            systemInstalled.set(false)
            logStatus(module, "clockfont_fgavoid_deep_scenery", "MISSING", "deep scenery view")
            return
        }
        field.isAccessible = true
        deepField = field

        ClockFontHookSupport.safeHook(module, addMethod, "clockfont_fgavoid_deep_scenery") { chain ->
            val result = chain.proceed()
            runCatching { onDeepSceneryAdded(chain.args.getOrNull(0)) }
                .onFailure {
                    if (failureLogged.compareAndSet(false, true)) {
                        logStatus(module, "clockfont_foreground", "ERROR", it.message)
                    }
                }
            result
        }
    }

    fun resetPlugin() {
        pluginInstalled.set(false)
        pluginMethods = null
        lastLogged.clear()
        reapplyPending.clear()
        layoutOverrideLast.clear()
        diagLast.clear()
        synchronized(deferredLayoutRuns) {
            for ((view, run) in deferredLayoutRuns) view.removeCallbacks(run)
            deferredLayoutRuns.clear()
        }
        deferredLayoutAttempts.clear()
    }

    fun resetSystem() {
        systemInstalled.set(false)
        deepField = null
        deepViewRef = null
        profile = null
        profileLogKey = null
        safeCache.clear()
        failureLogged.set(false)
    }

    fun reset() {
        resetPlugin()
        resetSystem()
        moduleRef = null
    }

    private fun onSetFontHeight(chain: XposedInterface.Chain, methods: PluginMethods): Any? {
        val view = chain.thisObject as? View ?: return chain.proceed()
        val current = (chain.args.getOrNull(0) as? Number)?.toInt() ?: return chain.proceed()
        // Height capping is per digit in the apply hook; here we only retry
        // once digits are laid out so the per-digit cap can be computed.
        if (ClockFontHost.isForegroundAvoidEnabled() &&
            hasForegroundProfile() && !hasLaidOutDigits(view, methods)
        ) {
            scheduleReapply(view, methods.setFontHeight, current.toFloat())
        }
        return chain.proceed()
    }

    private fun onSetExpected(chain: XposedInterface.Chain, methods: PluginMethods): Any? {
        val view = chain.thisObject as? View ?: return chain.proceed()
        val result = chain.proceed()
        if (ClockFontHost.isForegroundAvoidEnabled() &&
            hasForegroundProfile() && !hasLaidOutDigits(view, methods)
        ) {
            scheduleExpectedReapply(view, methods)
        }
        return result
    }

    private fun onDigitalApply(chain: XposedInterface.Chain, methods: PluginMethods): Any? {
        val digitalView = chain.args.getOrNull(0) as? View ?: return chain.proceed()
        val family = chain.args.getOrNull(1) as? String ?: return chain.proceed()
        val weight = (chain.args.getOrNull(2) as? Number)?.toInt() ?: return chain.proceed()
        val height = (chain.args.getOrNull(3) as? Number)?.toInt() ?: return chain.proceed()
        val typeface = chain.args.getOrNull(4) as? Typeface ?: return chain.proceed()
        val isFlex = ClockFontHost.isFlex(family)
        if (!isFlex || !ClockFontHost.isForegroundAvoidEnabled()) return chain.proceed()
        disableClipping(digitalView, methods)

        val progressPath = chain.args.getOrNull(5) as? Boolean ?: false
        var effectiveHeight = height
        var effectiveTypeface = typeface
        var substituted = false
        if (height > MIN_FONT_HEIGHT) {
            val clockView = findClockTimeView(digitalView, methods)
            if (clockView != null) {
                val capped = runCatching {
                    capHeightForDigit(clockView, digitalView, height, family, "apply")
                }.getOrDefault(height)
                if (capped != height) {
                    val cappedTypeface = ClockFontHost.buildTypeface(
                        digitalView.context,
                        family,
                        weight,
                        capped,
                        "ForegroundApply"
                    )
                    if (cappedTypeface != null) {
                        effectiveHeight = capped
                        effectiveTypeface = cappedTypeface
                        substituted = true
                        val newArgs = Array(chain.args.size) { index -> chain.args[index] }
                        newArgs[3] = capped
                        newArgs[4] = cappedTypeface
                        val result = chain.proceed(newArgs)
                        syncMeasuredHeight(digitalView, methods, effectiveHeight, progressPath, substituted)
                        syncLayoutTypeface(digitalView, methods, effectiveTypeface, progressPath)
                        ensureMeasuredHeight(digitalView, methods, effectiveHeight, progressPath)
                        logDiag(digitalView, methods, effectiveHeight, progressPath, substituted)
                        return result
                    }
                }
            }
        }

        val result = chain.proceed()
        syncMeasuredHeight(digitalView, methods, effectiveHeight, progressPath, substituted)
        syncLayoutTypeface(digitalView, methods, effectiveTypeface, progressPath)
        ensureMeasuredHeight(digitalView, methods, effectiveHeight, progressPath)
        logDiag(digitalView, methods, effectiveHeight, progressPath, substituted)
        return result
    }

    private fun ensureMeasuredHeight(
        digitalView: View,
        methods: PluginMethods,
        effectiveHeight: Int,
        progressPath: Boolean
    ) {
        if (!progressPath) return
        runCatching {
            val leaf = methods.getVisible.invoke(digitalView) as? TextView ?: return
            val textSize = leaf.textSize
            if (textSize <= 0f) return
            val needed = (textSize * (HEIGHT_INTERCEPT + HEIGHT_SLOPE * effectiveHeight))
                .roundToInt() + MEASURED_EXTRA_PX.toInt()
            val lp = digitalView.layoutParams ?: return
            if (lp.height >= needed) return
            if (needed <= digitalView.height) return
            lp.height = needed
            digitalView.layoutParams = lp
            forceMeasureLayout(digitalView, needed)
            scheduleDeferredLayout(digitalView)
        }
    }

    private fun forceMeasureLayout(digitalView: View, neededHeight: Int) {
        // Host layout is suppressed during the transition; grow bounds now so
        // the growing glyph is not clipped mid-animation.
        runCatching {
            val width = digitalView.width
            if (width <= 0) return
            val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(neededHeight, View.MeasureSpec.EXACTLY)
            digitalView.measure(widthSpec, heightSpec)
            digitalView.layout(
                digitalView.left,
                digitalView.top,
                digitalView.left + digitalView.measuredWidth,
                digitalView.top + digitalView.measuredHeight
            )
        }
    }

    private fun scheduleDeferredLayout(digitalView: View) {
        val existing = synchronized(deferredLayoutRuns) { deferredLayoutRuns[digitalView] }
        if (existing != null) {
            synchronized(deferredLayoutAttempts) { deferredLayoutAttempts[digitalView] = 0 }
            digitalView.removeCallbacks(existing)
            digitalView.postDelayed(existing, DEFERRED_LAYOUT_MS)
            return
        }
        lateinit var run: Runnable
        run = Runnable {
            runCatching { digitalView.requestLayout() }
            val lpHeight = digitalView.layoutParams?.height ?: -2
            val attempt = synchronized(deferredLayoutAttempts) {
                deferredLayoutAttempts[digitalView] ?: 0
            }
            if (digitalView.height < lpHeight && attempt < DEFERRED_LAYOUT_MAX_RETRY) {
                synchronized(deferredLayoutAttempts) {
                    deferredLayoutAttempts[digitalView] = attempt + 1
                }
                digitalView.postDelayed(run, DEFERRED_LAYOUT_MS)
            } else {
                synchronized(deferredLayoutRuns) {
                    if (deferredLayoutRuns[digitalView] === run) deferredLayoutRuns.remove(digitalView)
                }
                synchronized(deferredLayoutAttempts) { deferredLayoutAttempts.remove(digitalView) }
            }
        }
        synchronized(deferredLayoutRuns) { deferredLayoutRuns[digitalView] = run }
        synchronized(deferredLayoutAttempts) { deferredLayoutAttempts[digitalView] = 0 }
        digitalView.postDelayed(run, DEFERRED_LAYOUT_MS)
    }

    private fun logDiag(
        digitalView: View,
        methods: PluginMethods,
        effectiveHeight: Int,
        progressPath: Boolean,
        substituted: Boolean
    ) {
        if (!progressPath) return
        runCatching {
            val leaf = methods.getVisible.invoke(digitalView) as? TextView ?: return
            val fm = leaf.paint.fontMetricsInt
            val group = digitalView as? android.view.ViewGroup
            val hasEffect = runCatching {
                View::class.java.getMethod("getRenderEffect").invoke(leaf) != null
            }.getOrDefault(false)
            val key = "eff=$effectiveHeight sub=$substituted dtvH=${digitalView.height} " +
                "dtvMH=${digitalView.measuredHeight} lpH=${digitalView.layoutParams?.height} " +
                "leafH=${leaf.height} leafMH=${leaf.measuredHeight} base=${leaf.baseline} " +
                "ts=${leaf.textSize.roundToInt()} fmTop=${fm.top} fmBot=${fm.bottom} " +
                "fmAsc=${fm.ascent} fmDesc=${fm.descent} layer=${leaf.layerType} " +
                "re=$hasEffect clipDtv=${group?.clipChildren}"
            val previous = synchronized(diagLast) { diagLast[digitalView] }
            if (previous == key) return
            synchronized(diagLast) { diagLast[digitalView] = key }
            val message = "HookPoint[clockfont_fgavoid_diag] state=FOUND $key"
            Log.i(TAG, message)
            moduleRef?.let { runCatching { it.log(Log.INFO, TAG, message) } }
        }
    }

    private fun syncLayoutTypeface(
        digitalView: View,
        methods: PluginMethods,
        typeface: Typeface,
        progressPath: Boolean
    ) {
        if (!progressPath) return
        val setter = methods.setLayoutTypefaceOverride ?: return
        runCatching {
            val previous = synchronized(layoutOverrideLast) { layoutOverrideLast[digitalView] }
            if (previous === typeface) return@runCatching
            synchronized(layoutOverrideLast) { layoutOverrideLast[digitalView] = typeface }
            setter.invoke(digitalView, typeface)
            digitalView.requestLayout()
        }.onFailure {
            if (diagSetterFailed.compareAndSet(false, true)) {
                val message = "HookPoint[clockfont_fgavoid_diag] state=ERROR setter=${it.javaClass.simpleName}:${it.message}"
                Log.w(TAG, message)
                moduleRef?.let { runCatching { it.log(Log.WARN, TAG, message) } }
            }
        }
    }

    private fun disableClipping(digitalView: View, methods: PluginMethods) {
        var node: View? = digitalView
        while (node is android.view.ViewGroup) {
            if (node.javaClass.name == "android.view.DecorView") break
            if (node.clipChildren) node.clipChildren = false
            if (node.clipToPadding) node.clipToPadding = false
            node = node.parent as? View
        }
    }

    private fun syncMeasuredHeight(
        digitalView: View,
        methods: PluginMethods,
        effectiveHeight: Int,
        progressPath: Boolean,
        substituted: Boolean
    ) {
        if (!progressPath || !substituted) return
        val field = methods.measuredHeightField ?: return
        runCatching {
            if (field.getInt(digitalView) != effectiveHeight) {
                field.setInt(digitalView, effectiveHeight)
                digitalView.requestLayout()
            }
        }
    }

    private fun findClockTimeView(view: View, methods: PluginMethods): View? {
        var current: View? = view
        val clockClass = methods.clockClass
        while (current != null) {
            if (clockClass != null) {
                if (clockClass.isInstance(current)) return current
            } else if (current.javaClass.simpleName == "ClockTimeView") {
                return current
            }
            current = current.parent as? View
        }
        return null
    }

    private fun scheduleExpectedReapply(view: View, methods: PluginMethods) {
        val getter = methods.getFontHeight ?: return
        if (!reapplyPending.add(view)) return
        view.post {
            reapplyPending.remove(view)
            runCatching {
                val actual = (getter.invoke(view) as? Number)?.toInt() ?: return@runCatching
                methods.setFontHeight.invoke(view, actual.toFloat())
            }
        }
    }

    private fun scheduleReapply(view: View, method: Method, vararg args: Any?) {
        if (!reapplyPending.add(view)) return
        view.post {
            reapplyPending.remove(view)
            runCatching { method.invoke(view, *args) }
        }
    }

    private fun onDeepSceneryAdded(controller: Any?) {
        val field = deepField ?: return
        val view = field.get(controller) as? ImageView ?: return
        deepViewRef = WeakReference(view)
        profile = null

        val bitmap = (view.drawable as? BitmapDrawable)?.bitmap ?: return
        if (bitmap.isRecycled) return
        val computed = computeProfile(bitmap) ?: return
        profile = computed
        safeCache.clear()

        if (profileLogKey != computed.key) {
            profileLogKey = computed.key
            val message = "HookPoint[clockfont_foreground] state=FOUND " +
                "bitmap=${bitmap.width}x${bitmap.height} globalTop=${computed.globalTop}"
            Log.i(TAG, message)
            moduleRef?.let { runCatching { it.log(Log.INFO, TAG, message) } }
        }
    }

    private fun computeProfile(bitmap: Bitmap): Profile? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        val width = bitmap.width
        val height = bitmap.height
        val tops = IntArray(TOP_BUCKETS) { Int.MAX_VALUE }
        val xStep = max(1, width / 512)
        val yStep = max(1, height / 800)
        val row = IntArray(width)
        var y = 0
        while (y < height) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1)
            var x = 0
            while (x < width) {
                if ((row[x] ushr 24) > ALPHA_THRESHOLD) {
                    val bucket = (x * TOP_BUCKETS / width).coerceIn(0, TOP_BUCKETS - 1)
                    if (y < tops[bucket]) tops[bucket] = y
                }
                x += xStep
            }
            y += yStep
        }
        val globalTop = tops.filter { it != Int.MAX_VALUE }.minOrNull() ?: return null
        val key = "${System.identityHashCode(bitmap)}:${width}x${height}"
        return Profile(WeakReference(bitmap), width, height, tops, globalTop, key)
    }

    private fun capHeightForDigit(
        clockView: View,
        digitalView: View,
        current: Int,
        familyHint: String?,
        source: String
    ): Int {
        if (current <= MIN_FONT_HEIGHT) return current
        if (!ClockFontHost.isForegroundAvoidEnabled()) return current
        val methods = pluginMethods ?: return current

        val deepView = deepViewRef?.get() ?: return current
        val prof = profile ?: return current
        val bitmap = prof.bitmapRef.get() ?: return current
        val shown = (deepView.drawable as? BitmapDrawable)?.bitmap ?: return current
        if (shown !== bitmap || bitmap.isRecycled) return current
        if (deepView.width <= 0 || deepView.height <= 0 || !deepView.isAttachedToWindow) return current

        val family = familyHint
            ?: runCatching { methods.getFamily.invoke(clockView) as? String }.getOrNull()
        if (family.isNullOrBlank() || !ClockFontHost.isFlex(family)) return current

        val alpha = foregroundAlpha(deepView)
        if (alpha <= 0.01f) return current

        val leaf = runCatching { methods.getVisible.invoke(digitalView) as? TextView }
            .getOrNull() ?: return current
        if (leaf.width <= 0 || leaf.height <= 0) return current
        val textSize = leaf.textSize
        if (textSize <= 0f) return current

        val location = IntArray(2)
        leaf.getLocationOnScreen(location)
        val rect = RectPx(
            location[0],
            location[1],
            location[0] + leaf.width,
            location[1] + leaf.height
        )
        val fgTop = foregroundTop(deepView, prof, rect) ?: return current
        val scale = ancestorScale(clockView).coerceAtLeast(0.01f)
        val margin = (MARGIN_DP * clockView.resources.displayMetrics.density).roundToInt()
        val diffBucket = (((fgTop - rect.top) / scale).roundToInt() / 32)
        val cacheKey = "${prof.key}|ts=${textSize.roundToInt()}|diff=$diffBucket|" +
            "lb=${rect.left / 64}|deep=${deepView.width}x${deepView.height}"
        val safeAbsolute = safeCache[cacheKey] ?: computeAbsoluteSafe(rect, textSize, fgTop, scale, margin)
            .also { safeCache[cacheKey] = it }
        if (safeAbsolute >= current) return current

        val rawEffective = current + (safeAbsolute - current) * alpha
        val effective = ((rawEffective / 10f).roundToInt() * 10).coerceIn(MIN_FONT_HEIGHT, current)
        if (effective < current) logCap(digitalView, current, effective, safeAbsolute, fgTop, alpha, source)
        return effective
    }

    private fun computeAbsoluteSafe(
        rect: RectPx,
        textSize: Float,
        fgTop: Int,
        scale: Float,
        margin: Int
    ): Int {
        val localHeightPx = (rect.bottom - rect.top) / scale
        val desiredLocalHeightPx = (fgTop - margin - rect.top) / scale
        if (desiredLocalHeightPx >= localHeightPx) return Int.MAX_VALUE
        val measuredHeightPx = desiredLocalHeightPx - MEASURED_EXTRA_PX
        if (measuredHeightPx <= 0f) return MIN_FONT_HEIGHT
        return (((measuredHeightPx / textSize) - HEIGHT_INTERCEPT) / HEIGHT_SLOPE)
            .roundToInt()
            .coerceIn(MIN_FONT_HEIGHT, 1000)
    }

    private fun hasForegroundProfile(): Boolean {
        val view = deepViewRef?.get() ?: return false
        val prof = profile ?: return false
        val bitmap = prof.bitmapRef.get() ?: return false
        val shown = (view.drawable as? BitmapDrawable)?.bitmap ?: return false
        return shown === bitmap && !bitmap.isRecycled
    }

    private fun hasLaidOutDigits(clockView: View, methods: PluginMethods): Boolean =
        digitalTextViews(clockView, methods).isNotEmpty()

    private fun digitalTextViews(clockView: View, methods: PluginMethods): List<TextView> {
        val views = runCatching { methods.getDigitalViews.invoke(clockView) as? List<*> }
            .getOrNull() ?: return emptyList()
        return views.mapNotNull { digitalView ->
            runCatching { methods.getVisible.invoke(digitalView) as? TextView }.getOrNull()
        }.filter { it.width > 0 && it.height > 0 }
    }

    private fun foregroundAlpha(deepView: ImageView): Float {
        if (deepView.visibility != View.VISIBLE) return 0f
        var alpha = deepView.alpha
        var parent: View? = deepView.parent as? View
        while (parent is View) {
            alpha *= parent.alpha
            if (alpha <= 0.01f) break
            parent = parent.parent as? View
        }
        return alpha.coerceIn(0f, 1f)
    }

    private fun ancestorScale(view: View): Float {
        var scale = view.scaleX
        var parent: View? = view.parent as? View
        while (parent is View) {
            scale *= parent.scaleX
            if (abs(scale) < 0.01f) break
            parent = parent.parent as? View
        }
        return scale
    }

    private fun foregroundTop(deepView: ImageView, prof: Profile, rect: RectPx): Int? {
        val matrix = effectiveMatrix(deepView, prof.width, prof.height) ?: return null
        val location = IntArray(2)
        deepView.getLocationOnScreen(location)
        var result: Int? = null
        for (bucket in 0 until TOP_BUCKETS) {
            val topY = prof.tops[bucket]
            if (topY == Int.MAX_VALUE) continue
            val bx = (bucket + 0.5f) * prof.width / TOP_BUCKETS
            val pts = floatArrayOf(bx, topY.toFloat())
            matrix.mapPoints(pts)
            val sx = pts[0] + location[0]
            if (sx < rect.left || sx > rect.right) continue
            val sy = (pts[1] + location[1]).roundToInt()
            result = if (result == null) sy else min(result, sy)
        }
        return result
    }

    private fun effectiveMatrix(view: ImageView, bitmapWidth: Int, bitmapHeight: Int): Matrix? {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || view.width <= 0 || view.height <= 0) return null
        val viewWidth = view.width.toFloat()
        val viewHeight = view.height.toFloat()
        val bw = bitmapWidth.toFloat()
        val bh = bitmapHeight.toFloat()
        return when (view.scaleType) {
            ImageView.ScaleType.MATRIX -> Matrix(view.imageMatrix)
            ImageView.ScaleType.CENTER_CROP -> {
                val scale = max(viewWidth / bw, viewHeight / bh)
                Matrix().apply {
                    setScale(scale, scale)
                    postTranslate((viewWidth - bw * scale) / 2f, (viewHeight - bh * scale) / 2f)
                }
            }
            ImageView.ScaleType.FIT_CENTER -> {
                val scale = min(viewWidth / bw, viewHeight / bh)
                Matrix().apply {
                    setScale(scale, scale)
                    postTranslate((viewWidth - bw * scale) / 2f, (viewHeight - bh * scale) / 2f)
                }
            }
            ImageView.ScaleType.FIT_XY -> Matrix().apply { setScale(viewWidth / bw, viewHeight / bh) }
            ImageView.ScaleType.CENTER -> Matrix().apply {
                setScale(1f, 1f)
                postTranslate((viewWidth - bw) / 2f, (viewHeight - bh) / 2f)
            }
            else -> Matrix(view.imageMatrix)
        }
    }

    private fun logCap(
        view: View,
        current: Int,
        effective: Int,
        safeAbsolute: Int,
        fgTop: Int,
        alpha: Float,
        source: String
    ) {
        val previous = synchronized(lastLogged) { lastLogged[view] }
        if (previous == effective) return
        synchronized(lastLogged) { lastLogged[view] = effective }
        val message = "HookPoint[clockfont_foreground_avoid] state=FOUND source=$source " +
            "current=$current safe=$safeAbsolute effective=$effective alpha=$alpha fgTop=$fgTop"
        Log.i(TAG, message)
        moduleRef?.let { runCatching { it.log(Log.INFO, TAG, message) } }
    }

    private fun logStatus(module: XposedModule, key: String, state: String, detail: String?) {
        val message = "HookPoint[$key] state=$state" +
            if (detail.isNullOrBlank()) "" else " ($detail)"
        if (state == "FOUND") Log.i(TAG, message) else Log.w(TAG, message)
        runCatching {
            module.log(if (state == "FOUND") Log.INFO else Log.WARN, TAG, message)
        }
    }
}
