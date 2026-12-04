package io.github.ra1nify.realos.mydevices

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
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
import java.lang.reflect.Proxy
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
)

/**
 * Standard Android ControlsProviderService IPC client.
 * Requires system_server BIND_CONTROLS & startup bypass when called from non-SystemUI processes.
 */
object ControlsProviderClient {

    private const val TAG = "RealOS-ControlsClient"

    private const val ICONTROLS_PROVIDER_STUB = "android.service.controls.IControlsProvider\$Stub"
    private const val ICONTROLS_SUBSCRIBER = "android.service.controls.IControlsSubscriber"
    private const val ICONTROLS_SUBSCRIBER_STUB = "android.service.controls.IControlsSubscriber\$Stub"
    private const val ICONTROLS_SUBSCRIPTION_STUB = "android.service.controls.IControlsSubscription\$Stub"
    private const val ICONTROLS_ACTION_CALLBACK = "android.service.controls.IControlsActionCallback"
    private const val ICONTROLS_ACTION_CALLBACK_STUB = "android.service.controls.IControlsActionCallback\$Stub"
    private const val CONTROL_ACTION_WRAPPER = "android.service.controls.actions.ControlActionWrapper"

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

    fun subscribeOnce(
        context: Context,
        component: ComponentName,
        controlIds: List<String>,
        timeoutMs: Long = 4_000L,
    ): Map<String, SmartDevice> {
        if (controlIds.isEmpty()) return emptyMap()
        val results = LinkedHashMap<String, SmartDevice>()
        val targetSet = controlIds.toHashSet()
        val doneLatch = CountDownLatch(1)
        val subRef = AtomicReference<Any?>()

        bindAndRun(context, component, timeoutMs, doneLatch, subRef) { providerBinder ->
            val provider = asProviderInterface(providerBinder)
            val subscriberClass = Class.forName(ICONTROLS_SUBSCRIBER)
            val subscriberProxy = createSubscriberProxy(
                onSubscribe = { sub ->
                    subRef.set(sub)
                    sub?.javaClass?.getMethod("request", Long::class.javaPrimitiveType)
                        ?.invoke(sub, Long.MAX_VALUE)
                },
                onNext = { control ->
                    if (control != null) {
                        val mapped = toSmartDevice(component, control)
                        synchronized(results) {
                            results[mapped.entityId] = mapped
                            if (results.size >= targetSet.size) {
                                doneLatch.countDown()
                            }
                        }
                    }
                },
                onError = { doneLatch.countDown() },
                onComplete = { doneLatch.countDown() },
            )
            provider.javaClass.getMethod("subscribe", List::class.java, subscriberClass)
                .invoke(provider, controlIds, subscriberProxy)
        }
        return results
    }

    fun performAction(
        context: Context,
        component: ComponentName,
        controlId: String,
        action: ControlAction,
        timeoutMs: Long = 4_000L,
    ): Boolean {
        val doneLatch = CountDownLatch(1)
        val responseCode = AtomicInteger(-1)

        bindAndRun(context, component, timeoutMs, doneLatch, AtomicReference(null)) { providerBinder ->
            val provider = asProviderInterface(providerBinder)
            val wrapperClass = Class.forName(CONTROL_ACTION_WRAPPER)
            val wrapper = wrapperClass.getConstructor(ControlAction::class.java).newInstance(action)
            val callbackClass = Class.forName(ICONTROLS_ACTION_CALLBACK)
            val callbackProxy = createActionCallbackProxy { _, resp ->
                responseCode.set(resp)
                doneLatch.countDown()
            }
            provider.javaClass.getMethod("action", String::class.java, wrapperClass, callbackClass)
                .invoke(provider, controlId, wrapper, callbackProxy)
        }
        val code = responseCode.get()
        return code == ControlAction.RESPONSE_OK || code == ControlAction.RESPONSE_CHALLENGE_ACK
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
        val tplId = device.entityId
        return when (action) {
            SmartActionType.TOGGLE -> BooleanAction(tplId, !device.isActive)
            SmartActionType.TURN_ON, SmartActionType.OPEN_COVER -> BooleanAction(tplId, true)
            SmartActionType.TURN_OFF, SmartActionType.CLOSE_COVER -> BooleanAction(tplId, false)
            SmartActionType.UNLOCK -> BooleanAction(tplId, false)
            SmartActionType.LOCK -> BooleanAction(tplId, true)
            SmartActionType.SET_BRIGHTNESS -> FloatAction(tplId, (value ?: 100.0).toFloat().coerceIn(0f, 100f))
            SmartActionType.SET_POSITION -> FloatAction(tplId, (value ?: 100.0).toFloat().coerceIn(0f, 100f))
            SmartActionType.SET_TEMPERATURE -> FloatAction(tplId, (value ?: 22.0).toFloat())
            SmartActionType.STOP_COVER -> CommandAction(tplId)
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

        return SmartDevice(
            entityId = buildControlId(component, control.controlId),
            name = control.title.toString().ifBlank { control.controlId },
            domain = domain,
            areaName = control.zone?.toString()?.trim().orEmpty(),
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
        val subRef = AtomicReference<Any?>()

        bindAndRun(context, component, timeoutMs, doneLatch, subRef) { providerBinder ->
            val provider = asProviderInterface(providerBinder)
            val subscriberClass = Class.forName(ICONTROLS_SUBSCRIBER)
            val subscriberProxy = createSubscriberProxy(
                onSubscribe = { sub ->
                    subRef.set(sub)
                    sub?.javaClass?.getMethod("request", Long::class.javaPrimitiveType)
                        ?.invoke(sub, Long.MAX_VALUE)
                },
                onNext = { control ->
                    if (control != null) {
                        val smart = toSmartDevice(component, control)
                        synchronized(loaded) {
                            loaded.add(
                                LoadedControl(
                                    componentName = component,
                                    providerPackage = component.packageName,
                                    control = control,
                                    smartDevice = smart,
                                ),
                            )
                        }
                    }
                },
                onError = { doneLatch.countDown() },
                onComplete = { doneLatch.countDown() },
            )
            provider.javaClass.getMethod("load", subscriberClass).invoke(provider, subscriberProxy)
        }
        return loaded
    }

    private fun bindAndRun(
        context: Context,
        component: ComponentName,
        timeoutMs: Long,
        doneLatch: CountDownLatch,
        subRef: AtomicReference<Any?>,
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
                doneLatch.countDown()
            }

            override fun onNullBinding(name: ComponentName?) {
                doneLatch.countDown()
            }
        }

        val callbackBundleKey = runCatching {
            ControlsProviderService::class.java.getField("CALLBACK_BUNDLE").get(null) as? String
        }.getOrNull() ?: "CALLBACK_BUNDLE"
        val callbackTokenKey = runCatching {
            ControlsProviderService::class.java.getField("CALLBACK_TOKEN").get(null) as? String
        }.getOrNull() ?: "CALLBACK_TOKEN"

        val bindIntent = Intent(ControlsProviderService.SERVICE_CONTROLS)
            .setComponent(component)
            .putExtra(callbackBundleKey, Bundle().apply { putBinder(callbackTokenKey, Binder()) })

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
        runCatching {
            subRef.getAndSet(null)?.let { sub ->
                sub.javaClass.getMethod("cancel").invoke(sub)
            }
        }
        runCatching { context.unbindService(conn) }
    }

    private fun asProviderInterface(binder: IBinder): Any {
        val stub = Class.forName(ICONTROLS_PROVIDER_STUB)
        return stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
            ?: error("IControlsProvider.Stub.asInterface returned null")
    }

    private fun createSubscriberProxy(
        onSubscribe: (Any?) -> Unit,
        onNext: (Control?) -> Unit,
        onError: (String?) -> Unit,
        onComplete: () -> Unit,
    ): Any {
        val subscriberClass = Class.forName(ICONTROLS_SUBSCRIBER)
        val subscriberStubClass = Class.forName(ICONTROLS_SUBSCRIBER_STUB)
        val getTxName = subscriberStubClass.getMethod("getDefaultTransactionName", Int::class.javaPrimitiveType)
        val subscriptionAsInterface = Class.forName(ICONTROLS_SUBSCRIPTION_STUB)
            .getMethod("asInterface", IBinder::class.java)

        val binder = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                val txName = runCatching { getTxName.invoke(null, code) as? String }.getOrNull()
                    ?: return super.onTransact(code, data, reply, flags)
                data.enforceInterface(ICONTROLS_SUBSCRIBER)
                when (txName) {
                    "onSubscribe" -> {
                        data.readStrongBinder()
                        val sub = subscriptionAsInterface.invoke(null, data.readStrongBinder())
                        onSubscribe(sub)
                    }
                    "onNext" -> {
                        data.readStrongBinder()
                        val control = if (data.readInt() != 0) Control.CREATOR.createFromParcel(data) else null
                        onNext(control)
                    }
                    "onError" -> {
                        data.readStrongBinder()
                        onError(data.readString())
                    }
                    "onComplete" -> {
                        data.readStrongBinder()
                        onComplete()
                    }
                }
                reply?.writeNoException()
                return true
            }
        }

        return Proxy.newProxyInstance(subscriberClass.classLoader, arrayOf(subscriberClass)) { _, method, _ ->
            if (method.name == "asBinder") binder else null
        }
    }

    private fun createActionCallbackProxy(onAccept: (String?, Int) -> Unit): Any {
        val callbackClass = Class.forName(ICONTROLS_ACTION_CALLBACK)
        val stubClass = Class.forName(ICONTROLS_ACTION_CALLBACK_STUB)
        val getTxName = stubClass.getMethod("getDefaultTransactionName", Int::class.javaPrimitiveType)

        val binder = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                val txName = runCatching { getTxName.invoke(null, code) as? String }.getOrNull()
                    ?: return super.onTransact(code, data, reply, flags)
                data.enforceInterface(ICONTROLS_ACTION_CALLBACK)
                if (txName == "accept") {
                    data.readStrongBinder()
                    val controlId = data.readString()
                    val response = data.readInt()
                    onAccept(controlId, response)
                }
                reply?.writeNoException()
                return true
            }
        }

        return Proxy.newProxyInstance(callbackClass.classLoader, arrayOf(callbackClass)) { _, method, _ ->
            if (method.name == "asBinder") binder else null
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
}
