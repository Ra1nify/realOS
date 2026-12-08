package io.github.ra1nify.realos.xposed.hooks.clockfont

import android.content.Context
import io.github.ra1nify.realos.clockfont.ClockFontContract
import java.io.File

/** SystemUI variant file naming and atomic write. */
internal object ClockFontSystemVariantFiles {

    private const val PREFIX = "clockfont_sys_"
    private const val VERSION = 2

    /** Matches the import limit, so every importable font also has a SystemUI variant. */
    val MAX_BYTES: Int = ClockFontContract.MAX_FILE_BYTES.toInt()

    fun file(context: Context, profileTag: String, id: String): File = File(
        context.cacheDir,
        "${PREFIX}${VERSION}_${profileTag}_$id.ttf"
    )

    fun writeAtomically(file: File, bytes: ByteArray): Boolean {
        val dir = file.parentFile ?: return false
        if (!dir.exists() && !dir.mkdirs()) return false
        return runCatching {
            val temp = File(dir, file.name + ".tmp")
            temp.writeBytes(bytes)
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
            true
        }.getOrDefault(false)
    }
}
