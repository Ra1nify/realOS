package io.github.ra1nify.realos.mydevices

import android.net.Uri
import io.github.ra1nify.realos.BuildConfig
import io.github.ra1nify.realos.xposed.loader.SpecPackages

/**
 * Constants shared between app-side Home Assistant components and the com.heytap.mydevices hook layer.
 */
object MyDevicesContract {

    const val MY_DEVICES_PACKAGE = SpecPackages.MY_DEVICES
    const val HOME_ASSISTANT_PACKAGE = SpecPackages.HOME_ASSISTANT
    const val PROCESS_CORE = MY_DEVICES_PACKAGE
    const val PROCESS_CARDS = "$MY_DEVICES_PACKAGE:cards"

    const val AUTHORITY_SUFFIX = "mydevices"
    val PROVIDER_AUTHORITY: String = "${BuildConfig.APPLICATION_ID}.$AUTHORITY_SUFFIX"

    const val PATH_SNAPSHOT = "snapshot"
    const val PATH_ICON = "icon"
    val SNAPSHOT_URI: Uri = Uri.parse("content://$PROVIDER_AUTHORITY/$PATH_SNAPSHOT")

    fun buildIconUriString(domainWire: String, active: Boolean, online: Boolean): String {
        val stateSegment = when {
            !online -> "offline"
            active -> "on"
            else -> "off"
        }
        return "content://$PROVIDER_AUTHORITY/$PATH_ICON/${domainWire.lowercase()}/$stateSegment"
    }

    /** Remote preferences group storing non-sensitive master enable switches. */
    const val REMOTE_PREFS = "mydevices_config"
    const val KEY_ENABLED = "mydevices_ha_enabled"
    const val KEY_SYSTEM_CONTROLS_ENABLED = "mydevices_system_controls_enabled"
    const val KEY_SYSTEM_HANS_BYPASS_ENABLED = "mydevices_system_hans_bypass_enabled"
    const val KEY_HA_SENSOR_SYNC_ENABLED = "mydevices_ha_sensor_sync_enabled"

    /** Module-private preferences holding selected controls and cached snapshot. */
    const val LOCAL_PREFS = "mydevices_ha_local"
    const val KEY_SELECTED_CONTROLS_JSON = "selected_controls_json"
    const val KEY_CACHED_SNAPSHOT_JSON = "cached_snapshot_json"
    const val KEY_HA_CONTEXT_JSON = "ha_context_json"

    const val METHOD_GET_SNAPSHOT = "get_snapshot"
    const val METHOD_EXECUTE_ACTION = "execute_action"
    const val METHOD_UNSELECT_DEVICE = "unselect_device"
    const val METHOD_OPEN_SOURCE_APP = "open_source_app"
    const val METHOD_SYNC_HA_CONTEXT = "sync_ha_context"
    const val METHOD_REFRESH_HA_SENSORS = "refresh_ha_sensors"

    const val EXTRA_ENABLED = "enabled"
    const val EXTRA_SNAPSHOT_JSON = "snapshot_json"
    const val EXTRA_UPDATED_AT_MS = "updated_at_ms"
    const val EXTRA_OK = "ok"
    const val EXTRA_ERROR = "error"
    const val EXTRA_ENTITY_ID = "entity_id"
    const val EXTRA_ACTION = "action"
    const val EXTRA_VALUE = "value"
    const val EXTRA_MODE = "mode"
    const val EXTRA_CALLER_SOURCE = "source"
    const val EXTRA_HA_CONTEXT_JSON = "ha_context_json"
    const val EXTRA_HA_DEVICE_ID = "ha_device_id"
    const val EXTRA_HA_SERVER_ID = "ha_server_id"
    const val EXTRA_HA_DOMAIN = "ha_domain"
    const val EXTRA_HA_SERVICE = "ha_service"
    const val EXTRA_HA_ENTITY_ID = "ha_entity_id"
    const val EXTRA_HA_OPTION = "ha_option"
    const val EXTRA_HA_DATA_JSON = "ha_data_json"
    const val ACTION_REFRESH_HA_SENSORS = "io.github.ra1nify.realos.mydevices.ACTION_REFRESH_HA_SENSORS"
    const val ACTION_CALL_HA_SERVICE = "io.github.ra1nify.realos.mydevices.ACTION_CALL_HA_SERVICE"

    const val VIRTUAL_ID_PREFIX = "ha:"
    const val CONTROL_ID_PREFIX = "ctrl:"
    val VIRTUAL_APP_PACKAGE: String = BuildConfig.APPLICATION_ID
    const val VIRTUAL_APP_LABEL = "Home Assistant"

    const val ACTION_CONTROLS_PICKER = "io.github.ra1nify.realos.mydevices.ACTION_CONTROLS_PICKER"
    const val ACTION_DEVICE_PANEL = "io.github.ra1nify.realos.mydevices.ACTION_DEVICE_PANEL"
    const val ACTION_DEVICE_SUBPAGE = "io.github.ra1nify.realos.mydevices.ACTION_DEVICE_SUBPAGE"
    const val EXTRA_SUBPAGE_TYPE = "subpage_type"
    const val EXTRA_SUB_ENTITY_ID = "sub_entity_id"
    const val SUBPAGE_SENSORS = "sensors"
    const val SUBPAGE_COLOR = "color"
    const val EXTRA_PROVIDER_PACKAGE = "provider_package"
    const val EXTRA_PROVIDER_LABEL = "provider_label"
    const val ACTION_HOST_DETAIL_PANEL = "com.oplus.mydevices.ACTION_DEVICE_DETAILED_PANEL"
    const val HA_DETAIL_DEVICE_TYPE = "realos_ha_panel"
    const val EXTRA_HOST_DEVICE_ID = "device_id"
    const val EXTRA_HOST_DEVICE_TYPE = "device_type"
    const val EXTRA_HOST_PLUGIN_DEVICE_TYPE = "plugin_panel_device_type"
    const val EXTRA_HOST_DEVICE_TITLE = "device_title"
    const val EXTRA_HOST_PLUGIN_DEVICE_NAME = "plugin_device_name"
    const val EXTRA_HOST_PLUGIN_DEVICE_ICON_RES = "plugin_device_icon_res"
    const val EXTRA_DEVICE_JSON = "device_json"

    const val HA_DISCOVER_PRIORITY = 9001
    const val CONTROLS_DISCOVER_STATS_PREFIX = "controls_provider:"

    const val MAX_SELECTED_ENTITIES = 64
    const val MAX_AVAILABLE_ENTITIES = 256
    const val MAX_RELATED_ENTITIES = 24
    const val MAX_JSON_LENGTH = 512 * 1024

    val TRUSTED_CALLER_PACKAGES: Set<String> =
        SpecPackages.MY_DEVICES_VARIANTS + SpecPackages.HOME_ASSISTANT_VARIANTS
}
