package io.github.ra1nify.realos.xposed.hooks.launcher

import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.BuildConfig
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.launcher.LauncherCategoryContract
import io.github.ra1nify.realos.launcher.LauncherCategoryRenameActivity
import io.github.ra1nify.realos.util.ModuleResources
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.util.Collections
import java.util.WeakHashMap

/** Adds the CategoryFolder header menu and customizes the host MoveCategory dialog. */
object LauncherCategoryEditHook {

    private const val TAG = "RealOS-LauncherCategoryEdit"
    private const val MENU_BUTTON_TAG = "realos.category.folder.menu_button"
    private const val HOST_MORE_ICON_NAME = "coui_toolbar_menu_icon_more"
    private const val CLOSE_FADE_DURATION_MS = 120L

    private data class MoveInvocation(
        val launcher: Activity,
        val itemInfo: Any,
    )

    private data class PendingMove(
        val launcher: Activity,
        val itemInfo: Any,
        val currentCategory: String?,
        val ids: Array<String>,
    )

    @Volatile
    private var installed = false

    private val activeMoveContext = ThreadLocal<MoveInvocation?>()
    private val pendingMoves = Collections.synchronizedMap(WeakHashMap<Any, PendingMove>())
    private val closingFolders = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    )
    private val folderMirrorListeners = Collections.synchronizedMap(
        WeakHashMap<View, Pair<View, ViewTreeObserver.OnPreDrawListener>>()
    )
    private val activeAnimMaxChildCount = ThreadLocal<Int?>()

    fun install(module: XposedModule, handles: CategoryModeHandles) {
        if (installed) return
        val folderInflate = handles.categoryFolderInflateMethod
        if (folderInflate == null || handles.categoryFolderNameField == null ||
            handles.categoryFolderInfoField == null || handles.categoryFolderGroupMethod == null
        ) {
            module.log(Log.WARN, TAG, "fail closed: category folder edit symbols unavailable")
            return
        }

        installed = true
        runCatching {
            module.hook(folderInflate).intercept { chain ->
                val result = chain.proceed()
                runCatching { bindFolderHeader(chain.thisObject, handles) }
                    .onFailure { Log.w(TAG, "Failed to bind category folder header", it) }
                result
            }
            handles.categoryFolderBindMethod?.let { folderBind ->
                module.hook(folderBind).intercept { chain ->
                    val result = chain.proceed()
                    runCatching {
                        val view = chain.thisObject as? View
                        if (view != null && isFolderOpen(view, handles)) {
                            syncFolderHeader(chain.thisObject, handles)
                        } else if (view != null) {
                            hideMenuButton(view, handles)
                        }
                    }.onFailure { Log.w(TAG, "Failed to sync folder header on bind", it) }
                    result
                }
            }
            handles.categoryFolderSetNameParamMethod?.let { setNameParam ->
                module.hook(setNameParam).intercept { chain ->
                    val result = chain.proceed()
                    runCatching {
                        val view = chain.thisObject as? View
                        if (view != null && !closingFolders.contains(view)) {
                            syncFolderMenuLayout(
                                folder = chain.thisObject,
                                handles = handles,
                                revealIfOpen = isFolderOpen(view, handles),
                            )
                        }
                    }.onFailure { Log.w(TAG, "Failed to sync folder menu layout", it) }
                    result
                }
            }
            handles.categoryFolderSetNamePaddingMethod?.let { setNamePadding ->
                module.hook(setNamePadding).intercept { chain ->
                    val result = chain.proceed()
                    runCatching {
                        val view = chain.thisObject as? View
                        if (view != null && !closingFolders.contains(view)) {
                            syncFolderMenuLayout(
                                folder = chain.thisObject,
                                handles = handles,
                                revealIfOpen = isFolderOpen(view, handles),
                            )
                        }
                    }.onFailure { Log.w(TAG, "Failed to sync folder menu padding", it) }
                    result
                }
            }
            handles.categoryFolderAnimateOpenMethod?.let { animateOpen ->
                module.hook(animateOpen).intercept { chain ->
                    val view = chain.thisObject as? View
                    if (view != null) closingFolders.remove(view)
                    val result = chain.proceed()
                    runCatching {
                        if (view != null && isFolderOpen(view, handles)) {
                            syncFolderHeader(chain.thisObject, handles, forceVisible = true)
                        }
                    }.onFailure { Log.w(TAG, "Failed to sync folder header on open", it) }
                    result
                }
            }
            handles.categoryFolderHandleCloseMethod?.let { handleClose ->
                module.hook(handleClose).intercept { chain ->
                    val withAnimate = chain.args.getOrNull(0) as? Boolean ?: false
                    (chain.thisObject as? View)?.let { view ->
                        runCatching { onFolderClosing(view, withAnimate, handles) }
                            .onFailure { Log.w(TAG, "Failed to hide folder menu on close", it) }
                    }
                    chain.proceed()
                }
            }
            handles.categoryFolderCloseCompleteMethod?.let { closeComplete ->
                module.hook(closeComplete).intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? View)?.let { view ->
                        runCatching {
                            closingFolders.remove(view)
                            hideMenuButton(view, handles)
                        }.onFailure { Log.w(TAG, "Failed to clean folder menu after close", it) }
                    }
                    result
                }
            }
            handles.categoryFolderInterceptTouchMethod?.let { interceptTouch ->
                module.hook(interceptTouch).intercept { chain ->
                    val ev = chain.args.getOrNull(0) as? MotionEvent
                    val folderView = chain.thisObject as? View
                    if (ev != null && folderView != null && shouldPassHeaderTouch(folderView, ev, handles)) {
                        false
                    } else {
                        chain.proceed()
                    }
                }
            }
            installMoveCategoryHooks(module, handles)
            installFolderAnimWaveHook(module, handles, folderInflate.declaringClass.classLoader)
            module.log(Log.INFO, TAG, "Installed folder header menu and MoveCategory hooks")
        }.onFailure {
            installed = false
            module.log(Log.WARN, TAG, "fail closed: category folder edit install failed", it)
        }
    }

    fun reset() {
        installed = false
        LauncherCategoryLayoutPanel.dismiss()
        activeMoveContext.remove()
        synchronized(pendingMoves) { pendingMoves.clear() }
        closingFolders.clear()
        folderMirrorListeners.clear()
        activeAnimMaxChildCount.remove()
    }

    private fun installFolderAnimWaveHook(
        module: XposedModule,
        handles: CategoryModeHandles,
        classLoader: ClassLoader?,
    ) {
        val managerClass = runCatching {
            Class.forName(
                "com.android.launcher3.allapps.categoryfolder.CategoryFolderManager",
                false,
                classLoader,
            )
        }.getOrNull()
        val showAnimMethod = runCatching {
            managerClass?.getDeclaredMethod(
                "showCategoryAnimation",
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
            )
        }.getOrNull()
        val handleWaveMethod = runCatching {
            managerClass?.getDeclaredMethod(
                "handleOldTabletLayout",
                Integer.TYPE,
                Integer.TYPE,
                Integer.TYPE,
                Integer.TYPE,
                Integer.TYPE,
            )
        }.getOrNull()
        val folderIconField = runCatching {
            managerClass?.getDeclaredField("mFolderIcon")?.apply { isAccessible = true }
        }.getOrNull()
        if (showAnimMethod == null || handleWaveMethod == null || folderIconField == null) {
            module.log(Log.WARN, TAG, "fail closed: CategoryFolderManager animation hooks unavailable")
            return
        }

        module.hook(showAnimMethod).intercept { chain ->
            val maxChild = runCatching {
                val iconContainer = folderIconField.get(chain.thisObject) ?: return@runCatching null
                (handles.categoryIconGetMaxChildMethod?.invoke(iconContainer) as? Int)?.coerceAtLeast(1)
            }.getOrNull()
            val prev = activeAnimMaxChildCount.get()
            activeAnimMaxChildCount.set(maxChild)
            try {
                chain.proceed()
            } finally {
                if (prev == null) activeAnimMaxChildCount.remove() else activeAnimMaxChildCount.set(prev)
            }
        }

        module.hook(handleWaveMethod).intercept { chain ->
            val result = (chain.proceed() as? Int) ?: return@intercept 0
            if (result != 0) return@intercept result
            val index = chain.args.getOrNull(1) as? Int ?: return@intercept result
            val maxChild = activeAnimMaxChildCount.get() ?: return@intercept result
            // Non-preview icons must not get wave 0, otherwise CategoryFolderManager sets
            // textAlpha=0f and skips both open and close displacement/alpha animations.
            val normalPreviewCount = (maxChild - 1).coerceAtLeast(1)
            if (index >= normalPreviewCount) 1 else 0
        }
    }

    internal fun syncOpenFolderHeader(activity: Activity?, handles: CategoryModeHandles) {
        if (activity == null) return
        val folder = runCatching {
            handles.categoryFolderGetOpenMethod?.invoke(null, activity)
        }.getOrNull() ?: return
        val folderView = folder as? View ?: return
        if (!isFolderOpen(folderView, handles)) return
        syncFolderHeader(folder, handles, forceVisible = true)
    }

    private fun resolveFolderDisplayTitle(
        context: Context,
        groupId: String,
        handles: CategoryModeHandles,
    ): String {
        val unnamed = ModuleResources.string(context, R.string.launcher_category_unnamed_group)
        return if (LauncherCategoryModeHook.isCustomGroup(groupId) &&
            LauncherCategoryModeHook.isGroupNameBlank(groupId)
        ) {
            ""
        } else {
            LauncherCategoryModeHook.resolveCategoryTitle(context, groupId, unnamed, handles)
        }
    }

    private fun resolveFolderGroupId(folder: Any, handles: CategoryModeHandles): String? {
        val iconContainer = runCatching {
            handles.categoryFolderGetIconMethod?.invoke(folder) as? View
        }.getOrNull() ?: return null
        val fromIcon = runCatching {
            handles.categoryIconBoundEnumMethod?.invoke(iconContainer) as? String
        }.getOrNull()?.takeIf { it.isNotBlank() }
        if (fromIcon != null) return fromIcon
        val parent = iconContainer.parent as? View ?: return null
        if (handles.categoryLayoutClass?.isInstance(parent) != true) return null
        return runCatching {
            handles.categoryLayoutTypeField?.get(parent) as? String
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun installMoveCategoryHooks(module: XposedModule, handles: CategoryModeHandles) {
        val shortcutClick = handles.moveCategoryOnClickMethod
        val targetField = handles.shortcutTargetField
        val itemInfoField = handles.shortcutItemInfoField
        val createDialog = handles.alertPopupSingleChoiceMethod
        val adapterCtor = handles.moveAdapterCtor
        val listenerOnClick = handles.moveListenerOnClickMethod
        val listenerIdsField = handles.moveListenerIdsField
        val layoutId = handles.categorySingleChoiceLayoutId
        if (shortcutClick == null || targetField == null || itemInfoField == null ||
            createDialog == null || adapterCtor == null || listenerOnClick == null ||
            listenerIdsField == null || layoutId == 0
        ) {
            module.log(Log.WARN, TAG, "MoveCategory hooks skipped: symbols unavailable")
            return
        }

        module.hook(shortcutClick).intercept { chain ->
            val launcher = runCatching { targetField.get(chain.thisObject) as? Activity }.getOrNull()
            val itemInfo = runCatching { itemInfoField.get(chain.thisObject) }.getOrNull()
            if (launcher == null || itemInfo == null) {
                return@intercept chain.proceed()
            }
            activeMoveContext.set(MoveInvocation(launcher, itemInfo))
            try {
                chain.proceed()
            } finally {
                activeMoveContext.remove()
            }
        }

        module.hook(createDialog).intercept { chain ->
            val moveCtx = activeMoveContext.get() ?: return@intercept chain.proceed()
            val listener = chain.args.getOrNull(3) ?: return@intercept chain.proceed()
            val officialIds = runCatching {
                (listenerIdsField.get(listener) as? Array<*>)?.mapNotNull { it as? String }
            }.getOrNull() ?: return@intercept chain.proceed()

            val unnamedLabel = ModuleResources.string(
                moveCtx.launcher,
                R.string.launcher_category_unnamed_group,
            )
            val finalIds = LinkedHashSet<String>()
            officialIds.forEach { id ->
                if (!LauncherCategoryModeHook.isGroupHidden(id)) finalIds.add(id)
            }
            LauncherCategoryModeHook.customGroupEntries(unnamedLabel).forEach { (id, _) ->
                finalIds.add(id)
            }
            if (finalIds.isEmpty()) return@intercept chain.proceed()

            val idArray = finalIds.toTypedArray()
            val titleArray = Array<CharSequence>(idArray.size) { idx ->
                LauncherCategoryModeHook.resolveCategoryTitle(
                    context = moveCtx.launcher,
                    categoryId = idArray[idx],
                    unnamedLabel = unnamedLabel,
                    handles = handles,
                )
            }
            val appKey = LauncherCategoryModeHook.appKeyForItem(moveCtx.itemInfo, handles)
            val currentCategory = LauncherCategoryModeHook.customGroupForAppKey(appKey)
                ?: runCatching {
                    handles.categoryFolderGroupMethod?.invoke(moveCtx.itemInfo) as? String
                }.getOrNull()
            val checkedIdx = idArray.indexOf(currentCategory).coerceAtLeast(0)
            val newAdapter = runCatching {
                adapterCtor.newInstance(moveCtx.launcher, layoutId, titleArray, null, null, false)
            }.getOrNull() ?: return@intercept chain.proceed()

            listenerIdsField.set(listener, idArray)
            synchronized(pendingMoves) {
                pendingMoves[listener] = PendingMove(moveCtx.launcher, moveCtx.itemInfo, currentCategory, idArray)
            }
            val nextArgs = chain.args.toTypedArray()
            nextArgs[0] = newAdapter
            nextArgs[2] = checkedIdx
            chain.proceed(nextArgs)
        }

        module.hook(listenerOnClick).intercept { chain ->
            val pending = synchronized(pendingMoves) {
                pendingMoves.remove(chain.thisObject)
            } ?: return@intercept chain.proceed()
            val dialog = chain.args.getOrNull(0) as? DialogInterface
            val which = chain.args.getOrNull(1) as? Int ?: return@intercept chain.proceed()
            val selectedId = pending.ids.getOrNull(which) ?: return@intercept chain.proceed()
            if (selectedId == pending.currentCategory) {
                dialog?.dismiss()
                return@intercept null
            }

            val appKey = LauncherCategoryModeHook.appKeyForItem(pending.itemInfo, handles)
            val openFolder = runCatching {
                handles.categoryFolderGetOpenMethod?.invoke(null, pending.launcher)
            }.getOrNull()
            val openCount = openFolder?.let { folder ->
                val info = runCatching { handles.categoryFolderInfoField?.get(folder) }.getOrNull()
                @Suppress("UNCHECKED_CAST")
                val contents = info?.let {
                    runCatching { handles.folderInfoContentsField?.get(it) as? List<*> }.getOrNull()
                }
                contents?.size ?: 0
            } ?: 0

            if (LauncherCategoryModeHook.isCustomGroup(selectedId)) {
                dialog?.dismiss()
                if (appKey != null) {
                    updateOpenFolderForMovedItem(
                        folder = openFolder,
                        itemInfo = pending.itemInfo,
                        closeIfEmpty = openCount <= 1,
                        handles = handles,
                    )
                    LauncherCategoryModeHook.moveAppToCustomOrClear(
                        activity = pending.launcher,
                        appKey = appKey,
                        targetGroupId = selectedId,
                        handles = handles,
                    )
                    showMoveSuccessToast(pending.launcher)
                }
                return@intercept null
            }

            if (appKey != null && LauncherCategoryModeHook.isCustomGroup(pending.currentCategory)) {
                if (openCount <= 1) {
                    dialog?.dismiss()
                    closeFolder(openFolder, handles)
                    LauncherCategoryModeHook.moveAppToCustomOrClear(
                        activity = pending.launcher,
                        appKey = appKey,
                        targetGroupId = null,
                        handles = handles,
                    )
                    runCatching {
                        handles.categoryMoveHelperMethod?.invoke(
                            null,
                            pending.itemInfo,
                            pending.launcher,
                            selectedId,
                        )
                    }.onFailure { Log.w(TAG, "Failed to invoke CategoryMoveHelper", it) }
                    return@intercept null
                }
                LauncherCategoryModeHook.moveAppToCustomOrClear(
                    activity = pending.launcher,
                    appKey = appKey,
                    targetGroupId = null,
                    handles = handles,
                )
            }
            chain.proceed()
        }
    }

    private fun updateOpenFolderForMovedItem(
        folder: Any?,
        itemInfo: Any,
        closeIfEmpty: Boolean,
        handles: CategoryModeHandles,
    ) {
        if (folder == null) return
        if (closeIfEmpty) {
            closeFolder(folder, handles)
            return
        }
        val pkg = runCatching {
            (handles.targetComponentMethod?.invoke(itemInfo) as? android.content.ComponentName)?.packageName
        }.getOrNull() ?: return
        val contactsComp = runCatching {
            handles.categoryMoveResolveContactsMethod?.invoke(null, itemInfo, pkg) as? String
        }.getOrNull().orEmpty()
        runCatching {
            handles.categoryFolderUpdateInfoMethod?.invoke(folder, pkg, contactsComp)
        }.onFailure { Log.w(TAG, "Failed to update open CategoryFolder after move", it) }
    }

    private fun showMoveSuccessToast(context: Context) {
        val resId = context.resources.getIdentifier(
            "category_move_success",
            "string",
            context.packageName,
        )
        if (resId != 0) {
            val _ = runCatching { Toast.makeText(context, resId, Toast.LENGTH_SHORT).show() }
        }
    }

    private fun shouldPassHeaderTouch(
        folderView: View,
        ev: MotionEvent,
        handles: CategoryModeHandles,
    ): Boolean {
        if (ev.actionMasked != MotionEvent.ACTION_DOWN) return false
        if (!isFolderOpen(folderView, handles)) return false
        val slopPx = (4 * folderView.resources.displayMetrics.density).toInt()
        val menuButton = folderView.findViewWithTag<View>(MENU_BUTTON_TAG)
        return isPointInView(menuButton, ev.rawX, ev.rawY, slopPx)
    }

    private fun isPointInView(
        view: View?,
        rawX: Float,
        rawY: Float,
        slopPx: Int,
    ): Boolean {
        if (view == null || view.visibility != View.VISIBLE || view.width <= 0 || view.height <= 0) {
            return false
        }
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val left = loc[0] - slopPx
        val top = loc[1] - slopPx
        val right = loc[0] + view.width + slopPx
        val bottom = loc[1] + view.height + slopPx
        return rawX >= left && rawX <= right && rawY >= top && rawY <= bottom
    }

    private fun isFolderOpen(folderView: View, handles: CategoryModeHandles): Boolean {
        if (closingFolders.contains(folderView)) return false
        if (!folderView.isAttachedToWindow) return false
        val isOpen = runCatching {
            handles.categoryFolderIsOpenField?.getBoolean(folderView)
        }.getOrNull() ?: true
        val isAnimatingClosed = runCatching {
            handles.categoryFolderIsAnimatingClosedField?.getBoolean(folderView)
        }.getOrNull() ?: false
        return isOpen && !isAnimatingClosed
    }

    private fun bindFolderHeader(folder: Any, handles: CategoryModeHandles) {
        val view = folder as? View ?: return
        val nameView = handles.categoryFolderNameField?.get(view) as? TextView ?: return
        val contentRoot = (handles.categoryFolderContentRootField?.get(view) as? FrameLayout)
            ?: (nameView.parent as? FrameLayout)
            ?: return

        ensureMenuButton(folder, view, contentRoot, nameView, handles)
        if (isFolderOpen(view, handles)) {
            syncFolderHeader(folder, handles)
        } else {
            hideMenuButton(view, handles)
        }
    }

    private fun ensureMenuButton(
        folder: Any,
        folderView: View,
        contentRoot: FrameLayout,
        nameView: TextView,
        handles: CategoryModeHandles,
    ): ImageButton {
        contentRoot.findViewWithTag<ImageButton>(MENU_BUTTON_TAG)?.let { return it }
        val context = contentRoot.context
        val density = context.resources.displayMetrics.density
        val buttonSize = (36 * density).toInt().coerceAtLeast(36)
        val iconDrawable = resolveMoreDrawable(context, nameView.currentTextColor, density)
        val button = ImageButton(context).apply {
            tag = MENU_BUTTON_TAG
            setImageDrawable(iconDrawable)
            scaleType = ImageView.ScaleType.CENTER
            background = null
            isFocusable = false
            isFocusableInTouchMode = false
            visibility = View.GONE
            alpha = 0f
            isClickable = false
            contentDescription = ModuleResources.string(
                context,
                R.string.launcher_category_menu_description,
            )
            setOnClickListener { btn ->
                if (!isFolderOpen(folderView, handles)) return@setOnClickListener
                val activity = unwrapActivity(context) ?: return@setOnClickListener
                val groupId = resolveFolderGroupId(folder, handles) ?: return@setOnClickListener
                showFolderMenu(activity, folder, btn, groupId, nameView, handles)
            }
        }
        folderView.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit

                override fun onViewDetachedFromWindow(v: View) {
                    closingFolders.remove(v)
                    hideMenuButton(v, handles)
                }
            }
        )
        val lp = FrameLayout.LayoutParams(buttonSize, buttonSize, Gravity.TOP or Gravity.END)
        contentRoot.addView(button, lp)
        return button
    }

    private fun syncFolderHeader(
        folder: Any,
        handles: CategoryModeHandles,
        forceVisible: Boolean = false,
    ) {
        val view = folder as? View ?: return
        val nameView = handles.categoryFolderNameField?.get(view) as? TextView ?: return
        val groupId = resolveFolderGroupId(folder, handles)
        if (groupId != null) {
            val resolvedTitle = resolveFolderDisplayTitle(view.context, groupId, handles)
            val info = runCatching { handles.categoryFolderInfoField?.get(view) }.getOrNull()
            if (info != null) {
                val _ = runCatching { handles.folderInfoTitleField?.set(info, resolvedTitle) }
            }
            if (nameView.text?.toString() != resolvedTitle) {
                nameView.text = resolvedTitle
                nameView.contentDescription = resolvedTitle
            }
            if (resolvedTitle.isEmpty()) {
                nameView.hint = null
            }
        }
        syncFolderMenuLayout(
            folder = folder,
            handles = handles,
            revealIfOpen = forceVisible || isFolderOpen(view, handles),
        )
    }

    private fun syncFolderMenuLayout(
        folder: Any,
        handles: CategoryModeHandles,
        revealIfOpen: Boolean = true,
    ) {
        val view = folder as? View ?: return
        val nameView = handles.categoryFolderNameField?.get(view) as? TextView ?: return
        val contentRoot = (handles.categoryFolderContentRootField?.get(view) as? FrameLayout)
            ?: (nameView.parent as? FrameLayout)
            ?: return
        val button = contentRoot.findViewWithTag<ImageButton>(MENU_BUTTON_TAG) ?: return

        val density = view.resources.displayMetrics.density
        val buttonSize = (36 * density).toInt().coerceAtLeast(36)
        val gap = (4 * density).toInt()
        val nameLp = nameView.layoutParams as? FrameLayout.LayoutParams
        val nameHeight = nameLp?.height?.takeIf { it > 0 }
            ?: nameView.measuredHeight.takeIf { it > 0 }
            ?: buttonSize
        val edgePad = nameView.paddingStart.takeIf { it > 0 } ?: (20 * density).toInt()

        val desiredPaddingEnd = edgePad + buttonSize + gap
        if (nameView.paddingEnd != desiredPaddingEnd) {
            nameView.setPaddingRelative(edgePad, nameView.paddingTop, desiredPaddingEnd, nameView.paddingBottom)
        }

        val btnLp = (button.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(buttonSize, nameHeight, Gravity.TOP or Gravity.END)
        btnLp.width = buttonSize
        btnLp.height = nameHeight
        btnLp.gravity = Gravity.TOP or Gravity.END
        btnLp.topMargin = nameLp?.topMargin ?: 0
        btnLp.marginEnd = edgePad
        button.layoutParams = btnLp
        updateMoreTint(button, nameView.currentTextColor)
        if (!revealIfOpen || closingFolders.contains(view)) {
            return
        }
        button.animate().cancel()
        button.visibility = View.VISIBLE
        button.isClickable = true
        button.translationX = nameView.translationX
        button.translationY = nameView.translationY
        button.scaleX = nameView.scaleX
        button.scaleY = nameView.scaleY
        button.alpha = nameView.alpha
        button.bringToFront()
        attachMirrorListener(view, nameView, button)
    }

    private fun onFolderClosing(folderView: View, withAnimate: Boolean, handles: CategoryModeHandles) {
        LauncherCategoryDragController.dismissOpenMenu()
        LauncherCategoryLayoutPanel.dismiss()
        closingFolders.add(folderView)
        detachMirrorListener(folderView)
        val button = findMenuButton(folderView, handles) ?: return
        button.isClickable = false
        button.animate().cancel()
        if (!withAnimate) {
            button.alpha = 0f
            button.visibility = View.GONE
            return
        }
        if (button.visibility == View.VISIBLE) {
            button.animate()
                .alpha(0f)
                .scaleX(0.85f)
                .scaleY(0.85f)
                .setDuration(CLOSE_FADE_DURATION_MS)
                .withEndAction {
                    button.visibility = View.GONE
                    button.scaleX = 1f
                    button.scaleY = 1f
                }
                .start()
        }
    }

    private fun hideMenuButton(folderView: View, handles: CategoryModeHandles) {
        LauncherCategoryDragController.dismissOpenMenu()
        LauncherCategoryLayoutPanel.dismiss()
        detachMirrorListener(folderView)
        val button = findMenuButton(folderView, handles) ?: return
        button.animate().cancel()
        button.isClickable = false
        button.alpha = 0f
        button.scaleX = 1f
        button.scaleY = 1f
        button.translationX = 0f
        button.translationY = 0f
        button.visibility = View.GONE
    }

    private fun findMenuButton(folderView: View, handles: CategoryModeHandles): ImageButton? {
        val contentRoot = handles.categoryFolderContentRootField?.get(folderView) as? FrameLayout
        return contentRoot?.findViewWithTag<ImageButton>(MENU_BUTTON_TAG)
            ?: folderView.findViewWithTag(MENU_BUTTON_TAG)
    }

    private fun attachMirrorListener(folderView: View, nameView: TextView, button: ImageButton) {
        val existing = folderMirrorListeners[folderView]
        if (existing?.first === nameView) return
        detachMirrorListener(folderView)
        val listener = ViewTreeObserver.OnPreDrawListener {
            if (closingFolders.contains(folderView) || button.visibility != View.VISIBLE) {
                return@OnPreDrawListener true
            }
            button.alpha = nameView.alpha
            button.translationX = nameView.translationX
            button.translationY = nameView.translationY
            button.scaleX = nameView.scaleX
            button.scaleY = nameView.scaleY
            true
        }
        nameView.viewTreeObserver.addOnPreDrawListener(listener)
        folderMirrorListeners[folderView] = nameView to listener
    }

    private fun detachMirrorListener(folderView: View) {
        val pair = folderMirrorListeners.remove(folderView) ?: return
        val vto = pair.first.viewTreeObserver
        if (vto.isAlive) {
            vto.removeOnPreDrawListener(pair.second)
        }
    }

    private fun showFolderMenu(
        activity: Activity,
        folder: Any,
        anchor: View,
        groupId: String,
        nameView: TextView,
        handles: CategoryModeHandles,
    ) {
        val actions = ArrayList<LauncherCategoryDragController.MenuAction>()
        val isCustom = LauncherCategoryModeHook.isCustomGroup(groupId)
        val unnamed = ModuleResources.string(activity, R.string.launcher_category_unnamed_group)
        val currentTitle = if (isCustom) {
            LauncherCategoryModeHook.customGroupTitle(groupId) ?: nameView.text?.toString().orEmpty()
        } else {
            nameView.text?.toString()?.takeIf { it.isNotBlank() }
                ?: LauncherCategoryModeHook.resolveCategoryTitle(activity, groupId, unnamed, handles)
        }
        val stockTitle = if (isCustom) {
            ""
        } else {
            LauncherCategoryModeHook.resolveStockCategoryTitle(activity, groupId, currentTitle, handles)
        }

        // Common actions: rename & card layout (supported for both stock and custom groups).
        actions += LauncherCategoryDragController.MenuAction(
            label = ModuleResources.string(activity, R.string.launcher_category_rename),
            iconName = "launcher_system_shortcut_ic_app_edit",
            onClick = {
                val hasOverride = !isCustom && LauncherCategoryModeHook.hasGroupTitleOverride(groupId)
                val initialName = if (isCustom && LauncherCategoryModeHook.isGroupNameBlank(groupId)) {
                    ""
                } else {
                    currentTitle
                }
                LauncherCategoryLayoutPanel.showRename(
                    activity = activity,
                    anchor = anchor,
                    currentName = initialName,
                    isCustom = isCustom,
                    hasOverride = hasOverride,
                    handles = handles,
                    onConfirm = { newName ->
                        LauncherCategoryModeHook.renameGroup(
                            activity = activity,
                            groupId = groupId,
                            rawName = newName,
                            stockName = stockTitle,
                            handles = handles,
                        )
                    },
                    onRestore = if (hasOverride) {
                        {
                            LauncherCategoryModeHook.restoreOfficialCategoryName(
                                activity,
                                groupId,
                                handles,
                            )
                        }
                    } else {
                        null
                    },
                )
            },
        )
        if (LauncherCategoryCardLayoutHelper.ready) {
            val (curX, curY) = LauncherCategoryModeHook.groupSpan(groupId)
            actions += LauncherCategoryDragController.MenuAction(
                label = ModuleResources.string(
                    activity,
                    R.string.launcher_category_layout_size,
                    curX,
                    curY,
                ),
                iconDrawable = LauncherCategoryDragController.createLayoutGridDrawable(
                    activity,
                    curX,
                    curY,
                ),
                onClick = {
                    LauncherCategoryLayoutPanel.show(
                        activity = activity,
                        anchor = anchor,
                        initialSpanX = curX,
                        initialSpanY = curY,
                        handles = handles,
                    ) { newX, newY ->
                        LauncherCategoryModeHook.resizeGroup(
                            activity,
                            groupId,
                            newX,
                            newY,
                            handles,
                        )
                    }
                },
            )
        }

        if (!isCustom) {
            if (LauncherCategoryModeHook.isRemovableGroup(groupId)) {
                actions += LauncherCategoryDragController.MenuAction(
                    label = ModuleResources.string(activity, R.string.launcher_category_hide),
                    iconName = "launcher_system_shortcut_ic_remove",
                    isDestructive = true,
                    onClick = {
                        closeFolder(folder, handles)
                        LauncherCategoryModeHook.hideOfficialCategory(activity, groupId, stockTitle, handles)
                    },
                )
            }
            if (LauncherCategoryModeHook.hasGroupTitleOverride(groupId)) {
                actions += LauncherCategoryDragController.MenuAction(
                    label = ModuleResources.string(activity, R.string.launcher_category_restore_name),
                    iconName = "launcher_system_shortcut_ic_app_edit",
                    onClick = {
                        LauncherCategoryModeHook.restoreOfficialCategoryName(activity, groupId, handles)
                    },
                )
            }
        } else {
            actions += LauncherCategoryDragController.MenuAction(
                label = ModuleResources.string(activity, R.string.launcher_category_delete),
                iconName = "launcher_system_shortcut_ic_remove",
                isDestructive = true,
                onClick = {
                    closeFolder(folder, handles)
                    LauncherCategoryModeHook.deleteCustomGroup(activity, groupId, handles)
                },
            )
        }

        LauncherCategoryDragController.showStandaloneMenu(
            activity = activity,
            anchor = anchor,
            actions = actions,
            handles = handles,
        )
    }

    private fun closeFolder(folder: Any?, handles: CategoryModeHandles) {
        if (folder == null) return
        runCatching { handles.categoryFolderCloseMethod?.invoke(folder, true) }
            .onFailure { Log.w(TAG, "Failed to close CategoryFolder", it) }
    }

    private fun unwrapActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is android.content.ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return current as? Activity
    }

    fun showRenameDialog(
        context: Context,
        groupId: String,
        currentName: String,
        stockName: String = "",
    ) {
        val intent = Intent(LauncherCategoryContract.ACTION_MANAGE_GROUPS)
            .setClassName(BuildConfig.APPLICATION_ID, LauncherCategoryRenameActivity::class.java.name)
            .putExtra(LauncherCategoryContract.EXTRA_GROUP_ID, groupId)
            .putExtra(LauncherCategoryContract.EXTRA_GROUP_NAME, currentName)
            .apply {
                if (stockName.isNotBlank()) {
                    putExtra(LauncherCategoryContract.EXTRA_STOCK_NAME, stockName)
                }
            }
        if (context !is Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { Log.w(TAG, "Failed to show COUI rename dialog", it) }
    }

    private fun resolveMoreDrawable(context: Context, tint: Int, density: Float): Drawable {
        val id = context.resources.getIdentifier(HOST_MORE_ICON_NAME, "drawable", context.packageName)
        if (id != 0) {
            val hostDrawable = runCatching {
                context.resources.getDrawable(id, context.theme)?.mutate()
            }.getOrNull()
            if (hostDrawable != null) {
                hostDrawable.setTint(tint)
                return hostDrawable
            }
        }
        return MoreDotsDrawable(tint = tint, density = density)
    }

    private fun updateMoreTint(button: ImageButton, tint: Int) {
        val drawable = button.drawable ?: return
        if (drawable is MoreDotsDrawable) {
            drawable.setTintColor(tint)
        } else {
            drawable.setTint(tint)
        }
    }

    private class MoreDotsDrawable(
        private var tint: Int,
        private val density: Float,
    ) : Drawable() {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tint
            style = Paint.Style.FILL
        }

        fun setTintColor(color: Int) {
            if (tint != color) {
                tint = color
                paint.color = color
                invalidateSelf()
            }
        }

        override fun getIntrinsicWidth(): Int = (24 * density).toInt()
        override fun getIntrinsicHeight(): Int = (24 * density).toInt()

        override fun draw(canvas: Canvas) {
            val b = bounds
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            val radius = 1.75f * density
            val gap = 5.2f * density
            canvas.drawCircle(cx, cy - gap, radius, paint)
            canvas.drawCircle(cx, cy, radius, paint)
            canvas.drawCircle(cx, cy + gap, radius, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
