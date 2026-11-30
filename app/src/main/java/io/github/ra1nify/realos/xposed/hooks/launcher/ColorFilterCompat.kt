package io.github.ra1nify.realos.xposed.hooks.launcher

import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import io.github.ra1nify.realos.util.RealOSLog as Log
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Field

/**
 * Drawer color filtering for third-party icon packs.
 *
 * The resolver owns every host symbol. This object only installs four independent hooks:
 * theme gate relaxation, null bitmap guard, bucket tuning and cache invalidation.
 */
object ColorFilterCompat {

    private const val TAG = "RealOS-ColorFilterCompat"
    private const val DARK_ICON_FLAG = "icon_dark_flag"

    @Volatile
    private var installed = false

    @Volatile
    private var logged = false

    fun install(module: XposedModule, handles: LauncherHandles, context: Context) {
        if (installed) {
            module.log(Log.INFO, TAG, "already installed, skip")
            return
        }
        val color = handles.colorFilter ?: run {
            module.log(Log.WARN, TAG, "fail closed: color filter symbols were not resolved")
            return
        }

        installed = true
        val appContext = context.applicationContext
        installThemeGate(module, color, appContext)
        installNullIconGuard(module, color)
        installBucketTuning(module, color)
        installCacheInvalidation(module, color, appContext)
    }

    fun reset() {
        installed = false
        logged = false
    }

    private fun installThemeGate(
        module: XposedModule,
        handles: ColorFilterHandles,
        context: Context
    ) {
        val themeGate = handles.themeGateMethod
        val baseGate = handles.baseGateMethod
        val nightIcon = handles.nightIconMethod
        val darkIconFlag = handles.darkIconFlagMethod
        if (themeGate == null || baseGate == null || nightIcon == null || darkIconFlag == null) {
            module.log(
                Log.WARN, TAG,
                "fail closed: theme gate dependencies missing " +
                    "(theme=${themeGate != null}, base=${baseGate != null}, " +
                    "night=${nightIcon != null}, darkFlag=${darkIconFlag != null})"
            )
            return
        }

        runCatching {
            module.hook(themeGate).intercept { chain ->
                val original = chain.proceed() as? Boolean ?: false
                if (original) return@intercept true

                val allowed = runCatching {
                    baseGate.invoke(null) == true &&
                        nightIcon.invoke(null) != true &&
                        darkIconFlag.invoke(null, context, DARK_ICON_FLAG, 0) != 1
                }.getOrDefault(false)

                if (!logged) {
                    logged = true
                    module.log(Log.INFO, TAG, "Theme gate relaxed with hard constraints -> $allowed")
                }
                allowed
            }
            module.log(Log.INFO, TAG, "Installed color filter theme gate")
        }.onFailure {
            module.log(Log.WARN, TAG, "fail closed: theme gate hook install failed", it)
        }
    }

    private fun installNullIconGuard(module: XposedModule, handles: ColorFilterHandles) {
        val method = handles.parseColorDataMethod
        val bitmapField = handles.bitmapField
        val iconField = handles.iconField
        if (method == null || bitmapField == null || iconField == null) {
            module.log(
                Log.WARN, TAG,
                "fail closed: null bitmap guard dependencies missing " +
                    "(parse=${method != null}, bitmap=${bitmapField != null}, icon=${iconField != null})"
            )
            return
        }

        runCatching {
            module.hook(method).intercept { chain ->
                val appInfo = chain.args.getOrNull(0)
                if (appInfo != null && iconOf(appInfo, bitmapField, iconField) == null) {
                    return@intercept null
                }
                chain.proceed()
            }
            module.log(Log.INFO, TAG, "Installed parseColorData null bitmap guard")
        }.onFailure {
            module.log(Log.WARN, TAG, "fail closed: null bitmap guard hook install failed", it)
        }
    }

    private fun installBucketTuning(module: XposedModule, handles: ColorFilterHandles) {
        val method = handles.bucketMethod
        val arrangeColorClass = handles.arrangeColorClass
        val constructor = handles.colorInfoConstructor
        if (method == null || arrangeColorClass == null || constructor == null) {
            module.log(
                Log.WARN, TAG,
                "fail closed: bucket override dependencies missing " +
                    "(method=${method != null}, enum=${arrangeColorClass != null}, ctor=${constructor != null})"
            )
            return
        }
        val classifier = ColorBucketClassifier.create(arrangeColorClass, constructor) ?: run {
            module.log(Log.WARN, TAG, "fail closed: bucket classifier initialization failed")
            return
        }

        runCatching {
            module.hook(method).intercept { chain ->
                val bitmap = chain.args.getOrNull(1) as? Bitmap
                    ?: return@intercept chain.proceed()
                classifier.classify(bitmap) ?: chain.proceed()
            }
            ColorBucketClassifier.logInstalled(module)
            module.log(Log.INFO, TAG, "Installed bucket rule override")
        }.onFailure {
            module.log(Log.WARN, TAG, "fail closed: bucket rule hook install failed", it)
        }
    }

    private fun installCacheInvalidation(
        module: XposedModule,
        handles: ColorFilterHandles,
        context: Context
    ) {
        val parseAll = handles.parseAllColorDatasMethod
        val factory = handles.iconConfigFactoryMethod
        val configField = handles.iconConfigField
        val copy = handles.iconConfigCopyMethod
        val hasChanged = handles.iconConfigHasChangedMethod
        val tables = listOf(
            handles.colorDatasField,
            handles.iconTypesField,
            handles.pkgToComponentKeyField
        )
        if (parseAll == null || factory == null || configField == null || copy == null ||
            hasChanged == null || tables.any { it == null }
        ) {
            module.log(
                Log.WARN, TAG,
                "fail closed: cache invalidation dependencies missing " +
                    "(parse=${parseAll != null}, factory=${factory != null}, field=${configField != null}, " +
                    "copy=${copy != null}, changed=${hasChanged != null}, tables=${tables.all { it != null }})"
            )
            return
        }

        val lock = Any()
        var previousConfig: Any? = null
        var previousPackName: String? = null

        runCatching {
            module.hook(parseAll).intercept { chain ->
                synchronized(lock) {
                    runCatching {
                        val holder = factory.invoke(null) ?: return@runCatching
                        val current = configField.get(holder) ?: return@runCatching
                        val previous = previousConfig
                        val configChanged = previous != null &&
                            hasChanged.invoke(current, previous) == true
                        val snapshot = copy.invoke(current)
                        if (snapshot != null) previousConfig = snapshot

                        val packName = runCatching {
                            Settings.System.getString(context.contentResolver, "icon_pack_name")
                        }.getOrNull()
                        val previousPack = previousPackName
                        val packChanged = previousPack != null && packName != null &&
                            packName != previousPack
                        if (packName != null) previousPackName = packName

                        if (configChanged || packChanged) {
                            var cleared = 0
                            for (field in tables) {
                                val table = field?.get(null) as? java.util.Hashtable<*, *>
                                    ?: continue
                                table.clear()
                                cleared++
                            }
                            module.log(
                                Log.INFO, TAG,
                                "Icon config changed (config=$configChanged, pack=$packChanged); " +
                                    "cleared the color cache ($cleared tables)"
                            )
                        }
                    }.onFailure {
                        module.log(Log.WARN, TAG, "Failed to check the icon config change", it)
                    }
                }
                chain.proceed()
            }
            module.log(Log.INFO, TAG, "Installed color cache invalidation")
        }.onFailure {
            module.log(Log.WARN, TAG, "fail closed: cache invalidation hook install failed", it)
        }
    }

    private fun iconOf(appInfo: Any, bitmapField: Field, iconField: Field): Any? = runCatching {
        val bitmapInfo = bitmapField.get(appInfo) ?: return null
        iconField.get(bitmapInfo)
    }.getOrNull()
}
