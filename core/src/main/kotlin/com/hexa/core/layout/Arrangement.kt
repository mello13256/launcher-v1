package com.hexa.core.layout

import com.hexa.core.model.DefaultConfig
import com.hexa.core.model.HiveConfig
import com.hexa.core.model.LauncherAction
import com.hexa.core.model.LauncherConfig
import com.hexa.core.model.MAX_HIVES

/**
 * Re-arranging only ever changes the cell of a hive (and, for add/delete, the hive list). Apps,
 * colours, images and combinations are attached to the hive id, so they travel with the hive.
 *
 * [fits] tells whether a cell is visible on this screen; it comes from [FieldGeometry.fits].
 */
object Arrangement {

    sealed interface MoveResult {
        data class Moved(val config: LauncherConfig, val swappedWith: Int?) : MoveResult
        data class Rejected(val reason: String) : MoveResult
    }

    /** Moves one hive to [target]; a hive already there takes the moved hive's old cell. */
    fun move(config: LauncherConfig, hiveId: Int, target: Cell, fits: (Cell) -> Boolean): MoveResult {
        val hive = config.hiveOrNull(hiveId) ?: return MoveResult.Rejected("Colmeia inexistente")
        if (!fits(target)) return MoveResult.Rejected("Essa posição fica fora do ecrã")
        if (hive.cell == target) return MoveResult.Moved(config, null)
        val occupant = config.hiveAt(target.q, target.r)
        val from = hive.cell
        val hives = config.hives.map {
            when (it.id) {
                hiveId -> it.at(target)
                occupant?.id -> it.at(from)
                else -> it
            }
        }
        return MoveResult.Moved(config.copy(hives = hives), occupant?.id)
    }

    /**
     * Moves the hives [ids] together by [delta]. Hives outside the group that are in the way swap
     * into the cells the group leaves free, so nothing is ever lost or stacked.
     */
    fun moveGroup(config: LauncherConfig, ids: Set<Int>, delta: Cell, fits: (Cell) -> Boolean): MoveResult {
        if (ids.isEmpty() || delta == Cell.ORIGIN) return MoveResult.Moved(config, null)
        val group = config.hives.filter { it.id in ids }
        val targets = group.associate { it.id to it.cell + delta }
        if (targets.values.any { !fits(it) }) return MoveResult.Rejected("O grupo não cabe nessa posição")
        val targetSet = targets.values.toSet()
        val freed = ArrayDeque(group.map { it.cell }.filter { it !in targetSet }.sortedWith(compareBy({ it.r }, { it.q })))
        val displaced = config.hives
            .filter { it.id !in ids && it.cell in targetSet }
            .sortedWith(compareBy({ it.cell.r }, { it.cell.q }))
        val newCells = HashMap<Int, Cell>(targets)
        for (h in displaced) newCells[h.id] = freed.removeFirst()
        return MoveResult.Moved(config.copy(hives = config.hives.map { h -> newCells[h.id]?.let { h.at(it) } ?: h }), null)
    }

    /**
     * Brings the hives [ids] together into one compact cluster around the first of them (the
     * anchor stays put); the cluster grows ring by ring into free cells.
     */
    fun join(config: LauncherConfig, ids: List<Int>, fits: (Cell) -> Boolean): LauncherConfig {
        val group = ids.mapNotNull { config.hiveOrNull(it) }
        if (group.size < 2) return config
        val anchor = group.first().cell
        val others = config.hives.filter { it.id !in ids }.map { it.cell }.toSet()
        val free = Cell.spiral(anchor, 40).filter { fits(it) && it !in others }.take(group.size).toList()
        if (free.size < group.size) return config
        // The anchor keeps its cell; the others take the nearest remaining cells, nearest first.
        val rest = group.drop(1).sortedBy { it.cell.distance(anchor) }
        val cells = HashMap<Int, Cell>()
        cells[group.first().id] = anchor
        val available = free.filter { it != anchor }
        rest.forEachIndexed { i, h -> cells[h.id] = available[i] }
        return config.copy(hives = config.hives.map { h -> cells[h.id]?.let { h.at(it) } ?: h })
    }

    /** Nearest free visible cell to [near], or null when the screen is full. */
    fun freeCell(config: LauncherConfig, near: Cell, fits: (Cell) -> Boolean): Cell? {
        val used = config.hives.map { it.cell }.toSet()
        return Cell.spiral(near, 40).firstOrNull { fits(it) && it !in used }
    }

    sealed interface AddResult {
        data class Added(val config: LauncherConfig, val hiveId: Int) : AddResult
        data class Rejected(val reason: String) : AddResult
    }

    /** Adds an empty hive in the free cell closest to [near]. */
    fun add(config: LauncherConfig, near: Cell, fits: (Cell) -> Boolean, template: HiveConfig? = null): AddResult {
        if (config.hives.size >= MAX_HIVES) return AddResult.Rejected("Máximo de $MAX_HIVES colmeias")
        val cell = freeCell(config, near, fits) ?: return AddResult.Rejected("Não há espaço livre no ecrã")
        val id = (config.hives.maxOfOrNull { it.id } ?: -1) + 1
        val base = template?.copy(tapAction = LauncherAction.None, longPressAction = LauncherAction.None, image = null)
            ?: HiveConfig(id = id, color = DefaultConfig.PALETTE[id % DefaultConfig.PALETTE.size], opacity = 0.82f)
        val hive = base.copy(id = id, slot = -1).at(cell)
        return AddResult.Added(config.copy(hives = config.hives + hive), id)
    }

    /**
     * Deletes hives. Combinations that use them are deleted too, and actions that ran those
     * combinations fall back to no action instead of a dangling reference.
     */
    fun delete(config: LauncherConfig, ids: Set<Int>): LauncherConfig {
        if (ids.isEmpty()) return config
        val goneCombos = config.combos.filter { c -> c.hives.any { it in ids } }.map { it.id }.toSet()
        fun clean(a: LauncherAction) = if (a is LauncherAction.RunCombo && a.comboId in goneCombos) LauncherAction.None else a
        return config.copy(
            hives = config.hives.filter { it.id !in ids }.map { it.copy(tapAction = clean(it.tapAction), longPressAction = clean(it.longPressAction)) },
            combos = config.combos.filter { it.id !in goneCombos },
        )
    }

    /** Swaps everything except the position between two hives. Combos follow the content. */
    fun swapContents(config: LauncherConfig, a: Int, b: Int): LauncherConfig {
        if (a == b) return config
        val ha = config.hive(a)
        val hb = config.hive(b)
        val hives = config.hives.map {
            when (it.id) {
                a -> hb.copy(id = a, q = ha.q, r = ha.r)
                b -> ha.copy(id = b, q = hb.q, r = hb.r)
                else -> it
            }
        }
        val combos = config.combos.map { c ->
            c.copy(hives = c.hives.map { h -> if (h == a) b else if (h == b) a else h })
        }
        return config.copy(hives = hives, combos = combos)
    }

    /** Version 1 preset slot of a hive as a cell of the free grid. */
    fun cellOfSlot(spec: PresetSpec, slot: Int): Cell? {
        val pos = spec.slots.getOrNull(slot) ?: return null
        val q = pos.col - pos.row / 2f
        return Cell(Math.round(q), pos.row)
    }
}

fun HiveConfig.at(c: Cell): HiveConfig = copy(q = c.q, r = c.r)
