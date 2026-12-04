package io.github.ra1nify.realos.mydevices

import android.content.Context
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WifiFind
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.dialog.CouiDialogPlacement
import com.itos.coui.dialog.InputDialog
import com.itos.coui.text.CouiTextKind
import io.github.ra1nify.realos.BuildConfig
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.restart.RestartPolicies
import io.github.ra1nify.realos.ui.components.BasicComponentGroup
import io.github.ra1nify.realos.ui.components.Chip
import io.github.ra1nify.realos.ui.components.ChipDefaults
import io.github.ra1nify.realos.ui.components.CircularProgressIndicator
import io.github.ra1nify.realos.ui.components.HorizontalDivider
import io.github.ra1nify.realos.ui.components.Icon
import io.github.ra1nify.realos.ui.components.SpecPageScaffold
import io.github.ra1nify.realos.ui.components.Text
import io.github.ra1nify.realos.ui.components.preference.JumpPreference
import io.github.ra1nify.realos.ui.components.preference.SwitchPreference
import io.github.ra1nify.realos.ui.theme.AppTheme
import io.github.ra1nify.realos.ui.theme.RealOSTheme
import kotlinx.coroutines.launch

/**
 * Standalone Home Assistant server configuration and entity projection screen,
 * launched from Device Space SelectDeviceTypeActivity.
 */
class HaConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.SCOPE_MY_DEVICES) {
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            RealOSTheme {
                HaConfigScreen(onNavigateBack = { finish() })
            }
        }
    }
}

private data class DiscoveredHaEndpoint(
    val name: String,
    val url: String,
)

@Composable
private fun HaConfigScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var allowLanCleartext by remember { mutableStateOf(MyDevicesConfig.isAllowLanCleartext(context)) }
    var serverUrl by remember { mutableStateOf(MyDevicesConfig.getBaseUrl(context)) }
    var token by remember { mutableStateOf(MyDevicesConfig.getToken(context)) }
    var selectionVersion by remember { mutableIntStateOf(0) }
    val selectedIds = remember(selectionVersion) {
        MyDevicesConfig.getSelectedEntityIds(context).toSet()
    }
    var selectedFilter by remember { mutableStateOf<SmartDeviceDomain?>(null) }
    var isTesting by remember { mutableStateOf(false) }

    var showUrlDialog by remember { mutableStateOf(false) }
    var urlInput by remember { mutableStateOf(TextFieldValue()) }
    var showTokenDialog by remember { mutableStateOf(false) }
    var tokenInput by remember { mutableStateOf(TextFieldValue()) }

    var isScanningLan by remember { mutableStateOf(false) }
    var discoveredHosts by remember { mutableStateOf<List<DiscoveredHaEndpoint>>(emptyList()) }

    val connectionStatus by MyDevicesSyncManager.connectionStatus.collectAsState()
    val availableEntities by MyDevicesSyncManager.availableEntities.collectAsState()

    val localNetPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted && !isTesting) {
            isTesting = true
            scope.launch {
                try {
                    MyDevicesSyncManager.testAndRefresh(context)
                } finally {
                    isTesting = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        MyDevicesSyncManager.startIfEnabled(context)
    }

    DisposableEffect(isScanningLan) {
        if (!isScanningLan) return@DisposableEffect onDispose {}
        val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        if (nsd == null) {
            isScanningLan = false
            return@DisposableEffect onDispose {}
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                isScanningLan = false
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit

            @Suppress("DEPRECATION")
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                runCatching {
                    nsd.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress ?: return
                            val port = info.port.takeIf { it > 0 } ?: 8123
                            val scheme = if (port == 443) "https" else "http"
                            val url = "$scheme://$host:$port"
                            val entry = DiscoveredHaEndpoint(
                                name = info.serviceName.ifBlank { host },
                                url = url,
                            )
                            if (discoveredHosts.none { it.url == url }) {
                                discoveredHosts = discoveredHosts + entry
                            }
                        }
                    })
                }
            }
        }
        runCatching {
            nsd.discoverServices("_home-assistant._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            isScanningLan = false
        }
        onDispose {
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
    }

    val statusText = when (connectionStatus.stage) {
        HaConnectionStage.IDLE -> stringResource(R.string.mydevices_status_idle)
        HaConnectionStage.CONNECTING -> stringResource(R.string.mydevices_status_connecting)
        HaConnectionStage.CONNECTED -> {
            if (connectionStatus.haVersion.isNotEmpty()) {
                stringResource(R.string.mydevices_status_connected_ver, connectionStatus.haVersion)
            } else {
                stringResource(R.string.mydevices_status_connected)
            }
        }
        HaConnectionStage.AUTH_ERROR -> stringResource(R.string.mydevices_status_auth_error)
        HaConnectionStage.CLEARTEXT_BLOCKED -> stringResource(R.string.mydevices_status_cleartext_blocked)
        HaConnectionStage.NETWORK_ERROR -> stringResource(R.string.mydevices_status_network_error)
    }

    val notConfiguredText = stringResource(R.string.mydevices_not_configured)
    val redactedToken = remember(token, notConfiguredText) {
        MyDevicesConfig.redactToken(token).ifEmpty { notConfiguredText }
    }

    val filteredEntities = remember(availableEntities, selectedFilter) {
        val domain = selectedFilter
        if (domain == null) availableEntities else availableEntities.filter { it.domain == domain }
    }

    SpecPageScaffold(
        title = stringResource(R.string.mydevices_ha_config_title),
        onNavigateBack = onNavigateBack,
        restartPolicy = RestartPolicies.myDevices,
        restartContentDescription = stringResource(R.string.mydevices_restart_action),
    ) {
        BasicComponentGroup(title = stringResource(R.string.mydevices_section_server)) {
            SwitchPreference(
                title = stringResource(R.string.mydevices_lan_cleartext_title),
                summary = stringResource(R.string.mydevices_lan_cleartext_summary),
                startAction = { Icon(Icons.Outlined.LockOpen, null) },
                checked = allowLanCleartext,
                onCheckedChange = { checked ->
                    allowLanCleartext = checked
                    MyDevicesConfig.setAllowLanCleartext(context, checked)
                    if (MyDevicesConfig.isEnabled(context)) {
                        MyDevicesSyncManager.restart(context)
                    }
                },
            )
            HorizontalDivider()
            JumpPreference(
                title = stringResource(R.string.mydevices_lan_scan_title),
                summary = if (isScanningLan) {
                    stringResource(R.string.mydevices_lan_scan_scanning)
                } else {
                    stringResource(R.string.mydevices_lan_scan_empty)
                },
                startAction = {
                    if (isScanningLan) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    } else {
                        Icon(Icons.Outlined.WifiFind, null)
                    }
                },
                onClick = {
                    if (Build.VERSION.SDK_INT >= 36 &&
                        ContextCompat.checkSelfPermission(context, "android.permission.ACCESS_LOCAL_NETWORK") !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        localNetPermissionLauncher.launch("android.permission.ACCESS_LOCAL_NETWORK")
                    }
                    isScanningLan = !isScanningLan
                },
            )
            if (discoveredHosts.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    discoveredHosts.forEach { item ->
                        HaFilterChip(
                            label = "${item.name} (${item.url})",
                            selected = serverUrl == item.url,
                            onClick = {
                                serverUrl = item.url
                                MyDevicesConfig.setBaseUrl(context, item.url)
                                isScanningLan = false
                                if (MyDevicesConfig.isEnabled(context)) {
                                    MyDevicesSyncManager.restart(context)
                                }
                            },
                        )
                    }
                }
            }
            HorizontalDivider()
            JumpPreference(
                title = stringResource(R.string.mydevices_server_url_title),
                summary = serverUrl.ifEmpty { notConfiguredText },
                startAction = { Icon(Icons.Outlined.Dns, null) },
                onClick = {
                    val value = serverUrl
                    urlInput = TextFieldValue(value, TextRange(value.length))
                    showUrlDialog = true
                },
            )
            HorizontalDivider()
            JumpPreference(
                title = stringResource(R.string.mydevices_token_title),
                summary = redactedToken,
                startAction = { Icon(Icons.Outlined.Key, null) },
                onClick = {
                    val value = token
                    tokenInput = TextFieldValue(value, TextRange(value.length))
                    showTokenDialog = true
                },
            )
            HorizontalDivider()
            JumpPreference(
                title = stringResource(R.string.mydevices_test_connect_title),
                summary = connectionStatus.message.takeIf {
                    it.isNotEmpty() && connectionStatus.stage != HaConnectionStage.CONNECTED
                },
                statusText = statusText,
                startAction = {
                    if (isTesting || connectionStatus.stage == HaConnectionStage.CONNECTING) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    } else {
                        Icon(Icons.Outlined.Refresh, null)
                    }
                },
                onClick = {
                    if (Build.VERSION.SDK_INT >= 36 &&
                        ContextCompat.checkSelfPermission(context, "android.permission.ACCESS_LOCAL_NETWORK") !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        localNetPermissionLauncher.launch("android.permission.ACCESS_LOCAL_NETWORK")
                        return@JumpPreference
                    }
                    if (!isTesting) {
                        isTesting = true
                        scope.launch {
                            try {
                                MyDevicesSyncManager.testAndRefresh(context)
                            } finally {
                                isTesting = false
                            }
                        }
                    }
                },
            )
        }

        BasicComponentGroup(
            title = stringResource(R.string.mydevices_section_entities),
            headerContent = {
                Text(
                    text = stringResource(
                        R.string.mydevices_entities_count,
                        selectedIds.size,
                        MyDevicesContract.MAX_SELECTED_ENTITIES,
                    ),
                    kind = CouiTextKind.ItemSummary,
                    color = AppTheme.colorScheme.onSurfaceSecondary,
                )
            },
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HaFilterChip(
                        label = stringResource(R.string.mydevices_filter_all),
                        selected = selectedFilter == null,
                        onClick = { selectedFilter = null },
                    )
                    SmartDeviceDomain.entries.forEach { domain ->
                        HaFilterChip(
                            label = MyDevicesStatusFormatter.formatDomainLabel(context.resources, domain),
                            selected = selectedFilter == domain,
                            onClick = { selectedFilter = domain },
                        )
                    }
                }
                HorizontalDivider()
                if (filteredEntities.isEmpty()) {
                    Text(
                        text = stringResource(R.string.mydevices_entities_empty),
                        kind = CouiTextKind.GroupFooter,
                        color = AppTheme.colorScheme.onSurfaceSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    )
                } else {
                    filteredEntities.forEachIndexed { index, device ->
                        if (index > 0) HorizontalDivider()
                        val isChecked = device.entityId in selectedIds
                        val canEnableMore = isChecked || selectedIds.size < MyDevicesContract.MAX_SELECTED_ENTITIES
                        val statusLabel = MyDevicesStatusFormatter.formatStatus(context.resources, device)
                        SwitchPreference(
                            title = device.name,
                            summary = "${device.entityId} · $statusLabel",
                            checked = isChecked,
                            enabled = canEnableMore,
                            onCheckedChange = { next ->
                                if (MyDevicesConfig.toggleEntitySelected(context, device.entityId, next)) {
                                    selectionVersion++
                                    MyDevicesSyncManager.refreshLocalProjection(context)
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (showUrlDialog) {
        InputDialog(
            value = urlInput,
            onValueChange = { urlInput = it },
            onDismissRequest = { showUrlDialog = false },
            title = stringResource(R.string.mydevices_server_url_title),
            placeholder = stringResource(R.string.mydevices_server_url_placeholder),
            clearContentDescription = stringResource(R.string.mydevices_panel_close),
            placement = CouiDialogPlacement.Center,
            confirmAction = CouiDialogAction(
                text = stringResource(android.R.string.ok),
                onClick = {
                    val normalized = MyDevicesConfig.normalizeInputUrl(urlInput.text)
                    serverUrl = normalized
                    MyDevicesConfig.setBaseUrl(context, normalized)
                    showUrlDialog = false
                    if (MyDevicesConfig.isEnabled(context)) {
                        MyDevicesSyncManager.restart(context)
                    }
                },
                style = CouiDialogActionStyle.Primary,
            ),
            dismissAction = CouiDialogAction(
                text = stringResource(android.R.string.cancel),
                onClick = { showUrlDialog = false },
                style = CouiDialogActionStyle.Secondary,
            ),
        )
    }

    if (showTokenDialog) {
        InputDialog(
            value = tokenInput,
            onValueChange = { tokenInput = it },
            onDismissRequest = { showTokenDialog = false },
            title = stringResource(R.string.mydevices_token_title),
            placeholder = stringResource(R.string.mydevices_token_placeholder),
            clearContentDescription = stringResource(R.string.mydevices_panel_close),
            placement = CouiDialogPlacement.Center,
            confirmAction = CouiDialogAction(
                text = stringResource(android.R.string.ok),
                onClick = {
                    val trimmed = tokenInput.text.trim()
                    token = trimmed
                    MyDevicesConfig.setToken(context, trimmed)
                    showTokenDialog = false
                    if (MyDevicesConfig.isEnabled(context)) {
                        MyDevicesSyncManager.restart(context)
                    }
                },
                style = CouiDialogActionStyle.Primary,
            ),
            dismissAction = CouiDialogAction(
                text = stringResource(android.R.string.cancel),
                onClick = { showTokenDialog = false },
                style = CouiDialogActionStyle.Secondary,
            ),
        )
    }
}

@Composable
private fun HaFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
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
        onClick = onClick,
        label = label,
        colors = colors,
    )
}
