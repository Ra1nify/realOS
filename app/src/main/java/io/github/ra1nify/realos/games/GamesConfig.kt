package io.github.ra1nify.realos.games

import android.content.Context
import io.github.ra1nify.realos.service.XposedServiceManager
import io.github.ra1nify.realos.util.RealOSLog as Log

/** Persistence for the skin-list expansion switch. */
object GamesConfig {

    private const val TAG = "RealOS-GamesConfig"

    private fun local(context: Context) =
        context.getSharedPreferences(GamesContract.PREFS_NAME, Context.MODE_PRIVATE)

    fun isExpandEnabled(context: Context): Boolean =
        local(context).getBoolean(GamesContract.KEY_EXPAND_SKINS, false)

    /** Writes local and remote; the host reads the gate once when its process starts. */
    fun setExpandEnabled(context: Context, enabled: Boolean) {
        local(context).edit().putBoolean(GamesContract.KEY_EXPAND_SKINS, enabled).apply()
        if (!XposedServiceManager.writeRemotePreferences(GamesContract.PREFS_NAME) {
                it.putBoolean(GamesContract.KEY_EXPAND_SKINS, enabled)
            }
        ) {
            Log.w(TAG, "Remote write failed; Game Assistant keeps the previous value")
        }
        Log.i(TAG, "setExpandEnabled=$enabled")
    }

    /** Pushes the local value into remote preferences on page entry. */
    fun syncToRemote(context: Context) {
        if (!XposedServiceManager.writeRemotePreferences(GamesContract.PREFS_NAME) {
                it.putBoolean(GamesContract.KEY_EXPAND_SKINS, isExpandEnabled(context))
            }
        ) {
            Log.w(TAG, "syncToRemote failed; Game Assistant keeps the previous value")
        }
    }
}
