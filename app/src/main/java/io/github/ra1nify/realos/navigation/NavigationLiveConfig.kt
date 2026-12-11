package io.github.ra1nify.realos.navigation

import android.content.Context
import android.os.SystemClock
import io.github.libxposed.api.XposedModule

/**
 * Live-configuration channel for the navigation scope (SystemUI process).
 *
 * The authoritative store is Settings.System, so every direct read is a
 * ContentResolver binder call. Gesture callbacks (handle draw, pointer
 * rendering, per-gesture vibration) read through this holder instead: one
 * parsed snapshot, rebuilt at most every [TTL_MS] and forced by [refresh]
 * from the existing config-change broadcast receivers. The prime-snapshot
 * backed scalars (back enabled/alpha) ride along; [refresh] re-primes first
 * when a module is available.
 */
object NavigationLiveConfig {

    private const val TTL_MS = 500L

    class Snapshot(
        val appearance: GestureAppearance,
        val vibration: GestureVibrationConfig,
        val vibrateEnabled: Boolean,
        val activeRange: Pair<Int, Int>
    )

    @Volatile
    private var cached: Snapshot? = null

    @Volatile
    private var cachedAtMs: Long = 0L

    private val lock = Any()

    /** Returns the cached snapshot, rebuilding through Settings.System when stale. */
    fun snapshot(context: Context): Snapshot {
        val current = cached
        if (current != null && SystemClock.uptimeMillis() - cachedAtMs < TTL_MS) return current
        synchronized(lock) {
            val again = cached
            if (again != null && SystemClock.uptimeMillis() - cachedAtMs < TTL_MS) return again
            val built = build(context)
            cached = built
            cachedAtMs = SystemClock.uptimeMillis()
            return built
        }
    }

    /** Forces a fresh snapshot (config-change broadcast path); re-primes when [module] is given. */
    fun refresh(context: Context, module: XposedModule? = null) {
        if (module != null) SystemUiConfig.prime(module)
        synchronized(lock) {
            cached = build(context)
            cachedAtMs = SystemClock.uptimeMillis()
        }
    }

    /** Drops the snapshot; the next [snapshot] call rebuilds it. */
    fun invalidate() {
        synchronized(lock) {
            cached = null
            cachedAtMs = 0L
        }
    }

    private fun build(context: Context): Snapshot = Snapshot(
        appearance = SystemUiConfig.gestureAppearance(context),
        vibration = SystemUiConfig.gestureVibration(context),
        vibrateEnabled = SystemUiConfig.gestureBackVibrateEnabled(context),
        activeRange = SystemUiConfig.gestureActiveRange(context)
    )
}
