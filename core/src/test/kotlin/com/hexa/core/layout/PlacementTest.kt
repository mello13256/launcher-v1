package com.hexa.core.layout

import com.hexa.core.model.HiveConfig
import com.hexa.core.model.LauncherConfig
import com.hexa.core.persist.ConfigCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PlacementTest {

    private val base = LauncherConfig()
    private val centre = base.hives.maxBy { it.sizeScale }.id

    /** A screen 9 cells wide and 11 tall around the origin. */
    private val field = object : Field {
        override fun fits(p: Pt) = abs(p.y) <= 7.6f && abs(p.x) <= 7.8f
    }

    private fun noOverlaps(c: LauncherConfig) = Placement.firstClash(c.hives, c.layout) == null

    @Test
    fun defaultHoneycombHasNoOverlaps() {
        assertTrue(noOverlaps(base))
        // The slightly bigger centre hive touches its six neighbours.
        assertEquals(6, Placement.neighbours(base).getValue(centre).size)
    }

    @Test
    fun growingAHivePushesItsNeighboursAway() {
        val before = base.hive(centre).cell
        val grown = Placement.resize(base, setOf(centre), 1.8f, field)
        assertEquals(1.8f, grown.hive(centre).sizeScale, 0.001f)
        assertEquals(before, grown.hive(centre).cell)
        assertTrue(noOverlaps(grown))
        // Its old neighbours are not touching cells any more.
        val c = grown.hive(centre).cell
        assertTrue(grown.hives.filter { it.id != centre }.all { it.cell.distance(c) >= 2 })
    }

    @Test
    fun withoutRoomAHiveGrowsOnlyAsMuchAsItCan() {
        // Seven hives in a flower on a screen that only has room for the flower.
        val flower = LauncherConfig(hives = Cell.spiral(Cell.ORIGIN, 1).mapIndexed { i, c -> HiveConfig(id = i).at(c) }.toList())
        val tight = object : Field {
            override fun fits(p: Pt) = abs(p.y) <= 1.6f && abs(p.x) <= 1.8f
        }
        val grown = Placement.resize(flower, setOf(0), 1.8f, tight)
        assertTrue(noOverlaps(grown))
        assertTrue(grown.hive(0).sizeScale < 1.2f)
        assertEquals(flower.hives.map { it.cell }, grown.hives.map { it.cell })
    }

    @Test
    fun aCellInsideABigHivesReachIsNotATarget() {
        val big = Placement.resize(base, setOf(centre), 1.8f, field)
        val small = big.hives.first { it.id != centre }
        val nextToBig = big.hive(centre).cell + Cell(1, 0)
        assertNull(big.hiveAt(nextToBig.q, nextToBig.r))
        val moved = (Arrangement.move(big, small.id, nextToBig, field) as Arrangement.MoveResult.Moved).config
        assertTrue(noOverlaps(moved))
        assertTrue(moved.hive(small.id).cell != nextToBig)
    }

    @Test
    fun swappingWithABigHivePushesTheRest() {
        val big = Placement.resize(base, setOf(centre), 1.6f, field)
        val other = big.hives.first { it.id != centre }
        val moved = (Arrangement.move(big, other.id, big.hive(centre).cell, field) as Arrangement.MoveResult.Moved).config
        assertTrue(noOverlaps(moved))
    }

    @Test
    fun freeHandKeepsEveryHiveWhereItWas() {
        val free = Placement.toFreeHand(base)
        assertTrue(free.layout.freeHand)
        for (h in base.hives) {
            val p = Placement.pos(free.hive(h.id), free.layout)
            assertEquals(Pt.of(h.cell), p)
        }
    }

    @Test
    fun aDroppedHiveSnapsToTheEdgeOfANearbyOne() {
        val two = LauncherConfig(
            hives = listOf(HiveConfig(id = 0, fx = 0f, fy = 0f), HiveConfig(id = 1, fx = 5f, fy = 0f)),
        ).let { it.copy(layout = it.layout.copy(freeHand = true)) }
        val dock = Placement.dockDistance(Placement.rho(two.hive(0), two.layout), Placement.rho(two.hive(1), two.layout), two.layout)
        // Dropped a little off the edge of hive 0: it snaps flush against it.
        val moved = Placement.moveFree(two, setOf(1), Pt(dock + 0.3f - 5f, 0.2f), field)!!
        val p = Placement.pos(moved.hive(1), moved.layout)
        assertEquals(dock, p.x, 0.001f)
        assertEquals(0f, p.y, 0.001f)
        assertTrue(noOverlaps(moved))
    }

    @Test
    fun aHiveDroppedOnAnotherFindsTheNearestFreeSpot() {
        val free = Placement.toFreeHand(base)
        val a = free.hives[0]
        val b = free.hives[5]
        val delta = Placement.pos(a, free.layout) - Placement.pos(b, free.layout)
        val moved = Placement.moveFree(free, setOf(b.id), delta, field)!!
        assertTrue(noOverlaps(moved))
    }

    @Test
    fun aGroupMovesAsOneAndKeepsItsShape() {
        val free = Placement.toFreeHand(base)
        val ids = free.hives.take(3).map { it.id }.toSet()
        val grouped = Placement.makeGroup(free, ids)
        val members = Placement.groupOf(grouped, ids.first())
        assertEquals(ids, members)
        val moved = Placement.moveFree(grouped, members, Pt(0f, -3.1f), field)!!
        assertTrue(noOverlaps(moved))
        val before = ids.map { Placement.pos(grouped.hive(it), grouped.layout) }
        val after = ids.map { Placement.pos(moved.hive(it), moved.layout) }
        val shift = after[0] - before[0]
        for (i in ids.indices) {
            assertEquals(before[i].x + shift.x, after[i].x, 0.001f)
            assertEquals(before[i].y + shift.y, after[i].y, 0.001f)
        }
    }

    @Test
    fun ungroupAndDeletingDissolveGroups() {
        val ids = base.hives.take(2).map { it.id }.toSet()
        val grouped = Placement.makeGroup(base, ids)
        assertNotNull(grouped.hive(ids.first()).group)
        assertTrue(Placement.ungroup(grouped, setOf(ids.first())).hives.all { it.group == null })
        // A group left with a single hive is no group.
        val deleted = Arrangement.delete(grouped, setOf(ids.first()))
        assertTrue(deleted.hives.all { it.group == null })
    }

    @Test
    fun freeHandJoinPutsHivesEdgeToEdge() {
        val free = Placement.toFreeHand(base)
        val spread = Placement.moveFree(free, setOf(free.hives[0].id), Pt(0f, -6f), field)!!
        val ids = listOf(spread.hives[0].id, spread.hives[8].id)
        val joined = Arrangement.join(spread, ids, field)
        assertTrue(noOverlaps(joined))
        val n = Placement.neighbours(joined)
        assertTrue(ids[1] in n.getValue(ids[0]))
    }

    @Test
    fun backToTheGridEveryHiveGetsItsOwnCell() {
        val free = Placement.toFreeHand(base)
        val nudged = free.copy(hives = free.hives.map { it.copy(fx = it.fx!! + 0.3f, fy = it.fy!! - 0.2f) })
        val grid = Placement.toGrid(nudged, field)
        assertFalse(grid.layout.freeHand)
        assertTrue(grid.hives.all { it.fx == null && it.fy == null })
        assertEquals(grid.hives.size, grid.hives.map { it.cell }.toSet().size)
        assertTrue(noOverlaps(grid))
    }

    @Test
    fun oldFilesWithCoveringHivesAreSettledOnImport() {
        val v2 = base.copy(version = 2).withHive(centre) { it.copy(sizeScale = 1.8f) }
        assertFalse(noOverlaps(v2))
        val read = ConfigCodec.decode(ConfigCodec.encode(v2))
        assertEquals(3, read.version)
        assertTrue(noOverlaps(read))
        assertEquals(1.8f, read.hive(centre).sizeScale, 0.001f)
    }

    @Test
    fun freeHandPositionsSurviveSaving() {
        val free = Placement.toFreeHand(base).let { c -> c.withHive(0) { it.copy(fx = 0.37f, fy = -6.2f) } }
        val read = ConfigCodec.decode(ConfigCodec.encode(free))
        assertTrue(read.layout.freeHand)
        assertEquals(0.37f, read.hive(0).fx!!, 0.0001f)
        assertEquals(-6.2f, read.hive(0).fy!!, 0.0001f)
    }

    @Test
    fun hitTestingFollowsFreeHandPositions() {
        val free = Placement.toFreeHand(base).let { c -> c.withHive(0) { it.copy(fx = 0.5f, fy = -6.5f) } }
        val g = HiveGridEngine.compute(free.hives, free.layout, 1080f, 2200f, 2.75f)
        assertTrue(g.freeHand)
        val hit = g.hiveAt(free.hives, g.xOf(free.hive(0)), g.yOf(free.hive(0)))
        assertEquals(0, hit?.id)
    }
}
