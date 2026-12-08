package io.github.ra1nify.realos.xposed.hooks.mydevices

import android.content.Context
import android.content.DialogInterface
import android.os.Bundle
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.mydevices.MyDevicesContract
import io.github.ra1nify.realos.util.RealOSLog as Log
import io.github.ra1nify.realos.xposed.symbol.AntiTearingCache
import io.github.ra1nify.realos.xposed.symbol.DexKitRunner
import io.github.ra1nify.realos.xposed.symbol.FieldDescriptor
import io.github.ra1nify.realos.xposed.symbol.HookPointState
import io.github.ra1nify.realos.xposed.symbol.MethodDescriptor
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.result.FieldUsingType
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.Field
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
    private const val CLS_PLUGIN_PANEL_HOST = "com.oplus.mydevices.bluetooth.PluginPanelHostActivity"
    private const val CLS_PLUGIN_BASE_FRAGMENT = "com.heytap.mydevices.sdk.panel.host.ui.PluginBaseFragment"
    private const val CLS_QUICK_CARD_CONVERTER =
        "com.oplus.mydevices.quickapp.data.QuickCardDeviceDataConverter"
    private const val CLS_PREF = "androidx.preference.Preference"
    private const val CLS_PREF_GROUP = "androidx.preference.PreferenceGroup"
    private const val CLS_PREF_SCREEN = "androidx.preference.PreferenceScreen"
    private const val CLS_TWO_STATE_PREF = "androidx.preference.TwoStatePreference"
    private const val CLS_COUI_PREF_CATEGORY = "com.coui.appcompat.preference.COUIPreferenceCategory"
    private const val CLS_COUI_SWITCH_PREF = "com.coui.appcompat.preference.COUISwitchPreference"
    private const val CLS_COUI_JUMP_PREF = "com.coui.appcompat.preference.COUIJumpPreference"
    private const val CLS_COUI_MARK_PREF = "com.coui.appcompat.preference.COUIMarkPreference"
    private const val CLS_COUI_PREF = "com.coui.appcompat.preference.COUIPreference"
    private const val CLS_CLICK_EVENT_PRODUCER = "com.oplus.mydevices.domain.ports.controlcenter.IClickEventProducer"
    private const val CLS_CLICK_EVENT = "com.oplus.mydevices.domain.entities.plugin.ClickEvent"
    private const val CLS_CLICK_PARAM = "com.oplus.mydevices.domain.entities.plugin.ClickParam"
    private const val CLS_PARAM_FORMAT = "com.oplus.mydevices.domain.entities.plugin.ParamFormat"
    private const val PKG_COUI_DIALOG = "com.coui.appcompat.dialog"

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
            appConfigCls?.findMethodExact("isSupport", Boolean::class.javaPrimitiveType!!, String::class.java),
        )
        val isSupportDetail = record(
            MyDevicesSymbols.KEY_APP_DETAIL_PANEL,
            appConfigCls?.findMethodExact("isSupportDetailPanel", Boolean::class.javaPrimitiveType!!, String::class.java),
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
                whitelistCls?.findMethodExact("isValidProduct", Boolean::class.javaPrimitiveType!!, iDeviceCls)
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
        var detailScan = DetailPanelScanResult()

        if (apkPath.isNullOrBlank()) {
            states[MyDevicesSymbols.KEY_PLUGIN_GET3] = HookPointState.ERROR
            states[MyDevicesSymbols.KEY_DETAIL_PANEL_HOST] = HookPointState.ERROR
            errors += "dexkit: host APK path empty"
        } else {
            val combined = DexKitRunner.withBridge(module, apkPath) { bridge ->
                val pm = scanPluginManager(bridge, classLoader, states, errors)
                val dp = scanDetailPanel(bridge, classLoader, states, errors)
                pm to dp
            }
            if (combined == null) {
                states[MyDevicesSymbols.KEY_PLUGIN_GET3] = HookPointState.ERROR
                states[MyDevicesSymbols.KEY_DETAIL_PANEL_HOST] = HookPointState.ERROR
                errors += "dexkit: bridge initialization failed"
            } else {
                val (pm, dp) = combined
                pluginGet3 = pm.get3
                pluginGet4 = pm.get4
                pluginGetAll = pm.getAll
                kClassQualifiedName = pm.kClassQualifiedName
                detailScan = dp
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
            panelResolveProvider = detailScan.panelResolveProvider,
            panelCheckBtPerms = detailScan.panelCheckBtPerms,
            panelProviderCreateFragment = detailScan.panelProviderCreateFragment,
            quickCardBuildDetailUri = detailScan.quickCardBuildDetailUri,
            clickEventBuildDetailPanel = detailScan.clickEventBuildDetailPanel,
            prefOnCreatePrefs = detailScan.prefOnCreatePrefs,
            prefGetPreferenceManager = detailScan.prefGetPreferenceManager,
            prefSetPreferenceScreen = detailScan.prefSetPreferenceScreen,
            prefAttachToHierarchy = detailScan.prefAttachToHierarchy,
            prefGroupAdd = detailScan.prefGroupAdd,
            prefSetKey = detailScan.prefSetKey,
            prefGetKey = detailScan.prefGetKey,
            prefSetTitle = detailScan.prefSetTitle,
            prefSetSummary = detailScan.prefSetSummary,
            prefSetEnabled = detailScan.prefSetEnabled,
            prefSetOnChangeListener = detailScan.prefSetOnChangeListener,
            prefSetOnClickListener = detailScan.prefSetOnClickListener,
            twoStateSetChecked = detailScan.twoStateSetChecked,
            couiPrefOnBindViewHolder = detailScan.couiPrefOnBindViewHolder,
            couiDialogSetMessage = detailScan.couiDialogSetMessage,
            statusMap = states,
            scanErrors = errors,
        )
    }

    private data class DetailPanelScanResult(
        val panelResolveProvider: MethodDescriptor? = null,
        val panelCheckBtPerms: MethodDescriptor? = null,
        val panelProviderCreateFragment: MethodDescriptor? = null,
        val quickCardBuildDetailUri: MethodDescriptor? = null,
        val clickEventBuildDetailPanel: MethodDescriptor? = null,
        val prefOnCreatePrefs: MethodDescriptor? = null,
        val prefGetPreferenceManager: MethodDescriptor? = null,
        val prefSetPreferenceScreen: MethodDescriptor? = null,
        val prefAttachToHierarchy: MethodDescriptor? = null,
        val prefGroupAdd: MethodDescriptor? = null,
        val prefSetKey: MethodDescriptor? = null,
        val prefGetKey: MethodDescriptor? = null,
        val prefSetTitle: MethodDescriptor? = null,
        val prefSetSummary: MethodDescriptor? = null,
        val prefSetEnabled: MethodDescriptor? = null,
        val prefSetOnChangeListener: MethodDescriptor? = null,
        val prefSetOnClickListener: MethodDescriptor? = null,
        val twoStateSetChecked: MethodDescriptor? = null,
        val couiPrefOnBindViewHolder: MethodDescriptor? = null,
        val couiDialogSetMessage: MethodDescriptor? = null,
    )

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
                m.parameterTypes[3] == Int::class.javaObjectType &&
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

    private fun scanDetailPanel(
        bridge: DexKitBridge,
        classLoader: ClassLoader,
        states: MutableMap<String, HookPointState>,
        errors: MutableList<String>,
    ): DetailPanelScanResult {
        val pluginBaseFragCls = loadOrNull(classLoader, CLS_PLUGIN_BASE_FRAGMENT)
        val prefCls = loadOrNull(classLoader, CLS_PREF)
        val prefGroupCls = loadOrNull(classLoader, CLS_PREF_GROUP)
        val prefScreenCls = loadOrNull(classLoader, CLS_PREF_SCREEN)

        val panelResolveProvider = runCatching {
            bridge.findMethod {
                matcher {
                    declaredClass(CLS_PLUGIN_PANEL_HOST)
                    usingStrings("resolvePanelProvider: PluginManager missing")
                    paramTypes()
                }
            }.mapNotNull { runCatching { it.getMethodInstance(classLoader) }.getOrNull() }.singleOrNull()
        }.onFailure {
            errors += "${MyDevicesSymbols.KEY_DETAIL_PANEL_HOST}: resolveProvider scan failed (${it.message})"
        }.getOrNull()

        val panelCheckBtPerms = runCatching {
            bridge.findMethod {
                matcher {
                    declaredClass(CLS_PLUGIN_PANEL_HOST)
                    paramTypes()
                    returnType("boolean")
                    addInvoke {
                        usingStrings("android.permission.BLUETOOTH_CONNECT")
                        paramTypes()
                        returnType("boolean")
                    }
                }
            }.mapNotNull { runCatching { it.getMethodInstance(classLoader) }.getOrNull() }.singleOrNull()
        }.onFailure {
            errors += "${MyDevicesSymbols.KEY_DETAIL_PANEL_HOST}: btPerm scan failed (${it.message})"
        }.getOrNull()

        val panelProviderCreateFrag = if (panelResolveProvider != null && pluginBaseFragCls != null &&
            panelResolveProvider.returnType.isInterface
        ) {
            panelResolveProvider.returnType.declaredMethods.singleOrNull { m ->
                m.parameterCount == 0 && m.returnType == pluginBaseFragCls
            }
        } else {
            null
        }

        if (panelResolveProvider != null && panelCheckBtPerms != null && panelProviderCreateFrag != null) {
            states[MyDevicesSymbols.KEY_DETAIL_PANEL_HOST] = HookPointState.FOUND
        } else {
            states[MyDevicesSymbols.KEY_DETAIL_PANEL_HOST] = HookPointState.MISSING
            errors += "${MyDevicesSymbols.KEY_DETAIL_PANEL_HOST}: panel host methods unresolved"
        }

        val quickCardUriMethod = runCatching {
            bridge.findMethod {
                matcher {
                    declaredClass(CLS_QUICK_CARD_CONVERTER)
                    usingStrings(MyDevicesContract.ACTION_HOST_DETAIL_PANEL)
                    paramTypes(CLS_IDEVICE)
                    returnType("java.lang.String")
                }
            }.mapNotNull { runCatching { it.getMethodInstance(classLoader) }.getOrNull() }.singleOrNull()
        }.onFailure {
            errors += "${MyDevicesSymbols.KEY_DETAIL_QUICK_CARD}: quick card scan failed (${it.message})"
        }.getOrNull()
        states[MyDevicesSymbols.KEY_DETAIL_QUICK_CARD] =
            if (quickCardUriMethod != null) HookPointState.FOUND else HookPointState.MISSING

        val clickEventBuildDetailPanel = runCatching {
            bridge.findMethod {
                matcher {
                    declaredClass {
                        addInterface(CLS_CLICK_EVENT_PRODUCER)
                    }
                    name("buildDetailPanelClickEvent")
                    paramTypes(CLS_IDEVICE)
                }
            }.mapNotNull { runCatching { it.getMethodInstance(classLoader) }.getOrNull() }.singleOrNull()
        }.onFailure {
            errors += "${MyDevicesSymbols.KEY_DETAIL_CLICK_EVENT}: click event scan failed (${it.message})"
        }.getOrNull()
        states[MyDevicesSymbols.KEY_DETAIL_CLICK_EVENT] =
            if (clickEventBuildDetailPanel != null) HookPointState.FOUND else HookPointState.MISSING

        val couiPrefFragCls = runCatching {
            bridge.findClass {
                matcher {
                    usingStrings("androidx.preference.PreferenceFragment.DIALOG")
                    methods {
                        add {
                            name("setEnableCOUIPreferenceDivider")
                            paramTypes("boolean")
                        }
                    }
                }
            }.mapNotNull { loadOrNull(classLoader, it.name) }.singleOrNull()
        }.onFailure {
            errors += "${MyDevicesSymbols.KEY_DETAIL_PREFERENCES}: couiPrefFragment scan failed (${it.message})"
        }.getOrNull()

        val prefOnCreatePrefs = couiPrefFragCls?.findMethodExact(
            "onCreatePreferences",
            null,
            Bundle::class.java,
            String::class.java,
        )
        val prefGetPrefManager = couiPrefFragCls?.superclass?.declaredMethods?.singleOrNull { m ->
            m.name == "getPreferenceManager" && m.parameterCount == 0
        }
        val prefSetPrefScreen = prefScreenCls?.let { screenCls ->
            couiPrefFragCls?.findMethodExact("setPreferenceScreen", null, screenCls)
                ?: couiPrefFragCls?.superclass?.findMethodExact("setPreferenceScreen", null, screenCls)
        }
        val prefMgrCls = prefGetPrefManager?.returnType
        val prefAttachToHierarchy = if (prefCls != null && prefMgrCls != null) {
            prefCls.declaredMethods.singleOrNull { m ->
                m.returnType == Void.TYPE && m.parameterCount == 1 && m.parameterTypes[0] == prefMgrCls
            }
        } else {
            null
        }
        val prefGroupAdd = if (prefGroupCls != null && prefCls != null) {
            prefGroupCls.declaredMethods.singleOrNull { m ->
                m.returnType == Void.TYPE && m.parameterCount == 1 && m.parameterTypes[0] == prefCls
            }
        } else {
            null
        }
        val prefSetKey = prefCls?.declaredMethods?.singleOrNull { m ->
            m.returnType == Void.TYPE && m.parameterCount == 1 && m.parameterTypes[0] == String::class.java
        }
        val prefSetSummary = runCatching {
            bridge.findMethod {
                matcher {
                    declaredClass(CLS_PREF)
                    usingStrings("Preference already has a SummaryProvider set.")
                    paramTypes("java.lang.CharSequence")
                    returnType("void")
                }
            }.mapNotNull { runCatching { it.getMethodInstance(classLoader) }.getOrNull() }.singleOrNull()
        }.getOrNull()
        val prefSetTitle = prefCls?.declaredMethods?.singleOrNull { m ->
            m.returnType == Void.TYPE &&
                m.parameterCount == 1 &&
                m.parameterTypes[0] == CharSequence::class.java &&
                m != prefSetSummary
        }
        val prefSetEnabled = runCatching {
            bridge.findMethod {
                matcher {
                    declaredClass(CLS_PREF)
                    paramTypes("boolean")
                    returnType("void")
                    addInvoke {
                        declaredClass(CLS_PREF)
                        paramTypes()
                        returnType("boolean")
                    }
                }
            }.mapNotNull { runCatching { it.getMethodInstance(classLoader) }.getOrNull() }.singleOrNull()
        }.getOrNull()
        val prefSetOnChange = prefCls?.declaredMethods?.singleOrNull { m ->
            val sam = if (m.returnType == Void.TYPE && m.parameterCount == 1 && m.parameterTypes[0].isInterface) {
                m.parameterTypes[0].declaredMethods.singleOrNull()
            } else {
                null
            }
            sam != null &&
                sam.returnType == Boolean::class.javaPrimitiveType &&
                sam.parameterCount == 2 &&
                sam.parameterTypes[0] == prefCls
        }
        val prefSetOnClick = prefCls?.declaredMethods?.singleOrNull { m ->
            val sam = if (m.returnType == Void.TYPE && m.parameterCount == 1 && m.parameterTypes[0].isInterface) {
                m.parameterTypes[0].declaredMethods.singleOrNull()
            } else {
                null
            }
            sam != null &&
                sam.returnType == Boolean::class.javaPrimitiveType &&
                sam.parameterCount == 1 &&
                sam.parameterTypes[0] == prefCls
        }
        val twoStateSetChecked = runCatching {
            bridge.findMethod {
                matcher {
                    declaredClass(CLS_TWO_STATE_PREF)
                    paramTypes("boolean")
                    returnType("void")
                    addInvoke {
                        declaredClass(CLS_PREF)
                    }
                }
            }.mapNotNull { runCatching { it.getMethodInstance(classLoader) }.getOrNull() }.singleOrNull()
        }.getOrNull()

        val couiPrefCls = loadOrNull(classLoader, CLS_COUI_PREF)
        val couiPrefOnBindViewHolder = couiPrefCls?.declaredMethods?.singleOrNull { m ->
            m.returnType == Void.TYPE &&
                m.parameterCount == 1 &&
                findFieldInHierarchy(m.parameterTypes[0], "itemView")?.type == View::class.java
        }

        val couiDialogSetMessage = runCatching {
            bridge.findMethod {
                matcher {
                    declaredClass {
                        className(PKG_COUI_DIALOG, StringMatchType.StartsWith)
                    }
                    name("setMessage")
                    paramTypes("java.lang.CharSequence")
                }
            }.mapNotNull { runCatching { it.getMethodInstance(classLoader) }.getOrNull() }
                .filter { m ->
                    val cls = m.declaringClass
                    findConstructorWithParams(cls, Context::class.java) != null &&
                        cls.findMethodInHierarchy("setTitle", CharSequence::class.java) != null &&
                        cls.findMethodInHierarchy(
                            "setPositiveButton",
                            CharSequence::class.java,
                            DialogInterface.OnClickListener::class.java,
                        ) != null &&
                        cls.findMethodInHierarchy(
                            "setNegativeButton",
                            CharSequence::class.java,
                            DialogInterface.OnClickListener::class.java,
                        ) != null &&
                        cls.findMethodInHierarchy("show") != null
                }
                .singleOrNull()
        }.onFailure {
            errors += "${MyDevicesSymbols.KEY_DETAIL_PREFERENCES}: coui dialog scan failed (${it.message})"
        }.getOrNull()

        val allPrefReady = prefOnCreatePrefs != null &&
            prefGetPrefManager != null &&
            prefSetPrefScreen != null &&
            prefAttachToHierarchy != null &&
            prefGroupAdd != null &&
            prefSetKey != null &&
            prefSetTitle != null &&
            prefSetSummary != null &&
            prefSetEnabled != null &&
            prefSetOnChange != null &&
            prefSetOnClick != null &&
            twoStateSetChecked != null &&
            couiPrefOnBindViewHolder != null &&
            couiDialogSetMessage != null

        states[MyDevicesSymbols.KEY_DETAIL_PREFERENCES] =
            if (allPrefReady) HookPointState.FOUND else HookPointState.MISSING
        if (!allPrefReady) {
            errors += "${MyDevicesSymbols.KEY_DETAIL_PREFERENCES}: preference/dialog handles incomplete"
        }

        return DetailPanelScanResult(
            panelResolveProvider = panelResolveProvider?.let { MethodDescriptor.of(it) },
            panelCheckBtPerms = panelCheckBtPerms?.let { MethodDescriptor.of(it) },
            panelProviderCreateFragment = panelProviderCreateFrag?.let { MethodDescriptor.of(it) },
            quickCardBuildDetailUri = quickCardUriMethod?.let { MethodDescriptor.of(it) },
            clickEventBuildDetailPanel = clickEventBuildDetailPanel?.let { MethodDescriptor.of(it) },
            prefOnCreatePrefs = prefOnCreatePrefs?.let { MethodDescriptor.of(it) },
            prefGetPreferenceManager = prefGetPrefManager?.let { MethodDescriptor.of(it) },
            prefSetPreferenceScreen = prefSetPrefScreen?.let { MethodDescriptor.of(it) },
            prefAttachToHierarchy = prefAttachToHierarchy?.let { MethodDescriptor.of(it) },
            prefGroupAdd = prefGroupAdd?.let { MethodDescriptor.of(it) },
            prefSetKey = prefSetKey?.let { MethodDescriptor.of(it) },
            prefGetKey = null,
            prefSetTitle = prefSetTitle?.let { MethodDescriptor.of(it) },
            prefSetSummary = prefSetSummary?.let { MethodDescriptor.of(it) },
            prefSetEnabled = prefSetEnabled?.let { MethodDescriptor.of(it) },
            prefSetOnChangeListener = prefSetOnChange?.let { MethodDescriptor.of(it) },
            prefSetOnClickListener = prefSetOnClick?.let { MethodDescriptor.of(it) },
            twoStateSetChecked = twoStateSetChecked?.let { MethodDescriptor.of(it) },
            couiPrefOnBindViewHolder = couiPrefOnBindViewHolder?.let { MethodDescriptor.of(it) },
            couiDialogSetMessage = couiDialogSetMessage?.let { MethodDescriptor.of(it) },
        )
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
            Long::class.javaPrimitiveType!!,
            Integer.TYPE,
            Boolean::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
            Boolean::class.javaObjectType,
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
            Boolean::class.javaPrimitiveType!!,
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
            Int::class.javaObjectType,
            Int::class.javaObjectType,
        ) ?: return null

        val overviewCardStatusCtor = findConstructorWithParams(
            overviewStatusCls,
            String::class.java,
            String::class.java,
            Boolean::class.javaPrimitiveType!!,
            List::class.java,
            String::class.java,
            Int::class.javaObjectType,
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
        val deviceSecondaryTypeGetter = iDeviceCls.findMethodExact("getSecondaryType", Int::class.javaObjectType) ?: return null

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
            detailPanelHandles = restoreDetailPanelHandles(classLoader, symbols),
        )
    }

    private fun restoreDetailPanelHandles(
        classLoader: ClassLoader,
        symbols: MyDevicesSymbols,
    ): DetailPanelHandles? {
        if (!symbols.canDetailPanelHook) return null

        val panelResolveProvider = symbols.panelResolveProvider?.restore(classLoader) ?: return null
        val panelCheckBtPerms = symbols.panelCheckBtPerms?.restore(classLoader) ?: return null
        val panelProviderCreateFragment = symbols.panelProviderCreateFragment?.restore(classLoader) ?: return null
        val panelProviderInterface = panelResolveProvider.returnType
        if (!panelProviderInterface.isInterface) return null

        val quickCardBuildDetailUri = symbols.quickCardBuildDetailUri?.restore(classLoader)
        val clickEventBuildDetailPanel = symbols.clickEventBuildDetailPanel?.restore(classLoader)
        val paramFormatCls = loadOrNull(classLoader, CLS_PARAM_FORMAT)
        val paramFormatString = paramFormatCls?.let { enumConstant(it, "STRING") }
        val clickParamCtor = if (paramFormatCls != null) {
            loadOrNull(classLoader, CLS_CLICK_PARAM)?.let {
                findConstructorWithParams(it, String::class.java, String::class.java, paramFormatCls)
            }
        } else {
            null
        }
        val clickEventCtor = loadOrNull(classLoader, CLS_CLICK_EVENT)?.let {
            findConstructorWithParams(
                it,
                String::class.java,
                String::class.java,
                String::class.java,
                Integer.TYPE,
                String::class.java,
                String::class.java,
                String::class.java,
                List::class.java,
            )
        }

        val pluginBaseFragCls = loadOrNull(classLoader, CLS_PLUGIN_BASE_FRAGMENT) ?: return null
        val pluginBaseFragCtor = findConstructorWithParams(pluginBaseFragCls) ?: return null
        val pluginFragInitView = pluginBaseFragCls.findMethodExact("initView", null, View::class.java) ?: return null
        val pluginFragCreateLinksPref =
            pluginBaseFragCls.findMethodExact("createLinksPreferenceFragment", null) ?: return null
        val pluginFragOnRemoveClick = pluginBaseFragCls.findMethodExact("onToolbarRemoveClick", null) ?: return null
        val pluginFragOnDestroyView = pluginBaseFragCls.findMethodExact("onDestroyView", null) ?: return null
        val pluginFragGetStateContainer =
            pluginBaseFragCls.findMethodExact("getDeviceStateContainer", FrameLayout::class.java) ?: return null
        val pluginFragGetIconView =
            pluginBaseFragCls.findMethodExact("getDeviceIconView", android.widget.ImageView::class.java)
                ?: return null
        val pluginFragGetLinksContainer =
            pluginBaseFragCls.findMethodExact("getLinksPreferenceContainer", null) ?: return null
        val pluginFragGetConnectStripLayout =
            pluginBaseFragCls.findMethodExact("getConnectStripLayout", FrameLayout::class.java) ?: return null
        val pluginFragSetConnectStripVisible = pluginBaseFragCls.findMethodExact(
            "setConnectStripVisible",
            null,
            Boolean::class.javaPrimitiveType!!,
        ) ?: return null
        val pluginFragDismissPanel = pluginBaseFragCls.findMethodExact("dismissPanel", null) ?: return null

        val fragCls = loadOrNull(classLoader, "androidx.fragment.app.Fragment") ?: return null
        val fragGetArguments = fragCls.findMethodExact("getArguments", Bundle::class.java) ?: return null
        val fragSetArguments = fragCls.findMethodExact("setArguments", null, Bundle::class.java) ?: return null
        val fragGetParentFragment = fragCls.findMethodExact("getParentFragment", fragCls) ?: return null
        val fragRequireContext = fragCls.findMethodExact("requireContext", Context::class.java) ?: return null
        val fragRequireActivity = fragCls.findMethodExact("requireActivity", null) ?: return null

        val prefOnCreatePrefs = symbols.prefOnCreatePrefs?.restore(classLoader) ?: return null
        val couiPrefFragmentCls = prefOnCreatePrefs.declaringClass
        val couiPrefFragmentCtor = findConstructorWithParams(couiPrefFragmentCls) ?: return null
        val prefOnCreateView = couiPrefFragmentCls.findMethodExact(
            "onCreateView",
            View::class.java,
            LayoutInflater::class.java,
            ViewGroup::class.java,
            Bundle::class.java,
        ) ?: return null
        val prefGetListView = couiPrefFragmentCls.superclass?.findMethodExact("getListView", null) ?: return null
        val couiPanelLinearLayoutMgrCtor = loadOrNull(
            classLoader,
            "androidx.recyclerview.widget.COUIPanelPreferenceLinearLayoutManager",
        )?.let { findConstructorWithParams(it, Context::class.java) }
        val rvCls = loadOrNull(classLoader, "androidx.recyclerview.widget.RecyclerView")
        val rvSetLayoutManager = rvCls?.declaredMethods?.singleOrNull {
            it.name == "setLayoutManager" && it.parameterCount == 1
        }?.apply { isAccessible = true }
        val rvSetItemAnimator = rvCls?.declaredMethods?.singleOrNull {
            it.name == "setItemAnimator" && it.parameterCount == 1
        }?.apply { isAccessible = true }
        val prefGetPreferenceManager = symbols.prefGetPreferenceManager?.restore(classLoader) ?: return null
        val prefSetPreferenceScreen = symbols.prefSetPreferenceScreen?.restore(classLoader) ?: return null

        val prefScreenCls = loadOrNull(classLoader, CLS_PREF_SCREEN) ?: return null
        val prefScreenCtor = findConstructorWithParams(prefScreenCls, Context::class.java, AttributeSet::class.java)
            ?: return null
        val prefAttachToHierarchy = symbols.prefAttachToHierarchy?.restore(classLoader) ?: return null
        val prefGroupAdd = symbols.prefGroupAdd?.restore(classLoader) ?: return null
        val prefSetKey = symbols.prefSetKey?.restore(classLoader) ?: return null
        val prefGetKey = symbols.prefGetKey?.restore(classLoader)
        val prefSetTitle = symbols.prefSetTitle?.restore(classLoader) ?: return null
        val prefSetSummary = symbols.prefSetSummary?.restore(classLoader) ?: return null
        val prefSetEnabled = symbols.prefSetEnabled?.restore(classLoader) ?: return null
        val prefSetOnChange = symbols.prefSetOnChangeListener?.restore(classLoader) ?: return null
        val prefChangeListenerIface = prefSetOnChange.parameterTypes.firstOrNull()?.takeIf { it.isInterface }
            ?: return null
        val prefChangeMethodName = prefChangeListenerIface.declaredMethods.singleOrNull()?.name ?: return null

        val prefSetOnClick = symbols.prefSetOnClickListener?.restore(classLoader) ?: return null
        val prefClickListenerIface = prefSetOnClick.parameterTypes.firstOrNull()?.takeIf { it.isInterface }
            ?: return null
        val prefClickMethodName = prefClickListenerIface.declaredMethods.singleOrNull()?.name ?: return null

        val twoStateSetChecked = symbols.twoStateSetChecked?.restore(classLoader) ?: return null

        val couiPrefCatCtor = loadOrNull(classLoader, CLS_COUI_PREF_CATEGORY)
            ?.let { findConstructorWithParams(it, Context::class.java, AttributeSet::class.java) }
            ?: return null
        val couiSwitchPrefCtor = loadOrNull(classLoader, CLS_COUI_SWITCH_PREF)
            ?.let { findConstructorWithParams(it, Context::class.java) }
            ?: return null
        val couiJumpPrefCtor = loadOrNull(classLoader, CLS_COUI_JUMP_PREF)
            ?.let { findConstructorWithParams(it, Context::class.java) }
            ?: return null
        val couiMarkPrefCtor = loadOrNull(classLoader, CLS_COUI_MARK_PREF)
            ?.let { findConstructorWithParams(it, Context::class.java) }
            ?: return null
        val couiPrefCtor = loadOrNull(classLoader, CLS_COUI_PREF)
            ?.let { findConstructorWithParams(it, Context::class.java) }
            ?: return null
        val couiPrefOnBindViewHolder = symbols.couiPrefOnBindViewHolder?.restore(classLoader) ?: return null
        val rvHolderItemViewField = couiPrefOnBindViewHolder.parameterTypes.firstOrNull()
            ?.let { findFieldInHierarchy(it, "itemView") }
            ?: return null

        val couiDialogSetMessage = symbols.couiDialogSetMessage?.restore(classLoader) ?: return null
        val couiDialogCls = couiDialogSetMessage.declaringClass
        val couiDialogBuilderCtor = findConstructorWithParams(couiDialogCls, Context::class.java) ?: return null
        val couiDialogSetTitle = couiDialogCls.findMethodInHierarchy("setTitle", CharSequence::class.java)
            ?: return null
        val couiDialogSetPositiveButton = couiDialogCls.findMethodInHierarchy(
            "setPositiveButton",
            CharSequence::class.java,
            DialogInterface.OnClickListener::class.java,
        ) ?: return null
        val couiDialogSetNegativeButton = couiDialogCls.findMethodInHierarchy(
            "setNegativeButton",
            CharSequence::class.java,
            DialogInterface.OnClickListener::class.java,
        ) ?: return null
        val couiDialogShow = couiDialogCls.findMethodInHierarchy("show") ?: return null

        return DetailPanelHandles(
            panelResolveProvider = panelResolveProvider,
            panelCheckBtPerms = panelCheckBtPerms,
            panelProviderInterface = panelProviderInterface,
            panelProviderCreateFragment = panelProviderCreateFragment,
            quickCardBuildDetailUri = quickCardBuildDetailUri,
            clickEventBuildDetailPanel = clickEventBuildDetailPanel,
            clickEventCtor = clickEventCtor,
            clickParamCtor = clickParamCtor,
            paramFormatString = paramFormatString,
            pluginBaseFragmentClass = pluginBaseFragCls,
            pluginBaseFragmentCtor = pluginBaseFragCtor,
            pluginFragInitView = pluginFragInitView,
            pluginFragCreateLinksPref = pluginFragCreateLinksPref,
            pluginFragOnRemoveClick = pluginFragOnRemoveClick,
            pluginFragOnDestroyView = pluginFragOnDestroyView,
            pluginFragGetStateContainer = pluginFragGetStateContainer,
            pluginFragGetIconView = pluginFragGetIconView,
            pluginFragGetLinksContainer = pluginFragGetLinksContainer,
            pluginFragGetConnectStripLayout = pluginFragGetConnectStripLayout,
            pluginFragSetConnectStripVisible = pluginFragSetConnectStripVisible,
            pluginFragDismissPanel = pluginFragDismissPanel,
            fragGetArguments = fragGetArguments,
            fragSetArguments = fragSetArguments,
            fragGetParentFragment = fragGetParentFragment,
            fragRequireContext = fragRequireContext,
            fragRequireActivity = fragRequireActivity,
            couiPrefFragmentClass = couiPrefFragmentCls,
            couiPrefFragmentCtor = couiPrefFragmentCtor,
            prefOnCreatePrefs = prefOnCreatePrefs,
            prefOnCreateView = prefOnCreateView,
            prefGetListView = prefGetListView,
            couiPanelLinearLayoutMgrCtor = couiPanelLinearLayoutMgrCtor,
            rvSetLayoutManager = rvSetLayoutManager,
            rvSetItemAnimator = rvSetItemAnimator,
            prefGetPreferenceManager = prefGetPreferenceManager,
            prefSetPreferenceScreen = prefSetPreferenceScreen,
            prefScreenCtor = prefScreenCtor,
            prefAttachToHierarchy = prefAttachToHierarchy,
            prefGroupAdd = prefGroupAdd,
            prefSetKey = prefSetKey,
            prefGetKey = prefGetKey,
            prefSetTitle = prefSetTitle,
            prefSetSummary = prefSetSummary,
            prefSetEnabled = prefSetEnabled,
            prefSetOnChangeListener = prefSetOnChange,
            prefChangeListenerInterface = prefChangeListenerIface,
            prefChangeListenerMethodName = prefChangeMethodName,
            prefSetOnClickListener = prefSetOnClick,
            prefClickListenerInterface = prefClickListenerIface,
            prefClickListenerMethodName = prefClickMethodName,
            twoStateSetChecked = twoStateSetChecked,
            couiPrefCatCtor = couiPrefCatCtor,
            couiSwitchPrefCtor = couiSwitchPrefCtor,
            couiJumpPrefCtor = couiJumpPrefCtor,
            couiMarkPrefCtor = couiMarkPrefCtor,
            couiPrefCtor = couiPrefCtor,
            couiPrefOnBindViewHolder = couiPrefOnBindViewHolder,
            rvHolderItemViewField = rvHolderItemViewField,
            couiDialogBuilderCtor = couiDialogBuilderCtor,
            couiDialogSetTitle = couiDialogSetTitle,
            couiDialogSetMessage = couiDialogSetMessage,
            couiDialogSetPositiveButton = couiDialogSetPositiveButton,
            couiDialogSetNegativeButton = couiDialogSetNegativeButton,
            couiDialogShow = couiDialogShow,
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
                p[10] == Boolean::class.javaPrimitiveType &&
                p[28] == List::class.java
        }?.apply { isAccessible = true }

    private fun findFieldInHierarchy(clazz: Class<*>, name: String): Field? {
        var cur: Class<*>? = clazz
        while (cur != null && cur != Any::class.java) {
            runCatching { cur.getDeclaredField(name) }.getOrNull()?.let { f ->
                f.isAccessible = true
                return f
            }
            cur = cur.superclass
        }
        return null
    }

    private fun Class<*>.findMethodInHierarchy(
        name: String,
        vararg params: Class<*>,
    ): Method? {
        var cur: Class<*>? = this
        while (cur != null && cur != Any::class.java) {
            runCatching { cur.getDeclaredMethod(name, *params) }.getOrNull()?.let { m ->
                m.isAccessible = true
                return m
            }
            cur = cur.superclass
        }
        return null
    }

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
