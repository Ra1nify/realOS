package io.github.ra1nify.realos.clockseconds

import android.content.Context
import io.github.ra1nify.realos.service.XposedServiceManager
import io.github.ra1nify.realos.util.RealOSLog as Log

/** App-side switch for the clock-seconds conversion. */
object ClockSecondsConfig {

    private const val TAG = "RealOS-ClockSecondsConfig"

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
