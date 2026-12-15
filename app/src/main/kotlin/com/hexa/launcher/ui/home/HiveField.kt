package com.hexa.launcher.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hexa.core.apps.TargetStatus
import com.hexa.core.layout.Cell
import com.hexa.core.layout.FieldGeometry
import com.hexa.core.layout.Placement
import com.hexa.core.layout.Pt
import com.hexa.core.layout.SQRT3
import com.hexa.core.layout.cell
import com.hexa.core.model.HiveConfig
import com.hexa.core.model.LauncherConfig
import com.hexa.launcher.ui.hex.HexPaths
import com.hexa.launcher.ui.hex.HiveDecor
import com.hexa.launcher.ui.hex.drawGlyph
import com.hexa.launcher.ui.hex.drawSymbol
import com.hexa.launcher.ui.hex.drawHive
import com.hexa.launcher.ui.theme.LocalAnim
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** What a touch on the field does. */
enum class FieldMode { NORMAL, EDIT, LOCKED, GAME }

/** Touch feedback state, read only in the draw phase so it never recomposes the field. */
@Stable
private class FieldTouchState {
    var pressedHive by mutableIntStateOf(-1)
    val press = Animatable(0f)
    /** Hives being dragged (one, or the whole selection) and the finger offset. */
    var dragHives by mutableStateOf<Set<Int>>(emptySet())
    var dragOffset by mutableStateOf(Offset.Zero)
    /** Cell under the finger for the hive that was grabbed. */
    var dropCell by mutableStateOf<Cell?>(null)
    var dragAnchor by mutableStateOf<Cell?>(null)
    /** Free-hand: where the dragged hives would land (screen, field coordinates); empty if nowhere. */
    var freePreview by mutableStateOf<Map<Int, Offset>>(emptyMap())
    var flashHives by mutableStateOf<List<Int>>(emptyList())
    val flash = Animatable(0f)
}

/**
 * The hive composition: one canvas for all hexagons plus one gesture handler covering the whole
 * home screen (so long-press and swipe-up work on empty space too). Hives sit on a free hexagonal
 * grid; moving, adding and removing them animates without ever delaying a touch.
 */
@Composable
fun HiveField(
    vm: HomeViewModel,
    config: LauncherConfig,
    geometry: FieldGeometry,
    origin: Offset,
    mode: FieldMode,
    modifier: Modifier = Modifier,
) {
    val touch = remember { FieldTouchState() }
    val scope = rememberCoroutineScope()
    val anim = LocalAnim.current
    val density = LocalDensity.current

    val cfg by rememberUpdatedState(config)
    val geo by rememberUpdatedState(geometry)
    val org by rememberUpdatedState(origin)
    val currentMode by rememberUpdatedState(mode)
    val swipeThreshold = with(density) { 56.dp.toPx() }
    val releaseMs = anim.duration(140)
    val selected = vm.selected
    val game = vm.game

    // ---- animated positions: hives glide to new cells and new hives grow in --------------------
    val target = remember(config.hives, geometry) { config.hives.associate { it.id to Offset(geometry.xOf(it), geometry.yOf(it)) } }
    // Grid cells where a hive of size 1 would fit without touching anyone (bigger hives keep more room).
    val freeCells = remember(config.hives, geometry, mode) {
        if (mode != FieldMode.EDIT || config.layout.freeHand) emptyList()
        else {
            val probe = com.hexa.core.model.HiveConfig(id = -1)
            val layout = config.layout
            geometry.cells().filter { c ->
                config.hives.none { h -> Placement.overlaps(Pt.of(c), Placement.rho(probe, layout), Placement.pos(h, layout), Placement.rho(h, layout)) }
            }
        }
    }
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val move = remember { Animatable(1f) }
    val animateMoves = anim.enabled && config.animation.moves
    LaunchedEffect(target) {
        if (!animateMoves || to.isEmpty()) {
            from = target
            to = target
            move.snapTo(1f)
            return@LaunchedEffect
        }
        // Start from where each hive is drawn right now (mid-animation included).
        val t = move.value
        from = to.mapValues { (id, end) -> from[id]?.let { lerp(it, end, t) } ?: end }
        to = target
        move.snapTo(0f)
        move.animateTo(1f, tween(anim.duration(260), easing = FastOutSlowInEasing))
    }

    // Selection glow: a slow pulse, drawn only when something is selected.
    val glowOn = config.animation.selectionGlow && anim.enabled && selected.isNotEmpty()
    val pulse = if (glowOn) {
        rememberInfiniteTransition(label = "glow").animateFloat(0.35f, 0.9f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "glow").value
    } else {
        0.7f
    }

    val paths = remember(config.hives, geometry, config.layout.cornerRadius) {
        config.hives.associate { h -> h.id to hexPath(geometry.radiusOf(h), config.layout.cornerRadius) }
    }
    val cellPath = remember(geometry, config.layout.cornerRadius) { hexPath(geometry.drawn * 0.92f, config.layout.cornerRadius) }

    LaunchedEffect(vm) {
        vm.flash.collect { hives ->
            touch.flashHives = hives
            if (anim.enabled) {
                touch.flash.snapTo(1f)
                touch.flash.animateTo(0f, tween(anim.duration(380)))
            } else {
                touch.flash.snapTo(1f)
                kotlinx.coroutines.delay(200)
                touch.flash.snapTo(0f)
            }
        }
    }

    fun press(id: Int) {
        touch.pressedHive = id
        scope.launch { touch.press.snapTo(1f) }
    }

    fun release() {
        scope.launch {
            if (releaseMs > 0) touch.press.animateTo(0f, tween(releaseMs)) else touch.press.snapTo(0f)
            touch.pressedHive = -1
        }
    }

    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f) }
    val textPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        }
    }
    val pending by vm.pending.collectAsState()

    Box(
        modifier
            .fillMaxSize()
            .pointerInput(vm) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val g = geo
                    val c = cfg
                    val o = org
                    val hive = g.hiveAt(c.hives, down.position.x - o.x, down.position.y - o.y)
                    // Never shorter than the system value, never shorter than the user's setting:
                    // some phones report tiny values that turned taps into long presses.
                    val holdMs = max(viewConfiguration.longPressTimeoutMillis, c.interaction.holdMs.toLong())

                    when (currentMode) {
                        FieldMode.LOCKED -> {
                            // Each tap counts on its own, like keys of a keypad.
                            if (hive != null) {
                                press(hive.id)
                                val up = trackUntilUp(down.id)
                                release()
                                if (up != null) vm.onLockTap(hive.id)
                            } else {
                                trackUntilUp(down.id)
                            }
                            return@awaitEachGesture
                        }
                        FieldMode.GAME -> {
                            // Games react on finger-down: speed matters more than cancelling.
                            if (hive != null) {
                                press(hive.id)
                                vm.game?.onTap(hive.id)
                                trackUntilUp(down.id)
                                release()
                            } else {
                                trackUntilUp(down.id)
                            }
                            return@awaitEachGesture
                        }
                        FieldMode.EDIT -> {
                            if (hive == null) {
                                val up = trackUntilUp(down.id)
                                if (up != null && !vm.multiSelect) vm.selectHive(null)
                                return@awaitEachGesture
                            }
                            val start = down.position
                            var dragging = false
                            var longPressed = false
                            val group = vm.dragSetFor(hive.id)
                            val freeHand = c.layout.freeHand
                            fun units(d: Offset) = Pt(d.x / g.cell, d.y / g.cell)
                            val onMove: (PointerInputChange) -> Unit = { change ->
                                val d = change.position - start
                                if (!dragging && d.getDistance() > viewConfiguration.touchSlop) {
                                    dragging = true
                                    touch.dragHives = group
                                    touch.dragAnchor = hive.cell
                                }
                                if (dragging) {
                                    touch.dragOffset = d
                                    if (freeHand) {
                                        // Where the group would land, snapped to nearby edges.
                                        touch.freePreview = Placement.moveFree(cfg, group, units(d), g)
                                            ?.let { moved -> group.associateWith { id -> moved.hive(id).let { Offset(g.xOf(it), g.yOf(it)) } } }
                                            ?: emptyMap()
                                    } else {
                                        touch.dropCell = g.cellAt(g.xOf(hive) + d.x, g.yOf(hive) + d.y)
                                    }
                                    change.consume()
                                }
                            }
                            var up: PointerInputChange? = null
                            val done = withTimeoutOrNull(holdMs) { up = trackUntilUp(down.id, onMove); true }
                            if (done == null && !dragging) {
                                longPressed = true
                                vm.onEditLongPress(hive.id)
                                up = trackUntilUp(down.id, onMove)
                            }
                            if (dragging) {
                                val drop = touch.dropCell
                                val offset = touch.dragOffset
                                touch.dragHives = emptySet()
                                touch.dragOffset = Offset.Zero
                                touch.dropCell = null
                                touch.dragAnchor = null
                                touch.freePreview = emptyMap()
                                if (up != null) {
                                    if (freeHand) vm.moveFree(group, units(offset))
                                    else if (drop != null) {
                                        if (group.size > 1) vm.moveGroup(group, drop - hive.cell) else vm.moveHive(hive.id, drop)
                                    }
                                }
                            } else if (up != null && !longPressed) {
                                vm.onEditTap(hive.id)
                            }
                            return@awaitEachGesture
                        }
                        FieldMode.NORMAL -> Unit
                    }

                    if (hive == null) {
                        // Empty space: swipe up opens search, long press enters edit mode.
                        val start = down.position
                        var moved = false
                        var swiped = false
                        val finished = withTimeoutOrNull(holdMs) {
                            trackUntilUp(down.id) { change ->
                                val d = change.position - start
                                if (d.getDistance() > viewConfiguration.touchSlop) moved = true
                                if (!swiped && d.y < -swipeThreshold && abs(d.y) > abs(d.x) * 1.3f) {
                                    swiped = true
                                    if (cfg.search.swipeUpOpensSearch) vm.openSearch()
                                }
                            }
                            true
                        }
                        if (finished == null) {
                            if (!moved && !swiped) vm.onBackgroundLongPress()
                            trackUntilUp(down.id)
                        }
                        return@awaitEachGesture
                    }

                    press(hive.id)
                    if (vm.triggersOnPress(hive.id)) {
                        // Fastest path: act on finger-down; nothing can follow from this hive.
                        vm.onHiveTap(hive.id, down.uptimeMillis)
                        trackUntilUp(down.id)
                        release()
                        return@awaitEachGesture
                    }

                    val path = arrayListOf(hive.id)
                    var lastHive = hive.id
                    var moved = false
                    val start = down.position
                    val onMove: (PointerInputChange) -> Unit = { change ->
                        if ((change.position - start).getDistance() > viewConfiguration.touchSlop) moved = true
                        val h = g.hiveAt(c.hives, change.position.x - o.x, change.position.y - o.y)
                        if (h != null && h.id != lastHive) {
                            path += h.id
                            lastHive = h.id
                            touch.pressedHive = h.id
                        }
                    }
                    var up: PointerInputChange? = null
                    var ended = false
                    val inTime = withTimeoutOrNull(holdMs) {
                        up = trackUntilUp(down.id, onMove)
                        ended = true
                    }
                    if (inTime == null && !ended) {
                        if (path.size == 1 && !moved) {
                            // Held still: decide now (the finger may still be down).
                            release()
                            vm.onHiveLongPress(hive.id)
                            trackUntilUp(down.id)
                            return@awaitEachGesture
                        }
                        up = trackUntilUp(down.id, onMove)
                    }
                    release()
                    val u = up ?: return@awaitEachGesture // cancelled (system gesture, etc.)
                    if (path.size == 1) vm.onHiveTap(hive.id, u.uptimeMillis) else vm.onHiveSwipe(path, u.uptimeMillis)
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val icons = vm.editor.visuals.icons
            val images = vm.editor.visuals.images
            val status = vm.editor.visuals.status
            val pressed = touch.pressedHive
            val pressValue = touch.press.value
            val flash = touch.flash.value
            val flashHives = touch.flashHives
            val dragHives = touch.dragHives
            val t = move.value
            val editing = mode == FieldMode.EDIT
            val gameVisuals = game?.visuals

            translate(origin.x, origin.y) {
                if (editing) drawFreeCells(geometry, config.hives, freeCells, cellPath, touch, dash)
                for (hive in config.hives) {
                    if (hive.id in dragHives) continue
                    val end = to[hive.id] ?: target.getValue(hive.id)
                    val startPos = from[hive.id]
                    val pos = if (startPos == null) end else lerp(startPos, end, t)
                    val grow = if (startPos == null && animateMoves) t else 1f
                    val path = paths[hive.id] ?: continue
                    scale(grow, pos) {
                        translate(pos.x, pos.y) {
                            if (gameVisuals != null) {
                                drawGameHive(path, geometry.radiusOf(hive), gameVisuals[hive.id], if (hive.id == pressed) pressValue else 0f, textPaint)
                            } else {
                                drawHive(
                                    path = path,
                                    cx = 0f,
                                    cy = 0f,
                                    r = geometry.radiusOf(hive),
                                    pointyTop = true,
                                    hive = hive,
                                    icon = icons[hive.id],
                                    image = hive.image?.let { images[it.path] },
                                    status = status[hive.id] ?: TargetStatus.READY,
                                    decor = HiveDecor(
                                        press = if (hive.id == pressed) pressValue else 0f,
                                        flash = if (hive.id in flashHives) flash else 0f,
                                        pending = cfg.comboSettings.showPending && hive.id in pending,
                                        editing = editing,
                                    ),
                                )
                                if (hive.id in selected) {
                                    drawPath(path, Color(0xFFFFD54F).copy(alpha = pulse), style = Stroke(3.5f * this.density))
                                }
                            }
                        }
                    }
                }
                if (dragHives.isNotEmpty()) {
                    for (id in dragHives) {
                        val hive = config.hives.firstOrNull { it.id == id } ?: continue
                        val path = paths[id] ?: continue
                        val p = target.getValue(id) + touch.dragOffset
                        translate(p.x, p.y) {
                            drawHive(
                                path = path,
                                cx = 0f, cy = 0f, r = geometry.radiusOf(hive),
                                pointyTop = true,
                                hive = hive,
                                icon = icons[hive.id],
                                image = hive.image?.let { images[it.path] },
                                status = status[hive.id] ?: TargetStatus.READY,
                                decor = HiveDecor(lifted = true),
                            )
                        }
                    }
                }
            }
        }

        // Accessibility (and optional captions): one node per hive at its position.
        if (game == null) {
            val labelOf = { id: Int -> vm.editor.hiveLabel(id) }
            for (hive in config.hives) {
                val r = geometry.radiusOf(hive)
                val w = r * SQRT3
                val h = 2f * r
                val cx = geometry.xOf(hive)
                val cy = geometry.yOf(hive)
                val label = labelOf(hive.id).ifEmpty { "Colmeia vazia" }
                Box(
                    Modifier
                        .offset { IntOffset((origin.x + cx - w / 2f).roundToInt(), (origin.y + cy - h / 2f).roundToInt()) }
                        .size(with(density) { w.toDp() }, with(density) { h.toDp() })
                        .semantics {
                            contentDescription = label
                            role = Role.Button
                            onClick(label = "Abrir") {
                                when (mode) {
                                    FieldMode.LOCKED -> vm.onLockTap(hive.id)
                                    FieldMode.EDIT -> vm.onEditTap(hive.id)
                                    else -> vm.onHiveTap(hive.id, android.os.SystemClock.uptimeMillis())
                                }
                                true
                            }
                            onLongClick(label = "Editar") {
                                vm.openHiveEditor(hive.id)
                                true
                            }
                        },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    if (hive.showLabel && label.isNotEmpty() && mode != FieldMode.LOCKED) {
                        Text(
                            text = label,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(bottom = with(density) { (h * 0.12f).toDp() }, start = 6.dp, end = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun hexPath(radius: Float, corner: Float) = Path().also { HexPaths.hexagon(it, 0f, 0f, radius, true, corner) }

private fun lerp(a: Offset, b: Offset, t: Float) = Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

/**
 * Edit mode guides: on the grid, faint dots on the free cells and the target outline(s) while
 * dragging; in free-hand mode, the outline(s) where the dragged hives will snap.
 */
private fun DrawScope.drawFreeCells(g: FieldGeometry, hives: List<HiveConfig>, freeCells: List<Cell>, cellPath: Path, touch: FieldTouchState, dash: PathEffect) {
    for (c in freeCells) {
        drawCircle(Color.White.copy(alpha = 0.22f), radius = 2.2f * density, center = Offset(g.x(c), g.y(c)))
    }
    if (g.freeHand) {
        if (touch.dragHives.isEmpty()) return
        val preview = touch.freePreview
        for (id in touch.dragHives) {
            val h = hives.firstOrNull { it.id == id } ?: continue
            val at = preview[id] ?: (Offset(g.xOf(h), g.yOf(h)) + touch.dragOffset)
            val ok = preview.isNotEmpty()
            val k = h.sizeScale.coerceIn(0.5f, 1.8f) / 0.92f
            translate(at.x, at.y) {
                scale(k, Offset.Zero) {
                    drawPath(cellPath, (if (ok) Color.White else Color(0xFFFF5370)).copy(alpha = 0.9f), style = Stroke(2.5f * density / k, pathEffect = dash))
                }
            }
        }
        return
    }
    val drop = touch.dropCell ?: return
    val anchor = touch.dragAnchor ?: return
    val delta = drop - anchor
    for (id in touch.dragHives) {
        val h = hives.firstOrNull { it.id == id } ?: continue
        val c = h.cell + delta
        val ok = g.fits(c)
        translate(g.x(c), g.y(c)) {
            drawPath(cellPath, (if (ok) Color.White else Color(0xFFFF5370)).copy(alpha = 0.9f), style = Stroke(2.5f * density, pathEffect = dash))
        }
    }
}

/** A hive during a game: plain colour, optional glow and a symbol, number or emoji; no app icon. */
private fun DrawScope.drawGameHive(path: Path, r: Float, v: GameVisual?, press: Float, textPaint: android.graphics.Paint) {
    val visual = v ?: GameVisual(0xFF1C1E2B)
    scale(1f - 0.07f * press, Offset.Zero) {
        drawPath(path, Color(visual.color).copy(alpha = 0.55f + 0.45f * visual.glow))
        if (visual.glow > 0f) {
            drawPath(path, Color.White.copy(alpha = 0.25f * visual.glow))
            drawPath(path, Color.White.copy(alpha = 0.8f * visual.glow), style = Stroke(3f * density))
        }
        visual.symbol?.let { drawGlyph(it, Offset.Zero, r * 0.7f, Color.White) }
        visual.symbolKey?.let { drawSymbol(it, Offset.Zero, r * 0.9f, Color.White) }
        visual.text?.let { t ->
            textPaint.textSize = r * (if (t.length > 2) 0.62f else 0.78f)
            val y = -(textPaint.descent() + textPaint.ascent()) / 2f
            drawContext.canvas.nativeCanvas.drawText(t, 0f, y, textPaint)
        }
        if (press > 0f) drawPath(path, Color.White.copy(alpha = 0.2f * press))
    }
}

/**
 * Follows pointer [id] until it is lifted. Returns the up change, or null when the gesture was
 * cancelled (another component or the system took the pointer). [onMove] sees every move.
 */
private suspend fun AwaitPointerEventScope.trackUntilUp(
    id: PointerId,
    onMove: (PointerInputChange) -> Unit = {},
): PointerInputChange? {
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == id } ?: return null
        if (!change.pressed) {
            // A cancel arrives as an "up" that is already consumed.
            return if (change.isConsumed) null else change
        }
        if (change.position != change.previousPosition) onMove(change)
    }
}
