package io.github.ra1nify.realos.launcher

import android.net.Uri
import io.github.ra1nify.realos.BuildConfig
import io.github.ra1nify.realos.xposed.loader.SpecPackages

/** Shared contract between the launcher catalog hook and the realOS widget page. */
object LauncherWidgetCatalogContract {

    const val AUTHORITY = "${BuildConfig.APPLICATION_ID}.launcherwidgetcatalog"
    const val METHOD_PUT = "put_catalog"
    const val KEY_JSON = "json"
    const val KEY_OK = "ok"
    const val FILE_NAME = "launcher_widget_catalog.json"
    const val MAX_JSON_LENGTH = 512 * 1024

    /** UIDs allowed to write the catalog: the launcher host only. */
    val TRUSTED_PACKAGES: Set<String> = SpecPackages.LAUNCHER_VARIANTS

    fun uri(): Uri = Uri.parse("content://$AUTHORITY")
}
