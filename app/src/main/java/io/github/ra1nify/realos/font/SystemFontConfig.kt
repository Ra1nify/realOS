package io.github.ra1nify.realos.font

import android.content.Context
import android.os.SystemClock
import io.github.libxposed.api.XposedModule
import java.util.concurrent.atomic.AtomicBoolean
import io.github.ra1nify.realos.service.XposedServiceManager
import io.github.ra1nify.realos.util.RealOSLog as Log

/**
 * Configuration for the realOS system-font business.
 *
 * The switches live in the realOS Settings spec page. The app owns the local
 * values and mirrors them to the LSPosed remote preferences; the Settings hook
 * only reads them.
 */
object SystemFontConfig {

    private const val TAG = "RealOS-SystemFontConfig"

    private const val PREFS_NAME = "systemfont_config"

    const val KEY_ENABLED = "systemfont_settings_entry_enabled"
    const val KEY_HIDE_THEME_STORE = "systemfont_hide_theme_store"

    private const val KEY_REVISION = "systemfont_revision"

    const val DEFAULT_ENABLED = true
    const val DEFAULT_HIDE_THEME_STORE = false

    private const val CACHE_TTL_MS = 5_000L

    @Volatile
    private var cachedEnabled: Boolean? = null

    @Volatile
    private var cachedHideThemeStore: Boolean? = null

    @Volatile
    private var cachedAtMs: Long = 0L

    @Volatile
    private var hostModule: XposedModule? = null

    private val refreshInFlight = AtomicBoolean(false)

    private data class HostSwitches(val enabled: Boolean, val hideThemeStore: Boolean)

    /**
     * Host-side switch snapshot. The Settings hook reads these per card bind, and the
     * remote handle is a cross-process snapshot fetch, so reads serve the cache and an
     * expired entry refreshes in the background (stale-while-revalidate).
     */
    fun isEnabled(module: XposedModule): Boolean = hostSwitches(module).enabled

    fun isEnabled(context: Context): Boolean = runCatching {
        local(context).getBoolean(KEY_ENABLED, DEFAULT_ENABLED)
    }.getOrDefault(DEFAULT_ENABLED)

    fun setEnabled(context: Context, enabled: Boolean) {
        runCatching {
            local(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        }
        if (!XposedServiceManager.writeRemotePreferences(PREFS_NAME) { it.putBoolean(KEY_ENABLED, enabled) }) {
            Log.w(TAG, "Remote write failed for $KEY_ENABLED; Settings keeps the previous value")
        }
    }

    fun isHideThemeStore(module: XposedModule): Boolean = hostSwitches(module).hideThemeStore

    private fun hostSwitches(module: XposedModule): HostSwitches {
        hostModule = module
        val enabled = cachedEnabled
        val hide = cachedHideThemeStore
        val now = SystemClock.elapsedRealtime()
        if (enabled != null && hide != null && now - cachedAtMs < CACHE_TTL_MS) {
            return HostSwitches(enabled, hide)
        }
        if (enabled != null && hide != null) {
            if (refreshInFlight.compareAndSet(false, true)) {
                Thread {
                    try {
                        refreshFromRemote(module)
                    } finally {
                        refreshInFlight.set(false)
                    }
                }.apply {
                    name = "realos-systemfont-config-refresh"
                    isDaemon = true
                }.start()
            }
            return HostSwitches(enabled, hide)
        }
        return refreshFromRemote(module)
    }

    private fun refreshFromRemote(module: XposedModule): HostSwitches {
        val switches = runCatching {
            val prefs = module.getRemotePreferences(PREFS_NAME)
            HostSwitches(
                enabled = prefs.getBoolean(KEY_ENABLED, DEFAULT_ENABLED),
                hideThemeStore = prefs.getBoolean(KEY_HIDE_THEME_STORE, DEFAULT_HIDE_THEME_STORE)
            )
        }.getOrDefault(HostSwitches(DEFAULT_ENABLED, DEFAULT_HIDE_THEME_STORE))
        cachedEnabled = switches.enabled
        cachedHideThemeStore = switches.hideThemeStore
        cachedAtMs = SystemClock.elapsedRealtime()
        return switches
    }

    fun isHideThemeStore(context: Context): Boolean = runCatching {
        local(context).getBoolean(KEY_HIDE_THEME_STORE, DEFAULT_HIDE_THEME_STORE)
    }.getOrDefault(DEFAULT_HIDE_THEME_STORE)

    fun setHideThemeStore(context: Context, hide: Boolean) {
        runCatching {
            local(context).edit().putBoolean(KEY_HIDE_THEME_STORE, hide).apply()
        }
        if (!XposedServiceManager.writeRemotePreferences(PREFS_NAME) {
                it.putBoolean(KEY_HIDE_THEME_STORE, hide)
            }
        ) {
            Log.w(TAG, "Remote write failed for $KEY_HIDE_THEME_STORE")
        }
    }

    /** Mirrors both switches and the library revision to the Settings process. */
    fun syncToRemote(context: Context) {
        val wrote = XposedServiceManager.writeRemotePreferences(PREFS_NAME) { editor ->
            editor.putBoolean(KEY_ENABLED, isEnabled(context))
            editor.putBoolean(KEY_HIDE_THEME_STORE, isHideThemeStore(context))
            editor.putInt(KEY_REVISION, local(context).getInt(KEY_REVISION, 0))
            // Drops the pending-reset keys.
            editor.remove("systemfont_pending_reset")
            editor.remove("systemfont_pending_reset_at")
        }
        if (!wrote) Log.w(TAG, "Remote sync failed; Settings keeps the previous values")
    }

    /** Monotonic library/config version; the font page refreshes on change. */
    fun bumpRevision(context: Context) {
        runCatching {
            val next = local(context).getInt(KEY_REVISION, 0) + 1
            local(context).edit().putInt(KEY_REVISION, next).apply()
            if (!XposedServiceManager.writeRemotePreferences(PREFS_NAME) { it.putInt(KEY_REVISION, next) }) {
                Log.w(TAG, "Remote write failed for $KEY_REVISION")
            }
        }
    }

    fun revision(module: XposedModule): Int = runCatching {
        module.getRemotePreferences(PREFS_NAME).getInt(KEY_REVISION, 0)
    }.getOrDefault(0)

    private fun local(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
