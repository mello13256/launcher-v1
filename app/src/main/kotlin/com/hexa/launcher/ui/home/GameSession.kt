package com.hexa.launcher.ui.home

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hexa.core.games.FloodGame
import com.hexa.core.games.GameKind
import com.hexa.core.games.HuntGame
import com.hexa.core.games.LightsGame
import com.hexa.core.games.MathGame
import com.hexa.core.games.MemoryGame
import com.hexa.core.games.OddGame
import com.hexa.core.games.OrderGame
import com.hexa.core.games.PatternGame
import com.hexa.core.games.ReactionGame
import com.hexa.core.games.SequenceGame
import com.hexa.core.games.TenGame
import com.hexa.core.games.WaspGame
import com.hexa.core.model.DefaultConfig
import com.hexa.launcher.ui.hex.Glyph
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * How one hive looks during a game. [glow] 0..1 brightens it; [symbol] (a launcher glyph),
 * [symbolKey] (a hive symbol) or [text] is drawn in its centre.
 */
data class GameVisual(
    val color: Long,
    val glow: Float = 0f,
    val symbol: Glyph? = null,
    val text: String? = null,
    val symbolKey: String? = null,
)

/**
 * A game played on the home screen hives. Taps arrive from the hive field; [visuals] says how each
 * hive is drawn. Best scores are kept in [prefs].
 *
 * [hives] come in reading order (top to bottom, left to right); [neighbours] tells which hives
 * touch, for the games that spread across them.
 */
class GameSession(
    val kind: GameKind,
    private val hives: List<HiveRef>,
    private val neighbours: Map<Int, Set<Int>>,
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences,
    private val haptic: (Haptic) -> Unit,
) {
    /** A hive taking part, with its own colour (used by the sequence games). */
    class HiveRef(val id: Int, val color: Long)

    var visuals by mutableStateOf<Map<Int, GameVisual>>(emptyMap())
        private set
    var status by mutableStateOf("")
        private set
    var score by mutableStateOf(0)
        private set
    var best by mutableStateOf(prefs.getInt(bestKey(kind), 0))
        private set
    var finished by mutableStateOf(false)
        private set

    private val ids = hives.map { it.id }
    private var job: Job? = null
    private var acceptInput = false
    private var startedAt = 0L

    private var memory: MemoryGame? = null
    private var sequence: SequenceGame? = null
    private var hunt: HuntGame? = null
    private var huntHit: (() -> Unit)? = null
    private var order: OrderGame? = null
    private var wasps: WaspGame? = null
    private var waspTap: CompletableDeferred<Unit>? = null
    private var odd: OddGame? = null
    private var lights: LightsGame? = null
    private var reaction: ReactionGame? = null
    private var reactionLit: Int? = null
    private var reactionLitAt = 0L
    private var reactionTap: CompletableDeferred<Unit>? = null
    private var ten: TenGame? = null
    private var flood: FloodGame? = null
    private var math: MathGame? = null
    private var mathWrong: Int? = null
    private var pattern: PatternGame? = null

    init {
        start()
    }

    fun restart() {
        job?.cancel()
        start()
    }

    fun stop() {
        job?.cancel()
        acceptInput = false
    }

    private fun start() {
        finished = false
        score = 0
        acceptInput = false
        startedAt = SystemClock.uptimeMillis()
        when (kind) {
            GameKind.MEMORY -> startMemory()
            GameKind.SEQUENCE -> startSequence(reversed = false)
            GameKind.REVERSE -> startSequence(reversed = true)
            GameKind.HUNT -> startHunt()
            GameKind.ORDER -> startOrder()
            GameKind.WASPS -> startWasps()
            GameKind.ODD -> startOdd()
            GameKind.LIGHTS -> startLights()
            GameKind.REACTION -> startReaction()
            GameKind.TEN -> startTen()
            GameKind.FLOOD -> startFlood()
            GameKind.MATH -> startMath()
            GameKind.PATTERN -> startPattern()
        }
    }

    private fun elapsed() = SystemClock.uptimeMillis() - startedAt

    private fun dark(): Map<Int, GameVisual> = ids.associateWith { GameVisual(IDLE) }

    // ---- memory ---------------------------------------------------------------------------------

    private fun startMemory() {
        val g = MemoryGame(ids)
        memory = g
        status = "Encontra os ${g.pairs} pares"
        acceptInput = true
        drawMemory()
    }

    private fun drawMemory() {
        val g = memory ?: return
        visuals = ids.associateWith { id ->
            val sym = g.symbols[id]
            when {
                sym == null -> GameVisual(0xFF101118)
                id in g.matched -> GameVisual(SYMBOL_COLORS[sym % SYMBOL_COLORS.size], glow = 0f, symbol = SYMBOLS[sym % SYMBOLS.size])
                id in g.faceUp -> GameVisual(SYMBOL_COLORS[sym % SYMBOL_COLORS.size], glow = 0.35f, symbol = SYMBOLS[sym % SYMBOLS.size])
                else -> GameVisual(0xFF2A2D3E)
            }
        }
    }

    private fun tapMemory(id: Int) {
        val g = memory ?: return
        when (g.tap(id)) {
            MemoryGame.Event.Ignored -> return
            is MemoryGame.Event.Mismatch -> {
                drawMemory()
                acceptInput = false
                job = scope.launch {
                    delay(750)
                    g.hideMismatch()
                    drawMemory()
                    acceptInput = true
                }
            }
            MemoryGame.Event.Won -> {
                haptic(Haptic.CONFIRM)
                drawMemory()
                score = g.moves
                finish(g.moves, "Conseguiste em ${g.moves} jogadas!")
            }
            is MemoryGame.Event.Match -> {
                haptic(Haptic.CONFIRM)
                drawMemory()
            }
            MemoryGame.Event.Revealed -> drawMemory()
        }
        if (!finished) status = "Jogadas: ${g.moves} · pares: ${g.matched.size / 2}/${g.pairs}"
    }

    // ---- sequence (and backwards) ---------------------------------------------------------------

    private fun startSequence(reversed: Boolean) {
        sequence = SequenceGame(ids, reversed = reversed)
        status = "Observa a sequência"
        drawSequence(null)
        playSequence()
    }

    private fun drawSequence(lit: Int?) {
        visuals = hives.associate { h -> h.id to GameVisual(h.color, glow = if (h.id == lit) 1f else 0f) }
    }

    private fun playSequence() {
        val g = sequence ?: return
        acceptInput = false
        job = scope.launch {
            delay(600)
            for (id in g.sequence) {
                drawSequence(id)
                delay(480)
                drawSequence(null)
                delay(180)
            }
            val n = g.sequence.size
            status = (if (g.reversed) "Agora ao contrário: " else "A tua vez: ") + "$n toque" + if (n == 1) "" else "s"
            acceptInput = true
        }
    }

    private fun tapSequence(id: Int) {
        val g = sequence ?: return
        val r = g.input(id)
        job?.cancel()
        job = scope.launch {
            drawSequence(id)
            delay(160)
            drawSequence(null)
        }
        when (r) {
            SequenceGame.Result.Correct -> haptic(Haptic.TAP)
            SequenceGame.Result.RoundComplete -> {
                haptic(Haptic.CONFIRM)
                score = g.sequence.size
                status = "Boa! Próxima ronda"
                g.extend()
                acceptInput = false
                job = scope.launch {
                    delay(500)
                    playSequence()
                }
            }
            SequenceGame.Result.Wrong -> {
                haptic(Haptic.REJECT)
                acceptInput = false
                score = g.score
                finish(g.score, "Falhaste! Chegaste a ${g.score}")
            }
        }
    }

    // ---- hunt -----------------------------------------------------------------------------------

    private fun startHunt() {
        val g = HuntGame(ids)
        hunt = g
        acceptInput = true
        job = scope.launch {
            val end = SystemClock.uptimeMillis() + 30_000L
            while (SystemClock.uptimeMillis() < end) {
                val lit = g.spawn()
                drawHunt(lit)
                status = "Pontos: ${g.score} · ${((end - SystemClock.uptimeMillis()) / 1000).coerceAtLeast(0)} s"
                var hit = false
                huntHit = { hit = true }
                val until = SystemClock.uptimeMillis() + g.litMs()
                while (!hit && SystemClock.uptimeMillis() < until && SystemClock.uptimeMillis() < end) delay(20)
                if (!hit) g.expire()
                drawHunt(null)
                delay(90)
            }
            acceptInput = false
            finish(g.score, "Tempo! ${g.score} pontos")
        }
    }

    private fun drawHunt(lit: Int?) {
        visuals = ids.associateWith { id -> if (id == lit) GameVisual(0xFFFFC400, glow = 1f, symbol = Glyph.PLUS) else GameVisual(IDLE) }
    }

    // ---- order: 1, 2, 3... ----------------------------------------------------------------------

    private fun startOrder() {
        val g = OrderGame(ids)
        order = g
        drawOrder()
        status = "Toca no 1"
        acceptInput = true
    }

    private fun drawOrder() {
        val g = order ?: return
        visuals = ids.associateWith { id ->
            val n = g.numbers[id]
            when {
                n == null -> GameVisual(0xFF101118)
                n < g.next -> GameVisual(0xFF1E4D3A, text = n.toString())
                else -> GameVisual(0xFF2A2D3E, text = n.toString())
            }
        }
    }

    private fun tapOrder(id: Int) {
        val g = order ?: return
        if (g.tap(id)) {
            haptic(Haptic.TAP)
            score = g.next - 1
            drawOrder()
            if (g.done) {
                val ms = elapsed()
                finish(ms.toInt(), "Feito em ${seconds(ms)}!")
            } else {
                status = "Toca no ${g.next} · ${seconds(elapsed())}"
            }
        } else {
            haptic(Haptic.REJECT)
        }
    }

    // ---- bees and wasps --------------------------------------------------------------------------

    private fun startWasps() {
        val g = WaspGame(ids)
        wasps = g
        acceptInput = true
        visuals = dark()
        job = scope.launch {
            val end = SystemClock.uptimeMillis() + 40_000L
            delay(500)
            while (!g.over && SystemClock.uptimeMillis() < end) {
                val h = g.spawn() ?: break
                drawWasps()
                statusWasps(end)
                val tap = CompletableDeferred<Unit>()
                waspTap = tap
                withTimeoutOrNull(g.stayMs()) { tap.await() }
                g.expire(h)
                drawWasps()
                statusWasps(end)
                delay(140)
            }
            acceptInput = false
            finish(g.score, if (g.over) "Três vespas! ${g.score} abelhas" else "Tempo! ${g.score} abelhas")
        }
    }

    private fun statusWasps(end: Long) {
        val g = wasps ?: return
        status = "Abelhas: ${g.score} · vidas: " + "♥".repeat(g.lives.coerceAtLeast(0)) + " · ${((end - SystemClock.uptimeMillis()) / 1000).coerceAtLeast(0)} s"
    }

    private fun drawWasps() {
        val g = wasps ?: return
        visuals = ids.associateWith { id ->
            when (g.active[id]) {
                WaspGame.Kind.BEE -> GameVisual(0xFFFFC400, glow = 0.8f, text = "🐝")
                WaspGame.Kind.WASP -> GameVisual(0xFFFF3D00, glow = 0.8f, text = "✖")
                null -> GameVisual(IDLE)
            }
        }
    }

    private fun tapWasps(id: Int) {
        val g = wasps ?: return
        when (g.tap(id)) {
            WaspGame.Hit.BEE -> {
                haptic(Haptic.TAP)
                score = g.score
                waspTap?.complete(Unit)
            }
            WaspGame.Hit.WASP -> {
                haptic(Haptic.REJECT)
                waspTap?.complete(Unit)
            }
            WaspGame.Hit.NOTHING -> Unit
        }
    }

    // ---- the odd one -----------------------------------------------------------------------------

    private fun startOdd() {
        odd = OddGame(ids)
        drawOdd(reveal = false)
        status = "Qual é a diferente?"
        acceptInput = true
    }

    private fun drawOdd(reveal: Boolean) {
        val g = odd ?: return
        visuals = ids.associateWith { id ->
            if (id == g.odd) GameVisual(g.oddColor, glow = if (reveal) 1f else 0f, symbol = if (reveal) Glyph.PLUS else null)
            else GameVisual(g.baseColor)
        }
    }

    private fun tapOdd(id: Int) {
        val g = odd ?: return
        if (g.tap(id)) {
            haptic(Haptic.TAP)
            score = g.level
            status = "Nível ${g.level} · cada vez mais parecidas"
            drawOdd(reveal = false)
        } else {
            haptic(Haptic.REJECT)
            acceptInput = false
            drawOdd(reveal = true)
            finish(g.level, "Era esta! Chegaste ao nível ${g.level}")
        }
    }

    // ---- lights ----------------------------------------------------------------------------------

    private fun startLights() {
        val g = LightsGame(ids, neighbours)
        lights = g
        drawLights()
        status = "Apaga todas as colmeias"
        acceptInput = true
    }

    private fun drawLights() {
        val g = lights ?: return
        visuals = ids.associateWith { id -> if (id in g.lit) GameVisual(0xFFFFD54F, glow = 0.9f) else GameVisual(0xFF1C1E2B) }
    }

    private fun tapLights(id: Int) {
        val g = lights ?: return
        g.press(id)
        haptic(Haptic.TAP)
        score = g.moves
        drawLights()
        if (g.won) {
            haptic(Haptic.CONFIRM)
            finish(g.moves, "Tudo apagado em ${g.moves} jogadas!")
        } else {
            status = "Jogadas: ${g.moves} · acesas: ${g.lit.size}"
        }
    }

    // ---- reaction --------------------------------------------------------------------------------

    private fun startReaction() {
        val g = ReactionGame(ids)
        reaction = g
        visuals = dark()
        acceptInput = true
        job = scope.launch {
            while (!g.done) {
                reactionLit = null
                visuals = dark()
                status = "Ronda ${g.times.size + 1} de ${g.rounds} · espera…"
                delay(g.waitMs())
                val h = g.nextHive()
                val tap = CompletableDeferred<Unit>()
                reactionTap = tap
                reactionLit = h
                reactionLitAt = SystemClock.uptimeMillis()
                visuals = ids.associateWith { id -> if (id == h) GameVisual(0xFF69F0AE, glow = 1f, symbol = Glyph.PLUS) else GameVisual(IDLE) }
                status = "Agora!"
                tap.await()
                delay(500)
            }
            acceptInput = false
            reactionLit = null
            visuals = dark()
            val avg = g.result()
            score = avg.toInt()
            finish(avg.toInt(), "Média: $avg ms" + if (g.falseStarts > 0) " (${g.falseStarts} antecipação${if (g.falseStarts > 1) "ões" else ""})" else "")
        }
    }

    private fun tapReaction(id: Int) {
        val g = reaction ?: return
        val lit = reactionLit
        if (lit == null) {
            g.falseStart()
            haptic(Haptic.REJECT)
            status = "Cedo demais! +0,3 s"
            return
        }
        if (id != lit) return
        val ms = SystemClock.uptimeMillis() - reactionLitAt
        g.record(ms)
        reactionLit = null
        haptic(Haptic.TAP)
        status = "$ms ms"
        reactionTap?.complete(Unit)
    }

    // ---- sum 10 ----------------------------------------------------------------------------------

    private fun startTen() {
        ten = TenGame(ids)
        drawTen(mismatch = emptySet())
        status = "Junta pares que somem 10"
        acceptInput = true
    }

    private fun drawTen(mismatch: Set<Int>) {
        val g = ten ?: return
        visuals = ids.associateWith { id ->
            val n = g.numbers[id]
            when {
                n == null -> GameVisual(0xFF101118)
                id in g.cleared -> GameVisual(0xFF16221C)
                id in mismatch -> GameVisual(0xFFFF5370, glow = 0.6f, text = n.toString())
                id == g.selected -> GameVisual(0xFF7C4DFF, glow = 0.8f, text = n.toString())
                else -> GameVisual(0xFF2A2D3E, text = n.toString())
            }
        }
    }

    private fun tapTen(id: Int) {
        val g = ten ?: return
        val before = g.selected
        when (g.tap(id)) {
            TenGame.Event.Ignored -> return
            TenGame.Event.Mismatch -> {
                haptic(Haptic.REJECT)
                val pair = setOfNotNull(before, id)
                drawTen(pair)
                job?.cancel()
                job = scope.launch {
                    delay(380)
                    drawTen(emptySet())
                }
                return
            }
            TenGame.Event.Won -> {
                haptic(Haptic.CONFIRM)
                drawTen(emptySet())
                val ms = elapsed()
                finish(ms.toInt(), "Limpo em ${seconds(ms)}!")
                return
            }
            is TenGame.Event.Cleared -> {
                haptic(Haptic.CONFIRM)
                score = g.cleared.size / 2
                status = "Pares: ${g.cleared.size / 2} de ${g.numbers.size / 2} · ${seconds(elapsed())}"
            }
            else -> haptic(Haptic.TAP)
        }
        drawTen(emptySet())
    }

    // ---- flood -----------------------------------------------------------------------------------

    private fun startFlood() {
        val g = FloodGame(ids, neighbours)
        flood = g
        if (g.playing.size < 4) {
            visuals = dark()
            status = "Junta pelo menos 4 colmeias para jogar a Inundação"
            finished = true
            return
        }
        drawFlood()
        status = "Pinta tudo a partir da estrela · meta: ${g.par()} jogadas"
        acceptInput = true
    }

    private fun drawFlood() {
        val g = flood ?: return
        visuals = ids.associateWith { id ->
            val c = g.color[id]
            when {
                c == null -> GameVisual(0xFF101118)
                id == g.origin -> GameVisual(FLOOD_COLORS[c], glow = 0.3f, symbolKey = "star")
                else -> GameVisual(FLOOD_COLORS[c])
            }
        }
    }

    private fun tapFlood(id: Int) {
        val g = flood ?: return
        if (!g.pick(id)) return
        haptic(Haptic.TAP)
        score = g.moves
        drawFlood()
        if (g.won) {
            haptic(Haptic.CONFIRM)
            finish(g.moves, "Tudo pintado em ${g.moves} jogadas (meta: ${g.par()})")
        } else {
            status = "Jogadas: ${g.moves} · meta: ${g.par()}"
        }
    }

    // ---- math ------------------------------------------------------------------------------------

    private fun startMath() {
        val g = MathGame(ids)
        math = g
        acceptInput = true
        drawMath()
        job = scope.launch {
            val end = SystemClock.uptimeMillis() + 45_000L
            while (SystemClock.uptimeMillis() < end) {
                status = "${g.question} = ?  · ${((end - SystemClock.uptimeMillis()) / 1000).coerceAtLeast(0)} s"
                delay(200)
            }
            acceptInput = false
            visuals = dark()
            finish(g.score, "Tempo! ${g.score} contas certas")
        }
    }

    private fun drawMath() {
        val g = math ?: return
        visuals = ids.associateWith { id ->
            val v = g.options[id]
            when {
                v == null -> GameVisual(0xFF101118)
                id == mathWrong -> GameVisual(0xFFFF5370, glow = 0.6f, text = v.toString())
                else -> GameVisual(0xFF2A2D3E, text = v.toString())
            }
        }
    }

    private fun tapMath(id: Int) {
        val g = math ?: return
        if (id !in g.options) return
        if (g.tap(id)) {
            haptic(Haptic.CONFIRM)
            score = g.score
            mathWrong = null
        } else {
            haptic(Haptic.REJECT)
            mathWrong = id
        }
        drawMath()
    }

    // ---- pattern ---------------------------------------------------------------------------------

    private fun startPattern() {
        pattern = PatternGame(ids)
        showPattern()
    }

    private fun showPattern() {
        val g = pattern ?: return
        acceptInput = false
        job = scope.launch {
            visuals = dark()
            status = "Nível ${g.level}: memoriza"
            delay(500)
            visuals = ids.associateWith { id -> if (id in g.target) GameVisual(0xFF00B8D4, glow = 1f) else GameVisual(IDLE) }
            delay(700L + 220L * g.target.size)
            visuals = dark()
            status = "Toca nas ${g.target.size} colmeias"
            acceptInput = true
        }
    }

    private fun tapPattern(id: Int) {
        val g = pattern ?: return
        when (g.tap(id)) {
            PatternGame.Result.IGNORED -> Unit
            PatternGame.Result.FOUND -> {
                haptic(Haptic.TAP)
                visuals = visuals + (id to GameVisual(0xFF00B8D4, glow = 0.6f))
            }
            PatternGame.Result.LEVEL_UP -> {
                haptic(Haptic.CONFIRM)
                score = g.score
                visuals = visuals + (id to GameVisual(0xFF00B8D4, glow = 0.6f))
                status = "Boa!"
                job = scope.launch {
                    delay(500)
                    showPattern()
                }
                acceptInput = false
            }
            PatternGame.Result.WRONG -> {
                haptic(Haptic.REJECT)
                acceptInput = false
                visuals = ids.associateWith { h ->
                    when {
                        h == id -> GameVisual(0xFFFF5370, glow = 0.8f)
                        h in g.target -> GameVisual(0xFF00B8D4, glow = 0.7f)
                        else -> GameVisual(IDLE)
                    }
                }
                score = g.score
                finish(g.score, "Falhaste no nível ${g.level}")
            }
        }
    }

    // ---- input ----------------------------------------------------------------------------------

    fun onTap(id: Int) {
        if (!acceptInput || finished) return
        when (kind) {
            GameKind.MEMORY -> tapMemory(id)
            GameKind.SEQUENCE, GameKind.REVERSE -> tapSequence(id)
            GameKind.HUNT -> {
                val g = hunt ?: return
                if (g.tap(id)) {
                    haptic(Haptic.TAP)
                    score = g.score
                    huntHit?.invoke()
                } else {
                    haptic(Haptic.REJECT)
                }
            }
            GameKind.ORDER -> tapOrder(id)
            GameKind.WASPS -> tapWasps(id)
            GameKind.ODD -> tapOdd(id)
            GameKind.LIGHTS -> tapLights(id)
            GameKind.REACTION -> tapReaction(id)
            GameKind.TEN -> tapTen(id)
            GameKind.FLOOD -> tapFlood(id)
            GameKind.MATH -> tapMath(id)
            GameKind.PATTERN -> tapPattern(id)
        }
    }

    private fun finish(result: Int, message: String) {
        finished = true
        acceptInput = false
        val previous = prefs.getInt(bestKey(kind), 0)
        val record = result > 0 && (previous == 0 || if (kind.lowerIsBetter) result < previous else result > previous)
        if (record) {
            prefs.edit().putInt(bestKey(kind), result).apply()
            best = result
            status = "$message Novo recorde!"
        } else {
            status = message
        }
    }

    companion object {
        const val MIN_HIVES = 4

        fun bestKey(kind: GameKind) = "best_" + kind.name.lowercase()

        /** A score as people read it: times in seconds, the rest with their unit. */
        fun formatScore(kind: GameKind, value: Int): String =
            if (kind.unit == "ms" && kind != GameKind.REACTION) seconds(value.toLong()) else "$value ${kind.unit}"

        private fun seconds(ms: Long) = String.format(Locale("pt", "PT"), "%.1f s", ms / 1000.0)

        private const val IDLE = 0xFF1C1E2B

        private val SYMBOLS = listOf(Glyph.NOTE, Glyph.PLAY, Glyph.PLUS, Glyph.SEARCH, Glyph.GEAR, Glyph.EDIT, Glyph.ALERT, Glyph.CLOSE, Glyph.NEXT, Glyph.PREVIOUS, Glyph.PAUSE)
        private val SYMBOL_COLORS = DefaultConfig.PALETTE + listOf(0xFFFFFFFF, 0xFF8D6E63)
        private val FLOOD_COLORS = listOf(0xFF7C4DFF, 0xFF00B8D4, 0xFFFF4081, 0xFFFFAB00, 0xFF00C853)
    }
}
