package io.github.ra1nify.realos.xposed.hooks.launcher

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.launcher.LauncherCategoryConfig
import io.github.ra1nify.realos.util.ModuleResources
import io.github.ra1nify.realos.util.RealOSLog as Log
import kotlin.math.ceil

/**
 * COUI glass panels anchored to the category folder menu button: a 4x4 layout grid (`show`)
 * and an inline rename panel (`showRename`).
 */
internal object LauncherCategoryLayoutPanel {

    private const val TAG = "RealOS-LauncherLayoutPanel"
    private const val GRID_DIM = LauncherCategoryConfig.MAX_GROUP_SPAN
    private const val ENTER_DURATION_MS = 240L
    private const val EXIT_DURATION_MS = 160L
    private val COUI_EASE_INTERPOLATOR = PathInterpolator(0.3f, 0f, 0.1f, 1f)

    @Volatile
    private var activePopup: PopupWindow? = null

    private data class PanelPalette(
        val density: Float,
        val isDark: Boolean,
        val accentColor: Int,
        val titleColor: Int,
        val secondaryColor: Int,
        val secondaryBgColor: Int,
        val badgeBgColor: Int,
        val inputBgColor: Int,
        val inputStrokeColor: Int,
    )

    private class GlassPanelHost(
        val dismissWithAnim: (onDismissed: () -> Unit) -> Unit,
    )

    fun dismiss() {
        val current = activePopup ?: return
        activePopup = null
        runCatching {
            if (current.isShowing) current.dismiss()
        }
    }

    fun show(
        activity: Activity,
        anchor: View,
        initialSpanX: Int,
        initialSpanY: Int,
        handles: CategoryModeHandles,
        onConfirm: (spanX: Int, spanY: Int) -> Unit,
    ): PopupWindow? {
        return showGlassPanel(
            activity = activity,
            anchor = anchor,
            handles = handles,
            needsIme = false,
        ) { themedContext, palette, host ->
            val density = palette.density
            var selectedX = initialSpanX.coerceIn(
                LauncherCategoryConfig.MIN_GROUP_SPAN,
                LauncherCategoryConfig.MAX_GROUP_SPAN,
            )
            var selectedY = initialSpanY.coerceIn(
                LauncherCategoryConfig.MIN_GROUP_SPAN,
                LauncherCategoryConfig.MAX_GROUP_SPAN,
            )

            val content = LinearLayout(themedContext).apply {
                orientation = LinearLayout.VERTICAL
                val padH = (16 * density).toInt()
                val padV = (14 * density).toInt()
                setPadding(padH, padV, padH, padV)
            }

            val sizeBadge = TextView(themedContext).apply {
                text = "$selectedX × $selectedY"
                textSize = 13f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(palette.accentColor)
                setPadding((9 * density).toInt(), (3 * density).toInt(), (9 * density).toInt(), (3 * density).toInt())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 999f * density
                    setColor(palette.badgeBgColor)
                }
            }

            val titleView = TextView(themedContext).apply {
                text = ModuleResources.string(themedContext, R.string.launcher_category_layout_panel_title)
                textSize = 15f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(palette.titleColor)
            }

            val header = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(titleView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(sizeBadge)
            }
            content.addView(
                header,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )

            val gridView = WordGridSelectorView(
                context = themedContext,
                isDark = palette.isDark,
                accentColor = palette.accentColor,
                initialCols = selectedX,
                initialRows = selectedY,
            ) { cols, rows ->
                selectedX = cols
                selectedY = rows
                sizeBadge.text = "$cols × $rows"
            }
            content.addView(
                gridView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = (12 * density).toInt()
                    bottomMargin = (12 * density).toInt()
                    gravity = Gravity.CENTER_HORIZONTAL
                },
            )

            val resetButton = createPillButton(
                context = themedContext,
                label = ModuleResources.string(themedContext, R.string.launcher_category_layout_reset),
                textColor = palette.secondaryColor,
                bgColor = palette.secondaryBgColor,
                density = density,
                bold = false,
            ) {
                gridView.setSelection(
                    LauncherCategoryConfig.DEFAULT_GROUP_SPAN,
                    LauncherCategoryConfig.DEFAULT_GROUP_SPAN,
                )
                selectedX = LauncherCategoryConfig.DEFAULT_GROUP_SPAN
                selectedY = LauncherCategoryConfig.DEFAULT_GROUP_SPAN
                sizeBadge.text = "$selectedX × $selectedY"
            }

            val confirmButton = createPillButton(
                context = themedContext,
                label = ModuleResources.string(themedContext, R.string.oplus_input_dialog_ok),
                textColor = Color.WHITE,
                bgColor = palette.accentColor,
                density = density,
                bold = true,
            ) {
                host.dismissWithAnim {
                    onConfirm(selectedX, selectedY)
                }
            }

            val footer = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(resetButton)
                addView(View(themedContext), LinearLayout.LayoutParams(0, 1, 1f))
                addView(confirmButton)
            }
            content.addView(
                footer,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            content
        }
    }

    fun showRename(
        activity: Activity,
        anchor: View,
        currentName: String,
        isCustom: Boolean,
        hasOverride: Boolean,
        handles: CategoryModeHandles,
        onConfirm: (newName: String) -> Unit,
        onRestore: (() -> Unit)? = null,
    ): PopupWindow? {
        return showGlassPanel(
            activity = activity,
            anchor = anchor,
            handles = handles,
            needsIme = true,
        ) { themedContext, palette, host ->
            val density = palette.density
            val panelWidthPx = (248 * density).toInt()
            val content = LinearLayout(themedContext).apply {
                orientation = LinearLayout.VERTICAL
                val padH = (16 * density).toInt()
                val padV = (14 * density).toInt()
                setPadding(padH, padV, padH, padV)
                minimumWidth = panelWidthPx
            }

            val titleView = TextView(themedContext).apply {
                text = ModuleResources.string(themedContext, R.string.launcher_category_name_dialog_title)
                textSize = 15f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(palette.titleColor)
            }
            content.addView(
                titleView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )

            val editText = EditText(themedContext).apply {
                setText(currentName)
                setSelection(text?.length ?: 0)
                hint = ModuleResources.string(themedContext, R.string.launcher_category_name_dialog_placeholder)
                textSize = 14f
                setTextColor(palette.titleColor)
                setHintTextColor(palette.secondaryColor)
                background = null
                isSingleLine = true
                imeOptions = EditorInfo.IME_ACTION_DONE
                filters = arrayOf(InputFilter.LengthFilter(LauncherCategoryConfig.MAX_NAME_LENGTH))
                setPadding(0, (8 * density).toInt(), (4 * density).toInt(), (8 * density).toInt())
            }

            val clearButton = TextView(themedContext).apply {
                text = "×"
                textSize = 15f
                gravity = Gravity.CENTER
                setTextColor(palette.secondaryColor)
                val size = (22 * density).toInt()
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginStart = (4 * density).toInt()
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(palette.secondaryBgColor)
                }
                visibility = if (currentName.isNotEmpty()) View.VISIBLE else View.GONE
                setOnClickListener {
                    editText.setText("")
                }
            }

            val inputRow = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((12 * density).toInt(), (2 * density).toInt(), (8 * density).toInt(), (2 * density).toInt())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 12f * density
                    setColor(palette.inputBgColor)
                    setStroke(ceil(0.8f * density).toInt().coerceAtLeast(1), palette.inputStrokeColor)
                }
                addView(editText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(clearButton)
            }
            content.addView(
                inputRow,
                LinearLayout.LayoutParams(
                    panelWidthPx - (32 * density).toInt(),
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = (12 * density).toInt()
                    bottomMargin = (14 * density).toInt()
                },
            )

            lateinit var confirmButton: TextView
            fun canSubmit(raw: CharSequence?): Boolean =
                isCustom || !raw?.toString()?.trim().isNullOrEmpty()

            fun updateConfirmState(raw: CharSequence?) {
                val enabled = canSubmit(raw)
                confirmButton.isEnabled = enabled
                confirmButton.alpha = if (enabled) 1f else 0.45f
            }

            fun hideIme() {
                runCatching {
                    val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.hideSoftInputFromWindow(editText.windowToken, 0)
                }
            }

            @Suppress("DEPRECATION") // SHOW_IMPLICIT is the implicit-show flag the host keyboard expects
            fun submit() {
                val text = editText.text?.toString().orEmpty()
                if (!canSubmit(text)) return
                hideIme()
                host.dismissWithAnim {
                    onConfirm(text)
                }
            }

            val secondaryButton = if (!isCustom && hasOverride && onRestore != null) {
                createPillButton(
                    context = themedContext,
                    label = ModuleResources.string(themedContext, R.string.launcher_category_restore_name),
                    textColor = palette.secondaryColor,
                    bgColor = palette.secondaryBgColor,
                    density = density,
                    bold = false,
                ) {
                    hideIme()
                    host.dismissWithAnim {
                        onRestore()
                    }
                }
            } else {
                createPillButton(
                    context = themedContext,
                    label = ModuleResources.string(themedContext, R.string.oplus_input_dialog_cancel),
                    textColor = palette.secondaryColor,
                    bgColor = palette.secondaryBgColor,
                    density = density,
                    bold = false,
                ) {
                    hideIme()
                    host.dismissWithAnim {}
                }
            }

            confirmButton = createPillButton(
                context = themedContext,
                label = ModuleResources.string(themedContext, R.string.oplus_input_dialog_ok),
                textColor = Color.WHITE,
                bgColor = palette.accentColor,
                density = density,
                bold = true,
            ) {
                submit()
            }
            updateConfirmState(currentName)

            editText.addTextChangedListener(
                object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        clearButton.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                        updateConfirmState(s)
                    }
                }
            )
            editText.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    submit()
                    true
                } else {
                    false
                }
            }

            val footer = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(secondaryButton)
                addView(View(themedContext), LinearLayout.LayoutParams(0, 1, 1f))
                addView(confirmButton)
            }
            content.addView(
                footer,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )

            editText.post {
                editText.requestFocus()
                editText.selectAll()
                runCatching {
                    val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    // SHOW_IMPLICIT is deprecated but still the implicit-show flag the IME expects.
                    @Suppress("DEPRECATION")
                    imm?.showSoftInput(editText, InputMethodManager.SHOW_IMPLICIT)
                }
            }
            content
        }
    }

    private fun showGlassPanel(
        activity: Activity,
        anchor: View,
        handles: CategoryModeHandles,
        needsIme: Boolean,
        buildContent: (themedContext: Context, palette: PanelPalette, host: GlassPanelHost) -> View,
    ): PopupWindow? {
        dismiss()
        return runCatching {
            if (activity.isFinishing || activity.isDestroyed || !anchor.isAttachedToWindow) {
                return@runCatching null
            }
            val themedContext = if (handles.categoryPopupThemeId != 0) {
                ContextThemeWrapper(activity, handles.categoryPopupThemeId)
            } else {
                activity
            }
            val density = themedContext.resources.displayMetrics.density
            val isDark = (themedContext.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

            val palette = PanelPalette(
                density = density,
                isDark = isDark,
                accentColor = if (isDark) Color.rgb(0x47, 0x88, 0xFF) else Color.rgb(0x16, 0x64, 0xFF),
                titleColor = if (isDark) Color.rgb(0xF2, 0xF4, 0xF8) else Color.rgb(0x18, 0x1A, 0x1F),
                secondaryColor = if (isDark) Color.argb(0xCC, 0xEB, 0xEE, 0xF5) else Color.argb(0xB8, 0x1F, 0x23, 0x29),
                secondaryBgColor = if (isDark) Color.argb(0x1C, 0xFF, 0xFF, 0xFF) else Color.argb(0x0E, 0x00, 0x00, 0x00),
                badgeBgColor = if (isDark) Color.argb(0x30, 0x47, 0x88, 0xFF) else Color.argb(0x1E, 0x16, 0x64, 0xFF),
                inputBgColor = if (isDark) Color.argb(0x18, 0xFF, 0xFF, 0xFF) else Color.argb(0x0A, 0x00, 0x00, 0x00),
                inputStrokeColor = if (isDark) Color.argb(0x28, 0xFF, 0xFF, 0xFF) else Color.argb(0x18, 0x00, 0x00, 0x00),
            )

            var popupRef: PopupWindow? = null
            var surfaceRef: FrameLayout? = null
            var dismissing = false
            val host = GlassPanelHost { onDismissed ->
                if (dismissing) return@GlassPanelHost
                dismissing = true
                val popup = popupRef
                val surface = surfaceRef
                if (popup != null && surface != null) {
                    dismissAnimated(popup, surface, onDismissed)
                } else {
                    popup?.dismiss()
                    onDismissed()
                }
            }

            val content = buildContent(themedContext, palette, host)
            val surface = createGlassSurface(themedContext, handles, isDark, density, content)
            surfaceRef = surface

            val popup = PopupWindow(
                surface,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                true,
            ).apply {
                setBackgroundDrawable(null)
                animationStyle = 0
                isOutsideTouchable = true
                elevation = 0f
                if (needsIme) {
                    inputMethodMode = PopupWindow.INPUT_METHOD_NEEDED
                    softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
                }
                setOnDismissListener {
                    if (activePopup === this) activePopup = null
                }
            }
            popupRef = popup
            activePopup = popup

            surface.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            val panelWidth = surface.measuredWidth
            val panelHeight = surface.measuredHeight
            val displayMetrics = activity.resources.displayMetrics
            val marginPx = (12 * density).toInt()
            val anchorLoc = IntArray(2)
            anchor.getLocationInWindow(anchorLoc)

            val targetX = (anchorLoc[0] + anchor.width - panelWidth)
                .coerceIn(marginPx, (displayMetrics.widthPixels - panelWidth - marginPx).coerceAtLeast(marginPx))
            val belowY = anchorLoc[1] + anchor.height + (6 * density).toInt()
            val maxY = (displayMetrics.heightPixels - panelHeight - marginPx).coerceAtLeast(marginPx)
            val showBelow = belowY <= maxY
            val targetY = if (showBelow) {
                belowY
            } else {
                (anchorLoc[1] - panelHeight - (6 * density).toInt()).coerceAtLeast(marginPx)
            }

            surface.pivotX = ((anchorLoc[0] + anchor.width / 2f) - targetX).coerceIn(0f, panelWidth.toFloat())
            surface.pivotY = if (showBelow) 0f else panelHeight.toFloat()
            surface.scaleX = 0.84f
            surface.scaleY = 0.84f
            surface.alpha = 0f

            popup.showAtLocation(anchor, Gravity.NO_GRAVITY, targetX, targetY)
            surface.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(ENTER_DURATION_MS)
                .setInterpolator(COUI_EASE_INTERPOLATOR)
                .start()
            popup
        }.onFailure {
            Log.w(TAG, "Failed to show floating glass panel", it)
        }.getOrNull()
    }

    private fun createPillButton(
        context: Context,
        label: String,
        textColor: Int,
        bgColor: Int,
        density: Float,
        bold: Boolean,
        onClick: () -> Unit,
    ): TextView =
        TextView(context).apply {
            text = label
            textSize = 13f
            if (bold) {
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            setTextColor(textColor)
            val padH = if (bold) (14 * density).toInt() else (10 * density).toInt()
            val padV = (7 * density).toInt()
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f * density
                setColor(bgColor)
            }
            setOnClickListener { onClick() }
        }

    private fun dismissAnimated(
        popup: PopupWindow,
        surface: View,
        onDismissed: () -> Unit,
    ) {
        surface.animate().cancel()
        surface.animate()
            .scaleX(0.86f)
            .scaleY(0.86f)
            .alpha(0f)
            .setDuration(EXIT_DURATION_MS)
            .setInterpolator(COUI_EASE_INTERPOLATOR)
            .withEndAction {
                runCatching {
                    if (popup.isShowing) popup.dismiss()
                }
                onDismissed()
            }
            .start()
    }

    private fun createGlassSurface(
        context: Context,
        handles: CategoryModeHandles,
        isDark: Boolean,
        density: Float,
        content: View,
    ): FrameLayout {
        val roundLayoutClass = handles.couiRoundLayoutClass
        val roundLayout = if (roundLayoutClass != null && FrameLayout::class.java.isAssignableFrom(roundLayoutClass)) {
            runCatching {
                roundLayoutClass.getConstructor(Context::class.java).newInstance(context) as? FrameLayout
            }.getOrNull()
        } else {
            null
        }
        val blurEnabled = if (roundLayout != null) {
            runCatching {
                roundLayout.javaClass.getMethod("setClipMode", Integer.TYPE)
                    .invoke(roundLayout, 1)
            }
            roundLayout.clipToOutline = true
            enableBlurIfAvailable(roundLayout, handles)
        } else {
            false
        }
        // Backdrop sits on an inner child layer; RoundFrameLayout replaces the outer background at
        // attach time.
        val backdrop = FrameLayout(context).apply {
            background = createGlassBackgroundDrawable(isDark, density, blurEnabled)
            addView(
                content,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        if (roundLayout != null) {
            roundLayout.addView(
                backdrop,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            return roundLayout
        }
        return backdrop.apply {
            clipToOutline = true
        }
    }

    private fun enableBlurIfAvailable(container: FrameLayout, handles: CategoryModeHandles): Boolean {
        val builderField = handles.couiRoundLayoutBlurBuilderField ?: return false
        val enableMethod = handles.couiBlurBuilderEnableMethod ?: return false
        val midEnd = handles.couiAnimLevelMidEnd ?: return false
        val enabled = runCatching {
            val builder = builderField.get(container) ?: return@runCatching false
            enableMethod.invoke(builder, true, midEnd)
            val checkBlur = container.javaClass.methods.firstOrNull {
                it.name == "getUseBackgroundBlur" && it.parameterCount == 0
            }
            (checkBlur?.invoke(container) as? Boolean) ?: true
        }.getOrDefault(false)
        return enabled
    }

    private fun createGlassBackgroundDrawable(
        isDark: Boolean,
        density: Float,
        blurEnabled: Boolean,
    ): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 22f * density
            val bgAlpha = if (blurEnabled) 0xDB else 0xEC
            setColor(
                if (isDark) Color.argb(bgAlpha, 0x26, 0x28, 0x2E)
                else Color.argb(bgAlpha, 0xF7, 0xF8, 0xFB)
            )
            setStroke(
                ceil(0.8f * density).toInt().coerceAtLeast(1),
                if (isDark) Color.argb(0x28, 0xFF, 0xFF, 0xFF) else Color.argb(0x16, 0x00, 0x00, 0x00),
            )
        }

    /**
     * Interactive 4x4 grid supporting both click-to-pick and drag-to-resize like Word's table picker.
     */
    private class WordGridSelectorView(
        context: Context,
        isDark: Boolean,
        accentColor: Int,
        initialCols: Int,
        initialRows: Int,
        private val onSelectionChanged: (cols: Int, rows: Int) -> Unit,
    ) : View(context) {

        private val density = resources.displayMetrics.density
        private val outerInsetPx = 4f * density
        private val cellSizePx = 35f * density
        private val gapPx = 6f * density
        private val cornerPx = 8f * density
        private val rect = RectF()

        private var selectedCols = initialCols.coerceIn(1, GRID_DIM)
        private var selectedRows = initialRows.coerceIn(1, GRID_DIM)

        private val inactiveFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = if (isDark) Color.argb(0x1C, 0xFF, 0xFF, 0xFF) else Color.argb(0x12, 0x00, 0x00, 0x00)
        }

        private val inactiveStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f * density
            color = if (isDark) Color.argb(0x22, 0xFF, 0xFF, 0xFF) else Color.argb(0x14, 0x00, 0x00, 0x00)
        }

        private val activeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(
                0x36,
                Color.red(accentColor),
                Color.green(accentColor),
                Color.blue(accentColor),
            )
        }

        private val activeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f * density
            color = accentColor
        }

        private val totalSizePx = ceil(
            outerInsetPx * 2f + GRID_DIM * cellSizePx + (GRID_DIM - 1) * gapPx
        ).toInt()

        fun setSelection(cols: Int, rows: Int) {
            val nextCols = cols.coerceIn(1, GRID_DIM)
            val nextRows = rows.coerceIn(1, GRID_DIM)
            if (nextCols == selectedCols && nextRows == selectedRows) return
            selectedCols = nextCols
            selectedRows = nextRows
            invalidate()
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(
                resolveSize(totalSizePx, widthMeasureSpec),
                resolveSize(totalSizePx, heightMeasureSpec),
            )
        }

        override fun onDraw(canvas: Canvas) {
            val pitch = cellSizePx + gapPx
            for (r in 0 until GRID_DIM) {
                for (c in 0 until GRID_DIM) {
                    val left = outerInsetPx + c * pitch
                    val top = outerInsetPx + r * pitch
                    rect.set(left, top, left + cellSizePx, top + cellSizePx)
                    val active = c < selectedCols && r < selectedRows
                    canvas.drawRoundRect(
                        rect,
                        cornerPx,
                        cornerPx,
                        if (active) activeFillPaint else inactiveFillPaint,
                    )
                    canvas.drawRoundRect(
                        rect,
                        cornerPx,
                        cornerPx,
                        if (active) activeStrokePaint else inactiveStrokePaint,
                    )
                }
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    updateFromTouch(event.x, event.y)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    updateFromTouch(event.x, event.y)
                    return true
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        private fun updateFromTouch(x: Float, y: Float) {
            val pitch = cellSizePx + gapPx
            val cols = (((x - outerInsetPx) / pitch).toInt() + 1).coerceIn(1, GRID_DIM)
            val rows = (((y - outerInsetPx) / pitch).toInt() + 1).coerceIn(1, GRID_DIM)
            if (cols != selectedCols || rows != selectedRows) {
                selectedCols = cols
                selectedRows = rows
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                invalidate()
                onSelectionChanged(cols, rows)
            }
        }
    }
}
