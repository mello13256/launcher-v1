package com.hexa.launcher.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hexa.core.home.Overlay
import com.hexa.core.layout.HiveGridEngine
import com.hexa.core.layout.SQRT3
import com.hexa.core.model.BackgroundConfig
import com.hexa.core.model.BackgroundMode
import com.hexa.core.model.Corner
import com.hexa.core.model.LauncherConfig
import com.hexa.core.model.SearchPosition
import com.hexa.launcher.ui.edit.BulkEditorSheet
import com.hexa.launcher.ui.edit.ComboEditorDialog
import com.hexa.launcher.ui.edit.ComboListDialog
import com.hexa.launcher.ui.edit.HiveEditorSheet
import com.hexa.launcher.ui.hex.drawBackgroundImage
import com.hexa.launcher.ui.theme.LocalAnim
import com.hexa.launcher.widgets.WidgetLayer
import com.hexa.launcher.widgets.WidgetPickerDialog
import kotlin.math.min
import kotlin.math.roundToInt

/** Home screen: background, hives, widgets, search bar, music hive and the edit/lock/game layers. */
@Composable
fun HomeScreen(vm: HomeViewModel) {
    val loaded by vm.loaded.collectAsState()
    // The config file is tiny and read in a few ms; drawing defaults first would flash wrong colours.
    if (!loaded) return
    val config by vm.config.collectAsStateWithLifecycle()
    val music by vm.graph.music.state.collectAsStateWithLifecycle()
    val apps by vm.graph.apps.snapshot.collectAsStateWithLifecycle()
    val locked by vm.locked.collectAsStateWithLifecycle()
    val overlay = vm.overlay
    val editing = overlay is Overlay.Edit

    // Back closes the top layer; on the plain composition it does nothing (a launcher never finishes).
    BackHandler { vm.back() }

    // Positions below are computed in physical pixels; lay out left-to-right and mirror only the
    // music corner for right-to-left locales.
    val dir = LocalLayoutDirection.current
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        HomeContent(vm, config, music, apps, overlay, editing, locked, dir)
    }
}

@Composable
private fun HomeContent(
    vm: HomeViewModel,
    config: LauncherConfig,
    music: com.hexa.launcher.media.MusicState,
    apps: com.hexa.launcher.apps.AppsSnapshot,
    overlay: Overlay,
    editing: Boolean,
    locked: Boolean,
    dir: LayoutDirection,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val anim = LocalAnim.current
        val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val px = { dp: Float -> dp * density.density }
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val insetTop = insets.getTop(density).toFloat()
        val insetBottom = insets.getBottom(density).toFloat()
        val insetLeft = insets.getLeft(density, dir).toFloat()
        val insetRight = insets.getRight(density, dir).toFloat()
        val margin = px(12f)
        val game = vm.game
        val mode = when {
            locked -> FieldMode.LOCKED
            game != null -> FieldMode.GAME
            editing -> FieldMode.EDIT
            else -> FieldMode.NORMAL
        }

        // Compact music hive (still in development, off by default): a hexagon in a corner.
        val musicR = px(26f)
        val musicW = musicR * SQRT3
        val musicH = musicR * 2f
        val corner = if (dir == LayoutDirection.Rtl) mirror(config.music.corner) else config.music.corner
        val musicTop = corner == Corner.TOP_START || corner == Corner.TOP_END
        val musicStart = corner == Corner.TOP_START || corner == Corner.BOTTOM_START
        val musicOn = config.music.enabled && mode == FieldMode.NORMAL

        // The search bar takes a row at the top or bottom, or floats anywhere (FREE), or is removed.
        val s = config.search
        val barShown = s.barVisible
        val reserves = barShown && s.position != SearchPosition.FREE
        val searchBottom = s.position == SearchPosition.BOTTOM
        val shareRow = config.music.enabled && reserves && musicTop != searchBottom
        val pillH = px(48f)
        val rowH = if (shareRow) maxOf(pillH, musicH) else pillH
        val rowTop = if (searchBottom) height - insetBottom - margin - rowH else insetTop + margin

        val musicLeft = if (musicStart) insetLeft + margin else width - insetRight - margin - musicW
        val musicTopPx = when {
            shareRow -> rowTop + (rowH - musicH) / 2f
            musicTop -> insetTop + margin
            else -> height - insetBottom - margin - musicH
        }
        val compact = Rect(musicLeft, musicTopPx, musicLeft + musicW, musicTopPx + musicH)
        val expW = min(width - insetLeft - insetRight - 2 * margin, px(440f))
        val expH = px(196f) * density.fontScale.coerceIn(1f, 1.6f)
        val expLeft = if (musicStart) insetLeft + margin else width - insetRight - margin - expW
        val expTop = if (musicTop) insetTop + margin else height - insetBottom - margin - expH
        val expanded = Rect(expLeft, expTop, expLeft + expW, expTop + expH)

        // Field area: the safe area minus the search row and, if separate, the music hive row. It
        // does not change in edit mode, so the composition never jumps when editing starts.
        var top = insetTop + margin
        var bottom = height - insetBottom - margin
        if (reserves) {
            if (searchBottom) bottom -= rowH + margin else top += rowH + margin
        }
        if (config.music.enabled && !shareRow) {
            if (musicTop) top += musicH + margin * 0.5f else bottom -= musicH + margin * 0.5f
        }
        val fieldLeft = insetLeft + margin
        val fieldWidth = width - insetLeft - insetRight - 2 * margin
        val fieldHeight = (bottom - top).coerceAtLeast(px(100f))

        val geometry = remember(config.hives, config.layout, fieldWidth, fieldHeight, density.density) {
            HiveGridEngine.compute(config.hives, config.layout, fieldWidth, fieldHeight, density.density)
        }
        val origin = Offset(fieldLeft, top)
        SideEffect {
            vm.placement = FieldPlacement(geometry, origin.x, origin.y)
            vm.screenSize = width to height
        }
        // The blurred backdrop is only needed (and computed) while some widget is placed.
        val hasWidgets = config.widgets.isNotEmpty()
        LaunchedEffect(config.background, config.widgetStyle.blur, config.widgetStyle.blurRadiusDp, width, hasWidgets) {
            if (hasWidgets) vm.refreshBackdrop(config.background, config.widgetStyle, width.roundToInt())
        }

        Background(config.background, vm)

        HiveField(vm = vm, config = config, geometry = geometry, origin = origin, mode = mode)

        if (mode != FieldMode.GAME) {
            WidgetLayer(
                widgets = config.widgets,
                style = config.widgetStyle,
                backdrop = vm.backdrop,
                width = width,
                height = height,
                editing = editing,
                actions = vm,
            )
        }

        // Search bar.
        val barStart = insetLeft + margin + if (shareRow && musicStart) musicW + margin else 0f
        val barEnd = insetRight + margin + if (shareRow && !musicStart) musicW + margin else 0f
        val freeTop = (s.freeY * height - pillH / 2f).coerceIn(insetTop + margin, height - insetBottom - margin - pillH)
        val barTop = if (s.position == SearchPosition.FREE) freeTop else rowTop + (rowH - pillH) / 2f
        var barDrag by remember { mutableStateOf(0f) }
        val barModifier = with(density) {
            Modifier
                .offset { IntOffset(barStart.roundToInt(), (barTop + barDrag).roundToInt()) }
                .width((width - barStart - barEnd).toDp())
        }
        if (barShown && mode == FieldMode.NORMAL) {
            SearchPill(onClick = vm::openSearch, modifier = barModifier.alpha(s.barOpacity))
        }
        if (barShown && editing) {
            // While editing, the bar can be dragged up or down to any height.
            SearchPill(
                onClick = {},
                modifier = barModifier
                    .alpha(s.barOpacity.coerceAtLeast(0.45f))
                    .border(1.5.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(24.dp))
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                val centre = (barTop + barDrag + pillH / 2f) / height
                                vm.moveSearchBar(centre)
                                barDrag = 0f
                            },
                            onDragCancel = { barDrag = 0f },
                        ) { change, dy ->
                            change.consume()
                            barDrag += dy
                        }
                    },
                label = "Arrasta para mover a pesquisa",
            )
        }

        if (musicOn) {
            MusicHive(
                state = music,
                appLabel = music.sessionPackage?.let { pkg -> apps.apps.firstOrNull { it.packageName == pkg }?.label },
                expanded = overlay == Overlay.MusicExpanded,
                compact = compact,
                expandedRect = expanded,
                color = Color(config.music.color).copy(alpha = config.music.opacity),
                onTap = vm::onMusicHiveTap,
                onLongPress = vm::onMusicHiveLongPress,
                onCollapse = vm::collapseMusic,
                onPlayPause = { vm.graph.music.playPause() },
                onNext = { vm.graph.music.next() },
                onPrevious = { vm.graph.music.previous() },
                onSeek = { vm.graph.music.seekToFraction(it) },
                onOpenPlayer = vm::openMusicPlayer,
                onRequestAccess = vm::requestMusicAccess,
            )
        }

        if (overlay == Overlay.Search && mode == FieldMode.NORMAL) {
            SearchOverlay(vm, if (s.position == SearchPosition.TOP) SearchPosition.TOP else SearchPosition.BOTTOM, s.autoKeyboard)
        }

        // Edit bars: at the edge opposite to the search bar, so neither hides the other.
        val toolsAtTop = barShown && s.position == SearchPosition.BOTTOM
        val toolsModifier = with(density) {
            Modifier
                .offset {
                    IntOffset(
                        (insetLeft + margin).roundToInt(),
                        (if (toolsAtTop) insetTop + margin else height - insetBottom - margin - px(if (vm.multiSelect) 116f else 56f)).roundToInt(),
                    )
                }
                .width((width - insetLeft - insetRight - 2 * margin).toDp())
        }
        AnimatedVisibility(
            visible = editing,
            enter = if (anim.enabled && config.animation.transitions) fadeIn() + slideInVertically { if (toolsAtTop) -it else it } else fadeIn(androidx.compose.animation.core.snap()),
            exit = if (anim.enabled && config.animation.transitions) fadeOut() + slideOutVertically { if (toolsAtTop) -it else it } else fadeOut(androidx.compose.animation.core.snap()),
            modifier = toolsModifier,
        ) {
            EditBars(vm)
        }

        if (editing) {
            val selected = (overlay as Overlay.Edit).selectedHive
            if (selected != null && config.hiveOrNull(selected) != null) {
                HiveEditorSheet(
                    editor = vm.editor,
                    hiveId = selected,
                    onDismiss = { vm.selectHive(null) },
                    onEditCombo = { vm.editCombo(it) },
                    onNewCombo = { vm.newComboStartingWith(it) },
                    onDelete = { vm.deleteHives(setOf(it)) },
                    toast = { vm.host?.toast(it) },
                )
            }
            if (vm.showBulkEditor && vm.selected.isNotEmpty()) {
                BulkEditorSheet(vm.editor, vm.selected, onDismiss = { vm.showBulkEditor = false })
            }
            if (vm.showComboList) {
                ComboListDialog(vm.editor, onEdit = { vm.editCombo(it) }, onDismiss = vm::closeComboList)
            }
            vm.comboEditor?.let { combo ->
                ComboEditorDialog(vm.editor, combo, onDismiss = vm::closeComboEditor)
            }
            if (vm.showWidgetPicker) {
                WidgetPickerDialog(vm.graph.widgets, onPick = { vm.addWidget(it.info) }, onDismiss = { vm.showWidgetPicker = false })
            }
            if (vm.confirmDelete) {
                AlertDialog(
                    onDismissRequest = { vm.confirmDelete = false },
                    title = { Text("Apagar ${vm.selected.size} colmeia" + if (vm.selected.size == 1) "?" else "s?") },
                    text = { Text("As combinações que usam estas colmeias também são apagadas.") },
                    confirmButton = {
                        TextButton(onClick = {
                            vm.confirmDelete = false
                            vm.deleteHives(vm.selected)
                        }) { Text("Apagar") }
                    },
                    dismissButton = { TextButton(onClick = { vm.confirmDelete = false }) { Text("Cancelar") } },
                )
            }
        }

        if (locked) {
            LockBanner(vm, Modifier.offset { IntOffset(0, (insetTop + margin).roundToInt()) })
        }
        if (game != null && !locked) {
            GameBar(game, onRestart = { game.restart() }, onGames = vm::backToGames, onExit = vm::stopGame, modifier = Modifier.offset { IntOffset(0, (insetTop + margin).roundToInt()) })
        }
    }
}

private fun mirror(c: Corner) = when (c) {
    Corner.TOP_START -> Corner.TOP_END
    Corner.TOP_END -> Corner.TOP_START
    Corner.BOTTOM_START -> Corner.BOTTOM_END
    Corner.BOTTOM_END -> Corner.BOTTOM_START
}

@Composable
private fun Background(bg: BackgroundConfig, vm: HomeViewModel) {
    when (bg.mode) {
        BackgroundMode.WALLPAPER -> Unit // the window shows the system wallpaper
        BackgroundMode.COLOR -> Box(Modifier.fillMaxSize().background(Color(bg.color)))
        BackgroundMode.IMAGE -> {
            val img = bg.image?.let { vm.editor.visuals.images[it.path] }
            val cfg = bg.image
            if (img != null && cfg != null) {
                Canvas(Modifier.fillMaxSize()) { drawBackgroundImage(img, cfg) }
            } else {
                Box(Modifier.fillMaxSize().background(Color(bg.color)))
            }
        }
    }
    if (bg.dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = bg.dim)))
}
