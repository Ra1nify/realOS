package io.github.ra1nify.realos.launcher

import io.github.ra1nify.realos.BuildConfig

/** Shared entry points between the launcher hook and the realOS group form. */
object LauncherCategoryContract {
    const val ACTION_MANAGE_GROUPS = "${BuildConfig.APPLICATION_ID}.action.LAUNCHER_CATEGORY_GROUPS"
    const val EXTRA_SELECTED_APPS = "launcher_category_selected_apps"
    const val EXTRA_ADD_GROUP = "launcher_category_add_group"
    const val EXTRA_REQUEST = "launcher_category_request"
    const val EXTRA_GROUP_ID = "launcher_category_group_id"
    const val EXTRA_GROUP_NAME = "launcher_category_group_name"
    const val EXTRA_STOCK_NAME = "launcher_category_stock_name"
    const val EXTRA_APP_KEY = "launcher_category_app_key"
    const val EXTRA_WIDGET_ORDER = "launcher_category_widget_order"
    const val EXTRA_LAYOUT_ORDER = "launcher_category_layout_order"
    const val EXTRA_LAYOUT_POSITIONS = "launcher_category_layout_positions"
    const val EXTRA_WIDGET_KEY = "launcher_category_widget_key"
    const val EXTRA_WIDGET_SPAN = "launcher_category_widget_span"
    const val EXTRA_SPAN_X = "launcher_category_span_x"
    const val EXTRA_SPAN_Y = "launcher_category_span_y"
    const val WIDGET_ROW_PREFIX = "realos_widgets_"
    const val REQUEST_RENAME = "rename_group"
    const val REQUEST_RESIZE_GROUP = "resize_group"
    const val REQUEST_RESTORE_NAME = "restore_group_name"
    const val REQUEST_DELETE = "delete_group"
    const val REQUEST_HIDE_GROUP = "hide_group"
    const val REQUEST_MOVE_APP_TO_GROUP = "move_app_to_group"
    const val REQUEST_REORDER_WIDGETS = "reorder_widgets"
    const val REQUEST_REORDER_ITEMS = "reorder_items"
    const val REQUEST_REMOVE_WIDGET = "remove_widget"
    const val REQUEST_RESIZE_WIDGET = "resize_widget"
}
