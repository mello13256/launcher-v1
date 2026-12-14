package com.hexa.core.layout

import com.hexa.core.model.HiveConfig
import com.hexa.core.model.LauncherConfig
import com.hexa.core.model.LayoutConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class HiveGridTest {

    private val hives = LauncherConfig().hives

    @Test
    fun roundingFindsEveryCellFromItsCentre() {
        for (r in -6..6) for (q in -6..6) {
            val c = Cell(q, r)
            assertEquals(c, Axial.round(Axial.unitX(c), Axial.unitY(c)))
            assertEquals(c, Axial.round(Axial.unitX(c) + 0.4f, Axial.unitY(c) - 0.4f))
        }
    }

    @Test
    fun ringsAndSpiralsCoverTheGridOnce() {
        assertEquals(1, Cell.ring(Cell.ORIGIN, 0).size)
        for (k in 1..5) {
            val ring = Cell.ring(Cell.ORIGIN, k)
            assertEquals(6 * k, ring.toSet().size)
            assertTrue(ring.all { it.distance(Cell.ORIGIN) == k })
        }
        assertEquals(1 + 6 + 12 + 18, Cell.spiral(Cell(2, -1), 3).toSet().size)
    }

    @Test
    fun defaultCompositionFitsAPhoneWithAllHivesVisible() {
        val g = HiveGridEngine.compute(hives, LayoutConfig(), 1000f, 1600f, 2.75f)
        for (h in hives) {
            val x = g.x(h.cell)
            val y = g.y(h.cell)
            val r = g.radiusOf(h)
            assertTrue(x - r >= -1f && x + r <= 1001f && y - r >= -1f && y + r <= 1601f)
        }
        // Each hive answers a tap on its centre.
        for (h in hives) assertEquals(h.id, g.hiveAt(hives, g.x(h.cell), g.y(h.cell))?.id)
    }

    @Test
    fun compositionShrinksInsteadOfLeavingTheScreen() {
        val far = hives + HiveConfig(id = 30, q = 12, r = 0)
        val g = HiveGridEngine.compute(far, LayoutConfig(), 1000f, 1600f, 2.75f)
        val x = g.x(Cell(12, 0))
        assertTrue(x + g.drawn * 0.87f <= 1001f)
    }

    @Test
    fun gapsBetweenNeighboursStillHitAHive() {
        val g = HiveGridEngine.compute(hives, LayoutConfig(gap = 0.25f), 1000f, 1600f, 2.75f)
        val a = hives[0]
        val n = hives.first { it.cell.distance(a.cell) == 1 }
        val mx = (g.x(a.cell) + g.x(n.cell)) / 2f
        val my = (g.y(a.cell) + g.y(n.cell)) / 2f
        val hit = g.hiveAt(hives, mx, my)
        assertTrue(hit?.id == a.id || hit?.id == n.id)
    }

    @Test
    fun emptyCellsAreEmptyAndCellsListMatchesFits() {
        val g = HiveGridEngine.compute(hives, LayoutConfig(), 1000f, 2600f, 2.75f)
        val cells = g.cells()
        assertTrue(cells.all { g.fits(it) })
        val empty = cells.first { c -> hives.none { it.cell == c } && c.neighbours().none { n -> hives.any { it.cell == n } } }
        assertNull(g.hiveAt(hives, g.x(empty), g.y(empty)))
        assertEquals(empty, g.cellAt(g.x(empty) + 3f, g.y(empty) - 2f))
    }

    @Test
    fun largerHiveIsHitAroundItsOwnCentre() {
        val big = hives.map { if (it.id == 0) it.copy(sizeScale = 1.8f) else it }
        val g = HiveGridEngine.compute(big, LayoutConfig(), 1000f, 1600f, 2.75f)
        val h = big.first { it.id == 0 }
        assertTrue(abs(g.radiusOf(h) - g.drawn * 1.8f) < 0.01f)
        assertEquals(0, g.hiveAt(big, g.x(h.cell) + g.drawn * 0.5f, g.y(h.cell))?.id)
    }
}
