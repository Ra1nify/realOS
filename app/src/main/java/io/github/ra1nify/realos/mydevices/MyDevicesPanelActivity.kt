package io.github.ra1nify.realos.mydevices

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.Blinds
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.dialog.Dialog as CouiDialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.menu.couiMenuAnchor
import com.itos.coui.menu.rememberCouiMenuAnchor
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.theme.LocalCouiDarkTheme
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import com.itos.coui.topappbar.TopAppBar as CouiTopAppBar
import com.itos.coui.topappbar.TopAppBarButton as CouiTopAppBarButton
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.ui.components.BasicComponentGroup
import io.github.ra1nify.realos.ui.components.Icon
import io.github.ra1nify.realos.ui.components.MenuMaterialPageRoot
import io.github.ra1nify.realos.ui.components.preference.JumpPreference
import io.github.ra1nify.realos.ui.components.preference.OverlayDropdownPreference
import io.github.ra1nify.realos.ui.components.preference.SliderPreference
import io.github.ra1nify.realos.ui.components.preference.SwitchPreference
import io.github.ra1nify.realos.ui.theme.AppTheme
import io.github.ra1nify.realos.ui.theme.RealOSTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Level-1 half-sheet device control panel owned by realOS, aligned with ColorOS
 * OneSpaceDetailActivity (panel-owned BackgroundBlurDrawable, COUI liquid-glass toolbar buttons,
 * dynamic height up to the status-bar safe area, and Level-2 Activity navigation).
 */
class MyDevicesPanelActivity : ComponentActivity() {

    private var entityIdState by mutableStateOf("")
    private var initialFallbackDevice by mutableStateOf<SmartDevice?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!readIntentArgs(intent)) {
            finish()
            return
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        window.setDimAmount(0f)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)

        MyDevicesSyncManager.refreshLocalProjection(this)
        MyDevicesSyncManager.refreshControlsAsync(this, force = true)

        setContent {
            RealOSTheme {
                MenuMaterialPageRoot(modifier = Modifier.fillMaxSize()) {
                    DevicePanelHalfSheet(
                        entityId = entityIdState,
                        fallbackDevice = initialFallbackDevice,
                        onOpenSubPage = { subPageType, subEntityId ->
                            val subIntent = Intent(this, MyDevicesDetailActivity::class.java).apply {
                                putExtra(MyDevicesContract.EXTRA_ENTITY_ID, entityIdState)
                                putExtra(MyDevicesContract.EXTRA_SUBPAGE_TYPE, subPageType)
                                if (!subEntityId.isNullOrEmpty()) {
                                    putExtra(MyDevicesContract.EXTRA_SUB_ENTITY_ID, subEntityId)
                                }
                            }
                            startActivity(subIntent)
                        },
                        onDismiss = {
                            finish()
                            @Suppress("DEPRECATION")
                            overridePendingTransition(0, 0)
                        },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntentArgs(intent)
        MyDevicesSyncManager.refreshLocalProjection(this)
        MyDevicesSyncManager.refreshControlsAsync(this, force = true)
    }

    override fun onResume() {
        super.onResume()
        MyDevicesSyncManager.refreshLocalProjection(this)
        MyDevicesSyncManager.refreshControlsAsync(this, force = false)
    }

    private fun readIntentArgs(intent: Intent): Boolean {
        val explicit = intent.getStringExtra(MyDevicesContract.EXTRA_ENTITY_ID)?.trim().orEmpty()
        val hostId = intent.getStringExtra(MyDevicesContract.EXTRA_HOST_DEVICE_ID)?.trim().orEmpty()
        val eid = when {
            explicit.isNotEmpty() -> explicit
            hostId.startsWith(MyDevicesContract.VIRTUAL_ID_PREFIX) ->
                hostId.removePrefix(MyDevicesContract.VIRTUAL_ID_PREFIX)
            else -> ""
        }
        if (eid.isEmpty()) return false
        entityIdState = eid
        val rawJson = intent.getStringExtra(MyDevicesContract.EXTRA_DEVICE_JSON)
        initialFallbackDevice = rawJson?.let {
            runCatching { SmartDevice.fromJson(JSONObject(it)) }.getOrNull()
        }
        return true
    }
}

@Composable
private fun DevicePanelHalfSheet(
    entityId: String,
    fallbackDevice: SmartDevice?,
    onOpenSubPage: (subPageType: String, subEntityId: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by MyDevicesSyncManager.projectedSnapshot.collectAsState()
    val device = remember(snapshot, entityId, fallbackDevice) {
        snapshot.firstOrNull { it.entityId == entityId } ?: fallbackDevice
    }

    // 1f = hidden below bottom edge, 0f = fully expanded.
    val slideProgress = remember { Animatable(1f) }
    var panelHeightPx by remember { mutableIntStateOf(0) }
    var dismissing by remember { mutableStateOf(false) }
    var showRemoveConfirm by remember { mutableStateOf(false) }
    var moreMenuExpanded by remember { mutableStateOf(false) }
    val moreMenuAnchor = rememberCouiMenuAnchor()
    var editingTextEntity by remember { mutableStateOf<SmartRelatedEntity?>(null) }
    var textDialogValue by remember { mutableStateOf(TextFieldValue("")) }

    // Keyed on Unit so later layout height changes never cancel the enter spring mid-flight.
    LaunchedEffect(Unit) {
        snapshotFlow { panelHeightPx }.first { it > 0 }
        if (!dismissing) {
            slideProgress.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.96f,
                    stiffness = 260f,
                    visibilityThreshold = 0.0005f,
                ),
            )
        }
    }

    fun requestDismiss() {
        if (dismissing) return
        dismissing = true
    }

    LaunchedEffect(dismissing) {
        if (dismissing) {
            slideProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 520f,
                    visibilityThreshold = 0.001f,
                ),
            )
            onDismiss()
        }
    }

    BackHandler(enabled = !dismissing) {
        requestDismiss()
    }

    fun dispatch(targetId: String, action: SmartActionType, value: String? = null, mode: String? = null) {
        scope.launch(Dispatchers.IO) {
            MyDevicesSyncManager.executeActionBlocking(context, targetId, action, value, mode)
        }
    }

    val dark = LocalCouiDarkTheme.current ?: isSystemInDarkTheme()
    val density = LocalDensity.current
    val sheetCorner = 38.dp
    val sheetShape = RoundedCornerShape(topStart = sheetCorner, topEnd = sheetCorner)
    val toolbarBackdrop = rememberCouiBackdrop()
    val scrimAlpha = ((1f - slideProgress.value).coerceIn(0f, 1f)) * 0.40f
    val glassEdgeColor = if (dark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.78f)
    val sourceLabel = remember(device?.entityId) {
        device?.let { resolveSourceLabel(context, it.entityId) } ?: MyDevicesContract.VIRTUAL_APP_LABEL
    }

    // Fills up to the status bar safe area; wraps content when shorter and scrolls only once full.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = scrimAlpha))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { requestDismiss() }
            .statusBarsPadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 540.dp)
                .onSizeChanged { size ->
                    if (size.height > 0) panelHeightPx = size.height
                }
                .alpha(if (panelHeightPx > 0) 1f else 0f)
                // Layout offset keeps ViewRootImpl BackgroundBlurDrawable in lockstep with the panel.
                .offset {
                    val h = panelHeightPx
                    IntOffset(0, if (h > 0) (slideProgress.value * h).roundToInt() else 0)
                }
                .clip(sheetShape)
                .border(width = 1.dp, color = glassEdgeColor, shape = sheetShape)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) {},
        ) {
            FrostedSheetBackdropView(
                dark = dark,
                cornerRadiusPx = with(density) { sheetCorner.toPx() },
                blurRadiusPx = with(density) { 64.dp.toPx() }.roundToInt(),
                modifier = Modifier.matchParentSize(),
            )

            // Scrollable sheet body recorded into toolbarBackdrop for live COUI glass refraction.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .couiBackdrop(toolbarBackdrop),
            ) {
                if (device == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 72.dp, start = 24.dp, end = 24.dp, bottom = 24.dp)
                            .navigationBarsPadding(),
                    ) {
                        CouiText(
                            text = stringResource(R.string.mydevices_state_offline),
                            kind = CouiTextKind.ItemSummary,
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(top = 64.dp, start = 16.dp, end = 16.dp)
                            .navigationBarsPadding(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                    // Melody OneSpace-style Hero Header: 32sp title + status line + 225dp interactive preview
                    OneSpaceDeviceHeroHeader(
                        device = device,
                        dark = dark,
                        onTogglePrimary = {
                            if (device.isControllable && device.isOnline) {
                                val nextAction = when (device.domain) {
                                    SmartDeviceDomain.COVER -> if (device.isActive) SmartActionType.CLOSE_COVER else SmartActionType.OPEN_COVER
                                    SmartDeviceDomain.LOCK -> if (device.isActive) SmartActionType.UNLOCK else SmartActionType.LOCK
                                    else -> if (device.isActive) SmartActionType.TURN_OFF else SmartActionType.TURN_ON
                                }
                                dispatch(device.entityId, nextAction)
                            }
                        },
                    )

                    PrimaryDeviceControlsSection(
                        device = device,
                        onDispatch = { action, value, mode -> dispatch(device.entityId, action, value, mode) },
                    )

                    val interactiveRelated = remember(device.relatedEntities) {
                        device.relatedEntities.filter {
                            it.kind == SmartRelatedKind.SWITCH ||
                                it.kind == SmartRelatedKind.NUMBER ||
                                it.kind == SmartRelatedKind.BUTTON ||
                                it.kind == SmartRelatedKind.COLOR ||
                                it.kind == SmartRelatedKind.TEXT ||
                                (it.kind == SmartRelatedKind.SELECT && it.options.isNotEmpty())
                        }
                    }
                    if (interactiveRelated.isNotEmpty()) {
                        BasicComponentGroup(title = stringResource(R.string.mydevices_panel_more_controls)) {
                            interactiveRelated.forEach { rel ->
                                when (rel.kind) {
                                    SmartRelatedKind.SWITCH -> {
                                        SwitchPreference(
                                            checked = rel.isActive,
                                            onCheckedChange = { checked ->
                                                dispatch(
                                                    rel.entityId,
                                                    if (checked) SmartActionType.TURN_ON else SmartActionType.TURN_OFF,
                                                )
                                            },
                                            title = rel.name,
                                            summary = if (rel.isActive) {
                                                stringResource(R.string.mydevices_state_on)
                                            } else {
                                                stringResource(R.string.mydevices_state_off)
                                            },
                                            enabled = rel.isOnline,
                                        )
                                    }

                                    SmartRelatedKind.NUMBER -> {
                                        RelatedNumberSliderRow(
                                            rel = rel,
                                            onCommit = { v ->
                                                dispatch(rel.entityId, SmartActionType.SET_NUMBER, value = v.toString())
                                            },
                                        )
                                    }

                                    SmartRelatedKind.SELECT -> {
                                        val selectedIdx = rel.options.indexOfFirst {
                                            it.equals(rel.state, ignoreCase = true)
                                        }
                                        OverlayDropdownPreference(
                                            items = rel.options,
                                            selectedIndex = selectedIdx,
                                            title = rel.name,
                                            enabled = rel.isOnline,
                                            showValue = true,
                                            onSelectedIndexChange = { idx ->
                                                val chosen = rel.options.getOrNull(idx) ?: return@OverlayDropdownPreference
                                                dispatch(rel.entityId, SmartActionType.SELECT_OPTION, mode = chosen)
                                            },
                                        )
                                    }

                                    SmartRelatedKind.COLOR -> {
                                        val hex = rel.state.ifBlank { "#FFFFFF" }
                                        val parsedColor = remember(hex) { parseComposeColor(hex) }
                                        JumpPreference(
                                            title = rel.name,
                                            statusText = hex,
                                            enabled = rel.isOnline,
                                            startAction = {
                                                Box(
                                                    modifier = Modifier
                                                        .size(22.dp)
                                                        .clip(CircleShape)
                                                        .background(parsedColor)
                                                        .border(
                                                            width = 1.dp,
                                                            color = AppTheme.colorScheme.dividerLine,
                                                            shape = CircleShape,
                                                        ),
                                                )
                                            },
                                            onClick = { onOpenSubPage(MyDevicesContract.SUBPAGE_COLOR, rel.entityId) },
                                        )
                                    }

                                    SmartRelatedKind.TEXT -> {
                                        JumpPreference(
                                            title = rel.name,
                                            statusText = rel.state,
                                            enabled = rel.isOnline,
                                            onClick = {
                                                editingTextEntity = rel
                                                textDialogValue = TextFieldValue(
                                                    text = rel.state,
                                                    selection = TextRange(rel.state.length),
                                                )
                                            },
                                        )
                                    }

                                    SmartRelatedKind.BUTTON -> {
                                        JumpPreference(
                                            title = rel.name,
                                            enabled = rel.isOnline,
                                            onClick = { dispatch(rel.entityId, SmartActionType.PRESS) },
                                        )
                                    }

                                    SmartRelatedKind.SENSOR -> Unit
                                }
                            }
                        }
                    }

                    // Level-2 entry: Sensors & Diagnostics
                    val sensorSummary = remember(device.relatedEntities) {
                        formatSensorSummary(context, device)
                    }
                    BasicComponentGroup(title = stringResource(R.string.mydevices_panel_device_info)) {
                        JumpPreference(
                            title = stringResource(R.string.mydevices_panel_sensors_entry),
                            summary = sensorSummary,
                            onClick = { onOpenSubPage(MyDevicesContract.SUBPAGE_SENSORS, null) },
                        )
                    }

                    // Bottom breathing room matching melody_app_one_space_preference_foot_height_new
                    Spacer(modifier = Modifier.height(28.dp))
                    }
                }
            }

            // Floating COUI liquid-glass toolbar: draggable/deformable capsule "关闭" + circular 3-dots.
            CouiTopAppBar(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp),
                title = {},
                navigationIcon = {
                    CouiTopAppBarButton(
                        onClick = { requestDismiss() },
                        text = true,
                    ) {
                        CouiText(
                            text = stringResource(R.string.mydevices_panel_cover_close),
                            kind = CouiTextKind.ItemTitle,
                            color = AppTheme.colorScheme.onSurface,
                        )
                    }
                },
                actions = {
                    Box {
                        CouiTopAppBarButton(
                            modifier = Modifier.couiMenuAnchor(moreMenuAnchor),
                            onClick = { moreMenuAnchor.open { moreMenuExpanded = true } },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = null,
                                tint = AppTheme.colorScheme.onSurface,
                            )
                        }
                        if (device != null) {
                            val menuItems = listOf(
                                CouiMenuItem(
                                    value = 0,
                                    text = stringResource(R.string.mydevices_panel_open_in_app, sourceLabel),
                                    icon = Icons.AutoMirrored.Outlined.OpenInNew,
                                ),
                                CouiMenuItem(
                                    value = 1,
                                    text = stringResource(R.string.mydevices_panel_sensors_refresh),
                                    icon = Icons.Outlined.Refresh,
                                ),
                                CouiMenuItem(
                                    value = 2,
                                    text = stringResource(R.string.mydevices_panel_remove_action),
                                    icon = Icons.Outlined.Delete,
                                ),
                            )
                            Menu(
                                items = menuItems,
                                expanded = moreMenuExpanded,
                                onDismissRequest = { moreMenuExpanded = false },
                                onItemClick = { item ->
                                    moreMenuExpanded = false
                                    when (item.value) {
                                        0 -> MyDevicesSyncManager.openSourceApp(context, device.entityId)
                                        1 -> {
                                            MyDevicesSyncManager.refreshControlsAsync(context, force = true)
                                            val refreshIntent = Intent(MyDevicesContract.ACTION_REFRESH_HA_SENSORS).apply {
                                                setPackage(MyDevicesContract.HOME_ASSISTANT_PACKAGE)
                                                if (device.haDeviceId.isNotEmpty()) {
                                                    putExtra(MyDevicesContract.EXTRA_HA_DEVICE_ID, device.haDeviceId)
                                                }
                                            }
                                            runCatching { context.sendBroadcast(refreshIntent) }
                                        }
                                        2 -> showRemoveConfirm = true
                                    }
                                },
                                anchor = moreMenuAnchor,
                            )
                        }
                    }
                },
                dark = dark,
                colors = CouiTopAppBarDefaults.colors(
                    backgroundColor = Color.Transparent,
                    dark = dark,
                ),
                windowInsets = WindowInsets(0, 0, 0, 0),
                backdrop = toolbarBackdrop,
            )
        }
    }

    // Remove confirmation dialog
    if (showRemoveConfirm && device != null) {
        CouiDialog(
            onDismissRequest = { showRemoveConfirm = false },
            title = stringResource(R.string.mydevices_panel_remove_action),
            message = stringResource(R.string.mydevices_panel_remove_confirm_msg, device.name),
            confirmAction = CouiDialogAction(
                text = stringResource(R.string.mydevices_panel_remove_action),
                style = CouiDialogActionStyle.Primary,
                onClick = {
                    showRemoveConfirm = false
                    MyDevicesSyncManager.unselectEntityFromHost(context, device.entityId)
                    requestDismiss()
                },
            ),
            dismissAction = CouiDialogAction(
                text = stringResource(android.R.string.cancel),
                style = CouiDialogActionStyle.Secondary,
                onClick = { showRemoveConfirm = false },
            ),
        )
    }

    // Text input dialog
    val textTarget = editingTextEntity
    if (textTarget != null) {
        InputDialog(
            value = textDialogValue,
            onValueChange = { textDialogValue = it },
            onDismissRequest = { editingTextEntity = null },
            title = textTarget.name,
            placeholder = stringResource(R.string.mydevices_text_input_hint),
            clearContentDescription = stringResource(android.R.string.cancel),
            confirmAction = CouiDialogAction(
                text = stringResource(R.string.mydevices_text_confirm),
                style = CouiDialogActionStyle.Primary,
                onClick = {
                    val nextVal = textDialogValue.text.trim()
                    editingTextEntity = null
                    dispatch(textTarget.entityId, SmartActionType.SET_TEXT, value = nextVal)
                },
            ),
            dismissAction = CouiDialogAction(
                text = stringResource(android.R.string.cancel),
                style = CouiDialogActionStyle.Secondary,
                onClick = { editingTextEntity = null },
            ),
        )
    }
}

@Composable
private fun FrostedSheetBackdropView(
    dark: Boolean,
    cornerRadiusPx: Float,
    blurRadiusPx: Int,
    modifier: Modifier = Modifier,
) {
    val blendColor = if (dark) Color(0xCC18181A).toArgb() else Color(0xD8F2F3F5).toArgb()
    val fallbackColor = if (dark) Color(0xEB18181A).toArgb() else Color(0xF2F2F3F5).toArgb()
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            object : View(ctx) {
                private var blurDrawable: Drawable? = null

                override fun onAttachedToWindow() {
                    super.onAttachedToWindow()
                    applyFrostedBackground()
                }

                override fun onDetachedFromWindow() {
                    background = null
                    blurDrawable = null
                    super.onDetachedFromWindow()
                }

                fun applyFrostedBackground() {
                    val created = runCatching {
                        val vri = View::class.java.getMethod("getViewRootImpl").invoke(this) ?: return@runCatching null
                        val drawable = vri.javaClass.getMethod("createBackgroundBlurDrawable").invoke(vri) as? Drawable
                            ?: return@runCatching null
                        val cls = drawable.javaClass
                        cls.getMethod("setBlurRadius", Integer.TYPE).invoke(drawable, blurRadiusPx)
                        cls.getMethod(
                            "setCornerRadius",
                            java.lang.Float.TYPE,
                            java.lang.Float.TYPE,
                            java.lang.Float.TYPE,
                            java.lang.Float.TYPE,
                        ).invoke(drawable, cornerRadiusPx, cornerRadiusPx, 0f, 0f)
                        cls.getMethod("setColor", Integer.TYPE).invoke(drawable, blendColor)
                        drawable
                    }.getOrNull()
                    if (created != null) {
                        blurDrawable = created
                        background = created
                    } else {
                        setBackgroundColor(fallbackColor)
                    }
                }
            }
        },
        update = { view ->
            runCatching {
                val bg = view.background
                if (bg != null && bg.javaClass.simpleName.contains("BackgroundBlurDrawable")) {
                    bg.javaClass.getMethod("setColor", Integer.TYPE).invoke(bg, blendColor)
                    bg.javaClass.getMethod("setBlurRadius", Integer.TYPE).invoke(bg, blurRadiusPx)
                }
            }
        },
    )
}

@Composable
private fun OneSpaceDeviceHeroHeader(
    device: SmartDevice,
    dark: Boolean,
    onTogglePrimary: () -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val statusText = remember(device) {
        MyDevicesStatusFormatter.formatStatus(context.resources, device)
    }
    val subTextColor = if (dark) Color(0x99FFFFFF) else Color(0x99000000)
    val dividerColor = if (dark) Color(0x33FFFFFF) else Color(0x26000000)
    val dotColor = when {
        !device.isOnline -> Color(0xFF8E8E93)
        device.isActive -> Color(0xFF53C56C)
        else -> Color(0xFF8E8E93)
    }

    val heroSensors = remember(device.relatedEntities) {
        device.relatedEntities
            .filter {
                it.kind == SmartRelatedKind.SENSOR &&
                    it.entityCategory != "diagnostic" &&
                    it.entityCategory != "config" &&
                    it.isOnline
            }
            .sortedByDescending { rel ->
                when (rel.deviceClass.lowercase()) {
                    "power", "temperature", "humidity", "battery" -> 2
                    "" -> 0
                    else -> 1
                }
            }
            .take(2)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
    ) {
        // Large left-aligned device title matching Melody OneSpace (32sp)
        M3Text(
            text = device.name,
            fontSize = 32.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 38.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = AppTheme.colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Clean single-line status + vertical divider + sensor metrics (matches Melody status_info)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(modifier = Modifier.width(6.dp))
            CouiText(
                text = statusText,
                kind = CouiTextKind.ItemSummary,
                color = subTextColor,
            )
            if (heroSensors.isNotEmpty()) {
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(12.dp)
                        .background(dividerColor),
                )
                Spacer(modifier = Modifier.width(10.dp))
                val metricLine = heroSensors.joinToString(" · ") { rel ->
                    if (rel.haDomain == "binary_sensor") {
                        rel.name
                    } else if (rel.unit.isNotEmpty()) {
                        "${rel.name} ${rel.state}${rel.unit}"
                    } else {
                        "${rel.name} ${rel.state}"
                    }
                }
                CouiText(
                    text = metricLine,
                    kind = CouiTextKind.ItemSummary,
                    color = subTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Centered 225dp Hero Preview stage matching melody_l1.xml device_image_container
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(225.dp)
                .clickable(
                    enabled = device.isControllable && device.isOnline,
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onTogglePrimary()
                },
            contentAlignment = Alignment.Center,
        ) {
            if (device.domain == SmartDeviceDomain.LIGHT) {
                LightHeroPreview(device = device, dark = dark)
            } else {
                GenericDeviceHeroPreview(device = device, dark = dark)
            }
        }
    }
}

@Composable
private fun LightHeroPreview(
    device: SmartDevice,
    dark: Boolean,
) {
    val isLit = device.isOnline && device.isActive
    val brightnessFrac = ((device.brightnessPct ?: if (isLit) 100 else 0) / 100f).coerceIn(0f, 1f)
    val rawTint = remember(device.relatedEntities) {
        val colorRel = device.relatedEntities.firstOrNull { it.kind == SmartRelatedKind.COLOR }
        if (colorRel != null && colorRel.state.startsWith("#")) {
            parseComposeColor(colorRel.state)
        } else {
            val ctRel = device.relatedEntities.firstOrNull {
                it.kind == SmartRelatedKind.NUMBER && (
                    it.serviceParam == "color_temp_kelvin" ||
                        it.entityId.contains("color_temp", ignoreCase = true) ||
                        it.entityId.contains("se_wen", ignoreCase = true) ||
                        it.name.contains("色温") ||
                        it.name.contains("色溫")
                    )
            }
            val kelvin = ctRel?.numericValue?.toFloat()
            if (kelvin != null) kelvinToComposeColor(kelvin) else Color(0xFFFFD9A0)
        }
    }

    val animatedTint by animateColorAsState(
        targetValue = if (isLit) rawTint else if (dark) Color(0xFF3A3A3C) else Color(0xFFD8D8DC),
        animationSpec = tween(durationMillis = 320),
        label = "lightTint",
    )
    val animatedGlow by animateFloatAsState(
        targetValue = if (isLit) (0.28f + 0.55f * brightnessFrac) else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "lightGlow",
    )

    val bezelColor = if (dark) Color(0xFF48484A) else Color(0xFFE5E5EA)
    val offCoreColor = if (dark) Color(0xFF2C2C2E) else Color(0xFFF7F7FA)

    Box(
        modifier = Modifier.size(208.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f

            // Outer ambient glow halo reacting live to brightness and color
            if (animatedGlow > 0.01f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            animatedTint.copy(alpha = (animatedGlow * 0.58f).coerceIn(0f, 0.72f)),
                            animatedTint.copy(alpha = (animatedGlow * 0.22f).coerceIn(0f, 0.35f)),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = maxR,
                    ),
                    radius = maxR,
                    center = center,
                )
            }

            // Ceiling lamp outer housing ring
            val lampRadius = maxR * 0.58f
            drawCircle(
                color = bezelColor,
                radius = lampRadius + 3.dp.toPx(),
                center = center,
            )

            // Diffuser surface
            drawCircle(
                brush = if (isLit) {
                    Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.94f),
                            animatedTint.copy(alpha = 0.72f),
                            animatedTint.copy(alpha = 0.92f),
                        ),
                        center = Offset(center.x, center.y - lampRadius * 0.12f),
                        radius = lampRadius * 1.1f,
                    )
                } else {
                    Brush.radialGradient(
                        colors = listOf(offCoreColor, bezelColor.copy(alpha = 0.75f)),
                        center = center,
                        radius = lampRadius,
                    )
                },
                radius = lampRadius,
                center = center,
            )

            // Subtle inner architectural rim
            drawCircle(
                color = if (isLit) Color.White.copy(alpha = 0.55f) else bezelColor,
                radius = lampRadius - 2.dp.toPx(),
                center = center,
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Outlined.Lightbulb,
                contentDescription = null,
                tint = if (isLit) Color(0xFF1D1D1F).copy(alpha = 0.78f) else AppTheme.colorScheme.onSurfaceSecondary,
                modifier = Modifier.size(34.dp),
            )
            if (device.brightnessPct != null) {
                Spacer(modifier = Modifier.height(2.dp))
                M3Text(
                    text = if (isLit) "${device.brightnessPct}%" else stringResource(R.string.mydevices_state_off),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isLit) Color(0xFF1D1D1F).copy(alpha = 0.72f) else AppTheme.colorScheme.onSurfaceSecondary,
                )
            }
        }
    }
}

@Composable
private fun GenericDeviceHeroPreview(
    device: SmartDevice,
    dark: Boolean,
) {
    val active = device.isOnline && device.isActive
    val accent = AppTheme.colorScheme.primary
    val animatedGlow by animateFloatAsState(
        targetValue = if (active) 0.45f else 0f,
        animationSpec = tween(durationMillis = 280),
        label = "genericGlow",
    )
    val surface = if (dark) Color(0xFF2C2C2E) else Color(0xFFFFFFFF)
    val iconVec = when (device.domain) {
        SmartDeviceDomain.CLIMATE -> Icons.Outlined.AcUnit
        SmartDeviceDomain.COVER -> Icons.Outlined.Blinds
        SmartDeviceDomain.LOCK -> if (active) Icons.Outlined.Lock else Icons.Outlined.LockOpen
        SmartDeviceDomain.SENSOR -> Icons.Outlined.Sensors
        else -> Icons.Outlined.PowerSettingsNew
    }

    Box(
        modifier = Modifier.size(196.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f
            if (animatedGlow > 0.01f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = animatedGlow * 0.45f), Color.Transparent),
                        center = center,
                        radius = maxR,
                    ),
                    radius = maxR,
                    center = center,
                )
            }
            drawCircle(
                color = surface,
                radius = maxR * 0.56f,
                center = center,
            )
        }
        Icon(
            imageVector = iconVec,
            contentDescription = null,
            tint = if (active) accent else AppTheme.colorScheme.onSurfaceSecondary,
            modifier = Modifier.size(44.dp),
        )
    }
}

private fun kelvinToComposeColor(kelvin: Float): Color {
    val t = ((kelvin - 2700f) / (6500f - 2700f)).coerceIn(0f, 1f)
    val warm = Color(0xFFFFC978)
    val cool = Color(0xFFD6EAFF)
    return Color(
        red = warm.red + (cool.red - warm.red) * t,
        green = warm.green + (cool.green - warm.green) * t,
        blue = warm.blue + (cool.blue - warm.blue) * t,
        alpha = 1f,
    )
}

@Composable
private fun PrimaryDeviceControlsSection(
    device: SmartDevice,
    onDispatch: (SmartActionType, String?, String?) -> Unit,
) {
    if (!device.isControllable) return

    BasicComponentGroup {
        when (device.domain) {
            SmartDeviceDomain.LIGHT -> {
                SwitchPreference(
                    checked = device.isActive,
                    onCheckedChange = { checked ->
                        onDispatch(if (checked) SmartActionType.TURN_ON else SmartActionType.TURN_OFF, null, null)
                    },
                    title = device.name,
                    summary = if (device.isActive) {
                        stringResource(R.string.mydevices_state_on)
                    } else {
                        stringResource(R.string.mydevices_state_off)
                    },
                    enabled = device.isOnline,
                )
                val br = device.brightnessPct
                if (br != null) {
                    var sliderVal by remember(device.entityId) { mutableFloatStateOf(br.toFloat()) }
                    LaunchedEffect(br) { sliderVal = br.toFloat() }
                    SliderPreference(
                        value = sliderVal,
                        onValueChange = { sliderVal = it },
                        onValueChangeFinished = {
                            onDispatch(SmartActionType.SET_BRIGHTNESS, sliderVal.roundToInt().toString(), null)
                        },
                        title = stringResource(R.string.mydevices_panel_brightness),
                        valueText = "${sliderVal.roundToInt()}%",
                        valueRange = 0f..100f,
                        enabled = device.isOnline,
                    )
                }
            }

            SmartDeviceDomain.SWITCH -> {
                SwitchPreference(
                    checked = device.isActive,
                    onCheckedChange = { checked ->
                        onDispatch(if (checked) SmartActionType.TURN_ON else SmartActionType.TURN_OFF, null, null)
                    },
                    title = device.name,
                    summary = if (device.isActive) {
                        stringResource(R.string.mydevices_state_on)
                    } else {
                        stringResource(R.string.mydevices_state_off)
                    },
                    enabled = device.isOnline,
                )
            }

            SmartDeviceDomain.CLIMATE -> {
                SwitchPreference(
                    checked = device.isActive,
                    onCheckedChange = { checked ->
                        onDispatch(if (checked) SmartActionType.TURN_ON else SmartActionType.TURN_OFF, null, null)
                    },
                    title = device.name,
                    enabled = device.isOnline,
                )
                val target = device.targetTemp
                if (target != null) {
                    val minT = (device.minTemp ?: 16.0).toFloat()
                    val maxT = (device.maxTemp ?: 30.0).toFloat().coerceAtLeast(minT + 1f)
                    var sliderVal by remember(device.entityId) { mutableFloatStateOf(target.toFloat()) }
                    LaunchedEffect(target) { sliderVal = target.toFloat() }
                    SliderPreference(
                        value = sliderVal,
                        onValueChange = { sliderVal = it },
                        onValueChangeFinished = {
                            onDispatch(SmartActionType.SET_TEMPERATURE, sliderVal.roundToInt().toString(), null)
                        },
                        title = stringResource(R.string.mydevices_panel_target_temp),
                        valueText = "${sliderVal.roundToInt()}°C",
                        valueRange = minT..maxT,
                        enabled = device.isOnline,
                    )
                }
                if (device.hvacModes.isNotEmpty()) {
                    val selIdx = device.hvacModes.indexOfFirst { it.equals(device.state, ignoreCase = true) }
                    OverlayDropdownPreference(
                        items = device.hvacModes,
                        selectedIndex = selIdx,
                        title = stringResource(R.string.mydevices_panel_mode),
                        enabled = device.isOnline,
                        onSelectedIndexChange = { idx ->
                            val chosen = device.hvacModes.getOrNull(idx) ?: return@OverlayDropdownPreference
                            onDispatch(SmartActionType.SET_HVAC_MODE, null, chosen)
                        },
                    )
                }
            }

            SmartDeviceDomain.COVER -> {
                SwitchPreference(
                    checked = device.isActive,
                    onCheckedChange = { checked ->
                        onDispatch(if (checked) SmartActionType.OPEN_COVER else SmartActionType.CLOSE_COVER, null, null)
                    },
                    title = stringResource(R.string.mydevices_panel_cover_open),
                    enabled = device.isOnline,
                )
                val pos = device.coverPosition
                if (pos != null) {
                    var sliderVal by remember(device.entityId) { mutableFloatStateOf(pos.toFloat()) }
                    LaunchedEffect(pos) { sliderVal = pos.toFloat() }
                    SliderPreference(
                        value = sliderVal,
                        onValueChange = { sliderVal = it },
                        onValueChangeFinished = {
                            onDispatch(SmartActionType.SET_POSITION, sliderVal.roundToInt().toString(), null)
                        },
                        title = stringResource(R.string.mydevices_panel_cover_pos),
                        valueText = "${sliderVal.roundToInt()}%",
                        valueRange = 0f..100f,
                        enabled = device.isOnline,
                    )
                }
            }

            SmartDeviceDomain.LOCK -> {
                SwitchPreference(
                    checked = device.isActive,
                    onCheckedChange = { checked ->
                        onDispatch(if (checked) SmartActionType.LOCK else SmartActionType.UNLOCK, null, null)
                    },
                    title = stringResource(R.string.mydevices_panel_lock_action),
                    enabled = device.isOnline,
                )
            }

            SmartDeviceDomain.SENSOR -> Unit
        }
    }
}

@Composable
private fun RelatedNumberSliderRow(
    rel: SmartRelatedEntity,
    onCommit: (Int) -> Unit,
) {
    val minV = (rel.minValue ?: 0.0).toFloat()
    val maxV = (rel.maxValue ?: 100.0).toFloat().coerceAtLeast(minV + 1f)
    val stepV = (rel.step ?: 1.0).toFloat().coerceAtLeast(1f)
    val external = (rel.numericValue ?: minV.toDouble()).toFloat().coerceIn(minV, maxV)
    var sliderVal by remember(rel.entityId) { mutableFloatStateOf(external) }
    LaunchedEffect(external) { sliderVal = external }

    val displayInt = ((sliderVal - minV) / stepV).roundToInt() * stepV.roundToInt() + minV.roundToInt()
    val unitSuffix = if (rel.unit.isNotEmpty()) " ${rel.unit}" else ""
    SliderPreference(
        value = sliderVal,
        onValueChange = { sliderVal = it },
        onValueChangeFinished = {
            val snapped = ((((sliderVal - minV) / stepV).roundToInt() * stepV) + minV)
                .coerceIn(minV, maxV)
                .roundToInt()
            sliderVal = snapped.toFloat()
            onCommit(snapped)
        },
        title = rel.name,
        valueText = "$displayInt$unitSuffix",
        valueRange = minV..maxV,
        enabled = rel.isOnline,
    )
}

internal fun parseComposeColor(hex: String): Color {
    val cleaned = hex.trim().removePrefix("#")
    val rgb = if (cleaned.length == 6) cleaned.toIntOrNull(16) else null
    return if (rgb != null) Color(0xFF000000.toInt() or rgb) else Color.White
}

private fun formatSensorSummary(context: android.content.Context, device: SmartDevice): String {
    val allSensors = device.relatedEntities.filter { it.kind == SmartRelatedKind.SENSOR }
    if (allSensors.isEmpty()) {
        return context.getString(R.string.mydevices_panel_sensors_empty)
    }
    val primary = allSensors.filterNot {
        it.entityCategory == "diagnostic" || it.entityCategory == "config"
    }
    val pool = primary.ifEmpty { allSensors }
    val preferred = pool.sortedByDescending { rel ->
        when (rel.deviceClass.lowercase()) {
            "temperature", "humidity", "power", "energy", "battery", "voltage" -> 2
            "" -> 0
            else -> 1
        }
    }.take(2)
    val preview = preferred.joinToString(" · ") { rel ->
        val st = if (rel.unit.isNotEmpty()) "${rel.state} ${rel.unit}" else rel.state
        "${rel.name} $st"
    }
    val countText = context.getString(R.string.mydevices_panel_sensors_count, allSensors.size)
    return if (preview.isNotBlank()) "$preview · $countText" else countText
}

private fun resolveSourceLabel(context: android.content.Context, entityId: String): String {
    val comp = ControlsProviderClient.parseControlId(entityId)?.first ?: return MyDevicesContract.VIRTUAL_APP_LABEL
    return runCatching {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(comp.packageName, 0)
        pm.getApplicationLabel(info).toString().ifBlank { comp.packageName }
    }.getOrDefault(MyDevicesContract.VIRTUAL_APP_LABEL)
}
