package io.github.ra1nify.realos.xposed.hooks.mydevices

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.mydevices.MyDevicesContract
import io.github.ra1nify.realos.util.ModuleTeardown
import io.github.ra1nify.realos.util.RealOSLog as Log
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hooks io.homeassistant.companion.android HaControlsProviderService to sync
 * device-to-entity ownership and read-only sensor/binary_sensor states to realOS.
 */
internal object HaCompanionHook {

    private const val TAG = "RealOS-HaCompanionHook"
    private const val HOOK_KEY = "mydevices_ha_companion"
    private const val SYNC_COOLDOWN_MS = 15_000L
    private const val SUSPEND_TIMEOUT_SEC = 10L

    private const val CLS_CONTROLS_SERVICE =
        "io.homeassistant.companion.android.controls.HaControlsProviderService"
    private const val CLS_ENTITIES_DISPLAY_MGR =
        "io.homeassistant.companion.android.common.data.integration.display.EntitiesForDisplayManager"
    private const val CLS_SERVER_MGR =
        "io.homeassistant.companion.android.common.data.servers.ServerManager"
    private const val CLS_WS_REPO =
        "io.homeassistant.companion.android.common.data.websocket.WebSocketRepository"
    private const val CLS_INTEGRATION_REPO =
        "io.homeassistant.companion.android.common.data.integration.IntegrationRepository"
    private const val CLS_ENTITY_FILTER =
        "io.homeassistant.companion.android.common.data.integration.EntityFilter"
    private const val CLS_ENTITY =
        "io.homeassistant.companion.android.common.data.integration.Entity"
    private const val CLS_DISPLAY_STATE_LOADED =
        "io.homeassistant.companion.android.common.data.integration.display.EntityDisplayState\$Loaded"
    private const val CLS_CONTINUATION = "kotlin.coroutines.Continuation"
    private const val CLS_EMPTY_COROUTINE_CTX = "kotlin.coroutines.EmptyCoroutineContext"
    private const val CLS_INTRINSICS_KT = "kotlin.coroutines.intrinsics.IntrinsicsKt"
    private const val CLS_FLOW = "kotlinx.coroutines.flow.Flow"
    private const val CLS_FLOW_COLLECTOR = "kotlinx.coroutines.flow.FlowCollector"
    private const val CLS_FUNCTION1 = "kotlin.jvm.functions.Function1"
    private val SYNC_DOMAINS = setOf("sensor", "binary_sensor", "select", "input_select", "text", "input_text")
    private val SELECT_DOMAINS = setOf("select", "input_select")
    private val TEXT_DOMAINS = setOf("text", "input_text")
    private val COLOR_CAPABLE_MODES = setOf("rgb", "hs", "xy", "rgbw", "rgbww")
    private val SAFE_HA_IDENT = Regex("^[a-z0-9_]+$")

    private data class HaHandles(
        val classLoader: ClassLoader,
        val svcCls: Class<*>,
        val serverMgrCls: Class<*>,
        val entitiesMgrCtor: java.lang.reflect.Constructor<*>?,
        val onCreate: Method,
        val onDestroy: Method,
        val createPublisherMethods: List<Method>,
        val serverManagerField: Field,
        val entitiesManagerField: Field,
        val serversMethod: Method,
        val wsRepoMethod: Method,
        val integrationRepoMethod: Method?,
        val callActionMethod: Method?,
        val wsGetStatesMethod: Method?,
        val entityGetIdMethod: Method?,
        val entityGetAttributesMethod: Method?,
        val getEntityRegistryDisplay: Method,
        val registryTakesFilter: Boolean,
        val snapshotInContext: Method,
        val snapshotTakesFilter: Boolean,
        val entityFilterCtor: java.lang.reflect.Constructor<*>?,
        val function1Cls: Class<*>?,
        val entityGetDomain: Method?,
        val continuationCls: Class<*>,
        val emptyContextInstance: Any,
        val coroutineSuspended: Any,
        val flowCollectMethod: Method,
        val flowCollectorCls: Class<*>,
        val loadedStateCls: Class<*>,
        val loadedGetEntities: Method,
        val unitInstance: Any,
    )

    @Volatile
    private var active = false

    @Volatile
    private var handles: HaHandles? = null

    @Volatile
    private var lastSyncElapsedMs: Long = 0L

    private val syncing = AtomicBoolean(false)
    private val syncExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "RealOS-HaSensorSync").apply { isDaemon = true }
    }

    @Volatile
    private var appRef: WeakReference<Application>? = null

    @Volatile
    private var serviceRef: WeakReference<Context>? = null

    @Volatile
    private var cachedAppDisplayMgr: Any? = null

    @Volatile
    private var refreshReceiver: BroadcastReceiver? = null

    fun setActive(enabled: Boolean) {
        active = enabled
    }

    fun install(module: XposedModule, app: Application, enabled: Boolean) {
        active = enabled
        val resolved = resolveHandles(app.classLoader)
        if (resolved == null) {
            Log.w(TAG, "HookPoint[$HOOK_KEY] state=MISSING (fail closed)")
            return
        }
        handles = resolved
        appRef = WeakReference(app)
        registerBridgeReceiver(app)

        val hookers = mutableListOf<XposedInterface.HookHandle>()
        fun hook(method: Method, block: (XposedInterface.Chain) -> Any?) {
            runCatching {
                module.hook(method).intercept { chain -> block(chain) }
            }.onSuccess {
                hookers += it
            }.onFailure {
                Log.w(TAG, "HookPoint[$HOOK_KEY] hook ${method.name} failed: ${it.message}")
            }
        }

        hook(resolved.onCreate) { chain ->
            val res = chain.proceed()
            val svc = chain.thisObject as? Context
            if (svc != null && resolved.svcCls.isInstance(svc)) {
                serviceRef = WeakReference(svc)
            }
            res
        }

        hook(resolved.onDestroy) { chain ->
            if (chain.thisObject === serviceRef?.get()) {
                serviceRef = null
            }
            chain.proceed()
        }

        for (pubMethod in resolved.createPublisherMethods) {
            hook(pubMethod) { chain ->
                val res = chain.proceed()
                val svc = chain.thisObject as? Context
                if (active && svc != null && resolved.svcCls.isInstance(svc)) {
                    scheduleSyncAsync(svc, force = false)
                }
                res
            }
        }

        ModuleTeardown.register("mydevices.ha_companion") {
            reset()
            hookers.forEach { runCatching { it.unhook() } }
            hookers.clear()
        }
        Log.i(
            TAG,
            "HookPoint[$HOOK_KEY] state=FOUND hooks=${hookers.size} " +
                "regFilter=${resolved.registryTakesFilter} snapFilter=${resolved.snapshotTakesFilter}",
        )
    }

    fun reset() {
        active = false
        unregisterBridgeReceiver()
        serviceRef = null
        appRef = null
        cachedAppDisplayMgr = null
        handles = null
    }

    private fun registerBridgeReceiver(app: Application) {
        if (refreshReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (!active) return
                when (intent?.action) {
                    MyDevicesContract.ACTION_REFRESH_HA_SENSORS -> {
                        val ctx = serviceRef?.get() ?: appRef?.get() ?: return
                        scheduleSyncAsync(ctx, force = true)
                    }
                    MyDevicesContract.ACTION_CALL_HA_SERVICE -> {
                        handleCallHaServiceAsync(intent)
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(MyDevicesContract.ACTION_REFRESH_HA_SENSORS)
            addAction(MyDevicesContract.ACTION_CALL_HA_SERVICE)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                app.registerReceiver(receiver, filter)
            }
            refreshReceiver = receiver
        }.onFailure {
            Log.w(TAG, "registerReceiver failed: ${it.message}")
        }
    }

    private fun unregisterBridgeReceiver() {
        val receiver = refreshReceiver ?: return
        refreshReceiver = null
        val app = appRef?.get() ?: serviceRef?.get()?.applicationContext ?: return
        runCatching { app.unregisterReceiver(receiver) }
    }

    private fun resolveManagers(context: Context, h: HaHandles): Pair<Any, Any>? {
        val svc = serviceRef?.get()
        if (svc != null && h.svcCls.isInstance(svc)) {
            val sm = runCatching { h.serverManagerField.get(svc) }.getOrNull()
            val dm = runCatching { h.entitiesManagerField.get(svc) }.getOrNull()
            if (sm != null && dm != null) return sm to dm
        }
        val app = appRef?.get() ?: (context.applicationContext as? Application) ?: return null
        val component = runCatching { app.javaClass.getMethod("generatedComponent").invoke(app) }.getOrNull()
            ?: return null
        val getter = component.javaClass.methods.firstOrNull {
            it.parameterCount == 0 && it.returnType == h.serverMgrCls
        } ?: return null
        val sm = runCatching { getter.invoke(component) }.getOrNull() ?: return null
        val dm = cachedAppDisplayMgr ?: h.entitiesMgrCtor?.let { ctor ->
            runCatching { ctor.newInstance(sm) }.getOrNull()?.also { cachedAppDisplayMgr = it }
        } ?: return null
        return sm to dm
    }

    private fun handleCallHaServiceAsync(intent: Intent) {
        val serverId = intent.getIntExtra(MyDevicesContract.EXTRA_HA_SERVER_ID, -1)
        val domain = intent.getStringExtra(MyDevicesContract.EXTRA_HA_DOMAIN)?.trim().orEmpty()
        val service = intent.getStringExtra(MyDevicesContract.EXTRA_HA_SERVICE)?.trim().orEmpty()
        if (serverId < 0 || !SAFE_HA_IDENT.matches(domain) || !SAFE_HA_IDENT.matches(service)) {
            return
        }
        val dataJson = intent.getStringExtra(MyDevicesContract.EXTRA_HA_DATA_JSON)?.trim().orEmpty()
        val dataMap: Map<String, Any> = if (dataJson.isNotEmpty()) {
            parseJsonObjectToMap(dataJson) ?: return
        } else {
            val entityId = intent.getStringExtra(MyDevicesContract.EXTRA_HA_ENTITY_ID)?.trim().orEmpty()
            val option = intent.getStringExtra(MyDevicesContract.EXTRA_HA_OPTION)?.trim().orEmpty()
            if (entityId.isEmpty() || option.isEmpty()) return
            mapOf("entity_id" to entityId, "option" to option)
        }
        if (dataMap.isEmpty()) return

        syncExecutor.execute {
            try {
                if (!active) return@execute
                val h = handles ?: return@execute
                val intRepoMethod = h.integrationRepoMethod ?: return@execute
                val callActionMethod = h.callActionMethod ?: return@execute
                val ctx = serviceRef?.get() ?: appRef?.get() ?: return@execute
                val (serverMgr, _) = resolveManagers(ctx, h) ?: return@execute
                val intRepo = suspendCall(h) { cont -> intRepoMethod.invoke(serverMgr, serverId, cont) }
                    ?: return@execute
                suspendCall(h) { cont -> callActionMethod.invoke(intRepo, domain, service, dataMap, cont) }
                Log.i(TAG, "Called HA action $domain.$service keys=${dataMap.keys}")
                scheduleSyncAsync(ctx, force = true)
            } catch (t: Throwable) {
                Log.w(TAG, "HA service call failed: ${t.message}")
            }
        }
    }

    private fun parseJsonObjectToMap(raw: String): Map<String, Any>? = runCatching {
        val obj = JSONObject(raw)
        val out = LinkedHashMap<String, Any>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.opt(k) ?: continue
            if (v !== JSONObject.NULL) {
                out[k] = unwrapJsonValue(v)
            }
        }
        out
    }.getOrNull()

    private fun unwrapJsonValue(value: Any): Any = when (value) {
        is JSONArray -> buildList {
            for (i in 0 until value.length()) {
                val item = value.opt(i)
                if (item != null && item !== JSONObject.NULL) {
                    add(unwrapJsonValue(item))
                }
            }
        }
        is JSONObject -> {
            val map = LinkedHashMap<String, Any>()
            val keys = value.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = value.opt(k)
                if (v != null && v !== JSONObject.NULL) {
                    map[k] = unwrapJsonValue(v)
                }
            }
            map
        }
        else -> value
    }

    private fun scheduleSyncAsync(service: Context, force: Boolean) {
        if (!active) return
        val now = SystemClock.elapsedRealtime()
        if (!force && lastSyncElapsedMs > 0L && now - lastSyncElapsedMs < SYNC_COOLDOWN_MS) {
            return
        }
        if (!syncing.compareAndSet(false, true)) return
        syncExecutor.execute {
            try {
                if (!active) return@execute
                val h = handles ?: return@execute
                syncInternal(service, h)
                lastSyncElapsedMs = SystemClock.elapsedRealtime()
            } catch (t: Throwable) {
                Log.w(TAG, "HA sensor sync failed: ${t.message}")
            } finally {
                syncing.set(false)
            }
        }
    }

    private fun syncInternal(context: Context, h: HaHandles) {
        val (serverMgr, displayMgr) = resolveManagers(context, h) ?: return

        val servers = (suspendCall(h) { cont -> h.serversMethod.invoke(serverMgr, cont) } as? List<*>)
            ?.filterNotNull()
            .orEmpty()
        if (servers.isEmpty()) return

        val emptyFilter = if (h.registryTakesFilter) {
            h.entityFilterCtor!!.newInstance(emptySet<String>(), emptySet<String>())
        } else {
            null
        }
        val snapshotFilterArg: Any = if (h.snapshotTakesFilter) {
            h.entityFilterCtor!!.newInstance(SYNC_DOMAINS, emptySet<String>())
        } else {
            buildSyncPredicateProxy(h)
        }
        val appCtx = context.applicationContext
        val outEntities = JSONArray()

        for (server in servers) {
            val serverId = runCatching { server.javaClass.getMethod("getId").invoke(server) as? Int }
                .getOrNull() ?: continue

            val entityToDevice = HashMap<String, String>()
            val wsRepo = suspendCall(h) { cont -> h.wsRepoMethod.invoke(serverMgr, serverId, cont) }
            if (wsRepo != null) {
                val regResp = suspendCall(h) { cont ->
                    if (h.registryTakesFilter) {
                        h.getEntityRegistryDisplay.invoke(wsRepo, emptyFilter, cont)
                    } else {
                        h.getEntityRegistryDisplay.invoke(wsRepo, cont)
                    }
                }
                val regEntries = regResp?.let {
                    runCatching { it.javaClass.getMethod("getEntities").invoke(it) as? List<*> }.getOrNull()
                }.orEmpty()
                for (entry in regEntries) {
                    if (entry == null) continue
                    val eid = runCatching {
                        entry.javaClass.getMethod("getEntityId").invoke(entry) as? String
                    }.getOrNull()?.trim().orEmpty()
                    val did = runCatching {
                        entry.javaClass.getMethod("getDeviceId").invoke(entry) as? String
                    }.getOrNull()?.trim().orEmpty()
                    if (eid.isNotEmpty() && did.isNotEmpty()) {
                        entityToDevice[eid] = did
                        val dom = eid.substringBefore('.')
                        if (dom !in SYNC_DOMAINS) {
                            outEntities.put(
                                JSONObject().apply {
                                    put("server_id", serverId)
                                    put("entity_id", eid)
                                    put("device_id", did)
                                },
                            )
                        }
                    }
                }
            }

            val flow = runCatching { h.snapshotInContext.invoke(displayMgr, serverId, snapshotFilterArg) }
                .getOrNull() ?: continue
            val items = collectLoadedEntities(h, flow)
            val attrsById = if (wsRepo != null) {
                fetchEntityAttributes(h, wsRepo)
            } else {
                emptyMap()
            }

            // Emit capability-driven synthetic controls for primary entities (e.g. light color/temp/effect, fan presets).
            for ((eid, did) in entityToDevice) {
                val attrs = attrsById[eid] ?: continue
                emitEntityCapabilityControls(serverId, eid, did, attrs, outEntities)
            }

            for (item in items) {
                if (item == null) continue
                val cls = item.javaClass
                val entityId = runCatching {
                    cls.getMethod("getEntityId").invoke(item) as? String
                }.getOrNull()?.trim().orEmpty()
                if (entityId.isEmpty()) continue
                val deviceId = entityToDevice[entityId].orEmpty()
                if (deviceId.isEmpty()) continue

                val domain = entityId.substringBefore('.')
                val isHidden = runCatching {
                    cls.getMethod("isHidden").invoke(item) as? Boolean
                }.getOrNull() ?: false
                val name = runCatching {
                    cls.getMethod("getName").invoke(item) as? String
                }.getOrNull()?.trim().orEmpty().ifEmpty { entityId }
                val rawState = runCatching {
                    cls.getMethod("getRawState").invoke(item) as? String
                }.getOrNull()?.trim().orEmpty()
                val friendlyState = runCatching {
                    val fs = cls.getMethod("getState").invoke(item) ?: return@runCatching rawState
                    fs.javaClass.getMethod("resolve", Context::class.java, java.lang.Boolean.TYPE)
                        .invoke(fs, appCtx, false) as? String
                }.getOrNull()?.trim().orEmpty().ifEmpty { rawState }
                val isActive = runCatching {
                    cls.getMethod("isActive").invoke(item) as? Boolean
                }.getOrNull() ?: false
                val deviceClass = runCatching {
                    cls.getMethod("getDeviceClass").invoke(item) as? String
                }.getOrNull()?.trim().orEmpty()
                val category = runCatching {
                    val cat = cls.getMethod("getEntityCategory").invoke(item) as? Enum<*>
                    cat?.name?.lowercase()
                }.getOrNull().orEmpty()

                val isSelect = domain in SELECT_DOMAINS
                val isText = domain in TEXT_DOMAINS
                val attrs = if (isSelect || isText) attrsById[entityId] else null
                val options = if (isSelect && attrs != null) {
                    extractStringList(attrs["options"])
                } else {
                    emptyList()
                }
                val multiSelect = isSelect && attrs?.get("multi_select") == true

                outEntities.put(
                    JSONObject().apply {
                        put("server_id", serverId)
                        put("entity_id", entityId)
                        put("device_id", deviceId)
                        put("domain", domain)
                        put("name", name)
                        put("state", if (isSelect || isText) rawState.ifEmpty { friendlyState } else friendlyState)
                        put("raw_state", rawState)
                        put("is_active", isActive)
                        put("is_hidden", isHidden)
                        if (deviceClass.isNotEmpty()) put("device_class", deviceClass)
                        if (category.isNotEmpty()) put("entity_category", category)
                        if (options.isNotEmpty()) put("options", JSONArray(options))
                        if (multiSelect) put("multi_select", true)
                        if (isSelect) {
                            put("service_domain", domain)
                            put("service_name", "select_option")
                            put("service_param", "option")
                        } else if (isText) {
                            put("service_domain", domain)
                            put("service_name", "set_value")
                            put("service_param", "value")
                        }
                    },
                )
            }
        }

        if (outEntities.length() == 0) return
        val payload = JSONObject().put("entities", outEntities).toString()
        val extras = Bundle().apply {
            putString(MyDevicesContract.EXTRA_HA_CONTEXT_JSON, payload)
        }
        appCtx.contentResolver.call(
            MyDevicesContract.SNAPSHOT_URI,
            MyDevicesContract.METHOD_SYNC_HA_CONTEXT,
            null,
            extras,
        )
        Log.i(TAG, "Synced HA context entities=${outEntities.length()}")
    }

    private fun suspendCall(h: HaHandles, block: (Any) -> Any?): Any? {
        val future = CompletableFuture<Any?>()
        val cont = Proxy.newProxyInstance(
            h.classLoader,
            arrayOf(h.continuationCls),
        ) { _, method, args ->
            when (method.name) {
                "getContext" -> h.emptyContextInstance
                "resumeWith" -> {
                    val res = args?.getOrNull(0)
                    if (res != null && res.javaClass.name.contains("Failure")) {
                        future.complete(null)
                    } else {
                        future.complete(res)
                    }
                    null
                }
                else -> null
            }
        }
        val ret = runCatching { block(cont) }.getOrNull()
        if (ret !== h.coroutineSuspended) {
            return ret
        }
        return runCatching { future.get(SUSPEND_TIMEOUT_SEC, TimeUnit.SECONDS) }.getOrNull()
    }

    private fun fetchEntityAttributes(h: HaHandles, wsRepo: Any): Map<String, Map<*, *>> {
        val getStates = h.wsGetStatesMethod ?: return emptyMap()
        val getId = h.entityGetIdMethod ?: return emptyMap()
        val getAttrs = h.entityGetAttributesMethod ?: return emptyMap()
        val states = (suspendCall(h) { cont -> getStates.invoke(wsRepo, cont) } as? Collection<*>)
            .orEmpty()
        val result = HashMap<String, Map<*, *>>()
        for (entity in states) {
            if (entity == null) continue
            val eid = runCatching { getId.invoke(entity) as? String }.getOrNull()?.trim().orEmpty()
            if (eid.isEmpty()) continue
            val attrs = runCatching { getAttrs.invoke(entity) as? Map<*, *> }.getOrNull() ?: continue
            result[eid] = attrs
        }
        return result
    }

    private fun emitEntityCapabilityControls(
        serverId: Int,
        entityId: String,
        deviceId: String,
        attrs: Map<*, *>,
        outEntities: JSONArray,
    ) {
        val domain = entityId.substringBefore('.').lowercase()
        when (domain) {
            "light" -> {
                val colorModes = extractStringList(attrs["supported_color_modes"]).map { it.lowercase() }
                if (colorModes.any { it in COLOR_CAPABLE_MODES }) {
                    val rgbHex = extractRgbHex(attrs["rgb_color"]) ?: "#FFFFFF"
                    outEntities.put(
                        JSONObject().apply {
                            put("server_id", serverId)
                            put("entity_id", "$entityId#color")
                            put("target_entity_id", entityId)
                            put("device_id", deviceId)
                            put("domain", "light")
                            put("kind", "color")
                            put("capability", "color")
                            put("state", rgbHex)
                            put("is_active", true)
                            put("service_domain", "light")
                            put("service_name", "turn_on")
                            put("service_param", "rgb_color")
                        },
                    )
                }
                if ("color_temp" in colorModes) {
                    val minK = (attrs["min_color_temp_kelvin"] as? Number)?.toDouble()
                    val maxK = (attrs["max_color_temp_kelvin"] as? Number)?.toDouble()
                    if (minK != null && maxK != null && maxK > minK) {
                        val curK = (attrs["color_temp_kelvin"] as? Number)?.toDouble() ?: ((minK + maxK) / 2.0)
                        outEntities.put(
                            JSONObject().apply {
                                put("server_id", serverId)
                                put("entity_id", "$entityId#color_temp")
                                put("target_entity_id", entityId)
                                put("device_id", deviceId)
                                put("domain", "light")
                                put("kind", "number")
                                put("capability", "color_temp")
                                put("state", curK.toInt().toString())
                                put("numeric_value", curK)
                                put("min_value", minK)
                                put("max_value", maxK)
                                put("step", 100.0)
                                put("unit", "K")
                                put("is_active", true)
                                put("service_domain", "light")
                                put("service_name", "turn_on")
                                put("service_param", "color_temp_kelvin")
                            },
                        )
                    }
                }
                val effects = extractStringList(attrs["effect_list"])
                if (effects.isNotEmpty()) {
                    val curEffect = attrs["effect"]?.toString()?.trim().orEmpty()
                    outEntities.put(
                        JSONObject().apply {
                            put("server_id", serverId)
                            put("entity_id", "$entityId#effect")
                            put("target_entity_id", entityId)
                            put("device_id", deviceId)
                            put("domain", "light")
                            put("kind", "select")
                            put("capability", "effect")
                            put("state", curEffect)
                            put("options", JSONArray(effects))
                            put("is_active", curEffect.isNotEmpty())
                            put("service_domain", "light")
                            put("service_name", "turn_on")
                            put("service_param", "effect")
                        },
                    )
                }
            }
            "fan" -> {
                val presets = extractStringList(attrs["preset_modes"])
                if (presets.isNotEmpty()) {
                    val curPreset = attrs["preset_mode"]?.toString()?.trim().orEmpty()
                    outEntities.put(
                        JSONObject().apply {
                            put("server_id", serverId)
                            put("entity_id", "$entityId#preset_mode")
                            put("target_entity_id", entityId)
                            put("device_id", deviceId)
                            put("domain", "fan")
                            put("kind", "select")
                            put("capability", "preset_mode")
                            put("state", curPreset)
                            put("options", JSONArray(presets))
                            put("is_active", curPreset.isNotEmpty())
                            put("service_domain", "fan")
                            put("service_name", "set_preset_mode")
                            put("service_param", "preset_mode")
                        },
                    )
                }
                val oscillating = attrs["oscillating"] as? Boolean
                if (oscillating != null) {
                    outEntities.put(
                        JSONObject().apply {
                            put("server_id", serverId)
                            put("entity_id", "$entityId#oscillating")
                            put("target_entity_id", entityId)
                            put("device_id", deviceId)
                            put("domain", "fan")
                            put("kind", "switch")
                            put("capability", "oscillating")
                            put("state", if (oscillating) "on" else "off")
                            put("is_active", oscillating)
                            put("service_domain", "fan")
                            put("service_name", "oscillate")
                            put("service_param", "oscillating")
                        },
                    )
                }
            }
            "media_player" -> {
                val sources = extractStringList(attrs["source_list"])
                if (sources.isNotEmpty()) {
                    val curSource = attrs["source"]?.toString()?.trim().orEmpty()
                    outEntities.put(
                        JSONObject().apply {
                            put("server_id", serverId)
                            put("entity_id", "$entityId#source")
                            put("target_entity_id", entityId)
                            put("device_id", deviceId)
                            put("domain", "media_player")
                            put("kind", "select")
                            put("capability", "source")
                            put("state", curSource)
                            put("options", JSONArray(sources))
                            put("is_active", curSource.isNotEmpty())
                            put("service_domain", "media_player")
                            put("service_name", "select_source")
                            put("service_param", "source")
                        },
                    )
                }
            }
        }
    }

    private fun extractStringList(raw: Any?): List<String> = when (raw) {
        is Collection<*> -> raw.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
        is Array<*> -> raw.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
        else -> emptyList()
    }

    private fun extractRgbHex(raw: Any?): String? {
        val nums = when (raw) {
            is Collection<*> -> raw.mapNotNull { (it as? Number)?.toInt() }
            is IntArray -> raw.toList()
            else -> return null
        }
        if (nums.size < 3) return null
        val r = nums[0].coerceIn(0, 255)
        val g = nums[1].coerceIn(0, 255)
        val b = nums[2].coerceIn(0, 255)
        return String.format("#%02X%02X%02X", r, g, b)
    }

    private fun buildSyncPredicateProxy(h: HaHandles): Any {
        val getDomain = h.entityGetDomain!!
        return Proxy.newProxyInstance(
            h.classLoader,
            arrayOf(h.function1Cls!!),
        ) { _, method, args ->
            when (method.name) {
                "invoke" -> {
                    val entity = args?.getOrNull(0)
                    val domain = if (entity != null) {
                        runCatching { getDomain.invoke(entity) as? String }.getOrNull()
                    } else {
                        null
                    }
                    domain in SYNC_DOMAINS
                }
                "toString" -> "RealOS-HaSyncPredicate"
                "hashCode" -> 0
                "equals" -> false
                else -> null
            }
        }
    }

    private fun collectLoadedEntities(h: HaHandles, flow: Any): List<*> {
        var captured: List<*> = emptyList<Any>()
        val collector = Proxy.newProxyInstance(
            h.classLoader,
            arrayOf(h.flowCollectorCls),
        ) { _, method, args ->
            if (method.name == "emit") {
                val value = args?.getOrNull(0)
                if (value != null && h.loadedStateCls.isInstance(value)) {
                    val raw = runCatching { h.loadedGetEntities.invoke(value) }.getOrNull()
                    val items = when (raw) {
                        is List<*> -> raw
                        is Collection<*> -> raw.toList()
                        else -> null
                    }
                    if (items != null) {
                        captured = items
                    }
                }
                h.unitInstance
            } else {
                null
            }
        }
        suspendCall(h) { cont -> h.flowCollectMethod.invoke(flow, collector, cont) }
        return captured
    }

    private fun resolveHandles(classLoader: ClassLoader): HaHandles? = runCatching {
        val svcCls = classLoader.loadClass(CLS_CONTROLS_SERVICE)
        val entitiesMgrCls = classLoader.loadClass(CLS_ENTITIES_DISPLAY_MGR)
        val serverMgrCls = classLoader.loadClass(CLS_SERVER_MGR)
        val wsRepoCls = classLoader.loadClass(CLS_WS_REPO)
        val intRepoCls = runCatching { classLoader.loadClass(CLS_INTEGRATION_REPO) }.getOrNull()
        val entityCls = runCatching { classLoader.loadClass(CLS_ENTITY) }.getOrNull()
        val filterCls = runCatching { classLoader.loadClass(CLS_ENTITY_FILTER) }.getOrNull()
        val loadedStateCls = classLoader.loadClass(CLS_DISPLAY_STATE_LOADED)
        val continuationCls = classLoader.loadClass(CLS_CONTINUATION)
        val emptyCtxCls = classLoader.loadClass(CLS_EMPTY_COROUTINE_CTX)
        val intrinsicsCls = classLoader.loadClass(CLS_INTRINSICS_KT)
        val flowCls = classLoader.loadClass(CLS_FLOW)
        val flowCollectorCls = classLoader.loadClass(CLS_FLOW_COLLECTOR)
        val unitCls = classLoader.loadClass("kotlin.Unit")

        val entitiesMgrCtor = runCatching { entitiesMgrCls.getConstructor(serverMgrCls) }.getOrNull()
        val onCreate = svcCls.getMethod("onCreate").apply { isAccessible = true }
        val onDestroy = svcCls.getMethod("onDestroy").apply { isAccessible = true }
        val createPublisherMethods = svcCls.declaredMethods.filter { m ->
            (m.name == "createPublisherForAllAvailable" && m.parameterCount == 0) ||
                (m.name == "createPublisherFor" && m.parameterCount == 1 && m.parameterTypes[0] == List::class.java)
        }.onEach { it.isAccessible = true }
        require(createPublisherMethods.isNotEmpty()) { "No createPublisher methods on $CLS_CONTROLS_SERVICE" }

        val serverManagerField = svcCls.getDeclaredField("serverManager").apply { isAccessible = true }
        val entitiesManagerField = svcCls.getDeclaredField("entitiesForDisplayManager")
            .apply { isAccessible = true }

        val serversMethod = serverMgrCls.getMethod("servers", continuationCls)
        val wsRepoMethod = serverMgrCls.getMethod("webSocketRepository", Integer.TYPE, continuationCls)
        val integrationRepoMethod = runCatching {
            serverMgrCls.getMethod("integrationRepository", Integer.TYPE, continuationCls)
        }.getOrNull()
        val callActionMethod = intRepoCls?.let { cls ->
            runCatching {
                cls.getMethod("callAction", String::class.java, String::class.java, Map::class.java, continuationCls)
            }.getOrNull()
        }
        val wsGetStatesMethod = runCatching { wsRepoCls.getMethod("getStates", continuationCls) }.getOrNull()
        val entityGetIdMethod = entityCls?.let { runCatching { it.getMethod("getEntityId") }.getOrNull() }
        val entityGetAttributesMethod = entityCls?.let { runCatching { it.getMethod("getAttributes") }.getOrNull() }

        val entityFilterCtor = filterCls?.let {
            runCatching { it.getConstructor(Set::class.java, Set::class.java) }.getOrNull()
        }

        val regWithFilter = if (filterCls != null && entityFilterCtor != null) {
            runCatching { wsRepoCls.getMethod("getEntityRegistryDisplay", filterCls, continuationCls) }.getOrNull()
        } else {
            null
        }
        val getEntityRegistryDisplay = regWithFilter
            ?: wsRepoCls.getMethod("getEntityRegistryDisplay", continuationCls)
        val registryTakesFilter = regWithFilter != null

        val snapWithFilter = if (filterCls != null && entityFilterCtor != null) {
            runCatching { entitiesMgrCls.getMethod("snapshotInContext", Integer.TYPE, filterCls) }.getOrNull()
        } else {
            null
        }
        val snapshotInContext: Method
        val snapshotTakesFilter: Boolean
        val function1Cls: Class<*>?
        val entityGetDomain: Method?
        if (snapWithFilter != null) {
            snapshotInContext = snapWithFilter
            snapshotTakesFilter = true
            function1Cls = null
            entityGetDomain = null
        } else {
            val fn1 = classLoader.loadClass(CLS_FUNCTION1)
            val eCls = entityCls ?: classLoader.loadClass(CLS_ENTITY)
            snapshotInContext = entitiesMgrCls.getMethod("snapshotInContext", Integer.TYPE, fn1)
            snapshotTakesFilter = false
            function1Cls = fn1
            entityGetDomain = eCls.getMethod("getDomain")
        }

        val emptyContextInstance = emptyCtxCls.getField("INSTANCE").get(null)!!
        val coroutineSuspended = intrinsicsCls.getMethod("getCOROUTINE_SUSPENDED").invoke(null)!!
        val flowCollectMethod = flowCls.getMethod("collect", flowCollectorCls, continuationCls)
        val loadedGetEntities = loadedStateCls.getMethod("getEntities")
        val unitInstance = unitCls.getField("INSTANCE").get(null)!!

        HaHandles(
            classLoader = classLoader,
            svcCls = svcCls,
            serverMgrCls = serverMgrCls,
            entitiesMgrCtor = entitiesMgrCtor,
            onCreate = onCreate,
            onDestroy = onDestroy,
            createPublisherMethods = createPublisherMethods,
            serverManagerField = serverManagerField,
            entitiesManagerField = entitiesManagerField,
            serversMethod = serversMethod,
            wsRepoMethod = wsRepoMethod,
            integrationRepoMethod = integrationRepoMethod,
            callActionMethod = callActionMethod,
            wsGetStatesMethod = wsGetStatesMethod,
            entityGetIdMethod = entityGetIdMethod,
            entityGetAttributesMethod = entityGetAttributesMethod,
            getEntityRegistryDisplay = getEntityRegistryDisplay,
            registryTakesFilter = registryTakesFilter,
            snapshotInContext = snapshotInContext,
            snapshotTakesFilter = snapshotTakesFilter,
            entityFilterCtor = entityFilterCtor,
            function1Cls = function1Cls,
            entityGetDomain = entityGetDomain,
            continuationCls = continuationCls,
            emptyContextInstance = emptyContextInstance,
            coroutineSuspended = coroutineSuspended,
            flowCollectMethod = flowCollectMethod,
            flowCollectorCls = flowCollectorCls,
            loadedStateCls = loadedStateCls,
            loadedGetEntities = loadedGetEntities,
            unitInstance = unitInstance,
        )
    }.onFailure {
        Log.w(TAG, "resolveHandles failed: ${it.message}")
    }.getOrNull()
}
