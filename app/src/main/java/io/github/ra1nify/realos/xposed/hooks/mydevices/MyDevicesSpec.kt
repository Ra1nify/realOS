package io.github.ra1nify.realos.xposed.hooks.mydevices

import android.app.Application
import android.content.SharedPreferences
import io.github.libxposed.api.XposedModule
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

    @Volatile
    private var remotePrefs: SharedPreferences? = null

    @Volatile
    private var prefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    override fun onSystemServerStarting(module: XposedModule, classLoader: ClassLoader) {
        Log.i(TAG, "HookPoint[mydevices_system_server_starting]")
        MyDevicesSystemServerHook.install(module, classLoader)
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

        ModuleTeardown.register("mydevices.spec") { unregisterPrefListener() }
        registerPrefListener(prefs)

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
        ModuleTeardown.register("mydevices.ha_spec") { unregisterPrefListener() }
        registerPrefListener(prefs)
        HaCompanionHook.install(module, app, enabled = true)
    }

    override fun onHotReloadCleanup() {
        unregisterPrefListener()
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

    private fun registerPrefListener(prefs: SharedPreferences) {
        unregisterPrefListener()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            if (key == KEY_ENABLED) {
                val nowEnabled = runCatching { shared.getBoolean(KEY_ENABLED, false) }.getOrDefault(false)
                MyDevicesRegistryHook.setRuntimeActive(nowEnabled)
                MyDevicesPluginHook.setRuntimeActive(nowEnabled)
                MyDevicesDetailPanelHook.setRuntimeActive(nowEnabled)
                val haSync = runCatching { shared.getBoolean(KEY_HA_SENSOR_SYNC_ENABLED, true) }.getOrDefault(true)
                HaCompanionHook.setActive(nowEnabled && haSync)
                if (nowEnabled) {
                    MyDevicesBridgeClient.refreshAsync()
                } else {
                    MyDevicesRegistryHook.notifyHostRefresh()
                }
            } else if (key == KEY_HA_SENSOR_SYNC_ENABLED) {
                val mainEnabled = runCatching { shared.getBoolean(KEY_ENABLED, false) }.getOrDefault(false)
                val haSync = runCatching { shared.getBoolean(KEY_HA_SENSOR_SYNC_ENABLED, true) }.getOrDefault(true)
                HaCompanionHook.setActive(mainEnabled && haSync)
            }
        }
        remotePrefs = prefs
        prefListener = listener
        runCatching { prefs.registerOnSharedPreferenceChangeListener(listener) }
    }

    private fun unregisterPrefListener() {
        val prefs = remotePrefs
        val listener = prefListener
        remotePrefs = null
        prefListener = null
        if (prefs != null && listener != null) {
            runCatching { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }
    }
}
