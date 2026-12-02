package io.github.ra1nify.realos.util

import android.content.Context
import android.util.Log as AndroidLog
import io.github.ra1nify.realos.service.XposedServiceManager

/**
 * App-side writer for the global log level.
 *
 * Kept separate from [RealOSLogConfig] so host processes can read the level
 * without loading the app's Xposed service manager.
 */
object RealOSLogSettings {

    private const val TAG = "RealOS-LogSettings"

    fun setLevel(context: Context, level: LogLevel) {
        RealOSLogConfig.writeLocal(context, level)
        if (!XposedServiceManager.writeRemotePreferences(RealOSLogConfig.PREFS_NAME) {
                it.putInt(RealOSLogConfig.KEY_LOG_LEVEL, level.value)
            }
        ) {
            AndroidLog.w(TAG, "Remote write failed for the log level; hosts keep the previous one")
        }
    }

    /** Pushes the local log level to remote preferences. */
    fun syncToRemote(context: Context) {
        val level = RealOSLogConfig.getLevel(context)
        if (!XposedServiceManager.writeRemotePreferences(RealOSLogConfig.PREFS_NAME) {
                it.putInt(RealOSLogConfig.KEY_LOG_LEVEL, level.value)
            }
        ) {
            AndroidLog.w(TAG, "Remote sync failed; hosts keep the previous log level")
        }
    }
}
