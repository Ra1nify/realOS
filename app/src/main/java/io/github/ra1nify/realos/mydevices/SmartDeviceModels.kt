package io.github.ra1nify.realos.mydevices

import org.json.JSONArray
import org.json.JSONObject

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
    SET_NUMBER("set_number"),
    SELECT_OPTION("select_option"),
    SET_COLOR("set_color"),
    SET_TEXT("set_text"),
    PRESS("press"),
    ;

    companion object {
        fun fromWire(value: String?): SmartActionType? =
            entries.firstOrNull { it.wireName.equals(value?.trim(), ignoreCase = true) }
    }
}

/** Control/display category for sibling controls aggregated under a primary [SmartDevice]. */
enum class SmartRelatedKind(val wireName: String) {
    SWITCH("switch"),
    NUMBER("number"),
    SELECT("select"),
    BUTTON("button"),
    COLOR("color"),
    TEXT("text"),
    SENSOR("sensor"),
    ;

    val isControllable: Boolean
        get() = this != SENSOR

    companion object {
        fun fromWire(value: String?): SmartRelatedKind? =
            entries.firstOrNull { it.wireName.equals(value?.trim(), ignoreCase = true) }

        fun fromHaDomain(haDomain: String): SmartRelatedKind? = when (haDomain.trim().lowercase()) {
            "switch", "light", "fan", "input_boolean" -> SWITCH
            "number", "input_number" -> NUMBER
            "select", "input_select" -> SELECT
            "button", "input_button", "scene", "script" -> BUTTON
            "text", "input_text" -> TEXT
            "sensor", "binary_sensor" -> SENSOR
            else -> null
        }
    }
}

/** Sibling entity belonging to the same HA physical device as a primary [SmartDevice]. */
data class SmartRelatedEntity(
    val entityId: String,
    val name: String,
    val kind: SmartRelatedKind,
    val haDomain: String,
    val state: String,
    val isOnline: Boolean,
    val isActive: Boolean,
    val numericValue: Double? = null,
    val minValue: Double? = null,
    val maxValue: Double? = null,
    val step: Double? = null,
    val options: List<String> = emptyList(),
    val unit: String = "",
    val deviceClass: String = "",
    val controlTemplateId: String = "",
    val entityCategory: String = "",
    val multiSelect: Boolean = false,
    val haSynced: Boolean = false,
    val haTargetEntityId: String = "",
    val serviceDomain: String = "",
    val serviceName: String = "",
    val serviceParam: String = "",
) {
    fun selectedOptions(): Set<String> {
        if (!multiSelect) {
            return state.trim().takeIf { it.isNotEmpty() }?.let(::setOf).orEmpty()
        }
        return state.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toCollection(LinkedHashSet())
    }

    fun withOptimisticAction(
        action: SmartActionType,
        value: String? = null,
        mode: String? = null,
    ): SmartRelatedEntity {
        if (!isOnline || !kind.isControllable) return this
        return when (kind) {
            SmartRelatedKind.SWITCH -> when (action) {
                SmartActionType.TURN_ON -> copy(state = "on", isActive = true)
                SmartActionType.TURN_OFF -> copy(state = "off", isActive = false)
                SmartActionType.TOGGLE -> copy(state = if (isActive) "off" else "on", isActive = !isActive)
                else -> this
            }
            SmartRelatedKind.NUMBER -> when (action) {
                SmartActionType.SET_NUMBER -> {
                    val parsed = value?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return this
                    copy(state = MyDevicesStatusFormatter.formatDecimal(parsed), numericValue = parsed)
                }
                else -> this
            }
            SmartRelatedKind.SELECT -> when (action) {
                SmartActionType.SELECT_OPTION -> {
                    val nextOpt = mode?.trim()?.takeIf { it.isNotEmpty() } ?: return this
                    if (!multiSelect) {
                        copy(state = nextOpt)
                    } else {
                        val current = selectedOptions().toMutableSet()
                        val existingMatch = current.firstOrNull { it.equals(nextOpt, ignoreCase = true) }
                        if (existingMatch != null) {
                            current.remove(existingMatch)
                        } else {
                            current.add(nextOpt)
                        }
                        val ordered = if (options.isNotEmpty()) {
                            options.filter { opt -> current.any { it.equals(opt, ignoreCase = true) } } +
                                current.filter { sel -> options.none { it.equals(sel, ignoreCase = true) } }
                        } else {
                            current.toList()
                        }
                        copy(state = ordered.joinToString(", "))
                    }
                }
                else -> this
            }
            SmartRelatedKind.COLOR -> when (action) {
                SmartActionType.SET_COLOR -> {
                    val hex = normalizeHexColor(value) ?: return this
                    copy(state = hex, isActive = true)
                }
                else -> this
            }
            SmartRelatedKind.TEXT -> when (action) {
                SmartActionType.SET_TEXT -> {
                    val nextText = value?.trim() ?: return this
                    copy(state = nextText, isActive = nextText.isNotEmpty())
                }
                else -> this
            }
            SmartRelatedKind.BUTTON, SmartRelatedKind.SENSOR -> this
        }
    }

    private fun normalizeHexColor(raw: String?): String? {
        val cleaned = raw?.trim()?.removePrefix("#").orEmpty()
        if (cleaned.length != 6) return null
        val rgb = cleaned.toIntOrNull(16) ?: return null
        return String.format("#%06X", rgb and 0xFFFFFF)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put(KEY_ENTITY_ID, entityId)
        put(KEY_NAME, name)
        put(KEY_KIND, kind.wireName)
        put(KEY_HA_DOMAIN, haDomain)
        put(KEY_STATE, state)
        put(KEY_ONLINE, isOnline)
        put(KEY_ACTIVE, isActive)
        if (numericValue != null) put(KEY_NUMERIC_VALUE, numericValue)
        if (minValue != null) put(KEY_MIN_VALUE, minValue)
        if (maxValue != null) put(KEY_MAX_VALUE, maxValue)
        if (step != null) put(KEY_STEP, step)
        if (options.isNotEmpty()) put(KEY_OPTIONS, JSONArray(options))
        if (unit.isNotEmpty()) put(KEY_UNIT, unit)
        if (deviceClass.isNotEmpty()) put(KEY_DEVICE_CLASS, deviceClass)
        if (controlTemplateId.isNotEmpty()) put(KEY_CONTROL_TEMPLATE_ID, controlTemplateId)
        if (entityCategory.isNotEmpty()) put(KEY_ENTITY_CATEGORY, entityCategory)
        if (multiSelect) put(KEY_MULTI_SELECT, true)
        if (haSynced) put(KEY_HA_SYNCED, true)
        if (haTargetEntityId.isNotEmpty()) put(KEY_HA_TARGET_ENTITY_ID, haTargetEntityId)
        if (serviceDomain.isNotEmpty()) put(KEY_SERVICE_DOMAIN, serviceDomain)
        if (serviceName.isNotEmpty()) put(KEY_SERVICE_NAME, serviceName)
        if (serviceParam.isNotEmpty()) put(KEY_SERVICE_PARAM, serviceParam)
    }

    companion object {
        private const val KEY_ENTITY_ID = "entity_id"
        private const val KEY_NAME = "name"
        private const val KEY_KIND = "kind"
        private const val KEY_HA_DOMAIN = "ha_domain"
        private const val KEY_STATE = "state"
        private const val KEY_ONLINE = "is_online"
        private const val KEY_ACTIVE = "is_active"
        private const val KEY_NUMERIC_VALUE = "numeric_value"
        private const val KEY_MIN_VALUE = "min_value"
        private const val KEY_MAX_VALUE = "max_value"
        private const val KEY_STEP = "step"
        private const val KEY_OPTIONS = "options"
        private const val KEY_UNIT = "unit"
        private const val KEY_DEVICE_CLASS = "device_class"
        private const val KEY_CONTROL_TEMPLATE_ID = "control_template_id"
        private const val KEY_ENTITY_CATEGORY = "entity_category"
        private const val KEY_MULTI_SELECT = "multi_select"
        private const val KEY_HA_SYNCED = "ha_synced"
        private const val KEY_HA_TARGET_ENTITY_ID = "ha_target_entity_id"
        private const val KEY_SERVICE_DOMAIN = "service_domain"
        private const val KEY_SERVICE_NAME = "service_name"
        private const val KEY_SERVICE_PARAM = "service_param"

        fun fromJson(obj: JSONObject): SmartRelatedEntity? {
            val entityId = obj.optString(KEY_ENTITY_ID).trim()
            if (entityId.isEmpty() || '.' !in entityId) return null
            val haDomain = obj.optString(KEY_HA_DOMAIN).trim().ifEmpty {
                entityId.substringBefore('.').lowercase()
            }
            val kind = SmartRelatedKind.fromWire(obj.optString(KEY_KIND))
                ?: SmartRelatedKind.fromHaDomain(haDomain)
                ?: return null
            val optsArray = obj.optJSONArray(KEY_OPTIONS)
            val opts = if (optsArray != null) {
                buildList {
                    for (i in 0 until minOf(optsArray.length(), 24)) {
                        optsArray.optString(i).trim().takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
            } else {
                emptyList()
            }
            return SmartRelatedEntity(
                entityId = entityId,
                name = obj.optString(KEY_NAME).trim().ifEmpty { entityId },
                kind = kind,
                haDomain = haDomain,
                state = obj.optString(KEY_STATE).trim(),
                isOnline = obj.optBoolean(KEY_ONLINE, true),
                isActive = obj.optBoolean(KEY_ACTIVE, false),
                numericValue = if (obj.has(KEY_NUMERIC_VALUE)) obj.optDouble(KEY_NUMERIC_VALUE).takeIf { it.isFinite() } else null,
                minValue = if (obj.has(KEY_MIN_VALUE)) obj.optDouble(KEY_MIN_VALUE).takeIf { it.isFinite() } else null,
                maxValue = if (obj.has(KEY_MAX_VALUE)) obj.optDouble(KEY_MAX_VALUE).takeIf { it.isFinite() } else null,
                step = if (obj.has(KEY_STEP)) obj.optDouble(KEY_STEP).takeIf { it.isFinite() } else null,
                options = opts,
                unit = obj.optString(KEY_UNIT).trim(),
                deviceClass = obj.optString(KEY_DEVICE_CLASS).trim(),
                controlTemplateId = obj.optString(KEY_CONTROL_TEMPLATE_ID).trim(),
                entityCategory = obj.optString(KEY_ENTITY_CATEGORY).trim(),
                multiSelect = obj.optBoolean(KEY_MULTI_SELECT, false),
                haSynced = obj.optBoolean(KEY_HA_SYNCED, false),
                haTargetEntityId = obj.optString(KEY_HA_TARGET_ENTITY_ID).trim(),
                serviceDomain = obj.optString(KEY_SERVICE_DOMAIN).trim(),
                serviceName = obj.optString(KEY_SERVICE_NAME).trim(),
                serviceParam = obj.optString(KEY_SERVICE_PARAM).trim(),
            )
        }
    }
}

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
    val controlTemplateId: String = "",
    val haDeviceId: String = "",
    val relatedEntities: List<SmartRelatedEntity> = emptyList(),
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
        if (controlTemplateId.isNotEmpty()) put(KEY_CONTROL_TEMPLATE_ID, controlTemplateId)
        if (haDeviceId.isNotEmpty()) put(KEY_HA_DEVICE_ID, haDeviceId)
        if (relatedEntities.isNotEmpty()) {
            val arr = JSONArray()
            relatedEntities.take(MyDevicesContract.MAX_RELATED_ENTITIES).forEach { arr.put(it.toJson()) }
            put(KEY_RELATED_ENTITIES, arr)
        }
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
        private const val KEY_CONTROL_TEMPLATE_ID = "control_template_id"
        private const val KEY_ENTITY_CATEGORY = "entity_category"
        private const val KEY_MULTI_SELECT = "multi_select"
        private const val KEY_HA_SYNCED = "ha_synced"
        private const val KEY_HA_TARGET_ENTITY_ID = "ha_target_entity_id"
        private const val KEY_SERVICE_DOMAIN = "service_domain"
        private const val KEY_SERVICE_NAME = "service_name"
        private const val KEY_SERVICE_PARAM = "service_param"
        private const val KEY_HA_DEVICE_ID = "ha_device_id"
        private const val KEY_RELATED_ENTITIES = "related_entities"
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

            val relatedArray = obj.optJSONArray(KEY_RELATED_ENTITIES)
            val related = if (relatedArray != null) {
                buildList {
                    val limit = minOf(relatedArray.length(), MyDevicesContract.MAX_RELATED_ENTITIES)
                    for (i in 0 until limit) {
                        val relObj = relatedArray.optJSONObject(i) ?: continue
                        SmartRelatedEntity.fromJson(relObj)?.let(::add)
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
                controlTemplateId = obj.optString(KEY_CONTROL_TEMPLATE_ID).trim(),
                haDeviceId = obj.optString(KEY_HA_DEVICE_ID).trim(),
                relatedEntities = related,
                updatedAtMs = obj.optLong(KEY_UPDATED_AT_MS, 0L),
            )
        }
    }
}
