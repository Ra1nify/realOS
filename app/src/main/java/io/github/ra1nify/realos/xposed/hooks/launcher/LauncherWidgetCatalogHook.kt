package io.github.ra1nify.realos.xposed.hooks.launcher

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.launcher.LauncherWidgetCatalogContract
import io.github.ra1nify.realos.util.RealOSLog as Log
import io.github.ra1nify.realos.util.ModuleTeardown
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Forwards the launcher's official widget catalog to the realOS widget page. */
object LauncherWidgetCatalogHook {

    private const val TAG = "RealOS-LauncherWidgetCatalog"
    private const val MAX_GROUPS = 200
    private const val MAX_WIDGETS = 800

    /** Send worker; recreated after a hot reload shuts the old one down. */
    @Volatile
    private var executorRef: ExecutorService? = null

    @Volatile
    private var installed = false

    @Volatile
    private var lastJson: String? = null

    @Volatile
    private var pendingJson: String? = null

    fun install(module: XposedModule, handles: CategoryModeHandles, app: Application) {
        ModuleTeardown.register("launcher.widget-catalog") { reset() }
        if (installed) return
        val method = handles.widgetCatalogSetMethod
        val required = listOf(
            handles.widgetCatalogRowPackageField,
            handles.widgetCatalogRowWidgetsField,
            handles.widgetCatalogPackageNameField,
            handles.widgetCatalogWidgetLabelField,
            handles.widgetCatalogWidgetSpanXField,
            handles.widgetCatalogWidgetSpanYField,
            handles.widgetCatalogWidgetInfoField,
            handles.widgetCatalogWidgetCardField,
            handles.widgetCatalogProviderField,
        )
        if (method == null || required.any { it == null }) {
            module.log(Log.WARN, TAG, "fail closed: widget catalog symbols unavailable")
            return
        }

        installed = true
        runCatching {
            module.hook(method).intercept { chain ->
                val result = chain.proceed()
                enqueue(chain.args.getOrNull(0), app, handles)
                LauncherCategoryModeHook.onWidgetCatalogReady(app)
                result
            }
            val launcherProviderMethod = handles.widgetCatalogLauncherProviderMethod
            val allWidgetsMethod = handles.widgetCatalogAllWidgetsMethod
            if (launcherProviderMethod != null && allWidgetsMethod != null) {
                module.hook(launcherProviderMethod).intercept { chain ->
                    val result = chain.proceed()
                    if (lastJson == null) {
                        runCatching { allWidgetsMethod.invoke(result) }
                            .getOrNull()
                            ?.let { enqueue(it, app, handles) }
                    }
                    result
                }
            }
            module.log(Log.INFO, TAG, "Installed widget catalog forwarding")
        }.onFailure {
            installed = false
            module.log(Log.WARN, TAG, "fail closed: widget catalog install failed", it)
        }
    }

    private fun enqueue(raw: Any?, app: Application, handles: CategoryModeHandles) {
        val json = runCatching { buildJson(raw, handles) }
            .onFailure { Log.w(TAG, "Failed to build the widget catalog", it) }
            .getOrNull() ?: return
        if (json == lastJson || json == pendingJson) return
        pendingJson = json
        executor().execute {
            val ok = runCatching { send(app, json) }
                .onFailure { Log.w(TAG, "Failed to send the widget catalog", it) }
                .getOrDefault(false)
            if (ok) lastJson = json
            if (pendingJson == json) pendingJson = null
        }
    }

    fun reset() {
        installed = false
        executorRef?.shutdownNow()
        executorRef = null
        lastJson = null
        pendingJson = null
    }

    private fun executor(): ExecutorService =
        executorRef ?: synchronized(this) {
            executorRef ?: Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "realos-widget-catalog").apply { isDaemon = true }
            }.also { executorRef = it }
        }

    private fun buildJson(raw: Any?, handles: CategoryModeHandles): String? {
        val rows = raw as? List<*> ?: return null
        val groups = JSONArray()
        var widgetCount = 0
        rows.forEach { row ->
            if (row == null || groups.length() >= MAX_GROUPS) return@forEach
            val packageItem = handles.widgetCatalogRowPackageField!!.get(row) ?: return@forEach
            val packageName = handles.widgetCatalogPackageNameField!!.get(packageItem) as? String
                ?: return@forEach
            if (packageName.isBlank()) return@forEach
            val widgets = handles.widgetCatalogRowWidgetsField!!.get(row) as? List<*> ?: return@forEach
            val widgetArray = JSONArray()
            widgets.forEach { widget ->
                if (widget == null || widgetCount >= MAX_WIDGETS) return@forEach
                val info = handles.widgetCatalogWidgetInfoField!!.get(widget)
                val card = handles.widgetCatalogWidgetCardField!!.get(widget)
                val label = (handles.widgetCatalogWidgetLabelField!!.get(widget) as? String)
                    ?.takeIf { it.isNotBlank() }
                    ?: packageName
                val key = when {
                    info != null -> {
                        val provider = handles.widgetCatalogProviderField!!.get(info) as? ComponentName
                            ?: return@forEach
                        provider.flattenToString()
                    }
                    card != null -> "card:$packageName:$label"
                    else -> return@forEach
                }
                widgetArray.put(
                    JSONObject().apply {
                        put("key", key)
                        put("label", label)
                        put("kind", if (card != null) "card" else "widget")
                        put("spanX", handles.widgetCatalogWidgetSpanXField!!.getInt(widget))
                        put("spanY", handles.widgetCatalogWidgetSpanYField!!.getInt(widget))
                    }
                )
                widgetCount++
            }
            if (widgetArray.length() == 0) return@forEach
            groups.put(
                JSONObject().apply {
                    put("packageName", packageName)
                    put("widgets", widgetArray)
                }
            )
        }
        if (groups.length() == 0) return null
        val json = JSONObject().apply {
            put("version", 1)
            put("groups", groups)
        }.toString()
        if (json.length > LauncherWidgetCatalogContract.MAX_JSON_LENGTH) {
            Log.w(TAG, "widget catalog too large: ${json.length} bytes")
            return null
        }
        return json
    }

    private fun send(app: Application, json: String): Boolean {
        val result = app.contentResolver.call(
            LauncherWidgetCatalogContract.uri(),
            LauncherWidgetCatalogContract.METHOD_PUT,
            null,
            Bundle().apply {
                putString(LauncherWidgetCatalogContract.KEY_JSON, json)
            },
        )
        val ok = result?.getBoolean(LauncherWidgetCatalogContract.KEY_OK) == true
        Log.i(TAG, "Forwarded widget catalog: ${json.length} bytes, ok=$ok")
        return ok
    }
}
