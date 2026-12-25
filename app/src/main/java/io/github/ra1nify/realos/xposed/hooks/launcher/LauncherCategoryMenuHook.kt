package io.github.ra1nify.realos.xposed.hooks.launcher

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.AdapterView
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.BuildConfig
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.launcher.LauncherCategoryContract
import io.github.ra1nify.realos.launcher.LauncherCategoryPageActivity
import io.github.ra1nify.realos.launcher.LauncherWidgetPageActivity
import io.github.ra1nify.realos.util.ModuleResources
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Modifier

/** Adds the add-group and add-widget entries to the host all-apps popup. */
object LauncherCategoryMenuHook {

    private const val TAG = "RealOS-LauncherCategoryMenu"

    /** Marker ids; the host dispatches unknown ids as no-op, so the click hook owns these items. */
    private const val ADD_GROUP_ITEM_ID = 0x52454F53
    private const val ADD_WIDGET_ITEM_ID = 0x52454F54

    @Volatile
    private var installed = false

    @Volatile
    private var containerRef: WeakReference<Any>? = null

    @Volatile
    private var itemIdField: Field? = null

    @Volatile
    private var appendFailureLogged = false

    fun install(module: XposedModule, handles: CategoryModeHandles) {
        if (installed) return
        val itemsField = handles.categoryMenuItemsField
        val dataMethod = handles.categoryMenuDataMethod
        val popupField = handles.categoryMenuPopupField
        if (itemsField == null || dataMethod == null || popupField == null) {
            module.log(Log.WARN, TAG, "fail closed: host menu symbols unavailable")
            return
        }
        handles.couiPopupSetItemClickMethod?.let { setClick ->
            runCatching {
                module.hook(setClick).intercept { chain ->
                    val popup = chain.thisObject
                    val original = chain.args.getOrNull(0) as? android.widget.AdapterView.OnItemClickListener
                    if (original == null) {
                        chain.proceed()
                    } else {
                        val wrapped = android.widget.AdapterView.OnItemClickListener { parent, view, position, id ->
                            if (handleMenuClick(popup, position, popupField, itemsField)) {
                                (popup as? android.widget.PopupWindow)?.let { window ->
                                    if (window.isShowing) { val _ = runCatching { window.dismiss() } }
                                }
                                return@OnItemClickListener
                            }
                            original.onItemClick(parent, view, position, id)
                        }
                        chain.proceed(arrayOf<Any?>(wrapped))
                    }
                }
                module.log(Log.INFO, TAG, "Installed COUI popup click wrapper")
            }.onFailure {
                module.log(Log.WARN, TAG, "fail closed: COUI popup click wrapper failed", it)
            }
        }
        val clickMethod = if (handles.couiPopupSetItemClickMethod == null) {
            runCatching { findPopupClickMethod(popupField.type) }.getOrNull()
        } else {
            null
        }
        if (handles.couiPopupSetItemClickMethod == null && clickMethod == null) {
            module.log(Log.WARN, TAG, "fail closed: popup click method unavailable")
            return
        }

        installed = true
        runCatching {
            module.hook(dataMethod).intercept { chain ->
                val result = chain.proceed()
                val added = runCatching { appendControlItems(chain.thisObject, itemsField, popupField) }
                    .onFailure { Log.w(TAG, "Failed to append the menu entries", it) }
                    .getOrDefault(false)
                if (!added && !appendFailureLogged) {
                    appendFailureLogged = true
                    module.log(
                        Log.WARN,
                        TAG,
                        "menu entries skipped: host popup item structure not recognized"
                    )
                }
                result
            }
            clickMethod?.let { method ->
                module.hook(method).intercept { chain ->
                    val position = chain.args.getOrNull(2) as? Int
                    val handled = position != null &&
                        handleMenuClick(chain.thisObject, position, popupField, itemsField)
                    if (handled) null else chain.proceed()
                }
            }
            module.log(Log.INFO, TAG, "Installed add-group and add-widget menu entries")
        }.onFailure {
            installed = false
            module.log(Log.WARN, TAG, "fail closed: menu entries install failed", it)
        }
    }

    fun reset() {
        installed = false
        containerRef = null
        popupContainers.clear()
        itemIdField = null
        appendFailureLogged = false
    }

    /** The COUI popup dispatches clicks through one void method `(AdapterView, View, int, long)`. */
    private fun findPopupClickMethod(popupClass: Class<*>): java.lang.reflect.Method? =
        popupClass.declaredMethods.firstOrNull {
            it.parameterTypes.size == 4 &&
                it.parameterTypes[0] == AdapterView::class.java &&
                it.parameterTypes[1] == View::class.java &&
                it.parameterTypes[2] == Integer.TYPE &&
                it.parameterTypes[3] == java.lang.Long.TYPE &&
                it.returnType == Void.TYPE
        }?.apply { isAccessible = true }

    private fun appendControlItems(container: Any, itemsField: Field, popupField: Field): Boolean {
        val view = container as? View ?: return false
        @Suppress("UNCHECKED_CAST")
        val list = itemsField.get(container) as? MutableList<Any?> ?: return false
        val first = list.firstOrNull { it != null } ?: return false
        val template = list.lastOrNull { it != null } ?: return false
        if (first === template) return false

        val itemClass = template.javaClass
        val intFields = itemClass.declaredFields.filter {
            !Modifier.isStatic(it.modifiers) && it.type == Integer.TYPE
        }.onEach { it.isAccessible = true }
        val idField = intFields.filter { it.getInt(first) != it.getInt(template) }
            .singleOrNull() ?: return false
        val labelField = itemClass.declaredFields.filter {
            !Modifier.isStatic(it.modifiers) && it.type == String::class.java
        }.onEach { it.isAccessible = true }
            .filter { (it.get(template) as? String)?.isNotBlank() == true }
            .singleOrNull() ?: return false

        val constructor = itemClass.declaredConstructors.firstOrNull {
            it.parameterTypes.size == 3 &&
                it.parameterTypes[0] == String::class.java &&
                it.parameterTypes[1] == java.lang.Boolean.TYPE &&
                it.parameterTypes[2] == java.lang.Boolean.TYPE
        }?.apply { isAccessible = true } ?: return false

        val addGroup = ModuleResources.string(view.context, R.string.launcher_category_manage_groups)
        val addWidget = ModuleResources.string(view.context, R.string.launcher_category_add_widget)
        if (addGroup.isEmpty() || addWidget.isEmpty()) return false

        itemIdField = idField
        containerRef = WeakReference(container)
        runCatching { popupField.get(container) }.getOrNull()?.let { popup ->
            popupContainers[popup] = WeakReference(container)
        }

        fun append(id: Int, label: String) {
            if (list.any { item ->
                    item != null &&
                        runCatching { idField.getInt(item) == id }.getOrDefault(false)
                }
            ) {
                return
            }
            val item = constructor.newInstance(label, false, true)
            itemClass.declaredFields.forEach { field ->
                if (Modifier.isStatic(field.modifiers)) return@forEach
                if (field == idField || field == labelField) return@forEach
                field.isAccessible = true
                val _ = runCatching { field.set(item, field.get(template)) }
            }
            idField.setInt(item, id)
            labelField.set(item, label)
            list.add(item)
        }

        append(ADD_GROUP_ITEM_ID, addGroup)
        append(ADD_WIDGET_ITEM_ID, addWidget)
        return true
    }

    private val popupContainers = java.util.Collections.synchronizedMap(
        java.util.WeakHashMap<Any, WeakReference<View>>()
    )

    private fun handleMenuClick(
        popup: Any,
        position: Int,
        popupField: Field,
        itemsField: Field,
    ): Boolean {
        val container = popupContainers[popup]?.get() ?: (containerRef?.get() as? View) ?: return false
        val hostPopup = runCatching { popupField.get(container) }.getOrNull() ?: return false
        if (hostPopup !== popup) return false
        @Suppress("UNCHECKED_CAST")
        val list = itemsField.get(container) as? List<Any?> ?: return false
        val item = list.getOrNull(position) ?: return false
        val id = runCatching { itemIdField?.getInt(item) }.getOrNull() ?: return false
        if (id != ADD_GROUP_ITEM_ID && id != ADD_WIDGET_ITEM_ID) return false

        val _ = runCatching { popup.javaClass.getMethod("dismiss").invoke(popup) }
        when (id) {
            ADD_GROUP_ITEM_ID -> openGroupPage(container.context)
            ADD_WIDGET_ITEM_ID -> openWidgetPage(container.context)
        }
        return true
    }

    private fun startRealOSActivity(context: Context, intent: Intent, failureMessage: String) {
        var current: Context? = context
        while (current is android.content.ContextWrapper && current !is android.app.Activity) {
            current = current.baseContext
        }
        val targetContext = (current as? android.app.Activity) ?: context.applicationContext ?: context
        if (targetContext !is android.app.Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            Log.i(TAG, "Launching ${intent.component?.className ?: intent.action}")
            targetContext.startActivity(intent)
        }.onFailure { Log.w(TAG, failureMessage, it) }
    }

    private fun openGroupPage(context: Context) {
        val intent = Intent(LauncherCategoryContract.ACTION_MANAGE_GROUPS)
            .setClassName(BuildConfig.APPLICATION_ID, LauncherCategoryPageActivity::class.java.name)
        startRealOSActivity(context, intent, "Failed to open the group page")
    }

    private fun openWidgetPage(context: Context) {
        val intent = Intent()
            .setClassName(BuildConfig.APPLICATION_ID, LauncherWidgetPageActivity::class.java.name)
        startRealOSActivity(context, intent, "Failed to open the widget page")
    }
}
