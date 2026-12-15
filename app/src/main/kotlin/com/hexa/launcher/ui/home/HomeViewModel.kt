package com.hexa.launcher.ui.home

import android.app.Application
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hexa.core.apps.AppResolution
import com.hexa.core.apps.TargetStatus
import com.hexa.core.combo.ComboEngine
import com.hexa.core.combo.Resolution
import com.hexa.core.home.HomeOverlays
import com.hexa.core.home.Overlay
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.hexa.core.games.GameKind
import com.hexa.core.model.BackgroundConfig
import com.hexa.core.model.BackgroundMode
import com.hexa.core.model.WidgetConfig
import com.hexa.core.model.WidgetStyle
import com.hexa.launcher.widgets.Backdrop
import com.hexa.launcher.widgets.WidgetActions
import com.hexa.launcher.widgets.WidgetHost
import com.hexa.core.layout.Cell
import com.hexa.core.layout.Field
import com.hexa.core.layout.Placement
import com.hexa.core.layout.Pt
import com.hexa.core.layout.FieldGeometry
import com.hexa.core.layout.cell
import com.hexa.core.security.LockThrottle
import com.hexa.core.security.PatternEntry
import com.hexa.core.layout.SQRT3
import com.hexa.core.metrics.Metric
import com.hexa.core.model.ComboConfig
import com.hexa.core.model.LauncherAction
import com.hexa.core.model.LauncherConfig
import com.hexa.core.model.MusicTapAction
import com.hexa.core.model.SearchPosition
import com.hexa.core.search.ComboSearch
import com.hexa.core.search.SearchHit
import com.hexa.launcher.HomeRequest
import com.hexa.launcher.InternalKeys
import com.hexa.launcher.graph
import com.hexa.launcher.launch.ActionExecutor
import com.hexa.launcher.launch.LaunchOutcome
import com.hexa.launcher.ui.common.EditorModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/** Implemented by the activity: things that need an Activity/View. */
interface LaunchHost {
    val executor: ActionExecutor
    val rootView: View
    fun haptic(kind: Haptic)
    fun toast(message: String)
    /** Opens the settings, on [tab] when given ("games", ...). */
    fun openSettings(tab: String? = null)
    fun startIntent(intent: Intent): Boolean

    /** Shows the system dialog that allows the launcher to bind a widget. */
    fun requestWidgetBind(intent: Intent)

    /** Opens a widget's configuration screen. */
    fun requestWidgetConfigure(appWidgetId: Int)
}

enum class Haptic { TAP, CONFIRM, REJECT, LONG_PRESS }

/** Where the hive field is on screen, so launches can animate from the touched hive. */
class FieldPlacement(val geometry: FieldGeometry, val originX: Float, val originY: Float)

class HomeViewModel(app: Application) : AndroidViewModel(app), WidgetActions {

    val graph = app.graph
    val editor = EditorModel(graph, viewModelScope)
    val config: StateFlow<LauncherConfig> = graph.config.state
    val loaded: StateFlow<Boolean> = graph.config.loaded

    var host: LaunchHost? = null
    var placement: FieldPlacement? = null
        set(value) {
            field = value
            editor.field = value?.geometry ?: Field.UNBOUNDED
        }

    // ---- overlays -----------------------------------------------------------------------------

    private val overlays = HomeOverlays()
    var overlay by mutableStateOf<Overlay>(Overlay.None)
        private set

    /** Combination list / editor dialogs opened from edit mode. */
    var comboEditor by mutableStateOf<ComboConfig?>(null)
        private set
    var showComboList by mutableStateOf(false)
        private set

    private fun overlays(block: HomeOverlays.() -> Unit) {
        overlays.block()
        overlay = overlays.current
    }

    // ---- combination engine -------------------------------------------------------------------

    val engine = ComboEngine(viewModelScope, SystemClock::uptimeMillis, ::onResolved)
    val pending get() = engine.pending

    private val _flash = MutableSharedFlow<List<Int>>(extraBufferCapacity = 4)

    /** Hives to flash red: an invalid or incomplete sequence. */
    val flash: SharedFlow<List<Int>> = _flash.asSharedFlow()

    private var tapEnteredNanos = 0L

    /** Set after a successful launch: the home screen resets itself when it goes to background. */
    private var resetOnStop = false

    init {
        viewModelScope.launch {
            config.collect { c ->
                engine.configure(c.combos, c.comboSettings)
                host?.executor?.animation = c.animation.launchAnimation
            }
        }
        viewModelScope.launch {
            graph.apps.snapshot.collect { if (overlay == Overlay.Search) runSearch(query) }
        }
    }

    fun attach(host: LaunchHost) {
        this.host = host
        host.executor.animation = config.value.animation.launchAnimation
    }

    fun detach(host: LaunchHost) {
        if (this.host === host) this.host = null
    }

    /** True when a tap on [hiveId] can trigger on finger-down (setting enabled and no combo can start there). */
    fun triggersOnPress(hiveId: Int): Boolean {
        val c = config.value
        if (!c.interaction.triggerOnPress) return false
        return !engine.mayWait(hiveId) && !engine.canStartSwipe(hiveId)
    }

    fun onHiveTap(hiveId: Int, eventTime: Long) {
        tapEnteredNanos = SystemClock.elapsedRealtimeNanos()
        engine.onTap(hiveId, eventTime)
    }

    fun onHiveSwipe(path: List<Int>, eventTime: Long) {
        tapEnteredNanos = SystemClock.elapsedRealtimeNanos()
        engine.onSwipe(path, eventTime)
    }

    /**
     * A hive was held down. Without its own long-press action it only opens the editor when the user
     * enabled that: some phones turned ordinary taps into long presses, throwing users into edit mode.
     */
    fun onHiveLongPress(hiveId: Int) {
        val hive = config.value.hiveOrNull(hiveId) ?: return
        when {
            hive.longPressAction !is LauncherAction.None -> {
                host?.haptic(Haptic.LONG_PRESS)
                perform(hive.longPressAction, hiveId, SystemClock.uptimeMillis())
            }
            config.value.interaction.hiveLongPressEdits -> {
                host?.haptic(Haptic.LONG_PRESS)
                openHiveEditor(hiveId)
            }
            // Otherwise a long press is just a (late) tap.
            else -> onHiveTap(hiveId, SystemClock.uptimeMillis())
        }
    }

    private fun onResolved(r: Resolution) {
        val perf = graph.perf
        perf.record(Metric.TOUCH_TO_RECOGNITION, (r.resolvedAt - r.eventTime).toDouble())
        if (!r.waited) perf.recordNanos(Metric.RECOGNITION_PROCESSING, SystemClock.elapsedRealtimeNanos() - tapEnteredNanos)
        when (r) {
            is Resolution.Single -> performHive(r.hive, r.eventTime)
            is Resolution.Combo -> {
                perf.record(Metric.COMBO_RECOGNITION, (r.resolvedAt - r.eventTime).toDouble())
                if (config.value.comboSettings.hapticFeedback) host?.haptic(Haptic.CONFIRM)
                perform(r.combo.action, r.sequence.last(), r.eventTime)
            }
            is Resolution.Invalid -> if (r.reason != Resolution.Invalid.Reason.CANCELLED) {
                _flash.tryEmit(r.sequence)
                if (config.value.comboSettings.hapticFeedback) host?.haptic(Haptic.REJECT)
            }
        }
    }

    private fun performHive(hiveId: Int, eventTime: Long) {
        val c = config.value
        val hive = c.hiveOrNull(hiveId) ?: return
        val apps = graph.apps.snapshot.value
        // A tap never switches into edit mode by itself: it only explains how to edit.
        when (if (apps.loaded) AppResolution.status(hive.tapAction, apps.catalog) else TargetStatus.READY) {
            TargetStatus.EMPTY -> host?.toast("Colmeia vazia — mantém o dedo no fundo do ecrã para editar")
            TargetStatus.MISSING -> host?.toast("A aplicação desta colmeia foi removida — escolhe outra no modo de edição")
            TargetStatus.READY -> perform(hive.tapAction, hiveId, eventTime)
        }
    }

    /** Runs [action]. [sourceHive] is used for the launch animation origin. */
    fun perform(action: LauncherAction, sourceHive: Int?, eventTime: Long?) {
        val h = host
        when (action) {
            LauncherAction.None -> Unit
            is LauncherAction.OpenApp -> h?.let { launched(it.executor.openApp(action.appKey, bounds(sourceHive), it.rootView), action.appKey, eventTime) }
            is LauncherAction.AppShortcut -> h?.let {
                launched(it.executor.openShortcut(action.packageName, action.shortcutId, action.userSerial, bounds(sourceHive), it.rootView), null, eventTime)
            }
            is LauncherAction.OpenUri -> h?.let { launched(it.executor.openUri(action.uri, bounds(sourceHive), it.rootView), null, eventTime) }
            is LauncherAction.RunCombo -> {
                val combo = config.value.combo(action.comboId)
                if (combo == null) h?.toast("A combinação associada foi eliminada") else perform(combo.action, sourceHive, eventTime)
            }
            LauncherAction.OpenSearch -> openSearch()
            LauncherAction.OpenSettings -> h?.openSettings()
            LauncherAction.EnterEditMode -> enterEdit()
            LauncherAction.MusicPlayPause -> graph.music.playPause()
            LauncherAction.MusicNext -> graph.music.next()
            LauncherAction.MusicPrevious -> graph.music.previous()
            LauncherAction.MusicExpand -> overlays { expandMusic() }
        }
    }

    private fun launched(outcome: LaunchOutcome, appKey: String?, eventTime: Long?) {
        when (outcome) {
            is LaunchOutcome.Started -> {
                if (eventTime != null) graph.perf.record(Metric.TOUCH_TO_LAUNCH, (SystemClock.uptimeMillis() - eventTime).toDouble())
                appKey?.let(graph::recordLaunch)
                resetOnStop = true
                graph.logPerf("launch", "dispatch=%.2fms".format(outcome.dispatchMs))
            }
            LaunchOutcome.Missing -> host?.toast("Aplicação não encontrada")
            is LaunchOutcome.Failed -> host?.toast(outcome.message)
        }
    }

    private fun bounds(hiveId: Int?): Rect? {
        val p = placement ?: return null
        val id = hiveId ?: return null
        val hive = config.value.hiveOrNull(id) ?: return null
        val r = p.geometry.radiusOf(hive)
        val hw = r * SQRT3 / 2f
        val x = p.originX + p.geometry.xOf(hive)
        val y = p.originY + p.geometry.yOf(hive)
        return Rect((x - hw).toInt(), (y - r).toInt(), (x + hw).toInt(), (y + r).toInt())
    }

    // ---- search -------------------------------------------------------------------------------

    var query by mutableStateOf("")
        private set
    var results by mutableStateOf<List<SearchHit>>(emptyList())
        private set
    var comboResults by mutableStateOf<List<ComboSearch.ComboHit>>(emptyList())
        private set

    private var searchOpenedAt = 0L
    private var lastKeyAt = 0L

    fun openSearch() {
        if (isLocked() || game != null) return
        engine.cancelPending()
        overlays { openSearch() }
        if (overlay != Overlay.Search) return
        searchOpenedAt = SystemClock.uptimeMillis()
        lastKeyAt = searchOpenedAt
        query = ""
        results = emptyList()
        comboResults = emptyList()
        graph.apps.snapshot.value.index.reset()
    }

    fun closeSearch() {
        if (overlay == Overlay.Search) overlays { close() }
        query = ""
        results = emptyList()
        comboResults = emptyList()
    }

    fun onQueryChange(q: String) {
        lastKeyAt = SystemClock.uptimeMillis()
        query = q
        runSearch(q)
    }

    /**
     * Runs synchronously on the main thread: the index lives in memory and a query costs well under
     * a millisecond for typical app counts (measured as SEARCH_QUERY), which is cheaper than any
     * thread hop and keeps results in the same frame as the keystroke.
     */
    private fun runSearch(q: String) {
        val start = SystemClock.elapsedRealtimeNanos()
        val c = config.value
        val apps = graph.apps.snapshot.value
        val usage = graph.usage.value
        val now = System.currentTimeMillis()
        val hits = apps.index.search(
            query = q,
            limit = c.search.maxResults,
            matchPackage = c.search.matchPackageName,
            usageBoost = if (c.search.rankByUsage) { key -> usage.boost(key, now) } else { _ -> 0f },
        )
        results = hits
        comboResults = if (c.search.showCombos && q.isNotBlank()) {
            ComboSearch.find(
                query = q,
                combos = c.combos,
                actionLabel = { editor.actionLabel(it, apps, c) },
                hiveLabel = { editor.hiveLabel(it, apps, c) },
                resultKeys = hits.take(3).map { it.item.key }.toSet(),
            )
        } else {
            emptyList()
        }
        graph.perf.recordNanos(Metric.SEARCH_QUERY, SystemClock.elapsedRealtimeNanos() - start)
        if (c.search.autoLaunchSingle && hits.size == 1 && q.trim().length >= 2) openResult(hits.first())
    }

    fun onSearchSubmit() {
        if (!config.value.search.enterOpensFirst) return
        results.firstOrNull()?.let(::openResult)
    }

    fun openResult(hit: SearchHit) {
        val now = SystemClock.uptimeMillis()
        graph.perf.record(Metric.SEARCH_OPEN_TO_SELECT, (now - searchOpenedAt).toDouble())
        graph.perf.record(Metric.SEARCH_KEY_TO_SELECT, (now - lastKeyAt).toDouble())
        when (hit.item.key) {
            InternalKeys.SETTINGS -> {
                closeSearch()
                host?.openSettings()
            }
            InternalKeys.EDIT -> {
                closeSearch()
                enterEdit()
            }
            InternalKeys.MUSIC -> {
                closeSearch()
                overlays { expandMusic() }
            }
            else -> perform(LauncherAction.OpenApp(hit.item.key, hit.item.label), null, now)
        }
    }

    fun runComboFromSearch(combo: ComboConfig) {
        perform(combo.action, combo.hives.lastOrNull(), SystemClock.uptimeMillis())
    }

    fun openAppDetails(key: String) = host?.executor?.openAppDetails(key)

    // ---- music --------------------------------------------------------------------------------

    fun onMusicHiveTap() {
        if (config.value.music.tapAction == MusicTapAction.PLAY_PAUSE && overlay != Overlay.MusicExpanded) {
            graph.music.playPause()
        } else {
            overlays { toggleMusic() }
        }
    }

    fun onMusicHiveLongPress() {
        // The opposite of the configured tap action, so both are always reachable.
        if (config.value.music.tapAction == MusicTapAction.PLAY_PAUSE) overlays { expandMusic() } else graph.music.playPause()
    }

    fun collapseMusic() = overlays { collapseMusic() }

    fun openMusicPlayer() {
        if (graph.music.openPlayer()) return
        val preferred = config.value.music.preferredPlayerKey
        val pkg = graph.music.state.value.sessionPackage
        val key = preferred ?: pkg?.let { p -> graph.apps.snapshot.value.apps.firstOrNull { it.packageName == p }?.key }
        if (key != null) perform(LauncherAction.OpenApp(key), null, null) else host?.toast("Nenhum leitor de música definido")
    }

    fun requestMusicAccess() {
        host?.startIntent(graph.music.accessSettingsIntent())
    }

    // ---- edit mode ----------------------------------------------------------------------------

    fun enterEdit() {
        if (isLocked()) return
        engine.cancelPending()
        val locked = config.value.interaction.lockLayout
        overlays { enterEdit(locked) }
        if (locked) host?.toast("Disposição bloqueada — desbloqueia nas definições")
    }

    fun onBackgroundLongPress() {
        if (!config.value.interaction.longPressEdits) return
        host?.haptic(Haptic.LONG_PRESS)
        enterEdit()
    }

    fun openHiveEditor(hiveId: Int) {
        if (isLocked()) return
        engine.cancelPending()
        val locked = config.value.interaction.lockLayout
        overlays {
            if (enterEdit(locked)) selectHive(hiveId)
        }
        if (locked) host?.toast("Disposição bloqueada — desbloqueia nas definições")
    }

    fun selectHive(id: Int?) = overlays { selectHive(id) }

    fun exitEdit() {
        comboEditor = null
        showComboList = false
        clearSelection()
        showWidgetPicker = false
        overlays { close() }
        graph.flush()
    }

    // ---- free arrangement ---------------------------------------------------------------------

    /** Hives selected for group changes. Empty unless [multiSelect] is on. */
    var selected by mutableStateOf<Set<Int>>(emptySet())
        private set
    var multiSelect by mutableStateOf(false)
        private set
    var showBulkEditor by mutableStateOf(false)
    var showWidgetPicker by mutableStateOf(false)


    /** Confirmation dialog for deleting the selected hives. */
    var confirmDelete by mutableStateOf(false)

    /** Places the search bar anywhere: [centre] is a fraction of the screen height. */
    fun moveSearchBar(centre: Float) = editor.update { c ->
        c.copy(search = c.search.copy(position = SearchPosition.FREE, freeY = centre.coerceIn(0f, 1f)))
    }

    fun startMultiSelect(first: Int? = null) {
        overlays { selectHive(null) }
        multiSelect = true
        selected = setOfNotNull(first)
    }

    fun toggleSelected(id: Int) {
        selected = if (id in selected) selected - id else selected + id
    }

    fun selectAll() {
        multiSelect = true
        selected = config.value.hives.map { it.id }.toSet()
    }

    fun clearSelection() {
        multiSelect = false
        selected = emptySet()
        showBulkEditor = false
    }

    /** Edit-mode tap on a hive: toggles it while selecting, otherwise opens its editor. */
    fun onEditTap(hiveId: Int) {
        if (multiSelect) toggleSelected(hiveId) else selectHive(hiveId)
    }

    /** Edit-mode long press on a hive starts a group selection with it. */
    fun onEditLongPress(hiveId: Int) {
        host?.haptic(Haptic.LONG_PRESS)
        if (!multiSelect) startMultiSelect(hiveId) else toggleSelected(hiveId)
    }

    fun moveHive(hiveId: Int, target: Cell) {
        editor.moveHive(hiveId, target)?.let { host?.toast(it) }
    }

    fun moveGroup(ids: Set<Int>, delta: Cell) {
        editor.moveGroup(ids, delta)?.let { host?.toast(it) }
    }

    /** Free-hand drag of [ids] by [delta] cell radii; they snap to nearby edges. */
    fun moveFree(ids: Set<Int>, delta: Pt) {
        editor.moveFree(ids, delta)?.let { host?.toast(it) }
    }

    /** What moves when [hiveId] is dragged: the selection it is in, else its group, else itself. */
    fun dragSetFor(hiveId: Int): Set<Int> =
        if (multiSelect && hiveId in selected) selected else Placement.groupOf(config.value, hiveId)

    /** Turns the selection into a group that always moves together. */
    fun groupSelected() {
        if (selected.size < 2) {
            host?.toast("Seleciona pelo menos duas colmeias")
            return
        }
        editor.makeGroup(selected)
        host?.toast("Grupo criado: arrasta uma delas e o grupo vai junto")
        clearSelection()
    }

    fun ungroupSelected() {
        if (selected.none { config.value.hiveOrNull(it)?.group != null }) {
            host?.toast("Nenhuma das colmeias selecionadas está num grupo")
            return
        }
        editor.ungroup(selected)
        host?.toast("Grupo desfeito")
    }

    fun joinSelected() {
        if (selected.size < 2) {
            host?.toast("Seleciona pelo menos duas colmeias")
            return
        }
        // The first selected hive stays put; the others gather around it.
        val order = config.value.hives.map { it.id }.filter { it in selected }
        editor.join(order)
    }

    fun addHive() {
        val near = placement?.let { it.geometry.cellAt(it.geometry.cx, it.geometry.cy) } ?: Cell.ORIGIN
        editor.addHive(near)
            .onSuccess { id -> if (!multiSelect) selectHive(id) }
            .onFailure { host?.toast(it.message ?: "Não foi possível adicionar") }
    }

    fun deleteHives(ids: Set<Int>) {
        if (graph.security.value.enabled) {
            host?.toast("Desativa o bloqueio por padrão antes de apagar colmeias")
            return
        }
        editor.deleteHives(ids)
        selected = selected - ids
        if ((overlay as? Overlay.Edit)?.selectedHive in ids) selectHive(null)
    }

    // ---- widgets ------------------------------------------------------------------------------

    override val widgetHost: WidgetHost get() = graph.widgets

    /** Screen size in px, for placing new widgets. */
    var screenSize: Pair<Float, Float> = 1f to 1f

    /** Pre-blurred copy of the background, drawn behind widgets. */
    var backdrop by mutableStateOf<ImageBitmap?>(null)
        private set

    private class PendingWidget(val appWidgetId: Int, val info: AppWidgetProviderInfo, val replaceId: String?)

    private var pendingWidget: PendingWidget? = null

    init {
        graph.widgets.onHold = { _ -> if (game == null && !isLocked()) enterEdit() }
    }

    /** Recomputes [backdrop] for the current background (wallpaper when readable, or the image). */
    fun refreshBackdrop(bg: BackgroundConfig, style: WidgetStyle, screenWidth: Int) {
        viewModelScope.launch {
            if (!style.blur) {
                backdrop = null
                return@launch
            }
            val app = getApplication<Application>()
            val source = when (bg.mode) {
                BackgroundMode.IMAGE -> bg.image?.let { graph.images.load(it.path) }
                BackgroundMode.WALLPAPER -> Backdrop.systemWallpaper(app, graph.ioDispatcher)
                BackgroundMode.COLOR -> null
            }
            backdrop = source?.let { Backdrop.blurred(it, screenWidth, style.blurRadiusDp * app.resources.displayMetrics.density, graph.ioDispatcher).asImageBitmap() }
        }
    }

    fun openWidgetPicker() {
        showWidgetPicker = true
    }

    fun addWidget(info: AppWidgetProviderInfo, replaceId: String? = null) {
        showWidgetPicker = false
        val id = graph.widgets.allocateId()
        pendingWidget = PendingWidget(id, info, replaceId)
        if (graph.widgets.bindIfAllowed(id, info)) {
            afterBind()
        } else {
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
            host?.requestWidgetBind(intent) ?: cancelPendingWidget(null)
        }
    }

    fun onWidgetBindResult(ok: Boolean) {
        if (ok) afterBind() else cancelPendingWidget("O Android não autorizou este widget")
    }

    fun onWidgetConfigureResult(ok: Boolean) {
        if (ok) placePendingWidget() else cancelPendingWidget("Widget não adicionado")
    }

    private fun afterBind() {
        val p = pendingWidget ?: return
        if (graph.widgets.needsConfiguration(p.info)) host?.requestWidgetConfigure(p.appWidgetId) ?: cancelPendingWidget(null) else placePendingWidget()
    }

    private fun cancelPendingWidget(reason: String?) {
        pendingWidget?.let { graph.widgets.delete(it.appWidgetId) }
        pendingWidget = null
        reason?.let { host?.toast(it) }
    }

    private fun placePendingWidget() {
        val p = pendingWidget ?: return
        pendingWidget = null
        val label = runCatching { p.info.loadLabel(getApplication<Application>().packageManager) }.getOrNull().orEmpty()
        val provider = p.info.provider.flattenToString()
        if (p.replaceId != null) {
            editor.update { c -> c.copy(widgets = c.widgets.map { if (it.id == p.replaceId) it.copy(appWidgetId = p.appWidgetId, provider = provider, label = label) else it }) }
            return
        }
        val h = screenSize.second
        val dm = getApplication<Application>().resources.displayMetrics
        val fh = (p.info.minHeight.toFloat() / h).coerceIn(0.1f, 0.4f).let { maxOf(it, 110f * dm.density / h) }.coerceAtMost(0.45f)
        val rect = freeWidgetSpot(fh)
        val cfg = WidgetConfig(
            id = "w" + System.currentTimeMillis().toString(36),
            appWidgetId = p.appWidgetId,
            provider = provider,
            label = label,
            x = 0.04f, y = rect, w = 0.92f, h = fh,
        )
        editor.update { it.copy(widgets = it.widgets + cfg) }
    }

    /** Vertical position for a new widget of height [h] (fraction): blank space above the hives first. */
    private fun freeWidgetSpot(h: Float): Float {
        val (_, screenH) = screenSize
        val existing = config.value.widgets
        val top = 0.05f
        val hivesTop = placement?.let { p ->
            config.value.hives.minOfOrNull { p.originY + p.geometry.yOf(it) - p.geometry.radiusOf(it) }?.div(screenH)
        } ?: 0.5f
        fun clear(y: Float) = existing.none { y < it.y + it.h && it.y < y + h }
        val spots = generateSequence(top) { it + 0.02f }.takeWhile { it + h <= 0.95f }.toList()
        // Above the hives and away from other widgets; otherwise anywhere free; otherwise the top.
        return spots.firstOrNull { it + h <= hivesTop && clear(it) } ?: spots.firstOrNull { clear(it) } ?: top
    }

    override fun moveWidget(id: String, x: Float, y: Float) = editor.update { c ->
        c.copy(widgets = c.widgets.map { if (it.id == id) it.copy(x = x.coerceIn(0f, 1f - it.w), y = y.coerceIn(0f, 1f - it.h)) else it })
    }

    override fun resizeWidget(id: String, w: Float, h: Float) = editor.update { c ->
        c.copy(widgets = c.widgets.map { if (it.id == id) it.copy(w = w.coerceIn(0.2f, 1f - it.x), h = h.coerceIn(0.06f, 1f - it.y)) else it })
    }

    override fun removeWidget(id: String) {
        val w = config.value.widgets.firstOrNull { it.id == id } ?: return
        graph.widgets.delete(w.appWidgetId)
        editor.update { c -> c.copy(widgets = c.widgets.filter { it.id != id }) }
    }

    override fun restoreWidget(id: String) {
        val w = config.value.widgets.firstOrNull { it.id == id } ?: return
        val info = graph.widgets.findProvider(w.provider)
        if (info == null) host?.toast("A aplicação deste widget já não está instalada") else addWidget(info, replaceId = id)
    }



    val locked: StateFlow<Boolean> = graph.locked
    private var entry: PatternEntry? = null
    private val throttle = LockThrottle()
    var lockTaps by mutableStateOf(0)
        private set
    var lockMessage by mutableStateOf<String?>(null)
        private set

    private fun isLocked() = graph.locked.value

    fun onLockTap(hiveId: Int) {
        val now = SystemClock.uptimeMillis()
        val wait = throttle.waitMs(now)
        if (wait > 0) {
            lockMessage = "Demasiadas tentativas: espera ${(wait + 999) / 1000} s"
            return
        }
        val e = entry ?: PatternEntry(graph.security.value).also { entry = it }
        host?.haptic(Haptic.TAP)
        when (e.tap(hiveId)) {
            PatternEntry.Result.Continue -> {
                lockTaps = e.count
                lockMessage = null
            }
            PatternEntry.Result.Unlocked -> {
                throttle.succeed()
                lockTaps = 0
                lockMessage = null
                entry = null
                host?.haptic(Haptic.CONFIRM)
                graph.unlock()
            }
            PatternEntry.Result.Wrong -> {
                throttle.fail(now)
                lockTaps = 0
                lockMessage = "Padrão errado"
                host?.haptic(Haptic.REJECT)
                _flash.tryEmit(config.value.hives.map { it.id })
            }
        }
    }

    // ---- games --------------------------------------------------------------------------------

    var game by mutableStateOf<GameSession?>(null)
        private set

    fun startGame(kind: GameKind) {
        if (isLocked()) return
        val hives = config.value.hives
        if (hives.size < GameSession.MIN_HIVES) {
            host?.toast("São precisas pelo menos ${GameSession.MIN_HIVES} colmeias para jogar")
            return
        }
        exitEdit()
        closeSearch()
        game?.stop()
        val prefs = getApplication<Application>().getSharedPreferences("hexa_games", android.content.Context.MODE_PRIVATE)
        val c = config.value
        // Reading order: top to bottom, then left to right (the flood starts at the first one).
        val ordered = hives.sortedWith(compareBy({ Math.round(Placement.pos(it, c.layout).y * 2f) }, { Placement.pos(it, c.layout).x }))
        game = GameSession(kind, ordered.map { GameSession.HiveRef(it.id, it.color) }, Placement.neighbours(c), viewModelScope, prefs) { host?.haptic(it) }
    }

    fun stopGame() {
        game?.stop()
        game = null
    }

    /** Leaves the game for the game list in the settings. */
    fun backToGames() {
        stopGame()
        host?.openSettings("games")
    }

    /** Does what was chosen in settings (a game, edit mode, a new widget) once home is in front. */
    fun onResume() {
        val request = graph.pendingHome.value ?: return
        graph.pendingHome.value = null
        when (request) {
            is HomeRequest.Play -> startGame(request.game)
            HomeRequest.Edit -> enterEdit()
            HomeRequest.AddWidget -> {
                enterEdit()
                if (overlay is Overlay.Edit) openWidgetPicker()
            }
        }
    }

    fun openComboList() {
        showComboList = true
    }

    fun closeComboList() {
        showComboList = false
    }

    fun editCombo(combo: ComboConfig?) {
        comboEditor = combo ?: ComboConfig(id = editor.newComboId(), hives = emptyList(), action = LauncherAction.None)
    }

    fun newComboStartingWith(hiveId: Int) {
        comboEditor = ComboConfig(id = editor.newComboId(), hives = listOf(hiveId), action = LauncherAction.None)
    }

    fun closeComboEditor() {
        comboEditor = null
    }

    // ---- lifecycle ----------------------------------------------------------------------------

    fun back(): Boolean {
        if (game != null) {
            stopGame()
            return true
        }
        if (showBulkEditor) {
            showBulkEditor = false
            return true
        }
        if (multiSelect && overlay is Overlay.Edit) {
            clearSelection()
            return true
        }
        if (comboEditor != null) {
            comboEditor = null
            return true
        }
        if (showComboList) {
            showComboList = false
            return true
        }
        if (overlay == Overlay.Search) {
            closeSearch()
            return true
        }
        val closed = overlays.back()
        overlay = overlays.current
        return closed
    }

    /** Home pressed while the launcher is in front: back to the plain composition. */
    fun onHomeIntent() {
        stopGame()
        clearSelection()
        engine.cancelPending()
        comboEditor = null
        showComboList = false
        closeSearch()
        overlays { home() }
        graph.flush()
    }

    fun onStop() {
        engine.cancelPending()
        if (resetOnStop) {
            resetOnStop = false
            closeSearch()
            if (overlay == Overlay.MusicExpanded) overlays { collapseMusic() }
        }
        graph.flush()
    }
}
