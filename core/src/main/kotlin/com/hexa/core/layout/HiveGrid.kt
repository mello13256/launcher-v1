package com.hexa.core.layout

import com.hexa.core.model.HiveConfig
import com.hexa.core.model.LayoutConfig
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A cell of the home grid in axial coordinates (pointy-top hexagons). */
data class Cell(val q: Int, val r: Int) {
    operator fun plus(o: Cell) = Cell(q + o.q, r + o.r)
    operator fun minus(o: Cell) = Cell(q - o.q, r - o.r)

    /** Number of steps to [o] on the grid. */
    fun distance(o: Cell): Int {
        val dq = q - o.q
        val dr = r - o.r
        return (abs(dq) + abs(dr) + abs(dq + dr)) / 2
    }

    fun neighbours(): List<Cell> = DIRECTIONS.map { this + it }

    companion object {
        val ORIGIN = Cell(0, 0)
        val DIRECTIONS = listOf(Cell(1, 0), Cell(1, -1), Cell(0, -1), Cell(-1, 0), Cell(-1, 1), Cell(0, 1))

        /** Cells of the ring at [radius] steps around [center] (the centre itself for radius 0). */
        fun ring(center: Cell, radius: Int): List<Cell> {
            if (radius == 0) return listOf(center)
            val out = ArrayList<Cell>(6 * radius)
            var c = center + Cell(DIRECTIONS[4].q * radius, DIRECTIONS[4].r * radius)
            for (side in 0 until 6) {
                repeat(radius) {
                    out += c
                    c += DIRECTIONS[side]
                }
            }
            return out
        }

        /** Cells ordered by distance from [center], ring by ring, up to [maxRadius]. */
        fun spiral(center: Cell, maxRadius: Int): Sequence<Cell> = sequence {
            for (k in 0..maxRadius) yieldAll(ring(center, k))
        }
    }
}

val HiveConfig.cell: Cell get() = Cell(q ?: 0, r ?: 0)

object Axial {
    /** Centre of [c] in units of the cell radius, relative to the origin cell. */
    fun unitX(c: Cell): Float = SQRT3 * (c.q + c.r / 2f)
    fun unitY(c: Cell): Float = 1.5f * c.r

    /** Nearest cell to a point given in units of the cell radius (cube rounding). */
    fun round(ux: Float, uy: Float): Cell {
        val fq = (SQRT3 / 3f * ux - uy / 3f)
        val fr = (2f / 3f * uy)
        val fs = -fq - fr
        var q = fq.roundToInt()
        var r = fr.roundToInt()
        val s = fs.roundToInt()
        val dq = abs(q - fq)
        val dr = abs(r - fr)
        val ds = abs(s - fs)
        if (dq > dr && dq > ds) q = -r - s else if (dr > ds) r = -q - s
        return Cell(q, r)
    }
}

/**
 * Where the grid is on screen. [cell] is the distance from a cell centre to its corners (the
 * hexagon radius including half of the gap); [drawn] is the radius of a hexagon at size 1.
 * Cell (0, 0) is centred at ([cx], [cy]). With [freeHand] hives are placed by their own
 * free-hand position instead of their cell.
 */
data class FieldGeometry(
    val cell: Float,
    val drawn: Float,
    val cx: Float,
    val cy: Float,
    val width: Float,
    val height: Float,
    val freeHand: Boolean = false,
) : Field {
    fun x(c: Cell): Float = cx + Axial.unitX(c) * cell
    fun y(c: Cell): Float = cy + Axial.unitY(c) * cell

    /** Centre of [h] on screen. */
    fun xOf(h: HiveConfig): Float = cx + Placement.pos(h, freeHand).x * cell
    fun yOf(h: HiveConfig): Float = cy + Placement.pos(h, freeHand).y * cell

    /** A screen point in cell radii from the middle of the field. */
    fun toUnits(x: Float, y: Float): Pt = Pt((x - cx) / cell, (y - cy) / cell)

    /** True when a size-1 hexagon centred at [p] (cell radii) is inside the field. */
    override fun fits(p: Pt): Boolean {
        val px = cx + p.x * cell
        val py = cy + p.y * cell
        val hw = drawn * SQRT3 / 2f
        return px - hw >= -0.5f && px + hw <= width + 0.5f && py - drawn >= -0.5f && py + drawn <= height + 0.5f
    }

    fun radiusOf(hive: HiveConfig): Float = drawn * hive.sizeScale

    /** Nearest cell to a point. */
    fun cellAt(x: Float, y: Float): Cell = Axial.round((x - cx) / cell, (y - cy) / cell)

    /** True when the whole hexagon of [c] (at size 1) is inside the field. */
    override fun fits(c: Cell): Boolean = fits(Pt.of(c))

    /** Every cell whose hexagon fits in the field. */
    fun cells(): List<Cell> {
        val maxR = (height / (1.5f * cell)).toInt() + 2
        val maxQ = (width / (SQRT3 * cell)).toInt() + maxR + 2
        val out = ArrayList<Cell>()
        for (r in -maxR..maxR) for (q in -maxQ..maxQ) {
            val c = Cell(q, r)
            if (fits(c)) out += c
        }
        return out
    }

    /**
     * The hive under ([x], [y]). Each hive answers inside its own hexagon, enlarged to the whole
     * cell so the gaps between neighbours are never dead; where enlarged hexagons overlap, the
     * nearest centre (relative to size) wins.
     */
    fun hiveAt(hives: List<HiveConfig>, x: Float, y: Float): HiveConfig? {
        var best: HiveConfig? = null
        var bestScore = Float.MAX_VALUE
        for (h in hives) {
            val hx = xOf(h)
            val hy = yOf(h)
            val reach = max(radiusOf(h), cell * min(1f, h.sizeScale.coerceAtLeast(0.75f))) * 1.04f
            if (!HexMath.contains(x - hx, y - hy, reach, true)) continue
            val score = hypot(x - hx, y - hy) / reach
            if (score < bestScore) {
                bestScore = score
                best = h
            }
        }
        return best
    }
}

object HiveGridEngine {

    /**
     * Lays the grid out in a [width]x[height] px field. The cell size comes from
     * [LayoutConfig.cellDp], limited by [LayoutConfig.maxRadiusDp], and shrinks when the hives
     * would not fit, so no hive ever ends up off-screen (positions themselves never change).
     */
    fun compute(hives: List<HiveConfig>, layout: LayoutConfig, width: Float, height: Float, density: Float): FieldGeometry {
        val gap = layout.gap.coerceIn(0f, 0.3f)
        val drawnFactor = 1f / (1f + gap)
        val maxCell = layout.maxRadiusDp.coerceIn(32f, 160f) * density / drawnFactor
        var cell = (layout.cellDp.coerceIn(24f, 90f) * density).coerceAtMost(maxCell)
        if (hives.isNotEmpty()) {
            // Extent of the composition in cell units, from the centre of the field.
            var ext = 0f
            var extY = 0f
            for (h in hives) {
                val p = Placement.pos(h, layout.freeHand)
                val s = h.sizeScale.coerceIn(0.5f, 1.8f) * drawnFactor
                ext = max(ext, abs(p.x) + s * SQRT3 / 2f)
                extY = max(extY, abs(p.y) + s)
            }
            val fit = min(width / 2f / ext, height / 2f / extY)
            cell = min(cell, fit)
        }
        cell = cell.coerceAtLeast(1f)
        return FieldGeometry(cell, cell * drawnFactor, width / 2f, height / 2f, width, height, layout.freeHand)
    }
}
