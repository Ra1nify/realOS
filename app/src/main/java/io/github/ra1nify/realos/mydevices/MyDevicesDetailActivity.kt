package io.github.ra1nify.realos.mydevices

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.itos.coui.layout.Item
import com.itos.coui.radiobutton.RadioButton
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.topappbar.TopAppBarButton
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.ui.components.BasicComponentGroup
import io.github.ra1nify.realos.ui.components.Icon
import io.github.ra1nify.realos.ui.components.ModuleDetailScaffold
import io.github.ra1nify.realos.ui.extend.colorpicker.ColorPicker
import io.github.ra1nify.realos.ui.theme.AppTheme
import io.github.ra1nify.realos.ui.theme.RealOSTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Level-2 full-screen detail Activity owned by realOS (mirrors ColorOS DetailMainActivity).
 * Pressing Back or the top-bar back button finishes only this Activity and returns to
 * [MyDevicesPanelActivity].
 */
class MyDevicesDetailActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val entityId = intent.getStringExtra(MyDevicesContract.EXTRA_ENTITY_ID)?.trim().orEmpty()
        val subPageType = intent.getStringExtra(MyDevicesContract.EXTRA_SUBPAGE_TYPE)?.trim().orEmpty()
        val subEntityId = intent.getStringExtra(MyDevicesContract.EXTRA_SUB_ENTITY_ID)?.trim().orEmpty()
        if (entityId.isEmpty() || subPageType.isEmpty()) {
            finish()
            return
        }

        MyDevicesSyncManager.refreshLocalProjection(this)

        setContent {
            RealOSTheme {
                when (subPageType) {
                    MyDevicesContract.SUBPAGE_COLOR -> ColorPickerDetailScreen(
                        entityId = entityId,
                        colorEntityId = subEntityId,
                        onBack = { finish() },
                    )

                    else -> SensorsDetailScreen(
                        entityId = entityId,
                        onBack = { finish() },
                    )
                }
            }
        }
    }
}

@Composable
private fun SensorsDetailScreen(
    entityId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val snapshot by MyDevicesSyncManager.projectedSnapshot.collectAsState()
    val device = remember(snapshot, entityId) { snapshot.firstOrNull { it.entityId == entityId } }

    fun triggerHaRefresh() {
        val intent = Intent(MyDevicesContract.ACTION_REFRESH_HA_SENSORS).apply {
            setPackage(MyDevicesContract.HOME_ASSISTANT_PACKAGE)
            val did = device?.haDeviceId.orEmpty()
            if (did.isNotEmpty()) {
                putExtra(MyDevicesContract.EXTRA_HA_DEVICE_ID, did)
            }
        }
        val _ = runCatching { context.sendBroadcast(intent) }
    }

    LaunchedEffect(Unit) {
        triggerHaRefresh()
    }

    val allSensors = remember(device) {
        device?.relatedEntities?.filter { it.kind == SmartRelatedKind.SENSOR }.orEmpty()
    }
    val primarySensors = remember(allSensors) {
        allSensors.filterNot { it.entityCategory == "diagnostic" || it.entityCategory == "config" }
    }
    val diagSensors = remember(allSensors) {
        allSensors.filter { it.entityCategory == "diagnostic" || it.entityCategory == "config" }
    }

    ModuleDetailScaffold(
        title = stringResource(R.string.mydevices_panel_sensors_entry),
        onNavigateBack = onBack,
        actions = {
            TopAppBarButton(onClick = { triggerHaRefresh() }) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = stringResource(R.string.mydevices_panel_sensors_refresh),
                )
            }
        },
    ) {
        if (allSensors.isEmpty()) {
            BasicComponentGroup {
                Item(
                    title = {
                        CouiText(
                            text = stringResource(R.string.mydevices_panel_sensors_empty),
                            kind = CouiTextKind.ItemSummary,
                        )
                    },
                )
            }
        } else {
            if (primarySensors.isNotEmpty()) {
                BasicComponentGroup(title = stringResource(R.string.mydevices_panel_sensors_group)) {
                    primarySensors.forEach { rel ->
                        SensorValueRow(rel)
                    }
                }
            }
            if (diagSensors.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                BasicComponentGroup(title = stringResource(R.string.mydevices_panel_diagnostics_group)) {
                    diagSensors.forEach { rel ->
                        SensorValueRow(rel)
                    }
                }
            }
        }
    }
}

@Composable
private fun SensorValueRow(rel: SmartRelatedEntity) {
    val valueText = if (!rel.isOnline) {
        stringResource(R.string.mydevices_state_offline)
    } else if (rel.haDomain == "binary_sensor") {
        if (rel.isActive) stringResource(R.string.mydevices_state_on)
        else stringResource(R.string.mydevices_state_off)
    } else if (rel.unit.isNotEmpty()) {
        "${rel.state} ${rel.unit}"
    } else {
        rel.state
    }
    Item(
        title = { CouiText(text = rel.name, kind = CouiTextKind.ItemTitle) },
        trailing = {
            CouiText(
                text = valueText,
                kind = CouiTextKind.ItemSummary,
                color = AppTheme.colorScheme.onSurfaceSecondary,
            )
        },
    )
}

@Composable
private fun ColorPickerDetailScreen(
    entityId: String,
    colorEntityId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by MyDevicesSyncManager.projectedSnapshot.collectAsState()
    val device = remember(snapshot, entityId) { snapshot.firstOrNull { it.entityId == entityId } }
    val rel = remember(device, colorEntityId) {
        device?.relatedEntities?.firstOrNull { it.entityId == colorEntityId }
            ?: device?.relatedEntities?.firstOrNull { it.kind == SmartRelatedKind.COLOR }
    }

    val initialHex = rel?.state?.ifBlank { "#FFFFFF" } ?: "#FFFFFF"
    var currentColor by remember(colorEntityId) { mutableStateOf(parseComposeColor(initialHex)) }
    var pendingSendJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(initialHex) {
        currentColor = parseComposeColor(initialHex)
    }

    fun sendColor(hex: String, immediate: Boolean) {
        val targetId = rel?.entityId ?: return
        pendingSendJob?.cancel()
        pendingSendJob = scope.launch(Dispatchers.IO) {
            if (!immediate) delay(120L)
            MyDevicesSyncManager.executeActionBlocking(
                context = context,
                entityId = targetId,
                action = SmartActionType.SET_COLOR,
                value = hex,
            )
        }
    }

    val currentHex = String.format("#%06X", currentColor.toArgb() and 0xFFFFFF)
    val presets = listOf(
        "#FFD4A3" to stringResource(R.string.mydevices_color_preset_warm),
        "#FFF4E6" to stringResource(R.string.mydevices_color_preset_daylight),
        "#DCEEFF" to stringResource(R.string.mydevices_color_preset_cool),
        "#FF9800" to stringResource(R.string.mydevices_color_preset_amber),
        "#FF5252" to stringResource(R.string.mydevices_color_preset_coral),
        "#448AFF" to stringResource(R.string.mydevices_color_preset_sky),
        "#00E676" to stringResource(R.string.mydevices_color_preset_mint),
        "#B388FF" to stringResource(R.string.mydevices_color_preset_lavender),
    )

    ModuleDetailScaffold(
        title = rel?.name ?: stringResource(R.string.mydevices_cap_color),
        onNavigateBack = onBack,
    ) {
        BasicComponentGroup(title = stringResource(R.string.mydevices_color_custom)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ColorPicker(
                    color = currentColor,
                    onColorChange = { next ->
                        currentColor = next
                        val hex = String.format("#%06X", next.toArgb() and 0xFFFFFF)
                        sendColor(hex, immediate = false)
                    },
                    showAlphaSlider = false,
                    showHexText = true,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        BasicComponentGroup(title = stringResource(R.string.mydevices_color_presets)) {
            presets.forEach { (hex, label) ->
                val swatchColor = remember(hex) { parseComposeColor(hex) }
                val selected = hex.equals(currentHex, ignoreCase = true)
                Item(
                    onClick = {
                        currentColor = swatchColor
                        sendColor(hex, immediate = true)
                    },
                    icon = {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(
                                    width = 1.dp,
                                    color = AppTheme.colorScheme.dividerLine,
                                    shape = CircleShape,
                                ),
                        )
                    },
                    title = { CouiText(text = label, kind = CouiTextKind.ItemTitle) },
                    summary = { CouiText(text = hex, kind = CouiTextKind.ItemSummary) },
                    trailing = {
                        RadioButton(selected = selected)
                    },
                )
            }
        }
    }
}
