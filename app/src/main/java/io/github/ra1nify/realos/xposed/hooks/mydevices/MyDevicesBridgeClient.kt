package io.github.ra1nify.realos.xposed.hooks.mydevices

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import io.github.ra1nify.realos.mydevices.MyDevicesContract
import io.github.ra1nify.realos.mydevices.SmartActionType
import io.github.ra1nify.realos.mydevices.SmartDevice
import io.github.ra1nify.realos.util.ModuleTeardown
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Host-process client for MyDevicesBridgeProvider, keeping an in-memory snapshot and ContentObserver.
 */
internal object MyDevicesBridgeClient {

    private const val TAG = "RealOS-MyDevicesBridgeClient"

    private const val METHOD_GET_SNAPSHOT = MyDevicesContract.METHOD_GET_SNAPSHOT
    private const val METHOD_EXECUTE_ACTION = MyDevicesContract.METHOD_EXECUTE_ACTION
    private const val METHOD_UNSELECT_DEVICE = MyDevicesContract.METHOD_UNSELECT_DEVICE
    private const val METHOD_OPEN_SOURCE_APP = MyDevicesContract.METHOD_OPEN_SOURCE_APP
    private const val METHOD_REFRESH_HA_SENSORS = MyDevicesContract.METHOD_REFRESH_HA_SENSORS
    private const val EXTRA_HA_DEVICE_ID = MyDevicesContract.EXTRA_HA_DEVICE_ID
    private const val EXTRA_ENABLED = MyDevicesContract.EXTRA_ENABLED
    private const val EXTRA_SNAPSHOT_JSON = MyDevicesContract.EXTRA_SNAPSHOT_JSON
    private const val EXTRA_ENTITY_ID = MyDevicesContract.EXTRA_ENTITY_ID
    private const val EXTRA_ACTION = MyDevicesContract.EXTRA_ACTION
    private const val EXTRA_VALUE = MyDevicesContract.EXTRA_VALUE
    private const val EXTRA_MODE = MyDevicesContract.EXTRA_MODE
    private const val EXTRA_OK = MyDevicesContract.EXTRA_OK

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var snapshot: List<SmartDevice> = emptyList()

    @Volatile
    private var byEntityId: Map<String, SmartDevice> = emptyMap()

    @Volatile
    private var bridgeEnabled: Boolean = false

    @Volatile
    private var hasFetchedOnce: Boolean = false

    @Volatile
    private var observer: ContentObserver? = null

    @Volatile
    private var executor: ExecutorService? = null

    @Volatile
    var onSnapshotUpdated: (() -> Unit)? = null

    @Volatile
    var onDetailPanelSnapshotUpdated: (() -> Unit)? = null

    private val isObserving = AtomicBoolean(false)
    private val isRefreshing = AtomicBoolean(false)
    private val pendingRefresh = AtomicBoolean(false)

    @Synchronized
    fun attach(context: Context) {
        ModuleTeardown.register("mydevices.bridge") { reset() }
        val app = context.applicationContext ?: context
        appContext = app
        if (executor == null || executor?.isShutdown == true) {
            executor = Executors.newSingleThreadExecutor { r ->
                Thread(r, "RealOS-MyDevicesBridge").apply { isDaemon = true }
            }
        }
        ensureObserver(app)
        refreshAsync(app)
    }

    @Synchronized
    fun reset() {
        val ctx = appContext
        val obs = observer
        observer = null
        isObserving.set(false)
        if (ctx != null && obs != null) {
            runCatching { ctx.contentResolver.unregisterContentObserver(obs) }
        }
        val exec = executor
        executor = null
        if (exec != null) {
            runCatching { exec.shutdownNow() }
        }
        isRefreshing.set(false)
        pendingRefresh.set(false)
        onSnapshotUpdated = null
        onDetailPanelSnapshotUpdated = null
        snapshot = emptyList()
        byEntityId = emptyMap()
        bridgeEnabled = false
        hasFetchedOnce = false
        appContext = null
    }

    fun getDevices(): List<SmartDevice> {
        ensureLoadedOffMain()
        return if (bridgeEnabled) snapshot else emptyList()
    }

    fun getDeviceById(deviceId: String?): SmartDevice? {
        if (deviceId.isNullOrBlank()) return null
        val entityId = if (deviceId.startsWith(MyDevicesContract.VIRTUAL_ID_PREFIX)) {
            deviceId.removePrefix(MyDevicesContract.VIRTUAL_ID_PREFIX)
        } else {
            deviceId
        }
        ensureLoadedOffMain()
        return if (bridgeEnabled) byEntityId[entityId] else null
    }

    fun refreshAsync(context: Context? = appContext) {
        val ctx = context ?: return
        val exec = executor ?: return
        if (exec.isShutdown) return
        if (!isRefreshing.compareAndSet(false, true)) {
            pendingRefresh.set(true)
            return
        }
        runCatching {
            exec.execute {
                try {
                    do {
                        pendingRefresh.set(false)
                        fetchSnapshot(ctx)
                    } while (pendingRefresh.get())
                } finally {
                    isRefreshing.set(false)
                    if (pendingRefresh.getAndSet(false)) {
                        refreshAsync(ctx)
                    }
                }
            }
        }.onFailure {
            isRefreshing.set(false)
        }
    }

    fun executeActionAsync(
        entityId: String,
        action: SmartActionType,
        value: String? = null,
        mode: String? = null,
        onComplete: ((Boolean) -> Unit)? = null,
    ) {
        val ctx = appContext ?: return
        val exec = executor ?: return
        if (exec.isShutdown) return
        applyOptimisticLocal(entityId, action, value, mode)
        runCatching {
            exec.execute {
                val args = Bundle().apply {
                    putString(EXTRA_ENTITY_ID, entityId)
                    putString(EXTRA_ACTION, action.wireName)
                    if (value != null) putString(EXTRA_VALUE, value)
                    if (mode != null) putString(EXTRA_MODE, mode)
                }
                val result = runCatching {
                    ctx.contentResolver.call(
                        MyDevicesContract.SNAPSHOT_URI,
                        METHOD_EXECUTE_ACTION,
                        null,
                        args,
                    )
                }.getOrNull()
                val ok = result?.getBoolean(EXTRA_OK, false) == true
                if (!ok) {
                    fetchSnapshot(ctx)
                }
                onComplete?.invoke(ok)
            }
        }
    }

    fun unselectDeviceAsync(entityId: String) {
        val ctx = appContext ?: return
        val exec = executor ?: return
        if (exec.isShutdown) return
        val filtered = snapshot.filterNot { it.entityId == entityId }
        snapshot = filtered
        byEntityId = filtered.associateBy { it.entityId }
        onSnapshotUpdated?.invoke()
        onDetailPanelSnapshotUpdated?.invoke()

        runCatching {
            exec.execute {
                val args = Bundle().apply {
                    putString(EXTRA_ENTITY_ID, entityId)
                }
                runCatching {
                    ctx.contentResolver.call(
                        MyDevicesContract.SNAPSHOT_URI,
                        METHOD_UNSELECT_DEVICE,
                        null,
                        args,
                    )
                }
                fetchSnapshot(ctx)
            }
        }
    }

    fun openSourceAppAsync(entityId: String) {
        val ctx = appContext ?: return
        val exec = executor ?: return
        if (exec.isShutdown) return
        runCatching {
            exec.execute {
                val args = Bundle().apply {
                    putString(EXTRA_ENTITY_ID, entityId)
                }
                runCatching {
                    ctx.contentResolver.call(
                        MyDevicesContract.SNAPSHOT_URI,
                        METHOD_OPEN_SOURCE_APP,
                        null,
                        args,
                    )
                }.onFailure {
                    Log.w(TAG, "open_source_app binder call failed: ${it.message}")
                }
            }
        }
    }

    fun refreshHaSensorsAsync(haDeviceId: String = "") {
        val ctx = appContext ?: return
        val exec = executor ?: return
        if (exec.isShutdown) return
        runCatching {
            exec.execute {
                val args = Bundle().apply {
                    if (haDeviceId.isNotEmpty()) {
                        putString(EXTRA_HA_DEVICE_ID, haDeviceId)
                    }
                }
                runCatching {
                    ctx.contentResolver.call(
                        MyDevicesContract.SNAPSHOT_URI,
                        METHOD_REFRESH_HA_SENSORS,
                        null,
                        args,
                    )
                }.onFailure {
                    Log.w(TAG, "refresh_ha_sensors binder call failed: ${it.message}")
                }
            }
        }
    }

    private fun ensureLoadedOffMain() {
        if (hasFetchedOnce) return
        val ctx = appContext ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            refreshAsync(ctx)
            return
        }
        fetchSnapshot(ctx)
    }

    private fun ensureObserver(context: Context) {
        if (!isObserving.compareAndSet(false, true)) return
        runCatching {
            val contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    refreshAsync(context)
                }
            }
            context.contentResolver.registerContentObserver(
                MyDevicesContract.SNAPSHOT_URI,
                true,
                contentObserver,
            )
            observer = contentObserver
        }.onFailure {
            isObserving.set(false)
            Log.w(TAG, "failed to register snapshot observer: ${it.message}")
        }
    }

    private fun fetchSnapshot(context: Context) {
        val bundle = runCatching {
            context.contentResolver.call(
                MyDevicesContract.SNAPSHOT_URI,
                METHOD_GET_SNAPSHOT,
                null,
                null,
            )
        }.onFailure {
            Log.w(TAG, "snapshot binder call failed: ${it.message}")
        }.getOrNull() ?: return

        hasFetchedOnce = true
        val enabled = bundle.getBoolean(EXTRA_ENABLED, false)
        val newList = if (enabled) {
            SmartDevice.fromJsonArray(bundle.getString(EXTRA_SNAPSHOT_JSON))
        } else {
            emptyList()
        }

        val changed = bridgeEnabled != enabled || snapshot != newList
        bridgeEnabled = enabled
        snapshot = newList
        byEntityId = newList.associateBy { it.entityId }

        if (changed) {
            Log.d(TAG, "snapshot updated: enabled=$enabled count=${newList.size}")
            onSnapshotUpdated?.invoke()
            onDetailPanelSnapshotUpdated?.invoke()
        }
    }

    private fun applyOptimisticLocal(
        entityId: String,
        action: SmartActionType,
        value: String?,
        mode: String?,
    ) {
        val current = byEntityId[entityId]
        if (current != null) {
            val updated = current.withOptimisticAction(action, value, mode)
            if (updated == current) return
            val nextList = snapshot.map { if (it.entityId == entityId) updated else it }
            snapshot = nextList
            byEntityId = nextList.associateBy { it.entityId }
            onSnapshotUpdated?.invoke()
            onDetailPanelSnapshotUpdated?.invoke()
            return
        }

        var changed = false
        val nextList = snapshot.map { device ->
            if (device.relatedEntities.none { it.entityId == entityId }) {
                device
            } else {
                val updatedRelated = device.relatedEntities.map { rel ->
                    if (rel.entityId == entityId) {
                        val nextRel = rel.withOptimisticAction(action, value, mode)
                        if (nextRel != rel) changed = true
                        nextRel
                    } else {
                        rel
                    }
                }
                device.copy(relatedEntities = updatedRelated)
            }
        }
        if (changed) {
            snapshot = nextList
            byEntityId = nextList.associateBy { it.entityId }
            onDetailPanelSnapshotUpdated?.invoke()
        }
    }
}
