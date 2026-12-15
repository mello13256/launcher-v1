package com.hexa.core.persist

import com.hexa.core.combo.ComboMatcher
import com.hexa.core.layout.Arrangement
import com.hexa.core.layout.Cell
import com.hexa.core.layout.Field
import com.hexa.core.layout.Placement
import com.hexa.core.layout.Pt
import com.hexa.core.layout.LayoutPresets
import com.hexa.core.layout.at
import com.hexa.core.layout.cell
import com.hexa.core.model.CENTER_HIVE_ID
import com.hexa.core.model.CENTER_SLOT
import com.hexa.core.model.CONFIG_VERSION
import com.hexa.core.model.ComboSettings
import com.hexa.core.model.DefaultConfig
import com.hexa.core.model.HiveConfig
import com.hexa.core.model.InteractionSettings
import com.hexa.core.model.LauncherAction
import com.hexa.core.model.LauncherConfig
import com.hexa.core.model.MAX_HIVES
import com.hexa.core.model.TOTAL_HIVES
import kotlinx.serialization.json.Json

object ConfigCodec {

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        classDiscriminator = "type"
        coerceInputValues = true
    }

    fun encode(config: LauncherConfig): String = json.encodeToString(LauncherConfig.serializer(), config)

    /** Decodes and repairs a config. Throws on malformed JSON so callers can keep a backup. */
    fun decode(text: String): LauncherConfig = sanitize(json.decodeFromString(LauncherConfig.serializer(), text))

    /**
     * Repairs anything that would break the UI: duplicated hive ids or cells, combinations pointing
     * at nonexistent hives, out-of-range numbers. Never drops valid data. Version 1 files (hives in
     * fixed preset slots, exported by older versions) are migrated to the free grid here, so an old
     * backup imports into this version with every hive where it was.
     */
    fun sanitize(config: LauncherConfig): LauncherConfig {
        val migrated = if (config.version < 2 || config.hives.any { it.q == null || it.r == null }) migrateV1(config) else config

        val seen = HashSet<Int>()
        val hives = ArrayList<HiveConfig>()
        for (h in migrated.hives) {
            if (h.id < 0 || !seen.add(h.id) || hives.size >= MAX_HIVES) continue
            hives += clampHive(h)
        }
        val freeHand = migrated.layout.freeHand
        val placed = if (freeHand) {
            // Free-hand: every hive needs its own position (a missing one starts at its cell).
            hives.map { h -> if (h.fx == null || h.fy == null) Placement.place(h, Pt.of(h.cell), true) else h }
        } else {
            // Two hives in one cell: the later one moves to the nearest free cell.
            val used = HashSet<Cell>()
            hives.map { h ->
                var c = h.cell
                if (!used.add(c)) {
                    c = Cell.spiral(c, 60).first { it !in used }
                    used += c
                }
                h.copy(fx = null, fy = null).at(c)
            }
        }
        val ids = placed.map { it.id }.toSet()

        val seenIds = HashSet<String>()
        val combos = migrated.combos.filter { c ->
            c.hives.size in ComboMatcher.MIN_LENGTH..ComboMatcher.MAX_LENGTH &&
                c.hives.all { it in ids } &&
                c.action !is LauncherAction.RunCombo &&
                seenIds.add(c.id)
        }

        val layout = migrated.layout.let {
            it.copy(
                gap = it.gap.coerceIn(0f, 0.3f),
                centerScale = it.centerScale.coerceIn(1f, 1.4f),
                cornerRadius = it.cornerRadius.coerceIn(0f, 0.35f),
                scale = it.scale.coerceIn(0.6f, 1f),
                verticalBias = it.verticalBias.coerceIn(-1f, 1f),
                maxRadiusDp = it.maxRadiusDp.coerceIn(32f, 160f),
                cellDp = it.cellDp.coerceIn(24f, 90f),
            )
        }
        val widgetIds = HashSet<String>()
        val widgets = migrated.widgets.filter { widgetIds.add(it.id) }.map { w ->
            val ww = w.w.coerceIn(0.1f, 1f)
            val wh = w.h.coerceIn(0.05f, 1f)
            w.copy(w = ww, h = wh, x = w.x.coerceIn(0f, 1f - ww), y = w.y.coerceIn(0f, 1f - wh))
        }
        val repaired = migrated.copy(
            version = CONFIG_VERSION,
            hives = placed,
            combos = combos,
            layout = layout,
            widgets = widgets,
            widgetStyle = migrated.widgetStyle.let {
                it.copy(
                    blurRadiusDp = it.blurRadiusDp.coerceIn(4f, 40f),
                    glassOpacity = it.glassOpacity.coerceIn(0f, 1f),
                    cornerDp = it.cornerDp.coerceIn(0f, 40f),
                )
            },
            comboSettings = migrated.comboSettings.copy(
                windowMs = migrated.comboSettings.windowMs.coerceIn(ComboSettings.MIN_WINDOW_MS, ComboSettings.MAX_WINDOW_MS),
            ),
            animation = migrated.animation.copy(speed = migrated.animation.speed.coerceIn(0.5f, 1.5f)),
            background = migrated.background.copy(dim = migrated.background.dim.coerceIn(0f, 0.8f)),
            search = migrated.search.copy(
                maxResults = migrated.search.maxResults.coerceIn(3, 30),
                barOpacity = migrated.search.barOpacity.coerceIn(0f, 1f),
                freeY = migrated.search.freeY.coerceIn(0f, 1f),
            ),
            interaction = migrated.interaction.copy(
                holdMs = migrated.interaction.holdMs.coerceIn(InteractionSettings.MIN_HOLD_MS, InteractionSettings.MAX_HOLD_MS),
            ),
        )
        // Before version 3 hives could cover each other. Version 1 drew the centre hive a bit
        // bigger than its cell: it shrinks to touch its neighbours, so the picture stays the same.
        // Version 2 hives were made bigger on purpose: they keep their size and push the rest.
        val settled = when {
            config.version < 2 -> Placement.shrinkToFit(repaired)
            config.version < 3 -> Placement.settle(repaired, emptySet(), Field.UNBOUNDED) ?: Placement.shrinkToFit(repaired)
            else -> repaired
        }
        return Placement.cleanGroups(settled)
    }

    /**
     * Version 1 → 2: each hive's preset slot becomes its cell on the free grid (same picture as
     * before), the centre hive keeps its larger size, and missing hives of the old fixed set are
     * restored where the preset put them.
     */
    private fun migrateV1(config: LauncherConfig): LauncherConfig {
        val spec = LayoutPresets.of(config.layout.preset)
        val defaults = DefaultConfig.hives(config.layout.preset).associateBy { it.id }
        val byId = LinkedHashMap<Int, HiveConfig>()
        for (h in config.hives) if (h.id !in byId) byId[h.id] = h
        if (config.version < 2) for (id in 0 until TOTAL_HIVES) if (id !in byId) byId[id] = defaults.getValue(id)
        val used = HashSet<Cell>()
        val hives = byId.values.map { h ->
            if (h.q != null && h.r != null) return@map h.also { used += it.cell }
            val slot = if (h.id == CENTER_HIVE_ID && config.version < 2) CENTER_SLOT else h.slot
            val cell = Arrangement.cellOfSlot(spec, slot)?.takeIf { it !in used }
                ?: defaults[h.id]?.cell?.takeIf { it !in used }
                ?: Cell.spiral(Cell.ORIGIN, 60).first { it !in used }
            used += cell
            val size = if (h.id == CENTER_HIVE_ID && config.version < 2) {
                (h.sizeScale * config.layout.centerScale.coerceIn(1f, 1.4f)).coerceIn(0.5f, 1.8f)
            } else {
                h.sizeScale
            }
            h.copy(slot = -1, sizeScale = size).at(cell)
        }
        return config.copy(version = CONFIG_VERSION, hives = hives)
    }

    private fun clampHive(h: HiveConfig) = h.copy(
        fx = h.fx?.takeIf { it.isFinite() }?.coerceIn(-80f, 80f),
        fy = h.fy?.takeIf { it.isFinite() }?.coerceIn(-80f, 80f),
        group = h.group?.takeIf { it > 0 },
        symbol = h.symbol?.take(40),
        opacity = h.opacity.coerceIn(0f, 1f),
        iconScale = h.iconScale.coerceIn(0.3f, 0.9f),
        sizeScale = h.sizeScale.coerceIn(0.5f, 1.8f),
        outlineWidth = h.outlineWidth.coerceIn(0f, 6f),
        image = h.image?.let { it.copy(zoom = it.zoom.coerceIn(1f, 4f), offsetX = it.offsetX.coerceIn(-1f, 1f), offsetY = it.offsetY.coerceIn(-1f, 1f)) },
    )
}
