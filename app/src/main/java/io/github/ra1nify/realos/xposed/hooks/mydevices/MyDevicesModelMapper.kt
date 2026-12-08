package io.github.ra1nify.realos.xposed.hooks.mydevices

import android.content.Context
import android.content.Intent
import io.github.ra1nify.realos.mydevices.MyDevicesContract
import io.github.ra1nify.realos.mydevices.MyDevicesStatusFormatter
import io.github.ra1nify.realos.mydevices.SmartDevice
import io.github.ra1nify.realos.mydevices.SmartDeviceDomain
import io.github.ra1nify.realos.util.ModuleResources
import io.github.ra1nify.realos.util.RealOSLog as Log

/** Maps SmartDevice snapshots into ColorOS DeviceInfo, Shortcut, Status, Icon, and Intent objects. */
internal object MyDevicesModelMapper {

    private const val TAG = "RealOS-MyDevicesMapper"

    private const val VIRTUAL_ID_PREFIX = MyDevicesContract.VIRTUAL_ID_PREFIX
    private const val VIRTUAL_APP_LABEL = MyDevicesContract.VIRTUAL_APP_LABEL
    private const val EXTRA_ENTITY_ID = MyDevicesContract.EXTRA_ENTITY_ID
    private const val EXTRA_HOST_DEVICE_ID = MyDevicesContract.EXTRA_HOST_DEVICE_ID
    private const val EXTRA_DEVICE_JSON = MyDevicesContract.EXTRA_DEVICE_JSON

    private const val SHORTCUT_LAMP_POWER = "power_512_1"
    private const val SHORTCUT_CLIMATE_POWER = "power_1536_1"

    private const val SEC_TYPE_LIGHT = 1001
    private const val SEC_TYPE_SWITCH = 1002
    private const val SEC_TYPE_CLIMATE = 1003
    private const val SEC_TYPE_COVER = 1004
    private const val SEC_TYPE_SENSOR = 1005
    private const val SEC_TYPE_LOCK = 1006

    fun secondaryTypeFor(domain: SmartDeviceDomain): Int = when (domain) {
        SmartDeviceDomain.LIGHT -> SEC_TYPE_LIGHT
        SmartDeviceDomain.SWITCH -> SEC_TYPE_SWITCH
        SmartDeviceDomain.CLIMATE -> SEC_TYPE_CLIMATE
        SmartDeviceDomain.COVER -> SEC_TYPE_COVER
        SmartDeviceDomain.SENSOR -> SEC_TYPE_SENSOR
        SmartDeviceDomain.LOCK -> SEC_TYPE_LOCK
    }

    fun domainForSecondaryType(secondaryType: Int?): SmartDeviceDomain? = when (secondaryType) {
        SEC_TYPE_LIGHT -> SmartDeviceDomain.LIGHT
        SEC_TYPE_SWITCH -> SmartDeviceDomain.SWITCH
        SEC_TYPE_CLIMATE -> SmartDeviceDomain.CLIMATE
        SEC_TYPE_COVER -> SmartDeviceDomain.COVER
        SEC_TYPE_SENSOR -> SmartDeviceDomain.SENSOR
        SEC_TYPE_LOCK -> SmartDeviceDomain.LOCK
        else -> null
    }

    fun createDeviceApp(handles: MyDevicesHandles): Any? {
        val ctor = handles.deviceAppCtor ?: return null
        val none = handles.delDeviceMethodNone ?: return null
        return runCatching {
            ctor.newInstance(
                VIRTUAL_APP_LABEL,
                MyDevicesContract.VIRTUAL_APP_PACKAGE,
                1L,
                0,
                false,
                false,
                java.lang.Boolean.TRUE,
                none,
            )
        }.onFailure {
            Log.w(TAG, "failed to create DeviceApp: ${it.message}")
        }.getOrNull()
    }

    fun toDeviceInfo(
        context: Context,
        handles: MyDevicesHandles,
        device: SmartDevice,
    ): Any? {
        val ctor = handles.deviceInfoCtor ?: return null
        val shortcutCtor = handles.shortcutCtor ?: return null
        val sourceType = handles.sourceTypeDeviceApp ?: return null

        val statusText = formatStatus(context, device)
        val iconUri = MyDevicesContract.buildIconUriString(
            domainWire = device.domain.wireName,
            active = device.isActive,
            online = device.isOnline,
        )

        val deviceTypeEnum = when (device.domain) {
            SmartDeviceDomain.LIGHT -> handles.deviceTypeMap["LAMP"]
            SmartDeviceDomain.CLIMATE -> handles.deviceTypeMap["AIR_CONDITIONER"]
            else -> handles.deviceTypeMap["OTHER"]
        } ?: handles.deviceTypeMap["OTHER"]

        val connectStateEnum = if (device.isOnline) {
            handles.connectStateMap["CONNECTED"] ?: handles.connectStateMap["ON_LINE"]
        } else {
            handles.connectStateMap["DISCONNECTED"] ?: handles.connectStateMap["OFF_LINE"]
        }

        val shortcutKey = when (device.domain) {
            SmartDeviceDomain.LIGHT -> SHORTCUT_LAMP_POWER
            SmartDeviceDomain.CLIMATE -> SHORTCUT_CLIMATE_POWER
            else -> null
        }

        val shortcuts: List<Any> = if (shortcutKey != null) {
            runCatching {
                val sc = shortcutCtor.newInstance(
                    shortcutKey,
                    statusText,
                    iconUri,
                    iconUri,
                    "toggle",
                    "",
                    true,
                    0,
                    0,
                    null,
                    if (device.isActive) 1 else 0,
                    null,
                    null,
                )
                listOf(sc)
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val categoryCode = when (device.domain) {
            SmartDeviceDomain.LIGHT -> "light"
            SmartDeviceDomain.CLIMATE -> "airconditioning"
            else -> "other"
        }

        return runCatching {
            ctor.newInstance(
                VIRTUAL_ID_PREFIX + device.entityId,
                device.name.ifBlank { device.entityId },
                iconUri,
                iconUri,
                "ha-${device.domain.wireName}",
                "ha-${device.domain.wireName}",
                null,
                null,
                "ha-${device.domain.wireName}",
                categoryCode,
                device.isOnline,
                true,
                connectStateEnum,
                device.updatedAtMs,
                device.updatedAtMs,
                false,
                statusText,
                MyDevicesContract.VIRTUAL_APP_PACKAGE,
                null,
                null,
                VIRTUAL_APP_LABEL,
                device.areaName.ifBlank { null },
                null,
                null,
                1,
                null,
                null,
                null,
                shortcuts,
                null,
                null,
                0,
                0,
                0,
                false,
                0,
                deviceTypeEnum,
                sourceType,
                null,
                Integer.valueOf(secondaryTypeFor(device.domain)),
                null,
                false,
                false,
            )
        }.onFailure {
            Log.w(TAG, "failed to create DeviceInfo for ${device.entityId}: ${it.message}")
        }.getOrNull()
    }

    fun formatStatus(context: Context?, device: SmartDevice): String {
        val res = context?.let { runCatching { ModuleResources.get(it) }.getOrNull() }
        return MyDevicesStatusFormatter.formatStatus(res, device)
    }

    fun createDeviceStatus(
        context: Context?,
        handles: MyDevicesHandles,
        device: SmartDevice?,
    ): Any? {
        val ctor = handles.deviceStatusCtor ?: return null
        val main = if (device != null) formatStatus(context, device) else VIRTUAL_APP_LABEL
        val sub = device?.areaName?.takeIf { it.isNotBlank() }
        return runCatching {
            ctor.newInstance(main, sub, null, null)
        }.getOrNull()
    }

    fun createOverviewCardStatus(
        context: Context?,
        handles: MyDevicesHandles,
        device: SmartDevice?,
    ): Any? {
        val ctor = handles.overviewCardStatusCtor ?: return null
        val main = if (device != null) formatStatus(context, device) else VIRTUAL_APP_LABEL
        val sub = device?.areaName?.takeIf { it.isNotBlank() }
        return runCatching {
            ctor.newInstance(main, sub, false, emptyList<Any>(), null, null)
        }.getOrNull()
    }

    fun drawableForDomain(
        handles: MyDevicesHandles,
        domain: SmartDeviceDomain?,
        active: Boolean,
    ): Int {
        val map = handles.drawables
        val fallback = map["icon_default_device"] ?: 0
        return when (domain) {
            SmartDeviceDomain.LIGHT ->
                (if (active) map["icon_lamp_on"] else map["icon_lamp"]) ?: map["icon_lamp"] ?: fallback

            SmartDeviceDomain.CLIMATE ->
                (if (active) map["icon_air_conditioner_blue"] else map["icon_air_conditioner"])
                    ?: map["icon_air_conditioner"] ?: fallback

            else -> fallback
        }
    }

    fun createSeparateIconResIds(
        handles: MyDevicesHandles,
        device: SmartDevice?,
    ): Any? {
        val ctor = handles.separateIconResIdsCtor ?: return null
        val defaultSep = handles.drawables["icon_separate_default"] ?: handles.drawables["icon_default_device"] ?: 0
        val inUse = when (device?.domain) {
            SmartDeviceDomain.LIGHT, SmartDeviceDomain.CLIMATE -> drawableForDomain(handles, device.domain, active = true)
            else -> defaultSep
        }
        val notInUse = when (device?.domain) {
            SmartDeviceDomain.LIGHT, SmartDeviceDomain.CLIMATE -> drawableForDomain(handles, device.domain, active = false)
            else -> defaultSep
        }
        val current = if (device?.isActive == true) inUse else notInUse
        return runCatching {
            ctor.newInstance(current, current, inUse, notInUse, inUse, notInUse)
        }.getOrNull()
    }

    fun extractDeviceId(handles: MyDevicesHandles, iDevice: Any?): String? {
        if (iDevice == null) return null
        val cls = handles.iDeviceClass ?: return null
        if (!cls.isInstance(iDevice)) return null
        return runCatching { handles.deviceIdGetter?.invoke(iDevice) as? String }.getOrNull()
    }

    fun extractPackageName(handles: MyDevicesHandles, iDevice: Any?): String? {
        if (iDevice == null) return null
        val cls = handles.iDeviceClass ?: return null
        if (!cls.isInstance(iDevice)) return null
        return runCatching { handles.devicePkgGetter?.invoke(iDevice) as? String }.getOrNull()
    }

    fun extractSecondaryType(handles: MyDevicesHandles, iDevice: Any?): Int? {
        if (iDevice == null) return null
        val cls = handles.iDeviceClass ?: return null
        if (!cls.isInstance(iDevice)) return null
        return runCatching { handles.deviceSecondaryTypeGetter?.invoke(iDevice) as? Int }.getOrNull()
    }

    fun extractEntityId(handles: MyDevicesHandles, iDevice: Any?): String? {
        val raw = extractDeviceId(handles, iDevice) ?: return null
        return if (raw.startsWith(VIRTUAL_ID_PREFIX)) raw.removePrefix(VIRTUAL_ID_PREFIX) else null
    }

    fun isVirtualDevice(handles: MyDevicesHandles, iDevice: Any?): Boolean {
        val id = extractDeviceId(handles, iDevice)
        if (id != null && id.startsWith(VIRTUAL_ID_PREFIX)) return true
        return extractPackageName(handles, iDevice) == MyDevicesContract.VIRTUAL_APP_PACKAGE
    }

    fun buildHostDetailPanelIntent(
        handles: MyDevicesHandles,
        entityId: String,
        device: SmartDevice?,
    ): Intent {
        val displayName = device?.name?.takeIf { it.isNotBlank() } ?: entityId
        val iconRes = drawableForDomain(handles, device?.domain, device?.isActive == true)
        return Intent(MyDevicesContract.ACTION_HOST_DETAIL_PANEL).apply {
            setPackage(MyDevicesContract.MY_DEVICES_PACKAGE)
            putExtra(EXTRA_HOST_DEVICE_ID, VIRTUAL_ID_PREFIX + entityId)
            putExtra(EXTRA_ENTITY_ID, entityId)
            putExtra(MyDevicesContract.EXTRA_HOST_DEVICE_TYPE, MyDevicesContract.HA_DETAIL_DEVICE_TYPE)
            putExtra(MyDevicesContract.EXTRA_HOST_PLUGIN_DEVICE_TYPE, MyDevicesContract.HA_DETAIL_DEVICE_TYPE)
            putExtra(MyDevicesContract.EXTRA_HOST_DEVICE_TITLE, displayName)
            putExtra(MyDevicesContract.EXTRA_HOST_PLUGIN_DEVICE_NAME, displayName)
            if (iconRes != 0) {
                putExtra(MyDevicesContract.EXTRA_HOST_PLUGIN_DEVICE_ICON_RES, iconRes)
            }
            if (device != null) {
                putExtra(EXTRA_DEVICE_JSON, device.toJson().toString())
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
    }
}
