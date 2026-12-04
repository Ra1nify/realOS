package io.github.ra1nify.realos.xposed.hooks.mydevices

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.mydevices.MyDevicesContract
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Installs hooks on DeviceAppConfigManager, ProductWhiteListConfig, DevicesDao, DevicesManager,
 * and ControlCenterManager to project virtual Home Assistant devices without polluting SQLite.
 */
internal object MyDevicesRegistryHook {

    private const val TAG = "RealOS-MyDevicesRegistry"
    private const val VIRTUAL_ID_PREFIX = MyDevicesContract.VIRTUAL_ID_PREFIX

    private val installed = AtomicBoolean(false)
    private val installedKeys = ConcurrentHashMap.newKeySet<String>()
    private val daoObservers = CopyOnWriteArrayList<WeakReference<Any>>()
    private val whitelistListeners = CopyOnWriteArrayList<WeakReference<Any>>()
    private val controlCenterRefs = CopyOnWriteArrayList<WeakReference<Any>>()

    @Volatile
    private var active = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var handles: MyDevicesHandles? = null

    @Volatile
    private var cachedDeviceApp: Any? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    fun install(
        module: XposedModule,
        context: Context,
        resolvedHandles: MyDevicesHandles,
    ) {
        if (!installed.compareAndSet(false, true)) return
        appContext = context.applicationContext ?: context
        handles = resolvedHandles
        active = true
        cachedDeviceApp = MyDevicesModelMapper.createDeviceApp(resolvedHandles)

        MyDevicesBridgeClient.onSnapshotUpdated = { notifyHostRefresh() }

        safeHook(module, resolvedHandles.isSupport, MyDevicesSymbols.KEY_APP_SUPPORT) { chain ->
            if (!active) return@safeHook chain.proceed()
            val pkg = chain.args.getOrNull(0) as? String
            if (pkg == MyDevicesContract.VIRTUAL_APP_PACKAGE) return@safeHook true
            chain.proceed()
        }

        safeHook(module, resolvedHandles.isSupportDetailPanel, MyDevicesSymbols.KEY_APP_DETAIL_PANEL) { chain ->
            if (!active) return@safeHook chain.proceed()
            val pkg = chain.args.getOrNull(0) as? String
            if (pkg == MyDevicesContract.VIRTUAL_APP_PACKAGE) return@safeHook true
            chain.proceed()
        }

        safeHook(module, resolvedHandles.getDeviceApp, MyDevicesSymbols.KEY_APP_GET) { chain ->
            if (!active) return@safeHook chain.proceed()
            val pkg = chain.args.getOrNull(0) as? String
            if (pkg == MyDevicesContract.VIRTUAL_APP_PACKAGE) {
                return@safeHook cachedDeviceApp ?: chain.proceed()
            }
            chain.proceed()
        }

        safeHook(module, resolvedHandles.isValidProduct, MyDevicesSymbols.KEY_WHITELIST_VALID) { chain ->
            if (!active) return@safeHook chain.proceed()
            val h = handles ?: return@safeHook chain.proceed()
            val iDevice = chain.args.getOrNull(0)
            if (MyDevicesModelMapper.extractPackageName(h, iDevice) == MyDevicesContract.VIRTUAL_APP_PACKAGE) {
                return@safeHook true
            }
            chain.proceed()
        }

        resolvedHandles.whitelistAddListener?.let { method ->
            safeHook(module, method, MyDevicesSymbols.KEY_WHITELIST_LISTENER) { chain ->
                if (active) {
                    val listener = chain.args.getOrNull(0)
                    if (listener != null) recordWeakUnique(whitelistListeners, listener)
                }
                chain.proceed()
            }
        }

        safeHook(module, resolvedHandles.daoQueryDevices, MyDevicesSymbols.KEY_DAO_QUERY_DEVICES) { chain ->
            val baseResult = chain.proceed()
            if (!active) return@safeHook baseResult
            mergeVirtualDevices(baseResult as? List<*>)
        }

        safeHook(module, resolvedHandles.daoQueryById, MyDevicesSymbols.KEY_DAO_QUERY_BY_ID) { chain ->
            if (!active) return@safeHook chain.proceed()
            val id = chain.args.getOrNull(0) as? String
            if (id != null && id.startsWith(VIRTUAL_ID_PREFIX)) {
                return@safeHook buildSingleVirtualDevice(id)
            }
            chain.proceed()
        }

        resolvedHandles.daoInsertOne?.let { method ->
            safeHook(module, method, MyDevicesSymbols.KEY_DAO_INSERT_ONE) { chain ->
                if (!active) return@safeHook chain.proceed()
                val h = handles ?: return@safeHook chain.proceed()
                if (MyDevicesModelMapper.isVirtualDevice(h, chain.args.getOrNull(0))) {
                    return@safeHook true
                }
                chain.proceed()
            }
        }

        resolvedHandles.daoInsertList?.let { method ->
            safeHook(module, method, MyDevicesSymbols.KEY_DAO_INSERT_LIST) { chain ->
                onListMutation(chain)
            }
        }

        resolvedHandles.daoUpdateOne?.let { method ->
            safeHook(module, method, MyDevicesSymbols.KEY_DAO_UPDATE_ONE) { chain ->
                if (!active) return@safeHook chain.proceed()
                val h = handles ?: return@safeHook chain.proceed()
                if (MyDevicesModelMapper.isVirtualDevice(h, chain.args.getOrNull(0))) {
                    return@safeHook true
                }
                chain.proceed()
            }
        }

        resolvedHandles.daoUpdateList?.let { method ->
            safeHook(module, method, MyDevicesSymbols.KEY_DAO_UPDATE_LIST) { chain ->
                onListMutation(chain)
            }
        }

        safeHook(module, resolvedHandles.daoRemove, MyDevicesSymbols.KEY_DAO_REMOVE) { chain ->
            if (!active) return@safeHook chain.proceed()
            val id = chain.args.getOrNull(0) as? String
            if (id != null && id.startsWith(VIRTUAL_ID_PREFIX)) {
                val entityId = id.removePrefix(VIRTUAL_ID_PREFIX)
                MyDevicesBridgeClient.unselectDeviceAsync(entityId)
                return@safeHook true
            }
            chain.proceed()
        }

        resolvedHandles.daoRegisterObserver?.let { method ->
            safeHook(module, method, MyDevicesSymbols.KEY_DAO_REGISTER_OBSERVER) { chain ->
                if (active) {
                    val observer = chain.args.getOrNull(0)
                    if (observer != null) recordWeakUnique(daoObservers, observer)
                }
                chain.proceed()
            }
        }

        resolvedHandles.devicesManagerGetDevices?.let { method ->
            safeHook(module, method, MyDevicesSymbols.KEY_DEVICES_MANAGER_GET) { chain ->
                val baseResult = chain.proceed()
                if (!active) return@safeHook baseResult
                mergeVirtualDevices(baseResult as? List<*>)
            }
        }

        resolvedHandles.controlCenterWriteNum?.let { method ->
            safeHook(module, method, MyDevicesSymbols.KEY_CONTROL_CENTER_WRITE_NUM) { chain ->
                if (active) {
                    val target = chain.thisObject
                    if (target != null) recordWeakUnique(controlCenterRefs, target)
                }
                chain.proceed()
            }
        }
    }

    fun setRuntimeActive(enabled: Boolean) {
        active = enabled
    }

    fun notifyHostRefresh() {
        val h = handles ?: return

        // Notify :cards observers on main looper.
        val observerMethod = h.observerOnChanged
        if (observerMethod != null && daoObservers.isNotEmpty()) {
            mainHandler.post {
                val it = daoObservers.iterator()
                while (it.hasNext()) {
                    val ref = it.next()
                    val obs = ref.get()
                    if (obs == null) {
                        daoObservers.remove(ref)
                        continue
                    }
                    runCatching { observerMethod.invoke(obs) }
                        .onFailure { Log.w(TAG, "observer.onChanged failed: ${it.message}") }
                }
            }
        }

        // Notify ControlCenterManager whitelist listeners in Core process.
        val wlMethod = h.onWhiteListChanged
        if (wlMethod != null && whitelistListeners.isNotEmpty()) {
            val it = whitelistListeners.iterator()
            while (it.hasNext()) {
                val ref = it.next()
                val listener = ref.get()
                if (listener == null) {
                    whitelistListeners.remove(ref)
                    continue
                }
                runCatching { wlMethod.invoke(listener) }
                    .onFailure { Log.w(TAG, "onWhiteListChanged failed: ${it.message}") }
            }
        }

        val writeNumMethod = h.controlCenterWriteNum
        if (writeNumMethod != null && controlCenterRefs.isNotEmpty()) {
            val it = controlCenterRefs.iterator()
            while (it.hasNext()) {
                val ref = it.next()
                val cc = ref.get()
                if (cc == null) {
                    controlCenterRefs.remove(ref)
                    continue
                }
                runCatching { writeNumMethod.invoke(cc) }
                    .onFailure { Log.w(TAG, "writeDevicesNumToSettings failed: ${it.message}") }
            }
        }
    }

    fun reset() {
        active = false
        installed.set(false)
        installedKeys.clear()
        daoObservers.clear()
        whitelistListeners.clear()
        controlCenterRefs.clear()
        cachedDeviceApp = null
        handles = null
        appContext = null
    }

    private fun onListMutation(chain: XposedInterface.Chain): Any? {
        if (!active) return chain.proceed()
        val h = handles ?: return chain.proceed()
        val input = chain.args.getOrNull(0) as? List<*> ?: return chain.proceed()
        val nonVirtual = input.filterNot { MyDevicesModelMapper.isVirtualDevice(h, it) }
        if (nonVirtual.size == input.size) return chain.proceed()
        if (nonVirtual.isEmpty()) return true
        val nextArgs = chain.args.toMutableList().apply { this[0] = nonVirtual }.toTypedArray()
        return chain.proceed(nextArgs)
    }

    private fun mergeVirtualDevices(nativeList: List<*>?): List<Any?> {
        val h = handles ?: return nativeList ?: emptyList()
        val ctx = appContext ?: return nativeList ?: emptyList()
        if (!h.modelsReady) return nativeList ?: emptyList()

        return runCatching {
            val nativeFiltered = (nativeList ?: emptyList<Any?>()).filterNot { item ->
                MyDevicesModelMapper.isVirtualDevice(h, item)
            }
            val virtualDevices = MyDevicesBridgeClient.getDevices().mapNotNull { device ->
                MyDevicesModelMapper.toDeviceInfo(ctx, h, device)
            }
            if (virtualDevices.isEmpty()) {
                nativeFiltered
            } else {
                ArrayList<Any?>(nativeFiltered.size + virtualDevices.size).apply {
                    addAll(nativeFiltered)
                    addAll(virtualDevices)
                }
            }
        }.onFailure {
            Log.w(TAG, "mergeVirtualDevices failed: ${it.message}")
        }.getOrElse {
            nativeList ?: emptyList()
        }
    }

    private fun buildSingleVirtualDevice(deviceId: String): Any? {
        val h = handles ?: return null
        val ctx = appContext ?: return null
        if (!h.modelsReady) return null
        val smartDevice = MyDevicesBridgeClient.getDeviceById(deviceId) ?: return null
        return MyDevicesModelMapper.toDeviceInfo(ctx, h, smartDevice)
    }

    private fun safeHook(
        module: XposedModule,
        method: Method?,
        key: String,
        handler: (XposedInterface.Chain) -> Any?,
    ) {
        if (method == null) {
            Log.w(TAG, "HookPoint[$key] state=MISSING (null method)")
            return
        }
        if (!installedKeys.add(key)) return
        runCatching {
            method.isAccessible = true
            module.hook(method).intercept(handler)
            Log.i(TAG, "HookPoint[$key] state=FOUND")
        }.onFailure {
            installedKeys.remove(key)
            Log.w(TAG, "HookPoint[$key] state=ERROR (${it.message})")
        }
    }

    private fun recordWeakUnique(list: CopyOnWriteArrayList<WeakReference<Any>>, instance: Any) {
        val iterator = list.iterator()
        while (iterator.hasNext()) {
            val ref = iterator.next()
            val existing = ref.get()
            if (existing == null) {
                list.remove(ref)
            } else if (existing === instance) {
                return
            }
        }
        list.add(WeakReference(instance))
    }
}
