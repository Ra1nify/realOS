package io.github.ra1nify.realos.xposed.hooks.launcher

import kotlin.math.abs

/**
 * Pure-Kotlin 2D free-placement grid layout engine and push-away drag solver for the combination
 * drawer page.
 *
 * Items with persisted `(col, row)` coordinates stay where the user placed them (supporting
 * arbitrary whitespace and staggered non-aligned waterfall layouts); colliding or newly added
 * items resolve cleanly to the nearest unoccupied slot without overlap.
 */
internal object LauncherCategory2DLayoutEngine {

    const val DEFAULT_COLUMNS = 4
    const val MIN_SPAN = 1
    const val MAX_SPAN = 4

    data class GridPos(
        val col: Int,
        val row: Int,
    )

    data class ItemSpec(
        val adapterPosition: Int,
        val key: String,
        val isGridCard: Boolean,
        val spanX: Int = 2,
        val spanY: Int = 2,
        val fullWidthHeightPx: Int = 0,
        val preferredPos: GridPos? = null,
    )

    data class PlacedItem(
        val adapterPosition: Int,
        val key: String,
        val isGridCard: Boolean,
        val col: Int,
        val row: Int,
        val spanX: Int,
        val spanY: Int,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    ) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2
    }

    data class GridConfig(
        val columns: Int = DEFAULT_COLUMNS,
        val contentLeft: Int,
        val contentWidth: Int,
        val topOffset: Int = 0,
        val unitHeightPx: Int,
        val horizontalGapPx: Int = 0,
        val verticalGapPx: Int = 0,
        val sectionGapPx: Int = 0,
    )

    data class LayoutResult(
        val placements: List<PlacedItem>,
        val totalHeightPx: Int,
    ) {
        private val byPosition: Map<Int, PlacedItem> by lazy(LazyThreadSafetyMode.NONE) {
            placements.associateBy { it.adapterPosition }
        }

        private val byKey: Map<String, PlacedItem> by lazy(LazyThreadSafetyMode.NONE) {
            placements.associateBy { it.key }
        }

        fun findByPosition(position: Int): PlacedItem? = byPosition[position]

        fun findByKey(key: String): PlacedItem? = byKey[key]
    }

    data class FreeDragResult(
        val positions: Map<String, GridPos>,
        val orderedKeys: List<String>,
    )

    /**
     * Merges a persisted unified order list with the currently active widgets and category groups.
     *
     * Existing order is preserved for surviving IDs; newly added widgets precede newly appeared
     * categories when no saved position exists.
     */
    fun mergeLayoutOrder(
        savedOrder: List<String>,
        widgetRowIds: List<String>,
        categoryIds: List<String>,
    ): List<String> {
        val present = LinkedHashSet<String>(widgetRowIds.size + categoryIds.size).apply {
            addAll(widgetRowIds)
            addAll(categoryIds)
        }
        val emitted = LinkedHashSet<String>(present.size)
        val merged = ArrayList<String>(present.size)

        savedOrder.forEach { id ->
            if (id in present && emitted.add(id)) {
                merged += id
            }
        }
        widgetRowIds.forEach { id ->
            if (emitted.add(id)) {
                merged += id
            }
        }
        categoryIds.forEach { id ->
            if (emitted.add(id)) {
                merged += id
            }
        }
        return merged
    }

    fun computeLayout(
        items: List<ItemSpec>,
        config: GridConfig,
    ): LayoutResult {
        if (items.isEmpty()) {
            return LayoutResult(emptyList(), config.topOffset)
        }
        val cols = config.columns.coerceAtLeast(1)
        val placements = ArrayList<PlacedItem>(items.size)
        var cursorY = config.topOffset
        var index = 0

        while (index < items.size) {
            val item = items[index]
            if (!item.isGridCard) {
                val height = item.fullWidthHeightPx.coerceAtLeast(0)
                placements += PlacedItem(
                    adapterPosition = item.adapterPosition,
                    key = item.key,
                    isGridCard = false,
                    col = 0,
                    row = 0,
                    spanX = cols,
                    spanY = 1,
                    left = config.contentLeft,
                    top = cursorY,
                    right = config.contentLeft + config.contentWidth,
                    bottom = cursorY + height,
                )
                cursorY += height
                index++
                continue
            }

            val runStart = index
            while (index < items.size && items[index].isGridCard) {
                index++
            }
            cursorY = packGridSection(
                items = items.subList(runStart, index),
                config = config,
                cols = cols,
                sectionTopY = cursorY,
                out = placements,
            )
            if (index < items.size && config.sectionGapPx > 0) {
                cursorY += config.sectionGapPx
            }
        }

        return LayoutResult(placements, cursorY)
    }

    private fun packGridSection(
        items: List<ItemSpec>,
        config: GridConfig,
        cols: Int,
        sectionTopY: Int,
        out: MutableList<PlacedItem>,
    ): Int {
        val occupancy = ArrayList<BooleanArray>()
        var maxRowUsed = 0
        val unitH = config.unitHeightPx.coerceAtLeast(1)
        val gapX = config.horizontalGapPx.coerceAtLeast(0)
        val gapY = config.verticalGapPx.coerceAtLeast(0)
        val contentWidth = config.contentWidth.coerceAtLeast(cols)

        val resolvedCoords = HashMap<Int, GridPos>(items.size)

        // Phase 1: honor explicitly placed items so user whitespace and staggered layouts persist.
        items.forEach { item ->
            val pref = item.preferredPos ?: return@forEach
            val sx = item.spanX.coerceIn(MIN_SPAN, cols)
            val sy = item.spanY.coerceIn(MIN_SPAN, MAX_SPAN)
            val clampedCol = pref.col.coerceIn(0, cols - sx)
            val clampedRow = pref.row.coerceAtLeast(0)
            val (col, row) = if (canPlaceAt(occupancy, cols, clampedCol, clampedRow, sx, sy)) {
                markCells(occupancy, cols, clampedCol, clampedRow, sx, sy)
                clampedCol to clampedRow
            } else {
                findAndMarkNearestSlot(occupancy, cols, sx, sy, clampedCol, clampedRow)
            }
            resolvedCoords[item.adapterPosition] = GridPos(col, row)
            val endRow = row + sy
            if (endRow > maxRowUsed) maxRowUsed = endRow
        }

        // Phase 2: pack unplaced items into the first available slot.
        items.forEach { item ->
            if (item.preferredPos != null) return@forEach
            val sx = item.spanX.coerceIn(MIN_SPAN, cols)
            val sy = item.spanY.coerceIn(MIN_SPAN, MAX_SPAN)
            val (col, row) = findAndMarkFirstSlot(occupancy, cols, sx, sy)
            resolvedCoords[item.adapterPosition] = GridPos(col, row)
            val endRow = row + sy
            if (endRow > maxRowUsed) maxRowUsed = endRow
        }

        val (collapsedCoords, collapsedMaxRow) = collapseEmptyRows(resolvedCoords, occupancy, maxRowUsed)

        items.forEach { item ->
            val sx = item.spanX.coerceIn(MIN_SPAN, cols)
            val sy = item.spanY.coerceIn(MIN_SPAN, MAX_SPAN)
            val pos = collapsedCoords[item.adapterPosition] ?: GridPos(0, 0)

            val left = columnLeft(config.contentLeft, contentWidth, gapX, cols, pos.col)
            val right = columnRight(config.contentLeft, contentWidth, gapX, cols, pos.col + sx)
            val top = sectionTopY + pos.row * (unitH + gapY)
            val bottom = top + sy * unitH + (sy - 1) * gapY

            out += PlacedItem(
                adapterPosition = item.adapterPosition,
                key = item.key,
                isGridCard = true,
                col = pos.col,
                row = pos.row,
                spanX = sx,
                spanY = sy,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
            )
        }

        if (collapsedMaxRow == 0) return sectionTopY
        return sectionTopY + collapsedMaxRow * unitH + (collapsedMaxRow - 1) * gapY
    }

    /**
     * Places [draggedKey] directly at ([targetCol], [targetRow]) on the free grid.
     *
     * Non-overlapping cards keep their exact coordinates; only cards intersecting the dragged
     * footprint (or displaced by a pushed neighbor) move to the nearest free slot.
     */
    fun computeFreeDragLayout(
        currentPlacements: List<PlacedItem>,
        draggedKey: String,
        targetCol: Int,
        targetRow: Int,
        columns: Int = DEFAULT_COLUMNS,
    ): FreeDragResult? {
        val gridCards = currentPlacements.filter { it.isGridCard }
        val dragged = gridCards.firstOrNull { it.key == draggedKey } ?: return null
        val cols = columns.coerceAtLeast(1)
        val draggedSx = dragged.spanX.coerceIn(MIN_SPAN, cols)
        val draggedSy = dragged.spanY.coerceIn(MIN_SPAN, MAX_SPAN)
        val destCol = targetCol.coerceIn(0, cols - draggedSx)
        val destRow = targetRow.coerceAtLeast(0)

        val occupancy = ArrayList<BooleanArray>()
        markCells(occupancy, cols, destCol, destRow, draggedSx, draggedSy)

        val nextPositions = LinkedHashMap<String, GridPos>(gridCards.size)
        nextPositions[draggedKey] = GridPos(destCol, destRow)

        val others = gridCards
            .filter { it.key != draggedKey }
            .sortedWith(compareBy<PlacedItem> { it.row }.thenBy { it.col })

        val colliding = ArrayList<PlacedItem>()
        others.forEach { card ->
            val sx = card.spanX.coerceIn(MIN_SPAN, cols)
            val sy = card.spanY.coerceIn(MIN_SPAN, MAX_SPAN)
            val c = card.col.coerceIn(0, cols - sx)
            val r = card.row.coerceAtLeast(0)
            if (canPlaceAt(occupancy, cols, c, r, sx, sy)) {
                markCells(occupancy, cols, c, r, sx, sy)
                nextPositions[card.key] = GridPos(c, r)
            } else {
                colliding += card
            }
        }

        colliding.forEach { card ->
            val sx = card.spanX.coerceIn(MIN_SPAN, cols)
            val sy = card.spanY.coerceIn(MIN_SPAN, MAX_SPAN)
            val prefCol = card.col.coerceIn(0, cols - sx)
            val prefRow = card.row.coerceAtLeast(0)
            val (col, row) = findAndMarkNearestSlot(occupancy, cols, sx, sy, prefCol, prefRow)
            nextPositions[card.key] = GridPos(col, row)
        }

        val (collapsedPositions, _) = collapseEmptyRows(nextPositions, occupancy, occupancy.size)

        val orderedKeys = collapsedPositions.entries
            .sortedWith(compareBy<Map.Entry<String, GridPos>> { it.value.row }.thenBy { it.value.col })
            .map { it.key }

        return FreeDragResult(
            positions = collapsedPositions,
            orderedKeys = orderedKeys,
        )
    }

    /**
     * Collapses any completely empty row upward while preserving partial-row gaps (such as
     * I-beam / staggered layouts) and multi-row spans.
     */
    private fun <K> collapseEmptyRows(
        coords: Map<K, GridPos>,
        occupancy: List<BooleanArray>,
        maxRowUsed: Int,
    ): Pair<Map<K, GridPos>, Int> {
        val rowCount = minOf(maxRowUsed, occupancy.size)
        if (rowCount <= 0) return coords to 0
        val shiftUp = IntArray(rowCount)
        var emptyCount = 0
        for (r in 0 until rowCount) {
            val occupied = occupancy[r].any { it }
            shiftUp[r] = emptyCount
            if (!occupied) {
                emptyCount++
            }
        }
        if (emptyCount == 0) return coords to maxRowUsed
        val out = LinkedHashMap<K, GridPos>(coords.size)
        coords.forEach { (key, pos) ->
            val shift = if (pos.row in 0 until rowCount) shiftUp[pos.row] else emptyCount
            out[key] = GridPos(pos.col, (pos.row - shift).coerceAtLeast(0))
        }
        return out to (maxRowUsed - emptyCount).coerceAtLeast(0)
    }

    private fun columnLeft(
        contentLeft: Int,
        contentWidth: Int,
        gapX: Int,
        cols: Int,
        col: Int,
    ): Int = contentLeft + ((contentWidth + gapX) * col) / cols

    private fun columnRight(
        contentLeft: Int,
        contentWidth: Int,
        gapX: Int,
        cols: Int,
        endCol: Int,
    ): Int = contentLeft + ((contentWidth + gapX) * endCol) / cols - gapX

    private fun canPlaceAt(
        occupancy: List<BooleanArray>,
        cols: Int,
        col: Int,
        row: Int,
        spanX: Int,
        spanY: Int,
    ): Boolean {
        if (col < 0 || row < 0 || col + spanX > cols) return false
        for (r in row until row + spanY) {
            if (r >= occupancy.size) continue
            val rowCells = occupancy[r]
            for (c in col until col + spanX) {
                if (rowCells[c]) return false
            }
        }
        return true
    }

    private fun markCells(
        occupancy: MutableList<BooleanArray>,
        cols: Int,
        col: Int,
        row: Int,
        spanX: Int,
        spanY: Int,
    ) {
        ensureRows(occupancy, cols, row + spanY)
        for (r in row until row + spanY) {
            for (c in col until col + spanX) {
                occupancy[r][c] = true
            }
        }
    }

    private fun findAndMarkFirstSlot(
        occupancy: MutableList<BooleanArray>,
        cols: Int,
        spanX: Int,
        spanY: Int,
    ): Pair<Int, Int> {
        var row = 0
        while (true) {
            for (col in 0..(cols - spanX)) {
                if (canPlaceAt(occupancy, cols, col, row, spanX, spanY)) {
                    markCells(occupancy, cols, col, row, spanX, spanY)
                    return col to row
                }
            }
            row++
        }
    }

    private fun findAndMarkNearestSlot(
        occupancy: MutableList<BooleanArray>,
        cols: Int,
        spanX: Int,
        spanY: Int,
        prefCol: Int,
        prefRow: Int,
    ): Pair<Int, Int> {
        val searchLimitRow = maxOf(occupancy.size + spanY + 1, prefRow + spanY + 2)
        var bestCol = 0
        var bestRow = searchLimitRow
        var bestScore = Int.MAX_VALUE

        for (r in 0..searchLimitRow) {
            for (c in 0..(cols - spanX)) {
                if (!canPlaceAt(occupancy, cols, c, r, spanX, spanY)) continue
                val dy = r - prefRow
                val dx = abs(c - prefCol)
                // Prefer nearby slots and slightly favor pushing downward over jumping upward.
                val upwardPenalty = if (dy < 0) 2 else 0
                val score = abs(dy) * 10 + dx * 4 + upwardPenalty
                if (score < bestScore) {
                    bestScore = score
                    bestCol = c
                    bestRow = r
                }
            }
        }
        markCells(occupancy, cols, bestCol, bestRow, spanX, spanY)
        return bestCol to bestRow
    }

    private fun ensureRows(
        occupancy: MutableList<BooleanArray>,
        cols: Int,
        requiredRows: Int,
    ) {
        while (occupancy.size < requiredRows) {
            occupancy += BooleanArray(cols)
        }
    }
}
