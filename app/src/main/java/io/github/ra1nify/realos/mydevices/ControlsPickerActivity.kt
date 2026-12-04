package io.github.ra1nify.realos.mydevices

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.ui.theme.RealOSTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Secondary picker launched from Device Space "Select Device Type" for any ControlsProviderService app.
 * Loads all controls exposed by the chosen provider and lets the user select which ones to project.
 */
class ControlsPickerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val providerPkg = intent.getStringExtra(MyDevicesContract.EXTRA_PROVIDER_PACKAGE)?.trim().orEmpty()
        val providerLabel = intent.getStringExtra(MyDevicesContract.EXTRA_PROVIDER_LABEL)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: providerPkg

        if (providerPkg.isEmpty()) {
            finish()
            return
        }

        setContent {
            RealOSTheme {
                ControlsPickerScreen(
                    providerPackage = providerPkg,
                    providerLabel = providerLabel,
                    onBack = { finish() },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ControlsPickerScreen(
    providerPackage: String,
    providerLabel: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    var items by remember { mutableStateOf<List<SmartDevice>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    val checkedMap = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(providerPackage) {
        loading = true
        val existingIds = MyDevicesConfig.getSelectedControls(context)
            .mapTo(HashSet()) { it.entityId }
        val loaded = withContext(Dispatchers.IO) {
            ControlsProviderClient.loadControls(context, providerPackage)
                .map { it.smartDevice }
                .distinctBy { it.entityId }
        }
        checkedMap.clear()
        for (d in loaded) {
            checkedMap[d.entityId] = d.entityId in existingIds
        }
        items = loaded
        loading = false
    }

    val filtered = remember(items, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) items
        else items.filter {
            it.name.lowercase().contains(q) ||
                it.areaName.lowercase().contains(q) ||
                it.entityId.lowercase().contains(q)
        }
    }
    val selectedCount = checkedMap.count { it.value }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(providerLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = providerPackage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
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
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        enabled = !loading,
                        onClick = {
                            val selected = items.filter { checkedMap[it.entityId] == true }
                            MyDevicesConfig.setSelectedControlsForProvider(context, providerPackage, selected)
                            MyDevicesSyncManager.refreshLocalProjection(context)
                            onBack()
                        },
                    ) {
                        Text(stringResource(R.string.mydevices_controls_picker_save))
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (loading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(stringResource(R.string.mydevices_controls_picker_loading))
                    }
                }
            } else if (items.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.mydevices_controls_picker_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.mydevices_filter_all)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(filtered, key = { it.entityId }) { device ->
                        val checked = checkedMap[device.entityId] == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { checkedMap[device.entityId] = !checked }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = device.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta = listOfNotNull(
                                    device.areaName.takeIf { it.isNotBlank() },
                                    device.state.takeIf { it.isNotBlank() },
                                ).joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { checkedMap[device.entityId] = it },
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
