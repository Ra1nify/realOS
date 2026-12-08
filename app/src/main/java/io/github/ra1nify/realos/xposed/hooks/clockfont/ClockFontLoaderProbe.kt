package io.github.ra1nify.realos.xposed.hooks.clockfont

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Typeface
import android.os.Process
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Diagnostic observe-only probe.
 *
 * Shares the `ContextImpl.createPackageContext` hook installed by [ClockFontPluginHook] and only
 * records which clock-plugin symbols resolve against the plugin class loader. It installs no hook
 * of its own, never changes arguments and never changes return values.
 *
 * Active only when the realOS global log level is DEBUG or higher.
 */
internal object ClockFontLoaderProbe {

    private const val TAG = "RealOS-ClockFontProbe"
    private const val PROBE_DIR = "realos_clockfont_probe"
    private const val PROBE_FILE = "probe.log"

    /** Caps the probe log so a long-running host cannot fill its private storage. */
    private const val PROBE_FILE_MAX_BYTES = 64L * 1024L

    private val PLUGIN_PACKAGES = setOf(
        "com.oplus.keyguard.clock.base",
        ClockFontSymbolResolver.TARGET_PLUGIN
    )

    private val SYMBOLS = listOf(
        Symbol(
            "com.oplus.keyguard.clock.digital.util.FontTypefaceCache",
            "buildTypeFace",
            Context::class.java,
            String::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!
        ),
        Symbol(
            "com.oplus.keyguard.clock.common.util.CommonUtils",
            "buildTypeFace",
            Context::class.java,
            String::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!
        ),
        Symbol(
            "com.oplus.keyguard.clock.common.util.CommonUtils",
            "isTunableFont",
            String::class.java
        ),
        Symbol(
            "com.oplus.keyguard.clock.common.util.KStyleUtil",
            "getClockNumFont",
            Context::class.java,
            String::class.java
        ),
        Symbol(
            "com.oplus.keyguard.clock.base.ui.view.ClockContainer",
            "buildTimeTypeface",
            String::class.java,
            Int::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!
        ),
        Symbol(
            "com.oplus.keyguard.clock.digital.util.ext.DigitalClockStyleConfigCompatEx",
            "isTunableFont",
            String::class.java
        ),
        Symbol(
            "com.oplus.keyguard.clock.digital.util.ext.DigitalClockStyleConfigCompatEx",
            "isVariableFont",
            String::class.java
        ),
        Symbol(
            "com.oplus.keyguard.clock.common.view.font.OplusKeyguardStyleFontSettingPanel",
            "setFontData",
            String::class.java,
            Int::class.javaPrimitiveType!!,
            Array<String>::class.java,
            Boolean::class.javaObjectType
        ),
        Symbol(
            "com.oplus.keyguard.clock.common.view.font.OplusKeyguardStyleFontSettingPanel",
            "setFontSelected",
            String::class.java,
            Array<String>::class.java
        ),
        Symbol(
            "com.oplus.keyguard.clock.common.view.font.OplusKeyguardStyleFontSettingPanel",
            "setSeekBarEnable",
            Boolean::class.javaPrimitiveType!!
        ),
        Symbol(
            "com.oplus.keyguard.clock.common.view.font.OplusKeyguardStyleFontSettingPanel",
            "setOnFontListListener",
            "com.oplus.keyguard.clock.common.callback.IOplusKeyguardStyleFontListener"
        ),
        // Text/gallery coverage symbols.
        Symbol(
            "com.oplus.keyguard.clock.text.util.Utils",
            "buildTypeFace",
            Context::class.java,
            String::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!
        ),
        Symbol(
            "com.oplus.keyguard.clock.text.util.Utils",
            "getTextTypeFace",
            AssetManager::class.java,
            Int::class.javaPrimitiveType!!,
            String::class.java
        ),
        Symbol(
            "com.oplus.keyguard.clock.text.ui.magazine.TextTimeUtils",
            "getTextTypeFace",
            AssetManager::class.java,
            Int::class.javaPrimitiveType!!,
            String::class.java
        ),
        Symbol(
            "com.oplus.keyguard.clock.gallery.utils.TypefaceVariantCache",
            "createNewTypeFace",
            Context::class.java,
            String::class.java
        ),
        Symbol(
            "com.oplus.keyguard.clock.gallery.view.DefaultSingleClockView",
            "setFontStyle",
            "com.oplus.keyguard.clock.gallery.domain.state.SingleClockViewState",
            Typeface::class.java,
            Typeface::class.java
        ),
        Symbol(
            "com.oplus.keyguard.clock.gallery.view.OldSingleClockView",
            "setFontStyle",
            "com.oplus.keyguard.clock.gallery.domain.state.SingleClockViewState",
            Typeface::class.java,
            Typeface::class.java
        )
    )

    private val seen = ConcurrentHashMap.newKeySet<String>()

    private val fileCapped = AtomicBoolean(false)

    /**
     * Records one plugin context observation.
     *
     * Called from the business context hook after the original call returned; a no-op unless the
     * package is a clock plugin and DEBUG logging is enabled.
     */
    fun observe(pluginPackage: String, pluginContext: Context, hostContext: Context?) {
        if (!Log.isEnabled(Log.DEBUG)) return
        if (pluginPackage !in PLUGIN_PACKAGES) return

        val loader = pluginContext.classLoader
        val hostPackage = hostContext?.packageName ?: "?"
        val key = "${Process.myPid()}|$hostPackage|$pluginPackage|${System.identityHashCode(loader)}"
        if (!seen.add(key)) return

        Thread(
            { probe(pluginPackage, hostPackage, loader, hostContext) },
            "RealOS-ClockFontProbe"
        ).apply { isDaemon = true }.start()
    }

    fun reset() {
        seen.clear()
        fileCapped.set(false)
    }

    private fun probe(
        pluginPackage: String,
        hostPackage: String,
        loader: ClassLoader,
        hostContext: Context?
    ) {
        if (!Log.isEnabled(Log.DEBUG)) return
        val found = mutableListOf<String>()
        val missing = mutableListOf<String>()
        for (symbol in SYMBOLS) {
            val clazz = runCatching {
                Class.forName(symbol.className, false, loader)
            }.getOrNull()
            if (clazz == null) {
                missing += symbol.className.substringAfterLast('.')
                continue
            }
            val resolved = runCatching {
                val params: Array<Class<*>> = symbol.parameterTypes.map { param ->
                    when (param) {
                        is Class<*> -> param
                        else -> Class.forName(param as String, false, loader)
                    }
                }.toTypedArray()
                clazz.getDeclaredMethod(symbol.methodName, *params)
            }.getOrNull()
            if (resolved == null) {
                missing += "${symbol.className.substringAfterLast('.')}#${symbol.methodName}"
            } else {
                found += "${symbol.className.substringAfterLast('.')}#${symbol.methodName}"
            }
        }

        val message =
            "probe pid=${Process.myPid()} host=$hostPackage plugin=$pluginPackage " +
                "loader=${loader.javaClass.name}@${Integer.toHexString(System.identityHashCode(loader))} " +
                "found=${found.size} missing=${missing.size}" +
                if (missing.isEmpty()) "" else " missingSymbols=${missing.joinToString()}"

        Log.d(TAG, message)
        writeProbeFile(hostContext, message)
    }

    /** Appends one line while the file stays under [PROBE_FILE_MAX_BYTES]. */
    private fun writeProbeFile(hostContext: Context?, message: String) {
        if (!Log.isEnabled(Log.DEBUG)) return
        if (fileCapped.get()) return
        val ctx = hostContext ?: return
        runCatching {
            val dir = ctx.getDir(PROBE_DIR, Context.MODE_PRIVATE)
            val file = File(dir, PROBE_FILE)
            if (file.isFile && file.length() >= PROBE_FILE_MAX_BYTES) {
                if (fileCapped.compareAndSet(false, true)) {
                    Log.w(TAG, "probe log reached ${PROBE_FILE_MAX_BYTES} bytes; stopping writes")
                }
                return
            }
            file.appendText(message + "\n")
        }
    }

    /** A class name, or a class name resolved through the plugin loader for non-SDK types. */
    private class Symbol(
        val className: String,
        val methodName: String,
        vararg val parameterTypes: Any
    )
}
