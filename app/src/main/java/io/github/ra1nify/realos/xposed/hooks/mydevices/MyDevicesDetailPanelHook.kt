package io.github.ra1nify.realos.xposed.hooks.mydevices

import android.app.Activity
import android.content.Context
import android.content.Intent
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.BuildConfig
import io.github.ra1nify.realos.mydevices.MyDevicesContract
import io.github.ra1nify.realos.util.ModuleTeardown
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Routes Home Assistant device card taps in ColorOS Device Space (QuickCard and Control Center)
 * directly to realOS's own Level-1 half-sheet Activity ([MyDevicesContract.ACTION_DEVICE_PANEL]),
 * matching the official ColorOS OneSpace partner Activity model.
 */
internal object MyDevicesDetailPanelHook {

    private const val TAG = "RealOS-MyDevicesPanel"

    private const val VIRTUAL_ID_PREFIX = MyDevicesContract.VIRTUAL_ID_PREFIX
    private const val REALOS_PACKAGE = BuildConfig.APPLICATION_ID
    private const val ACTION_DEVICE_PANEL = MyDevicesContract.ACTION_DEVICE_PANEL
    private const val EXTRA_HOST_DEVICE_ID = MyDevicesContract.EXTRA_HOST_DEVICE_ID
    private const val EXTRA_ENTITY_ID = MyDevicesContract.EXTRA_ENTITY_ID
    private const val EXTRA_DEVICE_JSON = MyDevicesContract.EXTRA_DEVICE_JSON

    private val installed = AtomicBoolean(false)
    private val installedKeys = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var active = false

    @Volatile
    private var handles: MyDevicesHandles? = null

    fun install(
        module: XposedModule,
        @Suppress("UNUSED_PARAMETER") context: Context,
        resolvedHandles: MyDevicesHandles,
        isCoreProcess: Boolean,
    ) {
        val dp = resolvedHandles.detailPanelHandles
        if (dp == null || (dp.quickCardBuildDetailUri == null && dp.clickEventBuildDetailPanel == null)) {
            Log.w(TAG, "HookPoint[mydevices_detail_panel] state=MISSING (fail closed)")
            return
        }
        if (!installed.compareAndSet(false, true)) return

        ModuleTeardown.register("mydevices.detail_panel") { reset() }
        handles = resolvedHandles
        active = true

        dp.quickCardBuildDetailUri?.let { uriMethod ->
            safeHook(module, uriMethod, MyDevicesSymbols.KEY_DETAIL_QUICK_CARD) { chain ->
                onQuickCardBuildDetailUri(chain)
            }
        }

        dp.clickEventBuildDetailPanel?.let { clickMethod ->
            safeHook(module, clickMethod, MyDevicesSymbols.KEY_DETAIL_CLICK_EVENT) { chain ->
                onClickEventBuildDetailPanel(dp, chain)
            }
        }

        if (!isCoreProcess) {
            safeHook(module, dp.panelResolveProvider, "${MyDevicesSymbols.KEY_DETAIL_PANEL_HOST}_redirect") { chain ->
                onPluginPanelHostRedirect(chain)
            }
        }

        Log.i(
            TAG,
            "HookPoint[mydevices_detail_panel] state=FOUND process=${if (isCoreProcess) "core" else "cards"} " +
                "hooks=${installedKeys.size}",
        )
    }

    fun setRuntimeActive(enabled: Boolean) {
        active = enabled
    }

    fun reset() {
        active = false
        installedKeys.clear()
        handles = null
        installed.set(false)
    }

    private fun onQuickCardBuildDetailUri(chain: XposedInterface.Chain): Any? {
        val rawUri = chain.proceed() as? String ?: return null
        if (!active) return rawUri
        val h = handles ?: return rawUri
        val iDevice = chain.args.getOrNull(0) ?: return rawUri
        val rawId = runCatching { h.deviceIdGetter?.invoke(iDevice) as? String }.getOrNull()
        if (rawId.isNullOrBlank() || !rawId.startsWith(VIRTUAL_ID_PREFIX)) return rawUri

        return runCatching {
            val entityId = rawId.removePrefix(VIRTUAL_ID_PREFIX)
            val device = MyDevicesBridgeClient.getDeviceById(entityId)
            val intent = Intent(ACTION_DEVICE_PANEL).apply {
                setPackage(REALOS_PACKAGE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_ENTITY_ID, entityId)
                if (device != null) {
                    putExtra(EXTRA_DEVICE_JSON, device.toJson().toString())
                }
            }
            intent.toUri(Intent.URI_INTENT_SCHEME)
        }.onFailure {
            Log.w(TAG, "failed to rewrite quick card detail URI: ${it.message}")
        }.getOrDefault(rawUri)
    }

    private fun onClickEventBuildDetailPanel(
        dp: DetailPanelHandles,
        chain: XposedInterface.Chain,
    ): Any? {
        val events = chain.proceed() as? List<*> ?: return null
        if (!active) return events
        val h = handles ?: return events
        val iDevice = chain.args.getOrNull(0) ?: return events
        val rawId = runCatching { h.deviceIdGetter?.invoke(iDevice) as? String }.getOrNull()
        if (rawId.isNullOrBlank() || !rawId.startsWith(VIRTUAL_ID_PREFIX)) return events
        val eventCtor = dp.clickEventCtor ?: return events
        val paramCtor = dp.clickParamCtor ?: return events
        val paramFormatString = dp.paramFormatString ?: return events

        return runCatching {
            val entityId = rawId.removePrefix(VIRTUAL_ID_PREFIX)
            val device = MyDevicesBridgeClient.getDeviceById(entityId)
            events.map { event ->
                if (event == null) return@map null
                val cls = event.javaClass
                val type = cls.getMethod("getType").invoke(event) as? String ?: ""
                if (type != "activity") return@map event
                val flags = (cls.getMethod("getFlags").invoke(event) as? Int) ?: 0
                val dataUri = cls.getMethod("getDataUri").invoke(event) as? String ?: ""
                val uri = cls.getMethod("getUri").invoke(event) as? String ?: ""
                val method = cls.getMethod("getMethod").invoke(event) as? String ?: ""
                val newParams = ArrayList<Any>(2).apply {
                    add(paramCtor.newInstance(EXTRA_ENTITY_ID, entityId, paramFormatString))
                    if (device != null) {
                        add(paramCtor.newInstance(EXTRA_DEVICE_JSON, device.toJson().toString(), paramFormatString))
                    }
                }
                eventCtor.newInstance(
                    type,
                    REALOS_PACKAGE,
                    ACTION_DEVICE_PANEL,
                    flags,
                    dataUri,
                    uri,
                    method,
                    newParams,
                )
            }
        }.onFailure {
            Log.w(TAG, "failed to rewrite control center click event: ${it.message}")
        }.getOrDefault(events)
    }

    private fun onPluginPanelHostRedirect(chain: XposedInterface.Chain): Any? {
        if (!active) return chain.proceed()
        val activity = chain.thisObject as? Activity ?: return chain.proceed()
        val srcIntent = activity.intent ?: return chain.proceed()
        val rawHostId = srcIntent.getStringExtra(EXTRA_HOST_DEVICE_ID)?.trim().orEmpty()
        val explicitEntityId = srcIntent.getStringExtra(EXTRA_ENTITY_ID)?.trim().orEmpty()
        val entityId = when {
            explicitEntityId.isNotEmpty() -> explicitEntityId
            rawHostId.startsWith(VIRTUAL_ID_PREFIX) -> rawHostId.removePrefix(VIRTUAL_ID_PREFIX)
            else -> ""
        }
        if (entityId.isEmpty()) return chain.proceed()

        val device = MyDevicesBridgeClient.getDeviceById(entityId)
        val targetIntent = Intent(ACTION_DEVICE_PANEL).apply {
            setPackage(REALOS_PACKAGE)
            putExtra(EXTRA_ENTITY_ID, entityId)
            if (device != null) {
                putExtra(EXTRA_DEVICE_JSON, device.toJson().toString())
            } else {
                srcIntent.getStringExtra(EXTRA_DEVICE_JSON)?.let { putExtra(EXTRA_DEVICE_JSON, it) }
            }
        }
        runCatching {
            activity.startActivity(targetIntent)
            activity.finish()
            @Suppress("DEPRECATION")
            activity.overridePendingTransition(0, 0)
        }.onFailure {
            Log.w(TAG, "failed to redirect PluginPanelHostActivity to realOS panel: ${it.message}")
        }
        return null
    }

    private fun safeHook(
        module: XposedModule,
        method: Method,
        key: String,
        interceptor: (XposedInterface.Chain) -> Any?,
    ) {
        if (!installedKeys.add(key)) return
        runCatching {
            module.hook(method).intercept { chain -> interceptor(chain) }
        }.onFailure {
            installedKeys.remove(key)
            Log.w(TAG, "HookPoint[$key] hook failed: ${it.message}")
        }
    }
}
