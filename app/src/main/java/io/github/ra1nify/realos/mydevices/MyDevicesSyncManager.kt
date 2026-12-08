package io.github.ra1nify.realos.mydevices

import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import io.github.ra1nify.realos.BuildConfig
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Coordinates ControlsProviderService snapshot projection, state refresh, action dispatch,
 * and host change notifications for ColorOS Device Space.
 */
object MyDevicesSyncManager {

    private const val TAG = "RealOS-MyDevicesSync"
    private const val NOTIFY_COALESCE_MS = 120L
    private const val CONTROLS_REFRESH_COOLDOWN_MS = 10_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateLock = Any()
    private val controlsRefreshing = AtomicBoolean(false)

    private val _projectedSnapshot = MutableStateFlow<List<SmartDevice>>(emptyList())
    val projectedSnapshot: StateFlow<List<SmartDevice>> = _projectedSnapshot.asStateFlow()

    @Volatile
    private var notifyJob: Job? = null

    @Volatile
    private var lastNotifyElapsedMs: Long = 0L

    @Volatile
    private var lastControlsRefreshElapsedMs: Long = 0L

    fun startIfEnabled(context: Context) {
        if (!BuildConfig.SCOPE_MY_DEVICES) return
        val app = context.applicationContext
        if (!MyDevicesConfig.isEnabled(app)) {
            stop(app)
            return
        }
        refreshLocalProjection(app)
        refreshControlsAsync(app)
    }

    fun stop(context: Context) {
        val app = context.applicationContext
        synchronized(stateLock) {
            _projectedSnapshot.value = emptyList()
        }
        notifySnapshotChanged(app)
    }

    fun refreshLocalProjection(context: Context) {
        val app = context.applicationContext
        val controls = MyDevicesConfig.getSelectedControls(app)
        synchronized(stateLock) {
            _projectedSnapshot.value = controls
        }
        MyDevicesConfig.saveCachedSnapshot(app, controls)
        notifySnapshotChanged(app)
    }

    suspend fun saveAndRefreshControls(
        context: Context,
        providerPackage: String,
        selectedForProvider: List<SmartDevice>,
    ) {
        val app = context.applicationContext
        MyDevicesConfig.setSelectedControlsForProvider(app, providerPackage, selectedForProvider)
        if (selectedForProvider.isNotEmpty() && MyDevicesConfig.isSystemControlsEnabled(app)) {
            val byComponent = LinkedHashMap<ComponentName, LinkedHashSet<String>>()
            for (device in selectedForProvider) {
                ControlsProviderClient.parseControlId(device.entityId)?.let { (comp, rawId) ->
                    byComponent.getOrPut(comp) { LinkedHashSet() }.add(rawId)
                }
                for (rel in device.relatedEntities) {
                    if (!isSubscribableControl(rel)) continue
                    ControlsProviderClient.parseControlId(rel.entityId)?.let { (comp, rawId) ->
                        byComponent.getOrPut(comp) { LinkedHashSet() }.add(rawId)
                    }
                }
            }
            val primaryUpdates = LinkedHashMap<String, SmartDevice>()
            val relatedUpdates = LinkedHashMap<String, SmartRelatedEntity>()
            for ((comp, ids) in byComponent) {
                val (devMap, relMap) = ControlsProviderClient.subscribeControlsOnce(
                    app,
                    comp,
                    ids.toList(),
                    timeoutMs = 2_500L,
                )
                primaryUpdates.putAll(devMap)
                relatedUpdates.putAll(relMap)
            }
            if (primaryUpdates.isNotEmpty() || relatedUpdates.isNotEmpty()) {
                MyDevicesConfig.updateSelectedControlDevices(app, primaryUpdates, relatedUpdates)
            }
        }
        MyDevicesConfig.mergeHaContextIntoSelectedControls(app)
        refreshLocalProjection(app)
    }

    fun unselectEntityFromHost(context: Context, entityId: String): Boolean {
        val app = context.applicationContext
        val ok = MyDevicesConfig.removeSelectedControl(app, entityId)
        if (ok) {
            refreshLocalProjection(app)
        }
        return ok
    }

    fun getCurrentSnapshotForHost(context: Context): Pair<Boolean, List<SmartDevice>> {
        val app = context.applicationContext
        if (!BuildConfig.SCOPE_MY_DEVICES || !MyDevicesConfig.isEnabled(app)) {
            return false to emptyList()
        }
        refreshControlsAsync(app)
        val controls = MyDevicesConfig.getSelectedControls(app)
        synchronized(stateLock) {
            _projectedSnapshot.value = controls
        }
        return true to controls
    }

    fun refreshControlsAsync(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        if (!MyDevicesConfig.isEnabled(app) || !MyDevicesConfig.isSystemControlsEnabled(app)) return
        val controls = MyDevicesConfig.getSelectedControls(app)
        if (controls.isEmpty()) return

        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastControlsRefreshElapsedMs < CONTROLS_REFRESH_COOLDOWN_MS) return
        if (!controlsRefreshing.compareAndSet(false, true)) return
        lastControlsRefreshElapsedMs = now

        scope.launch {
            try {
                val byComponent = LinkedHashMap<ComponentName, LinkedHashSet<String>>()
                for (device in controls) {
                    ControlsProviderClient.parseControlId(device.entityId)?.let { (comp, rawId) ->
                        byComponent.getOrPut(comp) { LinkedHashSet() }.add(rawId)
                    }
                    for (rel in device.relatedEntities) {
                        if (!isSubscribableControl(rel)) continue
                        ControlsProviderClient.parseControlId(rel.entityId)?.let { (comp, rawId) ->
                            byComponent.getOrPut(comp) { LinkedHashSet() }.add(rawId)
                        }
                    }
                }
                val primaryUpdates = LinkedHashMap<String, SmartDevice>()
                val relatedUpdates = LinkedHashMap<String, SmartRelatedEntity>()
                for ((comp, ids) in byComponent) {
                    val (devMap, relMap) = ControlsProviderClient.subscribeControlsOnce(app, comp, ids.toList())
                    primaryUpdates.putAll(devMap)
                    relatedUpdates.putAll(relMap)
                }
                if (primaryUpdates.isNotEmpty() || relatedUpdates.isNotEmpty()) {
                    MyDevicesConfig.updateSelectedControlDevices(app, primaryUpdates, relatedUpdates)
                    refreshLocalProjection(app)
                }
            } finally {
                controlsRefreshing.set(false)
            }
        }
    }

    fun executeActionBlocking(
        context: Context,
        entityId: String,
        action: SmartActionType,
        value: String? = null,
        mode: String? = null,
    ): Pair<Boolean, String> {
        val app = context.applicationContext
        if (!BuildConfig.SCOPE_MY_DEVICES || !MyDevicesConfig.isEnabled(app)) {
            return false to "Feature disabled"
        }
        if (!MyDevicesConfig.isSystemControlsEnabled(app)) {
            return false to "System Controls API disabled"
        }
        val (comp, rawId) = ControlsProviderClient.parseControlId(entityId)
            ?: return false to "Invalid control ID"

        val selected = MyDevicesConfig.getSelectedControls(app)
        val primary = selected.firstOrNull { it.entityId == entityId }
        if (primary != null) {
            return executePrimaryControlAction(app, comp, rawId, primary, action, value, mode)
        }
        val related = selected.firstNotNullOfOrNull { dev ->
            dev.relatedEntities.firstOrNull { it.entityId == entityId }
        } ?: return false to "Control not selected"

        return executeRelatedControlAction(app, comp, rawId, related, action, value, mode)
    }

    fun openSourceApp(context: Context, entityId: String): Boolean {
        val app = context.applicationContext
        if (!BuildConfig.SCOPE_MY_DEVICES || !MyDevicesConfig.isEnabled(app)) return false
        return ControlsProviderClient.openControlApp(app, entityId)
    }

    private fun executePrimaryControlAction(
        app: Context,
        comp: ComponentName,
        rawId: String,
        current: SmartDevice,
        action: SmartActionType,
        value: String?,
        mode: String?,
    ): Pair<Boolean, String> {
        val controlAction = ControlsProviderClient.toControlAction(
            device = current,
            action = action,
            value = value?.toDoubleOrNull(),
            mode = mode,
        ) ?: return false to "Unsupported control action"

        val optimistic = current.withOptimisticAction(action, value, mode)
        MyDevicesConfig.updateSelectedControlDevices(app, mapOf(current.entityId to optimistic))
        refreshLocalProjection(app)

        val ok = ControlsProviderClient.performAction(app, comp, rawId, controlAction)
        if (!ok) {
            MyDevicesConfig.updateSelectedControlDevices(app, mapOf(current.entityId to current))
            refreshLocalProjection(app)
            return false to "Provider rejected action"
        }
        refreshSingleControlLater(app, comp, rawId)
        return true to ""
    }

    private fun executeRelatedControlAction(
        app: Context,
        comp: ComponentName,
        rawId: String,
        current: SmartRelatedEntity,
        action: SmartActionType,
        value: String?,
        mode: String?,
    ): Pair<Boolean, String> {
        val useHaService = current.haSynced ||
            current.serviceName.isNotEmpty() ||
            current.kind == SmartRelatedKind.SELECT ||
            current.kind == SmartRelatedKind.COLOR ||
            current.kind == SmartRelatedKind.TEXT
        if (useHaService) {
            return executeHaRelatedAction(app, rawId, current, action, value, mode)
        }
        val controlAction = ControlsProviderClient.toControlActionForRelated(
            related = current,
            action = action,
            value = value?.toDoubleOrNull(),
        ) ?: return false to "Unsupported related control action"

        val optimistic = current.withOptimisticAction(action, value, mode)
        MyDevicesConfig.updateSelectedControlDevices(
            app,
            emptyMap(),
            mapOf(current.entityId to optimistic),
        )
        refreshLocalProjection(app)

        val ok = ControlsProviderClient.performAction(app, comp, rawId, controlAction)
        if (!ok) {
            MyDevicesConfig.updateSelectedControlDevices(
                app,
                emptyMap(),
                mapOf(current.entityId to current),
            )
            refreshLocalProjection(app)
            return false to "Provider rejected action"
        }
        refreshSingleControlLater(app, comp, rawId)
        return true to ""
    }

    private fun executeHaRelatedAction(
        app: Context,
        rawId: String,
        current: SmartRelatedEntity,
        action: SmartActionType,
        value: String?,
        mode: String?,
    ): Pair<Boolean, String> {
        if (!MyDevicesConfig.isHaSensorSyncEnabled(app)) return false to "HA sync disabled"

        val dotIdx = rawId.indexOf('.')
        val serverId = if (dotIdx > 0) rawId.substring(0, dotIdx).toIntOrNull() ?: -1 else -1
        val rawEntityId = if (dotIdx > 0) rawId.substring(dotIdx + 1) else rawId
        val targetEntityId = current.haTargetEntityId.ifEmpty { rawEntityId.substringBefore('#') }
        if (serverId < 0 || '.' !in targetEntityId) return false to "Invalid HA entity"

        val optimistic = current.withOptimisticAction(action, value, mode)
        val domain = current.serviceDomain.ifEmpty {
            current.haDomain.ifEmpty { targetEntityId.substringBefore('.') }
        }
        val dataObj = org.json.JSONObject().put("entity_id", targetEntityId)
        val service: String = when (action) {
            SmartActionType.SELECT_OPTION -> {
                val opt = mode?.trim().orEmpty()
                if (opt.isEmpty()) return false to "Missing select option"
                val paramKey = current.serviceParam.ifEmpty { "option" }
                dataObj.put(paramKey, optimistic.state)
                current.serviceName.ifEmpty { "select_option" }
            }
            SmartActionType.SET_COLOR -> {
                val hex = value?.trim()?.removePrefix("#").orEmpty()
                val rgbInt = if (hex.length == 6) hex.toIntOrNull(16) else null
                if (rgbInt == null) return false to "Invalid RGB hex color"
                val r = (rgbInt shr 16) and 0xFF
                val g = (rgbInt shr 8) and 0xFF
                val b = rgbInt and 0xFF
                val paramKey = current.serviceParam.ifEmpty { "rgb_color" }
                dataObj.put(paramKey, org.json.JSONArray().put(r).put(g).put(b))
                current.serviceName.ifEmpty { "turn_on" }
            }
            SmartActionType.SET_NUMBER -> {
                val parsed = value?.toDoubleOrNull()?.takeIf { it.isFinite() }
                    ?: return false to "Invalid numeric value"
                val paramKey = current.serviceParam.ifEmpty { "value" }
                if (paramKey == "color_temp_kelvin" || paramKey == "percentage") {
                    dataObj.put(paramKey, kotlin.math.round(parsed).toInt())
                } else {
                    dataObj.put(paramKey, parsed)
                }
                current.serviceName.ifEmpty { "set_value" }
            }
            SmartActionType.SET_TEXT -> {
                val nextText = value?.trim() ?: return false to "Missing text value"
                val paramKey = current.serviceParam.ifEmpty { "value" }
                dataObj.put(paramKey, nextText)
                current.serviceName.ifEmpty { "set_value" }
            }
            SmartActionType.TURN_ON, SmartActionType.TURN_OFF, SmartActionType.TOGGLE -> {
                if (current.serviceName.isNotEmpty() && current.serviceParam.isNotEmpty()) {
                    val boolVal = when (action) {
                        SmartActionType.TURN_ON -> true
                        SmartActionType.TURN_OFF -> false
                        else -> !current.isActive
                    }
                    dataObj.put(current.serviceParam, boolVal)
                    current.serviceName
                } else {
                    when (action) {
                        SmartActionType.TURN_ON -> "turn_on"
                        SmartActionType.TURN_OFF -> "turn_off"
                        else -> "toggle"
                    }
                }
            }
            SmartActionType.PRESS -> current.serviceName.ifEmpty { "press" }
            else -> return false to "Unsupported HA action ${action.wireName}"
        }

        MyDevicesConfig.updateSelectedControlDevices(
            app,
            emptyMap(),
            mapOf(current.entityId to optimistic),
        )
        refreshLocalProjection(app)

        val intent = android.content.Intent(MyDevicesContract.ACTION_CALL_HA_SERVICE).apply {
            setPackage(MyDevicesContract.HOME_ASSISTANT_PACKAGE)
            putExtra(MyDevicesContract.EXTRA_HA_SERVER_ID, serverId)
            putExtra(MyDevicesContract.EXTRA_HA_DOMAIN, domain)
            putExtra(MyDevicesContract.EXTRA_HA_SERVICE, service)
            putExtra(MyDevicesContract.EXTRA_HA_DATA_JSON, dataObj.toString())
        }
        runCatching { app.sendBroadcast(intent) }.onFailure {
            Log.w(TAG, "sendBroadcast ACTION_CALL_HA_SERVICE failed: ${it.message}")
            MyDevicesConfig.updateSelectedControlDevices(
                app,
                emptyMap(),
                mapOf(current.entityId to current),
            )
            refreshLocalProjection(app)
            return false to "Failed to dispatch HA service action"
        }
        return true to ""
    }

    private fun isSubscribableControl(rel: SmartRelatedEntity): Boolean {
        if (rel.haSynced) return false
        if ('#' in rel.entityId) return false
        return rel.kind != SmartRelatedKind.SENSOR &&
            rel.kind != SmartRelatedKind.SELECT &&
            rel.kind != SmartRelatedKind.COLOR &&
            rel.kind != SmartRelatedKind.TEXT
    }

    private fun refreshSingleControlLater(app: Context, comp: ComponentName, rawId: String) {
        scope.launch {
            val (devMap, relMap) = ControlsProviderClient.subscribeControlsOnce(app, comp, listOf(rawId))
            if (devMap.isNotEmpty() || relMap.isNotEmpty()) {
                MyDevicesConfig.updateSelectedControlDevices(app, devMap, relMap)
                refreshLocalProjection(app)
            }
        }
    }

    private fun notifySnapshotChanged(app: Context) {
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lastNotifyElapsedMs
        if (elapsed >= NOTIFY_COALESCE_MS) {
            lastNotifyElapsedMs = now
            dispatchNotify(app)
            return
        }
        if (notifyJob?.isActive == true) return
        notifyJob = scope.launch {
            delay(NOTIFY_COALESCE_MS - elapsed)
            lastNotifyElapsedMs = SystemClock.elapsedRealtime()
            dispatchNotify(app)
        }
    }

    private fun dispatchNotify(app: Context) {
        runCatching {
            app.contentResolver.notifyChange(MyDevicesContract.SNAPSHOT_URI, null)
        }.onFailure {
            Log.w(TAG, "notifyChange failed: ${it.message}")
        }
    }
}
