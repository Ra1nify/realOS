package io.github.ra1nify.realos.xposed.hooks.mydevices

import android.app.Application
import io.github.libxposed.api.XposedModule
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import io.github.ra1nify.realos.mydevices.MyDevicesContract
import io.github.ra1nify.realos.util.ModuleTeardown
import io.github.ra1nify.realos.util.RealOSLog as Log
import io.github.ra1nify.realos.xposed.loader.SpecLoader
import io.github.ra1nify.realos.xposed.loader.SpecPackages

/**
 * Device Space (com.heytap.mydevices) Home Assistant integration spec.
 * Runs in both Core (com.heytap.mydevices) and Cards (com.heytap.mydevices:cards) processes.
 */
object MyDevicesSpec : SpecLoader {

    private const val TAG = "RealOS-MyDevicesSpec"
    private const val REMOTE_PREFS = MyDevicesContract.REMOTE_PREFS
    private const val KEY_ENABLED = MyDevicesContract.KEY_ENABLED
    private const val KEY_HA_SENSOR_SYNC_ENABLED = MyDevicesContract.KEY_HA_SENSOR_SYNC_ENABLED
    private const val PROCESS_CORE = MyDevicesContract.PROCESS_CORE
    private const val PROCESS_CARDS = MyDevicesContract.PROCESS_CARDS

    override val packageNames: Set<String> =
        SpecPackages.MY_DEVICES_VARIANTS + SpecPackages.ANDROID_VARIANTS + SpecPackages.HOME_ASSISTANT_VARIANTS

    private const val CONFIG_REFRESH_SECONDS = 10L

    private val configRefresh = AtomicReference<ScheduledExecutorService?>(null)

    @Volatile
    private var lastMainEnabled: Boolean? = null

    @Volatile
    private var lastHaSyncEnabled: Boolean? = null

    @Volatile
    private var isSystemServerProcess = false

    override fun onSystemServerStarting(module: XposedModule, classLoader: ClassLoader) {
        Log.i(TAG, "HookPoint[mydevices_system_server_starting]")
        isSystemServerProcess = true
        MyDevicesSystemServerHook.install(module, classLoader)
        startConfigRefresh(module)
    }

    override fun onPackageReady(
        module: XposedModule,
        packageName: String,
        classLoader: ClassLoader,
        sourceDir: String?,
    ) {
        Log.i(TAG, "HookPoint[mydevices_spec_package_ready] state=FOUND pkg=$packageName")
    }

    override fun onAppStart(module: XposedModule, app: Application) {
        val pkg = app.packageName
        if (pkg == SpecPackages.HOME_ASSISTANT) {
            onHomeAssistantStart(module, app)
            return
        }
        if (pkg != PROCESS_CORE) return

        val processName = runCatching { Application.getProcessName() }.getOrDefault(pkg)
        val isCore = processName == PROCESS_CORE
        val isCards = processName == PROCESS_CARDS
        if (!isCore && !isCards) {
            Log.i(TAG, "HookPoint[mydevices_process] state=SKIPPED process=$processName")
            return
        }

        val prefs = runCatching { module.getRemotePreferences(REMOTE_PREFS) }
            .onFailure { Log.w(TAG, "HookPoint[mydevices_remote_prefs] state=ERROR (${it.message})") }
            .getOrNull()
        if (prefs == null) {
            Log.w(TAG, "HookPoint[mydevices_remote_prefs] state=MISSING (fail closed)")
            return
        }

        val enabled = runCatching { prefs.getBoolean(KEY_ENABLED, false) }.getOrDefault(false)
        if (!enabled) {
            Log.i(TAG, "HookPoint[mydevices_spec] state=DISABLED (toggle off) process=$processName")
            return
        }

        startConfigRefresh(module)

        val handles = runCatching {
            MyDevicesSymbolResolver.resolve(
                module = module,
                context = app,
                classLoader = app.classLoader,
                sourceDir = app.applicationInfo.sourceDir,
                isCoreProcess = isCore,
            )
        }.onFailure {
            Log.w(TAG, "HookPoint[mydevices_symbols] state=ERROR (${it.message})")
        }.getOrNull() ?: return

        MyDevicesBridgeClient.attach(app)
        MyDevicesRegistryHook.install(module, app, handles)
        MyDevicesPluginHook.install(module, app, handles)
        MyDevicesDetailPanelHook.install(module, app, handles, isCore)

        Log.i(TAG, "HookPoint[mydevices_spec] state=FOUND process=$processName core=$isCore")
    }

    private fun onHomeAssistantStart(module: XposedModule, app: Application) {
        val processName = runCatching { Application.getProcessName() }.getOrDefault(app.packageName)
        if (processName != SpecPackages.HOME_ASSISTANT) return

        val prefs = runCatching { module.getRemotePreferences(REMOTE_PREFS) }
            .onFailure { Log.w(TAG, "HookPoint[mydevices_ha_prefs] state=ERROR (${it.message})") }
            .getOrNull()
        if (prefs == null) {
            Log.w(TAG, "HookPoint[mydevices_ha_prefs] state=MISSING (fail closed)")
            return
        }
        val mainEnabled = runCatching { prefs.getBoolean(KEY_ENABLED, false) }.getOrDefault(false)
        val haSyncEnabled = runCatching { prefs.getBoolean(KEY_HA_SENSOR_SYNC_ENABLED, true) }.getOrDefault(true)
        if (!mainEnabled || !haSyncEnabled) {
            Log.i(TAG, "HookPoint[mydevices_ha_companion] state=DISABLED main=$mainEnabled sync=$haSyncEnabled")
            return
        }
        startConfigRefresh(module)
        HaCompanionHook.install(module, app, enabled = true)
    }

    override fun onHotReloadCleanup() {
        stopConfigRefresh()
        HaCompanionHook.reset()
        MyDevicesSystemServerHook.reset()
        MyDevicesDetailPanelHook.reset()
        MyDevicesPluginHook.reset()
        MyDevicesRegistryHook.reset()
        MyDevicesBridgeClient.reset()
    }

    override fun onHotReload(module: XposedModule, app: Application) {
        onHotReloadCleanup()
        if (app.packageName in SpecPackages.ANDROID_VARIANTS) {
            onSystemServerStarting(module, app.classLoader)
            return
        }
        onAppStart(module, app)
    }

    /**
     * Periodic config refresher. The previous SharedPreferences listener on the remote
     * handle could never fire for app-process writes (libxposed handles are
     * creation-time snapshots), so runtime toggles now apply by re-fetching the
     * handle on a 10s cadence and diffing against the last applied state.
     */
    private fun startConfigRefresh(module: XposedModule) {
        if (configRefresh.get() != null) return
        ModuleTeardown.register("mydevices.config-refresh") { stopConfigRefresh() }
        runCatching {
            val executor = Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "realos-mydevices-config").apply { isDaemon = true }
            }
            if (!configRefresh.compareAndSet(null, executor)) {
                executor.shutdownNow()
                return
            }
            executor.scheduleWithFixedDelay(
                { runCatching { refreshConfigTick(module) } },
                0L,
                CONFIG_REFRESH_SECONDS,
                TimeUnit.SECONDS
            )
        }.onFailure {
            configRefresh.getAndSet(null)?.shutdownNow()
            Log.w(TAG, "failed to start config refresh: ${it.message}")
        }
    }

    private fun stopConfigRefresh() {
        configRefresh.getAndSet(null)?.shutdownNow()
        lastMainEnabled = null
        lastHaSyncEnabled = null
        isSystemServerProcess = false
    }

    private fun refreshConfigTick(module: XposedModule) {
        val prefs = runCatching { module.getRemotePreferences(REMOTE_PREFS) }.getOrNull() ?: return
        if (isSystemServerProcess) {
            MyDevicesSystemServerHook.refreshFrom(prefs)
            return
        }
        val mainEnabled = runCatching { prefs.getBoolean(KEY_ENABLED, false) }.getOrDefault(false)
        val haSync = runCatching { prefs.getBoolean(KEY_HA_SENSOR_SYNC_ENABLED, true) }.getOrDefault(true)
        val mainChanged = lastMainEnabled != mainEnabled
        val haChanged = lastHaSyncEnabled != haSync
        if (!mainChanged && !haChanged) return
        lastMainEnabled = mainEnabled
        lastHaSyncEnabled = haSync
        if (mainChanged) {
            MyDevicesRegistryHook.setRuntimeActive(mainEnabled)
            MyDevicesPluginHook.setRuntimeActive(mainEnabled)
            MyDevicesDetailPanelHook.setRuntimeActive(mainEnabled)
            HaCompanionHook.setActive(mainEnabled && haSync)
            if (mainEnabled) {
                MyDevicesBridgeClient.refreshAsync()
            } else {
                MyDevicesRegistryHook.notifyHostRefresh()
            }
        } else if (haChanged) {
            HaCompanionHook.setActive(mainEnabled && haSync)
        }
    }
}
