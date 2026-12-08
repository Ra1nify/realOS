package io.github.ra1nify.realos.mydevices

import android.content.Context
import android.content.SharedPreferences
import io.github.ra1nify.realos.service.XposedServiceManager
import io.github.ra1nify.realos.util.RealOSLog as Log

/**
 * Local storage for Device Space ControlsProviderService projection.
 * Only master enable switches are mirrored to remote preferences.
 */
object MyDevicesConfig {

    private const val TAG = "RealOS-MyDevicesConfig"

    private fun local(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(MyDevicesContract.LOCAL_PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        local(context).getBoolean(MyDevicesContract.KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        local(context).edit().putBoolean(MyDevicesContract.KEY_ENABLED, enabled).apply()
        syncEnabledToRemote(context, enabled)
        Log.i(TAG, "setEnabled=$enabled")
    }

    fun syncEnabledToRemote(context: Context, enabled: Boolean = isEnabled(context)) {
        if (!XposedServiceManager.writeRemotePreferences(MyDevicesContract.REMOTE_PREFS) {
                it.putBoolean(MyDevicesContract.KEY_ENABLED, enabled)
            }
        ) {
            Log.w(TAG, "Remote write failed; MyDevices keeps previous enabled state")
        }
    }

    fun isSystemControlsEnabled(context: Context): Boolean =
        local(context).getBoolean(MyDevicesContract.KEY_SYSTEM_CONTROLS_ENABLED, false)

    fun setSystemControlsEnabled(context: Context, enabled: Boolean) {
        local(context).edit().putBoolean(MyDevicesContract.KEY_SYSTEM_CONTROLS_ENABLED, enabled).apply()
        syncSystemControlsToRemote(context, enabled)
        Log.i(TAG, "setSystemControlsEnabled=$enabled")
    }

    fun syncSystemControlsToRemote(
        context: Context,
        enabled: Boolean = isSystemControlsEnabled(context),
    ) {
        if (!XposedServiceManager.writeRemotePreferences(MyDevicesContract.REMOTE_PREFS) {
                it.putBoolean(MyDevicesContract.KEY_SYSTEM_CONTROLS_ENABLED, enabled)
            }
        ) {
            Log.w(TAG, "Remote write failed; MyDevices keeps previous system_controls state")
        }
    }

    fun isSystemHansBypassEnabled(context: Context): Boolean =
        local(context).getBoolean(MyDevicesContract.KEY_SYSTEM_HANS_BYPASS_ENABLED, true)

    fun setSystemHansBypassEnabled(context: Context, enabled: Boolean) {
        local(context).edit().putBoolean(MyDevicesContract.KEY_SYSTEM_HANS_BYPASS_ENABLED, enabled).apply()
        syncSystemHansBypassToRemote(context, enabled)
        Log.i(TAG, "setSystemHansBypassEnabled=$enabled")
    }

    fun syncSystemHansBypassToRemote(
        context: Context,
        enabled: Boolean = isSystemHansBypassEnabled(context),
    ) {
        if (!XposedServiceManager.writeRemotePreferences(MyDevicesContract.REMOTE_PREFS) {
                it.putBoolean(MyDevicesContract.KEY_SYSTEM_HANS_BYPASS_ENABLED, enabled)
            }
        ) {
            Log.w(TAG, "Remote write failed; MyDevices keeps previous hans_bypass state")
        }
    }

    fun getCachedSnapshot(context: Context): List<SmartDevice> =
        SmartDevice.fromJsonArray(
            local(context).getString(MyDevicesContract.KEY_CACHED_SNAPSHOT_JSON, null),
            MyDevicesContract.MAX_SELECTED_ENTITIES,
        ).filter { it.entityId.startsWith(MyDevicesContract.CONTROL_ID_PREFIX) }

    fun saveCachedSnapshot(context: Context, snapshot: List<SmartDevice>) {
        val json = SmartDevice.toJsonArray(snapshot, MyDevicesContract.MAX_SELECTED_ENTITIES)
        local(context).edit().putString(MyDevicesContract.KEY_CACHED_SNAPSHOT_JSON, json).apply()
    }

    fun getSelectedControls(context: Context): List<SmartDevice> =
        SmartDevice.fromJsonArray(
            local(context).getString(MyDevicesContract.KEY_SELECTED_CONTROLS_JSON, null),
            MyDevicesContract.MAX_SELECTED_ENTITIES,
        ).filter { it.entityId.startsWith(MyDevicesContract.CONTROL_ID_PREFIX) }

    fun setSelectedControlsForProvider(
        context: Context,
        providerPackage: String,
        selectedForProvider: List<SmartDevice>,
    ) {
        val pkgPrefix = "${MyDevicesContract.CONTROL_ID_PREFIX}$providerPackage/"
        val kept = getSelectedControls(context)
            .filterNot { it.entityId.startsWith(pkgPrefix) }
        val merged = (kept + selectedForProvider).distinctBy { it.entityId }
            .take(MyDevicesContract.MAX_SELECTED_ENTITIES)
        val json = SmartDevice.toJsonArray(merged, MyDevicesContract.MAX_SELECTED_ENTITIES)
        local(context).edit().putString(MyDevicesContract.KEY_SELECTED_CONTROLS_JSON, json).apply()
        Log.i(TAG, "setSelectedControlsForProvider pkg=$providerPackage count=${selectedForProvider.size} total=${merged.size}")
    }

    fun removeSelectedControl(context: Context, entityId: String): Boolean {
        val current = getSelectedControls(context)
        val updated = current.filterNot { it.entityId == entityId }
        if (updated.size == current.size) return false
        val json = SmartDevice.toJsonArray(updated, MyDevicesContract.MAX_SELECTED_ENTITIES)
        local(context).edit().putString(MyDevicesContract.KEY_SELECTED_CONTROLS_JSON, json).apply()
        return true
    }

    fun updateSelectedControlDevices(
        context: Context,
        updatedPrimaryById: Map<String, SmartDevice>,
        updatedRelatedById: Map<String, SmartRelatedEntity> = emptyMap(),
    ) {
        if (updatedPrimaryById.isEmpty() && updatedRelatedById.isEmpty()) return
        val current = getSelectedControls(context)
        if (current.isEmpty()) return
        var changed = false
        val merged = current.map { existing ->
            val nextPrimary = updatedPrimaryById[existing.entityId]
            val base = if (nextPrimary != null) {
                nextPrimary.copy(relatedEntities = existing.relatedEntities)
            } else {
                existing
            }
            val nextRelated = if (updatedRelatedById.isNotEmpty() && base.relatedEntities.isNotEmpty()) {
                base.relatedEntities.map { rel ->
                    val fresh = updatedRelatedById[rel.entityId]
                    if (fresh != null) fresh.copy(name = rel.name) else rel
                }
            } else {
                base.relatedEntities
            }
            val combined = if (nextRelated !== base.relatedEntities) {
                base.copy(relatedEntities = nextRelated)
            } else {
                base
            }
            if (combined != existing) {
                changed = true
                combined
            } else {
                existing
            }
        }
        if (changed) {
            val json = SmartDevice.toJsonArray(merged, MyDevicesContract.MAX_SELECTED_ENTITIES)
            local(context).edit().putString(MyDevicesContract.KEY_SELECTED_CONTROLS_JSON, json).apply()
        }
    }
}
