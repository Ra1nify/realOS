package io.github.ra1nify.realos.mydevices

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import io.github.ra1nify.realos.BuildConfig
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.io.File
import java.io.FileOutputStream

/**
 * UID-verified Binder bridge serving HA snapshots, service calls, and cached icons to com.heytap.mydevices.
 */
class MyDevicesBridgeProvider : ContentProvider() {

    private companion object {
        private const val TAG = "RealOS-MyDevicesBridgeProvider"
        private const val ICON_CACHE_DIR = "mydevices_icons"
        private const val ICON_SIZE_PX = 128
    }

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (!BuildConfig.SCOPE_MY_DEVICES) return Bundle.EMPTY
        if (!isTrustedCaller()) {
            Log.w(TAG, "Rejected untrusted caller uid=${Binder.getCallingUid()} for method=$method")
            return Bundle.EMPTY
        }
        val appContext = context?.applicationContext ?: return Bundle.EMPTY

        return when (method) {
            MyDevicesContract.METHOD_GET_SNAPSHOT -> handleGetSnapshot(appContext)
            MyDevicesContract.METHOD_EXECUTE_ACTION -> handleExecuteAction(appContext, extras)
            MyDevicesContract.METHOD_UNSELECT_DEVICE -> handleUnselectDevice(appContext, extras)
            MyDevicesContract.METHOD_OPEN_SOURCE_APP -> handleOpenSourceApp(appContext, extras)
            MyDevicesContract.METHOD_SYNC_HA_CONTEXT -> handleSyncHaContext(appContext, extras)
            MyDevicesContract.METHOD_REFRESH_HA_SENSORS -> handleRefreshHaSensors(appContext, extras)
            else -> Bundle.EMPTY
        }
    }

    private fun handleGetSnapshot(context: Context): Bundle {
        val (enabled, snapshot) = MyDevicesSyncManager.getCurrentSnapshotForHost(context)
        val json = if (enabled) SmartDevice.toJsonArray(snapshot, MyDevicesContract.MAX_SELECTED_ENTITIES) else "[]"
        Log.d(TAG, "get_snapshot enabled=$enabled count=${snapshot.size}")
        return Bundle().apply {
            putBoolean(MyDevicesContract.EXTRA_OK, true)
            putBoolean(MyDevicesContract.EXTRA_ENABLED, enabled)
            putString(MyDevicesContract.EXTRA_SNAPSHOT_JSON, json)
            putLong(MyDevicesContract.EXTRA_UPDATED_AT_MS, System.currentTimeMillis())
        }
    }

    private fun handleExecuteAction(context: Context, extras: Bundle?): Bundle {
        val entityId = extras?.getString(MyDevicesContract.EXTRA_ENTITY_ID)?.trim().orEmpty()
        val actionWire = extras?.getString(MyDevicesContract.EXTRA_ACTION)?.trim().orEmpty()
        val action = SmartActionType.fromWire(actionWire)
        val value = extras?.getString(MyDevicesContract.EXTRA_VALUE)
        val mode = extras?.getString(MyDevicesContract.EXTRA_MODE)
        if (entityId.isEmpty() || action == null) {
            return Bundle().apply {
                putBoolean(MyDevicesContract.EXTRA_OK, false)
                putString(MyDevicesContract.EXTRA_ERROR, "Invalid action arguments")
            }
        }
        val (ok, error) = MyDevicesSyncManager.executeActionBlocking(context, entityId, action, value, mode)
        Log.d(TAG, "execute_action entity=$entityId action=${action.wireName} ok=$ok err=$error")
        return Bundle().apply {
            putBoolean(MyDevicesContract.EXTRA_OK, ok)
            putString(MyDevicesContract.EXTRA_ERROR, error)
        }
    }

    private fun handleUnselectDevice(context: Context, extras: Bundle?): Bundle {
        val entityId = extras?.getString(MyDevicesContract.EXTRA_ENTITY_ID)?.trim().orEmpty()
        val ok = entityId.isNotEmpty() && MyDevicesSyncManager.unselectEntityFromHost(context, entityId)
        return Bundle().apply {
            putBoolean(MyDevicesContract.EXTRA_OK, ok)
        }
    }

    private fun handleOpenSourceApp(context: Context, extras: Bundle?): Bundle {
        val entityId = extras?.getString(MyDevicesContract.EXTRA_ENTITY_ID)?.trim().orEmpty()
        val ok = entityId.isNotEmpty() && MyDevicesSyncManager.openSourceApp(context, entityId)
        return Bundle().apply {
            putBoolean(MyDevicesContract.EXTRA_OK, ok)
        }
    }

    private fun handleSyncHaContext(context: Context, extras: Bundle?): Bundle {
        if (!MyDevicesConfig.isHaSensorSyncEnabled(context)) {
            return Bundle().apply { putBoolean(MyDevicesContract.EXTRA_OK, false) }
        }
        val json = extras?.getString(MyDevicesContract.EXTRA_HA_CONTEXT_JSON)?.trim().orEmpty()
        if (json.isEmpty() || json.length > MyDevicesContract.MAX_JSON_LENGTH) {
            return Bundle().apply { putBoolean(MyDevicesContract.EXTRA_OK, false) }
        }
        MyDevicesConfig.saveHaContextJson(context, json)
        val merged = MyDevicesConfig.mergeHaContextIntoSelectedControls(context, json)
        if (merged) {
            MyDevicesSyncManager.refreshLocalProjection(context)
        }
        Log.d(TAG, "sync_ha_context len=${json.length} merged=$merged")
        return Bundle().apply {
            putBoolean(MyDevicesContract.EXTRA_OK, true)
        }
    }

    private fun handleRefreshHaSensors(context: Context, extras: Bundle?): Bundle {
        if (!MyDevicesConfig.isHaSensorSyncEnabled(context)) {
            return Bundle().apply { putBoolean(MyDevicesContract.EXTRA_OK, false) }
        }
        val deviceId = extras?.getString(MyDevicesContract.EXTRA_HA_DEVICE_ID)?.trim().orEmpty()
        val intent = Intent(MyDevicesContract.ACTION_REFRESH_HA_SENSORS).apply {
            setPackage(MyDevicesContract.HOME_ASSISTANT_PACKAGE)
            if (deviceId.isNotEmpty()) {
                putExtra(MyDevicesContract.EXTRA_HA_DEVICE_ID, deviceId)
            }
        }
        runCatching { context.sendBroadcast(intent) }
            .onFailure { Log.w(TAG, "refresh_ha_sensors broadcast failed: ${it.message}") }
        return Bundle().apply {
            putBoolean(MyDevicesContract.EXTRA_OK, true)
        }
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        if (!BuildConfig.SCOPE_MY_DEVICES || !isTrustedCaller()) return null
        if (mode != "r") return null
        val appContext = context?.applicationContext ?: return null
        val segments = uri.pathSegments
        if (segments.size < 3 || segments[0] != MyDevicesContract.PATH_ICON) return null

        val domain = SmartDeviceDomain.fromWire(segments[1]) ?: return null
        val state = segments[2].lowercase()
        val iconFile = ensureIconPng(appContext, domain, state) ?: return null
        val pfd = ParcelFileDescriptor.open(iconFile, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0L, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    private fun ensureIconPng(context: Context, domain: SmartDeviceDomain, state: String): File? {
        val dir = File(context.cacheDir, ICON_CACHE_DIR).apply { if (!exists()) mkdirs() }
        val normalizedState = when (state) {
            "on", "off", "offline" -> state
            else -> "off"
        }
        val file = File(dir, "ha_v1_${domain.wireName}_$normalizedState.png")
        if (file.exists() && file.length() > 0L) return file

        return runCatching {
            val bitmap = renderDomainIconBitmap(domain, normalizedState)
            try {
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            } finally {
                bitmap.recycle()
            }
            file
        }.onFailure {
            Log.w(TAG, "Failed to render icon ${domain.wireName}/$normalizedState: ${it.message}")
        }.getOrNull()
    }

    private fun renderDomainIconBitmap(domain: SmartDeviceDomain, state: String): Bitmap {
        val size = ICON_SIZE_PX.toFloat()
        val bitmap = Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val isOn = state == "on"
        val isOffline = state == "offline"
        val bgColor = when {
            isOffline -> Color.rgb(0xEC, 0xEE, 0xF2)
            !isOn -> Color.rgb(0xF1, 0xF4, 0xF9)
            domain == SmartDeviceDomain.LIGHT -> Color.rgb(0xFF, 0xF3, 0xD6)
            domain == SmartDeviceDomain.CLIMATE -> Color.rgb(0xE1, 0xF2, 0xFF)
            domain == SmartDeviceDomain.SENSOR -> Color.rgb(0xE4, 0xF6, 0xEB)
            else -> Color.rgb(0xE7, 0xF0, 0xFF)
        }
        val fgColor = when {
            isOffline -> Color.rgb(0x98, 0xA2, 0xB3)
            !isOn -> Color.rgb(0x5B, 0x67, 0x7A)
            domain == SmartDeviceDomain.LIGHT -> Color.rgb(0xF5, 0x9E, 0x0B)
            domain == SmartDeviceDomain.CLIMATE -> Color.rgb(0x02, 0x84, 0xC7)
            domain == SmartDeviceDomain.SENSOR -> Color.rgb(0x16, 0xA3, 0x4A)
            else -> Color.rgb(0x25, 0x63, 0xEB)
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
        canvas.drawRoundRect(RectF(6f, 6f, size - 6f, size - 6f), 32f, 32f, bgPaint)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgColor
            style = Paint.Style.STROKE
            strokeWidth = 7f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgColor
            style = Paint.Style.FILL
        }

        val cx = size / 2f
        val cy = size / 2f
        when (domain) {
            SmartDeviceDomain.LIGHT -> {
                canvas.drawCircle(cx, cy - 6f, 20f, if (isOn) fillPaint else strokePaint)
                canvas.drawLine(cx - 10f, cy + 20f, cx + 10f, cy + 20f, strokePaint)
                canvas.drawLine(cx - 8f, cy + 29f, cx + 8f, cy + 29f, strokePaint)
            }
            SmartDeviceDomain.SWITCH -> {
                canvas.drawRoundRect(RectF(cx - 24f, cy - 24f, cx + 24f, cy + 24f), 10f, 10f, strokePaint)
                canvas.drawCircle(cx, cy, if (isOn) 9f else 6f, if (isOn) fillPaint else strokePaint)
            }
            SmartDeviceDomain.CLIMATE -> {
                canvas.drawRoundRect(RectF(cx - 28f, cy - 16f, cx + 28f, cy + 12f), 10f, 10f, strokePaint)
                canvas.drawLine(cx - 18f, cy + 22f, cx - 14f, cy + 28f, strokePaint)
                canvas.drawLine(cx, cy + 22f, cx, cy + 29f, strokePaint)
                canvas.drawLine(cx + 18f, cy + 22f, cx + 14f, cy + 28f, strokePaint)
            }
            SmartDeviceDomain.COVER -> {
                canvas.drawLine(cx - 28f, cy - 22f, cx + 28f, cy - 22f, strokePaint)
                canvas.drawRect(RectF(cx - 24f, cy - 22f, cx - 5f, cy + 22f), strokePaint)
                canvas.drawRect(RectF(cx + 5f, cy - 22f, cx + 24f, cy + 22f), strokePaint)
            }
            SmartDeviceDomain.SENSOR -> {
                val path = Path().apply {
                    moveTo(cx - 26f, cy + 8f)
                    lineTo(cx - 12f, cy - 14f)
                    lineTo(cx + 4f, cy + 4f)
                    lineTo(cx + 24f, cy - 20f)
                }
                canvas.drawPath(path, strokePaint)
                canvas.drawCircle(cx + 24f, cy - 20f, 5f, fillPaint)
            }
            SmartDeviceDomain.LOCK -> {
                val shackle = RectF(cx - 14f, cy - 28f, cx + 14f, cy)
                canvas.drawArc(shackle, 180f, 180f, false, strokePaint)
                canvas.drawRoundRect(RectF(cx - 22f, cy - 6f, cx + 22f, cy + 26f), 8f, 8f, strokePaint)
                canvas.drawCircle(cx, cy + 10f, 5f, fillPaint)
            }
        }
        return bitmap
    }

    private fun isTrustedCaller(): Boolean = runCatching {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) return true
        val ctx = context ?: return false
        val packages = ctx.packageManager.getPackagesForUid(uid) ?: return false
        packages.any { it in MyDevicesContract.TRUSTED_CALLER_PACKAGES }
    }.getOrDefault(false)

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? =
        if (uri.pathSegments.firstOrNull() == MyDevicesContract.PATH_ICON) "image/png" else null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}
