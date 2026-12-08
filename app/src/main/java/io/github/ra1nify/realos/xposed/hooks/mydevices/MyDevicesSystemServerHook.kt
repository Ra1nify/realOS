package io.github.ra1nify.realos.xposed.hooks.mydevices

import android.app.Application
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.service.controls.ControlsProviderService
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.BuildConfig
import io.github.ra1nify.realos.mydevices.MyDevicesContract
import io.github.ra1nify.realos.util.ModuleTeardown
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Grants android.permission.BIND_CONTROLS to Device Space (com.heytap.mydevices) in system_server
 * so it can bind standard ControlsProviderService providers (HA, Mi Home, Android Easter Egg).
 */
object MyDevicesSystemServerHook {

    private const val TAG = "RealOS-MyDevicesSystemServer"
    private const val AMS_CLASS = "com.android.server.am.ActivityManagerService"
    private const val CHECK_COMPONENT_PERMISSION = "checkComponentPermission"
    private const val OPLUS_STARTUP_MANAGER_CLASS = "com.android.server.am.OplusAppStartupManager"
    private const val SHOULD_PREVENT_START_SERVICE = "shouldPreventStartService"
    private const val OPLUS_HANS_RESTRICTION_CLASS = "com.android.server.hans.OplusHansRestriction"
    private const val IS_ALLOWED_SERVICE = "isAllowedService"
    private const val PERMISSION_BIND_CONTROLS = "android.permission.BIND_CONTROLS"

    private val installed = AtomicBoolean(false)
    private val grantLogged = AtomicBoolean(false)
    private val startupBypassLogged = AtomicBoolean(false)
    private val hansBypassLogged = AtomicBoolean(false)

    @Volatile
    private var featureEnabled = false

    @Volatile
    private var hansBypassEnabled = true

    @Volatile
    private var myDevicesUid = -1

    @Volatile
    private var realOsUid = -1

    @Volatile
    private var remotePrefs: SharedPreferences? = null

    @Volatile
    private var prefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    fun install(module: XposedModule, classLoader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return

        ModuleTeardown.register("mydevices.system_server") { reset() }
        initRemotePrefs(module)

        val amsClass = runCatching { classLoader.loadClass(AMS_CLASS) }
            .onFailure {
                Log.w(TAG, "HookPoint[mydevices_ams_class] state=MISSING (${it.message})")
            }
            .getOrNull() ?: return

        val targets = amsClass.declaredMethods.filter { method ->
            method.name == CHECK_COMPONENT_PERMISSION &&
                method.parameterTypes.size >= 3 &&
                method.parameterTypes[0] == String::class.java &&
                method.parameterTypes[2] == Int::class.javaPrimitiveType
        }
        if (targets.isEmpty()) {
            Log.w(TAG, "HookPoint[mydevices_check_component_permission] state=MISSING")
            return
        }

        var hookedCount = 0
        for (method in targets) {
            runCatching {
                module.hook(method).intercept { chain ->
                    if (!featureEnabled) return@intercept chain.proceed()

                    val permission = chain.args.getOrNull(0) as? String
                    if (permission != PERMISSION_BIND_CONTROLS) {
                        return@intercept chain.proceed()
                    }

                    val callingUid = chain.args.getOrNull(2) as? Int
                        ?: return@intercept chain.proceed()
                    if (callingUid <= 0) return@intercept chain.proceed()

                    val targetUid = resolveMyDevicesUid()
                    val moduleUid = resolveRealOsUid()
                    if ((targetUid > 0 && callingUid == targetUid) ||
                        (moduleUid > 0 && callingUid == moduleUid)
                    ) {
                        if (grantLogged.compareAndSet(false, true)) {
                            Log.i(
                                TAG,
                                "HookPoint[mydevices_bind_controls] state=FOUND granted uid=$callingUid",
                            )
                        }
                        return@intercept PackageManager.PERMISSION_GRANTED
                    }
                    chain.proceed()
                }
                hookedCount++
            }.onFailure {
                Log.w(TAG, "HookPoint[mydevices_check_component_permission] state=ERROR (${it.message})")
            }
        }

        val startupHookCount = installOplusStartupBypass(module, classLoader)
        val hansHookCount = installOplusHansBypass(module, classLoader)

        Log.i(
            TAG,
            "HookPoint[mydevices_system_server] state=${if (hookedCount > 0) "FOUND" else "MISSING"} hooks=$hookedCount startupHooks=$startupHookCount hansHooks=$hansHookCount enabled=$featureEnabled",
        )
    }

    private fun installOplusStartupBypass(module: XposedModule, classLoader: ClassLoader): Int {
        val startupClass = runCatching { classLoader.loadClass(OPLUS_STARTUP_MANAGER_CLASS) }
            .getOrNull() ?: return 0

        val methods = startupClass.declaredMethods.filter { method ->
            method.name == SHOULD_PREVENT_START_SERVICE &&
                method.returnType == Boolean::class.javaPrimitiveType &&
                method.parameterTypes.size >= 6 &&
                method.parameterTypes[4] == String::class.java &&
                method.parameterTypes[5] == Intent::class.java
        }
        var count = 0
        for (method in methods) {
            runCatching {
                module.hook(method).intercept { chain ->
                    if (!featureEnabled) return@intercept chain.proceed()

                    val callerPkg = chain.args.getOrNull(4) as? String
                    val callingUid = chain.args.getOrNull(2) as? Int ?: -1
                    val pkgMatched = callerPkg == MyDevicesContract.PROCESS_CORE ||
                        callerPkg == BuildConfig.APPLICATION_ID
                    val uidMatched = callingUid > 0 && (
                        callingUid == resolveMyDevicesUid() ||
                            callingUid == resolveRealOsUid()
                        )
                    if (!pkgMatched && !uidMatched) {
                        return@intercept chain.proceed()
                    }
                    val serviceIntent = chain.args.getOrNull(5) as? Intent
                    if (serviceIntent?.action == ControlsProviderService.SERVICE_CONTROLS) {
                        if (startupBypassLogged.compareAndSet(false, true)) {
                            Log.i(
                                TAG,
                                "HookPoint[mydevices_oplus_startup_bypass] state=FOUND target=${serviceIntent.component?.flattenToShortString()}",
                            )
                        }
                        return@intercept false
                    }
                    chain.proceed()
                }
                count++
            }.onFailure {
                Log.w(TAG, "HookPoint[mydevices_oplus_startup_bypass] state=ERROR (${it.message})")
            }
        }
        return count
    }

    private fun installOplusHansBypass(module: XposedModule, classLoader: ClassLoader): Int {
        val hansClass = runCatching { classLoader.loadClass(OPLUS_HANS_RESTRICTION_CLASS) }
            .getOrNull() ?: return 0

        val methods = hansClass.declaredMethods.filter { method ->
            method.name == IS_ALLOWED_SERVICE &&
                method.returnType == Boolean::class.javaPrimitiveType &&
                method.parameterTypes.size >= 10 &&
                method.parameterTypes[0] == Int::class.javaPrimitiveType &&
                method.parameterTypes[2] == String::class.java &&
                method.parameterTypes[9] == String::class.java
        }
        var count = 0
        for (method in methods) {
            runCatching {
                module.hook(method).intercept { chain ->
                    if (!featureEnabled || !hansBypassEnabled) return@intercept chain.proceed()

                    val action = chain.args.getOrNull(9) as? String
                    if (action != ControlsProviderService.SERVICE_CONTROLS) {
                        return@intercept chain.proceed()
                    }

                    val callingUid = chain.args.getOrNull(0) as? Int ?: -1
                    val callingPkg = chain.args.getOrNull(2) as? String
                    val pkgMatched = callingPkg == MyDevicesContract.PROCESS_CORE ||
                        callingPkg == BuildConfig.APPLICATION_ID
                    val uidMatched = callingUid > 0 && (
                        callingUid == resolveMyDevicesUid() ||
                            callingUid == resolveRealOsUid()
                        )
                    if (pkgMatched || uidMatched) {
                        if (hansBypassLogged.compareAndSet(false, true)) {
                            val targetCls = chain.args.getOrNull(8) as? String
                            Log.i(
                                TAG,
                                "HookPoint[mydevices_oplus_hans_bypass] state=FOUND caller=$callingPkg target=$targetCls",
                            )
                        }
                        return@intercept true
                    }
                    chain.proceed()
                }
                count++
            }.onFailure {
                Log.w(TAG, "HookPoint[mydevices_oplus_hans_bypass] state=ERROR (${it.message})")
            }
        }
        return count
    }

    private fun initRemotePrefs(module: XposedModule) {
        val prefs = runCatching { module.getRemotePreferences(MyDevicesContract.REMOTE_PREFS) }
            .onFailure { Log.w(TAG, "HookPoint[mydevices_sys_prefs] state=ERROR (${it.message})") }
            .getOrNull() ?: return

        featureEnabled = runCatching {
            prefs.getBoolean(MyDevicesContract.KEY_SYSTEM_CONTROLS_ENABLED, false)
        }.getOrDefault(false)
        hansBypassEnabled = runCatching {
            prefs.getBoolean(MyDevicesContract.KEY_SYSTEM_HANS_BYPASS_ENABLED, true)
        }.getOrDefault(true)

        val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            when (key) {
                MyDevicesContract.KEY_SYSTEM_CONTROLS_ENABLED -> {
                    featureEnabled = runCatching {
                        shared.getBoolean(MyDevicesContract.KEY_SYSTEM_CONTROLS_ENABLED, false)
                    }.getOrDefault(false)
                    Log.i(TAG, "HookPoint[mydevices_sys_toggle] enabled=$featureEnabled")
                }
                MyDevicesContract.KEY_SYSTEM_HANS_BYPASS_ENABLED -> {
                    hansBypassEnabled = runCatching {
                        shared.getBoolean(MyDevicesContract.KEY_SYSTEM_HANS_BYPASS_ENABLED, true)
                    }.getOrDefault(true)
                    Log.i(TAG, "HookPoint[mydevices_hans_toggle] enabled=$hansBypassEnabled")
                }
            }
        }
        remotePrefs = prefs
        prefListener = listener
        runCatching { prefs.registerOnSharedPreferenceChangeListener(listener) }
    }

    private fun resolveMyDevicesUid(): Int {
        val cached = myDevicesUid
        if (cached > 0) return cached

        val uid = resolvePackageUid(MyDevicesContract.PROCESS_CORE)
        if (uid > 0) {
            myDevicesUid = uid
        }
        return uid
    }

    private fun resolveRealOsUid(): Int {
        val cached = realOsUid
        if (cached > 0) return cached

        val uid = resolvePackageUid(BuildConfig.APPLICATION_ID)
        if (uid > 0) {
            realOsUid = uid
        }
        return uid
    }

    private fun resolvePackageUid(packageName: String): Int = runCatching {
        val atClass = Class.forName("android.app.ActivityThread")
        val app = atClass.getMethod("currentApplication").invoke(null) as? Application
            ?: return@runCatching -1
        app.packageManager.getPackageUid(packageName, 0)
    }.getOrDefault(-1)

    fun reset() {
        val prefs = remotePrefs
        val listener = prefListener
        remotePrefs = null
        prefListener = null
        if (prefs != null && listener != null) {
            runCatching { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        featureEnabled = false
        hansBypassEnabled = true
        myDevicesUid = -1
        realOsUid = -1
        grantLogged.set(false)
        startupBypassLogged.set(false)
        hansBypassLogged.set(false)
        installed.set(false)
    }
}
