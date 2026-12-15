package com.hexa.core.layout

import com.hexa.core.model.HiveConfig
import com.hexa.core.model.LauncherConfig
import com.hexa.core.model.LayoutConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** A point in cell radii, relative to the middle of the field (cell (0, 0)). */
data class Pt(val x: Float, val y: Float) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    operator fun times(k: Float) = Pt(x * k, y * k)
    val length: Float get() = hypot(x, y)

    companion object {
        val ZERO = Pt(0f, 0f)
        fun of(c: Cell) = Pt(Axial.unitX(c), Axial.unitY(c))
    }
}

/** Where hives may go: the visible part of the field. */
interface Field {
    /** True when a hive of size 1 centred at [p] is fully visible. */
    fun fits(p: Pt): Boolean

    fun fits(c: Cell): Boolean = fits(Pt.of(c))

    companion object {
        val UNBOUNDED: Field = object : Field {
            override fun fits(p: Pt) = true
        }

        /** A grid-only field from a cell test (free-hand points are rounded to their cell). */
        fun ofCells(fits: (Cell) -> Boolean): Field = object : Field {
            override fun fits(p: Pt) = fits(Axial.round(p.x, p.y))
            override fun fits(c: Cell) = fits(c)
        }
    }
}

/**
 * Hives never overlap. Two hexagons of the same orientation overlap exactly when the offset
 * between their centres lies inside a hexagon whose radius is the sum of theirs, so the test is
 * exact for any sizes. When a hive grows (or is dropped where a bigger one reaches), the others
 * are pushed to the nearest free place: on the grid, the nearest free cell; in free-hand mode,
 * the nearest free point.
 *
 * In free-hand mode hives sit anywhere, and a dropped hive that lands close to another snaps to
 * its edge ([SNAP]), with the same spacing the grid would give.
 */
object Placement {

    /** Overlap tolerance in cell radii (rounded corners make a hair of contact invisible). */
    const val EPS = 0.03f

    /** How close (cell radii) a dropped hive must be to an edge to snap to it. */
    const val SNAP = 0.6f

    /** Edge normals of a pointy-top hexagon: the six directions to its neighbours. */
    private val NORMALS = (0 until 6).map { k -> val a = PI / 3 * k; Pt(cos(a).toFloat(), sin(a).toFloat()) }

    fun drawnFactor(layout: LayoutConfig): Float = 1f / (1f + layout.gap.coerceIn(0f, 0.3f))

    /** Drawn radius of [h] in cell radii. */
    fun rho(h: HiveConfig, layout: LayoutConfig): Float = drawnFactor(layout) * h.sizeScale.coerceIn(0.5f, 1.8f)

    /** Centre of [h] in cell radii. */
    fun pos(h: HiveConfig, freeHand: Boolean): Pt {
        val fx = h.fx
        val fy = h.fy
        return if (freeHand && fx != null && fy != null) Pt(fx, fy) else Pt.of(h.cell)
    }

    fun pos(h: HiveConfig, layout: LayoutConfig): Pt = pos(h, layout.freeHand)

    fun overlaps(pa: Pt, ra: Float, pb: Pt, rb: Float): Boolean {
        val r = ra + rb - EPS
        if (r <= 0f) return false
        val ax = abs(pb.x - pa.x)
        val ay = abs(pb.y - pa.y)
        return ax < r * SQRT3 / 2f && ay + ax / SQRT3 < r
    }

    /** Distance between the centres of two hives sitting edge to edge, gap included. */
    fun dockDistance(ra: Float, rb: Float, layout: LayoutConfig): Float =
        SQRT3 / 2f * (ra + rb) + SQRT3 * (1f - drawnFactor(layout))

    /** [h] at [p]: free-hand position (and the nearest cell), or the cell under [p] on the grid. */
    fun place(h: HiveConfig, p: Pt, freeHand: Boolean): HiveConfig {
        val c = Axial.round(p.x, p.y)
        return if (freeHand) h.copy(fx = p.x, fy = p.y, q = c.q, r = c.r) else h.copy(q = c.q, r = c.r, fx = null, fy = null)
    }

    private fun clear(hive: HiveConfig, at: Pt, others: List<HiveConfig>, layout: LayoutConfig): Boolean {
        val r = rho(hive, layout)
        return others.none { o -> o.id != hive.id && overlaps(at, r, pos(o, layout), rho(o, layout)) }
    }

    /** The first pair of hives that overlap, as indexes. */
    fun firstClash(hives: List<HiveConfig>, layout: LayoutConfig): Pair<Int, Int>? {
        val p = hives.map { pos(it, layout) }
        val r = hives.map { rho(it, layout) }
        for (i in hives.indices) for (j in i + 1 until hives.size) {
            if (overlaps(p[i], r[i], p[j], r[j])) return i to j
        }
        return null
    }

    /** Nearest visible cell to [from] where [hive] overlaps none of [others]. */
    fun nearestFreeCell(hive: HiveConfig, from: Cell, others: List<HiveConfig>, layout: LayoutConfig, field: Field, maxRadius: Int = 30): Cell? =
        Cell.spiral(from, maxRadius).firstOrNull { c -> field.fits(c) && clear(hive, Pt.of(c), others, layout) }

    /** Nearest visible point to [from] where [hive] overlaps none of [others] (free-hand). */
    fun nearestFreePoint(hive: HiveConfig, from: Pt, others: List<HiveConfig>, layout: LayoutConfig, field: Field): Pt? {
        if (field.fits(from) && clear(hive, from, others, layout)) return from
        for (k in 1..80) {
            val radius = k * 0.15f
            val samples = max(8, 6 * k)
            for (j in 0 until samples) {
                val a = 2.0 * PI * j / samples
                val p = Pt(from.x + radius * cos(a).toFloat(), from.y + radius * sin(a).toFloat())
                if (field.fits(p) && clear(hive, p, others, layout)) return p
            }
        }
        return null
    }

    /**
     * Pushes overlapping hives apart until none overlap. Hives in [fixed] never move; among the
     * others, those not in [soft] move first, then the smaller one. Null when it is impossible
     * (two fixed hives overlap, or there is no room left).
     */
    fun settle(config: LauncherConfig, fixed: Set<Int>, field: Field, soft: Set<Int> = emptySet()): LauncherConfig? {
        val layout = config.layout
        val hives = config.hives.toMutableList()
        repeat(hives.size * 4 + 8) {
            val (a, b) = firstClash(hives, layout) ?: return config.copy(hives = hives.toList())
            val candidates = listOf(a, b).filter { hives[it].id !in fixed }
            if (candidates.isEmpty()) return null
            val mover = candidates.sortedWith(
                compareBy<Int>({ hives[it].id in soft }, { hives[it].sizeScale }, { -it }),
            ).first()
            val h = hives[mover]
            val others = hives.filterIndexed { i, _ -> i != mover }
            hives[mover] = if (layout.freeHand) {
                val p = nearestFreePoint(h, pos(h, layout), others, layout, field) ?: return null
                place(h, p, true)
            } else {
                h.at(nearestFreeCell(h, h.cell, others, layout, field) ?: return null)
            }
        }
        return null
    }

    /**
     * Shrinks hives that overlap a neighbour just enough to touch it, keeping every position.
     * Used for version 1 files, where the centre hive was drawn a little bigger than its cell.
     */
    fun shrinkToFit(config: LauncherConfig): LauncherConfig {
        val layout = config.layout
        val hives = config.hives.toMutableList()
        for (i in hives.indices.sortedByDescending { hives[it].sizeScale }) {
            val h = hives[i]
            val p = pos(h, layout)
            val others = hives.filterIndexed { j, _ -> j != i }
            fun ok(size: Float): Boolean {
                val r = rho(h.copy(sizeScale = size), layout)
                return others.none { o -> overlaps(p, r, pos(o, layout), rho(o, layout)) }
            }
            if (ok(h.sizeScale)) continue
            var lo = 0.5f
            var hi = h.sizeScale
            repeat(12) {
                val mid = (lo + hi) / 2f
                if (ok(mid)) lo = mid else hi = mid
            }
            hives[i] = h.copy(sizeScale = lo)
        }
        return config.copy(hives = hives.toList())
    }

    /**
     * Sets the size of [ids]. Neighbours in the way are pushed away; when there is not enough room
     * the hives grow as much as they can.
     */
    fun resize(config: LauncherConfig, ids: Set<Int>, size: Float, field: Field): LauncherConfig {
        val target = size.coerceIn(0.5f, 1.8f)
        val fixed = if (ids.size == 1) ids else emptySet()
        fun attempt(s: Float): LauncherConfig? =
            settle(config.copy(hives = config.hives.map { if (it.id in ids) it.copy(sizeScale = s) else it }), fixed, field, soft = ids)
        attempt(target)?.let { return it }
        val current = config.hives.filter { it.id in ids }.minOfOrNull { it.sizeScale } ?: return config
        if (target <= current) {
            return config.copy(hives = config.hives.map { if (it.id in ids) it.copy(sizeScale = target) else it })
        }
        var lo = current
        var hi = target
        var best: LauncherConfig? = null
        repeat(8) {
            val mid = (lo + hi) / 2f
            val r = attempt(mid)
            if (r != null) {
                best = r
                lo = mid
            } else {
                hi = mid
            }
        }
        return best ?: config
    }

    // ---- free-hand --------------------------------------------------------------------------------

    /**
     * Moves the hives [ids] together by [delta] (cell radii). If one of them lands close to another
     * hive's edge it snaps there; if the spot is taken the group goes to the nearest free spot.
     * Null when there is nowhere to put it.
     */
    fun moveFree(config: LauncherConfig, ids: Set<Int>, delta: Pt, field: Field): LauncherConfig? {
        val layout = config.layout
        val members = config.hives.filter { it.id in ids }
        if (members.isEmpty()) return config
        val others = config.hives.filter { it.id !in ids }
        fun valid(d: Pt) = members.all { m ->
            val p = pos(m, layout) + d
            field.fits(p) && clear(m, p, others, layout)
        }
        var best: Pt? = null
        var bestDist = SNAP
        for (m in members) {
            val pm = pos(m, layout) + delta
            val rm = rho(m, layout)
            for (o in others) {
                val po = pos(o, layout)
                val dd = dockDistance(rm, rho(o, layout), layout)
                if ((po - pm).length > dd + SNAP) continue
                for (n in NORMALS) {
                    val dock = po + n * dd
                    val dist = (dock - pm).length
                    if (dist < bestDist) {
                        val cand = delta + (dock - pm)
                        if (valid(cand)) {
                            best = cand
                            bestDist = dist
                        }
                    }
                }
            }
        }
        val d = best ?: delta.takeIf { valid(it) } ?: nearestValidDelta(delta, ::valid) ?: return null
        return config.copy(hives = config.hives.map { if (it.id in ids) place(it, pos(it, layout) + d, true) else it })
    }

    private fun nearestValidDelta(delta: Pt, valid: (Pt) -> Boolean): Pt? {
        for (k in 1..40) {
            val radius = k * 0.15f
            val samples = max(8, 6 * k)
            for (j in 0 until samples) {
                val a = 2.0 * PI * j / samples
                val d = Pt(delta.x + radius * cos(a).toFloat(), delta.y + radius * sin(a).toFloat())
                if (valid(d)) return d
            }
        }
        return null
    }

    /** Free-hand join: the first hive stays, the others snap edge to edge around the group. */
    fun joinFree(config: LauncherConfig, ids: List<Int>, field: Field): LauncherConfig {
        val layout = config.layout
        val group = ids.mapNotNull { config.hiveOrNull(it) }
        if (group.size < 2) return config
        val anchor = group.first()
        val placed = mutableListOf(anchor)
        val result = config.hives.associateBy { it.id }.toMutableMap()
        val rest = group.drop(1).sortedBy { (pos(it, layout) - pos(anchor, layout)).length }
        for (m in rest) {
            val here = pos(m, layout)
            val others = result.values.filter { it.id != m.id }
            val rm = rho(m, layout)
            val spot = placed.flatMap { p ->
                val pp = pos(result.getValue(p.id), layout)
                val dd = dockDistance(rm, rho(p, layout), layout)
                NORMALS.map { pp + it * dd }
            }.filter { field.fits(it) && clear(m, it, others, layout) }
                .minByOrNull { (it - here).length } ?: continue
            val moved = place(m, spot, true)
            result[m.id] = moved
            placed += moved
        }
        return config.copy(hives = config.hives.map { result.getValue(it.id) })
    }

    /** Turns free-hand mode on: every hive keeps the exact spot it has on the grid. */
    fun toFreeHand(config: LauncherConfig): LauncherConfig {
        if (config.layout.freeHand) return config
        return config.copy(
            layout = config.layout.copy(freeHand = true),
            hives = config.hives.map { place(it, Pt.of(it.cell), true) },
        )
    }

    /** Back to the grid: each hive takes the nearest free cell to where it was, nearest the middle first. */
    fun toGrid(config: LauncherConfig, field: Field): LauncherConfig {
        if (!config.layout.freeHand) return config
        val grid = config.layout.copy(freeHand = false)
        val order = config.hives.sortedBy { pos(it, true).length }
        val placed = ArrayList<HiveConfig>()
        for (h in order) {
            val p = pos(h, true)
            val from = Axial.round(p.x, p.y)
            val c = nearestFreeCell(h, from, placed, grid, field, maxRadius = 40)
                ?: nearestFreeCell(h, from, placed, grid, Field.UNBOUNDED, maxRadius = 60)
                ?: from
            placed += h.copy(fx = null, fy = null).at(c)
        }
        val byId = placed.associateBy { it.id }
        return config.copy(layout = grid, hives = config.hives.map { byId.getValue(it.id) })
    }

    /** Hives that touch (or nearly touch) each other, for games that spread across neighbours. */
    fun neighbours(config: LauncherConfig): Map<Int, Set<Int>> {
        val layout = config.layout
        val out = config.hives.associate { it.id to HashSet<Int>() }
        val hives = config.hives
        for (i in hives.indices) for (j in i + 1 until hives.size) {
            val a = hives[i]
            val b = hives[j]
            val d = (pos(a, layout) - pos(b, layout)).length
            if (d <= dockDistance(rho(a, layout), rho(b, layout), layout) * 1.15f) {
                out.getValue(a.id) += b.id
                out.getValue(b.id) += a.id
            }
        }
        return out
    }

    // ---- groups -----------------------------------------------------------------------------------

    /** [id] and every hive grouped with it. */
    fun groupOf(config: LauncherConfig, id: Int): Set<Int> {
        val g = config.hiveOrNull(id)?.group ?: return setOf(id)
        return config.hives.filter { it.group == g }.map { it.id }.toSet()
    }

    /** Groups [ids] (at least two). Hives that were in other groups leave them. */
    fun makeGroup(config: LauncherConfig, ids: Set<Int>): LauncherConfig {
        if (ids.size < 2) return config
        val id = (config.hives.mapNotNull { it.group }.maxOrNull() ?: 0) + 1
        return cleanGroups(config.copy(hives = config.hives.map { if (it.id in ids) it.copy(group = id) else it }))
    }

    /** Dissolves the groups that [ids] belong to. */
    fun ungroup(config: LauncherConfig, ids: Set<Int>): LauncherConfig {
        val groups = config.hives.filter { it.id in ids }.mapNotNull { it.group }.toSet()
        return config.copy(hives = config.hives.map { val g = it.group; if (g != null && g in groups) it.copy(group = null) else it })
    }

    /** A group needs two hives: a group left with one is dissolved. */
    fun cleanGroups(config: LauncherConfig): LauncherConfig {
        val counts = config.hives.mapNotNull { it.group }.groupingBy { it }.eachCount()
        if (counts.values.all { it >= 2 }) return config
        return config.copy(hives = config.hives.map { h -> if (h.group != null && (counts[h.group] ?: 0) < 2) h.copy(group = null) else h })
    }
}
