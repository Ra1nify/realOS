package io.github.ra1nify.realos.launcher

import android.content.ComponentName
import android.os.UserHandle
import io.github.ra1nify.realos.util.RealOSLog as Log
import org.json.JSONArray
import org.json.JSONObject

/** One user-defined group in the launcher combination mode. */
data class LauncherCategoryGroup(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val order: Int = 0,
    val members: Set<String> = emptySet(),
    val spanX: Int = LauncherCategoryConfig.DEFAULT_GROUP_SPAN,
    val spanY: Int = LauncherCategoryConfig.DEFAULT_GROUP_SPAN,
)

/** Persisted combination-mode settings shared by the app UI and launcher hook. */
data class LauncherCategoryConfig(
    val recentInstallEnabled: Boolean = true,
    val groups: List<LauncherCategoryGroup> = emptyList(),
    val widgets: Set<String> = emptySet(),
    val widgetSpans: Map<String, String> = emptyMap(),
    val hiddenGroups: Set<String> = emptySet(),
    val hiddenGroupNames: Map<String, String> = emptyMap(),
    val groupTitleOverrides: Map<String, String> = emptyMap(),
    val stockGroupNames: Map<String, String> = emptyMap(),
    val groupSpans: Map<String, String> = emptyMap(),
    val layoutOrder: List<String> = emptyList(),
    val layoutPositions: Map<String, String> = emptyMap(),
) {
    fun toJson(): String = JSONObject().apply {
        put(KEY_RECENT, recentInstallEnabled)
        put(KEY_WIDGETS, JSONArray(widgets))
        put(KEY_HIDDEN_GROUPS, JSONArray(hiddenGroups))
        put(KEY_LAYOUT_ORDER, JSONArray(layoutOrder))
        put(
            KEY_LAYOUT_POSITIONS,
            JSONObject().apply {
                layoutPositions.forEach { (key, pos) ->
                    if (key.isNotBlank() && parseGridPosition(pos) != null) put(key, pos)
                }
            },
        )
        putStringMap(this, KEY_HIDDEN_GROUP_NAMES, hiddenGroupNames)
        putStringMap(this, KEY_GROUP_TITLE_OVERRIDES, groupTitleOverrides)
        putStringMap(this, KEY_STOCK_GROUP_NAMES, stockGroupNames)
        put(
            KEY_GROUP_SPANS,
            JSONObject().apply {
                groupSpans.forEach { (key, span) ->
                    if (key.isNotBlank() && parseGroupSpan(span) != null) put(key, span)
                }
            },
        )
        put(
            KEY_WIDGET_SPANS,
            JSONObject().apply {
                widgetSpans.forEach { (key, span) ->
                    if (key.isNotBlank() && parseSpan(span) != null) put(key, span)
                }
            },
        )
        put(
            KEY_GROUPS,
            JSONArray().apply {
                groups.forEach { group ->
                    put(
                        JSONObject().apply {
                            put(KEY_ID, group.id)
                            put(KEY_NAME, group.name)
                            put(KEY_ENABLED, group.enabled)
                            put(KEY_ORDER, group.order)
                            put(KEY_MEMBERS, JSONArray(group.members))
                            put(KEY_SPAN_X, group.spanX.coerceIn(MIN_GROUP_SPAN, MAX_GROUP_SPAN))
                            put(KEY_SPAN_Y, group.spanY.coerceIn(MIN_GROUP_SPAN, MAX_GROUP_SPAN))
                        }
                    )
                }
            },
        )
    }.toString()

    companion object {
        private const val TAG = "RealOS-LauncherCategoryConfig"
        private const val KEY_RECENT = "recent_install"
        private const val KEY_GROUPS = "groups"
        private const val KEY_WIDGETS = "widgets"
        private const val KEY_HIDDEN_GROUPS = "hidden_groups"
        private const val KEY_HIDDEN_GROUP_NAMES = "hidden_group_names"
        private const val KEY_GROUP_TITLE_OVERRIDES = "group_title_overrides"
        private const val KEY_STOCK_GROUP_NAMES = "stock_group_names"
        private const val KEY_GROUP_SPANS = "group_spans"
        private const val KEY_WIDGET_SPANS = "widget_spans"
        private const val KEY_LAYOUT_ORDER = "layout_order"
        private const val KEY_LAYOUT_POSITIONS = "layout_positions"
        private const val KEY_ID = "id"
        private const val KEY_NAME = "name"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_ORDER = "order"
        private const val KEY_MEMBERS = "members"
        private const val KEY_SPAN_X = "span_x"
        private const val KEY_SPAN_Y = "span_y"

        const val GROUP_PREFIX = "realos_group_"
        const val MIN_GROUP_SPAN = 1
        const val MAX_GROUP_SPAN = 4
        const val DEFAULT_GROUP_SPAN = 2
        const val MAX_GROUPS = 32
        const val MAX_NAME_LENGTH = 40
        const val MAX_MEMBERS = 2_000
        const val MAX_WIDGETS = 32
        const val MAX_LAYOUT_ITEMS = 96

        fun parseSpan(raw: String?): Pair<Int, Int>? = parseGroupSpan(raw)

        fun parseGroupSpan(raw: String?): Pair<Int, Int>? {
            if (raw.isNullOrBlank()) return null
            val parts = raw.split('x')
            if (parts.size != 2) return null
            val spanX = parts[0].toIntOrNull() ?: return null
            val spanY = parts[1].toIntOrNull() ?: return null
            if (spanX !in MIN_GROUP_SPAN..MAX_GROUP_SPAN ||
                spanY !in MIN_GROUP_SPAN..MAX_GROUP_SPAN
            ) {
                return null
            }
            return spanX to spanY
        }

        fun parseGridPosition(raw: String?): Pair<Int, Int>? {
            if (raw.isNullOrBlank()) return null
            val parts = raw.split(',')
            if (parts.size != 2) return null
            val col = parts[0].trim().toIntOrNull() ?: return null
            val row = parts[1].trim().toIntOrNull() ?: return null
            if (col !in 0 until MAX_GROUP_SPAN || row !in 0..255) return null
            return col to row
        }

        fun encodeGridPosition(col: Int, row: Int): String =
            "${col.coerceIn(0, MAX_GROUP_SPAN - 1)},${row.coerceIn(0, 255)}"

        private fun putStringMap(target: JSONObject, key: String, map: Map<String, String>) {
            target.put(
                key,
                JSONObject().apply {
                    map.forEach { (k, v) ->
                        if (k.isNotBlank() && v.isNotBlank()) put(k, v)
                    }
                },
            )
        }

        private fun readStringMap(
            parent: JSONObject,
            key: String,
            maxSize: Int = MAX_GROUPS,
            maxValueLen: Int = Int.MAX_VALUE,
        ): Map<String, String> {
            val obj = parent.optJSONObject(key) ?: return emptyMap()
            val result = LinkedHashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext() && result.size < maxSize) {
                val k = keys.next()
                val v = obj.optString(k).trim().take(maxValueLen)
                if (k.isNotBlank() && v.isNotEmpty()) {
                    result[k] = v
                }
            }
            return result
        }

        fun fromJson(raw: String?): LauncherCategoryConfig {
            if (raw.isNullOrBlank()) return LauncherCategoryConfig()
            return runCatching {
                val json = JSONObject(raw)
                val groupsJson = json.optJSONArray(KEY_GROUPS) ?: JSONArray()
                val widgetsJson = json.optJSONArray(KEY_WIDGETS) ?: JSONArray()
                val hiddenJson = json.optJSONArray(KEY_HIDDEN_GROUPS) ?: JSONArray()
                val spansJson = json.optJSONObject(KEY_WIDGET_SPANS)
                val widgets = LinkedHashSet<String>()
                for (index in 0 until minOf(widgetsJson.length(), MAX_WIDGETS)) {
                    widgetsJson.optString(index).takeIf { it.isNotBlank() }?.let(widgets::add)
                }
                val hiddenGroups = LinkedHashSet<String>()
                for (index in 0 until minOf(hiddenJson.length(), MAX_GROUPS)) {
                    hiddenJson.optString(index).takeIf { it.isNotBlank() }?.let(hiddenGroups::add)
                }
                val hiddenGroupNames = readStringMap(json, KEY_HIDDEN_GROUP_NAMES)
                val groupTitleOverrides = readStringMap(
                    json,
                    KEY_GROUP_TITLE_OVERRIDES,
                    maxValueLen = MAX_NAME_LENGTH,
                )
                val stockGroupNames = readStringMap(json, KEY_STOCK_GROUP_NAMES)
                val groupSpansJson = json.optJSONObject(KEY_GROUP_SPANS)
                val groupSpans = LinkedHashMap<String, String>()
                if (groupSpansJson != null) {
                    val keys = groupSpansJson.keys()
                    while (keys.hasNext() && groupSpans.size < MAX_GROUPS * 2) {
                        val key = keys.next()
                        val value = groupSpansJson.optString(key)
                        if (key.isNotBlank() && parseGroupSpan(value) != null) {
                            groupSpans[key] = value
                        }
                    }
                }
                val widgetSpans = LinkedHashMap<String, String>()
                if (spansJson != null) {
                    val keys = spansJson.keys()
                    while (keys.hasNext() && widgetSpans.size < MAX_WIDGETS) {
                        val key = keys.next()
                        val value = spansJson.optString(key)
                        if (key.isNotBlank() && parseSpan(value) != null) {
                            widgetSpans[key] = value
                        }
                    }
                }
                val seen = HashSet<String>()
                val groups = ArrayList<LauncherCategoryGroup>()
                for (index in 0 until minOf(groupsJson.length(), MAX_GROUPS)) {
                    val item = groupsJson.optJSONObject(index) ?: continue
                    val id = item.optString(KEY_ID).takeIf {
                        it.startsWith(GROUP_PREFIX) && it.length > GROUP_PREFIX.length
                    } ?: continue
                    if (!seen.add(id)) continue
                    val name = item.optString(KEY_NAME).trim().take(MAX_NAME_LENGTH)
                    val membersJson = item.optJSONArray(KEY_MEMBERS) ?: JSONArray()
                    val members = LinkedHashSet<String>()
                    for (memberIndex in 0 until minOf(membersJson.length(), MAX_MEMBERS)) {
                        membersJson.optString(memberIndex).takeIf { it.isNotBlank() }?.let(members::add)
                    }
                    groups += LauncherCategoryGroup(
                        id = id,
                        name = name,
                        enabled = item.optBoolean(KEY_ENABLED, true),
                        order = item.optInt(KEY_ORDER, index).coerceIn(0, MAX_GROUPS - 1),
                        members = members,
                        spanX = item.optInt(KEY_SPAN_X, DEFAULT_GROUP_SPAN)
                            .coerceIn(MIN_GROUP_SPAN, MAX_GROUP_SPAN),
                        spanY = item.optInt(KEY_SPAN_Y, DEFAULT_GROUP_SPAN)
                            .coerceIn(MIN_GROUP_SPAN, MAX_GROUP_SPAN),
                    )
                }
                val layoutOrderJson = json.optJSONArray(KEY_LAYOUT_ORDER) ?: JSONArray()
                val layoutOrderSeen = LinkedHashSet<String>()
                for (index in 0 until minOf(layoutOrderJson.length(), MAX_LAYOUT_ITEMS)) {
                    layoutOrderJson.optString(index).trim()
                        .takeIf { it.isNotEmpty() }
                        ?.let(layoutOrderSeen::add)
                }
                val layoutPositionsJson = json.optJSONObject(KEY_LAYOUT_POSITIONS)
                val layoutPositions = LinkedHashMap<String, String>()
                if (layoutPositionsJson != null) {
                    val keys = layoutPositionsJson.keys()
                    while (keys.hasNext() && layoutPositions.size < MAX_LAYOUT_ITEMS) {
                        val key = keys.next()
                        val value = layoutPositionsJson.optString(key)
                        if (key.isNotBlank() && parseGridPosition(value) != null) {
                            layoutPositions[key] = value
                        }
                    }
                }
                LauncherCategoryConfig(
                    recentInstallEnabled = json.optBoolean(KEY_RECENT, true),
                    groups = groups.sortedBy { it.order },
                    widgets = widgets,
                    widgetSpans = widgetSpans,
                    hiddenGroups = hiddenGroups,
                    hiddenGroupNames = hiddenGroupNames,
                    groupTitleOverrides = groupTitleOverrides,
                    stockGroupNames = stockGroupNames,
                    groupSpans = groupSpans,
                    layoutOrder = layoutOrderSeen.toList(),
                    layoutPositions = layoutPositions,
                )
            }.onFailure {
                Log.w(TAG, "Failed to parse combination-mode config; using defaults", it)
            }.getOrDefault(LauncherCategoryConfig())
        }
    }
}

object LauncherCategoryKeys {

    /** Component identity plus Android user identity. */
    fun appKey(component: ComponentName?, user: UserHandle?): String? {
        val componentName = component?.flattenToString() ?: return null
        val userKey = user?.toString() ?: return null
        return "$componentName@$userKey"
    }
}
