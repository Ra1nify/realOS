package io.github.ra1nify.realos.xposed.hooks.clockfont

import android.graphics.Bitmap
import android.graphics.PointF
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.BuildConfig
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Debug-only probe for the host AI matting result. Logs summaries only. */
internal object ClockFontForegroundProbe {

    private const val TAG = "RealOS-ClockFontMattingProbe"
    private const val MAX_LOGS = 20
    private const val ALPHA_THRESHOLD = 25
    private const val MAX_ALPHA_SAMPLES = 1_500_000

    private val installed = AtomicBoolean(false)
    private val logCount = AtomicInteger(0)
    private val failureLogged = AtomicBoolean(false)

    private data class Resolved(
        val method: Method,
        val bitmapArgIndex: Int,
        val maskPathMethod: Method?,
        val resultBitmapMethod: Method?,
        val bodyCountMethod: Method?,
        val codeMethod: Method?
    )

    private data class Bounds(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val count: Int = 0,
        val stride: Int = 1
    ) {
        override fun toString(): String =
            "[$left,$top,$right,$bottom] count=$count stride=$stride"
    }

    fun install(module: XposedModule, loader: ClassLoader) {
        if (!BuildConfig.DEBUG) return
        if (!installed.compareAndSet(false, true)) return

        val resolved = runCatching { resolve(loader) }.getOrElse {
            installed.set(false)
            logState(module, "ERROR ${it.message}")
            return
        }
        if (resolved == null) {
            installed.set(false)
            logState(module, "MISSING signature=matting(bitmap)")
            return
        }
        logState(module, "FOUND method=${resolved.method.declaringClass.simpleName}.matting")

        ClockFontHookSupport.safeHook(
            module,
            resolved.method,
            "clockfont_matting_probe"
        ) { chain ->
            val result = chain.proceed()
            runCatching { logResult(module, resolved, chain.args, result) }
                .onFailure { throwable ->
                    if (failureLogged.compareAndSet(false, true)) {
                        logState(module, "ERROR ${throwable.message}")
                    }
                }
            result
        }
    }

    fun reset() {
        installed.set(false)
        logCount.set(0)
        failureLogged.set(false)
    }

    private fun resolve(loader: ClassLoader): Resolved? {
        val clientClass = Class.forName(
            "com.oplus.aiuint.open.wallpaper.WallPaperMattingClient",
            false,
            loader
        )
        val resultClass = Class.forName(
            "com.oplus.aiuint.open.wallpaper.plugin.WallPaperMattingResult",
            false,
            loader
        )
        val candidates = clientClass.declaredMethods.filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == resultClass &&
                method.parameterCount == 5 &&
                method.parameterTypes[0] == Boolean::class.javaPrimitiveType &&
                method.parameterTypes[1] == Bitmap::class.java &&
                method.parameterTypes[2] == Float::class.javaPrimitiveType &&
                method.parameterTypes[3] == IntArray::class.java &&
                method.parameterTypes[4] == Boolean::class.javaPrimitiveType
        }
        val method = candidates.singleOrNull() ?: return null
        method.isAccessible = true
        val bitmapArgIndex = method.parameterTypes.indexOf(Bitmap::class.java)
        if (bitmapArgIndex < 0) return null

        return Resolved(
            method = method,
            bitmapArgIndex = bitmapArgIndex,
            maskPathMethod = noArgMethod(resultClass, "getMaskPath", Array<PointF>::class.java),
            resultBitmapMethod = noArgMethod(resultClass, "getResultBitmap", Bitmap::class.java),
            bodyCountMethod = noArgMethod(resultClass, "getMaskBodyCount", Int::class.javaPrimitiveType!!),
            codeMethod = noArgMethod(resultClass, "getCode", Int::class.javaPrimitiveType!!)
        )
    }

    private fun noArgMethod(owner: Class<*>, name: String, returnType: Class<*>): Method? {
        val byName = runCatching { owner.getMethod(name) }
            .getOrNull()
            ?.takeIf { it.parameterCount == 0 && it.returnType == returnType }
        val method = byName ?: owner.declaredMethods.firstOrNull {
            !Modifier.isStatic(it.modifiers) &&
                it.parameterCount == 0 &&
                it.returnType == returnType &&
                (returnType == Bitmap::class.java || returnType == Array<PointF>::class.java)
        } ?: return null
        method.isAccessible = true
        return method
    }

    private fun logResult(
        module: XposedModule,
        resolved: Resolved,
        args: List<Any?>,
        result: Any?
    ) {
        val sequence = logCount.incrementAndGet()
        if (sequence > MAX_LOGS) return

        val origin = args.getOrNull(resolved.bitmapArgIndex) as? Bitmap
        val maskPath = resolved.maskPathMethod?.invoke(result) as? Array<*>
        val resultBitmap = resolved.resultBitmapMethod?.invoke(result) as? Bitmap
        val bodyCount = resolved.bodyCountMethod?.invoke(result) as? Int
        val code = resolved.codeMethod?.invoke(result) as? Int

        val message = buildString {
            append("HookPoint[clockfont_matting_probe] state=FOUND #")
            append(sequence)
            append(" origin=")
            append(origin?.let { "${it.width}x${it.height} recycled=${it.isRecycled}" } ?: "null")
            append(" resultBitmap=")
            append(
                resultBitmap?.let {
                    "${it.width}x${it.height} config=${it.config} recycled=${it.isRecycled}"
                } ?: "null"
            )
            append(" bodyCount=").append(bodyCount?.toString() ?: "null")
            append(" code=").append(code?.toString() ?: "null")
            append(" maskPath=").append(maskPath?.size ?: -1).append(' ').append(maskPathBounds(maskPath))
            append(" resultAlpha=")
            append(resultBitmap?.let { alphaBounds(it) }?.toString() ?: "null")
        }
        Log.w(TAG, message)
        module.log(Log.WARN, TAG, message)
    }

    private fun maskPathBounds(maskPath: Array<*>?): String {
        if (maskPath.isNullOrEmpty()) return "null"
        var left = Float.POSITIVE_INFINITY
        var top = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        var valid = 0
        for (point in maskPath) {
            val pointF = point as? PointF ?: continue
            if (!pointF.x.isFinite() || !pointF.y.isFinite()) continue
            valid++
            left = min(left, pointF.x)
            top = min(top, pointF.y)
            right = max(right, pointF.x)
            bottom = max(bottom, pointF.y)
        }
        if (valid == 0) return "null"
        return "[${left.roundToInt()},${top.roundToInt()},${right.roundToInt()},${bottom.roundToInt()}] valid=$valid"
    }

    private fun alphaBounds(bitmap: Bitmap): Bounds? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        val width = bitmap.width
        val height = bitmap.height
        val area = width.toLong() * height.toLong()
        val stride = if (area <= MAX_ALPHA_SAMPLES) {
            1
        } else {
            ceil(sqrt(area.toDouble() / MAX_ALPHA_SAMPLES)).toInt().coerceAtLeast(1)
        }
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        var count = 0
        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                val alpha = bitmap.getPixel(x, y) ushr 24
                if (alpha > ALPHA_THRESHOLD) {
                    count++
                    if (x < left) left = x
                    if (y < top) top = y
                    if (x > right) right = x
                    if (y > bottom) bottom = y
                }
                x += stride
            }
            y += stride
        }
        if (right < 0) return null
        return Bounds(left, top, right, bottom, count, stride)
    }

    private fun logState(module: XposedModule, state: String) {
        val message = "HookPoint[clockfont_matting_probe] state=$state"
        Log.w(TAG, message)
        module.log(Log.WARN, TAG, message)
    }
}
