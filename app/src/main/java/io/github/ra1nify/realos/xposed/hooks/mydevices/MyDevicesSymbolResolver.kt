package io.github.ra1nify.realos.xposed.hooks.mydevices

import android.content.Context
import android.os.Bundle
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.mydevices.MyDevicesContract
import io.github.ra1nify.realos.util.RealOSLog as Log
import io.github.ra1nify.realos.xposed.symbol.AntiTearingCache
import io.github.ra1nify.realos.xposed.symbol.DexKitRunner
import io.github.ra1nify.realos.xposed.symbol.FieldDescriptor
import io.github.ra1nify.realos.xposed.symbol.HookPointState
import io.github.ra1nify.realos.xposed.symbol.MethodDescriptor
import org.luckypray.dexkit.DexKitBridge
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.Method

/**
 * Resolves and validates com.heytap.mydevices symbols, constructors, plugin interfaces, and drawable IDs.
 */
internal object MyDevicesSymbolResolver {

    private const val TAG = "RealOS-MyDevicesSymbols"
    private const val CACHE_PREFS_PREFIX = "realos_mydevices_symbols_"

    private const val PLUGIN_MANAGER_ANCHOR = "MyDevices-PluginManager"
    private const val KCLASS_TO_STRING_ANCHOR = " (Kotlin reflection is not available)"

    private const val CLS_APP_CONFIG_MANAGER = "com.heytap.mydevices.core.config.DeviceAppConfigManager"
    private const val CLS_WHITELIST_CONFIG = "com.heytap.mydevices.core.persist.ProductWhiteListConfig"
    private const val CLS_DEVICES_DAO = "com.heytap.mydevices.core.persist.DevicesDao"
    private const val CLS_DEVICES_MANAGER = "com.heytap.mydevices.core.device.DevicesManager"
    private const val CLS_CONTROL_CENTER_MANAGER = "com.heytap.mydevices.core.controlcenter.ControlCenterManager"

    private const val CLS_DEVICE_APP = "com.oplus.mydevices.domain.entities.config.DeviceApp"
    private const val CLS_DEL_DEVICE_METHOD = "com.oplus.mydevices.domain.entities.config.DelDeviceMethod"
    private const val CLS_DEVICE_INFO = "com.oplus.mydevices.domain.entities.device.DeviceInfo"
    private const val CLS_DEVICE_TYPE = "com.oplus.mydevices.domain.entities.device.DeviceType"
    private const val CLS_CONNECT_STATE = "com.oplus.mydevices.domain.entities.device.ConnectState"
    private const val CLS_SOURCE_TYPE = "com.oplus.mydevices.domain.entities.device.SourceType"
    private const val CLS_SHORTCUT = "com.oplus.mydevices.domain.entities.cards.Shortcut"
    private const val CLS_DEVICE_STATUS = "com.oplus.mydevices.domain.entities.plugin.DeviceStatus"
    private const val CLS_OVERVIEW_STATUS = "com.oplus.mydevices.domain.entities.plugin.OverviewCardStatus"
    private const val CLS_SEPARATE_ICONS = "com.oplus.mydevices.domain.ports.plugin.ControlCenterSeparateIconResIds"
    private const val CLS_IDEVICE = "com.oplus.mydevices.domain.ports.device.IDevice"
    private const val CLS_DATA_OBSERVER = "com.oplus.mydevices.domain.ports.cards.IDeviceDataChangeObserver"
    private const val CLS_WHITELIST_LISTENER =
        "com.oplus.mydevices.domain.ports.config.IProductWhiteListConfig\$IProductWhiteListListener"
    private const val CLS_MORE_DEVICE_TYPES_PANEL =
        "com.oplus.mydevices.deviceui.devicetypes.MoreDeviceTypesPanelFragment"
    private const val CLS_RV_ADAPTER = "androidx.recyclerview.widget.RecyclerView\$Adapter"
    private const val CLS_DISCOVER_FLOW_ITEM =
        "com.oplus.mydevices.domain.entities.plugin.DiscoverPanelFlowItem"
    private const val CLS_DISCOVER_CLICK_HANDLED =
        "com.oplus.mydevices.domain.entities.plugin.DiscoverClickResult\$Handled"
    private const val CLS_DISCOVER_PANEL_HOST =
        "com.oplus.mydevices.domain.ports.plugin.host.IDiscoverPanelHost"

    const val API_CARD_CAPABILITY = "com.oplus.mydevices.domain.ports.plugin.ICardCapabilityProvider"
    const val API_PANEL_STATUS = "com.oplus.mydevices.domain.ports.plugin.IPanelDeviceStatusProducer"
    const val API_CONTROL_CENTER_CAP = "com.oplus.mydevices.domain.ports.plugin.IControlCenterCapabilityProvider"
    const val API_OVERVIEW_STATUS = "com.oplus.mydevices.domain.ports.controlcenter.IOverViewCardStatusProducer"
    const val API_BINDING_ICON = "com.oplus.mydevices.domain.ports.plugin.IBindingPageIconProvider"
    const val API_DISCOVER_FLOW_PLUGIN = "com.oplus.mydevices.domain.ports.plugin.IDiscoverPanelFlowPlugin"

    private val DRAWABLE_NAMES = listOf(
        "icon_lamp",
        "icon_lamp_on",
        "icon_air_conditioner",
        "icon_air_conditioner_blue",
        "icon_smart_electric_fan",
        "icon_default_device",
        "icon_default_device_disabled",
        "icon_separate_default",
        "smart_home_icon",
        "device_smarthome_icon",
        "ic_app_smarthome",
    )

    fun resolve(
        module: XposedModule,
        context: Context,
        classLoader: ClassLoader,
        sourceDir: String?,
        isCoreProcess: Boolean,
    ): MyDevicesHandles? {
        val apkPath = sourceDir?.takeIf { it.isNotBlank() } ?: context.applicationInfo.sourceDir
        val fingerprint = apkPath?.let { path ->
            runCatching {
                val f = File(path)
                AntiTearingCache.fingerprintOf(path, f.lastModified(), f.length())
            }.getOrDefault("")
        }.orEmpty()

        val cachePrefs = CACHE_PREFS_PREFIX + if (isCoreProcess) "core" else "cards"
        val cache = AntiTearingCache(context, cachePrefs, MyDevicesSymbols.RULE_VERSION, tag = TAG)

        if (fingerprint.isNotBlank()) {
            val payload = cache.read(fingerprint)
            val cached = payload?.let {
                runCatching { MyDevicesSymbols.fromCachePayload(it, isCoreProcess) }.getOrNull()
            }
            if (cached != null) {
                val handles = restoreAndBuildHandles(module, context, classLoader, cached)
                if (handles != null) {
                    Log.i(TAG, "HookPoint[mydevices_symbols] state=FOUND source=cache core=$isCoreProcess")
                    return handles
                }
                Log.w(TAG, "symbol cache verification failed; rescanning")
            }
        }

        val scanned = scanAll(module, classLoader, apkPath, fingerprint, isCoreProcess)
        logStates(module, scanned.statusMap, scanned.scanErrors)

        if (!scanned.canRegistryHook || !scanned.canPluginHook) {
            return null
        }

        val handles = restoreAndBuildHandles(module, context, classLoader, scanned)
        if (handles == null) {
            Log.w(TAG, "HookPoint[mydevices_handles] state=MISSING (model or drawable resolution failed)")
            return null
        }

        if (fingerprint.isNotBlank()) {
            cache.write(scanned.toCachePayload(fingerprint))
        }
        return handles
    }

    private fun scanAll(
        module: XposedModule,
        classLoader: ClassLoader,
        apkPath: String?,
        fingerprint: String,
        isCoreProcess: Boolean,
    ): MyDevicesSymbols {
        val states = linkedMapOf<String, HookPointState>()
        val errors = mutableListOf<String>()

        fun load(name: String): Class<*>? = runCatching { classLoader.loadClass(name) }.getOrNull()

        fun record(key: String, method: Method?, optional: Boolean = false): MethodDescriptor? {
            return if (method != null) {
                states[key] = HookPointState.FOUND
                MethodDescriptor.of(method)
            } else {
                states[key] = if (optional) HookPointState.DISABLED else HookPointState.MISSING
                if (!optional) errors += "$key: missing"
                null
            }
        }

        val iDeviceCls = load(CLS_IDEVICE)
        val deviceInfoCls = load(CLS_DEVICE_INFO)
        val deviceAppCls = load(CLS_DEVICE_APP)
        val whitelistListenerCls = load(CLS_WHITELIST_LISTENER)
        val observerCls = load(CLS_DATA_OBSERVER)

        val appConfigCls = load(CLS_APP_CONFIG_MANAGER)
        val isSupport = record(
            MyDevicesSymbols.KEY_APP_SUPPORT,
            appConfigCls?.findMethodExact("isSupport", java.lang.Boolean.TYPE, String::class.java),
        )
        val isSupportDetail = record(
            MyDevicesSymbols.KEY_APP_DETAIL_PANEL,
            appConfigCls?.findMethodExact("isSupportDetailPanel", java.lang.Boolean.TYPE, String::class.java),
        )
        val getDeviceApp = record(
            MyDevicesSymbols.KEY_APP_GET,
            if (deviceAppCls != null) {
                appConfigCls?.findMethodExact("getDeviceApp", deviceAppCls, String::class.java)
            } else {
                null
            },
        )

        val whitelistCls = load(CLS_WHITELIST_CONFIG)
        val isValidProduct = record(
            MyDevicesSymbols.KEY_WHITELIST_VALID,
            if (iDeviceCls != null) {
                whitelistCls?.findMethodExact("isValidProduct", java.lang.Boolean.TYPE, iDeviceCls)
            } else {
                null
            },
        )
        val whitelistAddListener = record(
            MyDevicesSymbols.KEY_WHITELIST_LISTENER,
            if (whitelistListenerCls != null) {
                whitelistCls?.findMethodExact("addWhiteListChangedListener", null, whitelistListenerCls)
            } else {
                null
            },
            optional = !isCoreProcess,
        )

        val daoCls = load(CLS_DEVICES_DAO)
        val daoQueryDevices = record(
            MyDevicesSymbols.KEY_DAO_QUERY_DEVICES,
            daoCls?.declaredMethods?.firstOrNull {
                it.name == "queryDevices" && it.parameterCount == 0 && List::class.java.isAssignableFrom(it.returnType)
            },
        )
        val daoQueryById = record(
            MyDevicesSymbols.KEY_DAO_QUERY_BY_ID,
            daoCls?.declaredMethods?.firstOrNull {
                it.name == "query" && it.parameterCount == 1 && it.parameterTypes[0] == String::class.java
            },
        )
        val daoInsertOne = record(
            MyDevicesSymbols.KEY_DAO_INSERT_ONE,
            daoCls?.declaredMethods?.firstOrNull { m ->
                m.name == "insert" && m.parameterCount == 1 &&
                    m.parameterTypes[0] != List::class.java &&
                    ((iDeviceCls != null && m.parameterTypes[0].isAssignableFrom(deviceInfoCls ?: Any::class.java)) ||
                        m.parameterTypes[0] == deviceInfoCls || m.parameterTypes[0] == iDeviceCls)
            },
            optional = true,
        )
        val daoInsertList = record(
            MyDevicesSymbols.KEY_DAO_INSERT_LIST,
            daoCls?.declaredMethods?.firstOrNull {
                it.name == "insert" && it.parameterCount == 1 && List::class.java.isAssignableFrom(it.returnType).not() &&
                    List::class.java.isAssignableFrom(it.parameterTypes[0])
            } ?: daoCls?.declaredMethods?.firstOrNull {
                it.name == "insert" && it.parameterCount == 1 && List::class.java.isAssignableFrom(it.parameterTypes[0])
            },
            optional = true,
        )
        val daoUpdateOne = record(
            MyDevicesSymbols.KEY_DAO_UPDATE_ONE,
            daoCls?.declaredMethods?.firstOrNull { m ->
                m.name == "update" && m.parameterCount == 1 && !List::class.java.isAssignableFrom(m.parameterTypes[0])
            },
            optional = true,
        )
        val daoUpdateList = record(
            MyDevicesSymbols.KEY_DAO_UPDATE_LIST,
            daoCls?.declaredMethods?.firstOrNull {
                it.name == "update" && it.parameterCount == 1 && List::class.java.isAssignableFrom(it.parameterTypes[0])
            },
            optional = true,
        )
        val daoRemove = record(
            MyDevicesSymbols.KEY_DAO_REMOVE,
            daoCls?.declaredMethods?.firstOrNull {
                it.name == "remove" && it.parameterCount == 1 && it.parameterTypes[0] == String::class.java
            },
        )
        val daoRegisterObserver = record(
            MyDevicesSymbols.KEY_DAO_REGISTER_OBSERVER,
            if (observerCls != null) {
                daoCls?.declaredMethods?.firstOrNull {
                    it.name == "registerDeviceDataChangeObserver" &&
                        it.parameterCount == 1 &&
                        it.parameterTypes[0] == observerCls
                }
            } else {
                null
            },
            optional = isCoreProcess,
        )

        val dmCls = load(CLS_DEVICES_MANAGER)
        val devicesManagerGetDevices = record(
            MyDevicesSymbols.KEY_DEVICES_MANAGER_GET,
            dmCls?.declaredMethods?.firstOrNull {
                it.name == "getDevices" && it.parameterCount == 0 && List::class.java.isAssignableFrom(it.returnType)
            },
            optional = !isCoreProcess,
        )

        val ccCls = load(CLS_CONTROL_CENTER_MANAGER)
        val ccWriteNum = record(
            MyDevicesSymbols.KEY_CONTROL_CENTER_WRITE_NUM,
            ccCls?.findMethodExact("writeDevicesNumToSettings", Bundle::class.java),
            optional = !isCoreProcess,
        )

        var pluginGet3: MethodDescriptor? = null
        var pluginGet4: MethodDescriptor? = null
        var pluginGetAll: MethodDescriptor? = null
        var kClassQualifiedName: MethodDescriptor? = null

        if (apkPath.isNullOrBlank()) {
            states[MyDevicesSymbols.KEY_PLUGIN_GET3] = HookPointState.ERROR
            errors += "dexkit: host APK path empty"
        } else {
            val scanResult = DexKitRunner.withBridge(module, apkPath) { bridge ->
                scanPluginManager(bridge, classLoader, states, errors)
            }
            if (scanResult == null) {
                states[MyDevicesSymbols.KEY_PLUGIN_GET3] = HookPointState.ERROR
                errors += "dexkit: bridge initialization failed"
            } else {
                pluginGet3 = scanResult.get3
                pluginGet4 = scanResult.get4
                pluginGetAll = scanResult.getAll
                kClassQualifiedName = scanResult.kClassQualifiedName
            }
        }

        val (discoverBind, discoverGetItem, discoverStatsField) =
            scanDiscoverAdapter(classLoader, isCoreProcess, states, errors)

        return MyDevicesSymbols(
            ruleVersion = MyDevicesSymbols.RULE_VERSION,
            hostFingerprint = fingerprint,
            isCoreProcess = isCoreProcess,
            isSupport = isSupport,
            isSupportDetailPanel = isSupportDetail,
            getDeviceApp = getDeviceApp,
            isValidProduct = isValidProduct,
            whitelistAddListener = whitelistAddListener,
            daoQueryDevices = daoQueryDevices,
            daoQueryById = daoQueryById,
            daoInsertOne = daoInsertOne,
            daoInsertList = daoInsertList,
            daoUpdateOne = daoUpdateOne,
            daoUpdateList = daoUpdateList,
            daoRemove = daoRemove,
            daoRegisterObserver = daoRegisterObserver,
            devicesManagerGetDevices = devicesManagerGetDevices,
            controlCenterWriteNum = ccWriteNum,
            pluginGet3 = pluginGet3,
            pluginGet4 = pluginGet4,
            pluginGetAll = pluginGetAll,
            kClassQualifiedName = kClassQualifiedName,
            discoverAdapterOnBind = discoverBind,
            discoverAdapterGetItem = discoverGetItem,
            discoverUiItemStatsField = discoverStatsField,
            statusMap = states,
            scanErrors = errors,
        )
    }

    private data class PluginScanResult(
        val get3: MethodDescriptor?,
        val get4: MethodDescriptor?,
        val getAll: MethodDescriptor?,
        val kClassQualifiedName: MethodDescriptor?,
    )

    private fun scanPluginManager(
        bridge: DexKitBridge,
        classLoader: ClassLoader,
        states: MutableMap<String, HookPointState>,
        errors: MutableList<String>,
    ): PluginScanResult {
        val anchorClasses = bridge.findClass {
            matcher { usingStrings(PLUGIN_MANAGER_ANCHOR) }
        }
        val pmMethods = anchorClasses.mapNotNull { clsData ->
            runCatching { classLoader.loadClass(clsData.name) }.getOrNull()
        }.mapNotNull { clazz ->
            val m3Candidates = clazz.declaredMethods.filter { m ->
                m.parameterCount == 3 &&
                    m.parameterTypes[0].isInterface &&
                    m.parameterTypes[1] == String::class.java &&
                    m.parameterTypes[2] == String::class.java &&
                    m.returnType == Any::class.java
            }
            if (m3Candidates.size == 1) clazz to m3Candidates.first() else null
        }

        if (pmMethods.size != 1) {
            states[MyDevicesSymbols.KEY_PLUGIN_GET3] = HookPointState.ERROR
            states[MyDevicesSymbols.KEY_PLUGIN_GET4] = HookPointState.MISSING
            states[MyDevicesSymbols.KEY_PLUGIN_GET_ALL] = HookPointState.MISSING
            states[MyDevicesSymbols.KEY_KCLASS_QUALIFIED_NAME] = HookPointState.MISSING
            errors += "${MyDevicesSymbols.KEY_PLUGIN_GET3}: expected unique candidate, found=${pmMethods.size}"
            return PluginScanResult(null, null, null, null)
        }

        val (pmClass, get3Method) = pmMethods.first()
        val kClassInterface = get3Method.parameterTypes[0]
        val pluginGet3Desc = MethodDescriptor.of(get3Method)
        states[MyDevicesSymbols.KEY_PLUGIN_GET3] = HookPointState.FOUND

        val m4Candidates = pmClass.declaredMethods.filter { m ->
            m.parameterCount == 4 &&
                m.parameterTypes[0] == kClassInterface &&
                m.parameterTypes[1] == String::class.java &&
                m.parameterTypes[2] == String::class.java &&
                m.parameterTypes[3] == Integer::class.java &&
                m.returnType == Any::class.java
        }
        val pluginGet4Desc = if (m4Candidates.size == 1) {
            states[MyDevicesSymbols.KEY_PLUGIN_GET4] = HookPointState.FOUND
            MethodDescriptor.of(m4Candidates.first())
        } else {
            states[MyDevicesSymbols.KEY_PLUGIN_GET4] = HookPointState.DISABLED
            null
        }

        val mAllCandidates = pmClass.declaredMethods.filter { m ->
            m.parameterCount == 1 &&
                m.parameterTypes[0] == kClassInterface &&
                List::class.java.isAssignableFrom(m.returnType)
        }
        val pluginGetAllDesc = if (mAllCandidates.size == 1) {
            states[MyDevicesSymbols.KEY_PLUGIN_GET_ALL] = HookPointState.FOUND
            MethodDescriptor.of(mAllCandidates.first())
        } else {
            states[MyDevicesSymbols.KEY_PLUGIN_GET_ALL] = HookPointState.DISABLED
            null
        }

        val kClassQualDesc = resolveKClassQualifiedNameMethod(bridge, classLoader, kClassInterface)
        if (kClassQualDesc != null) {
            states[MyDevicesSymbols.KEY_KCLASS_QUALIFIED_NAME] = HookPointState.FOUND
        } else {
            states[MyDevicesSymbols.KEY_KCLASS_QUALIFIED_NAME] = HookPointState.ERROR
            errors += "${MyDevicesSymbols.KEY_KCLASS_QUALIFIED_NAME}: unable to identify qualifiedName on ${kClassInterface.name}"
        }

        return PluginScanResult(pluginGet3Desc, pluginGet4Desc, pluginGetAllDesc, kClassQualDesc)
    }

    private fun scanDiscoverAdapter(
        classLoader: ClassLoader,
        isCoreProcess: Boolean,
        states: MutableMap<String, HookPointState>,
        errors: MutableList<String>,
    ): Triple<MethodDescriptor?, MethodDescriptor?, FieldDescriptor?> {
        if (isCoreProcess) {
            states[MyDevicesSymbols.KEY_DISCOVER_ADAPTER_BIND] = HookPointState.DISABLED
            return Triple(null, null, null)
        }
        val panelCls = loadOrNull(classLoader, CLS_MORE_DEVICE_TYPES_PANEL)
        val rvAdapterCls = loadOrNull(classLoader, CLS_RV_ADAPTER)
        if (panelCls == null || rvAdapterCls == null) {
            states[MyDevicesSymbols.KEY_DISCOVER_ADAPTER_BIND] = HookPointState.MISSING
            errors += "${MyDevicesSymbols.KEY_DISCOVER_ADAPTER_BIND}: panel or RecyclerView.Adapter missing"
            return Triple(null, null, null)
        }

        val adapterTypes = panelCls.declaredFields
            .map { it.type }
            .filter { rvAdapterCls.isAssignableFrom(it) }
            .distinct()
        if (adapterTypes.size != 1) {
            states[MyDevicesSymbols.KEY_DISCOVER_ADAPTER_BIND] = HookPointState.ERROR
            errors += "${MyDevicesSymbols.KEY_DISCOVER_ADAPTER_BIND}: expected unique adapter field, found=${adapterTypes.size}"
            return Triple(null, null, null)
        }
        val adapterCls = adapterTypes.first()
        val rvHolderCls = loadOrNull(classLoader, "androidx.recyclerview.widget.RecyclerView\$ViewHolder")
        val onBind = adapterCls.declaredMethods.singleOrNull { m ->
            !m.isBridge &&
                m.returnType == Void.TYPE &&
                m.parameterCount == 2 &&
                m.parameterTypes[1] == Integer.TYPE &&
                (rvHolderCls == null || (rvHolderCls.isAssignableFrom(m.parameterTypes[0]) && m.parameterTypes[0] != rvHolderCls))
        }
        val getItem = adapterCls.superclass?.declaredMethods?.singleOrNull { m ->
            m.parameterCount == 1 &&
                m.parameterTypes[0] == Integer.TYPE &&
                m.returnType == Any::class.java
        }
        val holderCls = onBind?.parameterTypes?.getOrNull(0)
        val uiItemCls = holderCls?.declaredMethods
            ?.filter { m ->
                !m.isBridge &&
                    m.parameterCount == 1 &&
                    m.returnType == Void.TYPE &&
                    !m.parameterTypes[0].isPrimitive &&
                    m.parameterTypes[0] != android.view.View::class.java
            }
            ?.map { it.parameterTypes[0] }
            ?.distinct()
            ?.singleOrNull()
        val statsField = uiItemCls?.declaredFields?.singleOrNull { it.type == String::class.java }

        if (onBind == null || getItem == null || statsField == null) {
            states[MyDevicesSymbols.KEY_DISCOVER_ADAPTER_BIND] = HookPointState.ERROR
            errors += "${MyDevicesSymbols.KEY_DISCOVER_ADAPTER_BIND}: bind/getItem/statsField unresolved"
            return Triple(null, null, null)
        }

        states[MyDevicesSymbols.KEY_DISCOVER_ADAPTER_BIND] = HookPointState.FOUND
        return Triple(MethodDescriptor.of(onBind), MethodDescriptor.of(getItem), FieldDescriptor.of(statsField))
    }

    private fun resolveKClassQualifiedNameMethod(
        bridge: DexKitBridge,
        classLoader: ClassLoader,
        kClassInterface: Class<*>,
    ): MethodDescriptor? {
        val sampleApiClass = runCatching { classLoader.loadClass(API_CARD_CAPABILITY) }.getOrNull() ?: return null
        val refClasses = bridge.findClass {
            matcher { usingStrings(KCLASS_TO_STRING_ANCHOR) }
        }
        val instances = refClasses.mapNotNull { clsData ->
            runCatching {
                val clazz = classLoader.loadClass(clsData.name)
                if (!kClassInterface.isAssignableFrom(clazz)) return@mapNotNull null
                val ctor = clazz.declaredConstructors.firstOrNull {
                    it.parameterCount == 1 && it.parameterTypes[0] == Class::class.java
                } ?: return@mapNotNull null
                ctor.isAccessible = true
                ctor.newInstance(sampleApiClass)
            }.getOrNull()
        }
        if (instances.size != 1) return null
        val sampleKClass = instances.first()

        val stringGetters = kClassInterface.declaredMethods.filter { m ->
            m.parameterCount == 0 && m.returnType == String::class.java
        }
        val matched = stringGetters.filter { m ->
            runCatching {
                m.isAccessible = true
                m.invoke(sampleKClass) == API_CARD_CAPABILITY
            }.getOrDefault(false)
        }
        return if (matched.size == 1) MethodDescriptor.of(matched.first()) else null
    }

    private fun restoreAndBuildHandles(
        module: XposedModule,
        context: Context,
        classLoader: ClassLoader,
        symbols: MyDevicesSymbols,
    ): MyDevicesHandles? {
        fun MethodDescriptor?.restoreChecked(): Method? = this?.restore(classLoader)

        val isSupport = symbols.isSupport.restoreChecked() ?: return null
        val isSupportDetailPanel = symbols.isSupportDetailPanel.restoreChecked() ?: return null
        val getDeviceApp = symbols.getDeviceApp.restoreChecked() ?: return null
        val isValidProduct = symbols.isValidProduct.restoreChecked() ?: return null
        val whitelistAddListener = symbols.whitelistAddListener.restoreChecked()
        val daoQueryDevices = symbols.daoQueryDevices.restoreChecked() ?: return null
        val daoQueryById = symbols.daoQueryById.restoreChecked() ?: return null
        val daoInsertOne = symbols.daoInsertOne.restoreChecked()
        val daoInsertList = symbols.daoInsertList.restoreChecked()
        val daoUpdateOne = symbols.daoUpdateOne.restoreChecked()
        val daoUpdateList = symbols.daoUpdateList.restoreChecked()
        val daoRemove = symbols.daoRemove.restoreChecked() ?: return null
        val daoRegisterObserver = symbols.daoRegisterObserver.restoreChecked()
        val devicesManagerGetDevices = symbols.devicesManagerGetDevices.restoreChecked()
        if (symbols.isCoreProcess && devicesManagerGetDevices == null) return null
        val controlCenterWriteNum = symbols.controlCenterWriteNum.restoreChecked()
        val pluginGet3 = symbols.pluginGet3.restoreChecked() ?: return null
        val pluginGet4 = symbols.pluginGet4.restoreChecked()
        val pluginGetAll = symbols.pluginGetAll.restoreChecked()
        val kClassQualifiedName = symbols.kClassQualifiedName.restoreChecked() ?: return null
        val discoverAdapterOnBind = symbols.discoverAdapterOnBind.restoreChecked()
        val discoverAdapterGetItem = symbols.discoverAdapterGetItem.restoreChecked()
        val discoverUiItemStatsField = symbols.discoverUiItemStatsField?.restore(classLoader)

        val whitelistListenerCls = loadOrNull(classLoader, CLS_WHITELIST_LISTENER)
        val onWhiteListChanged = whitelistListenerCls?.findMethodExact("onWhiteListChanged", null)
        val observerCls = loadOrNull(classLoader, CLS_DATA_OBSERVER)
        val observerOnChanged = observerCls?.findMethodExact("onChanged", null)

        val deviceAppCls = loadOrNull(classLoader, CLS_DEVICE_APP) ?: return null
        val delDeviceMethodCls = loadOrNull(classLoader, CLS_DEL_DEVICE_METHOD) ?: return null
        val deviceInfoCls = loadOrNull(classLoader, CLS_DEVICE_INFO) ?: return null
        val deviceTypeCls = loadOrNull(classLoader, CLS_DEVICE_TYPE) ?: return null
        val connectStateCls = loadOrNull(classLoader, CLS_CONNECT_STATE) ?: return null
        val sourceTypeCls = loadOrNull(classLoader, CLS_SOURCE_TYPE) ?: return null
        val shortcutCls = loadOrNull(classLoader, CLS_SHORTCUT) ?: return null
        val deviceStatusCls = loadOrNull(classLoader, CLS_DEVICE_STATUS) ?: return null
        val overviewStatusCls = loadOrNull(classLoader, CLS_OVERVIEW_STATUS) ?: return null
        val separateIconsCls = loadOrNull(classLoader, CLS_SEPARATE_ICONS) ?: return null
        val iDeviceCls = loadOrNull(classLoader, CLS_IDEVICE) ?: return null

        val delDeviceMethodNone = enumConstant(delDeviceMethodCls, "NONE") ?: return null
        val deviceAppCtor = findConstructorWithParams(
            deviceAppCls,
            String::class.java,
            String::class.java,
            java.lang.Long.TYPE,
            Integer.TYPE,
            java.lang.Boolean.TYPE,
            java.lang.Boolean.TYPE,
            java.lang.Boolean::class.java,
            delDeviceMethodCls,
        ) ?: return null

        val deviceInfoCtor = findPrimaryDeviceInfoConstructor(deviceInfoCls) ?: return null
        val shortcutCtor = findConstructorWithParams(
            shortcutCls,
            String::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
            java.lang.Boolean.TYPE,
            Integer.TYPE,
            Integer.TYPE,
            String::class.java,
            Integer.TYPE,
            String::class.java,
            String::class.java,
        ) ?: return null

        val deviceStatusCtor = findConstructorWithParams(
            deviceStatusCls,
            String::class.java,
            String::class.java,
            Integer::class.java,
            Integer::class.java,
        ) ?: return null

        val overviewCardStatusCtor = findConstructorWithParams(
            overviewStatusCls,
            String::class.java,
            String::class.java,
            java.lang.Boolean.TYPE,
            List::class.java,
            String::class.java,
            Integer::class.java,
        ) ?: return null

        val separateIconResIdsCtor = findConstructorWithParams(
            separateIconsCls,
            Integer.TYPE,
            Integer.TYPE,
            Integer.TYPE,
            Integer.TYPE,
            Integer.TYPE,
            Integer.TYPE,
        ) ?: return null

        val deviceTypeMap = buildEnumMap(deviceTypeCls, listOf("LAMP", "AIR_CONDITIONER", "SMART_ELECTRIC_FAN", "OTHER"))
        val connectStateMap = buildEnumMap(connectStateCls, listOf("CONNECTED", "DISCONNECTED", "ON_LINE", "OFF_LINE"))
        val sourceTypeDeviceApp = enumConstant(sourceTypeCls, "DEVICE_APP") ?: return null

        val deviceIdGetter = iDeviceCls.findMethodExact("getMyDeviceId", String::class.java) ?: return null
        val devicePkgGetter = iDeviceCls.findMethodExact("getDeviceAppPackage", String::class.java) ?: return null
        val deviceSecondaryTypeGetter = iDeviceCls.findMethodExact("getSecondaryType", Integer::class.java) ?: return null

        val pluginInterfaces = buildMap<String, Class<*>> {
            listOf(
                API_CARD_CAPABILITY,
                API_PANEL_STATUS,
                API_CONTROL_CENTER_CAP,
                API_OVERVIEW_STATUS,
                API_BINDING_ICON,
                API_DISCOVER_FLOW_PLUGIN,
            ).forEach { apiName ->
                val cls = loadOrNull(classLoader, apiName) ?: return@forEach
                if (cls.isInterface) put(apiName, cls)
            }
        }
        if (pluginInterfaces.size != MyDevicesHandles.REQUIRED_PLUGIN_INTERFACE_COUNT) {
            module.log(
                Log.WARN,
                TAG,
                "HookPoint[${MyDevicesSymbols.KEY_MODEL_HANDLES}] state=MISSING pluginInterfaces=${pluginInterfaces.size}",
            )
            return null
        }

        val discoverFlowItemCls = loadOrNull(classLoader, CLS_DISCOVER_FLOW_ITEM)
        val discoverFlowItemCtor = discoverFlowItemCls?.declaredConstructors?.firstOrNull { c ->
            val p = c.parameterTypes
            p.size == 5 &&
                p[0] == Integer.TYPE &&
                p[1] == String::class.java &&
                p[2] == Integer.TYPE &&
                p[3] == Integer.TYPE &&
                p[4] == Integer.TYPE
        }?.apply { isAccessible = true }

        val discoverClickHandled = runCatching {
            loadOrNull(classLoader, CLS_DISCOVER_CLICK_HANDLED)?.getDeclaredField("INSTANCE")?.apply {
                isAccessible = true
            }?.get(null)
        }.getOrNull()

        val discoverHostCls = loadOrNull(classLoader, CLS_DISCOVER_PANEL_HOST)
        val discoverHostStartActivity = discoverHostCls?.findMethodExact(
            "startActivity",
            null,
            android.content.Intent::class.java,
        )
        val discoverHostDismissPanel = discoverHostCls?.findMethodExact("dismissPanel", null)

        val res = context.resources
        val hostAppNameStringId = res.getIdentifier("app_name", "string", MyDevicesContract.MY_DEVICES_PACKAGE)
        val drawables = buildMap<String, Int> {
            DRAWABLE_NAMES.forEach { name ->
                val id = res.getIdentifier(name, "drawable", MyDevicesContract.MY_DEVICES_PACKAGE)
                if (id != 0) put(name, id)
            }
        }
        if ((drawables["icon_default_device"] ?: 0) == 0) {
            Log.w(TAG, "HookPoint[${MyDevicesSymbols.KEY_DRAWABLE_IDS}] state=MISSING (icon_default_device=0)")
            return null
        }

        return MyDevicesHandles(
            symbols = symbols,
            isSupport = isSupport,
            isSupportDetailPanel = isSupportDetailPanel,
            getDeviceApp = getDeviceApp,
            isValidProduct = isValidProduct,
            whitelistAddListener = whitelistAddListener,
            daoQueryDevices = daoQueryDevices,
            daoQueryById = daoQueryById,
            daoInsertOne = daoInsertOne,
            daoInsertList = daoInsertList,
            daoUpdateOne = daoUpdateOne,
            daoUpdateList = daoUpdateList,
            daoRemove = daoRemove,
            daoRegisterObserver = daoRegisterObserver,
            devicesManagerGetDevices = devicesManagerGetDevices,
            controlCenterWriteNum = controlCenterWriteNum,
            pluginGet3 = pluginGet3,
            pluginGet4 = pluginGet4,
            pluginGetAll = pluginGetAll,
            kClassQualifiedName = kClassQualifiedName,
            discoverAdapterOnBind = discoverAdapterOnBind,
            discoverAdapterGetItem = discoverAdapterGetItem,
            discoverUiItemStatsField = discoverUiItemStatsField,
            discoverFlowItemCtor = discoverFlowItemCtor,
            discoverClickHandled = discoverClickHandled,
            discoverHostStartActivity = discoverHostStartActivity,
            discoverHostDismissPanel = discoverHostDismissPanel,
            hostAppNameStringId = hostAppNameStringId,
            onWhiteListChanged = onWhiteListChanged,
            observerOnChanged = observerOnChanged,
            deviceAppCtor = deviceAppCtor,
            delDeviceMethodNone = delDeviceMethodNone,
            deviceInfoCtor = deviceInfoCtor,
            shortcutCtor = shortcutCtor,
            deviceStatusCtor = deviceStatusCtor,
            overviewCardStatusCtor = overviewCardStatusCtor,
            separateIconResIdsCtor = separateIconResIdsCtor,
            deviceTypeMap = deviceTypeMap,
            connectStateMap = connectStateMap,
            sourceTypeDeviceApp = sourceTypeDeviceApp,
            iDeviceClass = iDeviceCls,
            deviceIdGetter = deviceIdGetter,
            devicePkgGetter = devicePkgGetter,
            deviceSecondaryTypeGetter = deviceSecondaryTypeGetter,
            pluginInterfaces = pluginInterfaces,
            drawables = drawables,
        )
    }

    private fun loadOrNull(classLoader: ClassLoader, name: String): Class<*>? =
        runCatching { classLoader.loadClass(name) }.getOrNull()

    private fun enumConstant(enumCls: Class<*>, name: String): Any? =
        enumCls.enumConstants?.firstOrNull { (it as? Enum<*>)?.name == name }

    private fun buildEnumMap(enumCls: Class<*>, names: List<String>): Map<String, Any> = buildMap {
        names.forEach { name ->
            enumConstant(enumCls, name)?.let { put(name, it) }
        }
    }

    private fun findConstructorWithParams(clazz: Class<*>, vararg params: Class<*>): Constructor<*>? =
        runCatching {
            clazz.getDeclaredConstructor(*params).apply { isAccessible = true }
        }.getOrNull()

    private fun findPrimaryDeviceInfoConstructor(deviceInfoCls: Class<*>): Constructor<*>? =
        deviceInfoCls.declaredConstructors.firstOrNull { ctor ->
            val p = ctor.parameterTypes
            p.size == 43 &&
                p[0] == String::class.java &&
                p[1] == String::class.java &&
                p[2] == String::class.java &&
                p[10] == java.lang.Boolean.TYPE &&
                p[28] == List::class.java
        }?.apply { isAccessible = true }

    private fun Class<*>.findMethodExact(
        name: String,
        returnType: Class<*>?,
        vararg params: Class<*>,
    ): Method? = declaredMethods.firstOrNull { m ->
        m.name == name &&
            (returnType == null || m.returnType == returnType) &&
            m.parameterTypes.size == params.size &&
            m.parameterTypes.indices.all { m.parameterTypes[it] == params[it] }
    }?.apply { isAccessible = true }

    private fun logStates(
        module: XposedModule,
        states: Map<String, HookPointState>,
        errors: List<String>,
    ) {
        states.forEach { (key, state) ->
            val msg = "HookPoint[$key] state=${state.name}"
            if (state == HookPointState.FOUND || state == HookPointState.DISABLED) {
                Log.i(TAG, msg)
            } else {
                Log.w(TAG, msg)
                runCatching { module.log(Log.WARN, TAG, msg) }
            }
        }
        errors.forEach { err ->
            Log.w(TAG, "scanError: $err")
        }
    }
}
