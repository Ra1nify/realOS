package io.github.ra1nify.realos.mydevices

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** V1 supported Home Assistant domains. */
enum class SmartDeviceDomain(
    val wireName: String,
    val haDomain: String,
) {
    LIGHT("light", "light"),
    SWITCH("switch", "switch"),
    CLIMATE("climate", "climate"),
    COVER("cover", "cover"),
    SENSOR("sensor", "sensor"),
    LOCK("lock", "lock"),
    ;

    val isControllableByDefault: Boolean
        get() = this != SENSOR

    companion object {
        fun fromWire(value: String?): SmartDeviceDomain? =
            entries.firstOrNull { it.wireName.equals(value?.trim(), ignoreCase = true) }

        fun fromEntityId(entityId: String?): SmartDeviceDomain? {
            val prefix = entityId?.substringBefore('.', missingDelimiterValue = "")?.trim()?.lowercase()
                ?: return null
            return entries.firstOrNull { it.haDomain == prefix }
        }
    }
}

/** Control actions supported across V1 Home Assistant entities. */
enum class SmartActionType(val wireName: String) {
    TOGGLE("toggle"),
    TURN_ON("turn_on"),
    TURN_OFF("turn_off"),
    SET_BRIGHTNESS("set_brightness"),
    SET_TEMPERATURE("set_temperature"),
    SET_HVAC_MODE("set_hvac_mode"),
    OPEN_COVER("open_cover"),
    CLOSE_COVER("close_cover"),
    STOP_COVER("stop_cover"),
    SET_POSITION("set_position"),
    LOCK("lock"),
    UNLOCK("unlock"),
    ;

    companion object {
        fun fromWire(value: String?): SmartActionType? =
            entries.firstOrNull { it.wireName.equals(value?.trim(), ignoreCase = true) }
    }
}

enum class HaConnectionStage {
    IDLE,
    CONNECTING,
    CONNECTED,
    AUTH_ERROR,
    CLEARTEXT_BLOCKED,
    NETWORK_ERROR,
}

data class HaConnectionStatus(
    val stage: HaConnectionStage = HaConnectionStage.IDLE,
    val haVersion: String = "",
    val locationName: String = "",
    val message: String = "",
    val updatedAtMs: Long = 0L,
)

/** Protocol-agnostic device snapshot projected to ColorOS Device Space. */
data class SmartDevice(
    val entityId: String,
    val name: String,
    val domain: SmartDeviceDomain,
    val areaName: String = "",
    val state: String,
    val isOnline: Boolean,
    val isActive: Boolean,
    val isControllable: Boolean,
    val brightnessPct: Int? = null,
    val targetTemp: Double? = null,
    val currentTemp: Double? = null,
    val minTemp: Double? = null,
    val maxTemp: Double? = null,
    val hvacModes: List<String> = emptyList(),
    val coverPosition: Int? = null,
    val unit: String = "",
    val deviceClass: String = "",
    val updatedAtMs: Long = 0L,
) {
    val hostDeviceId: String
        get() = MyDevicesContract.VIRTUAL_ID_PREFIX + entityId

    fun withOptimisticAction(action: SmartActionType, value: String? = null, mode: String? = null): SmartDevice {
        if (!isOnline || !isControllable) return this
        val now = System.currentTimeMillis()
        return when (domain) {
            SmartDeviceDomain.LIGHT -> when (action) {
                SmartActionType.TURN_ON -> copy(state = "on", isActive = true, updatedAtMs = now)
                SmartActionType.TURN_OFF -> copy(state = "off", isActive = false, updatedAtMs = now)
                SmartActionType.TOGGLE -> {
                    val nextOn = !isActive
                    copy(state = if (nextOn) "on" else "off", isActive = nextOn, updatedAtMs = now)
                }
                SmartActionType.SET_BRIGHTNESS -> {
                    val pct = value?.toIntOrNull()?.coerceIn(0, 100) ?: brightnessPct ?: 100
                    copy(
                        state = if (pct > 0) "on" else "off",
                        isActive = pct > 0,
                        brightnessPct = pct,
                        updatedAtMs = now,
                    )
                }
                else -> this
            }

            SmartDeviceDomain.SWITCH -> when (action) {
                SmartActionType.TURN_ON -> copy(state = "on", isActive = true, updatedAtMs = now)
                SmartActionType.TURN_OFF -> copy(state = "off", isActive = false, updatedAtMs = now)
                SmartActionType.TOGGLE -> {
                    val nextOn = !isActive
                    copy(state = if (nextOn) "on" else "off", isActive = nextOn, updatedAtMs = now)
                }
                else -> this
            }

            SmartDeviceDomain.CLIMATE -> when (action) {
                SmartActionType.TURN_OFF -> copy(state = "off", isActive = false, updatedAtMs = now)
                SmartActionType.TURN_ON -> {
                    val nextMode = mode?.takeIf { it.isNotBlank() && it != "off" }
                        ?: hvacModes.firstOrNull { it != "off" }
                        ?: "cool"
                    copy(state = nextMode, isActive = true, updatedAtMs = now)
                }
                SmartActionType.TOGGLE -> {
                    if (isActive) {
                        copy(state = "off", isActive = false, updatedAtMs = now)
                    } else {
                        val nextMode = hvacModes.firstOrNull { it != "off" } ?: "cool"
                        copy(state = nextMode, isActive = true, updatedAtMs = now)
                    }
                }
                SmartActionType.SET_TEMPERATURE -> {
                    val temp = value?.toDoubleOrNull() ?: targetTemp
                    copy(targetTemp = temp, updatedAtMs = now)
                }
                SmartActionType.SET_HVAC_MODE -> {
                    val nextMode = mode?.trim()?.takeIf { it.isNotEmpty() } ?: return this
                    copy(state = nextMode, isActive = nextMode != "off", updatedAtMs = now)
                }
                else -> this
            }

            SmartDeviceDomain.COVER -> when (action) {
                SmartActionType.OPEN_COVER, SmartActionType.TURN_ON ->
                    copy(state = "open", isActive = true, coverPosition = 100, updatedAtMs = now)
                SmartActionType.CLOSE_COVER, SmartActionType.TURN_OFF ->
                    copy(state = "closed", isActive = false, coverPosition = 0, updatedAtMs = now)
                SmartActionType.TOGGLE -> {
                    val nextOpen = !isActive
                    copy(
                        state = if (nextOpen) "open" else "closed",
                        isActive = nextOpen,
                        coverPosition = if (nextOpen) 100 else 0,
                        updatedAtMs = now,
                    )
                }
                SmartActionType.SET_POSITION -> {
                    val pos = value?.toIntOrNull()?.coerceIn(0, 100) ?: coverPosition ?: 0
                    copy(
                        state = if (pos > 0) "open" else "closed",
                        isActive = pos > 0,
                        coverPosition = pos,
                        updatedAtMs = now,
                    )
                }
                else -> this
            }

            SmartDeviceDomain.LOCK -> when (action) {
                SmartActionType.LOCK, SmartActionType.TURN_ON ->
                    copy(state = "locked", isActive = false, updatedAtMs = now)
                SmartActionType.UNLOCK, SmartActionType.TURN_OFF ->
                    copy(state = "unlocked", isActive = true, updatedAtMs = now)
                SmartActionType.TOGGLE -> {
                    val nextUnlocked = !isActive
                    copy(
                        state = if (nextUnlocked) "unlocked" else "locked",
                        isActive = nextUnlocked,
                        updatedAtMs = now,
                    )
                }
                else -> this
            }

            SmartDeviceDomain.SENSOR -> this
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put(KEY_ENTITY_ID, entityId)
        put(KEY_NAME, name)
        put(KEY_DOMAIN, domain.wireName)
        put(KEY_AREA_NAME, areaName)
        put(KEY_STATE, state)
        put(KEY_ONLINE, isOnline)
        put(KEY_ACTIVE, isActive)
        put(KEY_CONTROLLABLE, isControllable)
        if (brightnessPct != null) put(KEY_BRIGHTNESS_PCT, brightnessPct)
        if (targetTemp != null) put(KEY_TARGET_TEMP, targetTemp)
        if (currentTemp != null) put(KEY_CURRENT_TEMP, currentTemp)
        if (minTemp != null) put(KEY_MIN_TEMP, minTemp)
        if (maxTemp != null) put(KEY_MAX_TEMP, maxTemp)
        if (hvacModes.isNotEmpty()) put(KEY_HVAC_MODES, JSONArray(hvacModes))
        if (coverPosition != null) put(KEY_COVER_POSITION, coverPosition)
        if (unit.isNotEmpty()) put(KEY_UNIT, unit)
        if (deviceClass.isNotEmpty()) put(KEY_DEVICE_CLASS, deviceClass)
        put(KEY_UPDATED_AT_MS, updatedAtMs)
    }

    companion object {
        private const val KEY_ENTITY_ID = "entity_id"
        private const val KEY_NAME = "name"
        private const val KEY_DOMAIN = "domain"
        private const val KEY_AREA_NAME = "area_name"
        private const val KEY_STATE = "state"
        private const val KEY_ONLINE = "is_online"
        private const val KEY_ACTIVE = "is_active"
        private const val KEY_CONTROLLABLE = "is_controllable"
        private const val KEY_BRIGHTNESS_PCT = "brightness_pct"
        private const val KEY_TARGET_TEMP = "target_temp"
        private const val KEY_CURRENT_TEMP = "current_temp"
        private const val KEY_MIN_TEMP = "min_temp"
        private const val KEY_MAX_TEMP = "max_temp"
        private const val KEY_HVAC_MODES = "hvac_modes"
        private const val KEY_COVER_POSITION = "cover_position"
        private const val KEY_UNIT = "unit"
        private const val KEY_DEVICE_CLASS = "device_class"
        private const val KEY_UPDATED_AT_MS = "updated_at_ms"

        private val OFFLINE_STATES = setOf("unavailable", "unknown", "")

        fun toJsonArray(devices: List<SmartDevice>, maxCount: Int = MyDevicesContract.MAX_AVAILABLE_ENTITIES): String {
            val array = JSONArray()
            val limit = minOf(devices.size, maxCount)
            for (i in 0 until limit) {
                array.put(devices[i].toJson())
            }
            return array.toString()
        }

        fun fromJsonArray(raw: String?, maxCount: Int = MyDevicesContract.MAX_AVAILABLE_ENTITIES): List<SmartDevice> {
            if (raw.isNullOrBlank() || raw.length > MyDevicesContract.MAX_JSON_LENGTH) return emptyList()
            return runCatching {
                val array = JSONArray(raw)
                val limit = minOf(array.length(), maxCount)
                buildList(limit) {
                    val seen = HashSet<String>(limit)
                    for (i in 0 until limit) {
                        val obj = array.optJSONObject(i) ?: continue
                        val device = fromJson(obj) ?: continue
                        if (seen.add(device.entityId)) add(device)
                    }
                }
            }.getOrDefault(emptyList())
        }

        fun fromJson(obj: JSONObject): SmartDevice? {
            val entityId = obj.optString(KEY_ENTITY_ID).trim()
            val domain = SmartDeviceDomain.fromWire(obj.optString(KEY_DOMAIN))
                ?: SmartDeviceDomain.fromEntityId(entityId)
                ?: return null
            if (entityId.isEmpty() || '.' !in entityId) return null

            val modesArray = obj.optJSONArray(KEY_HVAC_MODES)
            val modes = if (modesArray != null) {
                buildList {
                    for (i in 0 until minOf(modesArray.length(), 16)) {
                        modesArray.optString(i).trim().takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
            } else {
                emptyList()
            }

            return SmartDevice(
                entityId = entityId,
                name = obj.optString(KEY_NAME).trim().ifEmpty { entityId },
                domain = domain,
                areaName = obj.optString(KEY_AREA_NAME).trim(),
                state = obj.optString(KEY_STATE).trim(),
                isOnline = obj.optBoolean(KEY_ONLINE, true),
                isActive = obj.optBoolean(KEY_ACTIVE, false),
                isControllable = obj.optBoolean(KEY_CONTROLLABLE, domain.isControllableByDefault),
                brightnessPct = if (obj.has(KEY_BRIGHTNESS_PCT)) obj.optInt(KEY_BRIGHTNESS_PCT).coerceIn(0, 100) else null,
                targetTemp = if (obj.has(KEY_TARGET_TEMP)) obj.optDouble(KEY_TARGET_TEMP).takeIf { it.isFinite() } else null,
                currentTemp = if (obj.has(KEY_CURRENT_TEMP)) obj.optDouble(KEY_CURRENT_TEMP).takeIf { it.isFinite() } else null,
                minTemp = if (obj.has(KEY_MIN_TEMP)) obj.optDouble(KEY_MIN_TEMP).takeIf { it.isFinite() } else null,
                maxTemp = if (obj.has(KEY_MAX_TEMP)) obj.optDouble(KEY_MAX_TEMP).takeIf { it.isFinite() } else null,
                hvacModes = modes,
                coverPosition = if (obj.has(KEY_COVER_POSITION)) obj.optInt(KEY_COVER_POSITION).coerceIn(0, 100) else null,
                unit = obj.optString(KEY_UNIT).trim(),
                deviceClass = obj.optString(KEY_DEVICE_CLASS).trim(),
                updatedAtMs = obj.optLong(KEY_UPDATED_AT_MS, 0L),
            )
        }

        /** Parses a raw Home Assistant state object (`GET /api/states` or `state_changed.new_state`). */
        fun fromHaStateJson(obj: JSONObject, nowMs: Long = System.currentTimeMillis()): SmartDevice? {
            val entityId = obj.optString("entity_id").trim()
            val domain = SmartDeviceDomain.fromEntityId(entityId) ?: return null
            val rawState = obj.optString("state").trim()
            val normalizedState = rawState.lowercase()
            val attrs = obj.optJSONObject("attributes") ?: JSONObject()

            val friendlyName = attrs.optString("friendly_name").trim().ifEmpty { entityId }
            val areaName = attrs.optString("area_name").trim()
                .ifEmpty { attrs.optString("room").trim() }

            val isOnline = normalizedState !in OFFLINE_STATES
            val brightnessPct = when {
                attrs.has("brightness_pct") -> attrs.optInt("brightness_pct").coerceIn(0, 100)
                attrs.has("brightness") -> {
                    val raw = attrs.optInt("brightness").coerceIn(0, 255)
                    ((raw * 100f) / 255f).roundToInt().coerceIn(0, 100)
                }
                else -> null
            }
            val coverPos = when {
                attrs.has("current_position") -> attrs.optInt("current_position").coerceIn(0, 100)
                attrs.has("position") -> attrs.optInt("position").coerceIn(0, 100)
                else -> null
            }

            val isActive = when (domain) {
                SmartDeviceDomain.LIGHT, SmartDeviceDomain.SWITCH -> normalizedState == "on"
                SmartDeviceDomain.CLIMATE -> isOnline && normalizedState != "off"
                SmartDeviceDomain.COVER ->
                    normalizedState == "open" || normalizedState == "opening" || (coverPos ?: 0) > 0
                SmartDeviceDomain.LOCK ->
                    normalizedState == "unlocked" || normalizedState == "unlocking"
                SmartDeviceDomain.SENSOR -> isOnline
            }

            val modesArray = attrs.optJSONArray("hvac_modes")
            val modes = if (modesArray != null) {
                buildList {
                    for (i in 0 until minOf(modesArray.length(), 16)) {
                        modesArray.optString(i).trim().takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
            } else {
                emptyList()
            }

            return SmartDevice(
                entityId = entityId,
                name = friendlyName,
                domain = domain,
                areaName = areaName,
                state = rawState,
                isOnline = isOnline,
                isActive = isActive,
                isControllable = domain.isControllableByDefault,
                brightnessPct = if (domain == SmartDeviceDomain.LIGHT) brightnessPct else null,
                targetTemp = if (domain == SmartDeviceDomain.CLIMATE && attrs.has("temperature")) {
                    attrs.optDouble("temperature").takeIf { it.isFinite() }
                } else {
                    null
                },
                currentTemp = if (domain == SmartDeviceDomain.CLIMATE && attrs.has("current_temperature")) {
                    attrs.optDouble("current_temperature").takeIf { it.isFinite() }
                } else {
                    null
                },
                minTemp = if (domain == SmartDeviceDomain.CLIMATE && attrs.has("min_temp")) {
                    attrs.optDouble("min_temp").takeIf { it.isFinite() }
                } else {
                    null
                },
                maxTemp = if (domain == SmartDeviceDomain.CLIMATE && attrs.has("max_temp")) {
                    attrs.optDouble("max_temp").takeIf { it.isFinite() }
                } else {
                    null
                },
                hvacModes = modes,
                coverPosition = if (domain == SmartDeviceDomain.COVER) coverPos else null,
                unit = attrs.optString("unit_of_measurement").trim(),
                deviceClass = attrs.optString("device_class").trim(),
                updatedAtMs = nowMs,
            )
        }
    }
}
