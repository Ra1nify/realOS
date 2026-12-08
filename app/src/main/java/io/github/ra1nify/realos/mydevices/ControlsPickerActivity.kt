package io.github.ra1nify.realos.mydevices

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.itos.coui.text.CouiTextKind
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.ui.components.BackButton
import io.github.ra1nify.realos.ui.components.BasicComponentGroup
import io.github.ra1nify.realos.ui.components.Button
import io.github.ra1nify.realos.ui.components.Chip
import io.github.ra1nify.realos.ui.components.CircularProgressIndicator
import io.github.ra1nify.realos.ui.components.HorizontalDivider
import io.github.ra1nify.realos.ui.components.LocalScaffoldContentPadding
import io.github.ra1nify.realos.ui.components.Scaffold
import io.github.ra1nify.realos.ui.components.Text
import io.github.ra1nify.realos.ui.components.TopAppBar
import io.github.ra1nify.realos.ui.components.preference.SwitchPreference
import io.github.ra1nify.realos.ui.theme.AppTheme
import io.github.ra1nify.realos.ui.theme.RealOSTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * COUI-styled secondary picker launched from Device Space "Select Device Type" for any ControlsProviderService app.
 */
class ControlsPickerActivity : ComponentActivity() {

    private var providerPkgState by mutableStateOf("")
    private var providerLabelState by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (!applyIntent(intent)) {
            finish()
            return
        }

        setContent {
            RealOSTheme {
                ControlsPickerScreen(
                    providerPackage = providerPkgState,
                    providerLabel = providerLabelState,
                    onBack = { finish() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIntent(intent)
    }

    private fun applyIntent(source: Intent?): Boolean {
        val pkg = source?.getStringExtra(MyDevicesContract.EXTRA_PROVIDER_PACKAGE)?.trim().orEmpty()
        if (pkg.isEmpty()) return false
        val label = source?.getStringExtra(MyDevicesContract.EXTRA_PROVIDER_LABEL)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: pkg
        providerPkgState = pkg
        providerLabelState = label
        return true
    }
}

@Composable
private fun ControlsPickerScreen(
    providerPackage: String,
    providerLabel: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var rawLoaded by remember { mutableStateOf<List<LoadedControl>>(emptyList()) }
    var consolidated by remember { mutableStateOf(ConsolidatedControlsResult(emptyList(), 0)) }
    var expandSubControls by remember { mutableStateOf(false) }
    var selectedStructure by remember { mutableStateOf<String?>(null) }
    var selectedDomain by remember { mutableStateOf<SmartDeviceDomain?>(null) }
    var query by remember { mutableStateOf("") }
    val checkedMap = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(providerPackage) {
        loading = true
        val existingIds = MyDevicesConfig.getSelectedControls(context)
            .mapTo(HashSet()) { it.entityId }
        val loaded = withContext(Dispatchers.IO) {
            ControlsProviderClient.loadControls(context, providerPackage)
                .distinctBy { it.smartDevice.entityId }
        }
        val groupedResult = ControlsProviderClient.consolidateControls(loaded)
        checkedMap.clear()
        for (item in loaded) {
            checkedMap[item.smartDevice.entityId] = item.smartDevice.entityId in existingIds
        }
        rawLoaded = loaded
        consolidated = groupedResult
        selectedStructure = null
        selectedDomain = null
        expandSubControls = false
        loading = false
    }

    val activeItems = remember(rawLoaded, consolidated, expandSubControls) {
        if (expandSubControls) rawLoaded else consolidated.items
    }
    val structures = remember(activeItems) {
        activeItems.map { it.structure }.filter { it.isNotBlank() }.distinct()
    }
    val availableDomains = remember(activeItems) {
        activeItems.map { it.smartDevice.domain }.distinct().sortedBy { it.ordinal }
    }
    val filtered = remember(activeItems, selectedStructure, selectedDomain, query) {
        val q = query.trim().lowercase()
        activeItems.filter { item ->
            val d = item.smartDevice
            val matchesStructure = selectedStructure == null || item.structure == selectedStructure
            val matchesDomain = selectedDomain == null || d.domain == selectedDomain
            val matchesQuery = q.isEmpty() ||
                d.name.lowercase().contains(q) ||
                item.zone.lowercase().contains(q) ||
                item.structure.lowercase().contains(q) ||
                d.relatedEntities.any { it.name.lowercase().contains(q) }
            matchesStructure && matchesDomain && matchesQuery
        }
    }
    val grouped = remember(filtered, context) {
        filtered.groupBy { item ->
            item.zone.ifBlank {
                MyDevicesStatusFormatter.formatDomainLabel(context.resources, item.smartDevice.domain)
            }
        }
    }
    val activeIds = remember(activeItems) {
        activeItems.mapTo(HashSet(activeItems.size)) { it.smartDevice.entityId }
    }
    val selectedCount = checkedMap.count { (id, checked) -> checked && id in activeIds }

    Scaffold(
        topBar = {
            TopAppBar(
                title = providerLabel,
                navigationIcon = { BackButton(onClick = onBack) },
            )
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.mydevices_controls_picker_selected_count, selectedCount),
                    kind = CouiTextKind.ItemSummary,
                    color = AppTheme.colorScheme.onSurfaceSecondary,
                )
                Button(
                    enabled = !loading && !saving,
                    onClick = {
                        val selected = activeItems
                            .map { it.smartDevice }
                            .filter { checkedMap[it.entityId] == true }
                        saving = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    MyDevicesSyncManager.saveAndRefreshControls(
                                        context,
                                        providerPackage,
                                        selected,
                                    )
                                }
                                onBack()
                            } finally {
                                saving = false
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.mydevices_controls_picker_save))
                }
            }
        },
    ) {
        val contentPadding = LocalScaffoldContentPadding.current
        if (loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.mydevices_controls_picker_loading),
                        kind = CouiTextKind.ItemSummary,
                        color = AppTheme.colorScheme.onSurfaceSecondary,
                    )
                }
            }
        } else if (rawLoaded.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.mydevices_controls_picker_empty),
                    kind = CouiTextKind.ItemSummary,
                    color = AppTheme.colorScheme.onSurfaceSecondary,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = contentPadding.calculateTopPadding() + 8.dp,
                    bottom = contentPadding.calculateBottomPadding() + 16.dp,
                    start = 12.dp,
                    end = 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (activeItems.size > 6) {
                    item(key = "search_bar") {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            placeholder = { Text(stringResource(R.string.mydevices_filter_all)) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                        )
                    }
                }
                if (structures.size > 1) {
                    item(key = "structure_chips") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PickerFilterChip(
                                label = stringResource(R.string.mydevices_filter_all),
                                selected = selectedStructure == null,
                                onClick = { selectedStructure = null },
                            )
                            structures.forEach { struct ->
                                PickerFilterChip(
                                    label = struct,
                                    selected = selectedStructure == struct,
                                    onClick = { selectedStructure = struct },
                                )
                            }
                        }
                    }
                }
                if (availableDomains.size > 1) {
                    item(key = "domain_chips") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PickerFilterChip(
                                label = stringResource(R.string.mydevices_filter_all),
                                selected = selectedDomain == null,
                                onClick = { selectedDomain = null },
                            )
                            availableDomains.forEach { domain ->
                                PickerFilterChip(
                                    label = MyDevicesStatusFormatter.formatDomainLabel(context.resources, domain),
                                    selected = selectedDomain == domain,
                                    onClick = { selectedDomain = domain },
                                )
                            }
                        }
                    }
                }
                if (consolidated.foldedCount > 0) {
                    item(key = "expand_sub_controls") {
                        BasicComponentGroup {
                            SwitchPreference(
                                title = stringResource(R.string.mydevices_controls_expand_sub),
                                summary = stringResource(R.string.mydevices_controls_expand_sub_summary),
                                checked = expandSubControls,
                                onCheckedChange = { expandSubControls = it },
                            )
                        }
                    }
                }
                grouped.forEach { (groupTitle, itemsInGroup) ->
                    item(key = "group_$groupTitle") {
                        BasicComponentGroup(title = groupTitle) {
                            itemsInGroup.forEachIndexed { index, loadedItem ->
                                if (index > 0) HorizontalDivider()
                                val device = loadedItem.smartDevice
                                val checked = checkedMap[device.entityId] == true
                                val domainLabel = MyDevicesStatusFormatter.formatDomainLabel(
                                    context.resources,
                                    device.domain,
                                )
                                val statusLabel = MyDevicesStatusFormatter.formatStatus(
                                    context.resources,
                                    device,
                                )
                                val summaryText = if (device.relatedEntities.isNotEmpty()) {
                                    val extra = stringResource(
                                        R.string.mydevices_device_related_count,
                                        device.relatedEntities.size,
                                    )
                                    "$domainLabel · $statusLabel · $extra"
                                } else {
                                    "$domainLabel · $statusLabel"
                                }
                                SwitchPreference(
                                    title = device.name,
                                    summary = summaryText,
                                    checked = checked,
                                    onCheckedChange = { checkedMap[device.entityId] = it },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Chip(
        onClick = onClick,
        label = label,
        selected = selected,
    )
}
