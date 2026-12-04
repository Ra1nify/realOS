package io.github.ra1nify.realos.launcher

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import io.github.ra1nify.realos.util.RealOSLog as Log
import org.json.JSONObject
import java.io.File

/** Receives the launcher's official widget catalog snapshot. */
class LauncherWidgetCatalogProvider : ContentProvider() {

    private companion object {
        private const val TAG = "RealOS-WidgetCatalogProvider"
    }

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (method != LauncherWidgetCatalogContract.METHOD_PUT) return Bundle.EMPTY
        if (!isTrustedCaller()) {
            Log.w(TAG, "rejected widget catalog write from untrusted uid")
            return Bundle.EMPTY
        }
        val json = extras?.getString(LauncherWidgetCatalogContract.KEY_JSON) ?: return Bundle.EMPTY
        if (json.length > LauncherWidgetCatalogContract.MAX_JSON_LENGTH) return Bundle.EMPTY
        val context = context ?: return Bundle.EMPTY
        val ok = runCatching {
            JSONObject(json)
            val file = File(context.filesDir, LauncherWidgetCatalogContract.FILE_NAME)
            val temp = File(context.filesDir, "${LauncherWidgetCatalogContract.FILE_NAME}.tmp")
            temp.writeText(json)
            if (!temp.renameTo(file)) {
                file.writeText(json)
                temp.delete()
            }
            true
        }.getOrDefault(false)
        return Bundle().apply {
            putBoolean(LauncherWidgetCatalogContract.KEY_OK, ok)
        }
    }

    /** Only the launcher host and this app may write the catalog. */
    private fun isTrustedCaller(): Boolean = runCatching {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) return true
        val context = context ?: return false
        val packages = context.packageManager.getPackagesForUid(uid) ?: return false
        packages.any { it in LauncherWidgetCatalogContract.TRUSTED_PACKAGES }
    }.getOrDefault(false)

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}
