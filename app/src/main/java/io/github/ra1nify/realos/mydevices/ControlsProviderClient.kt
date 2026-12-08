package io.github.ra1nify.realos.mydevices

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.service.controls.Control
import android.service.controls.ControlsProviderService
import android.service.controls.DeviceTypes
import android.service.controls.actions.BooleanAction
import android.service.controls.actions.CommandAction
import android.service.controls.actions.ControlAction
import android.service.controls.actions.FloatAction
import android.service.controls.actions.ModeAction
import android.service.controls.templates.ControlTemplate
import android.service.controls.templates.RangeTemplate
import android.service.controls.templates.StatelessTemplate
import android.service.controls.templates.TemperatureControlTemplate
import android.service.controls.templates.ThumbnailTemplate
import android.service.controls.templates.ToggleRangeTemplate
import android.service.controls.templates.ToggleTemplate
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

data class ControlsProviderApp(
    val packageName: String,
    val appLabel: String,
    val components: List<ComponentName>,
)

data class LoadedControl(
    val componentName: ComponentName,
    val providerPackage: String,
    val control: Control,
    val smartDevice: SmartDevice,
    val structure: String = "",
    val zone: String = "",
)

data class ConsolidatedControlsResult(
    val items: List<LoadedControl>,
    val foldedCount: Int,
)

/**
 * Standard Android ControlsProviderService IPC client using public IBinder/Parcel APIs only
 * (no @hide reflection, safe under strict HiddenApiEnforcementPolicy in third-party app processes).
 */
object ControlsProviderClient {

    private const val TAG = "RealOS-ControlsClient"

    private const val DESC_PROVIDER = "android.service.controls.IControlsProvider"
    private const val DESC_SUBSCRIBER = "android.service.controls.IControlsSubscriber"
    private const val DESC_SUBSCRIPTION = "android.service.controls.IControlsSubscription"
    private const val DESC_ACTION_CALLBACK = "android.service.controls.IControlsActionCallback"

    private const val TX_PROVIDER_LOAD = IBinder.FIRST_CALL_TRANSACTION + 0
    private const val TX_PROVIDER_SUBSCRIBE = IBinder.FIRST_CALL_TRANSACTION + 2
    private const val TX_PROVIDER_ACTION = IBinder.FIRST_CALL_TRANSACTION + 3

    private const val TX_SUBSCRIBER_ON_SUBSCRIBE = IBinder.FIRST_CALL_TRANSACTION + 0
    private const val TX_SUBSCRIBER_ON_NEXT = IBinder.FIRST_CALL_TRANSACTION + 1
    private const val TX_SUBSCRIBER_ON_ERROR = IBinder.FIRST_CALL_TRANSACTION + 2
    private const val TX_SUBSCRIBER_ON_COMPLETE = IBinder.FIRST_CALL_TRANSACTION + 3

    private const val TX_SUBSCRIPTION_REQUEST = IBinder.FIRST_CALL_TRANSACTION + 0
    private const val TX_SUBSCRIPTION_CANCEL = IBinder.FIRST_CALL_TRANSACTION + 1

    private const val TX_ACTION_CALLBACK_ACCEPT = IBinder.FIRST_CALL_TRANSACTION + 0

    private const val EXTRA_CALLBACK_BUNDLE = "CALLBACK_BUNDLE"
    private const val EXTRA_CALLBACK_TOKEN = "CALLBACK_TOKEN"

    private const val KEY_ACTION_TYPE = "key_action_type"
    private const val KEY_TEMPLATE_ID = "key_template_id"
    private const val KEY_NEW_STATE = "key_new_state"
    private const val KEY_NEW_VALUE = "key_new_value"
    private const val KEY_MODE = "key_mode"

    private val PRIMARY_HA_DOMAINS = setOf(
        "climate", "light", "cover", "lock", "fan", "media_player", "vacuum", "humidifier",
    )

    private val appIntents = ConcurrentHashMap<String, PendingIntent>()

    fun queryInstalledProviders(context: Context): List<ControlsProviderApp> {
        val pm = context.packageManager
        val services = runCatching {
            pm.queryIntentServices(
                Intent(ControlsProviderService.SERVICE_CONTROLS),
                PackageManager.MATCH_ALL,
            )
        }.getOrDefault(emptyList())

        val grouped = LinkedHashMap<String, MutableList<ComponentName>>()
        for (ri in services) {
            val si = ri.serviceInfo ?: continue
            if (!si.enabled || !si.exported) continue
            grouped.getOrPut(si.packageName) { mutableListOf() }
                .add(ComponentName(si.packageName, si.name))
        }

        return grouped.map { (pkg, comps) ->
            val label = runCatching {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(appInfo).toString().ifBlank { pkg }
            }.getOrDefault(pkg)
            ControlsProviderApp(
                packageName = pkg,
                appLabel = label,
                components = comps,
            )
        }.sortedBy { it.appLabel.lowercase() }
    }

    fun loadControls(
        context: Context,
        packageName: String,
        timeoutMs: Long = 8_000L,
    ): List<LoadedControl> {
        val provider = queryInstalledProviders(context)
            .firstOrNull { it.packageName == packageName }
            ?: return emptyList()

        val all = ArrayList<LoadedControl>()
        for (comp in provider.components) {
            all.addAll(loadFromComponent(context, comp, timeoutMs))
        }
        return all
    }

    fun subscribeControlsOnce(
        context: Context,
        component: ComponentName,
        controlIds: List<String>,
        timeoutMs: Long = 4_000L,
    ): Pair<Map<String, SmartDevice>, Map<String, SmartRelatedEntity>> {
        if (controlIds.isEmpty()) return emptyMap<String, SmartDevice>() to emptyMap()
        val devices = LinkedHashMap<String, SmartDevice>()
        val related = LinkedHashMap<String, SmartRelatedEntity>()
        val targetSet = controlIds.toHashSet()
        val doneLatch = CountDownLatch(1)
        val subRef = AtomicReference<IBinder?>()

        bindAndRun(context, component, timeoutMs, doneLatch, subRef) { providerBinder ->
            val subscriberBinder = createSubscriberBinder(
                onSubscribe = { subBinder ->
                    subRef.set(subBinder)
                    if (subBinder != null) {
                        transactSubscriptionRequest(subBinder, Long.MAX_VALUE)
                    }
                },
                onNext = { control ->
                    if (control != null) {
                        val mapped = toSmartDevice(component, control)
                        val rel = toRelatedEntity(component, control)
                        cacheAppIntent(mapped.entityId, control)
                        synchronized(devices) {
                            devices[mapped.entityId] = mapped
                            related[rel.entityId] = rel
                            if (devices.size >= targetSet.size) {
                                doneLatch.countDown()
                            }
                        }
                    }
                },
                onError = { err ->
                    Log.w(TAG, "[${component.flattenToShortString()}] subscribe onError: $err")
                    doneLatch.countDown()
                },
                onComplete = { doneLatch.countDown() },
            )
            transactProviderSubscribe(providerBinder, controlIds, subscriberBinder)
        }
        return devices to related
    }

    fun openControlApp(context: Context, virtualEntityId: String): Boolean {
        val parsed = parseControlId(virtualEntityId) ?: return false
        var pending = appIntents[virtualEntityId]
        if (pending == null) {
            subscribeControlsOnce(context, parsed.first, listOf(parsed.second), timeoutMs = 2_000L)
            pending = appIntents[virtualEntityId]
        }
        if (pending != null) {
            val sent = runCatching {
                if (Build.VERSION.SDK_INT >= 34) {
                    // ALLOW_ALWAYS replaces the deprecated START_ALLOWED for the same intent.
                    val opts = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS,
                        )
                    pending.send(context, 0, null, null, null, null, opts.toBundle())
                } else {
                    pending.send()
                }
                true
            }.onFailure {
                Log.w(TAG, "PendingIntent.send failed for $virtualEntityId: ${it.message}")
            }.getOrDefault(false)
            if (sent) return true
        }

        val launch = runCatching {
            context.packageManager.getLaunchIntentForPackage(parsed.first.packageName)
        }.getOrNull() ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launch)
            true
        }.onFailure {
            Log.w(TAG, "Fallback launch failed for ${parsed.first.packageName}: ${it.message}")
        }.getOrDefault(false)
    }

    /**
     * Groups sibling controls (e.g. switch/number/button entities sharing a primary device's
     * object_id prefix in HA Companion) onto their primary [SmartDevice.relatedEntities].
     */
    fun consolidateControls(loaded: List<LoadedControl>): ConsolidatedControlsResult {
        if (loaded.size <= 1) return ConsolidatedControlsResult(loaded, 0)

        val unique = loaded.distinctBy { it.smartDevice.entityId }
        val keysByEntity = HashMap<String, ParsedControlKey>(unique.size)
        for (item in unique) {
            parseHaControlKey(item.control.controlId)?.let { keysByEntity[item.smartDevice.entityId] = it }
        }

        // Longest objectId first so more specific devices match before shorter prefix siblings.
        val primaries = unique.mapNotNull { item ->
            val key = keysByEntity[item.smartDevice.entityId] ?: return@mapNotNull null
            if (key.haDomain !in PRIMARY_HA_DOMAINS) return@mapNotNull null
            item to key
        }.sortedByDescending { it.second.objectId.length }

        if (primaries.isEmpty()) return ConsolidatedControlsResult(unique, 0)

        val childrenByPrimaryId = LinkedHashMap<String, MutableList<LoadedControl>>()
        val foldedIds = HashSet<String>()

        for (candidate in unique) {
            val candId = candidate.smartDevice.entityId
            val candKey = keysByEntity[candId] ?: continue
            val owner = primaries.firstOrNull { (primary, primaryKey) ->
                primary.smartDevice.entityId != candId &&
                    primary.componentName == candidate.componentName &&
                    primaryKey.serverId == candKey.serverId &&
                    (
                        candKey.objectId.startsWith("${primaryKey.objectId}_") ||
                            (candKey.haDomain !in PRIMARY_HA_DOMAINS && candKey.objectId == primaryKey.objectId)
                        )
            } ?: continue
            childrenByPrimaryId.getOrPut(owner.first.smartDevice.entityId) { ArrayList() }.add(candidate)
            foldedIds.add(candId)
        }

        if (foldedIds.isEmpty()) return ConsolidatedControlsResult(unique, 0)

        val consolidated = ArrayList<LoadedControl>(unique.size - foldedIds.size)
        for (item in unique) {
            val id = item.smartDevice.entityId
            if (id in foldedIds) continue
            val children = childrenByPrimaryId[id]
            if (children.isNullOrEmpty()) {
                consolidated.add(item)
            } else {
                val relatedList = children.asSequence()
                    .map { child ->
                        val rel = toRelatedEntity(child.componentName, child.control)
                        rel.copy(name = stripNamePrefix(item.smartDevice.name, rel.name))
                    }
                    .sortedWith(compareBy<SmartRelatedEntity> { it.kind.ordinal }.thenBy { it.name })
                    .take(MyDevicesContract.MAX_RELATED_ENTITIES)
                    .toList()
                consolidated.add(item.copy(smartDevice = item.smartDevice.copy(relatedEntities = relatedList)))
            }
        }
        return ConsolidatedControlsResult(consolidated, foldedIds.size)
    }

    fun performAction(
        context: Context,
        component: ComponentName,
        controlId: String,
        action: ControlAction,
        timeoutMs: Long = 8_000L,
    ): Boolean {
        val doneLatch = CountDownLatch(1)
        val responseCode = AtomicInteger(-1)

        bindAndRun(context, component, timeoutMs, doneLatch, AtomicReference(null)) { providerBinder ->
            val callbackBinder = createActionCallbackBinder { _, resp ->
                responseCode.set(resp)
                doneLatch.countDown()
            }
            transactProviderAction(providerBinder, controlId, buildActionBundle(action), callbackBinder)
        }
        val code = responseCode.get()
        val ok = code == ControlAction.RESPONSE_OK || code == ControlAction.RESPONSE_CHALLENGE_ACK
        if (!ok) {
            Log.w(TAG, "[${component.flattenToShortString()}] performAction($controlId) failed: responseCode=$code")
        }
        return ok
    }

    fun buildControlId(component: ComponentName, controlId: String): String =
        "${MyDevicesContract.CONTROL_ID_PREFIX}${component.flattenToShortString()}|$controlId"

    fun parseControlId(virtualEntityId: String): Pair<ComponentName, String>? {
        if (!virtualEntityId.startsWith(MyDevicesContract.CONTROL_ID_PREFIX)) return null
        val rest = virtualEntityId.removePrefix(MyDevicesContract.CONTROL_ID_PREFIX)
        val sep = rest.indexOf('|')
        if (sep <= 0 || sep >= rest.length - 1) return null
        val comp = ComponentName.unflattenFromString(rest.substring(0, sep)) ?: return null
        val rawId = rest.substring(sep + 1)
        return comp to rawId
    }

    fun toControlAction(device: SmartDevice, action: SmartActionType, value: Double?, mode: String?): ControlAction? {
        val rawId = parseControlId(device.entityId)?.second ?: device.entityId
        val tplId = device.controlTemplateId.ifBlank { rawId }
        return when (action) {
            SmartActionType.TOGGLE -> BooleanAction(tplId, !device.isActive)
            SmartActionType.TURN_ON, SmartActionType.OPEN_COVER -> BooleanAction(tplId, true)
            SmartActionType.TURN_OFF, SmartActionType.CLOSE_COVER -> BooleanAction(tplId, false)
            SmartActionType.UNLOCK -> BooleanAction(tplId, false)
            SmartActionType.LOCK -> BooleanAction(tplId, true)
            SmartActionType.SET_BRIGHTNESS -> FloatAction(tplId, (value ?: 100.0).toFloat().coerceIn(0f, 100f))
            SmartActionType.SET_POSITION -> FloatAction(tplId, (value ?: 100.0).toFloat().coerceIn(0f, 100f))
            SmartActionType.SET_TEMPERATURE -> FloatAction(tplId, (value ?: 22.0).toFloat())
            SmartActionType.SET_NUMBER -> value?.let { FloatAction(tplId, it.toFloat()) }
            SmartActionType.STOP_COVER, SmartActionType.PRESS -> CommandAction(tplId)
            SmartActionType.SELECT_OPTION,
            SmartActionType.SET_COLOR,
            SmartActionType.SET_TEXT -> null
            SmartActionType.SET_HVAC_MODE -> {
                val modeInt = when (mode?.lowercase()) {
                    "heat" -> TemperatureControlTemplate.MODE_HEAT
                    "cool" -> TemperatureControlTemplate.MODE_COOL
                    "heat_cool", "auto" -> TemperatureControlTemplate.MODE_HEAT_COOL
                    "eco" -> TemperatureControlTemplate.MODE_ECO
                    else -> TemperatureControlTemplate.MODE_OFF
                }
                ModeAction(tplId, modeInt)
            }
        }
    }

    fun toControlActionForRelated(
        related: SmartRelatedEntity,
        action: SmartActionType,
        value: Double?,
    ): ControlAction? {
        val rawId = parseControlId(related.entityId)?.second ?: related.entityId
        val tplId = related.controlTemplateId.ifBlank { rawId }
        return when (related.kind) {
            SmartRelatedKind.SWITCH -> when (action) {
                SmartActionType.TURN_ON -> BooleanAction(tplId, true)
                SmartActionType.TURN_OFF -> BooleanAction(tplId, false)
                SmartActionType.TOGGLE -> BooleanAction(tplId, !related.isActive)
                else -> null
            }
            SmartRelatedKind.NUMBER -> when (action) {
                SmartActionType.SET_NUMBER -> value?.let { FloatAction(tplId, it.toFloat()) }
                else -> null
            }
            SmartRelatedKind.BUTTON -> when (action) {
                SmartActionType.PRESS, SmartActionType.TURN_ON -> CommandAction(tplId)
                else -> null
            }
            SmartRelatedKind.SELECT,
            SmartRelatedKind.COLOR,
            SmartRelatedKind.TEXT,
            SmartRelatedKind.SENSOR -> null
        }
    }

    fun toRelatedEntity(component: ComponentName, control: Control): SmartRelatedEntity {
        val tpl = control.controlTemplate
        val status = control.status
        val isOnline = status != Control.STATUS_ERROR &&
            status != Control.STATUS_DISABLED &&
            status != Control.STATUS_NOT_FOUND
        val parsed = parseHaControlKey(control.controlId)
        val haDomain = parsed?.haDomain.orEmpty()

        val kind = when (tpl) {
            is ToggleTemplate, is ToggleRangeTemplate -> SmartRelatedKind.SWITCH
            is RangeTemplate -> SmartRelatedKind.NUMBER
            is StatelessTemplate -> SmartRelatedKind.BUTTON
            else -> SmartRelatedKind.fromHaDomain(haDomain) ?: SmartRelatedKind.SENSOR
        }
        val isActive = when (tpl) {
            is ToggleTemplate -> tpl.isChecked
            is ToggleRangeTemplate -> tpl.isChecked
            else -> isOnline
        }
        val numericValue = if (tpl is RangeTemplate) tpl.currentValue.toDouble() else null
        val minValue = if (tpl is RangeTemplate) tpl.minValue.toDouble() else null
        val maxValue = if (tpl is RangeTemplate) tpl.maxValue.toDouble() else null
        val step = if (tpl is RangeTemplate && tpl.stepValue > 0f) tpl.stepValue.toDouble() else null
        val unit = if (tpl is RangeTemplate) extractRangeUnit(tpl.formatString.toString()) else ""
        val statusText = control.statusText.toString().trim()
        val subtitleText = control.subtitle.toString().trim()
        val stateText = statusText.ifBlank { subtitleText }.ifBlank {
            when (kind) {
                SmartRelatedKind.SWITCH -> if (isActive) "on" else "off"
                SmartRelatedKind.NUMBER -> numericValue?.let { MyDevicesStatusFormatter.formatDecimal(it) }.orEmpty()
                else -> if (isOnline) "ok" else "unavailable"
            }
        }

        return SmartRelatedEntity(
            entityId = buildControlId(component, control.controlId),
            name = control.title.toString().trim().ifEmpty { control.controlId },
            kind = kind,
            haDomain = haDomain.ifEmpty { kind.wireName },
            state = stateText,
            isOnline = isOnline,
            isActive = isActive,
            numericValue = numericValue,
            minValue = minValue,
            maxValue = maxValue,
            step = step,
            unit = unit,
            controlTemplateId = tpl.templateId.orEmpty(),
        )
    }

    fun toSmartDevice(component: ComponentName, control: Control): SmartDevice {
        val domain = mapDomain(control.deviceType, control.controlTemplate)
        val tpl = control.controlTemplate
        var isActive = false
        var isControllable = tpl !is StatelessTemplate && tpl !== ControlTemplate.getNoTemplateObject()
        var brightnessPct: Int? = null
        var targetTemp: Double? = null
        var coverPos: Int? = null
        var minTemp: Double? = null
        var maxTemp: Double? = null
        var hvacMode: String? = null
        var hvacModes: List<String> = emptyList()

        when (tpl) {
            is ToggleTemplate -> {
                isActive = tpl.isChecked
                isControllable = true
            }
            is ToggleRangeTemplate -> {
                isActive = tpl.isChecked
                isControllable = true
                val range = tpl.range
                val pct = normalizePercent(range.currentValue, range.minValue, range.maxValue)
                if (domain == SmartDeviceDomain.LIGHT) {
                    brightnessPct = pct
                } else if (domain == SmartDeviceDomain.COVER) {
                    coverPos = pct
                }
            }
            is RangeTemplate -> {
                val pct = normalizePercent(tpl.currentValue, tpl.minValue, tpl.maxValue)
                isActive = tpl.currentValue > tpl.minValue
                isControllable = true
                if (domain == SmartDeviceDomain.COVER) {
                    coverPos = pct
                } else {
                    brightnessPct = pct
                }
            }
            is TemperatureControlTemplate -> {
                isControllable = true
                val curMode = tpl.currentMode
                isActive = curMode != TemperatureControlTemplate.MODE_OFF
                hvacMode = mapTempModeName(curMode)
                hvacModes = listOf("cool", "heat", "auto", "off")
                val inner = tpl.template
                if (inner is RangeTemplate) {
                    targetTemp = inner.currentValue.toDouble()
                    minTemp = inner.minValue.toDouble()
                    maxTemp = inner.maxValue.toDouble()
                } else if (inner is ToggleRangeTemplate) {
                    isActive = inner.isChecked
                    targetTemp = inner.range.currentValue.toDouble()
                    minTemp = inner.range.minValue.toDouble()
                    maxTemp = inner.range.maxValue.toDouble()
                }
            }
            is StatelessTemplate -> {
                isActive = false
                isControllable = true
            }
            is ThumbnailTemplate -> {
                isActive = tpl.isActive
                isControllable = false
            }
        }

        val status = control.status
        val isOnline = status != Control.STATUS_ERROR &&
            status != Control.STATUS_DISABLED &&
            status != Control.STATUS_NOT_FOUND
        val subtitleText = control.subtitle.toString().trim()
        val statusText = control.statusText.toString().trim()
        val stateText = statusText.ifBlank { hvacMode.orEmpty() }.ifBlank { subtitleText }.ifBlank {
            if (!isOnline) "unavailable" else if (isActive) "on" else "off"
        }

        val structureText = control.structure?.toString()?.trim().orEmpty()
        val rawZone = control.zone?.toString()?.trim().orEmpty()
        val cleanZone = stripStructurePrefix(structureText, rawZone)

        return SmartDevice(
            entityId = buildControlId(component, control.controlId),
            name = control.title.toString().ifBlank { control.controlId },
            domain = domain,
            areaName = cleanZone,
            state = stateText,
            isOnline = isOnline,
            isActive = isActive,
            isControllable = isControllable,
            brightnessPct = brightnessPct,
            targetTemp = targetTemp,
            minTemp = minTemp,
            maxTemp = maxTemp,
            hvacModes = hvacModes,
            coverPosition = coverPos,
            controlTemplateId = tpl.templateId.orEmpty(),
            updatedAtMs = System.currentTimeMillis(),
        )
    }

    private fun loadFromComponent(
        context: Context,
        component: ComponentName,
        timeoutMs: Long,
    ): List<LoadedControl> {
        val loaded = ArrayList<LoadedControl>()
        val doneLatch = CountDownLatch(1)
        val subRef = AtomicReference<IBinder?>()

        bindAndRun(context, component, timeoutMs, doneLatch, subRef) { providerBinder ->
            val subscriberBinder = createSubscriberBinder(
                onSubscribe = { subBinder ->
                    subRef.set(subBinder)
                    if (subBinder != null) {
                        transactSubscriptionRequest(subBinder, Long.MAX_VALUE)
                    }
                },
                onNext = { control ->
                    if (control != null) {
                        val smart = toSmartDevice(component, control)
                        cacheAppIntent(smart.entityId, control)
                        val structureText = control.structure?.toString()?.trim().orEmpty()
                        val cleanZone = stripStructurePrefix(structureText, control.zone?.toString()?.trim().orEmpty())
                        synchronized(loaded) {
                            loaded.add(
                                LoadedControl(
                                    componentName = component,
                                    providerPackage = component.packageName,
                                    control = control,
                                    smartDevice = smart,
                                    structure = structureText,
                                    zone = cleanZone,
                                ),
                            )
                        }
                    }
                },
                onError = { err ->
                    Log.w(TAG, "[${component.flattenToShortString()}] load onError: $err")
                    doneLatch.countDown()
                },
                onComplete = { doneLatch.countDown() },
            )
            transactProviderLoad(providerBinder, subscriberBinder)
        }
        return loaded
    }

    private fun bindAndRun(
        context: Context,
        component: ComponentName,
        timeoutMs: Long,
        doneLatch: CountDownLatch,
        subRef: AtomicReference<IBinder?>,
        onConnected: (IBinder) -> Unit,
    ) {
        val shortName = component.flattenToShortString()
        val connected = AtomicBoolean(false)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                connected.set(true)
                if (service == null) {
                    doneLatch.countDown()
                    return
                }
                runCatching { onConnected(service) }
                    .onFailure {
                        Log.w(TAG, "[$shortName] IPC call failed: ${it.message}", it)
                        doneLatch.countDown()
                    }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                doneLatch.countDown()
            }

            override fun onBindingDied(name: ComponentName?) {
                Log.w(TAG, "[$shortName] onBindingDied")
                doneLatch.countDown()
            }

            override fun onNullBinding(name: ComponentName?) {
                Log.w(TAG, "[$shortName] onNullBinding")
                doneLatch.countDown()
            }
        }

        val bindIntent = Intent(ControlsProviderService.SERVICE_CONTROLS)
            .setComponent(component)
            .putExtra(EXTRA_CALLBACK_BUNDLE, Bundle().apply { putBinder(EXTRA_CALLBACK_TOKEN, Binder()) })

        val bound = runCatching {
            context.bindService(bindIntent, conn, Context.BIND_AUTO_CREATE)
        }.onFailure {
            Log.w(TAG, "[$shortName] bindService failed: ${it.message}")
        }.getOrDefault(false)

        if (!bound) {
            Log.w(TAG, "[$shortName] bindService returned=false")
            runCatching { context.unbindService(conn) }
            return
        }

        val ok = doneLatch.await(timeoutMs, TimeUnit.MILLISECONDS)
        if (!ok) {
            Log.w(TAG, "[$shortName] timed out after ${timeoutMs}ms (connected=${connected.get()})")
        }
        subRef.getAndSet(null)?.let { subBinder ->
            runCatching { transactSubscriptionCancel(subBinder) }
        }
        runCatching { context.unbindService(conn) }
    }

    private fun transactProviderLoad(providerBinder: IBinder, subscriberBinder: IBinder) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(DESC_PROVIDER)
            data.writeStrongBinder(subscriberBinder)
            providerBinder.transact(TX_PROVIDER_LOAD, data, null, IBinder.FLAG_ONEWAY)
        } finally {
            data.recycle()
        }
    }

    private fun transactProviderSubscribe(
        providerBinder: IBinder,
        controlIds: List<String>,
        subscriberBinder: IBinder,
    ) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(DESC_PROVIDER)
            data.writeStringList(controlIds)
            data.writeStrongBinder(subscriberBinder)
            providerBinder.transact(TX_PROVIDER_SUBSCRIBE, data, null, IBinder.FLAG_ONEWAY)
        } finally {
            data.recycle()
        }
    }

    private fun transactProviderAction(
        providerBinder: IBinder,
        controlId: String,
        actionBundle: Bundle,
        callbackBinder: IBinder,
    ) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(DESC_PROVIDER)
            data.writeString(controlId)
            data.writeInt(1)
            data.writeBundle(actionBundle)
            data.writeStrongBinder(callbackBinder)
            providerBinder.transact(TX_PROVIDER_ACTION, data, null, IBinder.FLAG_ONEWAY)
        } finally {
            data.recycle()
        }
    }

    private fun transactSubscriptionRequest(subBinder: IBinder, count: Long) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(DESC_SUBSCRIPTION)
            data.writeLong(count)
            subBinder.transact(TX_SUBSCRIPTION_REQUEST, data, null, IBinder.FLAG_ONEWAY)
        } finally {
            data.recycle()
        }
    }

    private fun transactSubscriptionCancel(subBinder: IBinder) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(DESC_SUBSCRIPTION)
            subBinder.transact(TX_SUBSCRIPTION_CANCEL, data, null, IBinder.FLAG_ONEWAY)
        } finally {
            data.recycle()
        }
    }

    private fun buildActionBundle(action: ControlAction): Bundle = Bundle().apply {
        putInt(KEY_ACTION_TYPE, action.actionType)
        putString(KEY_TEMPLATE_ID, action.templateId)
        when (action) {
            is BooleanAction -> putBoolean(KEY_NEW_STATE, action.newState)
            is FloatAction -> putFloat(KEY_NEW_VALUE, action.newValue)
            is ModeAction -> putInt(KEY_MODE, action.newMode)
        }
    }

    private fun createSubscriberBinder(
        onSubscribe: (IBinder?) -> Unit,
        onNext: (Control?) -> Unit,
        onError: (String?) -> Unit,
        onComplete: () -> Unit,
    ): Binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            when (code) {
                TX_SUBSCRIBER_ON_SUBSCRIBE -> {
                    data.enforceInterface(DESC_SUBSCRIBER)
                    data.readStrongBinder()
                    onSubscribe(data.readStrongBinder())
                    return true
                }
                TX_SUBSCRIBER_ON_NEXT -> {
                    data.enforceInterface(DESC_SUBSCRIBER)
                    data.readStrongBinder()
                    val control = if (data.readInt() != 0) Control.CREATOR.createFromParcel(data) else null
                    onNext(control)
                    return true
                }
                TX_SUBSCRIBER_ON_ERROR -> {
                    data.enforceInterface(DESC_SUBSCRIBER)
                    data.readStrongBinder()
                    onError(data.readString())
                    return true
                }
                TX_SUBSCRIBER_ON_COMPLETE -> {
                    data.enforceInterface(DESC_SUBSCRIBER)
                    data.readStrongBinder()
                    onComplete()
                    return true
                }
                else -> return super.onTransact(code, data, reply, flags)
            }
        }
    }

    private fun createActionCallbackBinder(onAccept: (String?, Int) -> Unit): Binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == TX_ACTION_CALLBACK_ACCEPT) {
                data.enforceInterface(DESC_ACTION_CALLBACK)
                data.readStrongBinder()
                val controlId = data.readString()
                val response = data.readInt()
                onAccept(controlId, response)
                return true
            }
            return super.onTransact(code, data, reply, flags)
        }
    }

    private fun mapDomain(deviceType: Int, template: ControlTemplate): SmartDeviceDomain = when (deviceType) {
        DeviceTypes.TYPE_LIGHT -> SmartDeviceDomain.LIGHT
        DeviceTypes.TYPE_THERMOSTAT, DeviceTypes.TYPE_AC_HEATER, DeviceTypes.TYPE_AC_UNIT -> SmartDeviceDomain.CLIMATE
        DeviceTypes.TYPE_BLINDS, DeviceTypes.TYPE_CURTAIN, DeviceTypes.TYPE_GARAGE,
        DeviceTypes.TYPE_GATE, DeviceTypes.TYPE_SHUTTER, DeviceTypes.TYPE_WINDOW -> SmartDeviceDomain.COVER
        DeviceTypes.TYPE_LOCK -> SmartDeviceDomain.LOCK
        else -> when (template) {
            is TemperatureControlTemplate -> SmartDeviceDomain.CLIMATE
            is ThumbnailTemplate -> SmartDeviceDomain.SENSOR
            else -> SmartDeviceDomain.SWITCH
        }
    }

    private fun mapTempModeName(mode: Int): String = when (mode) {
        TemperatureControlTemplate.MODE_HEAT -> "heat"
        TemperatureControlTemplate.MODE_COOL -> "cool"
        TemperatureControlTemplate.MODE_HEAT_COOL -> "auto"
        TemperatureControlTemplate.MODE_ECO -> "auto"
        else -> "off"
    }

    private fun normalizePercent(value: Float, min: Float, max: Float): Int {
        if (max <= min) return 0
        return (((value - min) / (max - min)) * 100f).toInt().coerceIn(0, 100)
    }

    private fun cacheAppIntent(virtualEntityId: String, control: Control) {
        runCatching { control.appIntent }.getOrNull()?.let { pending ->
            appIntents[virtualEntityId] = pending
        }
    }

    private data class ParsedControlKey(
        val serverId: String,
        val haDomain: String,
        val objectId: String,
    )

    private fun parseHaControlKey(rawControlId: String): ParsedControlKey? {
        val trimmed = rawControlId.trim()
        if (trimmed.isEmpty()) return null
        val firstDot = trimmed.indexOf('.')
        if (firstDot <= 0 || firstDot >= trimmed.length - 1) return null
        val firstPart = trimmed.substring(0, firstDot)
        return if (firstPart.all { it.isDigit() }) {
            val rest = trimmed.substring(firstDot + 1)
            val secondDot = rest.indexOf('.')
            if (secondDot <= 0 || secondDot >= rest.length - 1) return null
            ParsedControlKey(
                serverId = firstPart,
                haDomain = rest.substring(0, secondDot).lowercase(),
                objectId = rest.substring(secondDot + 1).lowercase(),
            )
        } else {
            val domain = firstPart.lowercase()
            if (!domain.all { it.isLetter() || it == '_' }) return null
            ParsedControlKey(
                serverId = "",
                haDomain = domain,
                objectId = trimmed.substring(firstDot + 1).lowercase(),
            )
        }
    }

    private fun stripStructurePrefix(structure: String, zone: String): String {
        if (structure.isEmpty() || zone.isEmpty()) return zone
        if (!zone.startsWith(structure, ignoreCase = true) || zone.length <= structure.length) return zone
        val rest = zone.substring(structure.length).trimStart(' ', ':', '：', '-', '·')
        return rest.ifEmpty { zone }
    }

    private fun stripNamePrefix(primaryName: String, childName: String): String {
        val prefix = primaryName.trim()
        val full = childName.trim()
        if (prefix.isEmpty() || !full.startsWith(prefix, ignoreCase = true) || full.length <= prefix.length) {
            return full
        }
        val rest = full.substring(prefix.length).trimStart(' ', '-', '_', '·', ':', '：')
        return rest.ifEmpty { full }
    }

    private fun extractRangeUnit(formatString: String): String {
        if (formatString.isBlank()) return ""
        val stripped = formatString
            .replace(Regex("%[0-9.]*[dfs]"), "")
            .replace("%%", "%")
            .trim()
        return stripped.take(8)
    }
}
