package io.github.ra1nify.realos.clockfont

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import io.github.ra1nify.realos.xposed.loader.SpecPackages
import java.io.File

/**
 * Read-only clock-font provider. Hosts read metadata and TTF files; writes are unsupported.
 *
 * The provider is exported because the clock hosts read it without a shared signature, so it
 * accepts only the module's own process and the clock-font host packages.
 */
class ClockFontProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val context = context ?: return null
        if (uri.pathSegments.firstOrNull() != ClockFontContract.PATH_FONTS) return null
        if (!isTrustedCaller(context)) return null

        val id = uri.pathSegments.getOrNull(1)
        // Hidden entries remain resolvable.
        val records = if (id != null) {
            listOfNotNull(ClockFontStore.find(context, id, includeHidden = true))
        } else {
            ClockFontStore.list(context, includeHidden = true)
        }

        val columns = projection?.map { it }?.toTypedArray()
            ?: arrayOf(
                ClockFontContract.COLUMN_ID,
                ClockFontContract.COLUMN_DISPLAY_NAME,
                ClockFontContract.COLUMN_TYPE,
                ClockFontContract.COLUMN_DYNAMIC_WEIGHT,
                ClockFontContract.COLUMN_HIDDEN,
                ClockFontContract.COLUMN_SIZE_BYTES,
                ClockFontContract.COLUMN_SHA256
            )
        val cursor = MatrixCursor(columns)
        for (record in records) {
            val row = arrayOfNulls<Any>(columns.size)
            for ((index, column) in columns.withIndex()) {
                row[index] = when (column) {
                    ClockFontContract.COLUMN_ID -> record.id
                    ClockFontContract.COLUMN_DISPLAY_NAME -> record.displayName
                    ClockFontContract.COLUMN_TYPE -> record.type.wireValue
                    ClockFontContract.COLUMN_DYNAMIC_WEIGHT -> if (record.dynamicWeight) 1 else 0
                    ClockFontContract.COLUMN_HIDDEN -> if (record.hidden) 1 else 0
                    ClockFontContract.COLUMN_SIZE_BYTES -> record.sizeBytes
                    ClockFontContract.COLUMN_SHA256 -> record.sha256
                    else -> null
                }
            }
            cursor.addRow(row)
        }
        return cursor
    }

    override fun getType(uri: Uri): String = ClockFontContract.MIME_TYPE

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r") return null
        val context = context ?: return null
        if (uri.pathSegments.firstOrNull() != ClockFontContract.PATH_FONTS) return null
        if (!isTrustedCaller(context)) return null
        val id = uri.pathSegments.getOrNull(1) ?: return null
        val record = ClockFontStore.find(context, id, includeHidden = true) ?: return null
        val file: File = ClockFontStore.fontFile(context, record)
        if (!file.isFile) return null
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /**
     * The module's own process, the platform uid the clock hosts run under, and any host package
     * that happens to run under its own uid.
     */
    private fun isTrustedCaller(context: Context): Boolean {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) return true
        if (uid == Process.ROOT_UID || uid == Process.SHELL_UID) return true
        // SystemUI, Wallpapers, Launcher and AOD are platform apps.
        if (uid == Process.SYSTEM_UID) return true
        val packages = context.packageManager.getPackagesForUid(uid) ?: return false
        return packages.any { it in SpecPackages.CLOCK_FONT_HOSTS }
    }

    // Read-only provider: remote callers get a no-op instead of an exception.
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0
}
