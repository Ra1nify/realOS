package io.github.ra1nify.realos.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.checkbox.Checkbox
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.dialog.CouiDialogPlacement
import com.itos.coui.dialog.InputDialog
import com.itos.coui.layout.Item
import com.itos.coui.search.SearchBar
import com.itos.coui.search.rememberCouiSearchBarState
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.sheet.CouiSheetButton
import com.itos.coui.text.CouiTextKind
import com.itos.coui.theme.CouiTheme
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.launcher.LauncherCategoryAppEntry
import io.github.ra1nify.realos.launcher.LauncherCategoryAppRepository
import io.github.ra1nify.realos.launcher.LauncherCategoryConfig
import io.github.ra1nify.realos.launcher.LauncherCategoryGroup
import io.github.ra1nify.realos.launcher.LauncherConfig
import io.github.ra1nify.realos.launcher.LauncherWidgetPageActivity
import io.github.ra1nify.realos.ui.components.BasicComponentGroup
import io.github.ra1nify.realos.ui.components.HorizontalDivider
import io.github.ra1nify.realos.ui.components.Icon
import io.github.ra1nify.realos.ui.components.MenuMaterialPageRoot
import io.github.ra1nify.realos.ui.components.ModuleDetailScaffold
import io.github.ra1nify.realos.ui.components.OverlayDialog
import io.github.ra1nify.realos.ui.components.SpecActionsButton
import io.github.ra1nify.realos.ui.components.SpecMenuAction
import io.github.ra1nify.realos.ui.components.Text
import io.github.ra1nify.realos.ui.components.TextButton
import io.github.ra1nify.realos.ui.components.preference.SwitchPreference
import io.github.ra1nify.realos.ui.theme.AppIcons
import io.github.ra1nify.realos.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

private enum class CategoryPickerMode {
    ADD,
    REMOVE,
}

/** Combination-mode settings and custom group membership editor. */
@Composable
fun LauncherCategoryPage(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialSelectedKeys: Set<String> = emptySet(),
    startWithNewGroup: Boolean = false,
    initialGroupId: String? = null,
) {
    val context = LocalContext.current
    var modeEnabled by remember {
        mutableStateOf(LauncherConfig.isCategoryModeEnabledForUi(context))
    }
    var config by remember {
        mutableStateOf(LauncherConfig.categoryConfigForUi(context))
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                config = LauncherConfig.categoryConfigForUi(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var editingGroup by remember(initialGroupId) {
        mutableStateOf(
            initialGroupId?.let { id -> config.groups.firstOrNull { it.id == id } }
        )
    }
    var showAddDialog by remember { mutableStateOf(startWithNewGroup) }
    var renameTarget by remember { mutableStateOf<LauncherCategoryGroup?>(null) }
    var renameStockId by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<LauncherCategoryGroup?>(null) }
    var inputValue by remember { mutableStateOf(TextFieldValue()) }
    var pendingSelectedKeys by remember(initialSelectedKeys) { mutableStateOf(initialSelectedKeys) }
    var selectionNameValue by remember { mutableStateOf(TextFieldValue()) }
    var showSelectionNameDialog by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf<List<LauncherCategoryAppEntry>>(emptyList()) }
    var loadingApps by remember { mutableStateOf(true) }
    var pickerMode by remember { mutableStateOf<CategoryPickerMode?>(null) }
    val pickerVisible = remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    val searchState = rememberCouiSearchBarState(searchExpanded)

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            runCatching { LauncherCategoryAppRepository.load(context) }
                .getOrDefault(emptyList())
        }
        loadingApps = false
    }

    fun saveConfig(next: LauncherCategoryConfig) {
        config = next
        LauncherConfig.writeCategoryConfig(context, next)
        editingGroup = next.groups.firstOrNull { it.id == editingGroup?.id }
    }

    fun openNameDialog(group: LauncherCategoryGroup?) {
        renameTarget = group
        renameStockId = null
        inputValue = TextFieldValue(
            text = group?.name.orEmpty(),
            selection = TextRange(group?.name?.length ?: 0),
        )
        showAddDialog = group == null
    }

    fun openStockRenameDialog(stockId: String, currentTitle: String) {
        renameTarget = null
        renameStockId = stockId
        inputValue = TextFieldValue(
            text = currentTitle,
            selection = TextRange(currentTitle.length),
        )
        showAddDialog = false
    }

    val currentGroup = editingGroup
    val addAppsLabel = stringResource(R.string.launcher_category_add_apps)
    val removeAppsLabel = stringResource(R.string.launcher_category_remove_apps)
    val renameLabel = stringResource(R.string.launcher_category_rename)
    val deleteLabel = stringResource(R.string.launcher_category_delete)
    val unnamedGroupLabel = stringResource(R.string.launcher_category_unnamed_group)
    val groupEntries = remember(apps, currentGroup?.members) {
        val installedKeys = apps.mapTo(HashSet()) { it.key }
        val stale = currentGroup?.members.orEmpty()
            .filterNot(installedKeys::contains)
            .map { LauncherCategoryAppRepository.staleEntry(context, it) }
        apps + stale
    }
    val filteredApps = remember(groupEntries, currentGroup?.members, pickerMode, searchQuery) {
        val members = currentGroup?.members.orEmpty()
        val mode = pickerMode ?: CategoryPickerMode.ADD
        val query = searchQuery.trim().lowercase(Locale.ROOT)
        groupEntries.filter { entry ->
            val modeMatches = when (mode) {
                CategoryPickerMode.ADD -> entry.key !in members
                CategoryPickerMode.REMOVE -> entry.key in members
            }
            val searchMatches = query.isEmpty() ||
                entry.label.lowercase(Locale.ROOT).contains(query) ||
                entry.packageName.lowercase(Locale.ROOT).contains(query) ||
                entry.componentName?.className.orEmpty().lowercase(Locale.ROOT).contains(query) ||
                "user:${entry.userId}".contains(query)
            modeMatches && searchMatches
        }
    }
    val configuration = LocalConfiguration.current
    val sheetHeight = minOf((configuration.screenHeightDp * 0.75f).dp, 640.dp)

    fun openPicker(mode: CategoryPickerMode) {
        pickerMode = mode
        searchQuery = ""
        searchExpanded = false
        pickerVisible.value = true
    }

    fun toggleApp(app: LauncherCategoryAppEntry) {
        val group = currentGroup ?: return
        val isMember = app.key in group.members
        val nextGroups = config.groups.map { other ->
            when {
                other.id == group.id -> other.copy(
                    members = if (isMember) {
                        other.members - app.key
                    } else {
                        other.members + app.key
                    }
                )
                !isMember -> other.copy(members = other.members - app.key)
                else -> other
            }
        }
        saveConfig(config.copy(groups = nextGroups))
    }

    fun addPendingToGroup(group: LauncherCategoryGroup) {
        val keys = pendingSelectedKeys
        if (keys.isEmpty()) return
        val nextGroups = config.groups.map { other ->
            if (other.id == group.id) {
                other.copy(members = other.members + keys)
            } else {
                other.copy(members = other.members - keys)
            }
        }
        saveConfig(config.copy(groups = nextGroups))
        pendingSelectedKeys = emptySet()
        onBack()
    }

    fun createGroupForPending(name: String) {
        val keys = pendingSelectedKeys
        if (keys.isEmpty() || config.groups.size >= LauncherCategoryConfig.MAX_GROUPS) return
        val group = LauncherCategoryGroup(
            id = LauncherCategoryConfig.GROUP_PREFIX + UUID.randomUUID(),
            name = name.trim(),
            order = (config.groups.maxOfOrNull { it.order } ?: -1) + 1,
            members = keys,
        )
        val nextGroups = config.groups.map { it.copy(members = it.members - keys) } + group
        saveConfig(config.copy(groups = nextGroups))
        pendingSelectedKeys = emptySet()
        showSelectionNameDialog = false
        onBack()
    }

    MenuMaterialPageRoot(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            ModuleDetailScaffold(
                title = when {
                    pendingSelectedKeys.isNotEmpty() -> stringResource(R.string.launcher_category_add_to_group)
                    currentGroup != null -> currentGroup.name.ifBlank { unnamedGroupLabel }
                    else -> stringResource(R.string.launcher_category_page_title)
                },
                onNavigateBack = {
                    when {
                        pickerVisible.value -> pickerVisible.value = false
                        currentGroup != null -> editingGroup = null
                        else -> onBack()
                    }
                },
                modifier = modifier,
                actions = {
                    if (pendingSelectedKeys.isEmpty() && currentGroup != null) {
                        val members = currentGroup.members
                        SpecActionsButton(
                            icon = AppIcons.MoreVert,
                            actions = buildList {
                                add(
                                    SpecMenuAction(
                                        label = addAppsLabel,
                                        icon = AppIcons.Add,
                                        enabled = groupEntries.any { it.key !in members },
                                    ) { openPicker(CategoryPickerMode.ADD) }
                                )
                                add(
                                    SpecMenuAction(
                                        label = removeAppsLabel,
                                        icon = AppIcons.Remove,
                                        enabled = members.isNotEmpty(),
                                    ) { openPicker(CategoryPickerMode.REMOVE) }
                                )
                                add(
                                    SpecMenuAction(
                                        label = renameLabel,
                                        icon = AppIcons.Edit,
                                    ) { openNameDialog(currentGroup) }
                                )
                                add(
                                    SpecMenuAction(
                                        label = deleteLabel,
                                        icon = AppIcons.Delete,
                                    ) { deleteTarget = currentGroup }
                                )
                            }
                        )
                    }
                },
            ) {
                when {
                    pendingSelectedKeys.isNotEmpty() -> {
                        BasicComponentGroup(
                            title = stringResource(R.string.launcher_category_choose_group),
                            footer = stringResource(
                                R.string.launcher_category_group_members,
                                pendingSelectedKeys.size,
                            ),
                        ) {
                            config.groups.sortedBy { it.order }.forEachIndexed { index, group ->
                                if (index > 0) HorizontalDivider()
                                Item(
                                    title = {
                                        Text(
                                            group.name.ifBlank { unnamedGroupLabel },
                                            kind = CouiTextKind.ItemTitle,
                                        )
                                    },
                                    summary = {
                                        Text(
                                            stringResource(
                                                R.string.launcher_category_group_members,
                                                group.members.size,
                                            ),
                                            kind = CouiTextKind.ItemSummary,
                                        )
                                    },
                                    onClick = { addPendingToGroup(group) },
                                )
                            }
                            if (config.groups.isNotEmpty()) HorizontalDivider()
                            Item(
                                title = {
                                    Text(
                                        stringResource(R.string.launcher_category_new_group),
                                        kind = CouiTextKind.ItemTitle,
                                    )
                                },
                                enabled = config.groups.size < LauncherCategoryConfig.MAX_GROUPS,
                                onClick = {
                                    selectionNameValue = TextFieldValue()
                                    showSelectionNameDialog = true
                                },
                            )
                        }
                    }
                    currentGroup == null -> {
                        BasicComponentGroup(
                            title = stringResource(R.string.launcher_category_section_unified),
                        ) {
                            SwitchPreference(
                                title = stringResource(R.string.launcher_category_mode_title),
                                summary = stringResource(R.string.launcher_category_mode_summary),
                                checked = modeEnabled,
                                onCheckedChange = { enabled ->
                                    modeEnabled = enabled
                                    LauncherConfig.setCategoryModeEnabled(context, enabled)
                                },
                            )
                            HorizontalDivider()
                            val widgetSummary = if (config.widgets.isNotEmpty()) {
                                stringResource(
                                    R.string.launcher_category_widgets_summary,
                                    config.widgets.size,
                                )
                            } else {
                                stringResource(R.string.launcher_category_widgets_empty_summary)
                            }
                            Item(
                                title = {
                                    Text(
                                        stringResource(R.string.launcher_category_add_widget),
                                        kind = CouiTextKind.ItemTitle,
                                    )
                                },
                                summary = {
                                    Text(
                                        widgetSummary,
                                        kind = CouiTextKind.ItemSummary,
                                    )
                                },
                                onClick = {
                                    context.startActivity(
                                        Intent(context, LauncherWidgetPageActivity::class.java)
                                    )
                                },
                            )
                        }

                        BasicComponentGroup(
                            title = stringResource(R.string.launcher_category_section_stock),
                            footer = stringResource(R.string.launcher_category_stock_footer),
                        ) {
                            SwitchPreference(
                                title = stringResource(R.string.launcher_category_recent_install_title),
                                summary = stringResource(R.string.launcher_category_recent_install_summary),
                                checked = config.recentInstallEnabled,
                                onCheckedChange = { enabled ->
                                    saveConfig(config.copy(recentInstallEnabled = enabled))
                                },
                            )
                            config.groupTitleOverrides.forEach { (stockId, customTitle) ->
                                HorizontalDivider()
                                val stockOriginal = config.stockGroupNames[stockId]?.ifBlank { null }
                                Item(
                                    title = {
                                        Text(
                                            customTitle,
                                            kind = CouiTextKind.ItemTitle,
                                        )
                                    },
                                    summary = stockOriginal?.let { original ->
                                        {
                                            Text(
                                                stringResource(
                                                    R.string.launcher_category_stock_original_name,
                                                    original,
                                                ),
                                                kind = CouiTextKind.ItemSummary,
                                            )
                                        }
                                    },
                                    trailing = {
                                        TextButton(
                                            text = stringResource(R.string.launcher_category_restore_name),
                                            onClick = {
                                                saveConfig(
                                                    config.copy(
                                                        groupTitleOverrides = config.groupTitleOverrides - stockId,
                                                    )
                                                )
                                            },
                                        )
                                    },
                                    onClick = { openStockRenameDialog(stockId, customTitle) },
                                )
                            }
                            config.hiddenGroups.forEach { hiddenId ->
                                HorizontalDivider()
                                val displayName = config.hiddenGroupNames[hiddenId]?.ifBlank { null }
                                    ?: config.stockGroupNames[hiddenId]?.ifBlank { null }
                                    ?: hiddenId
                                Item(
                                    title = {
                                        Text(
                                            displayName,
                                            kind = CouiTextKind.ItemTitle,
                                        )
                                    },
                                    summary = {
                                        Text(
                                            stringResource(R.string.launcher_category_stock_hidden_status),
                                            kind = CouiTextKind.ItemSummary,
                                        )
                                    },
                                    trailing = {
                                        TextButton(
                                            text = stringResource(R.string.launcher_category_unhide),
                                            onClick = {
                                                saveConfig(
                                                    config.copy(
                                                        hiddenGroups = config.hiddenGroups - hiddenId,
                                                        hiddenGroupNames = config.hiddenGroupNames - hiddenId,
                                                    )
                                                )
                                            },
                                        )
                                    },
                                )
                            }
                        }

                        BasicComponentGroup(
                            title = stringResource(R.string.launcher_category_section_custom),
                            footer = stringResource(R.string.launcher_features_footer),
                            headerContent = {
                                TextButton(
                                    text = stringResource(R.string.launcher_category_add_group),
                                    enabled = config.groups.size < LauncherCategoryConfig.MAX_GROUPS,
                                    onClick = { openNameDialog(null) },
                                )
                            },
                        ) {
                            if (config.groups.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.launcher_category_group_empty),
                                    kind = CouiTextKind.GroupFooter,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                )
                            } else {
                                config.groups.sortedBy { it.order }.forEachIndexed { index, group ->
                                    if (index > 0) HorizontalDivider()
                                    Item(
                                        title = {
                                            Text(
                                                group.name.ifBlank { unnamedGroupLabel },
                                                kind = CouiTextKind.ItemTitle,
                                            )
                                        },
                                        summary = {
                                            Text(
                                                stringResource(
                                                    R.string.launcher_category_group_members,
                                                    group.members.size,
                                                ),
                                                kind = CouiTextKind.ItemSummary,
                                            )
                                        },
                                        onClick = { editingGroup = group },
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        val group = currentGroup
                        BasicComponentGroup(
                            title = group.name.ifBlank { unnamedGroupLabel },
                        footer = stringResource(R.string.launcher_features_footer),
                    ) {
                        SwitchPreference(
                            title = stringResource(R.string.launcher_category_group_visible_title),
                            checked = group.enabled,
                            onCheckedChange = { enabled ->
                                saveConfig(
                                    config.copy(
                                        groups = config.groups.map {
                                            if (it.id == group.id) it.copy(enabled = enabled) else it
                                        }
                                    )
                                )
                            },
                        )
                        HorizontalDivider()
                        Item(
                            title = {
                                Text(
                                    stringResource(R.string.launcher_category_member_title),
                                    kind = CouiTextKind.ItemTitle,
                                )
                            },
                            summary = {
                                Text(
                                    stringResource(
                                        R.string.launcher_category_group_members,
                                        group.members.size,
                                    ),
                                    kind = CouiTextKind.ItemSummary,
                                )
                            },
                        )
                    }
                }
            }

            BottomSheet(
                visible = pickerVisible,
                onDismissRequest = { pickerVisible.value = false },
                sheetHeight = sheetHeight,
                draggable = true,
                dismissOnClickOutside = true,
                showDragHandle = true,
                nestedScrollEnabled = true,
                scrollableContent = false,
                titleContent = {
                    Text(
                        text = stringResource(
                            if (pickerMode == CategoryPickerMode.REMOVE) {
                                R.string.launcher_category_picker_remove_title
                            } else {
                                R.string.launcher_category_picker_add_title
                            }
                        ),
                        kind = CouiTextKind.ItemTitle,
                    )
                },
                trailingButton = CouiSheetButton(
                    onClick = { pickerVisible.value = false },
                    icon = { Icon(AppIcons.Close, null) },
                ),
            ) {
                Column(Modifier.fillMaxSize()) {
                    SearchBar(
                        state = searchState,
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        onExpandedChange = { searchExpanded = it },
                        placeholder = stringResource(R.string.launcher_category_search_apps),
                        cancelText = stringResource(R.string.oplus_input_dialog_cancel),
                        clearDescription = stringResource(R.string.launcher_category_clear_input),
                    )
                    when {
                        loadingApps -> {
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Text(
                                    text = stringResource(R.string.launcher_category_loading_apps),
                                    kind = CouiTextKind.GroupFooter,
                                )
                            }
                        }
                        filteredApps.isEmpty() -> {
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Text(
                                    text = stringResource(
                                        if (pickerMode == CategoryPickerMode.REMOVE) {
                                            R.string.launcher_category_remove_apps_empty
                                        } else {
                                            R.string.launcher_category_add_apps_empty
                                        }
                                    ),
                                    kind = CouiTextKind.GroupFooter,
                                    modifier = Modifier.padding(horizontal = 32.dp),
                                )
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentPadding = PaddingValues(vertical = 12.dp),
                            ) {
                                itemsIndexed(
                                    items = filteredApps,
                                    key = { _, app -> app.key },
                                ) { index, app ->
                                    if (index > 0) HorizontalDivider()
                                    Item(
                                        icon = { CategoryAppIcon(app) },
                                        title = {
                                            Text(
                                                app.label,
                                                kind = CouiTextKind.ItemTitle,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        summary = {
                                            Text(
                                                app.subtitle,
                                                kind = CouiTextKind.ItemSummary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        trailing = {
                                            Checkbox(
                                                checked = pickerMode == CategoryPickerMode.REMOVE
                                            )
                                        },
                                        onClick = { toggleApp(app) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (showAddDialog || renameTarget != null || renameStockId != null) {
                val stockTargetId = renameStockId
                val renaming = renameTarget != null || stockTargetId != null
                val editingId = renameTarget?.id ?: stockTargetId
                val trimmedInput = inputValue.text.trim()
                val duplicateName = isDuplicateCategoryName(config, editingId, trimmedInput)
                val validLength = trimmedInput.length <= LauncherCategoryConfig.MAX_NAME_LENGTH &&
                    (stockTargetId == null || trimmedInput.isNotEmpty())
                InputDialog(
                    value = inputValue,
                    onValueChange = { inputValue = it },
                    onDismissRequest = {
                        showAddDialog = false
                        renameTarget = null
                        renameStockId = null
                    },
                    title = stringResource(
                        if (renaming) {
                            R.string.launcher_category_name_dialog_title
                        } else {
                            R.string.launcher_category_add_group
                        }
                    ),
                    placeholder = stringResource(R.string.launcher_category_name_dialog_placeholder),
                    clearContentDescription = stringResource(R.string.launcher_category_clear_input),
                    placement = CouiDialogPlacement.Center,
                    confirmAction = CouiDialogAction(
                        text = stringResource(R.string.oplus_input_dialog_ok),
                        enabled = validLength && !duplicateName,
                        onClick = {
                            if (stockTargetId != null) {
                                saveConfig(
                                    config.copy(
                                        groupTitleOverrides = config.groupTitleOverrides + (stockTargetId to trimmedInput)
                                    )
                                )
                            } else if (renameTarget != null) {
                                val targetId = renameTarget?.id
                                saveConfig(
                                    config.copy(
                                        groups = config.groups.map {
                                            if (it.id == targetId) it.copy(name = trimmedInput) else it
                                        }
                                    )
                                )
                            } else {
                                val group = LauncherCategoryGroup(
                                    id = LauncherCategoryConfig.GROUP_PREFIX + UUID.randomUUID(),
                                    name = trimmedInput,
                                    order = (config.groups.maxOfOrNull { it.order } ?: -1) + 1,
                                )
                                saveConfig(config.copy(groups = config.groups + group))
                            }
                            showAddDialog = false
                            renameTarget = null
                            renameStockId = null
                        },
                        style = CouiDialogActionStyle.Primary,
                    ),
                    dismissAction = CouiDialogAction(
                        text = stringResource(R.string.oplus_input_dialog_cancel),
                        onClick = {
                            showAddDialog = false
                            renameTarget = null
                            renameStockId = null
                        },
                        style = CouiDialogActionStyle.Secondary,
                    ),
                )
            }

            if (showSelectionNameDialog) {
                val duplicateName = config.groups.any {
                    it.name.isNotBlank() &&
                        it.name.equals(selectionNameValue.text.trim(), ignoreCase = true)
                }
                InputDialog(
                    value = selectionNameValue,
                    onValueChange = { selectionNameValue = it },
                    onDismissRequest = { showSelectionNameDialog = false },
                    title = stringResource(R.string.launcher_category_new_group),
                    placeholder = stringResource(R.string.launcher_category_name_dialog_placeholder),
                    clearContentDescription = stringResource(R.string.launcher_category_clear_input),
                    placement = CouiDialogPlacement.Center,
                    confirmAction = CouiDialogAction(
                        text = stringResource(R.string.oplus_input_dialog_ok),
                        enabled = selectionNameValue.text.trim().length <= LauncherCategoryConfig.MAX_NAME_LENGTH &&
                            !duplicateName,
                        onClick = { createGroupForPending(selectionNameValue.text) },
                        style = CouiDialogActionStyle.Primary,
                    ),
                    dismissAction = CouiDialogAction(
                        text = stringResource(R.string.oplus_input_dialog_cancel),
                        onClick = { showSelectionNameDialog = false },
                        style = CouiDialogActionStyle.Secondary,
                    ),
                )
            }

            deleteTarget?.let { target ->
                OverlayDialog(
                    show = true,
                    title = stringResource(R.string.launcher_category_delete_dialog_title),
                    summary = stringResource(R.string.launcher_category_delete_dialog_message),
                    confirmButtonText = stringResource(R.string.oplus_input_dialog_ok),
                    dismissButtonText = stringResource(R.string.oplus_input_dialog_cancel),
                    confirmButtonDestructive = true,
                    onConfirm = {
                        saveConfig(config.copy(groups = config.groups.filterNot { it.id == target.id }))
                        deleteTarget = null
                    },
                    onDismiss = { deleteTarget = null },
                    onDismissRequest = { deleteTarget = null },
                )
            }
            }
        }
    }
}

private fun isDuplicateCategoryName(
    config: LauncherCategoryConfig,
    excludeId: String?,
    candidate: String,
): Boolean {
    if (candidate.isBlank()) return false
    if (config.groups.any {
            it.id != excludeId &&
                it.name.isNotBlank() &&
                it.name.equals(candidate, ignoreCase = true)
        }
    ) {
        return true
    }
    return config.groupTitleOverrides.any { (id, title) ->
        id != excludeId && title.equals(candidate, ignoreCase = true)
    }
}

/** Blurred-backdrop, IME-stationary COUIKit rename card overlay for launcher category groups. */
@Composable
fun LauncherCategoryRenameDialogOverlay(
    groupId: String,
    initialName: String,
    stockName: String = "",
    blurBackgroundActive: Boolean = false,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val config = remember { LauncherConfig.categoryConfigForUi(context) }
    val isCustom = groupId.startsWith(LauncherCategoryConfig.GROUP_PREFIX)
    var value by remember {
        val text = initialName.take(LauncherCategoryConfig.MAX_NAME_LENGTH)
        mutableStateOf(TextFieldValue(text = text, selection = TextRange(text.length)))
    }
    var focused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val isDark = CouiTheme.isDark
    val dialogColors = CouiDialogDefaults.themeColors(isDark)
    val accentColor = AppTheme.colorScheme.primary
    val primaryColors = CouiDialogDefaults.primaryActionColors(accentColor)
    val secondaryBg = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f)
    val secondaryContent = dialogColors.title
    val inputStyle = TextStyle(
        color = dialogColors.title,
        fontSize = 16.sp,
        fontWeight = FontWeight.Normal,
    )

    val trimmed = value.text.trim()
    val duplicateName = isDuplicateCategoryName(config, groupId, trimmed)
    val canConfirm = trimmed.length <= LauncherCategoryConfig.MAX_NAME_LENGTH &&
        (isCustom || trimmed.isNotEmpty()) &&
        !duplicateName

    fun confirmAndDismiss() {
        if (!canConfirm) return
        val next = if (isCustom) {
            config.copy(
                groups = config.groups.map {
                    if (it.id == groupId) it.copy(name = trimmed) else it
                }
            )
        } else {
            val cleanStock = stockName.trim().take(LauncherCategoryConfig.MAX_NAME_LENGTH)
            val nextStockNames = if (cleanStock.isNotEmpty() && !config.stockGroupNames.containsKey(groupId)) {
                config.stockGroupNames + (groupId to cleanStock)
            } else {
                config.stockGroupNames
            }
            config.copy(
                groupTitleOverrides = config.groupTitleOverrides + (groupId to trimmed),
                stockGroupNames = nextStockNames,
            )
        }
        LauncherConfig.writeCategoryConfig(context, next)
        onDismiss()
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }
    BackHandler(onBack = onDismiss)

    val backdropInteraction = remember { MutableInteractionSource() }
    val cardInteraction = remember { MutableInteractionSource() }
    val pillShape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (blurBackgroundActive) 0.10f else 0.30f))
            .clickable(
                interactionSource = backdropInteraction,
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = CouiDialogDefaults.horizontalMargin)
                .widthIn(max = CouiDialogDefaults.maxWidth)
                .fillMaxWidth()
                .clickable(
                    interactionSource = cardInteraction,
                    indication = null,
                    onClick = {},
                ),
            shape = CouiDialogDefaults.shape,
            color = dialogColors.surface,
            shadowElevation = 14.dp,
            border = BorderStroke(0.5.dp, AppTheme.colorScheme.dividerLine.copy(alpha = 0.5f)),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.launcher_category_name_dialog_title),
                    kind = CouiTextKind.TopBar,
                    color = dialogColors.title,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = CouiDialogDefaults.contentPadding,
                            end = CouiDialogDefaults.contentPadding,
                            top = CouiDialogDefaults.titleTop,
                            bottom = CouiDialogDefaults.titleBottom,
                        ),
                )
                val strokeColor = if (focused) accentColor else dialogColors.disabledAction
                val strokeWidth = if (focused) 1.dp else 0.33.dp
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CouiDialogDefaults.contentPadding)
                        .drawBehind {
                            val y = size.height - strokeWidth.toPx() / 2f
                            drawLine(
                                color = strokeColor,
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = strokeWidth.toPx(),
                            )
                        }
                        .padding(vertical = 15.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (value.text.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.launcher_category_name_dialog_placeholder),
                                    kind = CouiTextKind.ItemTitle,
                                    color = dialogColors.disabledAction,
                                )
                            }
                            // TODO(compose): migrate to BasicTextField(state = ...); the legacy
                            // overload is deprecated but still behaves correctly here.
                            @Suppress("DEPRECATION")
                            BasicTextField(
                                value = value,
                                onValueChange = { value = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                                    .onFocusChanged { focused = it.isFocused },
                                textStyle = inputStyle,
                                singleLine = true,
                                cursorBrush = SolidColor(accentColor),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { confirmAndDismiss() }),
                            )
                        }
                        if (value.text.isNotEmpty()) {
                            Icon(
                                imageVector = AppIcons.Close,
                                contentDescription = stringResource(R.string.launcher_category_clear_input),
                                tint = dialogColors.disabledAction,
                                modifier = Modifier
                                    .padding(start = 8.dp)
                                    .size(22.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        value = TextFieldValue("")
                                    },
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = CouiDialogDefaults.buttonEdgePadding,
                            end = CouiDialogDefaults.buttonEdgePadding,
                            top = CouiDialogDefaults.buttonTopPadding,
                            bottom = CouiDialogDefaults.buttonBottomPadding,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(CouiDialogDefaults.buttonInsidePadding),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = CouiDialogDefaults.buttonHeight)
                            .clip(pillShape)
                            .background(secondaryBg)
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = CouiDialogDefaults.buttonHorizontalPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.oplus_input_dialog_cancel),
                            kind = CouiTextKind.ItemTitle,
                            color = secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = CouiDialogDefaults.buttonHeight)
                            .clip(pillShape)
                            .background(
                                if (canConfirm) primaryColors.surface else primaryColors.disabledSurface
                            )
                            .clickable(enabled = canConfirm, onClick = ::confirmAndDismiss)
                            .padding(horizontal = CouiDialogDefaults.buttonHorizontalPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.oplus_input_dialog_ok),
                            kind = CouiTextKind.ItemTitle,
                            color = if (canConfirm) primaryColors.content else primaryColors.disabledContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryAppIcon(app: LauncherCategoryAppEntry) {
    val image = remember(app.icon) { app.icon?.asImageBitmap() }
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = null,
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(AppTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Android,
                contentDescription = null,
                tint = AppTheme.colorScheme.onSurfaceSecondary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
