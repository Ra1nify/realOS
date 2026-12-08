package io.github.ra1nify.realos.xposed.hooks.mydevices

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.mydevices.ControlsProviderApp
import io.github.ra1nify.realos.mydevices.ControlsProviderClient
import io.github.ra1nify.realos.mydevices.MyDevicesContract
import io.github.ra1nify.realos.mydevices.SmartActionType
import io.github.ra1nify.realos.mydevices.SmartDeviceDomain
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Intercepts CompiledPluginLoader/PluginManager lookups for VIRTUAL_APP_PACKAGE and supplies
 * dynamic proxies implementing Device Space capability, status, and icon interfaces.
 */
internal object MyDevicesPluginHook {

    private const val TAG = "RealOS-MyDevicesPlugin"

    private const val SHORTCUT_LAMP_POWER = "power_512_1"
    private const val SHORTCUT_CLIMATE_POWER = "power_1536_1"
    private const val ACTION_CONTROLS_PICKER = MyDevicesContract.ACTION_CONTROLS_PICKER
    private const val CONTROLS_DISCOVER_STATS_PREFIX = MyDevicesContract.CONTROLS_DISCOVER_STATS_PREFIX
    private const val HA_DISCOVER_PRIORITY = MyDevicesContract.HA_DISCOVER_PRIORITY

    private val installed = AtomicBoolean(false)
    private val installedKeys = ConcurrentHashMap.newKeySet<String>()
    private val providerMetaCache = ConcurrentHashMap<String, Pair<String, Drawable?>>()
    private val normalizedIconCache = ConcurrentHashMap<String, Drawable>()

    @Volatile
    private var active = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var handles: MyDevicesHandles? = null

    @Volatile
    private var proxiesByApiName: Map<String, Any> = emptyMap()

    fun install(
        module: XposedModule,
        context: Context,
        resolvedHandles: MyDevicesHandles,
    ) {
        if (!installed.compareAndSet(false, true)) return
        appContext = context.applicationContext ?: context
        handles = resolvedHandles
        active = true

        val built = buildProxies(context.classLoader, resolvedHandles)
        if (built.size != MyDevicesHandles.REQUIRED_PLUGIN_INTERFACE_COUNT) {
            Log.w(TAG, "HookPoint[mydevices_plugin_proxies] state=MISSING count=${built.size}")
            installed.set(false)
            active = false
            return
        }
        proxiesByApiName = built

        safeHook(module, resolvedHandles.pluginGet3, MyDevicesSymbols.KEY_PLUGIN_GET3) { chain ->
            onPluginLookup(chain)
        }
        resolvedHandles.pluginGet4?.let { m4 ->
            safeHook(module, m4, MyDevicesSymbols.KEY_PLUGIN_GET4) { chain ->
                onPluginLookup(chain)
            }
        }
        resolvedHandles.pluginGetAll?.let { mAll ->
            safeHook(module, mAll, MyDevicesSymbols.KEY_PLUGIN_GET_ALL) { chain ->
                onPluginGetAll(chain)
            }
        }
        resolvedHandles.discoverAdapterOnBind?.let { mBind ->
            safeHook(module, mBind, MyDevicesSymbols.KEY_DISCOVER_ADAPTER_BIND) { chain ->
                onDiscoverAdapterBind(chain)
            }
        }
    }

    fun setRuntimeActive(enabled: Boolean) {
        active = enabled
    }

    fun reset() {
        active = false
        installed.set(false)
        installedKeys.clear()
        providerMetaCache.clear()
        normalizedIconCache.clear()
        proxiesByApiName = emptyMap()
        handles = null
        appContext = null
    }

    private fun onPluginLookup(chain: XposedInterface.Chain): Any? {
        if (!active) return chain.proceed()
        val pkg = chain.args.getOrNull(1) as? String
        if (pkg != MyDevicesContract.VIRTUAL_APP_PACKAGE) return chain.proceed()

        val h = handles ?: return chain.proceed()
        val kClassArg = chain.args.getOrNull(0) ?: return chain.proceed()
        val apiName = runCatching {
            h.kClassQualifiedName?.invoke(kClassArg) as? String
        }.getOrNull() ?: return chain.proceed()

        return proxiesByApiName[apiName] ?: chain.proceed()
    }

    private fun buildProxies(
        classLoader: ClassLoader,
        h: MyDevicesHandles,
    ): Map<String, Any> = buildMap {
        createProxy(classLoader, h, MyDevicesSymbolResolver.API_CARD_CAPABILITY) { method, args ->
            handleCardCapability(h, method, args)
        }?.let { put(MyDevicesSymbolResolver.API_CARD_CAPABILITY, it) }

        createProxy(classLoader, h, MyDevicesSymbolResolver.API_PANEL_STATUS) { method, args ->
            handlePanelStatus(h, method, args)
        }?.let { put(MyDevicesSymbolResolver.API_PANEL_STATUS, it) }

        createProxy(classLoader, h, MyDevicesSymbolResolver.API_CONTROL_CENTER_CAP) { method, args ->
            handleControlCenterCapability(h, method, args)
        }?.let { put(MyDevicesSymbolResolver.API_CONTROL_CENTER_CAP, it) }

        createProxy(classLoader, h, MyDevicesSymbolResolver.API_OVERVIEW_STATUS) { method, args ->
            handleOverviewStatus(h, method, args)
        }?.let { put(MyDevicesSymbolResolver.API_OVERVIEW_STATUS, it) }

        createProxy(classLoader, h, MyDevicesSymbolResolver.API_BINDING_ICON) { method, args ->
            handleBindingIcon(h, method, args)
        }?.let { put(MyDevicesSymbolResolver.API_BINDING_ICON, it) }

        createProxy(classLoader, h, MyDevicesSymbolResolver.API_DISCOVER_FLOW_PLUGIN) { method, args ->
            handleDiscoverFlowPlugin(h, method, args)
        }?.let { put(MyDevicesSymbolResolver.API_DISCOVER_FLOW_PLUGIN, it) }
    }

    private fun createProxy(
        classLoader: ClassLoader,
        h: MyDevicesHandles,
        apiName: String,
        dispatch: (Method, Array<out Any?>?) -> Any?,
    ): Any? {
        val iface = h.pluginInterfaces[apiName] ?: return null
        return runCatching {
            Proxy.newProxyInstance(
                classLoader,
                arrayOf(iface),
                InvocationHandler { proxy, method, args ->
                    when (method.name) {
                        "equals" -> proxy === args?.getOrNull(0)
                        "hashCode" -> System.identityHashCode(proxy)
                        "toString" -> "RealOS-$apiName-Proxy"
                        else -> runCatching { dispatch(method, args) }
                            .onFailure { Log.w(TAG, "$apiName.${method.name} error: ${it.message}") }
                            .getOrElse { defaultReturnValue(method.returnType) }
                    }
                },
            )
        }.onFailure {
            Log.w(TAG, "failed to create proxy for $apiName: ${it.message}")
        }.getOrNull()
    }

    private fun handleCardCapability(
        h: MyDevicesHandles,
        method: Method,
        args: Array<out Any?>?,
    ): Any? {
        return when (method.name) {
            "handleCardFeatureClick" -> {
                val iDevice = args?.getOrNull(0)
                val shortcutId = args?.getOrNull(1) as? String
                val rawValue = args?.getOrNull(2)
                val entityId = MyDevicesModelMapper.extractEntityId(h, iDevice)
                if (entityId != null &&
                    (shortcutId == SHORTCUT_LAMP_POWER || shortcutId == SHORTCUT_CLIMATE_POWER || shortcutId == "power")
                ) {
                    val current = MyDevicesBridgeClient.getDeviceById(entityId)
                    val targetOn = when (rawValue) {
                        is Boolean -> rawValue
                        is Number -> rawValue.toInt() != 0
                        else -> !(current?.isActive ?: false)
                    }
                    val action = if (targetOn) SmartActionType.TURN_ON else SmartActionType.TURN_OFF
                    MyDevicesBridgeClient.executeActionAsync(entityId, action)
                }
                null
            }

            "jumpDeviceDetailPenal" -> {
                val iDevice = args?.getOrNull(0)
                val entityId = MyDevicesModelMapper.extractEntityId(h, iDevice)
                val ctx = appContext
                if (entityId != null && ctx != null) {
                    val device = MyDevicesBridgeClient.getDeviceById(entityId)
                    val intent = MyDevicesModelMapper.buildHostDetailPanelIntent(h, entityId, device)
                    runCatching { ctx.startActivity(intent) }
                        .onFailure { Log.w(TAG, "failed to launch PluginPanelHostActivity: ${it.message}") }
                }
                null
            }

            "resolveDividerLineVisible" -> true
            else -> defaultReturnValue(method.returnType)
        }
    }

    private fun handlePanelStatus(
        h: MyDevicesHandles,
        method: Method,
        args: Array<out Any?>?,
    ): Any? {
        if (method.name != "getStatus") return defaultReturnValue(method.returnType)
        val iDevice = args?.getOrNull(0)
        val entityId = MyDevicesModelMapper.extractEntityId(h, iDevice)
        val device = entityId?.let { MyDevicesBridgeClient.getDeviceById(it) }
        return MyDevicesModelMapper.createDeviceStatus(appContext, h, device)
    }

    private fun handleControlCenterCapability(
        h: MyDevicesHandles,
        method: Method,
        args: Array<out Any?>?,
    ): Any? {
        return when (method.name) {
            "getClassicDefaultIconResId" -> {
                val secondaryType = args?.getOrNull(0) as? Int
                val domain = MyDevicesModelMapper.domainForSecondaryType(secondaryType)
                MyDevicesModelMapper.drawableForDomain(h, domain, active = true)
            }

            "getSeparateIconResIds" -> {
                val iDevice = args?.getOrNull(0)
                val entityId = MyDevicesModelMapper.extractEntityId(h, iDevice)
                val device = entityId?.let { MyDevicesBridgeClient.getDeviceById(it) }
                    ?: MyDevicesModelMapper.domainForSecondaryType(
                        MyDevicesModelMapper.extractSecondaryType(h, iDevice),
                    )?.let { domain ->
                        val fallbackId = entityId ?: domain.wireName
                        io.github.ra1nify.realos.mydevices.SmartDevice(
                            entityId = fallbackId,
                            name = fallbackId,
                            domain = domain,
                            state = "off",
                            isOnline = true,
                            isActive = false,
                            isControllable = domain.isControllableByDefault,
                        )
                    }
                MyDevicesModelMapper.createSeparateIconResIds(h, device)
            }

            else -> defaultReturnValue(method.returnType)
        }
    }

    private fun handleOverviewStatus(
        h: MyDevicesHandles,
        method: Method,
        args: Array<out Any?>?,
    ): Any? {
        if (method.name != "getDeviceStatus") return defaultReturnValue(method.returnType)
        val iDevice = args?.getOrNull(0)
        val entityId = MyDevicesModelMapper.extractEntityId(h, iDevice)
        val device = entityId?.let { MyDevicesBridgeClient.getDeviceById(it) }
        return MyDevicesModelMapper.createOverviewCardStatus(appContext, h, device)
    }

    private fun handleBindingIcon(
        h: MyDevicesHandles,
        method: Method,
        args: Array<out Any?>?,
    ): Any? {
        return when (method.name) {
            "getBindingPageIcon", "getDefaultDeviceIcon" -> {
                val secondaryType = args?.getOrNull(0) as? Int
                val domain = MyDevicesModelMapper.domainForSecondaryType(secondaryType)
                    ?: SmartDeviceDomain.SWITCH
                MyDevicesModelMapper.drawableForDomain(h, domain, active = true)
            }

            else -> defaultReturnValue(method.returnType)
        }
    }

    private fun onPluginGetAll(chain: XposedInterface.Chain): Any? {
        val base = chain.proceed()
        if (!active) return base
        val h = handles ?: return base
        val ctx = appContext ?: return base
        val kClassArg = chain.args.getOrNull(0) ?: return base
        val apiName = runCatching {
            h.kClassQualifiedName?.invoke(kClassArg) as? String
        }.getOrNull() ?: return base
        if (apiName != MyDevicesSymbolResolver.API_DISCOVER_FLOW_PLUGIN) return base

        val providers = ControlsProviderClient.queryInstalledProviders(ctx)
        if (providers.isEmpty()) return base

        val list = (base as? List<*>) ?: emptyList<Any?>()
        val result = ArrayList<Any?>(list.size + providers.size).apply { addAll(list) }
        providers.forEachIndexed { index, provider ->
            val statsType = "$CONTROLS_DISCOVER_STATS_PREFIX${provider.packageName}"
            val item = buildDiscoverFlowItem(h, HA_DISCOVER_PRIORITY + index, statsType) ?: return@forEachIndexed
            val proxy = createDiscoverFlowPluginProxy(ctx.classLoader, h, provider, HA_DISCOVER_PRIORITY + index, item)
                ?: return@forEachIndexed
            result.add(proxy)
        }
        return result
    }

    private fun onDiscoverAdapterBind(chain: XposedInterface.Chain): Any? {
        val res = chain.proceed()
        if (!active) return res
        val h = handles ?: return res
        val holder = chain.args.getOrNull(0) ?: return res
        val position = chain.args.getOrNull(1) as? Int ?: return res

        runCatching {
            val item = h.discoverAdapterGetItem?.invoke(chain.thisObject, position) ?: return res
            val stats = h.discoverUiItemStatsField?.get(item) as? String ?: return res
            if (!stats.startsWith(CONTROLS_DISCOVER_STATS_PREFIX)) return res

            val pkg = stats.removePrefix(CONTROLS_DISCOVER_STATS_PREFIX)
            val itemView = holder.javaClass.getField("itemView").get(holder) as? ViewGroup ?: return res
            val ctx = appContext ?: itemView.context
            val (appLabel, appIcon) = resolveProviderMeta(ctx, pkg)

            if (appIcon != null) {
                val imageViews = ArrayList<ImageView>(2)
                collectImageViews(itemView, imageViews)
                imageViews.firstOrNull()?.let { iv ->
                    val targetPx = resolveIconSizePx(ctx, iv)
                    iv.scaleType = ImageView.ScaleType.FIT_CENTER
                    val cacheKey = "$pkg:$targetPx"
                    val cachedIcon = normalizedIconCache.getOrPut(cacheKey) {
                        normalizeIconDrawable(ctx, appIcon, targetPx)
                    }
                    iv.setImageDrawable(cachedIcon)
                }
            }

            val textViews = ArrayList<TextView>(2)
            collectTextViews(itemView, textViews)
            if (textViews.isEmpty()) return res

            val sorted = textViews.sortedByDescending { it.textSize }
            sorted[0].text = appLabel
            if (sorted.size > 1) {
                sorted[1].text = pkg
                sorted[1].visibility = View.VISIBLE
            }
        }.onFailure {
            Log.w(TAG, "onDiscoverAdapterBind failed: ${it.message}")
        }
        return res
    }

    private fun resolveProviderMeta(context: Context, packageName: String): Pair<String, Drawable?> {
        providerMetaCache[packageName]?.let { return it }
        val pm = context.packageManager
        val label = runCatching {
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().ifBlank { packageName }
        }.getOrDefault(packageName)
        val icon = runCatching { pm.getApplicationIcon(packageName) }.getOrNull()
        val meta = label to icon
        providerMetaCache[packageName] = meta
        return meta
    }

    private fun resolveIconSizePx(context: Context, imageView: ImageView): Int {
        val placeholderW = imageView.drawable?.intrinsicWidth ?: 0
        if (placeholderW in 16..256) return placeholderW
        val lpW = imageView.layoutParams?.width ?: 0
        if (lpW in 16..256) return lpW
        val density = context.resources.displayMetrics.density
        return (36f * density).toInt().coerceAtLeast(32)
    }

    private fun normalizeIconDrawable(context: Context, source: Drawable, sizePx: Int): Drawable {
        if (source is BitmapDrawable &&
            source.bitmap != null &&
            source.intrinsicWidth == sizePx &&
            source.intrinsicHeight == sizePx
        ) {
            return source
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        source.setBounds(0, 0, sizePx, sizePx)
        source.draw(canvas)
        return BitmapDrawable(context.resources, bitmap)
    }

    private fun collectImageViews(group: ViewGroup, out: MutableList<ImageView>) {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            when (child) {
                is ImageView -> out.add(child)
                is ViewGroup -> collectImageViews(child, out)
            }
        }
    }

    private fun collectTextViews(group: ViewGroup, out: MutableList<TextView>) {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            when (child) {
                is TextView -> out.add(child)
                is ViewGroup -> collectTextViews(child, out)
            }
        }
    }

    private fun buildDiscoverFlowItem(
        h: MyDevicesHandles,
        priority: Int,
        statsType: String,
    ): Any? {
        val ctor = h.discoverFlowItemCtor ?: return null
        val iconRes = h.drawables["smart_home_icon"]
            ?: h.drawables["device_smarthome_icon"]
            ?: h.drawables["ic_app_smarthome"]
            ?: h.drawables["icon_default_device"]
            ?: 0
        if (iconRes == 0) return null
        return runCatching {
            ctor.newInstance(
                priority,
                statsType,
                iconRes,
                h.hostAppNameStringId,
                0,
            )
        }.onFailure {
            Log.w(TAG, "failed to create DiscoverPanelFlowItem: ${it.message}")
        }.getOrNull()
    }

    private fun createDiscoverFlowPluginProxy(
        classLoader: ClassLoader,
        h: MyDevicesHandles,
        provider: ControlsProviderApp,
        priority: Int,
        item: Any,
    ): Any? = createProxy(classLoader, h, MyDevicesSymbolResolver.API_DISCOVER_FLOW_PLUGIN) { method, args ->
        when (method.name) {
            "getPriority" -> priority
            "isVisible" -> true
            "getDiscoverPanelFlowItem" -> item
            "onDiscoverPanelClick" -> {
                val host = args?.getOrNull(0)
                if (host != null) {
                    val intent = Intent(ACTION_CONTROLS_PICKER).apply {
                        setPackage(MyDevicesContract.VIRTUAL_APP_PACKAGE)
                        putExtra(MyDevicesContract.EXTRA_PROVIDER_PACKAGE, provider.packageName)
                        putExtra(MyDevicesContract.EXTRA_PROVIDER_LABEL, provider.appLabel)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    runCatching { h.discoverHostStartActivity?.invoke(host, intent) }
                        .onFailure { Log.w(TAG, "failed to launch ControlsPickerActivity: ${it.message}") }
                    runCatching { h.discoverHostDismissPanel?.invoke(host) }
                }
                h.discoverClickHandled
            }
            else -> defaultReturnValue(method.returnType)
        }
    }

    private fun handleDiscoverFlowPlugin(
        h: MyDevicesHandles,
        method: Method,
        args: Array<out Any?>?,
    ): Any? = defaultReturnValue(method.returnType)

    private fun defaultReturnValue(returnType: Class<*>): Any? = when (returnType) {
        Boolean::class.javaPrimitiveType, Boolean::class.javaObjectType -> false
        Int::class.javaPrimitiveType, Int::class.javaObjectType -> 0
        Long::class.javaPrimitiveType, Long::class.javaObjectType -> 0L
        Float::class.javaPrimitiveType, Float::class.javaObjectType -> 0f
        Double::class.javaPrimitiveType, Double::class.javaObjectType -> 0.0
        Short::class.javaPrimitiveType, Short::class.javaObjectType -> 0.toShort()
        Byte::class.javaPrimitiveType, Byte::class.javaObjectType -> 0.toByte()
        else -> null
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
}
