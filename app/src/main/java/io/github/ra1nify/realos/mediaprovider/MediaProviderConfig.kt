package io.github.ra1nify.realos.mediaprovider

import android.content.Context
import android.os.SystemClock
import io.github.libxposed.api.XposedModule
import java.util.concurrent.atomic.AtomicBoolean
import io.github.ra1nify.realos.service.XposedServiceManager
import io.github.ra1nify.realos.util.RealOSLog as Log

/**
 * MediaProvider (com.android.providers.media.module) configuration.
 *
 * Cross-process: the host process reads `mediaprovider_config` through
 * [XposedModule.getRemotePreferences]; the app process reads its local
 * SharedPreferences. A normal SharedPreferences write does not update remote
 * preferences, so [setPickerRefreshEnabled] also writes through
 * [XposedServiceManager.getRemotePreferences].
 */
object MediaProviderConfig {

    private const val TAG = "RealOS-MediaProviderConfig"

    private const val PREFS_NAME = "mediaprovider_config"

    const val KEY_PICKER_REFRESH_ENABLED = "mediaprovider_picker_refresh_enabled"

    const val DEFAULT_PICKER_REFRESH_ENABLED = true

    private const val CACHE_TTL_MS = 5_000L

    @Volatile
    private var cachedEnabled: Boolean? = null

    @Volatile
    private var cachedAtMs: Long = 0L

    @Volatile
    private var hostModule: XposedModule? = null

    private val refreshInFlight = AtomicBoolean(false)

    /**
     * Host process read. The notify hooks call this per media change, and the
     * remote handle is a cross-process snapshot fetch, so reads serve the
     * cached value and an expired entry refreshes in the background
     * (stale-while-revalidate); the first read fetches synchronously.
     */
    fun isPickerRefreshEnabled(module: XposedModule): Boolean {
        hostModule = module
        val cached = cachedEnabled
        val now = SystemClock.elapsedRealtime()
        if (cached != null && now - cachedAtMs < CACHE_TTL_MS) return cached
        if (cached != null) {
            if (refreshInFlight.compareAndSet(false, true)) {
                Thread {
                    try {
                        refreshFromRemote(module)
                    } finally {
                        refreshInFlight.set(false)
                    }
                }.apply {
                    name = "realos-mediaprovider-config-refresh"
                    isDaemon = true
                }.start()
            }
            return cached
        }
        return refreshFromRemote(module)
    }

    private fun refreshFromRemote(module: XposedModule): Boolean {
        val value = runCatching {
            module.getRemotePreferences(PREFS_NAME)
                .getBoolean(KEY_PICKER_REFRESH_ENABLED, DEFAULT_PICKER_REFRESH_ENABLED)
        }.getOrDefault(DEFAULT_PICKER_REFRESH_ENABLED)
        cachedEnabled = value
        cachedAtMs = SystemClock.elapsedRealtime()
        return value
    }

    /** realOS app-side read. */
    fun isPickerRefreshEnabled(context: Context): Boolean = runCatching {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_PICKER_REFRESH_ENABLED, DEFAULT_PICKER_REFRESH_ENABLED)
    }.getOrDefault(DEFAULT_PICKER_REFRESH_ENABLED)

    /** realOS app-side write: local and remote preferences. */
    fun setPickerRefreshEnabled(context: Context, enabled: Boolean) {
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_PICKER_REFRESH_ENABLED, enabled)
                .apply()
        }
        pushToRemote(enabled)
    }

    /** Copies the local value into remote preferences. Runs on detail page entry. */
    fun syncToRemote(context: Context) {
        pushToRemote(isPickerRefreshEnabled(context))
    }

    private fun pushToRemote(enabled: Boolean) {
        if (!XposedServiceManager.writeRemotePreferences(PREFS_NAME) { it.putBoolean(KEY_PICKER_REFRESH_ENABLED, enabled) }) {
            Log.w(TAG, "Remote write failed for KEY_PICKER_REFRESH_ENABLED")
        }
    }
}
