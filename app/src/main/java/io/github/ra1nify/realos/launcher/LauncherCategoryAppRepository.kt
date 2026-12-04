package io.github.ra1nify.realos.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.UserManager
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.util.Locale

/** One selectable launcher activity in the custom-group editor. */
data class LauncherCategoryAppEntry(
    val key: String,
    val componentName: ComponentName?,
    val packageName: String,
    val label: String,
    val userId: Int,
    val icon: Bitmap?,
    val isMultiOpen: Boolean,
    val subtitle: String,
    val isStale: Boolean = false,
)

private data class LoadedCategoryApp(
    val key: String,
    val componentName: ComponentName,
    val packageName: String,
    val label: String,
    val userId: Int,
    val icon: Bitmap?,
)

/** Best-effort launcher activity, icon and custom-label loader for the group editor. */
object LauncherCategoryAppRepository {

    private const val TAG = "RealOS-LauncherCategoryApps"
    private const val APP_EDIT_URI = "content://com.android.launcher.settings/desktopappedit"
    private const val MULTI_APP_MANAGER_CLASS = "com.oplus.multiapp.OplusMultiAppManager"

    private var customTitleLookupEnabled = true
    private val aliasCache = HashMap<String, String?>()

    fun load(context: Context): List<LauncherCategoryAppEntry> {
        aliasCache.clear()
        customTitleLookupEnabled = true
        val appContext = context.applicationContext ?: context
        val loaded = loadActivities(appContext)
        val usersByPackage = loaded.groupBy { it.packageName }
            .mapValues { (_, entries) -> entries.map { it.userId }.toSet() }
        val multiOpenPackages = usersByPackage
            .filterValues { it.size > 1 }
            .keys

        return loaded.map { entry ->
            val multiOpen = entry.packageName in multiOpenPackages
            val label = if (multiOpen) {
                multiAppAlias(appContext, entry.packageName, entry.userId)
                    ?: customTitle(appContext, entry)
                    ?: entry.label
            } else {
                entry.label
            }
            LauncherCategoryAppEntry(
                key = entry.key,
                componentName = entry.componentName,
                packageName = entry.packageName,
                label = label,
                userId = entry.userId,
                icon = entry.icon,
                isMultiOpen = multiOpen,
                subtitle = if (multiOpen) {
                    appContext.getString(
                        R.string.launcher_category_app_subtitle_multi,
                        entry.userId,
                        entry.packageName,
                    )
                } else {
                    entry.packageName
                },
            )
        }.sortedWith(
            compareBy<LauncherCategoryAppEntry> { it.label.lowercase(Locale.ROOT) }
                .thenBy { it.packageName.lowercase(Locale.ROOT) }
                .thenBy { it.userId }
                .thenBy { it.key }
        )
    }

    fun staleEntry(context: Context, key: String): LauncherCategoryAppEntry {
        val appContext = context.applicationContext ?: context
        val componentText = key.substringBeforeLast('@', key)
        val userText = key.substringAfterLast('@', "")
        val userId = USER_ID_PATTERN.find(userText)
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull()
            ?: 0
        val component = ComponentName.unflattenFromString(componentText)
        val packageName = component?.packageName
            ?: componentText.substringBefore('/', componentText)
        return LauncherCategoryAppEntry(
            key = key,
            componentName = component,
            packageName = packageName,
            label = component?.className?.substringAfterLast('.') ?: packageName,
            userId = userId,
            icon = null,
            isMultiOpen = true,
            subtitle = appContext.getString(
                R.string.launcher_category_app_subtitle_multi,
                userId,
                packageName,
            ),
            isStale = true,
        )
    }

    private fun loadActivities(context: Context): List<LoadedCategoryApp> {
        val pm = context.packageManager
        val userManager = context.getSystemService(UserManager::class.java)
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        val iconSize = (40 * context.resources.displayMetrics.density)
            .toInt()
            .coerceAtLeast(48)
        val result = ArrayList<LoadedCategoryApp>()

        if (userManager != null && launcherApps != null) {
            userManager.userProfiles.forEach { profile ->
                val activities = runCatching {
                    launcherApps.getActivityList(null, profile)
                }.getOrDefault(emptyList())
                activities.forEach { info ->
                    val user = info.user ?: profile
                    val component = info.componentName
                    val key = LauncherCategoryKeys.appKey(component, user) ?: return@forEach
                    result += LoadedCategoryApp(
                        key = key,
                        componentName = component,
                        packageName = component.packageName,
                        label = info.label?.toString()?.takeIf { it.isNotBlank() }
                            ?: component.packageName,
                        userId = user.hashCode(),
                        icon = loadIcon(info, pm, iconSize),
                    )
                }
            }
        } else {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved: List<ResolveInfo> = pm.queryIntentActivities(intent, 0)
            val user = Process.myUserHandle()
            resolved.forEach { info ->
                val activityInfo = info.activityInfo ?: return@forEach
                val component = ComponentName(activityInfo.packageName, activityInfo.name)
                val key = LauncherCategoryKeys.appKey(component, user) ?: return@forEach
                result += LoadedCategoryApp(
                    key = key,
                    componentName = component,
                    packageName = component.packageName,
                    label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() }
                        ?: component.packageName,
                    userId = user.hashCode(),
                    icon = activityInfo.loadIcon(pm)?.let(::drawableToBitmap),
                )
            }
        }

        return result.distinctBy { it.key }
    }

    private fun loadIcon(
        info: LauncherActivityInfo,
        pm: android.content.pm.PackageManager,
        iconSize: Int,
    ): Bitmap? {
        val drawable = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                info.getBadgedIcon(iconSize)
            } else {
                info.activityInfo.loadIcon(pm)
            }
        }.getOrNull() ?: runCatching { info.activityInfo.loadIcon(pm) }.getOrNull()
        return drawable?.let(::drawableToBitmap)
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap? = runCatching {
        val width = drawable.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(128) ?: 96
        val height = drawable.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(128) ?: 96
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, width, height)
        drawable.draw(Canvas(bitmap))
        bitmap
    }.getOrNull()

    private fun multiAppAlias(context: Context, packageName: String, userId: Int): String? {
        val cacheKey = "$packageName@$userId"
        if (aliasCache.containsKey(cacheKey)) return aliasCache[cacheKey]
        val clazz = runCatching { Class.forName(MULTI_APP_MANAGER_CLASS) }.getOrNull()
            ?: return null
        val instance = runCatching {
            clazz.getMethod("getInstance").invoke(null)
        }.getOrNull() ?: return null
        val method = runCatching {
            if (Build.VERSION.SDK_INT >= 38) {
                clazz.getMethod(
                    "getMultiAppAlias",
                    String::class.java,
                    Integer.TYPE,
                )
            } else {
                clazz.getMethod("getMultiAppAlias", String::class.java)
            }
        }.getOrNull() ?: return null
        val value = runCatching {
            if (Build.VERSION.SDK_INT >= 38) {
                method.invoke(instance, packageName, userId)
            } else {
                method.invoke(instance, packageName)
            }
        }.getOrNull()
        val alias = (value as? String)?.takeIf { it.isNotBlank() }
        aliasCache[cacheKey] = alias
        return alias
    }

    private fun customTitle(context: Context, entry: LoadedCategoryApp): String? {
        if (!customTitleLookupEnabled) return null
        val componentKey = "${entry.packageName}_${entry.componentName.className}_${entry.userId}"
        return runCatching {
            context.contentResolver.query(
                Uri.parse(APP_EDIT_URI),
                arrayOf("title", "tittle_status"),
                "componentName=?",
                arrayOf(componentKey),
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst() || cursor.getInt(1) != 1) {
                    null
                } else {
                    cursor.getString(0)?.takeIf { it.isNotBlank() }
                }
            }
        }.onFailure {
            customTitleLookupEnabled = false
            Log.w(TAG, "Launcher custom title lookup unavailable", it)
        }.getOrNull()
    }

    private val USER_ID_PATTERN = Regex("""UserHandle\{(-?\d+)\}""")
}
