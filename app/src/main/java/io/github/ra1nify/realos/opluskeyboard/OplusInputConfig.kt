package io.github.ra1nify.realos.opluskeyboard

import android.os.SystemClock
import io.github.libxposed.api.XposedModule
import java.util.concurrent.atomic.AtomicBoolean
import io.github.ra1nify.realos.opluskeyboard.OplusInputConfig

/**
 * Configuration reader for OPPO Keyboard (Xiaobu Input Method) hook.
 *
 * Reads preferences written by realOS UI from remote preferences.
 *
 * The remote handle is a cross-process snapshot: recreating it per read (the old
 * per-getter behavior) paid a binder round-trip on every touch-path check. Reads
 * now serve a cached snapshot refreshed by [refresh] (config-change broadcast)
 * and lazily after [CACHE_TTL_MS] as a safety net for a lost broadcast.
 */
object OplusInputConfig {

    private const val PREFS_NAME = "app_config"
    private const val CACHE_TTL_MS = 5_000L

    private fun prefKey(key: String, pkg: String) = "${key}_$pkg"

    /**
     * Reads the install-time switches in one IPC call.
     *
     * `getRemotePreferences` is a cross-process handle; reading keys one at a time
     * rebuilds it per key. This reads 3~4 keys through a single handle.
     */
    data class Switches(
        val liquidGlass: Boolean,
        val keyboardEffects: Boolean,
        val enhancements: Boolean,
        val keyboardSounds: Boolean,
        val systemInlineAutofill: Boolean = true
    )

    private val defaultSwitches = Switches(
        liquidGlass = true,
        keyboardEffects = true,
        enhancements = true,
        keyboardSounds = true,
        systemInlineAutofill = true
    )

    @Volatile
    private var cachedSwitches: Switches? = null

    @Volatile
    private var cachedForPkg: String? = null

    @Volatile
    private var cachedAtMs: Long = 0L

    private val refreshLock = Any()

    private val refreshInFlight = AtomicBoolean(false)

    private fun readSwitches(module: XposedModule, packageName: String): Switches? = try {
        val prefs = module.getRemotePreferences(PREFS_NAME)
        val liquidKey = prefKey("oplus_input_liquid_glass", packageName)
        Switches(
            liquidGlass = if (prefs.contains(liquidKey)) {
                prefs.getBoolean(liquidKey, true)
            } else {
                prefs.getBoolean(prefKey("oplus_input_workshop", packageName), true)
            },
            keyboardEffects = prefs.getBoolean(
                prefKey("oplus_input_keyboard_effects", packageName), true
            ),
            enhancements = prefs.getBoolean(prefKey("oplus_input_enhancements", packageName), true),
            keyboardSounds = prefs.getBoolean(
                prefKey("oplus_input_keyboard_sounds", packageName), true
            ),
            systemInlineAutofill = prefs.getBoolean(KEY_SYSTEM_OPLUS_INLINE_AUTOFILL, true)
        )
    } catch (_: Throwable) {
        null
    }

    private fun isCacheFresh(packageName: String): Boolean =
        cachedSwitches != null &&
            cachedForPkg == packageName &&
            SystemClock.elapsedRealtime() - cachedAtMs < CACHE_TTL_MS

    /**
     * Returns the cached switches. A stale entry is returned immediately while a
     * background thread refreshes it (stale-while-revalidate), so the touch path
     * never pays the cross-process read; a missing entry reads synchronously.
     */
    fun snapshot(module: XposedModule, packageName: String): Switches {
        if (isCacheFresh(packageName)) return cachedSwitches!!
        val stale = cachedSwitches?.takeIf { cachedForPkg == packageName }
        if (stale != null) {
            if (refreshInFlight.compareAndSet(false, true)) {
                Thread {
                    try {
                        refresh(module, packageName)
                    } finally {
                        refreshInFlight.set(false)
                    }
                }.apply {
                    name = "realos-config-refresh"
                    isDaemon = true
                }.start()
            }
            return stale
        }
        synchronized(refreshLock) {
            if (isCacheFresh(packageName)) return cachedSwitches!!
            val fresh = readSwitches(module, packageName)
            if (fresh != null) {
                cachedSwitches = fresh
                cachedForPkg = packageName
                cachedAtMs = SystemClock.elapsedRealtime()
                return fresh
            }
            // Keeps the per-getter legacy defaults (all true) when the remote read fails.
            return cachedSwitches?.takeIf { cachedForPkg == packageName } ?: defaultSwitches
        }
    }

    /** Forces a re-read; keeps the previous snapshot when the remote read fails. */
    fun refresh(module: XposedModule, packageName: String): Switches {
        synchronized(refreshLock) {
            val fresh = readSwitches(module, packageName)
            if (fresh != null) {
                cachedSwitches = fresh
                cachedForPkg = packageName
                cachedAtMs = SystemClock.elapsedRealtime()
                return fresh
            }
            return cachedSwitches?.takeIf { cachedForPkg == packageName } ?: defaultSwitches
        }
    }

    fun isLiquidGlassEnabled(module: XposedModule, packageName: String): Boolean =
        snapshot(module, packageName).liquidGlass

    fun isWorkshopEnabled(module: XposedModule, packageName: String): Boolean =
        isLiquidGlassEnabled(module, packageName)

    fun isKeyboardEffectsEnabled(module: XposedModule, packageName: String): Boolean =
        snapshot(module, packageName).keyboardEffects

    fun isEnhancementsEnabled(module: XposedModule, packageName: String): Boolean =
        snapshot(module, packageName).enhancements

    fun isKeyboardSoundEnabled(module: XposedModule, packageName: String): Boolean =
        snapshot(module, packageName).keyboardSounds

    const val KEY_SYSTEM_OPLUS_INLINE_AUTOFILL = "system_oplus_inline_autofill"

    /**
     * Dedicated switch for hooking InputMethodInfo.isInlineSuggestionsEnabled in system_server.
     * Controlled explicitly by user in realOS System Framework settings, rather than silent hooking.
     */
    fun isSystemOplusInlineAutofillEnabled(module: XposedModule): Boolean =
        snapshot(module, "").systemInlineAutofill
}
