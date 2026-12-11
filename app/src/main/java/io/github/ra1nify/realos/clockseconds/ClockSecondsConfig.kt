package io.github.ra1nify.realos.clockseconds

import android.content.Context
import android.os.SystemClock
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.service.XposedServiceManager
import java.util.concurrent.atomic.AtomicBoolean
import io.github.ra1nify.realos.util.RealOSLog as Log

/** App-side switch for the clock-seconds conversion. */
object ClockSecondsConfig {

    private const val TAG = "RealOS-ClockSecondsConfig"

    private const val CACHE_TTL_MS = 5_000L

    @Volatile
    private var cachedEnabled: Boolean? = null

    @Volatile
    private var cachedAtMs: Long = 0L

    @Volatile
    private var hostModule: XposedModule? = null

    private val refreshInFlight = AtomicBoolean(false)

    /**
     * Host process read. Null cache means the remote store is unavailable, which the
     * hook treats as disabled; a failed refresh keeps the previous value.
     */
    fun isEnabled(module: XposedModule): Boolean {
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
                    name = "realos-clockseconds-config-refresh"
                    isDaemon = true
                }.start()
            }
            return cached
        }
        return refreshFromRemote(module) ?: false
    }

    private fun refreshFromRemote(module: XposedModule): Boolean? {
        val prefs = runCatching {
            module.getRemotePreferences(ClockSecondsContract.REMOTE_PREFS)
        }.getOrNull() ?: return null
        val value = runCatching {
            prefs.getBoolean(
                ClockSecondsContract.REMOTE_KEY_ENABLED,
                ClockSecondsContract.DEFAULT_ENABLED
            )
        }.getOrDefault(ClockSecondsContract.DEFAULT_ENABLED)
        cachedEnabled = value
        cachedAtMs = SystemClock.elapsedRealtime()
        return value
    }

    fun isEnabled(context: Context): Boolean = runCatching {
        local(context).getBoolean(
            ClockSecondsContract.REMOTE_KEY_ENABLED,
            ClockSecondsContract.DEFAULT_ENABLED
        )
    }.getOrDefault(ClockSecondsContract.DEFAULT_ENABLED)

    fun setEnabled(context: Context, enabled: Boolean) {
        runCatching {
            local(context).edit()
                .putBoolean(ClockSecondsContract.REMOTE_KEY_ENABLED, enabled)
                .remove(ClockSecondsContract.LEGACY_REMOTE_KEY_ENABLED)
                .apply()
        }
        if (!XposedServiceManager.writeRemotePreferences(ClockSecondsContract.REMOTE_PREFS) { editor ->
                editor.putBoolean(ClockSecondsContract.REMOTE_KEY_ENABLED, enabled)
                editor.remove(ClockSecondsContract.LEGACY_REMOTE_KEY_ENABLED)
            }
        ) {
            Log.w(TAG, "Remote write failed; Settings keeps the previous value")
        }
    }

    /** Mirrors the local switch value to the Settings process. */
    fun syncToRemote(context: Context) {
        if (!XposedServiceManager.writeRemotePreferences(ClockSecondsContract.REMOTE_PREFS) { editor ->
                editor.putBoolean(ClockSecondsContract.REMOTE_KEY_ENABLED, isEnabled(context))
                editor.remove(ClockSecondsContract.LEGACY_REMOTE_KEY_ENABLED)
            }
        ) {
            Log.w(TAG, "Remote sync failed; Settings keeps the previous value")
        }
    }

    private fun local(context: Context) =
        context.getSharedPreferences(ClockSecondsContract.REMOTE_PREFS, Context.MODE_PRIVATE)
}
