package io.github.ra1nify.realos.xposed.hooks.mydevices

import io.github.ra1nify.realos.xposed.symbol.AntiTearingCache
import io.github.ra1nify.realos.xposed.symbol.FieldDescriptor
import io.github.ra1nify.realos.xposed.symbol.FieldSymbol
import io.github.ra1nify.realos.xposed.symbol.HookPointState
import io.github.ra1nify.realos.xposed.symbol.MethodDescriptor
import io.github.ra1nify.realos.xposed.symbol.MethodSymbol
import io.github.ra1nify.realos.xposed.symbol.SymbolDescriptor
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method

/** Serializable descriptors resolved for com.heytap.mydevices Core and Cards processes. */
internal data class MyDevicesSymbols(
    val ruleVersion: Int = RULE_VERSION,
    val hostFingerprint: String = "",
    val isCoreProcess: Boolean = false,
    val isSupport: MethodDescriptor? = null,
    val isSupportDetailPanel: MethodDescriptor? = null,
    val getDeviceApp: MethodDescriptor? = null,
    val isValidProduct: MethodDescriptor? = null,
    val whitelistAddListener: MethodDescriptor? = null,
    val daoQueryDevices: MethodDescriptor? = null,
    val daoQueryById: MethodDescriptor? = null,
    val daoInsertOne: MethodDescriptor? = null,
    val daoInsertList: MethodDescriptor? = null,
    val daoUpdateOne: MethodDescriptor? = null,
    val daoUpdateList: MethodDescriptor? = null,
    val daoRemove: MethodDescriptor? = null,
    val daoRegisterObserver: MethodDescriptor? = null,
    val devicesManagerGetDevices: MethodDescriptor? = null,
    val controlCenterWriteNum: MethodDescriptor? = null,
    val pluginGet3: MethodDescriptor? = null,
    val pluginGet4: MethodDescriptor? = null,
    val pluginGetAll: MethodDescriptor? = null,
    val kClassQualifiedName: MethodDescriptor? = null,
    val discoverAdapterOnBind: MethodDescriptor? = null,
    val discoverAdapterGetItem: MethodDescriptor? = null,
    val discoverUiItemStatsField: FieldDescriptor? = null,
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
    val statusMap: Map<String, HookPointState> = emptyMap(),
    val scanErrors: List<String> = emptyList(),
) {

    val canRegistryHook: Boolean
        get() = isSupport != null &&
            isSupportDetailPanel != null &&
            getDeviceApp != null &&
            isValidProduct != null &&
            daoQueryDevices != null &&
            (!isCoreProcess || devicesManagerGetDevices != null)

    val canPluginHook: Boolean
        get() = pluginGet3 != null && kClassQualifiedName != null

    val canDetailPanelHook: Boolean
        get() = panelResolveProvider != null &&
            panelCheckBtPerms != null &&
            panelProviderCreateFragment != null &&
            prefOnCreatePrefs != null &&
            prefGetPreferenceManager != null &&
            prefSetPreferenceScreen != null &&
            prefAttachToHierarchy != null &&
            prefGroupAdd != null &&
            prefSetKey != null &&
            prefSetTitle != null &&
            prefSetSummary != null &&
            prefSetEnabled != null &&
            prefSetOnChangeListener != null &&
            prefSetOnClickListener != null &&
            twoStateSetChecked != null &&
            couiPrefOnBindViewHolder != null &&
            couiDialogSetMessage != null

    fun toCachePayload(fingerprint: String): AntiTearingCache.CachePayload =
        AntiTearingCache.CachePayload(
            fingerprint = fingerprint,
            ruleVersion = ruleVersion,
            symbols = buildMap<String, SymbolDescriptor> {
                isSupport?.let { put(CK_IS_SUPPORT, MethodSymbol(it)) }
                isSupportDetailPanel?.let { put(CK_IS_SUPPORT_DETAIL, MethodSymbol(it)) }
                getDeviceApp?.let { put(CK_GET_DEVICE_APP, MethodSymbol(it)) }
                isValidProduct?.let { put(CK_IS_VALID_PRODUCT, MethodSymbol(it)) }
                whitelistAddListener?.let { put(CK_WHITELIST_ADD_LISTENER, MethodSymbol(it)) }
                daoQueryDevices?.let { put(CK_DAO_QUERY_DEVICES, MethodSymbol(it)) }
                daoQueryById?.let { put(CK_DAO_QUERY_BY_ID, MethodSymbol(it)) }
                daoInsertOne?.let { put(CK_DAO_INSERT_ONE, MethodSymbol(it)) }
                daoInsertList?.let { put(CK_DAO_INSERT_LIST, MethodSymbol(it)) }
                daoUpdateOne?.let { put(CK_DAO_UPDATE_ONE, MethodSymbol(it)) }
                daoUpdateList?.let { put(CK_DAO_UPDATE_LIST, MethodSymbol(it)) }
                daoRemove?.let { put(CK_DAO_REMOVE, MethodSymbol(it)) }
                daoRegisterObserver?.let { put(CK_DAO_REGISTER_OBSERVER, MethodSymbol(it)) }
                devicesManagerGetDevices?.let { put(CK_DEVICES_MANAGER_GET, MethodSymbol(it)) }
                controlCenterWriteNum?.let { put(CK_CONTROL_CENTER_WRITE_NUM, MethodSymbol(it)) }
                pluginGet3?.let { put(CK_PLUGIN_GET3, MethodSymbol(it)) }
                pluginGet4?.let { put(CK_PLUGIN_GET4, MethodSymbol(it)) }
                pluginGetAll?.let { put(CK_PLUGIN_GET_ALL, MethodSymbol(it)) }
                kClassQualifiedName?.let { put(CK_KCLASS_QUALIFIED_NAME, MethodSymbol(it)) }
                discoverAdapterOnBind?.let { put(CK_DISCOVER_ADAPTER_BIND, MethodSymbol(it)) }
                discoverAdapterGetItem?.let { put(CK_DISCOVER_ADAPTER_GET_ITEM, MethodSymbol(it)) }
                discoverUiItemStatsField?.let { put(CK_DISCOVER_UI_STATS_FIELD, FieldSymbol(it)) }
                panelResolveProvider?.let { put(CK_PANEL_RESOLVE_PROVIDER, MethodSymbol(it)) }
                panelCheckBtPerms?.let { put(CK_PANEL_CHECK_BT_PERMS, MethodSymbol(it)) }
                panelProviderCreateFragment?.let { put(CK_PANEL_PROVIDER_CREATE_FRAG, MethodSymbol(it)) }
                quickCardBuildDetailUri?.let { put(CK_QUICK_CARD_BUILD_DETAIL_URI, MethodSymbol(it)) }
                clickEventBuildDetailPanel?.let { put(CK_CLICK_EVENT_BUILD_DETAIL_PANEL, MethodSymbol(it)) }
                prefOnCreatePrefs?.let { put(CK_PREF_ON_CREATE_PREFS, MethodSymbol(it)) }
                prefGetPreferenceManager?.let { put(CK_PREF_GET_PREF_MANAGER, MethodSymbol(it)) }
                prefSetPreferenceScreen?.let { put(CK_PREF_SET_PREF_SCREEN, MethodSymbol(it)) }
                prefAttachToHierarchy?.let { put(CK_PREF_ATTACH_TO_HIERARCHY, MethodSymbol(it)) }
                prefGroupAdd?.let { put(CK_PREF_GROUP_ADD, MethodSymbol(it)) }
                prefSetKey?.let { put(CK_PREF_SET_KEY, MethodSymbol(it)) }
                prefGetKey?.let { put(CK_PREF_GET_KEY, MethodSymbol(it)) }
                prefSetTitle?.let { put(CK_PREF_SET_TITLE, MethodSymbol(it)) }
                prefSetSummary?.let { put(CK_PREF_SET_SUMMARY, MethodSymbol(it)) }
                prefSetEnabled?.let { put(CK_PREF_SET_ENABLED, MethodSymbol(it)) }
                prefSetOnChangeListener?.let { put(CK_PREF_SET_ON_CHANGE, MethodSymbol(it)) }
                prefSetOnClickListener?.let { put(CK_PREF_SET_ON_CLICK, MethodSymbol(it)) }
                twoStateSetChecked?.let { put(CK_TWO_STATE_SET_CHECKED, MethodSymbol(it)) }
                couiPrefOnBindViewHolder?.let { put(CK_COUI_PREF_ON_BIND, MethodSymbol(it)) }
                couiDialogSetMessage?.let { put(CK_COUI_DIALOG_SET_MESSAGE, MethodSymbol(it)) }
            },
        )

    companion object {
        const val RULE_VERSION = 6

        const val KEY_APP_SUPPORT = "mydevices_app_is_support"
        const val KEY_APP_DETAIL_PANEL = "mydevices_app_is_support_detail_panel"
        const val KEY_APP_GET = "mydevices_app_get_device_app"
        const val KEY_WHITELIST_VALID = "mydevices_whitelist_is_valid_product"
        const val KEY_WHITELIST_LISTENER = "mydevices_whitelist_add_listener"
        const val KEY_DAO_QUERY_DEVICES = "mydevices_dao_query_devices"
        const val KEY_DAO_QUERY_BY_ID = "mydevices_dao_query_by_id"
        const val KEY_DAO_INSERT_ONE = "mydevices_dao_insert_one"
        const val KEY_DAO_INSERT_LIST = "mydevices_dao_insert_list"
        const val KEY_DAO_UPDATE_ONE = "mydevices_dao_update_one"
        const val KEY_DAO_UPDATE_LIST = "mydevices_dao_update_list"
        const val KEY_DAO_REMOVE = "mydevices_dao_remove"
        const val KEY_DAO_REGISTER_OBSERVER = "mydevices_dao_register_observer"
        const val KEY_DEVICES_MANAGER_GET = "mydevices_devices_manager_get"
        const val KEY_CONTROL_CENTER_WRITE_NUM = "mydevices_control_center_write_num"
        const val KEY_PLUGIN_GET3 = "mydevices_plugin_get3"
        const val KEY_PLUGIN_GET4 = "mydevices_plugin_get4"
        const val KEY_PLUGIN_GET_ALL = "mydevices_plugin_get_all"
        const val KEY_KCLASS_QUALIFIED_NAME = "mydevices_kclass_qualified_name"
        const val KEY_DISCOVER_ADAPTER_BIND = "mydevices_discover_adapter_bind"
        const val KEY_MODEL_HANDLES = "mydevices_model_handles"
        const val KEY_DRAWABLE_IDS = "mydevices_drawable_ids"
        const val KEY_DETAIL_PANEL_HOST = "mydevices_detail_panel_host"
        const val KEY_DETAIL_QUICK_CARD = "mydevices_detail_quick_card"
        const val KEY_DETAIL_CLICK_EVENT = "mydevices_detail_click_event"
        const val KEY_DETAIL_PREFERENCES = "mydevices_detail_preferences"

        private const val CK_IS_SUPPORT = "is_support"
        private const val CK_IS_SUPPORT_DETAIL = "is_support_detail"
        private const val CK_GET_DEVICE_APP = "get_device_app"
        private const val CK_IS_VALID_PRODUCT = "is_valid_product"
        private const val CK_WHITELIST_ADD_LISTENER = "whitelist_add_listener"
        private const val CK_DAO_QUERY_DEVICES = "dao_query_devices"
        private const val CK_DAO_QUERY_BY_ID = "dao_query_by_id"
        private const val CK_DAO_INSERT_ONE = "dao_insert_one"
        private const val CK_DAO_INSERT_LIST = "dao_insert_list"
        private const val CK_DAO_UPDATE_ONE = "dao_update_one"
        private const val CK_DAO_UPDATE_LIST = "dao_update_list"
        private const val CK_DAO_REMOVE = "dao_remove"
        private const val CK_DAO_REGISTER_OBSERVER = "dao_register_observer"
        private const val CK_DEVICES_MANAGER_GET = "devices_manager_get"
        private const val CK_CONTROL_CENTER_WRITE_NUM = "control_center_write_num"
        private const val CK_PLUGIN_GET3 = "plugin_get3"
        private const val CK_PLUGIN_GET4 = "plugin_get4"
        private const val CK_PLUGIN_GET_ALL = "plugin_get_all"
        private const val CK_KCLASS_QUALIFIED_NAME = "kclass_qualified_name"
        private const val CK_DISCOVER_ADAPTER_BIND = "discover_adapter_bind"
        private const val CK_DISCOVER_ADAPTER_GET_ITEM = "discover_adapter_get_item"
        private const val CK_DISCOVER_UI_STATS_FIELD = "discover_ui_stats_field"
        private const val CK_PANEL_RESOLVE_PROVIDER = "panel_resolve_provider"
        private const val CK_PANEL_CHECK_BT_PERMS = "panel_check_bt_perms"
        private const val CK_PANEL_PROVIDER_CREATE_FRAG = "panel_provider_create_frag"
        private const val CK_QUICK_CARD_BUILD_DETAIL_URI = "quick_card_build_detail_uri"
        private const val CK_CLICK_EVENT_BUILD_DETAIL_PANEL = "click_event_build_detail_panel"
        private const val CK_PREF_ON_CREATE_PREFS = "pref_on_create_prefs"
        private const val CK_PREF_GET_PREF_MANAGER = "pref_get_pref_manager"
        private const val CK_PREF_SET_PREF_SCREEN = "pref_set_pref_screen"
        private const val CK_PREF_ATTACH_TO_HIERARCHY = "pref_attach_to_hierarchy"
        private const val CK_PREF_GROUP_ADD = "pref_group_add"
        private const val CK_PREF_SET_KEY = "pref_set_key"
        private const val CK_PREF_GET_KEY = "pref_get_key"
        private const val CK_PREF_SET_TITLE = "pref_set_title"
        private const val CK_PREF_SET_SUMMARY = "pref_set_summary"
        private const val CK_PREF_SET_ENABLED = "pref_set_enabled"
        private const val CK_PREF_SET_ON_CHANGE = "pref_set_on_change"
        private const val CK_PREF_SET_ON_CLICK = "pref_set_on_click"
        private const val CK_TWO_STATE_SET_CHECKED = "two_state_set_checked"
        private const val CK_COUI_PREF_ON_BIND = "coui_pref_on_bind"
        private const val CK_COUI_DIALOG_SET_MESSAGE = "coui_dialog_set_message"

        fun fromCachePayload(
            payload: AntiTearingCache.CachePayload,
            isCoreProcess: Boolean,
        ): MyDevicesSymbols {
            val map = payload.symbols
            fun method(key: String): MethodDescriptor? = (map[key] as? MethodSymbol)?.descriptor
            fun field(key: String): FieldDescriptor? = (map[key] as? FieldSymbol)?.descriptor
            return MyDevicesSymbols(
                ruleVersion = payload.ruleVersion,
                hostFingerprint = payload.fingerprint,
                isCoreProcess = isCoreProcess,
                isSupport = method(CK_IS_SUPPORT),
                isSupportDetailPanel = method(CK_IS_SUPPORT_DETAIL),
                getDeviceApp = method(CK_GET_DEVICE_APP),
                isValidProduct = method(CK_IS_VALID_PRODUCT),
                whitelistAddListener = method(CK_WHITELIST_ADD_LISTENER),
                daoQueryDevices = method(CK_DAO_QUERY_DEVICES),
                daoQueryById = method(CK_DAO_QUERY_BY_ID),
                daoInsertOne = method(CK_DAO_INSERT_ONE),
                daoInsertList = method(CK_DAO_INSERT_LIST),
                daoUpdateOne = method(CK_DAO_UPDATE_ONE),
                daoUpdateList = method(CK_DAO_UPDATE_LIST),
                daoRemove = method(CK_DAO_REMOVE),
                daoRegisterObserver = method(CK_DAO_REGISTER_OBSERVER),
                devicesManagerGetDevices = method(CK_DEVICES_MANAGER_GET),
                controlCenterWriteNum = method(CK_CONTROL_CENTER_WRITE_NUM),
                pluginGet3 = method(CK_PLUGIN_GET3),
                pluginGet4 = method(CK_PLUGIN_GET4),
                pluginGetAll = method(CK_PLUGIN_GET_ALL),
                kClassQualifiedName = method(CK_KCLASS_QUALIFIED_NAME),
                discoverAdapterOnBind = method(CK_DISCOVER_ADAPTER_BIND),
                discoverAdapterGetItem = method(CK_DISCOVER_ADAPTER_GET_ITEM),
                discoverUiItemStatsField = field(CK_DISCOVER_UI_STATS_FIELD),
                panelResolveProvider = method(CK_PANEL_RESOLVE_PROVIDER),
                panelCheckBtPerms = method(CK_PANEL_CHECK_BT_PERMS),
                panelProviderCreateFragment = method(CK_PANEL_PROVIDER_CREATE_FRAG),
                quickCardBuildDetailUri = method(CK_QUICK_CARD_BUILD_DETAIL_URI),
                clickEventBuildDetailPanel = method(CK_CLICK_EVENT_BUILD_DETAIL_PANEL),
                prefOnCreatePrefs = method(CK_PREF_ON_CREATE_PREFS),
                prefGetPreferenceManager = method(CK_PREF_GET_PREF_MANAGER),
                prefSetPreferenceScreen = method(CK_PREF_SET_PREF_SCREEN),
                prefAttachToHierarchy = method(CK_PREF_ATTACH_TO_HIERARCHY),
                prefGroupAdd = method(CK_PREF_GROUP_ADD),
                prefSetKey = method(CK_PREF_SET_KEY),
                prefGetKey = method(CK_PREF_GET_KEY),
                prefSetTitle = method(CK_PREF_SET_TITLE),
                prefSetSummary = method(CK_PREF_SET_SUMMARY),
                prefSetEnabled = method(CK_PREF_SET_ENABLED),
                prefSetOnChangeListener = method(CK_PREF_SET_ON_CHANGE),
                prefSetOnClickListener = method(CK_PREF_SET_ON_CLICK),
                twoStateSetChecked = method(CK_TWO_STATE_SET_CHECKED),
                couiPrefOnBindViewHolder = method(CK_COUI_PREF_ON_BIND),
                couiDialogSetMessage = method(CK_COUI_DIALOG_SET_MESSAGE),
            )
        }
    }
}

/** Pre-restored reflection handles and host drawable resource IDs used by runtime hooks. */
internal data class MyDevicesHandles(
    val symbols: MyDevicesSymbols,
    val isSupport: Method?,
    val isSupportDetailPanel: Method?,
    val getDeviceApp: Method?,
    val isValidProduct: Method?,
    val whitelistAddListener: Method?,
    val daoQueryDevices: Method?,
    val daoQueryById: Method?,
    val daoInsertOne: Method?,
    val daoInsertList: Method?,
    val daoUpdateOne: Method?,
    val daoUpdateList: Method?,
    val daoRemove: Method?,
    val daoRegisterObserver: Method?,
    val devicesManagerGetDevices: Method?,
    val controlCenterWriteNum: Method?,
    val pluginGet3: Method?,
    val pluginGet4: Method?,
    val pluginGetAll: Method?,
    val kClassQualifiedName: Method?,
    val discoverAdapterOnBind: Method?,
    val discoverAdapterGetItem: Method?,
    val discoverUiItemStatsField: Field?,
    val discoverFlowItemCtor: Constructor<*>?,
    val discoverClickHandled: Any?,
    val discoverHostStartActivity: Method?,
    val discoverHostDismissPanel: Method?,
    val hostAppNameStringId: Int,
    val onWhiteListChanged: Method?,
    val observerOnChanged: Method?,
    val deviceAppCtor: Constructor<*>?,
    val delDeviceMethodNone: Any?,
    val deviceInfoCtor: Constructor<*>?,
    val shortcutCtor: Constructor<*>?,
    val deviceStatusCtor: Constructor<*>?,
    val overviewCardStatusCtor: Constructor<*>?,
    val separateIconResIdsCtor: Constructor<*>?,
    val deviceTypeMap: Map<String, Any>,
    val connectStateMap: Map<String, Any>,
    val sourceTypeDeviceApp: Any?,
    val iDeviceClass: Class<*>?,
    val deviceIdGetter: Method?,
    val devicePkgGetter: Method?,
    val deviceSecondaryTypeGetter: Method?,
    val pluginInterfaces: Map<String, Class<*>>,
    val drawables: Map<String, Int>,
    val detailPanelHandles: DetailPanelHandles? = null,
) {
    val modelsReady: Boolean
        get() = deviceAppCtor != null &&
            delDeviceMethodNone != null &&
            deviceInfoCtor != null &&
            shortcutCtor != null &&
            deviceStatusCtor != null &&
            overviewCardStatusCtor != null &&
            separateIconResIdsCtor != null &&
            deviceTypeMap.size >= 4 &&
            connectStateMap.size >= 4 &&
            sourceTypeDeviceApp != null &&
            iDeviceClass != null &&
            deviceIdGetter != null &&
            devicePkgGetter != null &&
            deviceSecondaryTypeGetter != null &&
            pluginInterfaces.size == REQUIRED_PLUGIN_INTERFACE_COUNT &&
            (drawables["icon_default_device"] ?: 0) != 0

    companion object {
        const val REQUIRED_PLUGIN_INTERFACE_COUNT = 6
    }
}

/** Pre-restored handles required for native COUI PluginPanelHostActivity + PluginBaseFragment detail panel. */
internal data class DetailPanelHandles(
    val panelResolveProvider: Method,
    val panelCheckBtPerms: Method,
    val panelProviderInterface: Class<*>,
    val panelProviderCreateFragment: Method,
    val quickCardBuildDetailUri: Method?,
    val clickEventBuildDetailPanel: Method?,
    val clickEventCtor: Constructor<*>?,
    val clickParamCtor: Constructor<*>?,
    val paramFormatString: Any?,
    val pluginBaseFragmentClass: Class<*>,
    val pluginBaseFragmentCtor: Constructor<*>,
    val pluginFragInitView: Method,
    val pluginFragCreateLinksPref: Method,
    val pluginFragOnRemoveClick: Method,
    val pluginFragOnDestroyView: Method,
    val pluginFragGetStateContainer: Method,
    val pluginFragGetIconView: Method,
    val pluginFragGetLinksContainer: Method,
    val pluginFragGetConnectStripLayout: Method,
    val pluginFragSetConnectStripVisible: Method,
    val pluginFragDismissPanel: Method,
    val fragGetArguments: Method,
    val fragSetArguments: Method,
    val fragGetParentFragment: Method,
    val fragRequireContext: Method,
    val fragRequireActivity: Method,
    val couiPrefFragmentClass: Class<*>,
    val couiPrefFragmentCtor: Constructor<*>,
    val prefOnCreatePrefs: Method,
    val prefOnCreateView: Method,
    val prefGetListView: Method,
    val couiPanelLinearLayoutMgrCtor: Constructor<*>?,
    val rvSetLayoutManager: Method?,
    val rvSetItemAnimator: Method?,
    val prefGetPreferenceManager: Method,
    val prefSetPreferenceScreen: Method,
    val prefScreenCtor: Constructor<*>,
    val prefAttachToHierarchy: Method,
    val prefGroupAdd: Method,
    val prefSetKey: Method,
    val prefGetKey: Method?,
    val prefSetTitle: Method,
    val prefSetSummary: Method,
    val prefSetEnabled: Method,
    val prefSetOnChangeListener: Method,
    val prefChangeListenerInterface: Class<*>,
    val prefChangeListenerMethodName: String,
    val prefSetOnClickListener: Method,
    val prefClickListenerInterface: Class<*>,
    val prefClickListenerMethodName: String,
    val twoStateSetChecked: Method,
    val couiPrefCatCtor: Constructor<*>,
    val couiSwitchPrefCtor: Constructor<*>,
    val couiJumpPrefCtor: Constructor<*>,
    val couiMarkPrefCtor: Constructor<*>,
    val couiPrefCtor: Constructor<*>,
    val couiPrefOnBindViewHolder: Method,
    val rvHolderItemViewField: Field,
    val couiDialogBuilderCtor: Constructor<*>,
    val couiDialogSetTitle: Method,
    val couiDialogSetMessage: Method,
    val couiDialogSetPositiveButton: Method,
    val couiDialogSetNegativeButton: Method,
    val couiDialogShow: Method,
)
