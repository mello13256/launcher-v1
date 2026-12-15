package com.hexa.core.layout

import com.hexa.core.model.CENTER_HIVE_ID
import com.hexa.core.model.DefaultConfig
import com.hexa.core.model.HiveConfig
import com.hexa.core.model.LauncherAction
import com.hexa.core.model.LauncherConfig
import com.hexa.core.model.MAX_HIVES

/**
 * Re-arranging only ever changes the position of a hive (and, for add/delete, the hive list).
 * Apps, colours, images and combinations are attached to the hive id, so they travel with the hive.
 *
 * Hives never overlap, whatever their sizes ([Placement]): a bigger hive keeps the cells around
 * it, and hives in the way are pushed to the nearest free place. [Field] tells what is visible on
 * this screen; it is the screen's [FieldGeometry]. The overloads taking `fits` are for the grid only.
 */
object Arrangement {

    sealed interface MoveResult {
        data class Moved(val config: LauncherConfig, val swappedWith: Int?) : MoveResult
        data class Rejected(val reason: String) : MoveResult
    }

    private const val NO_ROOM = "Não há espaço para isso aqui"

    /**
     * Moves one hive to [target]. A hive of the same cell swaps into the moved hive's old place;
     * a cell that a bigger neighbour reaches into sends the hive to the nearest free cell.
     */
    fun move(config: LauncherConfig, hiveId: Int, target: Cell, field: Field): MoveResult {
        val hive = config.hiveOrNull(hiveId) ?: return MoveResult.Rejected("Colmeia inexistente")
        if (!field.fits(target)) return MoveResult.Rejected("Essa posição fica fora do ecrã")
        if (hive.cell == target) return MoveResult.Moved(config, null)
        val occupant = config.hiveAt(target.q, target.r)?.takeIf { it.id != hiveId }
        val from = hive.cell
        if (occupant != null) {
            val swapped = config.copy(
                hives = config.hives.map {
                    when (it.id) {
                        hiveId -> it.at(target)
                        occupant.id -> it.at(from)
                        else -> it
                    }
                },
            )
            val settled = Placement.settle(swapped, setOf(hiveId), field) ?: return MoveResult.Rejected(NO_ROOM)
            return MoveResult.Moved(settled, occupant.id)
        }
        // An empty cell inside a bigger hive's reach: the nearest cell that is really free.
        val others = config.hives.filter { it.id != hiveId }
        val cell = Placement.nearestFreeCell(hive, target, others, config.layout, field, maxRadius = 3)
            ?: return MoveResult.Rejected(NO_ROOM)
        return MoveResult.Moved(config.withHive(hiveId) { it.at(cell) }, null)
    }

    fun move(config: LauncherConfig, hiveId: Int, target: Cell, fits: (Cell) -> Boolean): MoveResult =
        move(config, hiveId, target, Field.ofCells(fits))

    /**
     * Moves the hives [ids] together by [delta]. Hives outside the group that are in the way swap
     * into the cells the group leaves free, so nothing is ever lost or stacked.
     */
    fun moveGroup(config: LauncherConfig, ids: Set<Int>, delta: Cell, field: Field): MoveResult {
        if (ids.isEmpty() || delta == Cell.ORIGIN) return MoveResult.Moved(config, null)
        val group = config.hives.filter { it.id in ids }
        val targets = group.associate { it.id to it.cell + delta }
        if (targets.values.any { !field.fits(it) }) return MoveResult.Rejected("O grupo não cabe nessa posição")
        val targetSet = targets.values.toSet()
        val freed = ArrayDeque(group.map { it.cell }.filter { it !in targetSet }.sortedWith(compareBy({ it.r }, { it.q })))
        val displaced = config.hives
            .filter { it.id !in ids && it.cell in targetSet }
            .sortedWith(compareBy({ it.cell.r }, { it.cell.q }))
        val newCells = HashMap<Int, Cell>(targets)
        for (h in displaced) newCells[h.id] = freed.removeFirst()
        val moved = config.copy(hives = config.hives.map { h -> newCells[h.id]?.let { h.at(it) } ?: h })
        val settled = Placement.settle(moved, ids, field) ?: return MoveResult.Rejected(NO_ROOM)
        return MoveResult.Moved(settled, null)
    }

    fun moveGroup(config: LauncherConfig, ids: Set<Int>, delta: Cell, fits: (Cell) -> Boolean): MoveResult =
        moveGroup(config, ids, delta, Field.ofCells(fits))

    /**
     * Brings the hives [ids] together into one compact cluster around the first of them (the
     * anchor stays put). On the grid the cluster grows ring by ring; in free-hand mode the hives
     * snap edge to edge.
     */
    fun join(config: LauncherConfig, ids: List<Int>, field: Field): LauncherConfig {
        if (config.layout.freeHand) return Placement.joinFree(config, ids, field)
        val group = ids.mapNotNull { config.hiveOrNull(it) }
        if (group.size < 2) return config
        val anchor = group.first().cell
        // The block of cells nearest the anchor (a spiral is always connected), anchor first.
        val target = (sequenceOf(anchor) + Cell.spiral(anchor, 40).filter { it != anchor && field.fits(it) })
            .take(group.size).toList()
        if (target.size < group.size) return config
        val targetSet = target.toSet()
        val groupIds = group.map { it.id }.toSet()
        val cells = HashMap<Int, Cell>()
        // Selected hives already inside the block stay where they are.
        val staying = group.filter { it.cell in targetSet }
        val moving = group.filter { it.cell !in targetSet }.sortedBy { it.cell.distance(anchor) }
        val openCells = target.filter { c -> staying.none { it.cell == c } }
        val vacated = moving.map { it.cell }.toMutableList()
        moving.forEachIndexed { i, h -> cells[h.id] = openCells[i] }
        // Unselected hives in the block swap into the cells the moving hives left, nearest first.
        config.hives.filter { it.id !in groupIds && it.cell in targetSet }.forEach { h ->
            val to = vacated.minBy { it.distance(h.cell) }
            vacated.remove(to)
            cells[h.id] = to
        }
        val joined = config.copy(hives = config.hives.map { h -> cells[h.id]?.let { h.at(it) } ?: h })
        // Bigger hives in the cluster push the rest outwards; the anchor stays.
        return Placement.settle(joined, setOf(group.first().id), field, soft = groupIds) ?: joined
    }

    fun join(config: LauncherConfig, ids: List<Int>, fits: (Cell) -> Boolean): LauncherConfig =
        join(config, ids, Field.ofCells(fits))

    /** Nearest visible cell to [near] where a hive of size 1 overlaps nothing, or null when full. */
    fun freeCell(config: LauncherConfig, near: Cell, fits: (Cell) -> Boolean): Cell? =
        Placement.nearestFreeCell(HiveConfig(id = -1), near, config.hives, config.layout.copy(freeHand = false), Field.ofCells(fits), maxRadius = 40)

    sealed interface AddResult {
        data class Added(val config: LauncherConfig, val hiveId: Int) : AddResult
        data class Rejected(val reason: String) : AddResult
    }

    /** Adds an empty hive in the free place closest to [near]. */
    fun add(config: LauncherConfig, near: Cell, field: Field, template: HiveConfig? = null): AddResult {
        if (config.hives.size >= MAX_HIVES) return AddResult.Rejected("Máximo de $MAX_HIVES colmeias")
        val id = (config.hives.maxOfOrNull { it.id } ?: -1) + 1
        val base = template?.copy(tapAction = LauncherAction.None, longPressAction = LauncherAction.None, image = null, group = null)
            ?: HiveConfig(id = id, color = DefaultConfig.PALETTE[id % DefaultConfig.PALETTE.size], opacity = 0.82f)
        val fresh = base.copy(id = id, slot = -1)
        val layout = config.layout
        val hive = if (layout.freeHand) {
            val p = Placement.nearestFreePoint(fresh, Pt.of(near), config.hives, layout, field)
                ?: return AddResult.Rejected("Não há espaço livre no ecrã")
            Placement.place(fresh, p, true)
        } else {
            val cell = Placement.nearestFreeCell(fresh, near, config.hives, layout, field, maxRadius = 40)
                ?: return AddResult.Rejected("Não há espaço livre no ecrã")
            fresh.at(cell)
        }
        return AddResult.Added(config.copy(hives = config.hives + hive), id)
    }

    fun add(config: LauncherConfig, near: Cell, fits: (Cell) -> Boolean, template: HiveConfig? = null): AddResult =
        add(config, near, Field.ofCells(fits), template)

    /**
     * Deletes hives. Combinations that use them are deleted too, and actions that ran those
     * combinations fall back to no action instead of a dangling reference.
     */
    fun delete(config: LauncherConfig, ids: Set<Int>): LauncherConfig {
        if (ids.isEmpty()) return config
        val goneCombos = config.combos.filter { c -> c.hives.any { it in ids } }.map { it.id }.toSet()
        fun clean(a: LauncherAction) = if (a is LauncherAction.RunCombo && a.comboId in goneCombos) LauncherAction.None else a
        return Placement.cleanGroups(
            config.copy(
                hives = config.hives.filter { it.id !in ids }.map { it.copy(tapAction = clean(it.tapAction), longPressAction = clean(it.longPressAction)) },
                combos = config.combos.filter { it.id !in goneCombos },
            ),
        )
    }

    /** Swaps everything except the position (and group) between two hives. Combos follow the content. */
    fun swapContents(config: LauncherConfig, a: Int, b: Int): LauncherConfig {
        if (a == b) return config
        val ha = config.hive(a)
        val hb = config.hive(b)
        val hives = config.hives.map {
            when (it.id) {
                a -> hb.copy(id = a, q = ha.q, r = ha.r, fx = ha.fx, fy = ha.fy, group = ha.group)
                b -> ha.copy(id = b, q = hb.q, r = hb.r, fx = hb.fx, fy = hb.fy, group = hb.group)
                else -> it
            }
        }
        val combos = config.combos.map { c ->
            c.copy(hives = c.hives.map { h -> if (h == a) b else if (h == b) a else h })
        }
        val swapped = config.copy(hives = hives, combos = combos)
        return Placement.settle(swapped, emptySet(), Field.UNBOUNDED) ?: swapped
    }

    /**
     * Gathers every hive into a compact honeycomb around the middle of the screen, ring by ring:
     * the original centre hive (or the first one) in the middle, then the others by id. Bigger
     * hives get the room they need.
     */
    fun honeycomb(config: LauncherConfig): LauncherConfig {
        val order = config.hives.sortedWith(compareBy({ it.id != CENTER_HIVE_ID }, { it.id }))
        val grid = config.layout.copy(freeHand = false)
        val placed = ArrayList<HiveConfig>()
        for (h in order) {
            val c = Placement.nearestFreeCell(h, Cell.ORIGIN, placed, grid, Field.UNBOUNDED, maxRadius = 20) ?: Cell.ORIGIN
            placed += h.copy(fx = null, fy = null).at(c)
        }
        val byId = placed.associateBy { it.id }
        val freeHand = config.layout.freeHand
        return config.copy(
            hives = config.hives.map { h ->
                val g = byId.getValue(h.id)
                if (freeHand) Placement.place(g, Pt.of(g.cell), true) else g
            },
        )
    }

    /** Version 1 preset slot of a hive as a cell of the free grid. */
    fun cellOfSlot(spec: PresetSpec, slot: Int): Cell? {
        val pos = spec.slots.getOrNull(slot) ?: return null
        val q = pos.col - pos.row / 2f
        return Cell(Math.round(q), pos.row)
    }
}

fun HiveConfig.at(c: Cell): HiveConfig = copy(q = c.q, r = c.r)
