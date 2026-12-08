package io.github.ra1nify.realos.mydevices

import android.content.Context
import android.content.SharedPreferences
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.service.XposedServiceManager
import io.github.ra1nify.realos.util.RealOSLog as Log
import org.json.JSONObject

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

    fun isHaSensorSyncEnabled(context: Context): Boolean =
        local(context).getBoolean(MyDevicesContract.KEY_HA_SENSOR_SYNC_ENABLED, true)

    fun setHaSensorSyncEnabled(context: Context, enabled: Boolean) {
        local(context).edit().putBoolean(MyDevicesContract.KEY_HA_SENSOR_SYNC_ENABLED, enabled).apply()
        syncHaSensorSyncToRemote(context, enabled)
        Log.i(TAG, "setHaSensorSyncEnabled=$enabled")
    }

    fun syncHaSensorSyncToRemote(
        context: Context,
        enabled: Boolean = isHaSensorSyncEnabled(context),
    ) {
        if (!XposedServiceManager.writeRemotePreferences(MyDevicesContract.REMOTE_PREFS) {
                it.putBoolean(MyDevicesContract.KEY_HA_SENSOR_SYNC_ENABLED, enabled)
            }
        ) {
            Log.w(TAG, "Remote write failed; MyDevices keeps previous ha_sensor_sync state")
        }
    }

    fun saveHaContextJson(context: Context, json: String) {
        if (json.length > MyDevicesContract.MAX_JSON_LENGTH) return
        local(context).edit().putString(MyDevicesContract.KEY_HA_CONTEXT_JSON, json).apply()
    }

    fun getHaContextJson(context: Context): String? =
        local(context).getString(MyDevicesContract.KEY_HA_CONTEXT_JSON, null)

    fun mergeHaContextIntoSelectedControls(context: Context, rawJson: String? = getHaContextJson(context)): Boolean {
        if (rawJson.isNullOrBlank() || !isHaSensorSyncEnabled(context)) return false
        val current = getSelectedControls(context)
        if (current.isEmpty()) return false

        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return false
        val arr = root.optJSONArray("entities") ?: return false
        val entityToDevice = HashMap<Pair<Int, String>, String>()
        val syncedByDevice = LinkedHashMap<Pair<Int, String>, MutableList<SmartRelatedEntity>>()

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val serverId = obj.optInt("server_id", -1)
            val haEntityId = obj.optString("entity_id").trim()
            val deviceId = obj.optString("device_id").trim()
            if (serverId < 0 || haEntityId.isEmpty() || deviceId.isEmpty()) continue
            if ('#' !in haEntityId) {
                entityToDevice[serverId to haEntityId] = deviceId
            }

            if (obj.optBoolean("is_hidden", false)) continue
            val domain = obj.optString("domain").trim().lowercase()
                .ifEmpty { haEntityId.substringBefore('.').lowercase() }
            val explicitKind = SmartRelatedKind.fromWire(obj.optString("kind"))
            val kind = explicitKind ?: when (domain) {
                "sensor", "binary_sensor" -> SmartRelatedKind.SENSOR
                "select", "input_select" -> SmartRelatedKind.SELECT
                "text", "input_text" -> SmartRelatedKind.TEXT
                else -> continue
            }

            val optsArr = obj.optJSONArray("options")
            val opts = if (optsArr != null) {
                buildList {
                    for (j in 0 until minOf(optsArr.length(), 24)) {
                        optsArr.optString(j).trim().takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
            } else {
                emptyList()
            }
            if (kind == SmartRelatedKind.SELECT && opts.isEmpty()) continue

            val haComp = "${MyDevicesContract.HOME_ASSISTANT_PACKAGE}/.controls.HaControlsProviderService"
            val fullControlId = "${MyDevicesContract.CONTROL_ID_PREFIX}$haComp|$serverId.$haEntityId"
            val stateText = obj.optString("state").trim()
            val capability = obj.optString("capability").trim().lowercase()
            val resolvedName = obj.optString("name").trim().ifEmpty {
                resolveCapabilityLabel(context, capability) ?: haEntityId
            }
            val rel = SmartRelatedEntity(
                entityId = fullControlId,
                name = resolvedName,
                kind = kind,
                haDomain = domain,
                state = stateText,
                isOnline = !stateText.equals("unavailable", ignoreCase = true) &&
                    !stateText.equals("unknown", ignoreCase = true),
                isActive = obj.optBoolean("is_active", false),
                numericValue = if (obj.has("numeric_value")) obj.optDouble("numeric_value").takeIf { it.isFinite() } else null,
                minValue = if (obj.has("min_value")) obj.optDouble("min_value").takeIf { it.isFinite() } else null,
                maxValue = if (obj.has("max_value")) obj.optDouble("max_value").takeIf { it.isFinite() } else null,
                step = if (obj.has("step")) obj.optDouble("step").takeIf { it.isFinite() } else null,
                options = opts,
                unit = obj.optString("unit").trim(),
                deviceClass = obj.optString("device_class").trim(),
                entityCategory = obj.optString("entity_category").trim(),
                multiSelect = obj.optBoolean("multi_select", false),
                haSynced = true,
                haTargetEntityId = obj.optString("target_entity_id").trim(),
                serviceDomain = obj.optString("service_domain").trim(),
                serviceName = obj.optString("service_name").trim(),
                serviceParam = obj.optString("service_param").trim(),
            )
            syncedByDevice.getOrPut(serverId to deviceId) { ArrayList() }.add(rel)
        }

        val haPrefix = "${MyDevicesContract.CONTROL_ID_PREFIX}${MyDevicesContract.HOME_ASSISTANT_PACKAGE}/"
        var changed = false
        val merged = current.map { existing ->
            if (!existing.entityId.startsWith(haPrefix)) return@map existing
            val rawId = existing.entityId.substringAfter('|', "")
            val dotIdx = rawId.indexOf('.')
            val serverId = if (dotIdx > 0) rawId.substring(0, dotIdx).toIntOrNull() ?: -1 else -1
            val haEntityId = if (dotIdx > 0) rawId.substring(dotIdx + 1) else rawId
            if (serverId < 0 || haEntityId.isEmpty()) return@map existing

            val deviceId = existing.haDeviceId.ifEmpty { entityToDevice[serverId to haEntityId].orEmpty() }
            if (deviceId.isEmpty()) return@map existing

            val preservedControls = existing.relatedEntities.filterNot {
                it.haSynced ||
                    it.kind == SmartRelatedKind.SENSOR ||
                    it.kind == SmartRelatedKind.SELECT ||
                    it.kind == SmartRelatedKind.COLOR ||
                    it.kind == SmartRelatedKind.TEXT
            }
            val hasStandaloneColorTemp = preservedControls.any { ctrl ->
                ctrl.kind == SmartRelatedKind.NUMBER && (
                    ctrl.entityId.contains("color_temp", ignoreCase = true) ||
                        ctrl.entityId.contains("se_wen", ignoreCase = true) ||
                        ctrl.name.contains("色温") ||
                        ctrl.name.contains("色溫")
                    )
            }
            val haSynced = syncedByDevice[serverId to deviceId].orEmpty().filterNot { rel ->
                hasStandaloneColorTemp && rel.serviceParam == "color_temp_kelvin"
            }
            val nextRelated = (preservedControls + haSynced)
                .distinctBy { it.entityId }
                .take(MyDevicesContract.MAX_RELATED_ENTITIES)
            val nextDevice = existing.copy(
                haDeviceId = deviceId,
                relatedEntities = nextRelated,
            )
            if (nextDevice != existing) {
                changed = true
                nextDevice
            } else {
                existing
            }
        }
        if (changed) {
            val json = SmartDevice.toJsonArray(merged, MyDevicesContract.MAX_SELECTED_ENTITIES)
            local(context).edit().putString(MyDevicesContract.KEY_SELECTED_CONTROLS_JSON, json).apply()
        }
        return changed
    }

    private fun resolveCapabilityLabel(context: Context, capability: String): String? {
        val resId = when (capability) {
            "color" -> R.string.mydevices_cap_color
            "color_temp" -> R.string.mydevices_cap_color_temp
            "effect" -> R.string.mydevices_cap_effect
            "preset_mode" -> R.string.mydevices_cap_preset_mode
            "oscillating" -> R.string.mydevices_cap_oscillating
            "source" -> R.string.mydevices_cap_source
            else -> 0
        }
        return if (resId != 0) context.getString(resId) else null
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
