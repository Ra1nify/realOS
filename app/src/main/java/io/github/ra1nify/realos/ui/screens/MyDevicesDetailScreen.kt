package io.github.ra1nify.realos.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.mydevices.MyDevicesConfig
import io.github.ra1nify.realos.mydevices.MyDevicesSyncManager
import io.github.ra1nify.realos.restart.RestartPolicies
import io.github.ra1nify.realos.ui.components.BasicComponentGroup
import io.github.ra1nify.realos.ui.components.HorizontalDivider
import io.github.ra1nify.realos.ui.components.Icon
import io.github.ra1nify.realos.ui.components.SpecPageScaffold
import io.github.ra1nify.realos.ui.components.preference.SwitchPreference

@Composable
fun MyDevicesDetailScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var systemControlsEnabled by remember {
        mutableStateOf(MyDevicesConfig.isSystemControlsEnabled(context))
    }
    var deviceSpaceEnabled by remember { mutableStateOf(MyDevicesConfig.isEnabled(context)) }
    var haSensorSyncEnabled by remember {
        mutableStateOf(MyDevicesConfig.isHaSensorSyncEnabled(context))
    }
    var systemHansBypassEnabled by remember {
        mutableStateOf(MyDevicesConfig.isSystemHansBypassEnabled(context))
    }

    LaunchedEffect(Unit) {
        MyDevicesConfig.syncSystemControlsToRemote(context)
        MyDevicesConfig.syncEnabledToRemote(context)
        MyDevicesConfig.syncHaSensorSyncToRemote(context)
        MyDevicesConfig.syncSystemHansBypassToRemote(context)
        MyDevicesSyncManager.startIfEnabled(context)
    }

    SpecPageScaffold(
        title = stringResource(R.string.unity_mydevices_name),
        onNavigateBack = onNavigateBack,
        restartPolicy = RestartPolicies.myDevices,
        modifier = modifier,
        restartContentDescription = stringResource(R.string.mydevices_restart_action),
    ) {
        BasicComponentGroup(
            title = stringResource(R.string.mydevices_section_master),
            footer = stringResource(R.string.mydevices_master_footer),
        ) {
            SwitchPreference(
                title = stringResource(R.string.mydevices_system_controls_title),
                startAction = { Icon(Icons.Outlined.AdminPanelSettings, null) },
                checked = systemControlsEnabled,
                onCheckedChange = { checked ->
                    systemControlsEnabled = checked
                    MyDevicesConfig.setSystemControlsEnabled(context, checked)
                },
            )
            HorizontalDivider()
            SwitchPreference(
                title = stringResource(R.string.mydevices_device_space_controls_title),
                summary = stringResource(R.string.mydevices_device_space_controls_summary),
                startAction = { Icon(Icons.Outlined.Devices, null) },
                checked = deviceSpaceEnabled,
                onCheckedChange = { checked ->
                    deviceSpaceEnabled = checked
                    MyDevicesConfig.setEnabled(context, checked)
                    if (checked) {
                        MyDevicesSyncManager.startIfEnabled(context)
                    } else {
                        MyDevicesSyncManager.stop(context)
                    }
                },
            )
            HorizontalDivider()
            SwitchPreference(
                title = stringResource(R.string.mydevices_ha_sensor_sync_title),
                summary = stringResource(R.string.mydevices_ha_sensor_sync_summary),
                startAction = { Icon(Icons.Outlined.Sensors, null) },
                checked = haSensorSyncEnabled,
                onCheckedChange = { checked ->
                    haSensorSyncEnabled = checked
                    MyDevicesConfig.setHaSensorSyncEnabled(context, checked)
                },
            )
        }

        BasicComponentGroup(
            title = stringResource(R.string.system_framework_app_name),
        ) {
            SwitchPreference(
                title = stringResource(R.string.system_framework_mydevices_hans_bypass_title),
                summary = stringResource(R.string.system_framework_mydevices_hans_bypass_summary),
                checked = systemHansBypassEnabled,
                onCheckedChange = { checked ->
                    systemHansBypassEnabled = checked
                    MyDevicesConfig.setSystemHansBypassEnabled(context, checked)
                },
            )
        }
    }
}
