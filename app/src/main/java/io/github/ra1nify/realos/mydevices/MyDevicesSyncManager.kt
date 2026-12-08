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

        return executeRelatedControlAction(app, comp, rawId, related, action, value)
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
    ): Pair<Boolean, String> {
        val controlAction = ControlsProviderClient.toControlActionForRelated(
            related = current,
            action = action,
            value = value?.toDoubleOrNull(),
        ) ?: return false to "Unsupported related control action"

        val optimistic = current.withOptimisticAction(action, value, null)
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
