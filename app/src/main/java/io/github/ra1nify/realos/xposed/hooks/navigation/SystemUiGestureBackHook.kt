package io.github.ra1nify.realos.xposed.hooks.navigation

import android.graphics.Paint
import android.os.SystemClock
import io.github.ra1nify.realos.util.RealOSLog as Log
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicInteger
import io.github.ra1nify.realos.navigation.NavigationLiveConfig
import io.github.ra1nify.realos.navigation.SystemUiConfig

/**
 * Side gesture back arrow customization hook (Layer 3).
 */
object SystemUiGestureBackHook {

    private const val TAG = "RealOS-SysUiGestureBack"
    /** Per-gesture exclusion latch, set by the onDownEvent intercept and cleared at DOWN/UP. */
    private val gestureExcluded = ThreadLocal<Boolean>()
    private val gestureExcludedAtMs = ThreadLocal<Long>()

    /** Safety expiry for the latch if a clear point is ever missed. */
    private const val EXCLUDED_LATCH_TTL_MS = 3000L

    fun reset() {
        gestureExcluded.remove()
        gestureExcludedAtMs.remove()
    }

    private fun clearExclusionLatch() {
        gestureExcluded.remove()
        gestureExcludedAtMs.remove()
    }

    private fun isGestureExcluded(): Boolean {
        if (gestureExcluded.get() != true) return false
        val at = gestureExcludedAtMs.get() ?: return false
        if (SystemClock.uptimeMillis() - at > EXCLUDED_LATCH_TTL_MS) {
            clearExclusionLatch()
            return false
        }
        return true
    }

    fun install(module: XposedModule, classLoader: ClassLoader, handles: SystemUiHandles) {
        module.log(Log.INFO, TAG, "install() enter (SystemUI)")
        SystemUiConfig.prime(module)

        if (!handles.canHookGestureBack) {
            module.log(Log.WARN, TAG, "fail closed: Gesture back symbols missing, skipping hook")
            return
        }

        SystemUiGestureVibrateHook.install(module, classLoader, handles)
        installCreateIconHook(module, handles)
        SystemUiGestureAppearanceHook.install(module, classLoader, handles)
        installExclusionZoneHook(module, handles)

        installProbes(module, handles)
    }

    private fun installCreateIconHook(
        module: XposedModule,
        handles: SystemUiHandles
    ) {
        val createIcon = handles.managerCreateIconMethod
        if (createIcon == null) {
            module.log(Log.WARN, TAG, "createIcon() method missing -> appearance/alpha hook disabled")
            return
        }
        if (handles.managerViewFields.isEmpty()) {
            module.log(Log.WARN, TAG, "SideGestureNavView fields in manager missing -> appearance hook disabled")
            return
        }
        runCatching {
            module.hook(createIcon).intercept { chain ->
                val r = chain.proceed()
                try {
                    SystemUiGestureAppearanceHook.applyTo(module, handles, chain.thisObject)
                } catch (t: Throwable) {
                    module.log(Log.WARN, TAG, "Post-createIcon handling failed", t)
                }
                r
            }
            module.log(Log.INFO, TAG, "Hooked SideGestureViewManager#createIcon")
        }.onFailure { module.log(Log.ERROR, TAG, "createIcon hook failed", it) }
    }

    /**
     * Diagnostic probe: observation only, **installed in debug builds only**.
     *
     * Default log cap is 3 records.
     */
    private fun installProbes(module: XposedModule, handles: SystemUiHandles) {
        if (!io.github.ra1nify.realos.BuildConfig.DEBUG) return

        fun probe(label: String, method: Method?, cap: Int = 3) {
            if (method == null) {
                module.log(Log.WARN, TAG, "Probe target missing: $label")
                return
            }
            val hits = AtomicInteger(0)
            runCatching {
                module.hook(method).intercept { chain ->
                    val r = chain.proceed()
                    val n = hits.incrementAndGet()
                    if (n <= cap) {
                        module.log(Log.INFO, TAG, "Probe hit: $label (#$n/$cap)")
                    }
                    r
                }
                module.log(Log.INFO, TAG, "Probe installed: $label")
            }.onFailure { module.log(Log.ERROR, TAG, "Probe install failed: $label", it) }
        }

        probe("SideGestureViewManager#createView", handles.managerCreateViewMethod)
        probe("SideGestureNavView#onDraw", handles.navViewOnDrawMethod, cap = 3)
    }

    private fun installExclusionZoneHook(
        module: XposedModule,
        handles: SystemUiHandles
    ) {
        val managerOnDown = handles.managerOnDownEventMethod ?: run {
            module.log(Log.WARN, TAG, "SideGestureViewManager#onDownEvent missing -> exclusion zone disabled")
            return
        }
        val shouldRespond = handles.detectorShouldRespondMethod
        val onMotion = handles.detectorOnMotionEventMethod
        if (shouldRespond == null || onMotion == null) {
            module.log(Log.WARN, TAG, "SideGestureDetector gate symbols missing -> exclusion zone disabled")
            return
        }

        // Gesture lifecycle: clear the latch at DOWN, clear again after UP/CANCEL.
        runCatching {
            module.hook(onMotion).intercept { chain ->
                val event = chain.args.getOrNull(0) as? android.view.MotionEvent
                val action = event?.actionMasked
                if (action == android.view.MotionEvent.ACTION_DOWN) {
                    clearExclusionLatch()
                }
                try {
                    chain.proceed()
                } finally {
                    if (action == android.view.MotionEvent.ACTION_UP ||
                        action == android.view.MotionEvent.ACTION_CANCEL
                    ) {
                        clearExclusionLatch()
                    }
                }
            }
            module.log(Log.INFO, TAG, "Hooked SideGestureDetector#onMotionEventImpl (exclusion lifecycle)")
        }.onFailure {
            module.log(Log.ERROR, TAG, "Exclusion lifecycle hook failed", it)
        }

        // The back action itself is gated by shouldRespondToGesture inside the detector:
        // blocking only the indicator dispatch (onDownEvent) hides the animation but the
        // detector still calls triggerBack() on UP. Force a false verdict while latched.
        runCatching {
            module.hook(shouldRespond).intercept { chain ->
                val orig = chain.proceed()
                if (orig == true && isGestureExcluded()) false else orig
            }
            module.log(Log.INFO, TAG, "Hooked SideGestureDetector#shouldRespondToGesture (exclusion gate)")
        }.onFailure {
            module.log(Log.ERROR, TAG, "Exclusion gate hook failed", it)
        }

        runCatching {
            module.hook(managerOnDown).intercept { chain ->
                val view = handles.managerViewFields.firstNotNullOfOrNull { f ->
                    runCatching { f.get(chain.thisObject) as? android.view.View }.getOrNull()
                }
                val ctx = view?.context
                val (minRatio, maxRatio) = ctx?.let { NavigationLiveConfig.snapshot(it).activeRange }
                    ?: SystemUiConfig.gestureActiveRange(ctx)

                if (minRatio > 0 || maxRatio < 100) {
                    val event = chain.args.getOrNull(1) as? android.view.MotionEvent
                    if (event != null) {
                        val rawY = event.rawY
                        val screenH = ctx?.resources?.displayMetrics?.heightPixels ?: 2400
                        val touchPctFromBottom = ((screenH - rawY) / screenH.toFloat()) * 100f

                        if (touchPctFromBottom < minRatio || touchPctFromBottom > maxRatio) {
                            gestureExcluded.set(true)
                            gestureExcludedAtMs.set(SystemClock.uptimeMillis())
                            module.log(
                                Log.INFO, TAG,
                                "Side gesture intercepted outside active zone: touchPctFromBottom=$touchPctFromBottom%"
                            )
                            return@intercept null
                        }
                    }
                }
                clearExclusionLatch()
                chain.proceed()
            }
            module.log(Log.INFO, TAG, "Hooked SideGestureViewManager#onDownEvent (exclusion zone)")
        }.onFailure {
            module.log(Log.ERROR, TAG, "Exclusion zone hook failed", it)
        }
    }
}
