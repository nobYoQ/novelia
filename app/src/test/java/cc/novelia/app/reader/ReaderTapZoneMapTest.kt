package cc.novelia.app.reader

import cc.novelia.app.data.model.ReaderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 点击分区映射的行为基线。
 *
 * 默认方案沿用 FBReaderJ 的分区思路：横向与纵向翻页同时生效。
 * 这些断言用于防止移植过程中坐标或动作被改错。
 */
class ReaderTapZoneMapTest {
    private val width = 900
    private val height = 1800

    private fun centerOf(map: ReaderTapZoneMap, column: Int, row: Int): Pair<Int, Int> {
        val cellWidth = width / map.columns
        val cellHeight = height / map.rows
        return (column * cellWidth + cellWidth / 2) to (row * cellHeight + cellHeight / 2)
    }

    private fun actionAt(map: ReaderTapZoneMap, column: Int, row: Int, kind: ReaderTapKind = ReaderTapKind.SingleTap): ReaderTapAction {
        val (x, y) = centerOf(map, column, row)
        val cell = requireNotNull(map.cellAt(x.toFloat(), y.toFloat(), width, height))
        return map.getActionByZone(cell % map.columns, cell / map.columns, kind)
    }

    @Test fun defaultTurnsHorizontallyOnSideColumns() {
        val map = ReaderTapZoneMap.Default
        assertEquals(ReaderTapAction.PreviousPage, actionAt(map, 0, 1))
        assertEquals(ReaderTapAction.NextPage, actionAt(map, 2, 1))
    }

    @Test fun defaultTurnsVerticallyOnMiddleColumn() {
        val map = ReaderTapZoneMap.Default
        assertEquals(ReaderTapAction.PreviousPage, actionAt(map, 1, 0))
        assertEquals(ReaderTapAction.NextPage, actionAt(map, 1, 2))
        assertEquals(ReaderTapAction.Menu, actionAt(map, 1, 1))
    }

    @Test fun defaultCoversBothDirectionsInBothAxes() {
        val map = ReaderTapZoneMap.Default
        assertEquals(ReaderTapAction.PreviousPage, actionAt(map, 0, 0))
        assertEquals(ReaderTapAction.NextPage, actionAt(map, 2, 2))
        assertEquals(ReaderTapAction.PreviousPage, actionAt(map, 1, 0))
        assertEquals(ReaderTapAction.NextPage, actionAt(map, 1, 2))
    }

    @Test fun defaultHasThreeByThreeGrid() {
        val map = ReaderTapZoneMap.Default
        assertEquals(3, map.columns)
        assertEquals(3, map.rows)
        assertEquals(9, map.cellCount)
    }

    @Test fun withActionChangesOnlyTheTargetCell() {
        val map = ReaderTapZoneMap.Default
        val edited = map.withAction(1, 1, double = false, ReaderTapAction.NextPage)
        assertEquals(ReaderTapAction.NextPage, edited.singleAt(1, 1))
        assertEquals(ReaderTapAction.PreviousPage, edited.singleAt(0, 1))
        assertEquals(ReaderTapAction.NextPage, edited.singleAt(2, 1))
        assertEquals(ReaderTapAction.Menu, map.singleAt(1, 1))
    }

    @Test fun bothSidesCanBeConfiguredToTurnForward() {
        val map = ReaderTapZoneMap.Default
            .withAction(0, 1, double = false, ReaderTapAction.NextPage)
            .withAction(0, 0, double = false, ReaderTapAction.NextPage)
            .withAction(0, 2, double = false, ReaderTapAction.NextPage)
        assertEquals(ReaderTapAction.NextPage, actionAt(map, 0, 1))
        assertEquals(ReaderTapAction.NextPage, actionAt(map, 2, 1))
    }

    @Test fun writingNoneMarksTheCellAsExplicitlyDisabled() {
        val edited = ReaderTapZoneMap.Default.withAction(0, 1, double = false, ReaderTapAction.None)
        assertEquals(ReaderTapAction.None, edited.singleAt(0, 1))
        assertEquals(ReaderTapAction.None, edited.singleActions[1 * 3 + 0])
    }

    @Test fun doubleTapActionsAreSeparateFromSingleTap() {
        val map = ReaderTapZoneMap.Default.withAction(0, 0, true, ReaderTapAction.Navigate)
        assertEquals(ReaderTapAction.PreviousPage, actionAt(map, 0, 0, ReaderTapKind.SingleNotDoubleTap))
        assertEquals(ReaderTapAction.Navigate, actionAt(map, 0, 0, ReaderTapKind.DoubleTap))
    }

    @Test fun singleTapNeverFallsBackToDoubleTapWhenOnlyDoubleIsConfigured() {
        val map = ReaderTapZoneMap.Default.withAction(1, 1, double = false, ReaderTapAction.None)
            .withAction(1, 1, double = true, ReaderTapAction.Menu)
        assertEquals(ReaderTapAction.None, actionAt(map, 1, 1, ReaderTapKind.SingleNotDoubleTap))
        assertEquals(ReaderTapAction.Menu, actionAt(map, 1, 1, ReaderTapKind.DoubleTap))
        assertEquals(ReaderTapAction.None, actionAt(map, 1, 1, ReaderTapKind.SingleTap))
    }

    @Test fun coordinatesAreClampedToTheLastCell() {
        val map = ReaderTapZoneMap.Default
        assertEquals(map.cellCount - 1, map.cellAt(width - 1f, height - 1f, width, height))
        assertEquals(0, map.cellAt(0f, 0f, width, height))
    }

    @Test fun negativeOrOutOfRangeCoordinatesAreClampedNotDropped() {
        val map = ReaderTapZoneMap.Default
        assertEquals(0, map.cellAt(-50f, -50f, width, height))
        assertEquals(map.cellCount - 1, map.cellAt(width + 500f, height + 500f, width, height))
    }

    @Test fun zeroSizedViewportYieldsNoAction() {
        val map = ReaderTapZoneMap.Default
        assertNull(map.cellAt(0f, 0f, 0, 0))
        assertNull(map.cellAt(0f, 0f, 0, height))
        assertNull(map.cellAt(0f, 0f, width, 0))
    }

    @Test fun encodeDecodeRoundTripsDefaultMap() {
        val map = ReaderTapZoneMap.Default
        assertEquals(map, ReaderTapZoneMap.decode(ReaderTapZoneMap.encode(map)))
    }

    @Test fun encodeDecodeRoundTripsCustomMaps() {
        val custom = ReaderTapZoneMap.Default
            .withAction(0, 0, double = false, ReaderTapAction.Menu)
            .withAction(2, 2, double = true, ReaderTapAction.Navigate)
        assertEquals(custom, ReaderTapZoneMap.decode(ReaderTapZoneMap.encode(custom)))
    }

    @Test fun malformedEncodedValueFallsBackToDefault() {
        assertEquals(ReaderTapZoneMap.Default, ReaderTapZoneMap.decode(""))
        assertEquals(ReaderTapZoneMap.Default, ReaderTapZoneMap.decode("垃圾数据"))
        assertEquals(ReaderTapZoneMap.Default, ReaderTapZoneMap.decode("a|b|c|d|e"))
        assertEquals(ReaderTapZoneMap.Default, ReaderTapZoneMap.decode("x|3|3|0:不存在的动作|"))
    }

    @Test fun unknownOrEmptyMapFallsBackToTheCurrentReadingDirection() {
        val settings = ReaderSettings(paginationMode = "auto", horizontalRightToLeft = true)
        assertEquals(ReaderTapZoneMap.RightToLeft, settings.copy(tapZoneMap = "任何名称").resolvedTapZoneMap)
        assertEquals(ReaderTapZoneMap.RightToLeft, settings.copy(tapZoneMap = "").resolvedTapZoneMap)
        assertEquals(ReaderTapZoneMap.Default, settings.copy(horizontalRightToLeft = false).resolvedTapZoneMap)
    }

    @Test fun resizedBoundariesDriveHitTestingAndPersist() {
        val map = ReaderTapZoneMap.Default.withColumnBoundary(1, .2f).withRowBoundary(2, .8f)
        assertEquals(4, map.cellAt(250f, 1300f, width, height))
        assertEquals(ReaderTapAction.Menu, map.getActionByZone(1, 1, ReaderTapKind.SingleTap))
        assertEquals(map, ReaderTapZoneMap.decode(ReaderTapZoneMap.encode(map)))
    }

    @Test fun boundariesCannotCrossOrShrinkCellsToZero() {
        val map = ReaderTapZoneMap.Default.withColumnBoundary(1, 5f).withRowBoundary(2, -5f)
        assertTrue(map.columnEdges.zipWithNext().all { (a, b) -> b - a >= ReaderTapZoneMap.MIN_SPAN - .00001f })
        assertTrue(map.rowEdges.zipWithNext().all { (a, b) -> b - a >= ReaderTapZoneMap.MIN_SPAN - .00001f })
        assertEquals(map, map.withColumnBoundary(1, Float.NaN))
    }

    @Test fun onlyOrthogonallyAdjacentMatchingActionPairsMerge() {
        val map = ReaderTapZoneMap.Default.withAction(0, 0, true, ReaderTapAction.Navigate)
            .withAction(1, 0, true, ReaderTapAction.Navigate)
        assertEquals(listOf(0, 1), map.regionFor(0).cells)
        assertEquals(listOf(3, 6), map.regionFor(3).cells) // 单击相同，双击不同。
        val diagonal = ReaderTapZoneMap().withAction(0, 0, false, ReaderTapAction.Menu)
            .withAction(1, 1, false, ReaderTapAction.Menu)
        assertEquals(listOf(0), diagonal.regionFor(0).cells)
        val joined = diagonal.withAction(1, 0, false, ReaderTapAction.Menu)
        assertEquals(listOf(0, 1, 4), joined.regionFor(0).cells)
        assertEquals(9, joined.mergedRegions().sumOf { it.cells.size })
    }

    @Test fun editingOneCellCanSplitAMergedRegion() {
        val map = ReaderTapZoneMap.Default.withAction(1, 0, false, ReaderTapAction.None)
        assertEquals(listOf(0, 3, 6), map.regionFor(0).cells)
        assertEquals(listOf(1), map.regionFor(1).cells)
        assertEquals(ReaderTapAction.None, map.singleAt(1, 0))
    }

    @Test fun legacyDefaultAndMalformedBoundariesHaveSafeFallbacks() {
        val legacy = ReaderTapZoneMap.encode(ReaderTapZoneMap.Default.withAction(1, 1, false, ReaderTapAction.None)).split('|').take(5).joinToString("|")
        assertEquals(ReaderTapZoneMap.Default, ReaderTapZoneMap.decode(legacy))
        listOf("NaN,0.7", "0.8,0.2", "0.3", "0.01,0.7").forEach { stops ->
            assertEquals(ReaderTapZoneMap.Default, ReaderTapZoneMap.decode("custom|3|3|0:Menu||$stops|"))
        }
    }

    @Test fun savingTheDirectionalDefaultClearsACustomMap() {
        val settings = ReaderSettings(paginationMode = "row", rowRightToLeft = true)
        val custom = ReaderTapZoneMap.RightToLeft.withAction(0, 0, double = true, ReaderTapAction.Menu)
        val edited = settings.withTapZoneMap(custom)
        assertEquals(custom, edited.resolvedTapZoneMap)
        val restored = edited.withTapZoneMap(ReaderTapZoneMap.RightToLeft)
        assertEquals("", restored.tapZoneMap)
        assertEquals(ReaderTapZoneMap.RightToLeft, restored.resolvedTapZoneMap)
    }

    @Test fun oldDefaultsBecomeImmediateButCustomDoubleActionsAndGeometryArePreserved() {
        val legacy = ReaderTapZoneMap.Default.copy(doubleActions = mapOf(
            0 to ReaderTapAction.Navigate, 1 to ReaderTapAction.Navigate, 2 to ReaderTapAction.Navigate,
            6 to ReaderTapAction.Menu, 7 to ReaderTapAction.Menu, 8 to ReaderTapAction.Menu,
        ))
        assertTrue(ReaderTapZoneMap.Default.doubleActions.isEmpty())
        assertEquals(ReaderTapZoneMap.Default, ReaderTapZoneMap.decode(ReaderTapZoneMap.encode(legacy)))
        val oldFiveParts = ReaderTapZoneMap.encode(legacy.withAction(1, 1, false, ReaderTapAction.None)).split('|').take(5).joinToString("|")
        assertEquals(ReaderTapZoneMap.Default, ReaderTapZoneMap.decode(oldFiveParts))
        for(custom in listOf(legacy.withColumnBoundary(1, .2f), legacy.withAction(1, 1, false, ReaderTapAction.None),
            legacy.withAction(0, 0, true, ReaderTapAction.Menu))) {
            assertEquals(custom, ReaderTapZoneMap.decode(ReaderTapZoneMap.encode(custom)))
        }
    }

    @Test fun enteringPaginationAddsASwipeGestureOnlyIfThereIsNoOtherPageControl() {
        val scroll = ReaderSettings(horizontalPageTurn = false, showPageButtons = false, tapPageTurn = false)
        for (mode in listOf("auto", "row")) {
            assertTrue(scroll.withPaginationMode(mode).horizontalPageTurn)
            assertFalse(scroll.copy(tapPageTurn = true).withPaginationMode(mode).horizontalPageTurn)
            assertFalse(scroll.copy(showPageButtons = true).withPaginationMode(mode).horizontalPageTurn)
        }
    }
}
