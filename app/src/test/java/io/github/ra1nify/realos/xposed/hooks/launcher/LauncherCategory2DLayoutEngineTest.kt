package io.github.ra1nify.realos.xposed.hooks.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherCategory2DLayoutEngineTest {

    @Test
    fun mergeLayoutOrder_preservesExistingAndPlacesNewWidgetsBeforeCategories() {
        val merged = LauncherCategory2DLayoutEngine.mergeLayoutOrder(
            savedOrder = listOf("cat_social", "realos_widgets_w1", "deleted_group"),
            widgetRowIds = listOf("realos_widgets_w1", "realos_widgets_w2"),
            categoryIds = listOf("cat_social", "cat_tools"),
        )
        assertEquals(
            listOf("cat_social", "realos_widgets_w1", "realos_widgets_w2", "cat_tools"),
            merged,
        )
    }

    @Test
    fun computeLayout_packsTwo2x1ItemsBeside2x2WithoutRowGap() {
        val config = LauncherCategory2DLayoutEngine.GridConfig(
            columns = 4,
            contentLeft = 20,
            contentWidth = 1000,
            topOffset = 0,
            unitHeightPx = 200,
            horizontalGapPx = 0,
            verticalGapPx = 0,
        )
        val result = LauncherCategory2DLayoutEngine.computeLayout(
            items = listOf(
                LauncherCategory2DLayoutEngine.ItemSpec(0, "header", isGridCard = false, fullWidthHeightPx = 80),
                LauncherCategory2DLayoutEngine.ItemSpec(1, "big_2x2", isGridCard = true, spanX = 2, spanY = 2),
                LauncherCategory2DLayoutEngine.ItemSpec(2, "top_2x1", isGridCard = true, spanX = 2, spanY = 1),
                LauncherCategory2DLayoutEngine.ItemSpec(3, "bot_2x1", isGridCard = true, spanX = 2, spanY = 1),
                LauncherCategory2DLayoutEngine.ItemSpec(4, "footer", isGridCard = false, fullWidthHeightPx = 60),
            ),
            config = config,
        )

        val big = result.findByKey("big_2x2")!!
        val top = result.findByKey("top_2x1")!!
        val bot = result.findByKey("bot_2x1")!!
        val footer = result.findByKey("footer")!!

        assertEquals(0, big.col)
        assertEquals(0, big.row)
        assertEquals(80, big.top)
        assertEquals(480, big.bottom)

        assertEquals(2, top.col)
        assertEquals(0, top.row)
        assertEquals(80, top.top)
        assertEquals(280, top.bottom)

        assertEquals(2, bot.col)
        assertEquals(1, bot.row)
        assertEquals(280, bot.top)
        assertEquals(480, bot.bottom)

        assertEquals(480, footer.top)
        assertEquals(540, result.totalHeightPx)
    }

    @Test
    fun computeLayout_preservesFreeStaggeredWaterfallPositionsWithGaps() {
        val config = LauncherCategory2DLayoutEngine.GridConfig(
            columns = 4,
            contentLeft = 0,
            contentWidth = 400,
            unitHeightPx = 100,
        )
        val result = LauncherCategory2DLayoutEngine.computeLayout(
            items = listOf(
                LauncherCategory2DLayoutEngine.ItemSpec(
                    0,
                    "right_top",
                    isGridCard = true,
                    spanX = 2,
                    spanY = 1,
                    preferredPos = LauncherCategory2DLayoutEngine.GridPos(2, 0),
                ),
                LauncherCategory2DLayoutEngine.ItemSpec(
                    1,
                    "left_staggered",
                    isGridCard = true,
                    spanX = 2,
                    spanY = 2,
                    preferredPos = LauncherCategory2DLayoutEngine.GridPos(0, 1),
                ),
                LauncherCategory2DLayoutEngine.ItemSpec(
                    2,
                    "bottom_right_1x1",
                    isGridCard = true,
                    spanX = 1,
                    spanY = 1,
                    preferredPos = LauncherCategory2DLayoutEngine.GridPos(3, 2),
                ),
            ),
            config = config,
        )

        val rTop = result.findByKey("right_top")!!
        val lStag = result.findByKey("left_staggered")!!
        val br = result.findByKey("bottom_right_1x1")!!

        assertEquals(2, rTop.col)
        assertEquals(0, rTop.row)
        assertEquals(0, lStag.col)
        assertEquals(1, lStag.row)
        assertEquals(3, br.col)
        assertEquals(2, br.row)
        assertEquals(300, result.totalHeightPx)
    }

    @Test
    fun computeFreeDragLayout_movesDraggedToEmptySlotWithoutDisturbingOthers() {
        val config = LauncherCategory2DLayoutEngine.GridConfig(
            columns = 4,
            contentLeft = 0,
            contentWidth = 400,
            unitHeightPx = 100,
        )
        val initial = LauncherCategory2DLayoutEngine.computeLayout(
            items = listOf(
                LauncherCategory2DLayoutEngine.ItemSpec(0, "a", isGridCard = true, spanX = 2, spanY = 1),
                LauncherCategory2DLayoutEngine.ItemSpec(1, "b", isGridCard = true, spanX = 2, spanY = 1),
            ),
            config = config,
        )

        val dragged = LauncherCategory2DLayoutEngine.computeFreeDragLayout(
            currentPlacements = initial.placements,
            draggedKey = "a",
            targetCol = 1,
            targetRow = 2,
        )
        assertNotNull(dragged)
        // Row 1 had no items, so dragging to row 2 collapses the empty row and aligns upward to row 1.
        assertEquals(LauncherCategory2DLayoutEngine.GridPos(1, 1), dragged!!.positions["a"])
        assertEquals(LauncherCategory2DLayoutEngine.GridPos(2, 0), dragged.positions["b"])
    }

    @Test
    fun computeLayout_allowsIBeamPartialRowsWhileCollapsingEmptyRows() {
        val config = LauncherCategory2DLayoutEngine.GridConfig(
            columns = 4,
            contentLeft = 0,
            contentWidth = 400,
            unitHeightPx = 100,
        )
        val result = LauncherCategory2DLayoutEngine.computeLayout(
            items = listOf(
                LauncherCategory2DLayoutEngine.ItemSpec(
                    0,
                    "top",
                    isGridCard = true,
                    spanX = 4,
                    spanY = 1,
                    preferredPos = LauncherCategory2DLayoutEngine.GridPos(0, 0),
                ),
                LauncherCategory2DLayoutEngine.ItemSpec(
                    1,
                    "mid_center",
                    isGridCard = true,
                    spanX = 2,
                    spanY = 1,
                    preferredPos = LauncherCategory2DLayoutEngine.GridPos(1, 2),
                ),
                LauncherCategory2DLayoutEngine.ItemSpec(
                    2,
                    "bottom",
                    isGridCard = true,
                    spanX = 4,
                    spanY = 1,
                    preferredPos = LauncherCategory2DLayoutEngine.GridPos(0, 4),
                ),
            ),
            config = config,
        )

        val top = result.findByKey("top")!!
        val mid = result.findByKey("mid_center")!!
        val bot = result.findByKey("bottom")!!

        // Empty rows 1 and 3 collapse, while partial-row gaps on mid (cols 0 and 3) remain intact.
        assertEquals(0, top.row)
        assertEquals(1, mid.row)
        assertEquals(1, mid.col)
        assertEquals(2, bot.row)
        assertEquals(300, result.totalHeightPx)
    }

    @Test
    fun computeFreeDragLayout_pushesOnlyCollidingCardOutOfWay() {
        val config = LauncherCategory2DLayoutEngine.GridConfig(
            columns = 4,
            contentLeft = 0,
            contentWidth = 400,
            unitHeightPx = 100,
        )
        val initial = LauncherCategory2DLayoutEngine.computeLayout(
            items = listOf(
                LauncherCategory2DLayoutEngine.ItemSpec(0, "w1", isGridCard = true, spanX = 2, spanY = 2),
                LauncherCategory2DLayoutEngine.ItemSpec(1, "c1", isGridCard = true, spanX = 2, spanY = 1),
                LauncherCategory2DLayoutEngine.ItemSpec(2, "c2", isGridCard = true, spanX = 2, spanY = 1),
            ),
            config = config,
        )

        val dragged = LauncherCategory2DLayoutEngine.computeFreeDragLayout(
            currentPlacements = initial.placements,
            draggedKey = "w1",
            targetCol = 2,
            targetRow = 0,
        )
        assertNotNull(dragged)
        assertEquals(LauncherCategory2DLayoutEngine.GridPos(2, 0), dragged!!.positions["w1"])
        val c1Pos = dragged.positions["c1"]!!
        val c2Pos = dragged.positions["c2"]!!
        // Neither c1 nor c2 should overlap w1 at (2..3, 0..1).
        assertTrue(c1Pos.col + 2 <= 2 || c1Pos.row >= 2)
        assertTrue(c2Pos.col + 2 <= 2 || c2Pos.row >= 2)
    }
}
