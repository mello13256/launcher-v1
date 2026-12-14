package com.hexa.core.layout

import com.hexa.core.model.ComboConfig
import com.hexa.core.model.HiveVisual
import com.hexa.core.model.LauncherAction
import com.hexa.core.model.LauncherConfig
import com.hexa.core.model.MAX_HIVES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArrangementTest {

    private val base = LauncherConfig()
        .withHive(0) { it.copy(tapAction = LauncherAction.OpenApp("a/.A", "A"), color = 0xFF112233, visual = HiveVisual.COLOR) }
        .withHive(1) { it.copy(tapAction = LauncherAction.OpenApp("b/.B", "B"), opacity = 0.3f) }
        .copy(combos = listOf(ComboConfig("c", listOf(0, 1), action = LauncherAction.OpenSearch)))

    /** A screen 9 cells wide and 11 tall around the origin. */
    private val fits: (Cell) -> Boolean = { c -> c.r in -5..5 && c.q + c.r / 2 in -4..4 }

    private fun moved(r: Arrangement.MoveResult) = (r as Arrangement.MoveResult.Moved).config

    private fun cells(c: LauncherConfig) = c.hives.map { it.cell }

    @Test
    fun moveToAnyFreeCellKeepsEverythingElse() {
        val target = Cell(3, -5)
        val c = moved(Arrangement.move(base, 0, target, fits))
        assertEquals(target, c.hive(0).cell)
        assertEquals(base.hive(0).copy(q = 3, r = -5), c.hive(0))
        assertEquals(base.combos, c.combos)
        assertEquals(base.hives.size, cells(c).toSet().size)
    }

    @Test
    fun moveOntoOccupiedCellSwapsPositionsOnly() {
        val target = base.hive(1).cell
        val c = moved(Arrangement.move(base, 0, target, fits))
        assertEquals(target, c.hive(0).cell)
        assertEquals(base.hive(0).cell, c.hive(1).cell)
        assertEquals(base.hive(1).tapAction, c.hive(1).tapAction)
    }

    @Test
    fun cellsOffScreenAreRejected() {
        assertTrue(Arrangement.move(base, 0, Cell(0, 9), fits) is Arrangement.MoveResult.Rejected)
    }

    @Test
    fun groupMovesTogetherAndDisplacedHivesTakeTheFreedCells() {
        val ids = setOf(0, 1, 2)
        val delta = Cell(1, 0)
        val c = moved(Arrangement.moveGroup(base, ids, delta, fits))
        for (id in ids) assertEquals(base.hive(id).cell + delta, c.hive(id).cell)
        assertEquals(base.hives.size, cells(c).toSet().size)
        assertEquals(base.hives.map { it.id }, c.hives.map { it.id })
    }

    @Test
    fun groupThatWouldLeaveTheScreenIsRejected() {
        assertTrue(Arrangement.moveGroup(base, setOf(0, 1), Cell(0, 20), fits) is Arrangement.MoveResult.Rejected)
    }

    @Test
    fun joinMakesAContiguousClusterAroundTheFirstHive() {
        // Spread three hives to far corners, then join them.
        var c = moved(Arrangement.move(base, 0, Cell(-2, -5), fits))
        c = moved(Arrangement.move(c, 1, Cell(2, 5), fits))
        c = moved(Arrangement.move(c, 2, Cell(-4, 5), fits))
        val joined = Arrangement.join(c, listOf(0, 1, 2), fits)
        assertEquals(Cell(-2, -5), joined.hive(0).cell)
        val group = listOf(0, 1, 2).map { joined.hive(it).cell }
        // Every hive of the group touches another one.
        assertTrue(group.all { a -> group.any { b -> b != a && a.distance(b) == 1 } })
        assertEquals(joined.hives.size, cells(joined).toSet().size)
    }

    @Test
    fun joinInsideAFullHoneycombSwapsNeighboursOut() {
        // Hive 0 is surrounded by other hives: joining the last one still puts it next to hive 0.
        val last = base.hives.maxOf { it.id }
        val joined = Arrangement.join(base, listOf(0, last), fits)
        assertEquals(base.hive(0).cell, joined.hive(0).cell)
        assertEquals(1, joined.hive(0).cell.distance(joined.hive(last).cell))
        assertEquals(joined.hives.size, cells(joined).toSet().size)
        // Only the joined hive and the one it swapped with moved.
        assertEquals(2, base.hives.count { h -> joined.hive(h.id).cell != h.cell })
    }

    @Test
    fun addPutsANewEmptyHiveInTheNearestFreeCell() {
        val r = Arrangement.add(base, Cell.ORIGIN, fits) as Arrangement.AddResult.Added
        val added = r.config.hive(r.hiveId)
        assertEquals(16, r.hiveId)
        assertEquals(LauncherAction.None, added.tapAction)
        assertTrue(base.hives.none { it.cell == added.cell })
        assertTrue(fits(added.cell))
    }

    @Test
    fun addStopsAtTheLimitOrWhenTheScreenIsFull() {
        val full = base.copy(hives = (0 until MAX_HIVES).map { com.hexa.core.model.HiveConfig(id = it, q = it, r = 50) })
        assertTrue(Arrangement.add(full, Cell.ORIGIN, fits) is Arrangement.AddResult.Rejected)
        val tiny: (Cell) -> Boolean = { it == Cell.ORIGIN }
        assertNull(Arrangement.freeCell(base, Cell.ORIGIN, tiny))
    }

    @Test
    fun deleteRemovesCombosThatUseTheHiveAndActionsThatRanThem() {
        val c = base.withHive(5) { it.copy(tapAction = LauncherAction.RunCombo("c")) }
        val d = Arrangement.delete(c, setOf(1))
        assertTrue(d.hives.none { it.id == 1 })
        assertTrue(d.combos.isEmpty())
        assertEquals(LauncherAction.None, d.hive(5).tapAction)
    }

    @Test
    fun swapContentsMovesCombosWithContent() {
        val c = Arrangement.swapContents(base, 0, 1)
        assertEquals(base.hive(0).cell, c.hive(0).cell)
        assertEquals(base.hive(1).tapAction, c.hive(0).tapAction)
        assertEquals(listOf(1, 0), c.combos.single().hives)
    }

    @Test
    fun honeycombGathersEveryHiveAroundTheMiddle() {
        val scattered = moved(Arrangement.move(base, 3, Cell(4, -5), fits))
        val c = Arrangement.honeycomb(scattered)
        assertEquals(Cell.ORIGIN, c.hive(15).cell)
        assertEquals(c.hives.size, cells(c).toSet().size)
        assertTrue(c.hives.all { it.cell.distance(Cell.ORIGIN) <= 3 })
        assertEquals(scattered.hives.map { it.copy(q = null, r = null) }, c.hives.map { it.copy(q = null, r = null) })
    }
}
