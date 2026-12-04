package io.github.ra1nify.realos.xposed.hooks.launcher

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.UserHandle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.BuildConfig
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.launcher.LauncherCategoryContract
import io.github.ra1nify.realos.launcher.LauncherCategoryKeys
import io.github.ra1nify.realos.launcher.LauncherCategoryPageActivity
import io.github.ra1nify.realos.util.ModuleResources
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.lang.ref.WeakReference
import java.util.LinkedHashSet
import java.util.WeakHashMap

/** Host-side combination-page selection entry and add-to-group action. */
object LauncherCategoryPageHook {

    private const val TAG = "RealOS-LauncherCategoryPage"
    private const val ADD_GROUP_TAG = "realos.launcher.category.add_group"

    @Volatile
    private var installed = false

    private val groupButtons = WeakHashMap<Context, WeakReference<Button>>()
    private val templateButtons = WeakHashMap<Context, WeakReference<Button>>()

    fun install(module: XposedModule, handles: CategoryModeHandles) {
        if (installed) return
        if (!symbolsAvailable(handles)) {
            module.log(
                Log.WARN,
                TAG,
                "fail closed: combination-page UI symbols unavailable; check category_* statuses"
            )
            return
        }
        installed = true

        handles.pageDrawerInflatedMethod?.let { method ->
            runCatching {
                module.hook(method).intercept { chain ->
                    val result = chain.proceed()
                    runCatching { rebuildSelectionButtons(chain.thisObject, handles) }
                        .onFailure { Log.w(TAG, "Failed to add combination group button", it) }
                    result
                }
            }.onFailure {
                module.log(Log.WARN, TAG, "fail closed: selection button hook install failed", it)
            }
        }
        handles.updateSelectionButtonsMethod?.let { method ->
            runCatching {
                module.hook(method).intercept { chain ->
                    val result = chain.proceed()
                    runCatching { updateAddGroupButton(chain.thisObject, handles) }
                        .onFailure { Log.w(TAG, "Failed to update combination group button", it) }
                    result
                }
            }.onFailure {
                module.log(Log.WARN, TAG, "fail closed: selection state hook install failed", it)
            }
        }
        module.log(Log.INFO, TAG, "Installed combination page actions")
    }

    fun reset() {
        installed = false
        groupButtons.clear()
        templateButtons.clear()
    }

    private fun symbolsAvailable(handles: CategoryModeHandles): Boolean =
        handles.categoryTabClass != null &&
            handles.categoryTabPositionMethod != null &&
            handles.launcherContainerClass != null &&
            handles.activeAdapterMethod != null &&
            handles.selectedViewsMethod != null &&
            handles.gridAdapterClass != null &&
            handles.showSelectedViewsMethod != null &&
            handles.updateSelectionButtonsMethod != null &&
            handles.clearSelectedViewsMethod != null &&
            handles.adapterContextField != null &&
            handles.launcherClass != null &&
            handles.appsViewMethod != null &&
            handles.pageDrawerButtonClass != null &&
            handles.pageDrawerInflatedMethod != null &&
            handles.targetComponentMethod != null &&
            handles.targetUserMethod != null &&
            handles.categoryTabId != 0 &&
            handles.pageDrawerLayoutId != 0 &&
            handles.formButtonId != 0 &&
            handles.removeButtonId != 0

    private fun rebuildSelectionButtons(container: Any, handles: CategoryModeHandles) {
        if (container !is ViewGroup || container.findViewWithTag<View>(ADD_GROUP_TAG) != null) return
        if (!handles.pageDrawerButtonClass!!.isInstance(container)) return
        if (!isCategoryPage(container.context, handles)) return
        val formTemplate = container.findViewById<Button>(handles.formButtonId) ?: return
        val removeTemplate = container.findViewById<Button>(handles.removeButtonId) ?: return
        val row = formTemplate.parent as? ViewGroup ?: return
        val context = container.context
        val density = context.resources.displayMetrics.density

        // Inflate from the host's own page_drawer_button layout so the injected button keeps
        // PressFeedbackNoBlurButton's XML attributes, blur controller and light/dark theme listener.
        val inflatedRoot = runCatching {
            LayoutInflater.from(context).inflate(handles.pageDrawerLayoutId, FrameLayout(context), false)
        }.getOrNull() ?: return
        val addButton = inflatedRoot.findViewById<Button>(handles.formButtonId) ?: return
        (addButton.parent as? ViewGroup)?.removeView(addButton)

        val addLabel = ModuleResources.string(context, R.string.launcher_category_add_to_group)
        addButton.id = View.generateViewId()
        addButton.tag = ADD_GROUP_TAG
        addButton.text = addLabel
        addButton.contentDescription = addLabel
        addButton.maxLines = 1
        addButton.ellipsize = android.text.TextUtils.TruncateAt.END
        addButton.setTextColor(formTemplate.textColors)
        addButton.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, formTemplate.textSize)
        addButton.isEnabled = false
        addButton.setOnClickListener {
            runCatching {
                val keys = selectedKeys(context, handles)
                if (keys.isNotEmpty() && startManager(context, keys)) {
                    val activity = context as? Activity
                    val appsView = activity?.let { handles.appsViewMethod!!.invoke(it) }
                    val adapter = appsView?.let { handles.activeAdapterMethod!!.invoke(it) }
                    if (adapter != null && handles.gridAdapterClass!!.isInstance(adapter)) {
                        handles.clearSelectedViewsMethod!!.invoke(adapter)
                    }
                }
            }.onFailure {
                Log.w(TAG, "Failed to add selected apps to a group", it)
            }
        }

        val formIndex = row.indexOfChild(formTemplate).coerceAtLeast(0)
        row.addView(addButton, formIndex, copyButtonLayoutParams(formTemplate, density))
        formTemplate.layoutParams = copyButtonLayoutParams(formTemplate, density)
        removeTemplate.layoutParams = copyButtonLayoutParams(removeTemplate, density)
        groupButtons[context] = WeakReference(addButton)
        templateButtons[context] = WeakReference(formTemplate)
    }

    private fun copyButtonLayoutParams(template: Button, density: Float): LinearLayout.LayoutParams {
        val existing = template.layoutParams as? ViewGroup.MarginLayoutParams
        val height = existing?.height?.takeIf { it > 0 }
            ?: template.minHeight.coerceAtLeast((44 * density).toInt())
        val margin = (4 * density).toInt()
        return LinearLayout.LayoutParams(0, height, 1f).apply {
            topMargin = existing?.topMargin ?: 0
            bottomMargin = existing?.bottomMargin ?: 0
            marginStart = margin
            marginEnd = margin
        }
    }

    private fun updateAddGroupButton(adapter: Any, handles: CategoryModeHandles) {
        val context = handles.adapterContextField!!.get(adapter) as? Context ?: return
        val button = groupButtons[context]?.get() ?: return
        templateButtons[context]?.get()?.let { template ->
            button.setTextColor(template.textColors)
        }
        button.isEnabled = selectedKeys(context, handles).isNotEmpty()
    }

    private fun isCategoryPage(context: Context, handles: CategoryModeHandles): Boolean {
        val activity = context as? Activity ?: return false
        val appsView = handles.appsViewMethod!!.invoke(activity) as? ViewGroup ?: return false
        val tab = appsView.findViewById<View>(handles.categoryTabId) ?: return false
        val position = handles.categoryTabPositionMethod!!.invoke(tab) as? Int
        return handles.categoryTabClass!!.isInstance(tab) && position == 1
    }

    private fun selectedKeys(context: Context, handles: CategoryModeHandles): Set<String> {
        val activity = context as? Activity ?: return emptySet()
        val appsView = handles.appsViewMethod!!.invoke(activity) ?: return emptySet()
        if (!handles.launcherContainerClass!!.isInstance(appsView)) return emptySet()
        val selected = handles.selectedViewsMethod!!.invoke(appsView) as? List<*> ?: return emptySet()
        val keys = LinkedHashSet<String>()
        selected.forEach { item ->
            if (item == null) return@forEach
            val component = handles.targetComponentMethod!!.invoke(item) as? ComponentName
            val user = handles.targetUserMethod!!.invoke(item) as? UserHandle
            LauncherCategoryKeys.appKey(component, user)?.let(keys::add)
        }
        return keys
    }

    private fun startManager(context: Context, keys: Set<String>): Boolean {
        val intent = Intent(LauncherCategoryContract.ACTION_MANAGE_GROUPS)
            .setClassName(BuildConfig.APPLICATION_ID, LauncherCategoryPageActivity::class.java.name)
            .putStringArrayListExtra(LauncherCategoryContract.EXTRA_SELECTED_APPS, ArrayList(keys))
        return runCatching { context.startActivity(intent) }
            .onFailure { Log.w(TAG, "Failed to open combination group form", it) }
            .isSuccess
    }
}
