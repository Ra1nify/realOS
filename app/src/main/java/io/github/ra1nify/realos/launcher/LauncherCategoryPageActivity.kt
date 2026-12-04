package io.github.ra1nify.realos.launcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.ra1nify.realos.service.XposedServiceManager
import io.github.ra1nify.realos.ui.screens.LauncherCategoryPage
import io.github.ra1nify.realos.ui.theme.RealOSTheme

/** Custom combination-group manager. */
class LauncherCategoryPageActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val request = intent.getStringExtra(LauncherCategoryContract.EXTRA_REQUEST)
        if (request != null) {
            setTheme(android.R.style.Theme_Translucent_NoTitleBar)
        }
        super.onCreate(savedInstanceState)
        XposedServiceManager.initialize(this)
        if (request != null) {
            applySilentRequest(request)
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            RealOSTheme {
                LauncherCategoryPage(
                    onBack = { finish() },
                    initialSelectedKeys = intent.getStringArrayListExtra(
                        LauncherCategoryContract.EXTRA_SELECTED_APPS
                    )?.toSet().orEmpty(),
                    startWithNewGroup = intent.getBooleanExtra(
                        LauncherCategoryContract.EXTRA_ADD_GROUP,
                        false
                    ),
                    initialGroupId = intent.getStringExtra(
                        LauncherCategoryContract.EXTRA_GROUP_ID
                    ),
                )
            }
        }
    }

    private fun applySilentRequest(request: String) {
        val config = LauncherConfig.categoryConfigForUi(this)
        val next = when (request) {
            LauncherCategoryContract.REQUEST_RENAME -> {
                val groupId = intent.getStringExtra(LauncherCategoryContract.EXTRA_GROUP_ID) ?: return
                val name = intent.getStringExtra(LauncherCategoryContract.EXTRA_GROUP_NAME)
                    ?.trim()
                    ?.take(LauncherCategoryConfig.MAX_NAME_LENGTH)
                    ?: return
                if (groupId.startsWith(LauncherCategoryConfig.GROUP_PREFIX)) {
                    config.copy(
                        groups = config.groups.map {
                            if (it.id == groupId) it.copy(name = name) else it
                        }
                    )
                } else {
                    if (name.isEmpty()) return
                    val stockName = intent.getStringExtra(LauncherCategoryContract.EXTRA_STOCK_NAME)
                        ?.trim()
                        ?.take(LauncherCategoryConfig.MAX_NAME_LENGTH)
                        .orEmpty()
                    val nextStockNames = if (stockName.isNotEmpty() && !config.stockGroupNames.containsKey(groupId)) {
                        config.stockGroupNames + (groupId to stockName)
                    } else {
                        config.stockGroupNames
                    }
                    config.copy(
                        groupTitleOverrides = config.groupTitleOverrides + (groupId to name),
                        stockGroupNames = nextStockNames,
                    )
                }
            }
            LauncherCategoryContract.REQUEST_RESIZE_GROUP -> {
                val groupId = intent.getStringExtra(LauncherCategoryContract.EXTRA_GROUP_ID)
                    ?.takeIf { it.isNotBlank() } ?: return
                val spanX = intent.getIntExtra(
                    LauncherCategoryContract.EXTRA_SPAN_X,
                    LauncherCategoryConfig.DEFAULT_GROUP_SPAN,
                ).coerceIn(LauncherCategoryConfig.MIN_GROUP_SPAN, LauncherCategoryConfig.MAX_GROUP_SPAN)
                val spanY = intent.getIntExtra(
                    LauncherCategoryContract.EXTRA_SPAN_Y,
                    LauncherCategoryConfig.DEFAULT_GROUP_SPAN,
                ).coerceIn(LauncherCategoryConfig.MIN_GROUP_SPAN, LauncherCategoryConfig.MAX_GROUP_SPAN)
                if (groupId.startsWith(LauncherCategoryConfig.GROUP_PREFIX)) {
                    config.copy(
                        groups = config.groups.map {
                            if (it.id == groupId) it.copy(spanX = spanX, spanY = spanY) else it
                        }
                    )
                } else {
                    val nextSpans = if (spanX == LauncherCategoryConfig.DEFAULT_GROUP_SPAN &&
                        spanY == LauncherCategoryConfig.DEFAULT_GROUP_SPAN
                    ) {
                        config.groupSpans - groupId
                    } else {
                        config.groupSpans + (groupId to "${spanX}x${spanY}")
                    }
                    config.copy(groupSpans = nextSpans)
                }
            }
            LauncherCategoryContract.REQUEST_RESTORE_NAME -> {
                val groupId = intent.getStringExtra(LauncherCategoryContract.EXTRA_GROUP_ID) ?: return
                config.copy(
                    groupTitleOverrides = config.groupTitleOverrides - groupId,
                )
            }
            LauncherCategoryContract.REQUEST_DELETE -> {
                val groupId = intent.getStringExtra(LauncherCategoryContract.EXTRA_GROUP_ID) ?: return
                config.copy(
                    groups = config.groups.filterNot { it.id == groupId },
                )
            }
            LauncherCategoryContract.REQUEST_HIDE_GROUP -> {
                val groupId = intent.getStringExtra(LauncherCategoryContract.EXTRA_GROUP_ID) ?: return
                val groupName = intent.getStringExtra(LauncherCategoryContract.EXTRA_GROUP_NAME)
                    ?.trim()
                    ?.take(LauncherCategoryConfig.MAX_NAME_LENGTH)
                    .orEmpty()
                val nextNames = if (groupName.isNotEmpty()) {
                    config.hiddenGroupNames + (groupId to groupName)
                } else {
                    config.hiddenGroupNames
                }
                config.copy(
                    hiddenGroups = config.hiddenGroups + groupId,
                    hiddenGroupNames = nextNames,
                )
            }
            LauncherCategoryContract.REQUEST_MOVE_APP_TO_GROUP -> {
                val appKey = intent.getStringExtra(LauncherCategoryContract.EXTRA_APP_KEY)
                    ?.takeIf { it.isNotBlank() } ?: return
                val targetGroupId = intent.getStringExtra(LauncherCategoryContract.EXTRA_GROUP_ID)
                    .orEmpty()
                val nextGroups = config.groups.map { group ->
                    if (targetGroupId.startsWith(LauncherCategoryConfig.GROUP_PREFIX) &&
                        group.id == targetGroupId
                    ) {
                        group.copy(members = group.members + appKey)
                    } else {
                        group.copy(members = group.members - appKey)
                    }
                }
                config.copy(groups = nextGroups)
            }
            LauncherCategoryContract.REQUEST_REMOVE_WIDGET -> {
                val key = intent.getStringExtra(LauncherCategoryContract.EXTRA_WIDGET_KEY) ?: return
                config.copy(
                    widgets = config.widgets.filterNot { it == key }.toCollection(LinkedHashSet()),
                    widgetSpans = config.widgetSpans.filterKeys { it != key },
                )
            }
            LauncherCategoryContract.REQUEST_RESIZE_WIDGET -> {
                val key = intent.getStringExtra(LauncherCategoryContract.EXTRA_WIDGET_KEY) ?: return
                val span = intent.getStringExtra(LauncherCategoryContract.EXTRA_WIDGET_SPAN)
                    ?.takeIf { LauncherCategoryConfig.parseSpan(it) != null } ?: return
                config.copy(widgetSpans = config.widgetSpans + (key to span))
            }
            LauncherCategoryContract.REQUEST_REORDER_WIDGETS -> {
                val order = intent.getStringArrayListExtra(LauncherCategoryContract.EXTRA_WIDGET_ORDER)
                    ?: return
                val orderedWidgets = LinkedHashSet<String>()
                order.forEach { key ->
                    if (key in config.widgets) orderedWidgets.add(key)
                }
                orderedWidgets.addAll(config.widgets)
                config.copy(widgets = orderedWidgets)
            }
            else -> return
        }
        LauncherConfig.writeCategoryConfig(this, next)
    }
}
