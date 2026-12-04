package io.github.ra1nify.realos.launcher

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Process
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale

/** One widget provider selectable for combination mode. */
data class LauncherWidgetEntry(
    val key: String,
    val label: String,
    val packageName: String,
    val icon: Bitmap?,
    val preview: Bitmap?,
    val kind: String,
    val spanX: Int,
    val spanY: Int,
)

/** Widget providers of one app, grouped for the selection page. */
data class LauncherWidgetGroup(
    val packageName: String,
    val label: String,
    val icon: Bitmap?,
    val widgets: List<LauncherWidgetEntry>,
)

/** Lists the widget providers installed for the current user. */
object LauncherWidgetRepository {

    private const val ICON_SIZE = 96
    private const val PREVIEW_MAX_SIZE = 320
    private const val CACHE_VERSION = 2
    private const val CACHE_FILE = "launcher_widget_cache.json"
    private const val PREVIEW_DIR = "launcher_widget_previews"
    private const val GRID_COLUMNS = 4
    private const val MAX_SPAN_X = 4
    private const val MAX_SPAN_Y = 4
    private const val DRAWER_SIDE_PADDING_DP = 16

    fun loadGroups(context: Context): List<LauncherWidgetGroup> {
        val installed = loadInstalled(context)
        val catalog = readCatalog(context, installed)
        if (!catalog.isNullOrEmpty()) return mergeInstalled(context, catalog, installed)
        return installedGroups(context, installed)
    }

    private data class InstalledWidget(
        val key: String,
        val label: String,
        val packageName: String,
        val spanX: Int,
        val spanY: Int,
        val preview: Bitmap?,
    )

    private data class CachedWidget(
        val key: String,
        val label: String,
        val spanX: Int,
        val spanY: Int,
        val kind: String,
        val preview: String?,
    )

    private data class CachedPackage(
        val versionCode: Long,
        val widgets: List<CachedWidget>,
    )

    private fun loadInstalled(context: Context): List<InstalledWidget> {
        val packageManager = context.packageManager
        val packages = runCatching { packageManager.getInstalledPackages(0) }
            .getOrDefault(emptyList())
        val versionCodes = packages.associate { it.packageName to it.longVersionCode }
        val cache = readCache(context)
        val previewDir = File(context.filesDir, PREVIEW_DIR).apply { mkdirs() }
        val nextCache = HashMap<String, CachedPackage>()
        val result = ArrayList<InstalledWidget>()

        val firstRun = cache.isEmpty()
        val allProviders = if (firstRun) {
            runCatching {
                AppWidgetManager.getInstance(context).getInstalledProviders()
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val firstRunGroups = allProviders.groupBy { it.provider?.packageName ?: "" }

        versionCodes.forEach { (packageName, versionCode) ->
            val cached = cache[packageName]
            val widgets = when {
                cached != null && cached.versionCode == versionCode -> cached.widgets
                firstRun -> scanProviders(
                    context,
                    firstRunGroups[packageName].orEmpty(),
                    previewDir,
                )
                else -> scanPackage(context, packageName, previewDir)
            }
            nextCache[packageName] = CachedPackage(versionCode, widgets)
            widgets.forEach { widget ->
                result += InstalledWidget(
                    key = widget.key,
                    label = widget.label,
                    packageName = packageName,
                    spanX = widget.spanX,
                    spanY = widget.spanY,
                    preview = decodePreview(previewDir, widget.preview),
                )
            }
        }

        if (nextCache != cache) writeCache(context, nextCache)
        cleanupPreviews(previewDir, nextCache)
        return result
    }

    private fun scanPackage(
        context: Context,
        packageName: String,
        previewDir: File,
    ): List<CachedWidget> {
        val providers = runCatching {
            AppWidgetManager.getInstance(context)
                .getInstalledProvidersForPackage(packageName, Process.myUserHandle())
        }.getOrDefault(emptyList())
        return scanProviders(context, providers, previewDir)
    }

    private fun scanProviders(
        context: Context,
        providers: List<AppWidgetProviderInfo>,
        previewDir: File,
    ): List<CachedWidget> {
        val packageManager = context.packageManager
        val density = context.resources.displayMetrics.densityDpi
        val cellWidth = drawerCellWidth(context)
        return providers.mapNotNull { info ->
            val provider = info.provider ?: return@mapNotNull null
            val key = provider.flattenToString()
            val label = runCatching { info.loadLabel(packageManager) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: provider.packageName
            val preview = runCatching { info.loadPreviewImage(context, density) }
                .getOrNull()
                ?.toPreviewBitmap(PREVIEW_MAX_SIZE)
            CachedWidget(
                key = key,
                label = label,
                spanX = spanOf(info.minWidth, cellWidth, MAX_SPAN_X),
                spanY = spanOf(info.minHeight, cellWidth, MAX_SPAN_Y),
                kind = "widget",
                preview = preview?.let { savePreview(previewDir, key, it) },
            )
        }.sortedBy { it.label.lowercase(Locale.ROOT) }
    }

    /** Drawer cell width: screen width minus the drawer side padding, split across the grid. */
    private fun drawerCellWidth(context: Context): Int {
        val metrics = context.resources.displayMetrics
        val sidePadding = (DRAWER_SIDE_PADDING_DP * metrics.density).toInt()
        val usable = (metrics.widthPixels - sidePadding * 2).coerceAtLeast(metrics.widthPixels / 2)
        return (usable / GRID_COLUMNS).coerceAtLeast(1)
    }

    /** Mirrors the host span rule: one cell per started cell size, clamped to the grid. */
    private fun spanOf(sizePx: Int, cellSizePx: Int, maxSpan: Int): Int {
        if (sizePx <= 0) return 1
        val span = (sizePx + cellSizePx - 1) / cellSizePx
        return span.coerceIn(1, maxSpan)
    }

    private fun installedGroups(
        context: Context,
        installed: List<InstalledWidget>,
    ): List<LauncherWidgetGroup> {
        val packageManager = context.packageManager
        return installed.groupBy { it.packageName }
            .map { (packageName, widgets) ->
                LauncherWidgetGroup(
                    packageName = packageName,
                    label = appLabel(packageManager, packageName),
                    icon = appIcon(packageManager, packageName),
                    widgets = widgets.map { widget ->
                        LauncherWidgetEntry(
                            key = widget.key,
                            label = widget.label,
                            packageName = packageName,
                            icon = appIcon(packageManager, packageName),
                            preview = widget.preview,
                            kind = "widget",
                            spanX = widget.spanX,
                            spanY = widget.spanY,
                        )
                    }.sortedBy { it.label.lowercase(Locale.ROOT) },
                )
            }
            .sortedBy { it.label.lowercase(Locale.ROOT) }
    }

    private fun mergeInstalled(
        context: Context,
        catalog: List<LauncherWidgetGroup>,
        installed: List<InstalledWidget>,
    ): List<LauncherWidgetGroup> {
        val catalogKeys = catalog.flatMapTo(HashSet()) { group -> group.widgets.map { it.key } }
        val missing = installed.filter { it.key !in catalogKeys }
        if (missing.isEmpty()) return catalog
        val packageManager = context.packageManager
        val groups = catalog.toMutableList()
        missing.groupBy { it.packageName }.forEach { (packageName, widgets) ->
            val entries = widgets.map { widget ->
                LauncherWidgetEntry(
                    key = widget.key,
                    label = widget.label,
                    packageName = packageName,
                    icon = appIcon(packageManager, packageName),
                    preview = widget.preview,
                    kind = "widget",
                    spanX = widget.spanX,
                    spanY = widget.spanY,
                )
            }.sortedBy { it.label.lowercase(Locale.ROOT) }
            val index = groups.indexOfFirst { it.packageName == packageName }
            if (index >= 0) {
                val group = groups[index]
                groups[index] = group.copy(
                    widgets = (group.widgets + entries).sortedBy {
                        it.label.lowercase(Locale.ROOT)
                    }
                )
            } else {
                groups += LauncherWidgetGroup(
                    packageName = packageName,
                    label = appLabel(packageManager, packageName),
                    icon = appIcon(packageManager, packageName),
                    widgets = entries,
                )
            }
        }
        return groups.sortedBy { it.label.lowercase(Locale.ROOT) }
    }

    private fun readCatalog(
        context: Context,
        installed: List<InstalledWidget>,
    ): List<LauncherWidgetGroup>? {
        val file = File(context.filesDir, LauncherWidgetCatalogContract.FILE_NAME)
        if (!file.exists()) return null
        val raw = runCatching { file.readText() }.getOrNull() ?: return null
        if (raw.isBlank()) return null
        return runCatching {
            val packageManager = context.packageManager
            val installedByKey = installed.associateBy { it.key }
            val root = JSONObject(raw)
            val groupsJson = root.optJSONArray("groups") ?: return null
            val groups = ArrayList<LauncherWidgetGroup>()
            for (index in 0 until groupsJson.length()) {
                val groupJson = groupsJson.optJSONObject(index) ?: continue
                val packageName = groupJson.optString("packageName")
                    .takeIf { it.isNotBlank() } ?: continue
                val widgetsJson = groupJson.optJSONArray("widgets") ?: continue
                val widgets = ArrayList<LauncherWidgetEntry>()
                for (widgetIndex in 0 until widgetsJson.length()) {
                    val widgetJson = widgetsJson.optJSONObject(widgetIndex) ?: continue
                    val key = widgetJson.optString("key").takeIf { it.isNotBlank() } ?: continue
                    val kind = widgetJson.optString("kind", "widget")
                    val label = widgetJson.optString("label").takeIf { it.isNotBlank() } ?: key
                    val installedWidget = installedByKey[key]
                    widgets += LauncherWidgetEntry(
                        key = key,
                        label = label,
                        packageName = packageName,
                        icon = appIcon(packageManager, packageName),
                        preview = installedWidget?.preview,
                        kind = kind,
                        spanX = widgetJson.optInt("spanX", 1).coerceIn(1, 4),
                        spanY = widgetJson.optInt("spanY", 1).coerceIn(1, 4),
                    )
                }
                if (widgets.isEmpty()) continue
                groups += LauncherWidgetGroup(
                    packageName = packageName,
                    label = groupJson.optString("label").takeIf { it.isNotBlank() }
                        ?: appLabel(packageManager, packageName),
                    icon = appIcon(packageManager, packageName),
                    widgets = widgets.sortedBy { it.label.lowercase(Locale.ROOT) },
                )
            }
            groups.sortedBy { it.label.lowercase(Locale.ROOT) }
        }.getOrNull()
    }

    private fun readCache(context: Context): Map<String, CachedPackage> {
        val file = File(context.filesDir, CACHE_FILE)
        if (!file.exists()) return emptyMap()
        val raw = runCatching { file.readText() }.getOrNull() ?: return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            if (root.optInt("version") != CACHE_VERSION) return emptyMap()
            val packagesJson = root.optJSONObject("packages") ?: return emptyMap()
            val result = HashMap<String, CachedPackage>()
            packagesJson.keys().forEach { packageName ->
                val packageJson = packagesJson.optJSONObject(packageName) ?: return@forEach
                val widgetsJson = packageJson.optJSONArray("widgets") ?: JSONArray()
                val widgets = ArrayList<CachedWidget>()
                for (index in 0 until widgetsJson.length()) {
                    val widgetJson = widgetsJson.optJSONObject(index) ?: continue
                    val key = widgetJson.optString("key").takeIf { it.isNotBlank() } ?: continue
                    widgets += CachedWidget(
                        key = key,
                        label = widgetJson.optString("label").takeIf { it.isNotBlank() } ?: key,
                        spanX = widgetJson.optInt("spanX", 1).coerceIn(1, 4),
                        spanY = widgetJson.optInt("spanY", 1).coerceIn(1, 4),
                        kind = widgetJson.optString("kind", "widget"),
                        preview = widgetJson.optString("preview").takeIf { it.isNotBlank() },
                    )
                }
                result[packageName] = CachedPackage(
                    versionCode = packageJson.optLong("versionCode", -1L),
                    widgets = widgets,
                )
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun writeCache(context: Context, packages: Map<String, CachedPackage>) {
        runCatching {
            val root = JSONObject().apply {
                put("version", CACHE_VERSION)
                put(
                    "packages",
                    JSONObject().apply {
                        packages.forEach { (packageName, cached) ->
                            put(
                                packageName,
                                JSONObject().apply {
                                    put("versionCode", cached.versionCode)
                                    put(
                                        "widgets",
                                        JSONArray().apply {
                                            cached.widgets.forEach { widget ->
                                                put(
                                                    JSONObject().apply {
                                                        put("key", widget.key)
                                                        put("label", widget.label)
                                                        put("spanX", widget.spanX)
                                                        put("spanY", widget.spanY)
                                                        put("kind", widget.kind)
                                                        if (widget.preview != null) {
                                                            put("preview", widget.preview)
                                                        }
                                                    }
                                                )
                                            }
                                        },
                                    )
                                },
                            )
                        }
                    },
                )
            }
            val file = File(context.filesDir, CACHE_FILE)
            val temp = File(context.filesDir, "$CACHE_FILE.tmp")
            temp.writeText(root.toString())
            if (!temp.renameTo(file)) {
                file.writeText(root.toString())
                temp.delete()
            }
        }
    }

    private fun savePreview(dir: File, key: String, bitmap: Bitmap): String {
        val name = previewName(key)
        val file = File(dir, name)
        if (!file.exists()) {
            runCatching {
                FileOutputStream(file).use { output ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                }
            }
        }
        return name
    }

    private fun decodePreview(dir: File, name: String?): Bitmap? {
        if (name.isNullOrBlank()) return null
        val file = File(dir, name)
        if (!file.exists()) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    private fun previewName(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) } + ".png"
    }

    private fun cleanupPreviews(dir: File, packages: Map<String, CachedPackage>) {
        val referenced = packages.values
            .flatMapTo(HashSet()) { cached -> cached.widgets.mapNotNull { it.preview } }
        dir.listFiles()?.forEach { file ->
            if (file.name !in referenced) file.delete()
        }
    }

    private fun Drawable.toPreviewBitmap(maxSize: Int): Bitmap {
        val width = intrinsicWidth.takeIf { it > 0 } ?: maxSize
        val height = intrinsicHeight.takeIf { it > 0 } ?: maxSize
        val factor = minOf(
            maxSize.toFloat() / width,
            maxSize.toFloat() / height,
            1f,
        )
        val targetWidth = (width * factor).toInt().coerceAtLeast(1)
        val targetHeight = (height * factor).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        setBounds(0, 0, targetWidth, targetHeight)
        draw(Canvas(bitmap))
        return bitmap
    }

    private fun appLabel(packageManager: PackageManager, packageName: String): String =
        runCatching {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(packageName)

    private fun appIcon(packageManager: PackageManager, packageName: String): Bitmap? =
        runCatching {
            packageManager.getApplicationIcon(packageName).toBitmap(ICON_SIZE)
        }.getOrNull()

    private fun Drawable.toBitmap(size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        setBounds(0, 0, size, size)
        draw(Canvas(bitmap))
        return bitmap
    }
}
