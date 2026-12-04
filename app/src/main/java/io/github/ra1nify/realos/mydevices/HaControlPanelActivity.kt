package io.github.ra1nify.realos.mydevices

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.itos.coui.text.CouiTextKind
import io.github.ra1nify.realos.BuildConfig
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.ui.components.BasicComponentGroup
import io.github.ra1nify.realos.ui.components.Button
import io.github.ra1nify.realos.ui.components.Card
import io.github.ra1nify.realos.ui.components.Chip
import io.github.ra1nify.realos.ui.components.ChipDefaults
import io.github.ra1nify.realos.ui.components.HorizontalDivider
import io.github.ra1nify.realos.ui.components.Icon
import io.github.ra1nify.realos.ui.components.OverlayDialog
import io.github.ra1nify.realos.ui.components.Text
import io.github.ra1nify.realos.ui.components.TextButton
import io.github.ra1nify.realos.ui.components.preference.SliderPreference
import io.github.ra1nify.realos.ui.components.preference.SwitchPreference
import io.github.ra1nify.realos.ui.theme.AppTheme
import io.github.ra1nify.realos.ui.theme.RealOSTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Floating control panel launched when tapping a projected Home Assistant device card in Device Space.
 */
class HaControlPanelActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.SCOPE_MY_DEVICES || !MyDevicesConfig.isEnabled(this)) {
            finish()
            return
        }

        val rawEntityId = intent?.getStringExtra(MyDevicesContract.EXTRA_ENTITY_ID)?.trim().orEmpty()
        val rawHostDeviceId = intent?.getStringExtra(MyDevicesContract.EXTRA_HOST_DEVICE_ID)?.trim().orEmpty()
        val entityId = when {
            rawEntityId.isNotEmpty() -> rawEntityId
            rawHostDeviceId.startsWith(MyDevicesContract.VIRTUAL_ID_PREFIX) ->
                rawHostDeviceId.removePrefix(MyDevicesContract.VIRTUAL_ID_PREFIX).trim()
            else -> ""
        }
        if (entityId.isEmpty() || entityId !in MyDevicesConfig.getSelectedEntityIds(this)) {
            finish()
            return
        }

        val initialFallback = intent?.getStringExtra(MyDevicesContract.EXTRA_DEVICE_JSON)?.let { raw ->
            runCatching { SmartDevice.fromJson(JSONObject(raw)) }.getOrNull()
        }

        enableEdgeToEdge()
        MyDevicesSyncManager.ensureRunning(this)

        setContent {
            RealOSTheme {
                HaControlPanelContent(
                    entityId = entityId,
                    initialFallback = initialFallback,
                    onClose = { finish() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }
}

@Composable
private fun HaControlPanelContent(
    entityId: String,
    initialFallback: SmartDevice?,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by MyDevicesSyncManager.projectedSnapshot.collectAsState()
    val device = snapshot.firstOrNull { it.entityId == entityId } ?: initialFallback

    var showUnlockConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(device?.entityId) {
        MyDevicesSyncManager.ensureRunning(context)
    }

    fun dispatch(action: SmartActionType, value: String? = null, mode: String? = null) {
        scope.launch(Dispatchers.IO) {
            MyDevicesSyncManager.executeActionBlocking(context, entityId, action, value, mode)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClose,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .navigationBarsPadding()
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {},
                ),
        ) {
            if (device == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(text = entityId, kind = CouiTextKind.TopBar)
                    Text(
                        text = stringResource(R.string.mydevices_panel_device_unavailable),
                        kind = CouiTextKind.ItemSummary,
                        color = AppTheme.colorScheme.onSurfaceSecondary,
                    )
                    TextButton(
                        text = stringResource(R.string.mydevices_panel_close),
                        onClick = onClose,
                        modifier = Modifier.align(Alignment.End),
                    )
                }
                return@Card
            }

            val domainLabel = MyDevicesStatusFormatter.formatDomainLabel(context.resources, device.domain)
            val statusText = MyDevicesStatusFormatter.formatStatus(context.resources, device)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = device.name, kind = CouiTextKind.TopBar)
                        Text(
                            text = "$domainLabel · $statusText",
                            kind = CouiTextKind.ItemSummary,
                            color = AppTheme.colorScheme.onSurfaceSecondary,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    TextButton(
                        text = stringResource(R.string.mydevices_panel_close),
                        onClick = onClose,
                    )
                }

                if (!device.isOnline) {
                    Text(
                        text = stringResource(R.string.mydevices_panel_device_unavailable),
                        kind = CouiTextKind.ItemSummary,
                        color = AppTheme.colorScheme.onSurfaceSecondary,
                    )
                }

                when (device.domain) {
                    SmartDeviceDomain.LIGHT -> LightControls(device = device, onDispatch = ::dispatch)
                    SmartDeviceDomain.SWITCH -> SwitchControls(device = device, onDispatch = ::dispatch)
                    SmartDeviceDomain.CLIMATE -> ClimateControls(device = device, onDispatch = ::dispatch)
                    SmartDeviceDomain.COVER -> CoverControls(device = device, onDispatch = ::dispatch)
                    SmartDeviceDomain.LOCK -> LockControls(
                        device = device,
                        onLock = { dispatch(SmartActionType.LOCK) },
                        onRequestUnlock = { showUnlockConfirm = true },
                    )
                    SmartDeviceDomain.SENSOR -> SensorReadOnlyDetails(device = device)
                }
            }
        }
    }

    if (device != null && showUnlockConfirm) {
        OverlayDialog(
            show = true,
            title = stringResource(R.string.mydevices_panel_unlock_confirm_title, device.name),
            summary = stringResource(R.string.mydevices_panel_unlock_confirm_msg),
            confirmButtonText = stringResource(R.string.mydevices_panel_unlock_action),
            confirmButtonDestructive = true,
            dismissButtonText = stringResource(android.R.string.cancel),
            onConfirm = {
                showUnlockConfirm = false
                dispatch(SmartActionType.UNLOCK)
            },
            onDismiss = { showUnlockConfirm = false },
            onDismissRequest = { showUnlockConfirm = false },
        )
    }
}

@Composable
private fun LightControls(
    device: SmartDevice,
    onDispatch: (SmartActionType, String?, String?) -> Unit,
) {
    val initialPct = (device.brightnessPct ?: if (device.isActive) 100 else 0).toFloat()
    var sliderPct by remember(device.brightnessPct, device.isActive) { mutableFloatStateOf(initialPct) }

    BasicComponentGroup {
        SwitchPreference(
            title = stringResource(R.string.mydevices_domain_light),
            summary = device.entityId,
            startAction = { Icon(Icons.Outlined.PowerSettingsNew, null) },
            checked = device.isActive,
            enabled = device.isOnline,
            onCheckedChange = { on ->
                onDispatch(if (on) SmartActionType.TURN_ON else SmartActionType.TURN_OFF, null, null)
            },
        )
        HorizontalDivider()
        SliderPreference(
            title = stringResource(R.string.mydevices_panel_brightness),
            value = sliderPct,
            valueRange = 0f..100f,
            valueText = "${sliderPct.roundToInt()}%",
            enabled = device.isOnline,
            onValueChange = { sliderPct = it },
            onValueChangeFinished = {
                onDispatch(SmartActionType.SET_BRIGHTNESS, sliderPct.roundToInt().toString(), null)
            },
        )
    }
}

@Composable
private fun SwitchControls(
    device: SmartDevice,
    onDispatch: (SmartActionType, String?, String?) -> Unit,
) {
    BasicComponentGroup {
        SwitchPreference(
            title = stringResource(R.string.mydevices_domain_switch),
            summary = device.entityId,
            startAction = { Icon(Icons.Outlined.PowerSettingsNew, null) },
            checked = device.isActive,
            enabled = device.isOnline,
            onCheckedChange = { on ->
                onDispatch(if (on) SmartActionType.TURN_ON else SmartActionType.TURN_OFF, null, null)
            },
        )
    }
}

@Composable
private fun ClimateControls(
    device: SmartDevice,
    onDispatch: (SmartActionType, String?, String?) -> Unit,
) {
    val context = LocalContext.current
    val minTemp = (device.minTemp ?: 16.0).toFloat()
    val maxTemp = (device.maxTemp ?: 30.0).toFloat().coerceAtLeast(minTemp + 1f)
    val initialTemp = (device.targetTemp ?: 24.0).toFloat().coerceIn(minTemp, maxTemp)
    var tempSlider by remember(device.targetTemp, minTemp, maxTemp) { mutableFloatStateOf(initialTemp) }

    BasicComponentGroup {
        SwitchPreference(
            title = stringResource(R.string.mydevices_domain_climate),
            summary = device.currentTemp?.let {
                stringResource(R.string.mydevices_panel_current_temp, MyDevicesStatusFormatter.formatDecimal(it))
            } ?: device.entityId,
            checked = device.isActive,
            enabled = device.isOnline,
            onCheckedChange = { on ->
                onDispatch(if (on) SmartActionType.TURN_ON else SmartActionType.TURN_OFF, null, null)
            },
        )
        HorizontalDivider()
        val displayHalfTemp = (tempSlider * 2f).roundToInt() / 2.0
        SliderPreference(
            title = stringResource(R.string.mydevices_panel_target_temp),
            value = tempSlider,
            valueRange = minTemp..maxTemp,
            valueText = "${MyDevicesStatusFormatter.formatDecimal(displayHalfTemp)}°C",
            enabled = device.isOnline,
            onValueChange = { tempSlider = it },
            onValueChangeFinished = {
                val snapped = (tempSlider * 2f).roundToInt() / 2.0
                onDispatch(SmartActionType.SET_TEMPERATURE, MyDevicesStatusFormatter.formatDecimal(snapped), null)
            },
        )
        if (device.hvacModes.isNotEmpty()) {
            HorizontalDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.mydevices_panel_mode),
                    kind = CouiTextKind.ItemSummary,
                    color = AppTheme.colorScheme.onSurfaceSecondary,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    device.hvacModes.forEach { mode ->
                        val selected = mode.equals(device.state, ignoreCase = true)
                        val colors = if (selected) {
                            ChipDefaults.chipColors(
                                containerColor = AppTheme.colorScheme.primary.copy(alpha = 0.14f),
                                contentColor = AppTheme.colorScheme.primary,
                                borderColor = AppTheme.colorScheme.primary.copy(alpha = 0.4f),
                            )
                        } else {
                            ChipDefaults.chipColors(
                                containerColor = AppTheme.colorScheme.surface,
                                contentColor = AppTheme.colorScheme.onSurfaceSecondary,
                                borderColor = AppTheme.colorScheme.dividerLine.copy(alpha = 0.35f),
                            )
                        }
                        Chip(
                            onClick = { onDispatch(SmartActionType.SET_HVAC_MODE, null, mode) },
                            label = MyDevicesStatusFormatter.formatHvacMode(context.resources, mode),
                            colors = colors,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverControls(
    device: SmartDevice,
    onDispatch: (SmartActionType, String?, String?) -> Unit,
) {
    val initialPos = (device.coverPosition ?: if (device.isActive) 100 else 0).toFloat()
    var posSlider by remember(device.coverPosition, device.isActive) { mutableFloatStateOf(initialPos) }

    BasicComponentGroup {
        SliderPreference(
            title = stringResource(R.string.mydevices_panel_cover_pos),
            summary = device.entityId,
            value = posSlider,
            valueRange = 0f..100f,
            valueText = "${posSlider.roundToInt()}%",
            enabled = device.isOnline,
            onValueChange = { posSlider = it },
            onValueChangeFinished = {
                onDispatch(SmartActionType.SET_POSITION, posSlider.roundToInt().toString(), null)
            },
        )
        HorizontalDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { onDispatch(SmartActionType.OPEN_COVER, null, null) },
                enabled = device.isOnline,
                modifier = Modifier.weight(1f),
            ) {
                Text(text = stringResource(R.string.mydevices_panel_cover_open), color = AppTheme.colorScheme.onPrimary)
            }
            Button(
                onClick = { onDispatch(SmartActionType.STOP_COVER, null, null) },
                enabled = device.isOnline,
                modifier = Modifier.weight(1f),
            ) {
                Text(text = stringResource(R.string.mydevices_panel_cover_stop), color = AppTheme.colorScheme.onPrimary)
            }
            Button(
                onClick = { onDispatch(SmartActionType.CLOSE_COVER, null, null) },
                enabled = device.isOnline,
                modifier = Modifier.weight(1f),
            ) {
                Text(text = stringResource(R.string.mydevices_panel_cover_close), color = AppTheme.colorScheme.onPrimary)
            }
        }
    }
}

@Composable
private fun LockControls(
    device: SmartDevice,
    onLock: () -> Unit,
    onRequestUnlock: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Button(
            onClick = onLock,
            enabled = device.isOnline,
            modifier = Modifier.weight(1f),
        ) {
            Text(text = stringResource(R.string.mydevices_panel_lock_action), color = AppTheme.colorScheme.onPrimary)
        }
        Button(
            onClick = onRequestUnlock,
            enabled = device.isOnline,
            modifier = Modifier.weight(1f),
        ) {
            Text(text = stringResource(R.string.mydevices_panel_unlock_action), color = AppTheme.colorScheme.onPrimary)
        }
    }
}

@Composable
private fun SensorReadOnlyDetails(device: SmartDevice) {
    val context = LocalContext.current
    val statusText = MyDevicesStatusFormatter.formatStatus(context.resources, device)
    BasicComponentGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = statusText,
                kind = CouiTextKind.TopBar,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${device.entityId} · ${stringResource(R.string.mydevices_panel_readonly)}",
                kind = CouiTextKind.ItemSummary,
                color = AppTheme.colorScheme.onSurfaceSecondary,
            )
        }
    }
}
