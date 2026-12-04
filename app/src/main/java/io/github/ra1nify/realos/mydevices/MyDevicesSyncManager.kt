package io.github.ra1nify.realos.mydevices

import android.content.Context
import android.os.SystemClock
import io.github.ra1nify.realos.BuildConfig
import io.github.ra1nify.realos.util.RealOSLog as Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coordinates the app-side Home Assistant connection, entity snapshot cache, and host change notifications.
 */
object MyDevicesSyncManager {

    private const val TAG = "RealOS-MyDevicesSync"
    private const val INITIAL_BACKOFF_MS = 2_000L
    private const val MAX_BACKOFF_MS = 60_000L
    private const val NOTIFY_COALESCE_MS = 120L
    private const val ACTION_WAIT_MS = 2_500L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = HaRestWsClient()
    private val stateLock = Any()

    private val _connectionStatus = MutableStateFlow(HaConnectionStatus())
    val connectionStatus: StateFlow<HaConnectionStatus> = _connectionStatus.asStateFlow()

    private val _availableEntities = MutableStateFlow<List<SmartDevice>>(emptyList())
    val availableEntities: StateFlow<List<SmartDevice>> = _availableEntities.asStateFlow()

    private val _projectedSnapshot = MutableStateFlow<List<SmartDevice>>(emptyList())
    val projectedSnapshot: StateFlow<List<SmartDevice>> = _projectedSnapshot.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var syncJob: Job? = null

    @Volatile
    private var activeSession: HaRestWsClient.ActiveWebSocketSession? = null

    @Volatile
    private var notifyJob: Job? = null

    @Volatile
    private var lastNotifyElapsedMs: Long = 0L

    fun startIfEnabled(context: Context) {
        if (!BuildConfig.SCOPE_MY_DEVICES) return
        val app = context.applicationContext
        appContext = app
        if (!MyDevicesConfig.isEnabled(app)) {
            stop(app)
            return
        }
        loadCachedIntoFlows(app)
        if (syncJob?.isActive == true) return
        launchSyncLoop(app)
    }

    fun ensureRunning(context: Context) {
        if (!BuildConfig.SCOPE_MY_DEVICES) return
        val app = context.applicationContext
        appContext = app
        if (!MyDevicesConfig.isEnabled(app)) return
        if (_availableEntities.value.isEmpty() && _projectedSnapshot.value.isEmpty()) {
            loadCachedIntoFlows(app)
        }
        if (syncJob?.isActive != true) {
            launchSyncLoop(app)
        }
    }

    fun restart(context: Context) {
        val app = context.applicationContext
        appContext = app
        stopInternal(app, notifyHost = false)
        startIfEnabled(app)
        notifySnapshotChanged(app)
    }

    fun stop(context: Context) {
        stopInternal(context.applicationContext, notifyHost = true)
    }

    private fun stopInternal(app: Context, notifyHost: Boolean) {
        syncJob?.cancel()
        syncJob = null
        activeSession?.close()
        activeSession = null
        _connectionStatus.value = HaConnectionStatus(stage = HaConnectionStage.IDLE)
        if (notifyHost) {
            synchronized(stateLock) {
                _projectedSnapshot.value = emptyList()
            }
            notifySnapshotChanged(app)
        }
    }

    fun refreshLocalProjection(context: Context) {
        val app = context.applicationContext
        appContext = app
        val selectedIds = MyDevicesConfig.getSelectedEntityIds(app)
        val controls = MyDevicesConfig.getSelectedControls(app)
        val projected = synchronized(stateLock) {
            val current = _availableEntities.value
            val haFiltered = current.filter { it.entityId in selectedIds }
            val merged = (haFiltered + controls).distinctBy { it.entityId }
            _projectedSnapshot.value = merged
            merged
        }
        MyDevicesConfig.saveCachedSnapshot(app, projected)
        notifySnapshotChanged(app)
    }

    fun unselectEntityFromHost(context: Context, entityId: String): Boolean {
        val app = context.applicationContext
        val ok = if (entityId.startsWith(MyDevicesContract.CONTROL_ID_PREFIX)) {
            MyDevicesConfig.removeSelectedControl(app, entityId)
        } else {
            MyDevicesConfig.toggleEntitySelected(app, entityId, selected = false)
        }
        if (ok) {
            refreshLocalProjection(app)
        }
        return ok
    }

    suspend fun testAndRefresh(context: Context): HaResult<HaServerInfo> {
        val app = context.applicationContext
        appContext = app
        val rawUrl = MyDevicesConfig.getBaseUrl(app)
        val token = MyDevicesConfig.getToken(app)
        val allowLan = MyDevicesConfig.isAllowLanCleartext(app)

        _connectionStatus.value = HaConnectionStatus(stage = HaConnectionStage.CONNECTING)
        Log.i(TAG, "testAndRefresh url=${MyDevicesConfig.normalizeInputUrl(rawUrl)} allowLan=$allowLan hasToken=${token.isNotBlank()}")
        val configRes = client.fetchConfig(rawUrl, token, allowLan)
        if (configRes is HaResult.Failure) {
            Log.w(TAG, "testAndRefresh config failed: stage=${configRes.stage} msg=${configRes.message}")
            _connectionStatus.value = HaConnectionStatus(
                stage = configRes.stage,
                message = configRes.message,
                updatedAtMs = System.currentTimeMillis(),
            )
            return configRes
        }
        val serverInfo = (configRes as HaResult.Success).data
        val statesRes = client.fetchStates(rawUrl, token, allowLan)
        if (statesRes is HaResult.Failure) {
            _connectionStatus.value = HaConnectionStatus(
                stage = statesRes.stage,
                haVersion = serverInfo.version,
                locationName = serverInfo.locationName,
                message = statesRes.message,
                updatedAtMs = System.currentTimeMillis(),
            )
            return statesRes
        }

        val devices = (statesRes as HaResult.Success).data
        Log.i(TAG, "testAndRefresh connected: version=${serverInfo.version} entities=${devices.size}")
        applyFullStates(app, devices)
        _connectionStatus.value = HaConnectionStatus(
            stage = HaConnectionStage.CONNECTED,
            haVersion = serverInfo.version,
            locationName = serverInfo.locationName,
            updatedAtMs = System.currentTimeMillis(),
        )
        if (MyDevicesConfig.isEnabled(app) && syncJob?.isActive != true) {
            launchSyncLoop(app)
        }
        return configRes
    }

    fun getCurrentSnapshotForHost(context: Context): Pair<Boolean, List<SmartDevice>> {
        val app = context.applicationContext
        if (!BuildConfig.SCOPE_MY_DEVICES || !MyDevicesConfig.isEnabled(app)) {
            return false to emptyList()
        }
        ensureRunning(app)
        refreshControlsAsync(app)
        val selected = MyDevicesConfig.getSelectedEntityIds(app)
        val controls = MyDevicesConfig.getSelectedControls(app)
        val list = synchronized(stateLock) {
            val snapshot = _projectedSnapshot.value
            val haList = if (snapshot.isNotEmpty()) {
                snapshot.filter { it.entityId in selected }
            } else {
                MyDevicesConfig.getCachedSnapshot(app).filter { it.entityId in selected }
            }
            (haList + controls).distinctBy { it.entityId }
        }
        return true to list
    }

    fun refreshControlsAsync(context: Context) {
        val app = context.applicationContext
        if (!MyDevicesConfig.isEnabled(app) || !MyDevicesConfig.isSystemControlsEnabled(app)) return
        val controls = MyDevicesConfig.getSelectedControls(app)
        if (controls.isEmpty()) return

        scope.launch {
            val byComponent = LinkedHashMap<android.content.ComponentName, MutableList<String>>()
            for (device in controls) {
                val (comp, rawId) = ControlsProviderClient.parseControlId(device.entityId) ?: continue
                byComponent.getOrPut(comp) { mutableListOf() }.add(rawId)
            }
            val updated = LinkedHashMap<String, SmartDevice>()
            for ((comp, ids) in byComponent) {
                updated.putAll(ControlsProviderClient.subscribeOnce(app, comp, ids))
            }
            if (updated.isNotEmpty()) {
                MyDevicesConfig.updateSelectedControlDevices(app, updated)
                refreshLocalProjection(app)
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
        if (entityId.startsWith(MyDevicesContract.CONTROL_ID_PREFIX)) {
            return executeControlProviderAction(app, entityId, action, value, mode)
        }
        val selected = MyDevicesConfig.getSelectedEntityIds(app)
        if (entityId !in selected) {
            return false to "Entity not selected"
        }
        val current = synchronized(stateLock) {
            _projectedSnapshot.value.firstOrNull { it.entityId == entityId }
                ?: _availableEntities.value.firstOrNull { it.entityId == entityId }
        } ?: return false to "Entity not found"

        val optimistic = current.withOptimisticAction(action, value, mode)
        applySingleState(app, optimistic)

        val result = runBlocking {
            withTimeoutOrNull(ACTION_WAIT_MS) {
                client.callService(
                    rawUrl = MyDevicesConfig.getBaseUrl(app),
                    token = MyDevicesConfig.getToken(app),
                    allowLanCleartext = MyDevicesConfig.isAllowLanCleartext(app),
                    device = current,
                    action = action,
                    value = value,
                    mode = mode,
                    activeWs = activeSession,
                )
            }
        }
        return when (result) {
            null -> true to "Dispatched"
            is HaResult.Success -> true to ""
            is HaResult.Failure -> {
                Log.w(TAG, "Service call failed for $entityId/${action.wireName}: ${result.message}")
                applySingleState(app, current)
                false to result.message
            }
        }
    }

    private fun executeControlProviderAction(
        app: Context,
        entityId: String,
        action: SmartActionType,
        value: String?,
        mode: String?,
    ): Pair<Boolean, String> {
        if (!MyDevicesConfig.isSystemControlsEnabled(app)) {
            return false to "System Controls API disabled"
        }
        val (comp, rawId) = ControlsProviderClient.parseControlId(entityId)
            ?: return false to "Invalid control ID"
        val current = MyDevicesConfig.getSelectedControls(app)
            .firstOrNull { it.entityId == entityId }
            ?: return false to "Control not selected"

        val controlAction = ControlsProviderClient.toControlAction(
            device = current,
            action = action,
            value = value?.toDoubleOrNull(),
            mode = mode,
        ) ?: return false to "Unsupported control action"

        val optimistic = current.withOptimisticAction(action, value, mode)
        MyDevicesConfig.updateSelectedControlDevices(app, mapOf(entityId to optimistic))
        refreshLocalProjection(app)

        val ok = ControlsProviderClient.performAction(app, comp, rawId, controlAction)
        if (!ok) {
            MyDevicesConfig.updateSelectedControlDevices(app, mapOf(entityId to current))
            refreshLocalProjection(app)
            return false to "Provider rejected action"
        }
        scope.launch {
            val refreshed = ControlsProviderClient.subscribeOnce(app, comp, listOf(rawId))
            if (refreshed.isNotEmpty()) {
                MyDevicesConfig.updateSelectedControlDevices(app, refreshed)
                refreshLocalProjection(app)
            }
        }
        return true to ""
    }

    private fun loadCachedIntoFlows(app: Context) {
        val cachedAvail = MyDevicesConfig.getCachedAvailableEntities(app)
        val selected = MyDevicesConfig.getSelectedEntityIds(app)
        val controls = MyDevicesConfig.getSelectedControls(app)
        val haSnap = if (cachedAvail.isNotEmpty()) {
            cachedAvail.filter { it.entityId in selected }
        } else {
            MyDevicesConfig.getCachedSnapshot(app).filter { it.entityId in selected }
        }
        val cachedSnap = (haSnap + controls).distinctBy { it.entityId }
        synchronized(stateLock) {
            if (_availableEntities.value.isEmpty() && cachedAvail.isNotEmpty()) {
                _availableEntities.value = cachedAvail
            }
            if (_projectedSnapshot.value.isEmpty() && cachedSnap.isNotEmpty()) {
                _projectedSnapshot.value = cachedSnap
            }
        }
    }

    private fun launchSyncLoop(app: Context) {
        syncJob = scope.launch {
            var backoffMs = INITIAL_BACKOFF_MS
            while (isActive && MyDevicesConfig.isEnabled(app)) {
                val rawUrl = MyDevicesConfig.getBaseUrl(app)
                val token = MyDevicesConfig.getToken(app)
                val allowLan = MyDevicesConfig.isAllowLanCleartext(app)

                when (val urlCheck = MyDevicesConfig.validateServerUrl(rawUrl, allowLan)) {
                    is UrlCheckResult.Invalid -> {
                        Log.w(TAG, "syncLoop blocked by URL validation: ${urlCheck.error}")
                        val stage = when (urlCheck.error) {
                            UrlValidationError.CLEARTEXT_DISABLED,
                            UrlValidationError.CLEARTEXT_PUBLIC_BLOCKED -> HaConnectionStage.CLEARTEXT_BLOCKED
                            UrlValidationError.EMPTY -> HaConnectionStage.IDLE
                            UrlValidationError.INVALID_URL,
                            UrlValidationError.UNSUPPORTED_SCHEME -> HaConnectionStage.NETWORK_ERROR
                        }
                        _connectionStatus.value = HaConnectionStatus(
                            stage = stage,
                            message = urlCheck.error.name,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                        return@launch
                    }
                    is UrlCheckResult.Valid -> Unit
                }

                if (token.isBlank()) {
                    Log.w(TAG, "syncLoop stopped: access token is empty")
                    _connectionStatus.value = HaConnectionStatus(
                        stage = HaConnectionStage.AUTH_ERROR,
                        message = "Access token is empty",
                        updatedAtMs = System.currentTimeMillis(),
                    )
                    return@launch
                }

                _connectionStatus.value = _connectionStatus.value.copy(stage = HaConnectionStage.CONNECTING)

                var authFailed = false
                val res = try {
                    client.openWebSocketBlocking(
                        rawUrl = rawUrl,
                        token = token,
                        allowLanCleartext = allowLan,
                        listener = object : HaRestWsClient.WebSocketListener {
                            override fun onAuthenticated(session: HaRestWsClient.ActiveWebSocketSession) {
                                activeSession = session
                                backoffMs = INITIAL_BACKOFF_MS
                                _connectionStatus.value = _connectionStatus.value.copy(
                                    stage = HaConnectionStage.CONNECTED,
                                    message = "",
                                    updatedAtMs = System.currentTimeMillis(),
                                )
                            }

                            override fun onFullStates(devices: List<SmartDevice>) {
                                applyFullStates(app, devices)
                            }

                            override fun onStateChanged(device: SmartDevice) {
                                applySingleState(app, device)
                            }

                            override fun onAuthFailed(message: String) {
                                authFailed = true
                                _connectionStatus.value = HaConnectionStatus(
                                    stage = HaConnectionStage.AUTH_ERROR,
                                    message = message,
                                    updatedAtMs = System.currentTimeMillis(),
                                )
                            }
                        },
                    )
                } catch (e: CancellationException) {
                    throw e
                } finally {
                    activeSession = null
                }

                if (!isActive || !MyDevicesConfig.isEnabled(app) || authFailed) {
                    break
                }
                if (res is HaResult.Failure) {
                    if (res.stage == HaConnectionStage.AUTH_ERROR || res.stage == HaConnectionStage.CLEARTEXT_BLOCKED) {
                        _connectionStatus.value = HaConnectionStatus(
                            stage = res.stage,
                            message = res.message,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                        break
                    }
                    _connectionStatus.value = HaConnectionStatus(
                        stage = HaConnectionStage.NETWORK_ERROR,
                        message = res.message,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
            }
        }
    }

    private fun applyFullStates(app: Context, devices: List<SmartDevice>) {
        val sorted = devices.sortedWith(compareBy<SmartDevice> { it.domain.ordinal }.thenBy { it.name })
        val selectedIds = MyDevicesConfig.getSelectedEntityIds(app)
        val projected = sorted.filter { it.entityId in selectedIds }
        synchronized(stateLock) {
            _availableEntities.value = sorted
            _projectedSnapshot.value = projected
        }
        MyDevicesConfig.saveCachedAvailableEntities(app, sorted)
        MyDevicesConfig.saveCachedSnapshot(app, projected)
        notifySnapshotChanged(app)
    }

    private fun applySingleState(app: Context, device: SmartDevice) {
        val selectedIds = MyDevicesConfig.getSelectedEntityIds(app)
        var snapshotUpdated = false
        val projected = synchronized(stateLock) {
            val currentAvail = _availableEntities.value.toMutableList()
            val availIdx = currentAvail.indexOfFirst { it.entityId == device.entityId }
            if (availIdx >= 0) {
                currentAvail[availIdx] = device
            } else if (currentAvail.size < MyDevicesContract.MAX_AVAILABLE_ENTITIES) {
                currentAvail.add(device)
            }
            _availableEntities.value = currentAvail

            if (device.entityId in selectedIds) {
                val currentProj = _projectedSnapshot.value.toMutableList()
                val projIdx = currentProj.indexOfFirst { it.entityId == device.entityId }
                if (projIdx >= 0) {
                    currentProj[projIdx] = device
                } else if (currentProj.size < MyDevicesContract.MAX_SELECTED_ENTITIES) {
                    currentProj.add(device)
                }
                _projectedSnapshot.value = currentProj
                snapshotUpdated = true
                currentProj
            } else {
                _projectedSnapshot.value
            }
        }
        if (snapshotUpdated) {
            MyDevicesConfig.saveCachedSnapshot(app, projected)
            notifySnapshotChanged(app)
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
