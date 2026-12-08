package io.github.ra1nify.realos.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.search.SearchBar
import com.itos.coui.search.rememberCouiSearchBarState
import com.itos.coui.text.CouiTextKind
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.launcher.LauncherConfig
import io.github.ra1nify.realos.launcher.LauncherWidgetEntry
import io.github.ra1nify.realos.launcher.LauncherWidgetGroup
import io.github.ra1nify.realos.launcher.LauncherWidgetRepository
import io.github.ra1nify.realos.ui.components.BackButton
import io.github.ra1nify.realos.ui.components.Icon
import io.github.ra1nify.realos.ui.components.MenuMaterialPageRoot
import io.github.ra1nify.realos.ui.components.Scaffold
import io.github.ra1nify.realos.ui.components.Text
import io.github.ra1nify.realos.ui.components.TopAppBar
import io.github.ra1nify.realos.ui.theme.AppScaffoldDefaults
import io.github.ra1nify.realos.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** Selects the widget providers stored in combination mode. */
@Composable
fun LauncherWidgetPage(onBack: () -> Unit) {
    val context = LocalContext.current
    var config by remember { mutableStateOf(LauncherConfig.categoryConfigForUi(context)) }
    var groups by remember { mutableStateOf<List<LauncherWidgetGroup>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    val searchState = rememberCouiSearchBarState(searchExpanded)

    LaunchedEffect(Unit) {
        groups = withContext(Dispatchers.IO) {
            runCatching { LauncherWidgetRepository.loadGroups(context) }.getOrDefault(emptyList())
        }
        loading = false
    }

    fun toggle(entry: LauncherWidgetEntry) {
        val next = if (entry.key in config.widgets) {
            config.widgets - entry.key
        } else {
            config.widgets + entry.key
        }
        config = config.copy(widgets = next)
        LauncherConfig.writeCategoryConfig(context, config)
    }

    val filteredGroups = remember(groups, query) {
        val keyword = query.trim().lowercase(Locale.ROOT)
        groups.mapNotNull { group ->
            val widgets = if (keyword.isEmpty()) {
                group.widgets
            } else {
                group.widgets.filter {
                    it.label.lowercase(Locale.ROOT).contains(keyword) ||
                        it.packageName.lowercase(Locale.ROOT).contains(keyword)
                }
            }
            if (widgets.isEmpty()) null else group.copy(widgets = widgets)
        }
    }

    BackHandler(onBack = onBack)

    MenuMaterialPageRoot(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentWindowInsets = AppScaffoldDefaults.zeroWindowInsets,
            topBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TopAppBar(
                        title = stringResource(R.string.launcher_widget_page_title),
                        navigationIcon = {
                            BackButton(onClick = onBack)
                        },
                    )
                    SearchBar(
                        state = searchState,
                        query = query,
                        onQueryChange = { query = it },
                        onExpandedChange = { searchExpanded = it },
                        placeholder = stringResource(R.string.launcher_widget_search_widgets),
                        cancelText = stringResource(R.string.oplus_input_dialog_cancel),
                        clearDescription = stringResource(R.string.launcher_category_clear_input),
                    )
                }
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AppTheme.colorScheme.background)
                    .verticalScroll(rememberScrollState())
                    .padding(innerPadding)
                    .padding(top = 8.dp, bottom = 24.dp),
            ) {
                when {
                    loading -> WidgetStatus(stringResource(R.string.launcher_widget_loading))
                    filteredGroups.isEmpty() -> WidgetStatus(stringResource(R.string.launcher_widget_empty))
                    else -> Column(Modifier.fillMaxWidth()) {
                        filteredGroups.forEachIndexed { index, group ->
                            if (index > 0) Spacer(Modifier.height(10.dp))
                            WidgetSection(
                                group = group,
                                selectedKeys = config.widgets,
                                onToggle = ::toggle,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetSection(
    group: LauncherWidgetGroup,
    selectedKeys: Set<String>,
    onToggle: (LauncherWidgetEntry) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WidgetIcon(group.icon, 28.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = group.label,
                kind = CouiTextKind.ItemTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val horizontalPadding = 16.dp
            val gap = 12.dp
            val cellWidth = (maxWidth - horizontalPadding * 2f - gap * 3f) / 4f
            LazyRow(
                contentPadding = PaddingValues(horizontal = horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                items(group.widgets, key = { it.key }) { widget ->
                    WidgetCard(
                        widget = widget,
                        cellWidth = cellWidth,
                        gap = gap,
                        selected = widget.key in selectedKeys,
                        onClick = { onToggle(widget) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WidgetCard(
    widget: LauncherWidgetEntry,
    cellWidth: Dp,
    gap: Dp,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val spanX = widget.spanX.coerceIn(1, 4)
    val spanY = widget.spanY.coerceIn(1, 2)
    val cardWidth = cellWidth * spanX.toFloat() + gap * (spanX - 1).toFloat()
    val previewHeight = cellWidth * spanY.toFloat() + gap * (spanY - 1).toFloat()
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .width(cardWidth)
            .clip(shape)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(previewHeight)
                .clip(shape)
                .background(AppTheme.colorScheme.surfaceContainerHigh)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) AppTheme.colorScheme.primary else AppTheme.colorScheme.dividerLine,
                    shape = shape,
                )
                .padding(8.dp),
        ) {
            WidgetPreview(widget)
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(AppTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = AppTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        Text(
            text = widget.label,
            kind = CouiTextKind.ItemTitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            text = "${widget.spanX} × ${widget.spanY}",
            kind = CouiTextKind.ItemSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WidgetPreview(widget: LauncherWidgetEntry) {
    val image = remember(widget.preview, widget.icon) {
        (widget.preview ?: widget.icon)?.asImageBitmap()
    }
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Outlined.Android,
                contentDescription = null,
                tint = AppTheme.colorScheme.onSurfaceSecondary,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

@Composable
private fun WidgetStatus(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, kind = CouiTextKind.ItemSummary)
    }
}

@Composable
private fun WidgetIcon(icon: Bitmap?, size: Dp) {
    val image = remember(icon) { icon?.asImageBitmap() }
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = null,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(8.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(8.dp))
                .background(AppTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Android,
                contentDescription = null,
                tint = AppTheme.colorScheme.onSurfaceSecondary,
                modifier = Modifier.size(size * 0.6f),
            )
        }
    }
}
